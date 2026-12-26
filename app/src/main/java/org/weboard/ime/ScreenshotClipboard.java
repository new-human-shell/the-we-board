package org.weboard.ime;

import android.Manifest;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.provider.MediaStore;

import org.weboard.ime.data.ClipboardHistory;
import org.weboard.ime.data.ClipboardImages;
import org.weboard.ime.data.ImePreferences;

import java.io.IOException;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

/** Imports newly captured screenshots when the keyboard has a non-private editor and photo access. */
final class ScreenshotClipboard {
    static final String ENABLED = "clipboard_save_screenshots";
    private static final String STATE = "weboard_recent_screenshots";
    private static final Uri IMAGES = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
    private static final long CHIP_LIFETIME = 90_000;
    private final Context context;
    private final Handler main;
    private final Executor worker;
    private final Runnable changed;
    private final ClipboardHistory history;
    private final SharedPreferences state;
    private final ContentObserver observer;
    private final Runnable scan = this::startScan;
    private boolean active, running, dirty;
    private volatile long generation;

    ScreenshotClipboard(Context context, ClipboardHistory history, Handler main, Executor worker, Runnable changed) {
        this.context = context.getApplicationContext();
        this.history = history;
        this.main = main;
        this.worker = worker;
        this.changed = changed;
        state = this.context.getSharedPreferences(STATE, Context.MODE_PRIVATE);
        observer = new ContentObserver(main) {
            @Override public void onChange(boolean selfChange) { scheduleScan(); }
        };
    }

    static String[] permissions() {
        if (Build.VERSION.SDK_INT >= 34) return new String[]{Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED};
        return new String[]{Build.VERSION.SDK_INT >= 33 ? Manifest.permission.READ_MEDIA_IMAGES
                : Manifest.permission.READ_EXTERNAL_STORAGE};
    }

    static boolean granted(Context context) {
        return context.checkSelfPermission(permissions()[0]) == PackageManager.PERMISSION_GRANTED;
    }

    static void setEnabled(Context context, boolean enabled) {
        boolean allow = enabled && granted(context);
        context.getSharedPreferences(STATE, Context.MODE_PRIVATE).edit().clear()
                .putLong("after", System.currentTimeMillis()).apply();
        new ImePreferences(context).shared().edit().putBoolean(ENABLED, allow).apply();
        if (!allow) new ClipboardHistory(context).clearRecentScreenshots(System.currentTimeMillis());
    }

    static void privacyBoundary(Context context) {
        if (new ImePreferences(context).bool(ENABLED, false)) {
            context.getSharedPreferences(STATE, Context.MODE_PRIVATE).edit()
                    .putLong("after", System.currentTimeMillis()).apply();
        }
    }

    void markPrivateEditor() {
        if (new ImePreferences(context).bool(ENABLED, false) && !state.getBoolean("private_editor", false))
            state.edit().putBoolean("private_editor", true).apply();
    }

    void setActive(boolean normalEditorWithHistory) {
        boolean enabled = new ImePreferences(context).bool(ENABLED, false);
        if (enabled && !granted(context)) {
            setEnabled(context, false);
            enabled = false;
        }
        boolean watch = normalEditorWithHistory && enabled;
        if (watch == active) return;
        active = watch;
        generation++;
        if (watch) {
            if (state.getBoolean("private_editor", false))
                state.edit().remove("private_editor").putLong("after", System.currentTimeMillis()).apply();
            try { context.getContentResolver().registerContentObserver(IMAGES, true, observer); }
            catch (SecurityException denied) { active = false; return; }
            scheduleScan();
        } else {
            context.getContentResolver().unregisterContentObserver(observer);
            main.removeCallbacks(scan);
        }
    }

