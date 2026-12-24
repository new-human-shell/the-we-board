package org.weboard.ime;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.text.InputType;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputBinding;
import android.view.inputmethod.InputConnection;
import android.widget.Toast;

import app.optagent.DictationPlan;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Objects;
import java.util.UUID;

/** Lives on the IME main thread. Only the recognition result can go to cleanup. */
final class DictationSession {
    static final String CLEANUP = "dictation_chatgpt";
    enum Step { IDLE, PERMISSION, EXTERNAL, HELP, RETURNING, LISTENING, CLEANING, RECOVER }
    private static WeakReference<DictationSession> active = new WeakReference<>(null);
    private final WeboardService ime;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Step step = Step.IDLE;
    private String nonce, original;
    private Target target;
    private DictationPlan cleanup;
    private SpeechRecognizer recognizer;
    private long deadline;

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
        final InputConnection connection;
        final EditorInfo original;
        final String app;
        final String field;
        final int id, type, options, uid, pid;

        Target(EditorInfo editor, InputBinding binding, InputConnection connection) {
            this.connection = connection;
            original = editor;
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

    private boolean allowed(EditorInfo info) {
        return ime.allowsDictation() && eligible(info) && ime.getCurrentInputBinding() != null
                && ime.getCurrentInputConnection() != null;
    }

    private boolean sameField() {
        EditorInfo info = ime.getCurrentInputEditorInfo();
        return target != null && allowed(info) && ime.isInputViewShown()
                && target.matches(info, ime.getCurrentInputBinding());
    }

    // A conversation may reuse field IDs. Never automatically adopt a new
    // connection, even when its app, ID and EditorInfo values are identical.
    private boolean exact() {
        return sameField() && target.original == ime.getCurrentInputEditorInfo()
                && target.connection == ime.getCurrentInputConnection();
    }

    private boolean enabled() {
        return ime.cleanDictation() && DictationPlan.connected(ime);
    }

    private void render() {
        boolean retry = step == Step.RECOVER && sameField();
        String status = switch (step) {
            case LISTENING -> cleanup != null ? "Listening · ChatGPT · Tap to cancel" : "Listening · Tap to cancel";
            case CLEANING -> "ChatGPT cleanup · Tap to cancel";
            case RECOVER -> retry ? "Tap to insert original words here" : null;
            default -> null;
        };
        ime.voiceStatus(ime.allowsDictation() && enabled(), status, retry);
    }

    void open() {
        if (step != Step.IDLE && step != Step.RECOVER) {
            if (original != null) hold("Cleanup canceled. Your words are available for one minute.");
            else { close(); notifyUser("Dictation canceled."); }
            return;
        }
        EditorInfo editor = ime.getCurrentInputEditorInfo();
        if (!allowed(editor) || !ime.isInputViewShown()) return;
        DictationSession prior = active.get();
        if (prior != null) prior.close();
        active = new WeakReference<>(this);
        target = new Target(editor, ime.getCurrentInputBinding(), ime.getCurrentInputConnection());
        cleanup = enabled() ? new DictationPlan(ime) : null;
        try {
            if (!SpeechRecognizer.isRecognitionAvailable(ime)) {
                activity(Step.EXTERNAL);
            } else if (ime.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                activity(Step.PERMISSION);
            } else {
                listen();
            }
        } catch (RuntimeException unavailable) {
            activity(Step.HELP);
        }
    }

    static Intent speechIntent() {
        return new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
    }

    private void activity(Step next) {
        stopRecognizer();
        step = next;
        nonce = UUID.randomUUID().toString();
        expire(120_000);
        render();
        try {
            ime.startActivity(new Intent(ime, DictationActivity.class)
                    .putExtra(DictationActivity.EXTRA_SESSION, nonce)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK));
        } catch (RuntimeException e) {
            close();
            notifyUser("Check microphone and speech settings in Android, then tap the mic.");
        }
    }

    static Step operation(String token) {
        DictationSession s = active.get();
        return s != null && token != null && token.equals(s.nonce)
                && SystemClock.elapsedRealtime() < s.deadline ? s.step : Step.IDLE;
    }

    static void cancel(String token) {
        if (operation(token) != Step.IDLE) active.get().close();
    }

    static void returned(String token, String words) {
        Step operation = operation(token);
        if (operation != Step.PERMISSION && operation != Step.EXTERNAL) return;
        DictationSession s = active.get();
        s.nonce = null;
        s.original = words;
        s.step = Step.RETURNING;
        s.expire(5_000);
        // Permission and legacy speech activities may finish before the keyboard is visible.
        s.main.postDelayed(s::resume, 250);
    }

    private void resume() {
        if (step != Step.RETURNING || !ime.isInputViewShown() || !sameField()) return;
        if (!exact()) {
            if (original != null) hold("The field reopened. Tap the strip to use your words here.");
            else { close(); notifyUser("Microphone ready. Tap the mic in the original field."); }
        } else if (original != null) recognized(original);
        else listen();
    }

