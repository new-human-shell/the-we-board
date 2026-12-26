package org.weboard.ime;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.view.inputmethod.EditorInfo;

import java.util.UUID;

/** Only uninserted speech is kept, in app-private storage excluded from backups. */
final class DictationDrafts {
    private static final long RETENTION = 7L * 24 * 60 * 60 * 1000;
    private final SharedPreferences drafts;
    private long lastPrune;

    DictationDrafts(Context context) {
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
    void remove(String key) { drafts.edit().remove(key).apply(); }

    String latest(EditorInfo editor, int uid) {
        String prefix = scope(editor, uid);
        String latest = null;
        long now = System.currentTimeMillis();
        boolean prune = now - lastPrune > 3_600_000 || now < lastPrune;
        SharedPreferences.Editor expired = null;
        for (String key : drafts.getAll().keySet()) {
            if (!prune && !key.startsWith(prefix)) continue;
            int end = key.lastIndexOf('/');
            int begin = key.lastIndexOf('/', end - 1);
            long created;
            try { created = Long.parseLong(key.substring(begin + 1, end)); }
            catch (RuntimeException invalid) { created = 0; }
            if (created < now - RETENTION) {
                if (expired == null) expired = drafts.edit();
                expired.remove(key);
            } else if (key.startsWith(prefix) && (latest == null || key.compareTo(latest) > 0)) {
                latest = key;
            }
        }
        if (expired != null) expired.apply();
        if (prune) lastPrune = now;
        return latest;
    }
}
