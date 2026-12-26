package org.weboard.ime;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.content.Context;
import android.os.Binder;
import android.os.Bundle;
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
        static BiConsumer<String, String> callback;
        @Implementation protected void __constructor__(Context context) {}
        @Implementation protected static boolean connected(Context context) { return true; }
        @Implementation protected void polish(String text, BiConsumer<String, String> completion) {
            received = text;
            callback = completion;
        }
        @Implementation protected void cancel() {}
    }

    public static class TestIme extends WeboardService {
        BaseInputConnection connection;
        EditorInfo info;
        InputBinding binding;
        boolean recovery;
        @Override public InputConnection getCurrentInputConnection() { return connection; }
        @Override public EditorInfo getCurrentInputEditorInfo() { return info; }
        @Override public InputBinding getCurrentInputBinding() { return binding; }
        @Override public boolean isInputViewShown() { return true; }
        @Override void voiceStatus(boolean cleanup, String status, boolean recover, boolean listening) {
            super.voiceStatus(cleanup, status, recover, listening);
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

    @Test public void speechEndAutomaticallyInsertsGptResultExactlyOnce() {
        ShadowSpeechRecognizer provider = tapMic();
        provider.triggerOnPartialResults(words("send the"));
        provider.triggerOnEndOfSpeech();
        provider.triggerOnResults(words("send the notes"));
        assertEquals("send the notes", Cleanup.received);
        assertEquals("", ime.text());
        Cleanup.callback.accept("Send the notes.", null);
        Cleanup.callback.accept("Duplicate.", null);
        assertEquals("Send the notes.", ime.text());
    }

    @Test public void statusStripIsPassiveAndMicFinishesTheRecording() {
        View keyboard = ime.onCreateInputView();
        View mic = visibleText(keyboard, "Voice typing with ChatGPT", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
        assertTrue(mic.performClick());
        shadowOf(Looper.getMainLooper()).idle();
        ShadowSpeechRecognizer source = shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer());
        source.triggerOnPartialResults(words("keep talking"));
        View preview = visibleText(keyboard, "keep talking", View.FIND_VIEWS_WITH_TEXT);
        assertFalse(preview.isClickable());
        assertEquals("Finish dictation", mic.getContentDescription());
        assertTrue(mic.performClick());
        source.triggerOnResults(words("keep talking"));
        Cleanup.callback.accept("Keep talking.", null);
        assertEquals("Keep talking.", ime.text());
    }

    private static View visibleText(View root, String text, int flags) {
        ArrayList<View> views = new ArrayList<>();
        root.findViewsWithText(views, text, flags);
        assertFalse(text, views.isEmpty());
        return views.get(0);
    }

    @Test public void consecutiveDictationsRespectExistingWordBoundaries() {
        tapMic().triggerOnResults(words("hello"));
        Cleanup.callback.accept("Hello.", null);
        tapMic().triggerOnResults(words("another thought"));
        Cleanup.callback.accept("Another thought.", null);
        assertEquals("Hello. Another thought.", ime.text());
    }

    @Test public void tappingAgainFinishesAndCleanupFailureInsertsOriginal() {
        ShadowSpeechRecognizer provider = tapMic();
        provider.triggerOnPartialResults(words("remember the"));
        ime.onTool("voice");
        ime.onTool("voice");
        provider.triggerOnResults(words("remember the pink bag"));
        assertEquals("remember the pink bag", Cleanup.received);
        Cleanup.callback.accept(null, "Offline");
        assertEquals("remember the pink bag", ime.text());
    }

    @Test public void providerFailureRetainsLatestNonemptyPartial() {
        ShadowSpeechRecognizer provider = tapMic();
        provider.triggerOnPartialResults(words("one"));
        provider.triggerOnPartialResults(words("one two"));
        provider.triggerOnPartialResults(words(""));
        provider.triggerOnError(SpeechRecognizer.ERROR_NETWORK);
        if (Cleanup.callback != null) Cleanup.callback.accept(null, "Offline");
        assertEquals("one two", ime.text());
    }

    @Test public void keyboardRestartOffersSavedWordsOnlyInOriginalField() {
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

    @Test public void lateGptReplyCannotTypeInAnotherConversation() {
        ShadowSpeechRecognizer provider = tapMic();
        provider.triggerOnResults(words("keep this here"));
        BiConsumer<String,String> reply = Cleanup.callback;
        assertNotNull(reply);
        ime.onFinishInput();
        ime.field("message");  // Different connection, same app and field identifiers.
        reply.accept("Late edit.", null);
        assertEquals("", ime.text());
        ime.onTool("recover_voice");
        assertEquals("keep this here", ime.text());
    }

    @Test public void gptTimeoutAutomaticallyInsertsOriginal() {
        tapMic().triggerOnResults(words("keep every word"));
        assertNotNull(Cleanup.callback);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(2));
        assertEquals("keep every word", ime.text());
        Cleanup.callback.accept("Too late.", null);
        assertEquals("keep every word", ime.text());
    }
}
