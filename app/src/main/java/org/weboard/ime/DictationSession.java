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

import java.io.File;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Objects;
import java.util.UUID;

/** Lives on the IME main thread. Only the recognition result can go to cleanup. */
final class DictationSession {
    static final String CLEANUP = "dictation_chatgpt";
    enum Step { IDLE, PERMISSION, EXTERNAL, HELP, RETURNING, LISTENING, RECORDING, FINISHING, TRANSCRIBING, CLEANING, INSERTING }
    private static WeakReference<DictationSession> active = new WeakReference<>(null);
    private final WeboardService ime;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Step step = Step.IDLE;
    private String nonce, original, draftKey;
    private boolean detached;
    private DictationDrafts drafts;
    private Target target;
    private DictationPlan cleanup;
    private SpeechRecognizer recognizer;
    private long deadline;
    private DictationRecording recording;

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

    // A conversation may reuse field IDs. Once speech has been captured, never
    // automatically insert into a new connection, even with identical metadata.
    private boolean exact() {
        return sameField() && target.original == ime.getCurrentInputEditorInfo()
                && target.connection == ime.getCurrentInputConnection();
    }

    private boolean enabled() {
        return ime.cleanDictation() && DictationPlan.connected(ime);
    }

    private DictationDrafts drafts() {
        if (drafts == null) drafts = new DictationDrafts(ime);
        return drafts;
    }

    private String pending() {
        EditorInfo editor = ime.getCurrentInputEditorInfo();
        if (!allowed(editor) || !ime.isInputViewShown()) return null;
        return drafts().latest(editor, ime.getCurrentInputBinding().getUid());
    }

    private void render() {
        String saved = step == Step.IDLE ? pending() : null;
        boolean recover = saved != null;
        String status = switch (step) {
            case LISTENING -> original == null ? "Listening…" : original;
            case RECORDING -> "Recording · Tap stop to finish";
            case TRANSCRIBING -> "Transcribing…";
            case FINISHING -> "Finishing dictation…";
            case CLEANING -> "Finishing dictation…";
            default -> !recover ? null : drafts().words(saved).isEmpty()
                    ? "Retry saved recording" : "Insert saved dictation";
        };
        // Hide previews immediately if a different editor takes focus.
        if (step != Step.IDLE && (!exact() || detached)) {
            status = step == Step.FINISHING && allowed(ime.getCurrentInputEditorInfo())
                    ? "Finishing dictation…" : null;
        }
        ime.voiceStatus(status, recover, step == Step.LISTENING || step == Step.RECORDING);
    }