    private void listen() {
        if (!exact()) { close(); return; }
        step = Step.LISTENING;
        expire(90_000);
        render();
        try {
            SpeechRecognizer source = SpeechRecognizer.createSpeechRecognizer(ime);
            recognizer = source;
            source.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle params) {}
                @Override public void onBeginningOfSpeech() {}
                @Override public void onRmsChanged(float rms) {}
                @Override public void onBufferReceived(byte[] buffer) {}
                @Override public void onEndOfSpeech() {}
                @Override public void onPartialResults(Bundle partial) {}
                @Override public void onEvent(int event, Bundle params) {}
                @Override public void onResults(Bundle result) {
                    if (recognizer != source || step != Step.LISTENING) return;
                    String phrase = first(result, SpeechRecognizer.RESULTS_RECOGNITION);
                    stopRecognizer();
                    if (phrase == null) { close(); notifyUser("No words heard. Tap the mic to retry."); }
                    else recognized(phrase);
                }
                @Override public void onError(int error) {
                    if (recognizer != source || step != Step.LISTENING) return;
                    if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                        activity(Step.HELP);
                    } else if (error == SpeechRecognizer.ERROR_CLIENT && exact()) {
                        activity(Step.EXTERNAL);
                    } else {
                        close();
                        notifyUser(error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                                ? "No words heard. Tap the mic to retry." : "Voice typing stopped. Tap the mic to retry.");
                    }
                }
            });
            source.startListening(speechIntent());
        } catch (SecurityException blocked) {
            activity(Step.HELP);
        } catch (RuntimeException unavailable) {
            activity(Step.EXTERNAL);
        }
    }

    static String first(Bundle result, String key) {
        try {
            ArrayList<String> list = result == null ? null : result.getStringArrayList(key);
            String first = list == null || list.isEmpty() ? null : list.get(0);
            return first == null || first.trim().isEmpty() ? null : first.trim();
        } catch (RuntimeException invalid) { return null; }
    }

    private void recognized(String text) {
        original = text;
        if (!exact()) { hold("Field changed. Return to the original field within one minute."); return; }
        if (cleanup == null || !ime.cleanDictation()) { insert(text, null); return; }
        step = Step.CLEANING;
        expire(45_000);
        render();
        DictationPlan request = cleanup;
        try {
            request.polish(text, (reply, error) -> {
                if (step != Step.CLEANING || cleanup != request) return;
                if (error != null || reply == null || reply.trim().isEmpty() || !ime.cleanDictation()) {
                    insert(original, "ChatGPT cleanup unavailable. Inserted your original words.");
                } else insert(reply, null);
            });
        } catch (RuntimeException unavailable) {
            insert(original, "ChatGPT cleanup unavailable. Inserted your original words.");
        }
    }

    private void insert(String words, String notice) {
        if (SystemClock.elapsedRealtime() >= deadline || !exact()) {
            hold("Field changed. Return to the original field within one minute.");
            return;
        }
        if ((target.type & InputType.TYPE_TEXT_FLAG_MULTI_LINE) == 0) {
            words = words.replaceAll("[\\r\\n\\u2028\\u2029]+", " ");
        }
        if (words.trim().isEmpty()) { hold("No usable edit. Tap the strip to use your original words."); return; }
        InputConnection connection = target.connection;
        // Clear before the call. A synchronous editor restart cannot double-commit.
        String saved = original;
        Target prior = target;
        close();
        try {
            if (connection.commitText(words, 1)) {
                if (notice != null) notifyUser(notice);
                return;
            }
        } catch (RuntimeException ignored) {}
        if (step == Step.IDLE) {
            target = prior;
            original = saved;
            hold("Couldn’t insert. Tap the strip to retry in the original field.");
        }
    }

    // Only a new, explicit tap in the matching visible field may recover a
    // disconnected draft. Never carry its contents in an intent or clipboard.
    void recover() {
        if (step != Step.RECOVER || !sameField() || original == null) return;
        if (SystemClock.elapsedRealtime() >= deadline) { close(); return; }
        target = new Target(ime.getCurrentInputEditorInfo(), ime.getCurrentInputBinding(),
                ime.getCurrentInputConnection());
        insert(original, null);
    }

    private void hold(String message) {
        if (original == null) { close(); return; }
        release();
        step = Step.RECOVER;
        active = new WeakReference<>(this);
        expire(60_000);
        render();
        notifyUser(message);
    }

    void onEditor(EditorInfo editor) {
        if (step == Step.LISTENING || step == Step.CLEANING) {
            if (!exact()) onLeavingEditor();
        } else if (step == Step.RETURNING) main.post(this::resume);
        render();
    }

    void onLeavingEditor() {
        if (step == Step.LISTENING) close();
        else if (step == Step.CLEANING) hold("Dictation paused. Return to the original field within one minute.");
    }

    void preferencesChanged() {
        if (!ime.allowsDictation()) close();
        else if (step == Step.CLEANING && !ime.cleanDictation()) hold("Cleanup disabled. Tap to insert your words.");
        else render();
    }

    private void expire(long millis) {
        main.removeCallbacksAndMessages(null);
        deadline = SystemClock.elapsedRealtime() + millis;
        main.postDelayed(() -> {
            if (step == Step.CLEANING && exact()) {
                // The request timed out while the same editor stayed active.
                deadline = SystemClock.elapsedRealtime() + 1000;
                insert(original, "ChatGPT timed out. Inserted your original words.");
            } else if (step != Step.RECOVER && original != null) {
                hold("Return to the original field within one minute to recover your words.");
            } else {
                boolean timeout = step == Step.LISTENING;
                close();
                if (timeout) notifyUser("Voice typing timed out. Tap the mic to retry.");
            }
        }, millis);
    }

    private void stopRecognizer() {
        SpeechRecognizer old = recognizer;
        recognizer = null;
        if (old == null) return;
        try { old.cancel(); } catch (RuntimeException ignored) {}
        try { old.destroy(); } catch (RuntimeException ignored) {}
    }

    private void release() {
        main.removeCallbacksAndMessages(null);
        stopRecognizer();
        DictationPlan request = cleanup;
        cleanup = null;
        if (request != null) request.cancel();
        nonce = null;
    }

    void close() {
        release();
        if (active.get() == this) active.clear();
        step = Step.IDLE;
        target = null;
        original = null;
        render();
    }

    private void notifyUser(String message) {
        Toast.makeText(ime, message, Toast.LENGTH_LONG).show();
    }
}