    ClipboardHistory.Clip latest(long now) {
        if (!active || !granted(context)) return null;
        long captured = state.getLong("latest_time", 0);
        if (captured <= Math.max(now - CHIP_LIFETIME, state.getLong("after", 0))) return null;
        ClipboardHistory.Clip clip = history.find(state.getString("latest_id", ""), now);
        // Pinning or unpinning later does not make an old screenshot a new quick suggestion.
        return clip == null ? null : new ClipboardHistory.Clip(clip.id(), clip.text(), captured, clip.pinned(),
                clip.parts(), clip.screenshot(), clip.screenshotOnly());
    }

    private static boolean expiredReceipt(String token, long cutoff) {
        int separator = token.indexOf(':');
        if (separator < 1) return true;
        try { return Long.parseLong(token.substring(0, separator)) < cutoff; }
        catch (NumberFormatException malformed) { return true; }
    }

    private void scheduleScan() {
        if (!active) return;
        main.removeCallbacks(scan);
        main.postDelayed(scan, 150);
    }

    private void startScan() {
        if (!active) return;
        if (running) { dirty = true; return; }
        long epoch = generation, now = System.currentTimeMillis();
        if (!granted(context)) { setActive(false); return; }
        long floor = Math.max(state.getLong("after", now), now - ClipboardHistory.LIFETIME);
        Set<String> seen = state.getStringSet("seen", Collections.emptySet());
        long imageGeneration = history.imageGeneration();
        try {
            running = true;
            worker.execute(() -> {
                try { readScreenshots(epoch, imageGeneration, floor, seen); }
                catch (RuntimeException unavailable) { /* The media volume or its permission can disappear. */ }
                finally {
                    main.post(() -> {
                        running = false;
                        if (active && !granted(context)) { setActive(false); changed.run(); }
                        if (dirty) { dirty = false; scheduleScan(); }
                    });
                }
            });
        } catch (RejectedExecutionException busy) { running = false; scheduleScan(); }
    }

    private void readScreenshots(long epoch, long imageGeneration, long floor, Set<String> seen) {
        ContentResolver resolver = context.getContentResolver();
        String[] projection = {"_id", "date_added", "datetaken", "bucket_display_name"};
        String where = "bucket_display_name LIKE ? AND date_added >= ?";
        String[] args = {"Screenshots", Long.toString(floor / 1000)};
        try (Cursor cursor = resolver.query(IMAGES, projection, where, args, "date_added DESC, _id DESC")) {
            if (cursor == null) return;
            int rows = 0;
            while (rows++ < 12 && cursor.moveToNext() && epoch == generation && granted(context)) {
                if (!"Screenshots".equalsIgnoreCase(cursor.getString(3))) continue;
                long row = cursor.getLong(0), added = cursor.getLong(1) * 1000, taken = cursor.getLong(2);
                long when = taken > 0 ? taken : added;
                long now = System.currentTimeMillis();
                if (when <= floor || when > now || added < floor - 999) continue;
                String key = (added / 1000) + ":" + row;
                if (seen.contains(key)) continue;
                String id;
                try { id = ClipboardImages.copy(context, ContentUris.withAppendedId(IMAGES, row)); }
                catch (IOException | SecurityException unavailable) { continue; }
                if (id == null) continue;
                main.post(() -> {
                    long time = System.currentTimeMillis();
                    boolean valid = epoch == generation && active && granted(context)
                            && when > state.getLong("after", time) && history.imageGeneration() == imageGeneration;
                    ClipboardHistory.Clip saved = valid ? history.saveImage(id, when, false, time, true) : null;
                    if (saved == null) { ClipboardImages.remove(context, id); return; }
                    Set<String> receipts = new HashSet<>(state.getStringSet("seen", Collections.emptySet()));
                    long expire = (time - ClipboardHistory.LIFETIME) / 1000;
                    receipts.removeIf(token -> expiredReceipt(token, expire));
                    receipts.add(key);
                    SharedPreferences.Editor update = state.edit().putStringSet("seen", receipts);
                    if (when >= state.getLong("latest_time", 0))
                        update.putLong("latest_time", when).putString("latest_id", saved.id());
                    update.apply();
                    changed.run();
                });
            }
        }
    }
}
