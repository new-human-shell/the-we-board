package org.weboard.ime;

import android.Manifest;
import android.app.Application;
import android.content.ContentProvider;
import android.content.ContentUris;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowContentResolver;
import org.weboard.ime.data.ClipboardHistory;
import org.weboard.ime.data.ClipboardImages;
import org.weboard.ime.data.ImePreferences;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.Duration;
import java.util.Set;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ScreenshotClipboardTest {
    private Application app;
    private ClipboardHistory history;
    private ScreenshotClipboard shots;
    private final Uri images = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
    private long now;
    private int queries;

    @Before public void start() {
        app = RuntimeEnvironment.getApplication();
        new ImePreferences(app).shared().edit().clear().commit();
        app.getSharedPreferences("weboard_clipboard", 0).edit().clear().commit();
        app.getSharedPreferences("weboard_recent_screenshots", 0).edit().clear().commit();
        now = System.currentTimeMillis();
        history = new ClipboardHistory(app);
        shots = new ScreenshotClipboard(app, history, new Handler(Looper.getMainLooper()), Runnable::run, () -> {});
        ShadowContentResolver.registerProviderInternal("media", new ContentProvider() {
            @Override public boolean onCreate() { return true; }
            @Override public Cursor query(Uri uri, String[] columns, String where, String[] args, String order) {
                queries++;
                assertEquals(images, uri);
                assertEquals("Screenshots", args[0]);
                assertTrue(where.contains("bucket_display_name"));
                MatrixCursor cursor = new MatrixCursor(columns);
                cursor.addRow(new Object[]{1, now / 1000, now, "Screenshots"});
                cursor.addRow(new Object[]{2, now / 1000, now, "Camera"});
                cursor.addRow(new Object[]{3, now / 1000, now - ClipboardHistory.LIFETIME, "Screenshots"});
                return cursor;
            }
            @Override public String getType(Uri uri) { return "image/png"; }
            @Override public Uri insert(Uri uri, ContentValues values) { return null; }
            @Override public int update(Uri uri, ContentValues values, String where, String[] args) { return 0; }
            @Override public int delete(Uri uri, String where, String[] args) { return 0; }
        });
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        Bitmap image = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
        assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, data));
        image.recycle();
        for (int row = 1; row <= 3; row++) {
            Shadows.shadowOf(app.getContentResolver()).registerInputStreamSupplier(ContentUris.withAppendedId(images, row),
                    () -> new ByteArrayInputStream(data.toByteArray()));
        }
    }

    private void enable() {
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.READ_MEDIA_IMAGES);
        ScreenshotClipboard.setEnabled(app, true);
        app.getSharedPreferences("weboard_recent_screenshots", 0).edit().putLong("after", now - 5_000).commit();
    }

    private void settle() { Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200)); }

    @Test public void scansOnlyAfterConsentInANormalEditorAndNeverReimportsDeletedScreenshots() {
        shots.setActive(true);
        settle();
        assertEquals(0, queries);
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED);
        ScreenshotClipboard.setEnabled(app, true);
        assertFalse(new ImePreferences(app).bool(ScreenshotClipboard.ENABLED, false));
        enable();
        shots.setActive(false);
        settle();
        assertEquals(0, queries);
        shots.setActive(true);
        settle();
        assertEquals(1, history.clips(now).size());
        ClipboardHistory.Clip shot = shots.latest(now);
        assertNotNull(shot);
        assertTrue(shot.screenshot());
        history.change(Set.of(shot.id()), null, now);
        shots.setActive(false);
        shots.setActive(true);
        settle();
        assertTrue(history.clips(now).isEmpty());
        assertNull(shots.latest(now));
    }

    @Test public void revocationDiscardsAutomaticRecentCopiesAndWritesNoPrimaryClipboardTimestamp() {
        enable();
        shots.setActive(true);
        settle();
        assertEquals(1, history.clips(now).size());
        assertEquals(0, history.lastSeen());
        assertNull(shots.latest(now + ClipboardHistory.LIFETIME));
        Shadows.shadowOf(app).denyPermissions(Manifest.permission.READ_MEDIA_IMAGES);
        shots.setActive(true);
        assertTrue(history.clips(now).isEmpty());
        assertFalse(new ImePreferences(app).bool(ScreenshotClipboard.ENABLED, false));
    }

    @Test public void identicalExplicitCopySharesTheScreenshotAndSurvivesDisablingScreenshotImport() throws Exception {
        enable();
        shots.setActive(true);
        settle();
        ClipboardHistory.Clip automatic = shots.latest(now);
        assertNotNull(automatic);
        String explicit = ClipboardImages.copy(app, ContentUris.withAppendedId(images, 1));
        ClipboardHistory.Clip copied = history.saveImage(explicit, now + 1, false, now + 1, false);
        assertEquals(automatic.id(), copied.id());
        assertTrue(copied.screenshot());
        assertEquals(1, history.clips(now + 1).size());
        ScreenshotClipboard.setEnabled(app, false);
        assertEquals(1, history.clips(now + 1).size());
        assertEquals(copied.id(), history.capturedImage(now + 1, now + 1).id());
    }
}
