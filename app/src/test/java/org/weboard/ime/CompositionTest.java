package org.weboard.ime;

import android.content.Context;
import android.os.SystemClock;
import android.os.Vibrator;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.Selection;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;

import org.weboard.core.Candidate;
import org.weboard.core.Entry;
import org.weboard.core.SuggestionLanguages;
import org.weboard.core.SuggestionLanguages.Input;
import org.weboard.core.SuggestionLanguages.Output;
import org.weboard.ime.data.DictionaryRepository;
import org.weboard.ime.data.ClipboardHistory;
import org.weboard.ime.data.ImePreferences;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.Shadows;
import org.robolectric.shadows.ShadowVibrator;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

/** Runs the actual IME against Android's editable InputConnection implementation. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class CompositionTest {
    public static class TestIme extends WeboardService {
        InputConnection connection;
        EditorInfo info;
        int presses;
        @Override public void onKeyPress(int sound) { presses++; super.onKeyPress(sound); }
        @Override public InputConnection getCurrentInputConnection() { return connection; }
        @Override public EditorInfo getCurrentInputEditorInfo() { return info; }
    }

    private ServiceController<TestIme> controller;
    private TestIme ime;
    private BaseInputConnection connection;
    private ImePreferences preferences;
    private DictionaryRepository repository;
    private int editorAction;
    private int commits;
    private int composingCalls;
    private int capsRequests;

    @Before public void create() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        preferences = new ImePreferences(context);
        preferences.shared().edit().clear().commit();
        Field singleton = DictionaryRepository.class.getDeclaredField("instance");
        singleton.setAccessible(true);
        singleton.set(null, null);
        context.deleteFile("dictionary.txt");
        context.getSharedPreferences("weboard_usage", Context.MODE_PRIVATE).edit().clear().commit();
        repository = DictionaryRepository.get(context);
        controller = Robolectric.buildService(TestIme.class).create();
        ime = controller.get();
        connection = new BaseInputConnection(new View(context), true) {
            @Override public boolean setComposingText(CharSequence text, int cursor) {
                composingCalls++;
                return super.setComposingText(text, cursor);
            }
            @Override public boolean commitText(CharSequence text, int cursor) {
                commits++;
                return super.commitText(text, cursor);
            }
            @Override public int getCursorCapsMode(int flags) {
                capsRequests++;
                return super.getCursorCapsMode(flags);
            }
            @Override public boolean performEditorAction(int action) { editorAction = action; return true; }
        };
        ime.connection = connection;
        ime.info = new EditorInfo();
        ime.info.inputType = InputType.TYPE_CLASS_TEXT;
        ime.info.imeOptions = EditorInfo.IME_ACTION_NONE;
        ime.onStartInput(ime.info, false);
        drain();
    }

    @After public void destroy() {
        if (controller != null) controller.destroy();
    }

    private void drain() throws Exception {
        Field field = WeboardService.class.getDeclaredField("worker");
        field.setAccessible(true);
        ExecutorService executor = (ExecutorService) field.get(ime);
        executor.submit(() -> { }).get(10, TimeUnit.SECONDS);
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        executor.submit(() -> { }).get(10, TimeUnit.SECONDS);
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
    }

    @SuppressWarnings("unchecked") private List<Candidate> candidates() throws Exception {
        drain();
        Field field = WeboardService.class.getDeclaredField("candidates");
        field.setAccessible(true);
        return (List<Candidate>) field.get(ime);
    }

    private String text() { return connection.getEditable().toString(); }
    private void assertPlain() {
        Editable content = connection.getEditable();
        assertEquals(0, composingCalls);
        assertEquals(-1, BaseInputConnection.getComposingSpanStart(content));
        assertEquals(0, content.getSpans(0, content.length(), android.text.style.UnderlineSpan.class).length);
    }

    private void type(String text) {
        text.codePoints().forEach(cp -> {
            ime.onText(new String(Character.toChars(cp)));
            assertPlain();
        });
    }

    @Test @Config(sdk = {28, 35})
    public void plainTypingSurvivesDelayedSelectionReportsAndCorrectionUndo() throws Exception {
        ime.info.initialSelStart = ime.info.initialSelEnd = 0;
        ime.onStartInput(ime.info, false);
        type("teh");
        ime.onUpdateSelection(0, 0, 1, 1, -1, -1);
        ime.onUpdateSelection(1, 1, 3, 3, -1, -1);
        assertEquals("the", candidates().get(0).output);
        ime.onSpace();
        assertEquals("the ", text());
        ime.onUpdateSelection(3, 3, 4, 4, -1, -1);
        ime.onBackspace();
        assertPlain();
        assertEquals("teh", text());
        ime.onUpdateSelection(4, 4, 3, 3, -1, -1);
        ime.onBackspace();
        assertPlain();
        assertEquals("te", text());
        ime.onUpdateSelection(3, 3, 2, 2, -1, -1);
        type("h");
        ime.onCandidate(candidates().get(0));
        assertEquals("the ", text());
        assertPlain();
    }

    @Test public void delayedBackspaceAndRetypeKeepTheCorrectReading() throws Exception {
        ime.info.initialSelStart = ime.info.initialSelEnd = 0;
        ime.onStartInput(ime.info, false);
        type("te");
        ime.onBackspace();
        type("e");
        ime.onUpdateSelection(0, 0, 1, 1, -1, -1);
        ime.onUpdateSelection(1, 1, 2, 2, -1, -1);
        ime.onUpdateSelection(2, 2, 1, 1, -1, -1);
        ime.onUpdateSelection(1, 1, 2, 2, -1, -1);
        type("h");
        assertEquals("the", candidates().get(0).output);
        ime.onSpace();
        assertEquals("the ", text());
        assertPlain();
    }

    @Test public void quickSpaceCanUseSpellingWhileMappingRankingIsBusy() throws Exception {
        type("te");
        drain();
        // The dictionary worker takes this lock for the usage snapshot. Hold it
        // until Space to exercise a completed spelling with the grid still pending.
        synchronized (repository) {
            type("h");
            Field field = WeboardService.class.getDeclaredField("pendingWords");
            field.setAccessible(true);
            ((Future<?>) field.get(ime)).get(5, TimeUnit.SECONDS);
            ime.onSpace();
            assertEquals("the ", text());
        }
        drain();
        assertTrue(candidates().stream().noneMatch(c -> c.trigger.equals("teh")));
        assertPlain();
    }

    @Test public void backspaceReopensTypedAndTappedWordsAndKeepsTheirContext() throws Exception {
        preferences.shared().edit().putBoolean(ImePreferences.WE_BOARD, false).commit();
        type("on my own ");
        ime.onBackspace();
        assertEquals("on my own", text());
        ime.onBackspace();
        ime.onBackspace();
        assertEquals("on my o", text());
        Candidate own = candidates().stream().limit(2).filter(c -> c.output.equals("own")).findFirst().orElseThrow();
        ime.onCandidate(own);
        assertEquals("on my own ", text());
        ime.onBackspace();
        type("er");
        assertEquals("on my owner", text());
        assertTrue(candidates().stream().anyMatch(c -> c.word && c.trigger.equals("owner")));
        assertPlain();
    }

    @Test public void undoAfterPunctuationRestoresTheTwoWordsOfContext() throws Exception {
        preferences.shared().edit().putBoolean(ImePreferences.WE_BOARD, false).commit();
        type("on my teh");
        drain();
        ime.onText("!");
        assertEquals("on my the!", text());
        ime.onBackspace();
        assertEquals("on my teh", text());
        for (int i = 0; i < 3; i++) ime.onBackspace();
        type("o");
        assertTrue(candidates().stream().limit(2).anyMatch(c -> c.output.equals("own")));
        assertEquals("on my o", text());
    }

    @Test public void nextWordDoesNotReplaceAnUnreportedHostEditOrSelection() throws Exception {
        type("thank ");
        Candidate you = candidates().get(0);
        assertEquals("you", you.output);
        connection.getEditable().replace(0, 5, "other");
        ime.onCandidate(you);
        assertEquals("other ", text());
        type("thank ");
        you = candidates().get(0);
        connection.commitText("both", 1);
        Selection.setSelection(connection.getEditable(), 12, 16);
        ime.onCandidate(you);
        assertEquals("other thank both", text());
        assertEquals(12, Selection.getSelectionStart(connection.getEditable()));
        assertEquals(16, Selection.getSelectionEnd(connection.getEditable()));
    }

    @Test public void backspaceNeverReopensAnEditedWordOrAnotherEditorsWord() throws Exception {
        type("thank ");
        connection.getEditable().replace(0, 5, "other");
        ime.onBackspace();
        assertEquals("other", text());
        assertTrue(candidates().isEmpty());
        type(" thank ");
        ime.onFinishInput();
        connection = new BaseInputConnection(new View(RuntimeEnvironment.getApplication()), true);
        connection.commitText("thank ", 1);
        ime.connection = connection;
        ime.onStartInput(ime.info, false);
        ime.onBackspace();
        assertEquals("thank", text());
        assertTrue(candidates().isEmpty());
    }

    @Test public void bundledHangulStillAllowsApostrophesAndExplicitConversion() throws Exception {
        type("im");
        List<Candidate> choices = candidates();
        assertEquals("I'm", choices.get(0).output);
        assertTrue(choices.stream().anyMatch(c -> c.output.equals("임")));
        ime.onSpace();
        assertEquals("I'm ", text());
        ime.onBackspace();
        assertEquals("im", text());
        ime.onSpace();
        assertEquals("im ", text());
        enableSpaceConversion();
        type("im ");
        assertEquals("im 임", text());
        preferences.shared().edit().putBoolean("space_selects_candidate", false).commit();
        repository.merge(List.of(new Entry("im", "personal phrase", "")));
        ime.onStartInput(ime.info, true);
        drain();
        type(" im");
        drain();
        ime.onSpace();
        assertEquals("im 임 im ", text());
    }

    @Test public void bundledHangulAllowsEnglishWordBreaksAndPersonalOverrides() throws Exception {
        type("thankyou");
        assertTrue(candidates().stream().anyMatch(c -> c.output.equals("고마워")));
        ime.onSpace();
        assertEquals("thank you ", text());
        ime.onBackspace();
        assertEquals("thankyou", text());
        ime.onCandidate(candidates().stream().filter(c -> c.output.equals("고마워")).findFirst().orElseThrow());
        assertEquals("고마워", text());
        type(" iloveyou");
        drain();
        ime.onText("!");
        assertEquals("고마워 I love you!", text());
        repository.merge(List.of(new Entry("thankyou", "고마워", "my own copy")));
        ime.onStartInput(ime.info, true);
        drain();
        type(" thankyou");
        drain();
        ime.onSpace();
        assertEquals("고마워 I love you! thankyou ", text());
    }

    @Test public void spaceAfterATapAndPunctuationRunsDoNotLeaveExtraSpaces() throws Exception {
        preferences.shared().edit().putBoolean("auto_space", true).commit();
        type("thank ");
        ime.onCandidate(candidates().get(0));
        ime.onSpace();
        assertEquals("thank you ", text());
        type("how are ");
        ime.onCandidate(candidates().get(0));
        type("?! ");
        assertEquals("thank you how are you?! ", text());
        type("hello !");
        assertEquals("thank you how are you?! hello ! ", text());
        assertPlain();
    }

    @Test public void undoKeepsTheRejectedSpellingAvailableOnlyInThisField() throws Exception {
        type("teh");
        drain();
        ime.onSpace();
        assertEquals("the ", text());
        ime.onBackspace();
        ime.onSpace();
        type("and teh");
        assertTrue(candidates().stream().anyMatch(c -> c.output.equals("the")));
        ime.onSpace();
        assertEquals("teh and teh ", text());
        ime.onFinishInput();
        ime.onStartInput(ime.info, false);
        type("teh");
        drain();
        ime.onSpace();
        assertEquals("teh and teh the ", text());
    }

    @Test public void delayedCorrectionReportKeepsDoubleSpacePeriod() throws Exception {
        ime.info.initialSelStart = ime.info.initialSelEnd = 0;
        ime.onStartInput(ime.info, false);
        type("dont");
        drain();
        ime.onUpdateSelection(0, 0, 4, 4, -1, -1);
        ime.onSpace();
        assertEquals("don't ", text());
        ime.onUpdateSelection(4, 4, 6, 6, -1, -1);
        ime.onSpace();
        assertEquals("don't. ", text());
    }

    @Test public void hostEditsAndSelectionsInvalidateReplacementsEvenBeforeCallbacks() throws Exception {
        type("teh");
        Candidate suggestion = candidates().get(0);
        connection.getEditable().replace(0, 3, "new");
        ime.onCandidate(suggestion);
        assertEquals("new", text());
        type(" teh");
        suggestion = candidates().get(0);
        connection.commitText("more", 1);
        Selection.setSelection(connection.getEditable(), 7, 11);
        ime.onCandidate(suggestion);
        assertEquals("new tehmore", text());
        assertEquals(7, Selection.getSelectionStart(connection.getEditable()));
        assertEquals(11, Selection.getSelectionEnd(connection.getEditable()));
    }

    @Test public void ordinaryCursorMoveAbandonsEvenAnIdenticalEarlierWord() throws Exception {
        ime.info.initialSelStart = ime.info.initialSelEnd = 0;
        ime.onStartInput(ime.info, false);
        type("teh");
        ime.onRawText();
        type(" teh");
        Candidate suggestion = candidates().get(0);
        Selection.setSelection(connection.getEditable(), 3);
        ime.onUpdateSelection(7, 7, 3, 3, -1, -1);
        ime.onCandidate(suggestion);
        assertEquals("teh teh", text());
    }

    @Test public void emojiAreOfferedAfterWordsAndReplaceOnlyTheTappedToken() throws Exception {
        type("Cake");
        List<Candidate> choices = candidates();
        assertEquals("Cake", choices.get(0).output);
        assertEquals("Came", choices.get(1).output);
        assertEquals("🍰", choices.get(2).output);
        assertEquals("🎂", choices.get(3).output);
        ime.onSpace();
        assertEquals("Cake ", text());
        type("cake");
        ime.onCandidate(candidates().get(2));
        assertEquals("Cake 🍰", text());
        assertTrue(repository.usageSnapshot().isEmpty());
        preferences.shared().edit().putBoolean("emoji_suggestions", false).commit();
        type(" cake");
        assertFalse(candidates().stream().anyMatch(c -> c.emoji));
    }

    @Test public void historyPasteTargetsSelectionWithoutSavingOrChangingPrimaryClipboard() {
        android.content.ClipboardManager primary = ime.getSystemService(android.content.ClipboardManager.class);
        primary.setPrimaryClip(android.content.ClipData.newPlainText("system", "unrelated"));
        preferences.shared().edit().putString("pinned_clip", "kept").commit();
        ClipboardHistory history = new ClipboardHistory(ime);
        String id = history.clips(System.currentTimeMillis()).get(0).id();
        ime.onCreateInputView();
        ime.onStartInputView(ime.info, false);
        connection.commitText("before [replace] after", 1);
        Selection.setSelection(connection.getEditable(), 7, 16);
        ime.onPasteClip(id);
        assertEquals("before kept after", text());
        assertEquals("unrelated", primary.getPrimaryClip().getItemAt(0).getText());
        ime.onFinishInputView(false);
        ime.onPasteClip(id);
        assertEquals("before kept after", text());
        ime.info.imeOptions |= EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
        ime.onStartInput(ime.info, false);
        ime.onStartInputView(ime.info, false);
        ime.onPasteClip(id);
        assertEquals("before kept after", text());
        ime.info.imeOptions = EditorInfo.IME_ACTION_NONE;
        ime.info.inputType = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD;
        ime.onStartInput(ime.info, false);
        ime.onStartInputView(ime.info, false);
        ime.onPasteClip(id);
        assertEquals("before kept after", text());
    }

    @Test public void touchFeedbackPrecedesTypingAndNeverDoublesOnRelease() {
        View panel = ime.onCreateInputView();
        panel.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.UNSPECIFIED);
        panel.layout(0, 0, 1080, panel.getMeasuredHeight());
        ArrayList<View> keys = new ArrayList<>();
        panel.findViewsWithText(keys, "a, hold for @", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
        View key = keys.get(0);
        touch(key, MotionEvent.ACTION_DOWN);
        assertEquals(1, ime.presses);
        assertEquals("", text());
        touch(key, MotionEvent.ACTION_UP);
        assertEquals("a", text());
        assertEquals(1, ime.presses);
        touch(key, MotionEvent.ACTION_DOWN);
        touch(key, MotionEvent.ACTION_CANCEL);
        assertEquals("a", text());
        assertEquals(2, ime.presses);
        key.performClick();
        assertEquals("aa", text());
        assertEquals(3, ime.presses);
    }

    private static void touch(View key, int action) {
        long time = SystemClock.uptimeMillis();
        MotionEvent event = MotionEvent.obtain(time, time, action, key.getWidth() / 2f, key.getHeight() / 2f, 0);
        key.dispatchTouchEvent(event);
        event.recycle();
    }

    @Test public void onePlainInsertPerKeyWithoutACapsQueryInTheTouchHandler() {
        ime.info.inputType |= InputType.TYPE_TEXT_FLAG_CAP_SENTENCES;
        ime.onStartInput(ime.info, false);
        capsRequests = 0;
        type("unmapped ");
        assertEquals("unmapped ".length(), commits);
        type("world.");
        assertEquals("unmapped world.".length(), commits);
        assertEquals("unmapped world.", text());
        assertEquals(-1, BaseInputConnection.getComposingSpanStart(connection.getEditable()));
        type(" ");
        assertEquals(0, capsRequests);
        ime.onUpdateSelection(15, 15, 16, 16, -1, -1);
        assertEquals(1, capsRequests);
        ime.onModeToggle();
        type("Abc");
        assertEquals(1, capsRequests);
        assertEquals("unmapped world. Abc", text());
        ime.onUpdateSelection(18, 18, 19, 19, -1, -1);
        assertEquals(1, capsRequests);
        ime.onUpdateSelection(19, 19, 0, 0, -1, -1);
        assertEquals(2, capsRequests);
    }

    @Test public void hapticIntensityChangesKeyPulsesAndHonorsOffSettings() {
        Settings.System.putInt(ime.getContentResolver(), Settings.System.HAPTIC_FEEDBACK_ENABLED, 1);
        ime.onCreateInputView();
        Vibrator vibrator = ime.getSystemService(Vibrator.class);
        ShadowVibrator motor = Shadows.shadowOf(vibrator);
        motor.setHasVibrator(true);
        motor.setHasAmplitudeControl(false);

        preferences.shared().edit().putInt(ImePreferences.HAPTIC_INTENSITY, 6).apply();
        type("a");
        assertTrue(motor.isVibrating());
        assertEquals(6, motor.getMilliseconds());
        preferences.shared().edit().putInt(ImePreferences.HAPTIC_INTENSITY, 100).apply();
        type("b");
        assertEquals(100, motor.getMilliseconds());

        vibrator.cancel();
        preferences.shared().edit().putInt(ImePreferences.HAPTIC_INTENSITY, 0).apply();
        type("c");
        assertFalse(motor.isVibrating());
        preferences.shared().edit().putInt(ImePreferences.HAPTIC_INTENSITY, 100)
                .putBoolean(ImePreferences.HAPTICS, false).apply();
        type("d");
        assertFalse(motor.isVibrating());
        preferences.shared().edit().putBoolean(ImePreferences.HAPTICS, true).apply();
        Settings.System.putInt(ime.getContentResolver(), Settings.System.HAPTIC_FEEDBACK_ENABLED, 0);
        type("e");
        assertEquals(100, motor.getMilliseconds()); // Explicit duration is delivered to the OS.
    }

    @Test public void candidateReplacesReadingAndInsertsWholeSequence() throws Exception {
        type("woma");
        List<String> signsInOrder = List.of("女", "𒊩", "𒃲𒊩", "𓁐");
        List<Candidate> prefix = candidates();
        assertEquals("woman", prefix.get(0).output);
        assertTrue(prefix.get(1).word);
        assertEquals(signsInOrder.subList(0, 3), prefix.stream().filter(c -> !c.word).limit(3).map(c -> c.output).toList());
        type("n");
        assertEquals("woman", text());
        List<Candidate> found = candidates();
        assertTrue(found.get(0).word && found.get(1).word);
        assertEquals(signsInOrder, found.stream().skip(2).limit(4).map(c -> c.output).toList());
        Candidate signs = found.stream().filter(c -> c.output.equals("𒃲𒊩")).findFirst().orElseThrow();
        ime.onCandidate(signs);
        assertEquals("𒃲𒊩", text());
        assertEquals(-1, BaseInputConnection.getComposingSpanStart(connection.getEditable()));
        assertEquals(Integer.valueOf(1), repository.usageSnapshot().get(signs.identity()));
    }

    @Test public void aliasesAndSpaceCommitWithoutUnwantedSpace() {
        enableSpaceConversion();
        type("lugal");
        ime.onSpace();
        assertEquals("𒈗", text());
        type("nv");
        ime.onSpace();
        assertEquals("𒈗女", text());
    }

    @Test public void keywordsCanContainSpaces() throws Exception {
        type("ox head");
        assertEquals("ox head", text());
        Candidate paleo = candidates().stream().filter(candidate -> candidate.output.equals("𐤀"))
                .findFirst().orElseThrow();
        ime.onCandidate(paleo);
        assertEquals("𐤀", text());
    }

    @Test public void leavingANonmatchingPhraseStartsANewKeyword() throws Exception {
        type("wild sky");
        assertEquals("wild sky", text());
        ime.onCandidate(candidates().stream().filter(c -> c.output.equals("𒀭")).findFirst().orElseThrow());
        assertEquals("wild 𒀭", text());
    }

    @Test public void spaceKeepsUnfinishedPrefixesLiteral() {
        type("luga");
        ime.onSpace();
        assertEquals("luga ", text());
    }

    @Test public void doubleSpaceAddsSentencePunctuationAndCanBeDisabled() {
        type("unmapped");
        ime.onSpace();
        ime.onSpace();
        assertEquals("unmapped. ", text());

        preferences.shared().edit().putBoolean(ImePreferences.DOUBLE_SPACE_PERIOD, false).apply();
        type("unmapped");
        ime.onSpace();
        ime.onSpace();
        assertEquals("unmapped. unmapped  ", text());
    }

    @Test public void unmappedEnglishAndRawModeRemainLiteral() {
        type("unmapped"); ime.onSpace();
        assertEquals("unmapped ", text());
        ime.onModeToggle();
        type("woman"); ime.onSpace();
        assertEquals("unmapped woman ", text());
    }

    @Test public void spaceKeepsCommonEnglishWordsLiteralByDefault() throws Exception {
        type("king");
        assertTrue(candidates().stream().anyMatch(c -> c.output.equals("𒈗")));
        ime.onSpace();
        type("woman");
        assertTrue(candidates().stream().anyMatch(candidate -> candidate.output.equals("𓁐")));
        ime.onSpace();
        assertEquals("king woman ", text());
    }

    @Test public void hangulBlocksChainAndDisabledReadingsCannotCommitStaleTaps() throws Exception {
        type("han");
        Candidate han = candidates().stream().filter(c -> c.output.equals("한")).findFirst().orElseThrow();
        var pair = SuggestionLanguages.pair(Input.KOREAN, Output.HANGUL);
        preferences.toggleLanguagePairs(pair);
        ime.onCandidate(han);
        assertEquals("han", text());
        assertTrue(candidates().stream().noneMatch(c -> c.output.equals("한")));
        preferences.toggleLanguagePairs(pair);
        ime.onCandidate(candidates().stream().filter(c -> c.output.equals("한")).findFirst().orElseThrow());
        type("geul");
        ime.onCandidate(candidates().stream().filter(c -> c.output.equals("글")).findFirst().orElseThrow());
        assertEquals("한글", text());
    }

    @Test public void liveLanguageSettingsAffectTapsAndSpaceAcceptance() throws Exception {
        type("ren");
        List<Candidate> found = candidates();
        assertEquals("人", found.stream().filter(c -> !c.word).findFirst().orElseThrow().output);
        assertTrue(found.stream().noneMatch(candidate -> candidate.output.equals("𒈗")));
        var cuneiform = SuggestionLanguages.pair(Input.PINYIN, Output.CUNEIFORM);
        preferences.toggleLanguagePairs(cuneiform);
        Candidate king = candidates().stream().filter(candidate -> candidate.output.equals("𒈗"))
                .findFirst().orElseThrow();
        preferences.toggleLanguagePairs(cuneiform);
        ime.onCandidate(king);
        assertEquals("ren", text());
        assertTrue(candidates().stream().noneMatch(candidate -> candidate.output.equals("𒈗")));
        preferences.toggleLanguagePairs(cuneiform);
        preferences.toggleLanguagePairs(SuggestionLanguages.column(Output.HANZI));
        enableSpaceConversion();
        ime.onSpace();
        assertEquals("𒈗", text());
    }

    @Test public void backspaceNeverSplitsCuneiformSurrogatesOrSelection() throws Exception {
        type("lugal");
        ime.onCandidate(candidates().stream().filter(c -> c.output.equals("𒈗")).findFirst().orElseThrow());
        ime.onBackspace();
        assertEquals("", text());
        type("𒈗");
        ime.onBackspace();
        assertEquals("", text());
        connection.commitText("A𒈗B", 1);
        Selection.setSelection(connection.getEditable(), 1, 3);
        ime.onBackspace();
        assertEquals("AB", text());
    }

    @Test public void enterKeepsLiteralAndPerformsEditorActionInOneTap() {
        ime.info.imeOptions = EditorInfo.IME_ACTION_SEARCH;
        type("woman"); ime.onEnter();
        assertEquals("woman", text());
        assertEquals(EditorInfo.IME_ACTION_SEARCH, editorAction);
    }

    @Test public void explicitAppendSpaceSettingWorks() {
        preferences.shared().edit().putBoolean("append_space", true).commit();
        enableSpaceConversion();
        type("sky"); ime.onSpace();
        assertEquals("𒀭 ", text());
    }

    @Test public void passwordsNeverComposeSuggestOrLearn() throws Exception {
        ime.info.inputType = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD;
        ime.onStartInput(ime.info, false);
        type("woman");
        assertTrue(candidates().isEmpty());
        assertEquals(-1, BaseInputConnection.getComposingSpanStart(connection.getEditable()));
        ime.onSpace();
        assertEquals("woman ", text());
        assertTrue(repository.usageSnapshot().isEmpty());
    }

    @Test public void editorNoLearningFlagStillAllowsConversion() throws Exception {
        ime.info.imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
        ime.onStartInput(ime.info, false);
        type("woman");
        assertEquals(4, candidates().stream().filter(c -> !c.word && !c.emoji).count());
        enableSpaceConversion();
        ime.onSpace();
        assertEquals("女", text());
        assertTrue(repository.usageSnapshot().isEmpty());
    }

    @Test public void staleCandidateTapCannotCommitAfterQueryChanges() throws Exception {
        type("woman");
        Candidate stale = candidates().get(2);
        ime.onBackspace();
        ime.onCandidate(stale);
        assertEquals("woma", text());
    }

    @Test public void cursorMovementEndsCompositionWithoutLosingText() throws Exception {
        enableSpaceConversion();
        type("woman");
        candidates();
        Selection.setSelection(connection.getEditable(), 0);
        ime.onUpdateSelection(5, 5, 0, 0, 0, 5);
        type("an"); ime.onSpace();
        assertEquals("𒀭woman", text());
    }

    @Test public void restartingInputKeepsPreviouslyTypedLiteral() {
        enableSpaceConversion();
        type("woman");
        ime.onStartInput(ime.info, true);
        type("an"); ime.onSpace();
        assertEquals("woman𒀭", text());
    }

    @Test public void newEditorDoesNotReceiveOldComposition() {
        enableSpaceConversion();
        type("woman");
        ime.onFinishInput();
        connection = new BaseInputConnection(new View(RuntimeEnvironment.getApplication()), true);
        ime.connection = connection;
        ime.onStartInput(ime.info, false);
        type("sky"); ime.onSpace();
        assertEquals("𒀭", text());
    }

    @Test public void correctionsPunctuationAndUndoWorkWithMappings() throws Exception {
        type("Teh");
        List<Candidate> choices = candidates();
        assertEquals("The", choices.get(0).output);
        assertTrue(choices.get(0).exact && choices.get(1).word);
        assertTrue(choices.stream().anyMatch(c -> c.output.equals("扌")));
        ime.onSpace();
        assertEquals("The ", text());
        ime.onBackspace();
        assertEquals("Teh", text());
        drain();
        ime.onSpace();
        assertEquals("Teh ", text());
        type("wrold");
        drain();
        ime.onText("!");
        assertEquals("Teh world!", text());
        ime.onBackspace();
        assertEquals("Teh wrold", text());
        drain();
        ime.onText("!");
        assertEquals("Teh wrold!", text());
        preferences.shared().edit().putBoolean("auto_space", true).apply();
        type(" dont");
        drain();
        ime.onText(".");
        assertEquals("Teh wrold! don't. ", text());
    }

    @Test public void tappingAnEnglishCompletionNeverLearnsAMapping() throws Exception {
        type("wo");
        List<Candidate> choices = candidates();
        assertTrue(choices.stream().anyMatch(c -> !c.word));
        Candidate word = choices.stream().filter(c -> c.word).findFirst().orElseThrow();
        ime.onCandidate(word);
        assertEquals(word.output + " ", text());
        type("thank");
        drain();
        ime.onSpace();
        Candidate next = candidates().stream().filter(c -> c.output.equals("you")).findFirst().orElseThrow();
        ime.onCandidate(next);
        assertEquals(word.output + " thank you ", text());
        ime.onText("!");
        assertEquals(word.output + " thank you!", text());
        assertTrue(repository.usageSnapshot().isEmpty());
    }

    @Test public void phraseCompletionsPreservePreviousEnglishWords() throws Exception {
        type("ox he");
        List<Candidate> choices = candidates();
        assertTrue(choices.stream().anyMatch(c -> c.output.equals("𐤀")));
        Candidate word = choices.stream().filter(c -> c.word).findFirst().orElseThrow();
        ime.onCandidate(word);
        assertEquals("ox " + word.output + " ", text());
    }

    @Test public void exactUserTriggerStaysLiteralAndSpaceConversionRemainsOptional() throws Exception {
        repository.merge(List.of(new Entry("teh", "my custom phrase", "")));
        ime.onStartInput(ime.info, true);
        drain();
        type("teh");
        List<Candidate> choices = candidates();
        assertEquals("the", choices.get(0).output);
        assertEquals("my custom phrase", choices.get(2).output);
        ime.onSpace();
        assertEquals("teh ", text());
        enableSpaceConversion();
        type("teh");
        ime.onSpace();
        assertEquals("teh my custom phrase", text());
    }

    @Test public void spaceAndPunctuationPreserveExactTriggerInsideAPartialPhrase() throws Exception {
        repository.merge(List.of(new Entry("teh", "my personal replacement", ""),
                new Entry("our tehran", "longer phrase", "")));
        ime.onStartInput(ime.info, true);
        drain();
        type("our teh");
        assertEquals("the", candidates().get(0).output);
        ime.onSpace();
        assertEquals("our teh ", text());
        type("our teh");
        candidates();
        ime.onText("!");
        assertEquals("our teh our teh!", text());
    }

    @Test @Config(sdk = 35)
    public void startupUsesTheEditorsCompletedEnglishWordsOnlyInOrdinaryProse() throws Exception {
        preferences.shared().edit().putBoolean(ImePreferences.WE_BOARD, false).commit();
        String initial = "different. how are ";
        connection.commitText(initial, 1);
        ime.info.initialSelStart = ime.info.initialSelEnd = initial.length();
        ime.info.setInitialSurroundingText(initial);
        ime.onStartInput(ime.info, false);
        ime.onStartInputView(ime.info, false);
        assertEquals("you", candidates().get(0).output);
        assertEquals(initial, text());
        ime.info.imeOptions |= EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
        ime.onStartInput(ime.info, false);
        ime.onStartInputView(ime.info, false);
        assertTrue(candidates().isEmpty());
        ime.info.imeOptions &= ~EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
        for (String unsafe : List.of("how are. ", "how are\n", "name@example.com ", "inside")) {
            ime.info.initialSelStart = ime.info.initialSelEnd = unsafe.length();
            ime.info.setInitialSurroundingText(unsafe);
            ime.onStartInput(ime.info, false);
            ime.onStartInputView(ime.info, false);
            assertTrue(unsafe, candidates().isEmpty());
        }
    }

    @Test public void lateLegacyEditorSnapshotCannotReplaceNewerCommittedContext() throws Exception {
        preferences.shared().edit().putBoolean(ImePreferences.WE_BOARD, false).commit();
        String initial = "how are ";
        connection.commitText(initial, 1);
        CountDownLatch started = new CountDownLatch(1), release = new CountDownLatch(1);
        ime.connection = new android.view.inputmethod.InputConnectionWrapper(connection, false) {
            @Override public CharSequence getTextBeforeCursor(int length, int flags) {
                started.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) return null;
                } catch (InterruptedException stopped) {
                    Thread.currentThread().interrupt();
                    return null;
                }
                return initial;
            }
        };
        ime.info.initialSelStart = ime.info.initialSelEnd = initial.length();
        ime.onStartInput(ime.info, false);
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS));
            type("hello");
            ime.onSpace();
        } finally {
            release.countDown();
        }
        Field reader = WeboardService.class.getDeclaredField("contextReader");
        reader.setAccessible(true);
        ((ExecutorService) reader.get(ime)).submit(() -> {}).get(5, TimeUnit.SECONDS);
        drain();
        Field previous = WeboardService.class.getDeclaredField("previousWord");
        previous.setAccessible(true);
        assertEquals("hello", previous.get(ime));
        assertEquals("how are hello ", text());
    }

    @Test public void autocorrectionWorksIndependentlyOfStripVisibility() throws Exception {
        preferences.shared().edit().putBoolean(ImePreferences.WE_BOARD, false)
                .putBoolean("show_suggestions", false).commit();
        type("teh");
        drain();
        ime.onSpace();
        assertEquals("the ", text());
        type(" ");
        assertEquals("the. ", text());
        assertTrue(candidates().isEmpty());
    }

    @Test public void searchKeepsPartialWordsWhileAllowingTapsAndInternalSpellingCorrections() throws Exception {
        ime.info.imeOptions = EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI;
        ime.onStartInput(ime.info, false);
        type("arrangemen");
        assertEquals("arrangement", candidates().get(0).output);
        ime.onSpace();
        assertEquals("arrangemen ", text());

        type("arrangemen");
        ime.onCandidate(candidates().get(0));
        assertEquals("arrangemen arrangement ", text());

        type("cabints");
        candidates();
        ime.onSpace();
        assertEquals("arrangemen arrangement cabinets ", text());
    }

    @Test public void searchThatRequestsAutocorrectCommitsAMissingFinalLetter() throws Exception {
        ime.info.imeOptions = EditorInfo.IME_ACTION_SEARCH;
        ime.info.inputType |= InputType.TYPE_TEXT_FLAG_AUTO_CORRECT;
        ime.onStartInput(ime.info, false);
        type("arrangemen");
        candidates();
        ime.onSpace();
        assertEquals("arrangement ", text());
    }

    @Test public void disablingCorrectionsOrEnteringAnAddressPreservesSpelling() throws Exception {
        preferences.shared().edit().putBoolean("auto_correct", false).apply();
        type("teh");
        assertTrue(candidates().stream().anyMatch(c -> c.word && c.output.equals("the")));
        ime.onSpace();
        preferences.shared().edit().putBoolean("auto_correct", true).apply();
        ime.info.inputType = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS;
        ime.onStartInput(ime.info, false);
        type("teh");
        assertTrue(candidates().stream().noneMatch(c -> c.word));
        type(".word");
        assertEquals("teh teh.word", text());
    }

    @Test public void ordinaryKeyboardCorrectsRevertsAndPredictsWithPackagedWords() throws Exception {
        preferences.shared().edit().putBoolean(ImePreferences.WE_BOARD, false).commit();
        type("teh");
        assertEquals("the", candidates().get(0).output);
        ime.onSpace();
        assertEquals("the ", text());
        ime.onBackspace();
        assertEquals("teh", text());
        ime.onRawText();
        type(" thank");
        drain();
        ime.onSpace();
        Candidate next = candidates().stream().filter(c -> c.output.equals("you")).findFirst().orElseThrow();
        ime.onCandidate(next);
        assertEquals("teh thank you ", text());
    }

    @Test public void twoCommittedWordsGuideTypingAndAnEditorChangeClearsThem() throws Exception {
        preferences.shared().edit().putBoolean(ImePreferences.WE_BOARD, false).commit();
        type("on my o");
        assertTrue(candidates().stream().limit(2).anyMatch(c -> c.output.equals("own")));
        type("w");
        ime.onBackspace();
        assertTrue(candidates().stream().limit(2).anyMatch(c -> c.output.equals("own")));
        ime.onStartInput(ime.info, false);
        assertTrue(candidates().isEmpty());
    }

    @Test public void keyboardsCommitConvertedSpansAndKeepTheTwoIpaLayoutsSeparate() throws Exception {
        preferences.shared().edit().putBoolean(ImePreferences.WE_BOARD, false).commit();
        ime.onLayout("zh-CN");
        type("zhongguo");
        ime.onSpace();
        drain();
        assertEquals("中国", text());
        ime.onLayout("zh-TW");
        type("zhongguo");
        ime.onSpace();
        drain();
        ime.onLayout("zh-HK");
        type("neihou");
        ime.onSpace();
        drain();
        assertEquals("中国中國你好", text());
        ime.onLayout("ja-JP");
        type("nihongo");
        assertTrue(text().endsWith("にほんご"));
        ime.onCandidate(candidates().get(0));
        assertTrue(text().endsWith("日本語"));
        ime.onLayout("ko-KR");
        type("ㅎㅏㄴ");
        assertTrue(text().endsWith("한"));
        ime.onBackspace();
        assertPlain();
        assertTrue(text().endsWith("하"));
        ime.onLayout("te-IN");
        type("తఎలఉగఉ");
        assertTrue(text().endsWith("తెలుగు"));
        ime.onLayout("mul-chart");
        type("ɡ");
        ime.onLayout("mul-qwerty");
        type("ə");
        assertEquals("中国中國你好日本語하తెలుగుɡə", text());
    }

    @Test public void ordinaryAndPrivateGlidesNeverShareAnEditor() throws Exception {
        preferences.shared().edit().putBoolean(ImePreferences.WE_BOARD, false).commit();
        ime.onGlide("hello");
        drain();
        assertEquals("hello", text());
        assertPlain();
        ime.onGlide("world");
        ime.info.inputType = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD;
        ime.onStartInput(ime.info, false);
        ime.onGlide("never");
        drain();
        assertEquals("hello ", text());
        assertTrue(candidates().isEmpty());
    }

    private void enableSpaceConversion() {
        preferences.shared().edit().putBoolean("space_selects_candidate", true).commit();
    }
}
