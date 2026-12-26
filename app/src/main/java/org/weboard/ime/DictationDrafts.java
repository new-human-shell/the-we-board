package org.weboard.ime;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.view.inputmethod.EditorInfo;

import java.util.UUID;
import java.io.File;

/** Private recovery for pending dictations and the most recent inserted recording. */
final class DictationDrafts {
    private static final long RETENTION = 7L * 24 * 60 * 60 * 1000;
    private final SharedPreferences drafts;
    private final File recordings;
    private long lastPrune;

    DictationDrafts(Context context) {
        recordings = new File(context.getNoBackupFilesDir(), "dictation");
        drafts = context.getSharedPreferences("pending_dictation", Context.MODE_PRIVATE);
    }

    private static String scope(EditorInfo info, int uid) {
        // Explicit recovery can survive either process restarting. Android can reuse
        // field IDs (e.g. conversations), so no draft is ever inserted by matching these alone.
        return uid + "/" + Uri.encode(info.packageName) + "/" + info.fieldId + "/"
                + Uri.encode(info.fieldName == null ? "" : info.fieldName) + "/" + info.inputType + "/";
    }

    String create(EditorInfo editor, int uid) {
        return scope(editor, uid) + System.currentTimeMillis() + "/" + UUID.randomUUID();
    }

    void save(String key, String words) { drafts.edit().putString(key, words).apply(); }
    String words(String key) { return drafts.getString(key, null); }
    File audio(String key) {
        String id = key.substring(key.lastIndexOf('/') + 1);
        return new File(recordings, UUID.fromString(id).toString() + ".wav");
    }

    File beginAudio(String key) {
        if (!recordings.isDirectory() && !recordings.mkdirs())
            throw new IllegalStateException("Cannot create recording directory");
        // Register the recovery path before opening the mic.
        if (!drafts.edit().putString(key, "").commit())
            throw new IllegalStateException("Cannot register recording");
        return audio(key);
    }

    static boolean inserted(String key) { return key.startsWith("inserted/"); }

    void finish(String key) {
        if (audio(key).length() <= DictationRecording.HEADER) {
            remove(key);
            return;
        }
        // Keep one completed take accessible from settings, outside the editor retry list.
        java.util.Set<String> previous = drafts.getAll().keySet();
        if (!drafts.edit().remove(key).putString("inserted/" + key, words(key)).commit()) return;
        for (String item : previous) if (inserted(item)) remove(item);
    }

    void remove(String key) {
        audio(key).delete();
        drafts.edit().remove(key).apply();
    }

    java.util.List<String> recordings() {
        java.util.List<String> keys = new java.util.ArrayList<>();
        for (String key : drafts.getAll().keySet()) {
            if (created(key) < System.currentTimeMillis() - RETENTION) remove(key);
            else if (audio(key).length() > DictationRecording.HEADER) keys.add(key);
        }
        keys.sort((a, b) -> Long.compare(audio(b).lastModified(), audio(a).lastModified()));
        return keys;
    }

    private static long created(String key) {
        int end = key.lastIndexOf('/');
        int begin = key.lastIndexOf('/', end - 1);
        try { return Long.parseLong(key.substring(begin + 1, end)); }
        catch (RuntimeException invalid) { return 0; }
    }

    String latest(EditorInfo editor, int uid) {
        String prefix = scope(editor, uid);
        String latest = null;
        long now = System.currentTimeMillis();
        boolean prune = now - lastPrune > 3_600_000 || now < lastPrune;
        SharedPreferences.Editor expired = null;
        for (String key : drafts.getAll().keySet()) {
            if (!prune && !key.startsWith(prefix)) continue;
            if (created(key) < now - RETENTION) {
                if (expired == null) expired = drafts.edit();
                expired.remove(key);
                audio(key).delete();
            } else if (key.startsWith(prefix) && (audio(key).length() > DictationRecording.HEADER
                    || !drafts.getString(key, "").isEmpty()) && (latest == null || key.compareTo(latest) > 0)) {
                latest = key;
            }
        }
        if (expired != null) expired.apply();
        if (prune) lastPrune = now;
        return latest;
    }
}
