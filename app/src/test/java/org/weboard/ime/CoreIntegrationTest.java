package org.weboard.ime;

import static org.junit.Assert.*;

import android.app.Activity;
import android.app.Application;
import android.app.Dialog;
import android.content.Context;
import android.graphics.drawable.ColorDrawable;
import android.media.AudioManager;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupWindow;
import android.widget.TextView;

import org.weboard.core.Candidate;
import org.weboard.core.CandidateEngine;
import org.weboard.core.DictionaryParser;
import org.weboard.core.Entry;
import org.weboard.core.SuggestionLanguages;
import org.weboard.ime.data.DictionaryRepository;
import org.weboard.ime.data.ImePreferences;
import org.weboard.ime.ui.KeyboardPanel;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowChoreographer;
import org.robolectric.shadows.ShadowDialog;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/** Exercises Android persistence and real keyboard views, not a second parser implementation. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class CoreIntegrationTest {
    private Application application;
    private ImePreferences preferences;

    @Before public void resetStorage() throws Exception {
        application = RuntimeEnvironment.getApplication();
        application.getSharedPreferences("weboard_settings", Context.MODE_PRIVATE).edit().clear().commit();
        application.getSharedPreferences("weboard_usage", Context.MODE_PRIVATE).edit().clear().commit();
        for (String name : Arrays.asList("dictionary.txt", "dictionary.txt.bak", "dictionary.txt.new")) {
            File file = new File(application.getFilesDir(), name);
            if (file.exists()) assertTrue(file.delete());
        }
        resetRepositorySingleton();
        preferences = new ImePreferences(application);
    }

    @Test public void firstLaunchSeedsAndPersistsTheCompleteUserDictionary() throws Exception {
        DictionaryRepository repository = DictionaryRepository.get(application);
        assertNull(repository.loadError());
        assertTrue(repository.snapshot().size() > 3_500);
        CandidateEngine engine = new CandidateEngine(repository.snapshot());
        assertOutputs(engine.lookup("woman", false, false, null), "女", "𒊩", "𒃲𒊩", "𓁐");
        assertOutputs(engine.lookup("pussy", false, false, null), "𒇽𒊩", "𒊩𒇽");
        assertEquals("as in the body part", engine.lookup("pussy", false, false, null).get(0).comment);
        assertOutputs(engine.lookup("wild bull", false, false, null), "𒄠");
        assertOutputs(engine.lookup("ox head", false, false, null), "𐤀", "𐡀", "א", "𓃾");
        assertOutputs(engine.lookup("alpha", false, false, null), "Α", "α");
        assertOutputs(engine.lookup("fire", false, false, null), "火", "灬", "𒉈", "𓊮");
        List<Candidate> ren = engine.lookup("ren", false, false, null);
        assertTrue(ren.size() > 6);
        assertOutputs(ren.subList(0, 2), "人", "𒈗");
        for (SuggestionLanguages.Input input : SuggestionLanguages.Input.values()) {
            for (SuggestionLanguages.Output output : SuggestionLanguages.Output.values()) {
                if (input == SuggestionLanguages.Input.BOOK_SUMERIAN && output != SuggestionLanguages.Output.CUNEIFORM) continue;
                var cell = SuggestionLanguages.pair(input, output);
                assertTrue(input + " to " + output, repository.snapshot().stream()
                        .anyMatch(entry -> entry.languagePairs.intersects(cell)));
            }
        }
        assertTrue(new File(application.getFilesDir(), "dictionary.txt").isFile());
        String saved = repository.text();
        resetRepositorySingleton();
        assertEquals(saved, DictionaryRepository.get(application).text());
    }

    @Test public void addsHangulOnceWithoutRestoringDeletedRowsOrOverwritingEdits() throws Exception {
        File file = new File(application.getFilesDir(), "dictionary.txt");
        String previous = "# weboard dictionary v2\nb\t𓉐\t#@proto_sinaitic>proto_sinaitic Beth\n"
                + "han\t한\t# My own note\n# weboard built-in rows AQ==\n";
        Files.write(file.toPath(), previous.getBytes(StandardCharsets.UTF_8));
        DictionaryRepository repository = DictionaryRepository.get(application);
        assertNull(repository.loadError());
        assertEquals("My own note", repository.snapshot().get(1).comment);
        CandidateEngine engine = new CandidateEngine(repository.snapshot());
        assertTrue(engine.lookup("b", false, false, null).get(0).protoSinaitic);
        assertOutputs(engine.lookup("han", false, false, null), "한");
        assertOutputs(engine.lookup("hangul", false, false, null), "한글");
        assertTrue(engine.lookup("woman", false, false, null).isEmpty());
        Entry removed = repository.snapshot().stream().filter(e -> e.trigger.equals("hangul")).findFirst().orElseThrow();
        repository.remove(removed);
        resetRepositorySingleton();
        repository = DictionaryRepository.get(application);
        assertTrue(repository.snapshot().stream().noneMatch(e -> e.trigger.equals("hangul")));
        repository.removeBuiltInEntries();
        assertEquals(List.of(new Entry("han", "한", "My own note")), repository.snapshot());
    }

    @Test public void bundledReadingsHonorScriptAndBookDefaults() {
        CandidateEngine engine = new CandidateEngine(DictionaryRepository.get(application).snapshot());
        var disabled = preferences.disabledLanguagePairs();
        for (String[] mapping : new String[][]{
                {"nan", "男"}, {"hi", "日"}, {"nichi", "日"},
                {"munus", "𒊩"}, {"sar", "𒊬"}, {"girl", "𒊩"}, {"woman", "𒊩"}
        }) {
            assertTrue(mapping[0] + " to " + mapping[1], engine.lookup(mapping[0], false, false, null, disabled)
                    .stream().anyMatch(candidate -> candidate.output.equals(mapping[1])));
        }
        var withoutBook = disabled.or(SuggestionLanguages.row(SuggestionLanguages.Input.BOOK_SUMERIAN));
        assertTrue(engine.lookup("sar", false, false, null, withoutBook).stream()
                .noneMatch(candidate -> candidate.output.equals("𒊬")));
        assertTrue(engine.lookup("woman", false, false, null, withoutBook).stream()
                .anyMatch(candidate -> candidate.output.equals("𒊩")));
    }

    @Test public void replacementMergeAndAliasesSurviveARepositoryReload() throws Exception {
        DictionaryRepository repository = DictionaryRepository.get(application);
        List<Entry> replacement = Arrays.asList(new Entry("woman", "女", "first"),
                new Entry("woman", "女", "duplicate"), new Entry("woman", "𒊩", "second"),
                new Entry("munus", "𒊩", "alias"));
        long initialVersion = repository.version();
        repository.replace(replacement);
        assertTrue(repository.version() > initialVersion);
        assertEquals(3, repository.snapshot().size());
        repository.merge(Arrays.asList(new Entry("woman", "𒊩", "do not replace"),
                new Entry("woman", "𒃲𒊩", "big girl"), new Entry("girl", "女", "another alias")));
        assertEquals(5, repository.snapshot().size());
        assertEquals("first", repository.snapshot().get(0).comment);
        assertEquals("second", repository.snapshot().get(1).comment);
        assertEquals(4, replacement.size());
        String expectedText = repository.text();
        resetRepositorySingleton();
        DictionaryRepository reloaded = DictionaryRepository.get(application);
        assertNull(reloaded.loadError());
        assertEquals(expectedText, reloaded.text());
        assertOutputs(new CandidateEngine(reloaded.snapshot()).lookup("woman", false, false, null),
                "女", "𒊩", "𒃲𒊩");
    }

    @Test public void uninstallPreservesEditsAndDoesNotReseedOnRestart() throws Exception {
        DictionaryRepository repository = DictionaryRepository.get(application);
        List<Entry> seeded = repository.snapshot();
        assertEquals(seeded.size(), repository.builtInCount());
        Entry original = seeded.get(1);
        Entry edited = new Entry(original.trigger, original.output, "personal note", original.languagePairs);
        Entry custom = new Entry(original.trigger, "my other choice", "");
        repository.upsert(original, edited);
        repository.remove(seeded.get(0));
        repository.upsert(null, custom);
        resetRepositorySingleton();
        repository = DictionaryRepository.get(application);
        assertEquals(seeded.size() - 2, repository.removeBuiltInEntries());
        assertEquals(Arrays.asList(edited, custom), repository.snapshot());
        assertEquals(0, repository.removeBuiltInEntries());
        repository.addBuiltInEntries();
        repository.addBuiltInEntries();
        assertEquals(seeded.size() - 1, repository.builtInCount());
        assertEquals(seeded.size() + 1, repository.snapshot().size());
        assertEquals(edited, repository.snapshot().get(0));
        repository.removeBuiltInEntries();
        resetRepositorySingleton();
        assertEquals(Arrays.asList(edited, custom), DictionaryRepository.get(application).snapshot());
    }

    @Test public void explicitlyImportedDuplicatesBelongToTheUserAcrossReinstalls() throws Exception {
        DictionaryRepository repository = DictionaryRepository.get(application);
        List<Entry> bundled = repository.snapshot();
        Entry first = bundled.get(0);
        Entry second = bundled.get(1);
        repository.replace(Collections.singletonList(first));
        repository.addBuiltInEntries();
        repository.merge(Collections.singletonList(second));
        assertFalse(repository.text().contains("# weboard built-in rows"));
        resetRepositorySingleton();
        repository = DictionaryRepository.get(application);
        assertEquals(bundled.size() - 2, repository.removeBuiltInEntries());
        assertEquals(Arrays.asList(first, second), repository.snapshot());
    }

    @Test public void oldFlatDictionaryOnlyLosesUnchangedBundleEntries() throws Exception {
        File dictionary = new File(application.getFilesDir(), "dictionary.txt");
        List<Entry> bundled = DictionaryRepository.get(application).snapshot();
        Entry original = bundled.get(0);
        Entry edited = new Entry(original.trigger, original.output, "legacy edit", original.languagePairs);
        Entry custom = new Entry("myword", "my phrase", "");
        String legacy = DictionaryParser.export(Arrays.asList(edited, bundled.get(1), custom));
        Files.write(dictionary.toPath(), legacy.getBytes(StandardCharsets.UTF_8));
        resetRepositorySingleton();
        DictionaryRepository repository = DictionaryRepository.get(application);
        assertEquals(1, repository.removeBuiltInEntries());
        assertEquals(Arrays.asList(edited, custom), repository.snapshot());
    }

    @Test public void removingAllBuiltInsLeavesAnEmptyDictionaryAfterRestart() throws Exception {
        DictionaryRepository repository = DictionaryRepository.get(application);
        int count = repository.snapshot().size();
        assertEquals(count, repository.removeBuiltInEntries());
        resetRepositorySingleton();
        repository = DictionaryRepository.get(application);
        assertNull(repository.loadError());
        assertTrue(repository.snapshot().isEmpty());
        repository.addBuiltInEntries();
        assertEquals(count, repository.snapshot().size());
    }

    @Test public void editingPreservesPositionAndRejectsDuplicatesWithoutChangingDisk() throws Exception {
        DictionaryRepository repository = DictionaryRepository.get(application);
        Entry first = new Entry("x", "一", "one");
        Entry second = new Entry("x", "二", "two");
        Entry third = new Entry("x", "三", "three");
        repository.replace(Arrays.asList(first, second, third));
        Entry edited = new Entry("x", "𒀭", "sky");
        repository.upsert(second, edited);
        assertEquals(edited, repository.snapshot().get(1));
        String goodText = repository.text();
        long goodVersion = repository.version();
        assertThrows(IOException.class, () -> repository.upsert(null, first));
        assertEquals(goodText, repository.text());
        assertEquals(goodVersion, repository.version());
        resetRepositorySingleton();
        DictionaryRepository reloaded = DictionaryRepository.get(application);
        assertEquals(goodText, reloaded.text());
        reloaded.remove(edited);
        assertEquals(Arrays.asList(first, third), reloaded.snapshot());
    }

    @Test public void malformedUtf8AndOversizedFilesAreRejectedBeforeImport() throws Exception {
        byte[] malformed = {(byte) 'x', (byte) ' ', (byte) 0xc3, (byte) 0x28};
        assertThrows(IOException.class,
                () -> DictionaryRepository.readUtf8(new ByteArrayInputStream(malformed)));
        byte[] valid = "woman 𒃲𒊩 # big girl\n".getBytes(StandardCharsets.UTF_8);
        assertEquals("woman 𒃲𒊩 # big girl\n",
                DictionaryRepository.readUtf8(new ByteArrayInputStream(valid)));
        InputStream oversized = new InputStream() {
            private int remaining = DictionaryRepository.MAX_IMPORT_BYTES + 1;
            @Override public int read() { return remaining-- > 0 ? 'x' : -1; }
            @Override public int read(byte[] bytes, int offset, int length) {
                if (remaining <= 0) return -1;
                int count = Math.min(length, remaining);
                Arrays.fill(bytes, offset, offset + count, (byte) 'x');
                remaining -= count;
                return count;
            }
        };
        assertThrows(IOException.class, () -> DictionaryRepository.readUtf8(oversized));
        assertThrows(IOException.class, () -> DictionaryRepository.readUtf8(null));
    }

    @Test public void corruptSavedDictionaryIsPreservedUntilAnExplicitReplacement() throws Exception {
        File dictionary = new File(application.getFilesDir(), "dictionary.txt");
        String corrupt = "valid 女\nthis-line-has-no-output\n";
        Files.write(dictionary.toPath(), corrupt.getBytes(StandardCharsets.UTF_8));
        DictionaryRepository repository = DictionaryRepository.get(application);
        assertNotNull(repository.loadError());
        assertTrue(repository.snapshot().isEmpty());
        assertThrows(IOException.class, repository::removeBuiltInEntries);
        assertThrows(IOException.class, repository::addBuiltInEntries);
        assertEquals(corrupt, new String(Files.readAllBytes(dictionary.toPath()), StandardCharsets.UTF_8));
        repository.replace(DictionaryParser.parse("woman 女\n").entries);
        assertNull(repository.loadError());
        assertEquals(1, repository.snapshot().size());
        resetRepositorySingleton();
        assertNull(DictionaryRepository.get(application).loadError());
    }

    @Test public void learningCanBeDisabledAndIncognitoDoesNotWriteUsage() {
        DictionaryRepository repository = DictionaryRepository.get(application);
        Candidate selected = new CandidateEngine(repository.snapshot())
                .lookup("woman", false, false, null).get(1);
        repository.recordSelection(selected);
        var once = repository.usageSnapshot();
        assertSame(once, repository.usageSnapshot());
        repository.recordSelection(selected);
        assertEquals(Integer.valueOf(1), once.get(selected.identity()));
        assertEquals(Integer.valueOf(2), repository.usageSnapshot().get(selected.identity()));
        preferences.shared().edit().putBoolean("incognito", true).commit();
        repository.recordSelection(selected);
        assertTrue(repository.usageSnapshot().isEmpty());
        preferences.shared().edit().putBoolean("incognito", false).putBoolean("learn_usage", false).commit();
        repository.recordSelection(selected);
        assertTrue(repository.usageSnapshot().isEmpty());
        preferences.shared().edit().putBoolean("learn_usage", true).commit();
        assertEquals(Integer.valueOf(2), repository.usageSnapshot().get(selected.identity()));
        repository.clearUsage();
        assertTrue(repository.usageSnapshot().isEmpty());
    }

    @Test public void stripAndExpandedCardsSelectTheExactOutputWithoutItsComment() {
        preferences.shared().edit().putBoolean(ImePreferences.WE_BOARD, true).apply();
        RecordingListener listener = new RecordingListener();
        KeyboardPanel panel = new KeyboardPanel(application, listener);
        List<Candidate> candidates = new CandidateEngine(DictionaryRepository.get(application).snapshot())
                .lookup("pussy", false, false, null);
        panel.setCandidates("pussy", candidates);
        View first = requireDescription(panel, "𒇽𒊩, pussy, as in the body part");
        assertTrue(first.performClick());
        assertEquals("𒇽𒊩", listener.lastCandidate.output);
        assertEquals("as in the body part", listener.lastCandidate.comment);
        assertTrue(listener.literalText.isEmpty());

        assertTrue(requireDescription(panel, "Expand all 2 suggestions").performClick());
        assertTrue(panel.isExpanded());
        layout(panel);
        LinearLayout card = (LinearLayout) findDescription(panel,
                "𒊩𒇽, pussy, as in the male insult", LinearLayout.class);
        assertNotNull(card);
        assertEquals("𒊩𒇽", ((TextView) card.getChildAt(0)).getText().toString());
        assertEquals("as in the male insult", ((TextView) card.getChildAt(1)).getText().toString());
        assertTrue(card.performClick());
        assertEquals("𒊩𒇽", listener.lastCandidate.output);
        assertEquals(2, listener.candidateSelections);
        assertTrue(listener.literalText.isEmpty());
    }

    @Test public void expandedPanelScrollsToTheLastCandidate() {
        preferences.shared().edit().putBoolean(ImePreferences.WE_BOARD, true).apply();
        RecordingListener listener = new RecordingListener();
        KeyboardPanel panel = new KeyboardPanel(application, listener);
        List<Candidate> candidates = new ArrayList<>();
        for (int i = 0; i < 350; i++) candidates.add(new Candidate("many", "𒀭" + i, "note " + i, true));
        panel.setCandidates("many", candidates);
        assertFalse(panel.isExpanded());
        assertNull(findDescription(panel, "𒀭349, many, note 349", View.class));
        requireDescription(panel, "Expand all 350 suggestions").performClick();
        assertTrue(panel.isExpanded());
        layout(panel);
        ListView expanded = findList(panel);
        assertNotNull(expanded);
        int count = 0;
        for (int row = 0; row < expanded.getCount(); row++) {
            count += ((List<?>) expanded.getItemAtPosition(row)).size();
        }
        assertEquals(candidates.size(), count);
        assertTrue(expanded.getChildCount() < expanded.getCount());
        expanded.setSelection(expanded.getCount() - 1);
        layout(panel);
        View last = requireDescription(panel, "𒀭349, many, note 349");
        assertTrue(last.performClick());
        assertEquals("𒀭349", listener.lastCandidate.output);
        assertTrue(panel.closeTransientPanels());
        assertFalse(panel.isExpanded());
        assertFalse(panel.closeTransientPanels());
    }

    private static void layout(View panel) {
        int width = panel.getResources().getDisplayMetrics().widthPixels;
        panel.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        panel.layout(0, 0, width, panel.getMeasuredHeight());
    }

    private static ListView findList(View root) {
        if (root instanceof ListView list) return list;
        if (root instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                ListView child = findList(group.getChildAt(i));
                if (child != null) return child;
            }
        }
        return null;
    }

    @Test public void unmatchedReadingsKeepTheirRawTextAndPrivateFieldsHideTheCandidateUi() {
        preferences.shared().edit().putBoolean(ImePreferences.WE_BOARD, true).apply();
        RecordingListener listener = new RecordingListener();
        KeyboardPanel panel = new KeyboardPanel(application, listener);
        panel.setCandidates("missing", Collections.emptyList());
        assertNull(findDescription(panel, "Expand all 0 suggestions", View.class));
        assertNull(findDescription(panel, "Keep typed text missing", View.class));
        assertEquals(0, listener.rawSelections);
        panel.setSensitive(true);
        assertFalse(panel.isExpanded());
        assertNull(findDescription(panel, "Keep typed text missing", View.class));
        assertNotNull(findDescription(panel, "Dictionary disabled in this private field", View.class));
        assertNull(findDescription(panel, "Paste clipboard", View.class));
        assertNull(findDescription(panel, "Expand all 0 suggestions", View.class));
    }

    @Test public void microphoneIsOptionalAndThreePredictionsShareTheTypingStrip() {
        preferences.shared().edit().putBoolean(ImePreferences.WE_BOARD, false).apply();
        KeyboardPanel panel = new KeyboardPanel(application, new RecordingListener());
        requireDescription(panel, "Keyboard tools");
        requireDescription(panel, "Voice typing");
        panel.setCandidates("teh", List.of(Candidate.word("teh", "the", true),
                Candidate.word("teh", "ten", false), Candidate.word("teh", "tea", false)));
        layout(panel);
        requireDescription(panel, "Voice typing");
        assertNull(findDescription(panel, "Keyboard tools", View.class));
        preferences.shared().edit().putBoolean(ImePreferences.HIDE_MIC_WHILE_TYPING, true).commit();
        panel.reloadPreferences();
        layout(panel);
        assertNull(findDescription(panel, "Voice typing", View.class));
        assertNull(findDescription(panel, "Keep typed text teh", View.class));
        int first = requireDescription(panel, "the, teh").getWidth();
        assertTrue(first > panel.getWidth() * .30f);
        assertEquals(first, requireDescription(panel, "ten, teh").getWidth());
        assertEquals(first, requireDescription(panel, "tea, teh").getWidth());
        preferences.shared().edit().putBoolean(ImePreferences.HIDE_MIC_WHILE_TYPING, false).commit();
        panel.reloadPreferences();
        requireDescription(panel, "Voice typing");
        assertNull(findDescription(panel, "Keyboard tools", View.class));
        panel.setCandidates("", Collections.emptyList());
        requireDescription(panel, "Keyboard tools");
    }

    @Test public void suggestionUpdatesKeepTheKeyboardStillAndRejectPendingChoices() {
        RecordingListener listener = new RecordingListener();
        KeyboardPanel panel = new KeyboardPanel(application, listener);
        int width = View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY);
        panel.measure(width, View.MeasureSpec.UNSPECIFIED);
        int height = panel.getMeasuredHeight();
        View delete = requireDescription(panel, "Delete");

        Candidate sky = new Candidate("sky", "𒀭", "", true);
        panel.setCandidates("sky", Collections.singletonList(sky));
        View choice = requireDescription(panel, "𒀭, sky");
        panel.setReading("skyline");
        assertTrue(choice.performClick());
        assertEquals(0, listener.candidateSelections);
        panel.setCandidates("skyline", Collections.emptyList());
        panel.measure(width, View.MeasureSpec.UNSPECIFIED);
        assertEquals(height, panel.getMeasuredHeight());
        assertSame(delete, requireDescription(panel, "Delete"));
    }

    @Test public void themeAndAppearancePreferencesAreAppliedToTheActualKeyboardViews() {
        preferences.shared().edit().putBoolean(ImePreferences.WE_BOARD, true).apply();
        preferences.shared().edit().putString("theme", "light").commit();
        KeyboardPanel panel = new KeyboardPanel(application, new RecordingListener());
        int lightColor = ((ColorDrawable) panel.getBackground()).getColor();
        preferences.shared().edit().putString("theme", "dark")
                .putBoolean("number_row", true).putBoolean("key_borders", false)
                .putString("one_handed", "right").putInt("candidate_size", 32).commit();
        panel.reloadPreferences();
        int darkColor = ((ColorDrawable) panel.getBackground()).getColor();
        assertNotEquals(lightColor, darkColor);
        Set<String> text = new HashSet<>();
        collectText(panel, text);
        assertTrue(text.contains("1"));
        assertTrue(text.contains("0"));
        panel.setCandidates("an", Collections.singletonList(new Candidate("an", "𒀭", "sky", true)));
        TextView candidate = (TextView) requireDescription(panel, "𒀭, an, sky");
        assertEquals(32 * application.getResources().getDisplayMetrics().scaledDensity,
                candidate.getTextSize(), 0.01f);
        panel.setInputKind(2);
        assertNotNull(findDescription(panel, "#", View.class));
    }

    @Test public void typingRowsAndBottomActionsStayAlignedAcrossPages() {
        RecordingListener listener = new RecordingListener();
        KeyboardPanel panel = new KeyboardPanel(application, listener);
        layout(panel);
        View digit = requireDescription(panel, "1");
        View q = requireDescription(panel, "q, hold for %");
        View a = requireDescription(panel, "a, hold for @");
        View comma = requireDescription(panel, "Comma. Hold for emoji");
        View globe = requireDescription(panel, "Switch keyboard. Hold to choose a keyboard");
        View enter = requireDescription(panel, "Enter");
        assertEquals(digit.getLeft(), q.getLeft());
        assertEquals(q.getLeft() + q.getWidth() / 2f, a.getLeft(), 1f);
        assertEquals(comma.getRight(), globe.getLeft());
        int bottomY = ((View) comma.getParent()).getTop();

        requireDescription(panel, "Numbers and symbols").performClick();
        layout(panel);
        View symbolComma = requireDescription(panel, ",");
        assertEquals(bottomY, ((View) symbolComma.getParent()).getTop());
        assertEquals(comma.getLeft(), symbolComma.getLeft());
        assertEquals(enter.getLeft(), requireDescription(panel, "Enter").getLeft());
        requireDescription(panel, "'").performClick();
        assertEquals("'", listener.literalText);
        requireDescription(panel, "q, hold for %");

        preferences.shared().edit().putBoolean(ImePreferences.NUMBER_ROW, false).apply();
        panel.reloadPreferences();
        assertNull(findDescription(panel, "1", View.class));
        requireDescription(panel, "q, hold for 1");
    }

    @Test public void languageHoldsOpenAnAttachedChooserAndKeepBothIpaLayoutsDistinct() {
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            preferences.shared().edit().putString(ImePreferences.ENABLED_LAYOUTS,
                    "en-US,mul-chart,mul-qwerty,ja-JP").apply();
            preferences.setActiveLayout("mul-chart");
            List<String> actions = new ArrayList<>();
            RecordingListener listener = new RecordingListener() {
                @Override public void onLayout(String id) { actions.add(id); }
                @Override public void onTool(String id) { actions.add(id); }
                @Override public void onSwitchIme() { actions.add("system"); }
            };
            KeyboardPanel panel = new KeyboardPanel(controller.get(), listener);
            controller.get().setContentView(panel);
            layout(panel);
            View globe = requireDescription(panel, "Switch keyboard. Hold to choose a keyboard");
            pressAndRelease(globe, 150);
            Dialog chooser = ShadowDialog.getLatestDialog();
            assertTrue(chooser.isShowing());
            assertEquals(WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG,
                    chooser.getWindow().getAttributes().type);
            assertEquals(panel.getWindowToken(), chooser.getWindow().getAttributes().token);
            assertEquals(1, listener.holds);
            assertTrue(actions.isEmpty());
            View contents = chooser.getWindow().getDecorView();
            assertTrue(requireDescription(contents, "International Phonetic Alphabet, IPA Chart").isSelected());
            View alternate = requireDescription(contents, "International Phonetic Alphabet, QWERTY");
            assertFalse(alternate.isSelected());
            requireDescription(contents, "日本語, QWERTY");
            assertNull(findDescription(contents, "Русский (Россия), Русская", View.class));
            alternate.performClick();
            assertEquals(List.of("mul-qwerty"), actions);
            assertFalse(chooser.isShowing());
            Shadows.shadowOf(Looper.getMainLooper()).idle();

            View space = requireDescription(panel, "Space. Swipe left or right to move the cursor. Hold to switch keyboard.");
            pressAndRelease(space, 150);
            Dialog reopened = ShadowDialog.getLatestDialog();
            assertTrue(reopened.isShowing());
            assertEquals(0, listener.spaces);
            ArrayList<View> matches = new ArrayList<>();
            reopened.getWindow().getDecorView().findViewsWithText(matches,
                    "Language settings", View.FIND_VIEWS_WITH_TEXT);
            assertEquals(1, matches.size());
            matches.get(0).performClick();
            assertEquals(List.of("mul-qwerty", "languages"), actions);
            assertFalse(reopened.isShowing());
            Shadows.shadowOf(Looper.getMainLooper()).idle();

            preferences.shared().edit().putString(ImePreferences.TOOLBAR_ORDER, "language_switcher").apply();
            panel.reloadPreferences();
            layout(panel);
            requireDescription(panel, "Languages").performClick();
            Dialog tools = ShadowDialog.getLatestDialog();
            matches.clear();
            tools.getWindow().getDecorView().findViewsWithText(matches,
                    "System keyboards", View.FIND_VIEWS_WITH_TEXT);
            assertEquals(1, matches.size());
            matches.get(0).performClick();
            assertEquals(List.of("mul-qwerty", "languages", "system"), actions);
        }
    }

    @Test public void overlappingThumbsCommitInContactOrderAndDisarmTheOldHold() {
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            RecordingListener listener = new RecordingListener();
            KeyboardPanel panel = new KeyboardPanel(controller.get(), listener);
            controller.get().setContentView(panel);
            layout(panel);
            View a = requireDescription(panel, "a, hold for @");
            View n = requireDescription(panel, "n, hold for !");
            touch(a, MotionEvent.ACTION_DOWN);
            touch(n, MotionEvent.ACTION_DOWN);
            assertEquals("a", listener.literalText);
            assertFalse(a.isPressed());
            touch(n, MotionEvent.ACTION_UP);
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(180, TimeUnit.MILLISECONDS);
            touch(a, MotionEvent.ACTION_UP);
            assertEquals("an", listener.literalText);
            touch(a, MotionEvent.ACTION_DOWN);
            touch(requireDescription(panel, "Delete"), MotionEvent.ACTION_DOWN);
            assertEquals("ana", listener.literalText);
            assertEquals(1, listener.deletions);
            touch(requireDescription(panel, "Delete"), MotionEvent.ACTION_UP);
            touch(a, MotionEvent.ACTION_UP);
            assertEquals("ana", listener.literalText);
        }
    }

    @Test public void gearToolsAndMicrophoneTickSilentlyOnContactOnce() {
        List<String> actions = new ArrayList<>();
        RecordingListener listener = new RecordingListener() {
            @Override public void onSettings() { actions.add("settings"); }
            @Override public void onTool(String tool) { actions.add(tool); }
        };
        KeyboardPanel panel = new KeyboardPanel(application, listener);
        layout(panel);
        View gear = requireDescription(panel, "Settings");
        touch(gear, MotionEvent.ACTION_DOWN);
        assertEquals(List.of(-1), listener.sounds);
        assertTrue(actions.isEmpty());
        touch(gear, MotionEvent.ACTION_UP);
        assertEquals(List.of(-1), listener.sounds);
        assertEquals(List.of("settings"), actions);

        View tools = requireDescription(panel, "Keyboard tools");
        touch(tools, MotionEvent.ACTION_DOWN);
        assertEquals(List.of(-1, -1), listener.sounds);
        touch(tools, MotionEvent.ACTION_UP);
        requireDescription(panel, "Close keyboard tools").performClick();
        assertEquals(List.of(-1, -1, -1), listener.sounds);

        View mic = requireDescription(panel, "Voice typing");
        touch(mic, MotionEvent.ACTION_DOWN);
        assertEquals(List.of(-1, -1, -1, -1), listener.sounds);
        touch(mic, MotionEvent.ACTION_UP);
        assertEquals(List.of("settings", "voice"), actions);
        assertEquals(4, listener.sounds.size());
    }

    @Test public void globeTicksAtContactBeforeSwitchingLayout() {
        List<String> layouts = new ArrayList<>();
        RecordingListener listener = new RecordingListener() {
            @Override public void onLayout(String id) { layouts.add(id); }
        };
        KeyboardPanel panel = new KeyboardPanel(application, listener);
        layout(panel);
        View globe = requireDescription(panel, "Switch keyboard. Hold to choose a keyboard");
        touch(globe, MotionEvent.ACTION_DOWN);
        assertEquals(List.of(-1), listener.sounds);
        assertTrue(layouts.isEmpty());
        touch(globe, MotionEvent.ACTION_UP);
        assertEquals(1, layouts.size());
        assertEquals(List.of(-1), listener.sounds);
    }

    @Test public void suggestionTapTicksOnceAndScrollCancellationStaysQuiet() {
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            RecordingListener listener = new RecordingListener();
            KeyboardPanel panel = new KeyboardPanel(controller.get(), listener);
            controller.get().setContentView(panel);
            panel.setCandidates("teh", List.of(Candidate.word("teh", "the", true)));
            layout(panel);
            View suggestion = requireDescription(panel, "the, teh");
            touch(suggestion, MotionEvent.ACTION_DOWN);
            // This is the event a scrolling parent delivers when it takes the gesture.
            touch(suggestion, MotionEvent.ACTION_CANCEL);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertTrue(listener.sounds.isEmpty());
            assertEquals(0, listener.candidateSelections);

            touch(suggestion, MotionEvent.ACTION_DOWN);
            assertTrue(listener.sounds.isEmpty());
            touch(suggestion, MotionEvent.ACTION_UP);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals(List.of(AudioManager.FX_KEYPRESS_STANDARD), listener.sounds);
            assertEquals(1, listener.candidateSelections);
            assertEquals("the", listener.lastCandidate.output);
        }
    }

    @Test public void cursorTicksOnlyOnMovementAndTypingKeysKeepTheirSounds() {
        RecordingListener listener = new RecordingListener();
        KeyboardPanel panel = new KeyboardPanel(application, listener);
        layout(panel);
        View space = requireDescription(panel, "Space. Swipe left or right to move the cursor. Hold to switch keyboard.");
        float center = space.getWidth() / 2f;
        float density = space.getResources().getDisplayMetrics().density;
        touch(space, MotionEvent.ACTION_DOWN);
        touch(space, MotionEvent.ACTION_MOVE, center + density * 3);
        assertEquals(0, listener.steps);
        touch(space, MotionEvent.ACTION_MOVE, center + density * 11);
        touch(space, MotionEvent.ACTION_MOVE, center + density * 12);
        assertEquals(1, listener.cursor);
        assertEquals(1, listener.steps);
        touch(space, MotionEvent.ACTION_MOVE, center + density * 21);
        touch(space, MotionEvent.ACTION_UP, center + density * 21);
        assertEquals(2, listener.cursor);
        assertEquals(2, listener.steps);
        assertEquals(0, listener.spaces);

        for (String description : List.of("a, hold for @", "Delete", "Enter")) {
            View key = requireDescription(panel, description);
            touch(key, MotionEvent.ACTION_DOWN);
            touch(key, MotionEvent.ACTION_UP);
        }
        assertEquals(List.of(AudioManager.FX_KEYPRESS_SPACEBAR, AudioManager.FX_KEYPRESS_STANDARD,
                AudioManager.FX_KEYPRESS_DELETE, AudioManager.FX_KEYPRESS_RETURN), listener.sounds);
    }

    @Test public void movingBetweenHeldAlternatesTicksOncePerChangedSelection() {
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            RecordingListener listener = new RecordingListener();
            KeyboardPanel panel = new KeyboardPanel(controller.get(), listener);
            controller.get().setContentView(panel);
            layout(panel);
            View key = requireDescription(panel, "a, hold for @");
            touch(key, MotionEvent.ACTION_DOWN);
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(150, TimeUnit.MILLISECONDS);
            assertEquals(1, listener.holds);
            assertEquals(0, listener.steps);
            PopupWindow popup = Shadows.shadowOf(application).getLatestPopupWindow();
            assertNotNull(popup);
            View options = popup.getContentView();
            options.measure(View.MeasureSpec.makeMeasureSpec(popup.getWidth(), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(popup.getHeight(), View.MeasureSpec.EXACTLY));
            options.layout(0, 0, popup.getWidth(), popup.getHeight());
            View accent = requireDescription(options, "à");
            int[] location = new int[2];
            accent.getLocationOnScreen(location);
            float screenX = location[0] + accent.getWidth() / 2f;
            float screenY = location[1] + accent.getHeight() / 2f;
            key.getLocationOnScreen(location);
            for (int action : List.of(MotionEvent.ACTION_MOVE, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP)) {
                long time = SystemClock.uptimeMillis();
                MotionEvent event = MotionEvent.obtain(time, time, action, screenX, screenY, 0);
                event.offsetLocation(-location[0], -location[1]);
                key.dispatchTouchEvent(event);
                event.recycle();
            }
            assertEquals("à", listener.literalText);
            assertEquals(1, listener.steps);
            assertEquals(List.of(AudioManager.FX_KEYPRESS_STANDARD), listener.sounds);
        }
    }

    private static void touch(View key, int action) {
        touch(key, action, key.getWidth() / 2f);
    }

    private static void touch(View key, int action, float x) {
        long time = SystemClock.uptimeMillis();
        MotionEvent event = MotionEvent.obtain(time, time, action, x, key.getHeight() / 2f, 0);
        key.dispatchTouchEvent(event);
        event.recycle();
    }

    @Test public void keyTouchDistinguishes149MsTapsFrom150MsHolds() {
        ShadowChoreographer.setPaused(true);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            RecordingListener listener = new RecordingListener();
            KeyboardPanel panel = new KeyboardPanel(controller.get(), listener);
            controller.get().setContentView(panel);
            layout(panel);
            View o = requireDescription(panel, "o, hold for {");
            pressAndRelease(o, 149);
            assertEquals("o", listener.literalText);
            assertEquals(0, listener.holds);
            pressAndRelease(o, 150);
            assertEquals("o{", listener.literalText);
            assertEquals(1, listener.holds);
            assertEquals(0, listener.steps);
            assertEquals(List.of(AudioManager.FX_KEYPRESS_STANDARD, AudioManager.FX_KEYPRESS_STANDARD),
                    listener.sounds);

            View comma = requireDescription(panel, "Comma. Hold for emoji");
            pressAndRelease(comma, 150);
            assertEquals("o{", listener.literalText);
            requireDescription(panel, "Return to keyboard").performClick();
            layout(panel);

            View delete = requireDescription(panel, "Delete");
            pressAndRelease(delete, 149);
            assertEquals(1, listener.deletions);
            pressAndRelease(delete, 150);
            assertEquals(3, listener.deletions);

            preferences.shared().edit().putInt(ImePreferences.LONG_PRESS_DELAY, 350).apply();
            panel.reloadPreferences();
            layout(panel);
            pressAndRelease(requireDescription(panel, "o, hold for {"), 150);
            assertEquals("o{o", listener.literalText);
        }
    }

    private static void pressAndRelease(View key, long heldMs) {
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        long start = SystemClock.uptimeMillis();
        float x = key.getWidth() / 2f;
        float y = key.getHeight() / 2f;
        MotionEvent down = MotionEvent.obtain(start, start, MotionEvent.ACTION_DOWN, x, y, 0);
        key.dispatchTouchEvent(down);
        down.recycle();
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(heldMs, TimeUnit.MILLISECONDS);
        MotionEvent up = MotionEvent.obtain(start, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y, 0);
        key.dispatchTouchEvent(up);
        up.recycle();
    }

    private static View requireDescription(View root, String description) {
        View result = findDescription(root, description, View.class);
        assertNotNull("Missing accessible control: " + description, result);
        return result;
    }

    private static View findDescription(View root, String description, Class<? extends View> type) {
        if (root.getVisibility() != View.VISIBLE) return null;
        if (type.isInstance(root) && description.contentEquals(
                root.getContentDescription() == null ? "" : root.getContentDescription())) return root;
        if (root instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findDescription(group.getChildAt(i), description, type);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static void collectText(View root, Set<String> result) {
        if (root instanceof TextView text) result.add(text.getText().toString());
        if (root instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) collectText(group.getChildAt(i), result);
        }
    }

    @Test public void globeVisitsAllPhoneLayoutsAndTheActualKeysEmitTheirLabels() {
        RecordingListener listener = new RecordingListener() {
            @Override public void onLayout(String id) { preferences.setActiveLayout(id); }
        };
        KeyboardPanel panel = new KeyboardPanel(application, listener);
        String[] samples = {"q", "ק", "ς", "й", "ʔ", "q", "q", "ㅂ", "q", "q", "ɡ", "క"};
        StringBuilder expected = new StringBuilder();
        assertTrue(preferences.weBoardEnabled());
        assertEquals(samples.length, preferences.enabledLayouts().size());
        for (String sample : samples) {
            panel.reloadPreferences();
            layout(panel);
            Set<String> labels = new HashSet<>();
            collectText(panel, labels);
            assertTrue(labels.contains(org.weboard.ime.data.Layouts.label(preferences.activeLayout())));
            ArrayList<View> matches = new ArrayList<>();
            panel.findViewsWithText(matches, sample, View.FIND_VIEWS_WITH_TEXT);
            View key = matches.stream().filter(v -> sample.equals(v.getTag())).findFirst().orElseThrow();
            key.performClick();
            expected.append(sample);
            assertEquals(expected.toString(), listener.literalText);
            requireDescription(panel, "Switch keyboard. Hold to choose a keyboard").performClick();
        }
        assertEquals("en-US", preferences.activeLayout());
    }

    private static class RecordingListener implements KeyboardPanel.Listener {
        final List<Integer> sounds = new ArrayList<>();
        int holds, steps, cursor, spaces;
        @Override public void onKeyPress(int sound) { sounds.add(sound); }
        @Override public void onKeyHold() { holds++; }
        @Override public void onSelectionStep() { steps++; }
        Candidate lastCandidate;
        int candidateSelections;
        int rawSelections;
        int deletions;
        String literalText = "";
        @Override public void onText(String text) { literalText += text; }
        @Override public void onBackspace() { deletions++; }
        @Override public void onSpace() { spaces++; }
        @Override public void onEnter() { }
        @Override public void onShift(boolean lock) { }
        @Override public void onCandidate(Candidate candidate) {
            lastCandidate = candidate;
            candidateSelections++;
        }
        @Override public void onRawText() { rawSelections++; }
        @Override public void onSettings() { }
        @Override public void onSwitchIme() { }
        @Override public void onModeToggle() { }
        @Override public void onCursorMove(int delta) { cursor += delta; }
        @Override public void onToggleIncognito() { }
        @Override public void onPaste() { }
        @Override public void onHideKeyboard() { }
    }

    private static void resetRepositorySingleton() throws Exception {
        Field field = DictionaryRepository.class.getDeclaredField("instance");
        field.setAccessible(true);
        field.set(null, null);
    }

    private static void assertOutputs(List<Candidate> actual, String... expected) {
        List<String> output = new ArrayList<>();
        for (Candidate candidate : actual) output.add(candidate.output);
        assertEquals(Arrays.asList(expected), output);
    }
}
