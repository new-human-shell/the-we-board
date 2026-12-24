package org.weboard.ime;

import android.app.AlertDialog;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputBinding;
import android.view.inputmethod.InputConnection;
import android.widget.Toast;

import java.lang.ref.WeakReference;
import java.util.Objects;
import java.util.UUID;

/** Main thread only. The private activity receives a nonce, never the original editor or its text. */
final class DictationSession {
    private static WeakReference<DictationSession> active = new WeakReference<>(null);
    private final WeboardService ime;
    private final Handler main = new Handler(Looper.getMainLooper());
    private String nonce;
    private Target target;
    private String pending;
    private long deadline;
    private AlertDialog prompt;

    DictationSession(WeboardService ime) { this.ime = ime; }

    static boolean eligible(EditorInfo editor) {
        if (editor == null || editor.packageName == null || editor.packageName.isEmpty()
                || (editor.inputType & InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT
                || (editor.imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0) return false;
        int variation = editor.inputType & InputType.TYPE_MASK_VARIATION;
        if (variation == InputType.TYPE_TEXT_VARIATION_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD) return false;
        if (editor.privateImeOptions != null) {
            for (String option : editor.privateImeOptions.split(",")) {
                String value = option.trim();
                if ("org.weboard.ime.dictation".equals(value) || "nm".equals(value)
                        || "noMicrophoneKey".equals(value) || value.endsWith(".noMicrophoneKey")) return false;
            }
        }
        return true;
    }

    private static final class Target {
        final String app;
        final String field;
        final int id, type, options, uid, pid;

        Target(EditorInfo editor, InputBinding binding) {
            app = editor.packageName;
            field = editor.fieldName;
            id = editor.fieldId;
            type = editor.inputType;
            options = editor.imeOptions;
            uid = binding.getUid();
            pid = binding.getPid();
        }

        boolean matches(EditorInfo editor, InputBinding binding) {
            return eligible(editor) && binding != null && binding.getUid() == uid && binding.getPid() == pid
                    && app.equals(editor.packageName) && Objects.equals(field, editor.fieldName)
                    && id == editor.fieldId && type == editor.inputType && options == editor.imeOptions;
        }
    }

    void open() {
        EditorInfo editor = ime.getCurrentInputEditorInfo();
        InputBinding binding = ime.getCurrentInputBinding();
        if (!ime.allowsDictation() || !eligible(editor) || !ime.isInputViewShown()
                || binding == null || ime.getCurrentInputConnection() == null) return;
        DictationSession previous = active.get();
        if (previous != null) previous.close();
        active = new WeakReference<>(this);
        target = new Target(editor, binding);
        nonce = UUID.randomUUID().toString();
        expireIn(300_000);
        try {
            ime.startActivity(new Intent(ime, DictationActivity.class)
                    .putExtra(DictationActivity.EXTRA_SESSION, nonce)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK));
        } catch (RuntimeException e) {
            close();
            notifyUser("Couldn't open dictation");
        }
    }

    private void expireIn(long millis) {
        main.removeCallbacksAndMessages(null);
        deadline = SystemClock.elapsedRealtime() + millis;
        main.postDelayed(this::close, millis);
    }

    static boolean valid(String token) {
        DictationSession current = active.get();
        return current != null && token != null && token.equals(current.nonce)
                && SystemClock.elapsedRealtime() < current.deadline;
    }

    static void cancel(String token) {
        DictationSession current = active.get();
        if (current != null && token != null && token.equals(current.nonce)) current.close();
    }

    static boolean complete(String token, String words) {
        DictationSession current = active.get();
        if (current == null || !valid(token) || words == null || words.trim().isEmpty()) return false;
        current.nonce = null;
        current.pending = words;
        current.expireIn(30_000);
        // Some editors keep their connection open while the speech UI is on top.
        current.main.postDelayed(current::offer, 300);
        return true;
    }

    void onEditor(EditorInfo editor) {
        if (target == null) return;
        // Non-editing windows and our own private draft may briefly replace the original editor.
        if (editor == null || editor.inputType == InputType.TYPE_NULL
                || (ime.getPackageName().equals(editor.packageName)
                && "org.weboard.ime.dictation".equals(editor.privateImeOptions))) return;
        if (!ime.allowsDictation() || !target.matches(editor, ime.getCurrentInputBinding())) {
            boolean returning = pending != null;
            close();
            if (returning) notifyUser("Field changed. Dictation discarded.");
        } else if (pending != null) {
            main.post(this::offer);
        }
    }

    void onLeavingEditor() {
        if (prompt != null) close();
    }

    private void offer() {
        if (pending == null || prompt != null || !ime.isInputViewShown()) return;
        EditorInfo editor = ime.getCurrentInputEditorInfo();
        InputConnection connection = ime.getCurrentInputConnection();
        Target destination = target;
        if (connection == null || !ime.allowsDictation()
                || !destination.matches(editor, ime.getCurrentInputBinding())) return;
        if (SystemClock.elapsedRealtime() >= deadline) { close(); return; }
        // Android may reuse a field ID across conversations. A final tap in the visible
        // destination is mandatory, even if all metadata matches the original field.
        prompt = new AlertDialog.Builder(ime, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Insert dictation here?")
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton("Insert", (dialog, which) -> {
                    if (target != destination || prompt != dialog) return;
                    boolean allowed = pending != null && ime.isInputViewShown() && ime.allowsDictation()
                            && connection == ime.getCurrentInputConnection()
                            && editor == ime.getCurrentInputEditorInfo()
                            && destination.matches(editor, ime.getCurrentInputBinding())
                            && SystemClock.elapsedRealtime() < deadline;
                    String words = pending;
                    close();
                    if (!allowed) { notifyUser("Field changed. Dictation discarded."); return; }
                    try {
                        if (connection.commitText(words, 1)) return;
                    } catch (RuntimeException ignored) {
                        // A receiving editor can disappear during the commit. Never retry elsewhere.
                    }
                    notifyUser("Couldn't insert dictation");
                }).create();
        prompt.setOnDismissListener(dialog -> {
            if (prompt == dialog) close();
        });
        Window window = prompt.getWindow();
        window.getAttributes().token = ime.getWindow().getWindow().getDecorView().getWindowToken();
        window.setType(WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG);
        window.addFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM
                | WindowManager.LayoutParams.FLAG_SECURE);
        try { prompt.show(); }
        catch (WindowManager.BadTokenException e) { close(); }
    }

    private void notifyUser(String message) {
        Toast.makeText(ime, message, Toast.LENGTH_SHORT).show();
    }

    void close() {
        main.removeCallbacksAndMessages(null);
        if (active.get() == this) active.clear();
        target = null;
        nonce = pending = null;
        AlertDialog old = prompt;
        prompt = null;
        if (old != null) old.dismiss();
    }
}
