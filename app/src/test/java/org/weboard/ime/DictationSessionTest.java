package org.weboard.ime;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.content.Context;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.function.Consumer;
import android.os.Looper;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.text.InputType;
import android.view.View;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputBinding;
import android.view.inputmethod.InputConnection;

import app.optagent.DictationPlan;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowSpeechRecognizer;

/** Drive the keyboard tool, recognition callbacks and real editable connection.
 * Only the speech provider and ChatGPT service are simulated. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, shadows = {DictationSessionTest.Provider.class, DictationSessionTest.Cleanup.class},
        instrumentedPackages = {"app.optagent"})
public class DictationSessionTest {

    @Implements(SpeechRecognizer.class)
    public static class Provider extends ShadowSpeechRecognizer {
        @Implementation protected static boolean isRecognitionAvailable(Context context) { return true; }
    }

    @Implements(value = DictationPlan.class, isInAndroidSdk = false)
    public static class Cleanup {
        static String received;
        static File input;
        static BiConsumer<String, String> transcript;
        static boolean connected = true;
        static BiConsumer<String, String> callback;
        @Implementation protected void __constructor__(Context context) {}
        @Implementation protected static boolean connected(Context context) { return connected; }
        @Implementation protected void transcribe(File audio, BiConsumer<String, String> completion) {
            input = audio;
            transcript = completion;
        }
        @Implementation protected void polish(String text, BiConsumer<String, String> completion) {
            received = text;
            callback = completion;
        }
        @Implementation protected void cancel() {}
    }

    static class Microphone extends DictationRecording {
        File file;
        Consumer<Boolean> stopped;
        int stops;
        @Override void start(File f, Handler main, Consumer<Boolean> done) throws IOException {
            file = f;
            stopped = done;
            try (RandomAccessFile out = new RandomAccessFile(file, "rw")) { out.setLength(HEADER); }
        }
        void speak(int value) throws IOException {
            assertEquals(0, stops);
            try (RandomAccessFile out = new RandomAccessFile(file, "rw")) {
                out.seek(out.length());
                out.writeShort(value);
            }
        }
        @Override synchronized void stop() {
            if (stops++ == 0) stopped.accept(true);
        }
    }

    public static class TestIme extends WeboardService {
        BaseInputConnection connection;
        EditorInfo info;
        InputBinding binding;
        boolean recovery;
        Microphone mic;
        @Override DictationRecording newDictationRecording() {
            mic = new Microphone();
            return mic;
        }
        @Override public InputConnection getCurrentInputConnection() { return connection; }
        @Override public EditorInfo getCurrentInputEditorInfo() { return info; }
        @Override public InputBinding getCurrentInputBinding() { return binding; }
        @Override public boolean isInputViewShown() { return true; }
        @Override void voiceStatus(String status, boolean recover, boolean listening) {
            super.voiceStatus(status, recover, listening);
            recovery = recover;
        }
        void field(String name) {
            info = new EditorInfo();
            info.packageName = "test.writer";
            info.fieldName = name;
            info.inputType = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE;
            connection = new BaseInputConnection(new View(this), true);
            binding = new InputBinding(connection, new Binder(), 10001, 123);
            onStartInput(info, false);
        }
        String text() { return connection.getEditable().toString(); }
    }

    private ServiceController<TestIme> service;
    private TestIme ime;
    @Before public void setUp() {
        Cleanup.connected = true;
        Cleanup.input = null;
        Cleanup.transcript = null;
        Cleanup.received = null;
        Cleanup.callback = null;
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.RECORD_AUDIO);
        createKeyboard();
    }

    private void createKeyboard() {
        service = Robolectric.buildService(TestIme.class).create();
        ime = service.get();
        ime.field("message");
    }

    @After public void tearDown() { service.destroy(); }

    private ShadowSpeechRecognizer tapMic() {
        ime.onTool("voice");
        shadowOf(Looper.getMainLooper()).idle();
        SpeechRecognizer recognizer = ShadowSpeechRecognizer.getLatestSpeechRecognizer();
        assertNotNull("Mic tap must start the recognizer", recognizer);
        ShadowSpeechRecognizer provider = shadowOf(recognizer);
        assertTrue(provider.getLastRecognizerIntent().getBooleanExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false));
        return provider;
    }

    private static Bundle words(String text) {
        Bundle bundle = new Bundle();
        bundle.putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, new ArrayList<>(List.of(text)));
        return bundle;
    }

    @Test public void aSingleTakeRetainsSpeechAcrossPausesUntilExplicitStop() throws Exception {
        ime.onTool("voice");
        ime.mic.speak(0x1111);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(4));
        ime.mic.speak(0x2222);
        assertEquals(0, ime.mic.stops);
        assertNull(Cleanup.input);
        ime.onTool("voice");
        ime.onTool("voice");
        assertEquals(1, ime.mic.stops);
        byte[] wave = java.nio.file.Files.readAllBytes(Cleanup.input.toPath());
        assertEquals(48, wave.length);
        assertArrayEquals(new byte[]{17, 17, 34, 34}, java.util.Arrays.copyOfRange(wave, 44, 48));
        Cleanup.transcript.accept("first thought another thought", null);
        assertEquals("first thought another thought", Cleanup.received);
        Cleanup.callback.accept("First thought. Another thought.", null);
        Cleanup.callback.accept("Duplicate.", null);
        assertEquals("First thought. Another thought.", ime.text());
        assertTrue(Cleanup.input.exists());
        assertFalse(ime.recovery);
        DictationDrafts drafts = new DictationDrafts(ime);
        String saved = drafts.recordings().get(0);
        assertEquals("first thought another thought", drafts.words(saved));
    }

    @Test public void ordinaryMicHasNoGptBadgeAndStatusIsPassive() throws Exception {
        View keyboard = ime.onCreateInputView();
        ArrayList<View> badges = new ArrayList<>();
        keyboard.findViewsWithText(badges, "GPT", View.FIND_VIEWS_WITH_TEXT);
        assertTrue(badges.isEmpty());
        View mic = visibleText(keyboard, "Voice typing", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
        assertTrue(mic.performClick());
        ime.mic.speak(12);
        View preview = visibleText(keyboard, "Recording", View.FIND_VIEWS_WITH_TEXT);
        assertFalse(preview.isClickable());
        assertEquals("Finish dictation", mic.getContentDescription());
        assertTrue(mic.performClick());
        Cleanup.transcript.accept("keep talking", null);
        Cleanup.callback.accept("Keep talking.", null);
        assertEquals("Keep talking.", ime.text());
    }

    private static View visibleText(View root, String text, int flags) {
        ArrayList<View> views = new ArrayList<>();
        root.findViewsWithText(views, text, flags);
        assertFalse(text, views.isEmpty());
        return views.get(0);
    }

    private void recordedAndStopped() throws Exception {
        ime.onTool("voice");
        ime.mic.speak(123);
        ime.onTool("voice");
    }

    @Test public void consecutiveTakesKeepWordBoundaries() throws Exception {
        recordedAndStopped();
        File first = Cleanup.input;
        Cleanup.transcript.accept("hello", null);
        Cleanup.callback.accept("Hello.", null);
        recordedAndStopped();
        Cleanup.transcript.accept("another thought", null);
        Cleanup.callback.accept("Another thought.", null);
        assertEquals("Hello. Another thought.", ime.text());
        assertFalse(first.exists());
        assertTrue(Cleanup.input.exists());
    }

    @Test public void cleanupFailureInsertsOriginalTranscript() throws Exception {
        recordedAndStopped();
        Cleanup.transcript.accept("keep the pink bag", null);
        Cleanup.callback.accept(null, "Offline");
        assertEquals("keep the pink bag", ime.text());
    }

    @Test public void transcriptionFailureCanRetrySameAudioAfterKeyboardRestart() throws Exception {
        recordedAndStopped();
        File file = Cleanup.input;
        Cleanup.transcript.accept(null, "Model unavailable");
        assertTrue(file.exists());
        assertTrue(ime.recovery);
        service.destroy();
        createKeyboard();
        ime.onTool("recover_voice");
        assertEquals(file, Cleanup.input);
        Cleanup.transcript.accept("recovered", null);
        Cleanup.callback.accept("Recovered.", null);
        assertEquals("Recovered.", ime.text());
        assertTrue(file.exists());
        assertFalse(ime.recovery);
    }

    @Test public void closingKeyboardStopsCaptureAndRequiresExplicitRecovery() throws Exception {
        ime.onTool("voice");
        ime.mic.speak(123);
        ime.onFinishInput();
        assertNull(Cleanup.input);
        assertEquals(1, ime.mic.stops);
        service.destroy();
        createKeyboard();
        ime.field("other");
        ime.onTool("recover_voice");
        assertNull(Cleanup.input);
        ime.field("message");
        assertTrue(ime.recovery);
        ime.onTool("recover_voice");
        assertNotNull(Cleanup.input);
    }

    @Test public void providerFailureRetainsLatestNonemptyPartial() {
        Cleanup.connected = false;
        ShadowSpeechRecognizer provider = tapMic();
        provider.triggerOnPartialResults(words("one"));
        provider.triggerOnPartialResults(words("one two"));
        provider.triggerOnPartialResults(words(""));
        provider.triggerOnError(SpeechRecognizer.ERROR_NETWORK);
        if (Cleanup.callback != null) Cleanup.callback.accept(null, "Offline");
        assertEquals("one two", ime.text());
    }

    @Test public void keyboardRestartOffersSavedWordsOnlyInOriginalField() {
        Cleanup.connected = false;
        ShadowSpeechRecognizer provider = tapMic();
        provider.triggerOnPartialResults(words("words already heard"));
        ime.onFinishInput();
        service.destroy();
        createKeyboard();
        ime.field("other");
        ime.onTool("recover_voice");
        assertFalse(ime.recovery);
        assertEquals("", ime.text());
        ime.field("message");
        assertTrue(ime.recovery);
        assertEquals("", ime.text());
        ime.onTool("recover_voice");
        ime.onTool("recover_voice");
        assertEquals("words already heard", ime.text());
    }

    @Test public void lateGptReplyCannotTypeInAnotherConversation() throws Exception {
        recordedAndStopped();
        Cleanup.transcript.accept("keep this here", null);
        BiConsumer<String,String> reply = Cleanup.callback;
        assertNotNull(reply);
        ime.onFinishInput();
        ime.field("message");  // Different connection, same app and field identifiers.
        reply.accept("Late edit.", null);
        assertEquals("", ime.text());
        ime.onTool("recover_voice");
        assertEquals("keep this here", ime.text());
    }

    @Test public void gptTimeoutAutomaticallyInsertsOriginal() throws Exception {
        recordedAndStopped();
        Cleanup.transcript.accept("keep every word", null);
        assertNotNull(Cleanup.callback);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(2));
        assertEquals("keep every word", ime.text());
        Cleanup.callback.accept("Too late.", null);
        assertEquals("keep every word", ime.text());
    }
}