    void open() {
        if (step == Step.RECORDING) {
            finishRecording();
            return;
        }
        if (step == Step.LISTENING) {
            finishListening(true);
            return;
        }
        if (step != Step.IDLE) return;
        EditorInfo editor = ime.getCurrentInputEditorInfo();
        if (!allowed(editor) || !ime.isInputViewShown()) return;
        DictationSession prior = active.get();
        if (prior != null && prior != this) prior.close();
        active = new WeakReference<>(this);
        target = new Target(editor, ime.getCurrentInputBinding(), ime.getCurrentInputConnection());
        draftKey = drafts().create(editor, target.uid);
        cleanup = enabled() ? new DictationPlan(ime) : null;
        try {
            if (cleanup == null && !SpeechRecognizer.isRecognitionAvailable(ime)) {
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
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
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
        if (words != null) s.checkpoint(words);
        s.step = Step.RETURNING;
        s.expire(5_000);
        // Permission and legacy speech activities may finish before the keyboard is visible.
        s.main.postDelayed(s::resume, 250);
    }

    private void resume() {
        if (step != Step.RETURNING || !ime.isInputViewShown() || !sameField()) return;
        if (original != null) {
            if (exact()) recognized(original);
            else close();
        } else {
            // The permission dialog can recreate the binding. No speech has been
            // captured yet; begin listening at the now-visible matching field.
            target = new Target(ime.getCurrentInputEditorInfo(), ime.getCurrentInputBinding(),
                    ime.getCurrentInputConnection());
            listen();
        }
    }

    private void listen() {
        if (!exact()) { close(); return; }
        if (cleanup != null) {
            record();
            return;
        }
        step = Step.LISTENING;
        expire(15 * 60_000);
        render();
        try {
            SpeechRecognizer source = SpeechRecognizer.createSpeechRecognizer(ime);
            recognizer = source;
            source.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle params) {}
                @Override public void onBeginningOfSpeech() {}
                @Override public void onRmsChanged(float rms) {}
                @Override public void onBufferReceived(byte[] buffer) {}
                private boolean current() {
                    return recognizer == source && (step == Step.LISTENING || step == Step.FINISHING);
                }
                @Override public void onEndOfSpeech() {
                    if (current() && step == Step.LISTENING) finishListening(false);
                }
                @Override public void onPartialResults(Bundle partial) {
                    if (!current()) return;
                    String words = first(partial, SpeechRecognizer.RESULTS_RECOGNITION);
                    if (words != null && !words.equals(original)) {
                        checkpoint(words);
                        render();
                    }
                }
                @Override public void onEvent(int event, Bundle params) {}
                @Override public void onResults(Bundle result) {
                    if (!current()) return;
                    String words = first(result, SpeechRecognizer.RESULTS_RECOGNITION);
                    completeRecognition(words);
                }
                @Override public void onError(int error) {
                    if (!current()) return;
                    if (original != null || step == Step.FINISHING) {
                        completeRecognition(null);
                        return;
                    }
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

    private void record() {
        // No recognition session owns the mic. Pauses, provider endpoints and
        // backend latency cannot stop this stream. Only Stop or leaving the
        // editor closes it, and the private audio survives an interrupted IME.
        main.removeCallbacksAndMessages(null);
        DictationRecording source = ime.newDictationRecording();
        recording = source;
        step = Step.RECORDING;
        try {
            File file = drafts().beginAudio(draftKey);
            source.start(file, main, success -> {
                if (recording != source) return;
                recording = null;
                if (file.length() <= DictationRecording.HEADER) {
                    drafts().remove(draftKey);
                    close();
                    notifyUser("No audio recorded. Check microphone access and try again.");
                } else if (detached || !exact() || !success || !ime.cleanDictation()) {
                    close();
                    if (!success) notifyUser("Recording stopped. Your audio is saved.");
                } else transcribe(file);
            });
            render();
        } catch (IOException | RuntimeException unavailable) {
            if (drafts().audio(draftKey).length() <= DictationRecording.HEADER) drafts().remove(draftKey);
            close();
            notifyUser("Couldn’t start recording. Check microphone access and available storage.");
        }
    }

    private void finishRecording() {
        if (step != Step.RECORDING || recording == null) return;
        step = Step.FINISHING;
        recording.stop();
        render();
    }

    private void transcribe(File file) {
        step = Step.TRANSCRIBING;
        DictationPlan request = cleanup;
        render();
        try {
            DictationRecording.repair(file);
            request.transcribe(file, (text, error) -> {
                if (step != Step.TRANSCRIBING || cleanup != request) return;
                if (text == null || text.trim().isEmpty() || error != null) {
                    close();
                    notifyUser("Transcription failed. Retry the saved recording or export it in Voice typing settings.");
                } else recognized(text.trim());
            });
        } catch (IOException | RuntimeException unavailable) {
            close();
            notifyUser("Recording saved. Retry here or export it in Voice typing settings.");
        }
    }

    static String first(Bundle result, String key) {
        try {
            ArrayList<String> list = result == null ? null : result.getStringArrayList(key);
            String first = list == null || list.isEmpty() ? null : list.get(0);
            return first == null || first.trim().isEmpty() ? null : first.trim();
        } catch (RuntimeException invalid) { return null; }
    }

    private void checkpoint(String text) {
        original = text;
        drafts().save(draftKey, text);
    }

    private void finishListening(boolean requestStop) {
        if (step != Step.LISTENING) return;
        step = Step.FINISHING;
        expire(12_000);
        render();
        if (requestStop && recognizer != null) {
            try { recognizer.stopListening(); }
            catch (RuntimeException unavailable) { completeRecognition(null); }
        }
    }

    private void completeRecognition(String words) {
        stopRecognizer();
        if (words == null) words = original;
        if (words == null) {
            close();
            if (ime.isInputViewShown()) notifyUser("No words heard. Tap the mic to retry.");
        } else recognized(words);
    }

    private void recognized(String text) {
        checkpoint(text);
        if (detached || !exact()) { close(); return; }
        if (cleanup == null || !ime.cleanDictation()) { insert(text); return; }
        step = Step.CLEANING;
        expire(45_000);
        render();
        DictationPlan request = cleanup;
        try {
            request.polish(text, (reply, error) -> {
                if (step != Step.CLEANING || cleanup != request) return;
                if (error != null || reply == null || reply.trim().isEmpty() || !ime.cleanDictation())
                    insert(original);
                else insert(reply);
            });
        } catch (RuntimeException unavailable) {
            insert(original);
        }
    }

    private void insert(String words) {
        if (!exact() || detached) { close(); return; }
        if ((target.type & InputType.TYPE_TEXT_FLAG_MULTI_LINE) == 0) {
            words = words.replaceAll("[\\r\\n\\u2028\\u2029]+", " ");
        }
        InputConnection connection = target.connection;
        String key = draftKey;
        // Mark this before calling the editor: a synchronous restart or second
        // callback must not insert it twice. Keep the disk copy until success.
        step = Step.INSERTING;
        boolean inserted = false;
        try { inserted = ime.commitDictation(connection, words); }
        catch (RuntimeException ignored) {}
        if (inserted) drafts().finish(key);
        close();
        if (!inserted) notifyUser("Your words are saved. Tap Insert saved dictation to retry.");
    }

    void recover() {
        if (step != Step.IDLE) return;
        String key = pending();
        if (key == null) return;
        String words = drafts().words(key);
        if (words == null) return;
        target = new Target(ime.getCurrentInputEditorInfo(), ime.getCurrentInputBinding(),
                ime.getCurrentInputConnection());
        draftKey = key;
        if (!words.isEmpty()) {
            insert(words);
        } else if (enabled()) {
            cleanup = new DictationPlan(ime);
            active = new WeakReference<>(this);
            transcribe(drafts().audio(key));
        } else {
            close();
            notifyUser("Enable connected voice typing to retry, or export the audio in Voice typing settings.");
        }
    }

    void onEditor(EditorInfo editor) {
        if ((step == Step.LISTENING || step == Step.RECORDING || step == Step.FINISHING
                || step == Step.TRANSCRIBING || step == Step.CLEANING) && !exact()) {
            onLeavingEditor();
        } else if (step == Step.RETURNING) main.post(this::resume);
        render();
    }

    void onLeavingEditor() {
        if (recording != null) {
            detached = true;
            finishRecording();
        } else if (step == Step.LISTENING || step == Step.FINISHING) {
            detached = true;
            // Give the provider time to finalize the last syllables even though
            // the connection is gone; any result stays a recoverable draft.
            finishListening(true);
        } else if (step == Step.TRANSCRIBING || step == Step.CLEANING) close();
    }

    void preferencesChanged() {
        if (!ime.allowsDictation() || ((recording != null || step == Step.TRANSCRIBING) && !ime.cleanDictation())) close();
        else if (step == Step.CLEANING && !ime.cleanDictation()) insert(original);
        else render();
    }

    private void expire(long millis) {
        main.removeCallbacksAndMessages(null);
        deadline = SystemClock.elapsedRealtime() + millis;
        main.postDelayed(() -> {
            if (step == Step.LISTENING) finishListening(true);
            else if (step == Step.FINISHING) completeRecognition(null);
            else if (step == Step.CLEANING) insert(original);
            else close();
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
        if (recording != null) {
            DictationRecording previous = recording;
            recording = null;
            previous.stop();
        }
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
        draftKey = null;
        detached = false;
        render();
    }

    private void notifyUser(String message) {
        Toast.makeText(ime, message, Toast.LENGTH_LONG).show();
    }
}
