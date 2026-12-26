package org.weboard.ime;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.weboard.core.Candidate;
import org.weboard.core.CandidateEngine;
import org.weboard.core.DictionaryParser;
import org.weboard.core.Entry;
import org.weboard.ime.data.ImePreferences;
import org.weboard.ime.data.ClipboardHistory.Clip;
import org.weboard.ime.data.ClipParts;
import org.weboard.ime.data.TypingModel;
import org.weboard.ime.ui.KeyboardPanel;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Renders the actual Android Views with Robolectric's native graphics engine.
 * These are test-runtime previews, not photographs or physical-device screenshots.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w412dp-h915dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class KeyboardRenderingTest {
    @Test public void recentClipOffersFullTextAndExactPartsOnlyWhileEligible() {
        Activity activity = activity(null);
        List<String> pasted = new ArrayList<>();
        KeyboardPanel panel = new KeyboardPanel(activity, new NoOpListener() {
            @Override public void onPasteClipPart(Clip clip, ClipParts.Part part) {
                pasted.add(part == null ? clip.text() : part.text(clip.text()));
            }
        });
        activity.setContentView(panel);
        String text = "Email me at Me@Example.com";
        Clip clip = new Clip("token", text, System.currentTimeMillis(), false);
        panel.setClipboardAvailable(true);
        panel.setQuickClip(clip);
        assertNotNull(findDescription(panel, "Paste copied text: " + text));
        View email = findDescription(panel, "Paste Email: Me@Example.com");
        assertNotNull(email);
        assertTrue(email.performClick());
        assertEquals(List.of("Me@Example.com"), pasted);
        panel.setQuickClip(clip);
        View old = findDescription(panel, "Paste Email: Me@Example.com");
        panel.setClipboardAvailable(false);
        old.performClick();
        assertEquals(List.of("Me@Example.com"), pasted);
        assertTrue(findDescription(panel, "Paste Email: Me@Example.com") == null);
    }

    @Test public void agentModelReplyPersists() throws Exception {
        Activity activity = activity(null);
        // Captured reply to a two-row shortcut and connected-button request.
        String response = """
            {"title":"Keyboard shortcuts and Key wizard","place":"home","options":{"rows":[[{"label":"Hi","text":"Hello there!"},"🐇"],["←","→"]],"ui":[{"target":"agent","when":"connected","title":"Key wizard","size":24,"subtitle":"Talk","subtitleSize":12}]},"blocks":[]}
            """;
        String options = new org.json.JSONObject(response).getJSONObject("options").toString();
        assertTrue(app.optagent.SettingsAdapter.apply(activity, options));
        StringBuilder typed = new StringBuilder();
        KeyboardPanel panel = new KeyboardPanel(activity, new NoOpListener() {
            @Override public void onShortcut(String text) { typed.append(text); }
        });
        activity.setContentView(panel);
        panel.reloadPreferences();
        render(panel, "weboard-model.png", "Hi", "q");
        assertTrue(findText(panel, "Hi").performClick());
        assertTrue(findText(panel, "🐇").performClick());
        assertTrue(findText(panel, "←").performClick());
        assertTrue(findText(panel, "→").performClick());
        assertEquals("Hello there!🐇←→", typed.toString());
        SettingsViews settings = new SettingsViews(activity, false);
        settings.refreshLabels(() -> true);
        View button = settings.preferenceRow("Connect agent", null, SettingsIcon.Kind.AGENT, () -> {});
        assertTrue(findText(button, "Key wizard").getTextSize() > findText(button, "Talk").getTextSize());
        settings.refreshLabels(() -> false);
        assertNotNull(findText(settings.preferenceRow("Connect agent", null, SettingsIcon.Kind.AGENT, () -> {}), "Connect agent"));
        assertTrue(app.optagent.SettingsAdapter.apply(activity, "{}"));
    }

    @Test public void agentShortcutsAndSettings() throws Exception {
        Activity activity = activity(null);
        String options = """
            {"rows":[[{"label":"Hello","text":"Hello there! ","width":2,"color":"#FFFFFF","background":"#345678"},"👨‍👩‍👧"],
                     ["♡","❤️","≈"]],
             "ui":[{"target":"agent","when":"connected","title":"Workshop","size":24,
                    "subtitle":"Talk to my agent","subtitleSize":12}]}
            """;
        assertTrue(app.optagent.SettingsAdapter.apply(activity, options));
        ImePreferences fresh = ImePreferences.forTyping(activity);
        assertEquals(2, fresh.toolRows().size());
        assertEquals("Hello there! ", fresh.toolRows().get(0).get(0).text());
        assertEquals(2, fresh.toolRows().get(0).get(0).width());
        assertEquals(options, fresh.shared().getString(org.weboard.ime.data.KeyboardTools.KEY, null));
        String metrics = app.optagent.SettingsAdapter.read(activity);
        assertEquals(5, new org.json.JSONObject(metrics).getInt("extraKeys"));
        assertTrue(!metrics.contains("Hello") && !metrics.contains("Workshop"));
        SettingsViews settings = new SettingsViews(activity, false);
        settings.refreshLabels(() -> true);
        View connected = settings.preferenceRow("Connect agent", null, SettingsIcon.Kind.AGENT, () -> {});
        assertNotNull(findText(connected, "Workshop"));
        assertTrue(findText(connected, "Workshop").getTextSize() > findText(connected, "Talk to my agent").getTextSize());
        settings.refreshLabels(() -> false);
        assertNotNull(findText(settings.preferenceRow("Connect agent", null, SettingsIcon.Kind.AGENT, () -> {}), "Connect agent"));
        StringBuilder typed = new StringBuilder();
        KeyboardPanel panel = new KeyboardPanel(activity, new NoOpListener() {
            @Override public void onShortcut(String text) { typed.append(text); }
        });
        activity.setContentView(panel);
        render(panel, "weboard-shortcuts.png", "Hello", "q");
        View hello = findDescription(panel, "Hello there! ");
        assertTrue(hello.performClick());
        assertTrue(findDescription(panel, "👨‍👩‍👧").performClick());
        assertTrue(findDescription(panel, "❤️").performClick());
        assertEquals("Hello there! 👨‍👩‍👧❤️", typed.toString());
        panel.setSensitive(true);
        assertTrue(findText(panel, "Hello") == null);
        hello.performClick(); // A previously captured action must also respect field changes.
        assertEquals("Hello there! 👨‍👩‍👧❤️", typed.toString());
        panel.setSensitive(false);
        panel.setInputKind(2);
        assertTrue(findDescription(panel, "👨‍👩‍👧") == null);
        for (String invalid : List.of("{\"rows\":[[]]}", "{\"rows\":[[{\"label\":\"A\",\"text\":\"a\\nb\"}]]}",
                "{\"ui\":[{\"target\":\"privacy\",\"title\":\"bad\"}]}",
                "{\"rows\":[[{\"label\":\"A\",\"text\":\"b\",\"action\":\"send\"}]]}")) {
            assertTrue(!app.optagent.SettingsAdapter.apply(activity, invalid));
            assertEquals(options, fresh.shared().getString(org.weboard.ime.data.KeyboardTools.KEY, null));
        }
        assertTrue(app.optagent.SettingsAdapter.apply(activity, "{}"));
        panel.setInputKind(0);
        panel.reloadPreferences();
        assertTrue(findText(panel, "Hello") == null);
        assertTrue(ImePreferences.forTyping(activity).toolRows().isEmpty());
    }

    @Test public void agentKeysAreLocalAndReversible() throws Exception {
        Activity activity = activity(null);
        ImePreferences base = new ImePreferences(activity);
        base.shared().edit().putInt(ImePreferences.KEY_HEIGHT, 51).putString("pinned_clip", "private").commit();
        StringBuilder typed = new StringBuilder();
        KeyboardPanel panel = new KeyboardPanel(activity, new NoOpListener() {
            @Override public void onText(String text) { typed.append(text); }
        });
        activity.setContentView(panel);
        String options = "{\"symbols\":\"∑∫π𒈗\",\"keyHeight\":58,\"accent\":\"#882200\",\"autoCorrect\":false}";
        assertTrue(app.optagent.SettingsAdapter.apply(activity, options));
        panel.reloadPreferences();
        render(panel, "weboard-extra.png", "∑", "π", "𒈗", "q", "English");
        assertTrue(findDescription(panel, "∑").performClick());
        assertTrue(findDescription(panel, "𒈗").performClick());
        assertEquals("∑𒈗", typed.toString());
        assertEquals(51, base.keyHeight());
        assertTrue(base.autoCorrect());
        assertEquals(58, ImePreferences.forTyping(activity).keyHeight());
        assertTrue(!ImePreferences.forTyping(activity).autoCorrect());
        String metrics = app.optagent.SettingsAdapter.read(activity);
        assertTrue(!metrics.contains("private") && !metrics.contains("𒈗"));
        assertEquals(4, new org.json.JSONObject(metrics).getInt("extraKeys"));
        for (String invalid : List.of("{\"symbols\":\"a b\"}", "{\"symbols\":\"12345678901\"}",
                "{\"symbols\":\"a\\u202eb\"}", "{\"keyHeight\":100}", "{\"accent\":\"invalid\"}",
                "{\"incognito\":false}", "{\"numberRow\":true,\"unrecognized\":true}")) {
            assertTrue(!app.optagent.SettingsAdapter.apply(activity, invalid));
            assertEquals(58, ImePreferences.forTyping(activity).keyHeight());
        }
        panel.setSensitive(true);
        assertTrue(findDescription(panel, "∑") == null);
        panel.setSensitive(false);
        panel.setInputKind(1);
        assertTrue(findDescription(panel, "∑") == null);
        panel.setInputKind(0);
        assertNotNull(findDescription(panel, "∑"));
        base.shared().edit().putInt(ImePreferences.KEY_HEIGHT, 47).commit();
        assertTrue(app.optagent.SettingsAdapter.apply(activity, "{}"));
        panel.reloadPreferences();
        assertTrue(findDescription(panel, "∑") == null);
        assertEquals(47, ImePreferences.forTyping(activity).keyHeight());
        assertTrue(ImePreferences.forTyping(activity).autoCorrect());
        assertEquals("private", base.shared().getString("pinned_clip", null));
        activity.finish();
    }

    @Test public void slateKeyboardAndToolsRenderAtTheSameHeight() throws Exception {
        Activity activity = activity(null);
        KeyboardPanel panel = new KeyboardPanel(activity, new NoOpListener());
        activity.setContentView(panel);
        panel.setShiftState(1);
        render(panel, "weboard-slate.png", "1", "0", "Q", "A", "Z", "?123", ",", ".", "English");
        int height = panel.getMeasuredHeight();
        assertTrue(findDescription(panel, "Keyboard tools").performClick());
        render(panel, "weboard-tools.png", "GIF", "Sticker", "Emoji", "Theme", "Text editing", "Resize");
        assertEquals(height, panel.getMeasuredHeight());
        assertTrue(findDescription(panel, "Close keyboard tools").performClick());
        panel.setCandidates("teh", List.of(Candidate.word("teh", "the", true),
                Candidate.word("teh", "ten", false), Candidate.word("teh", "tea", false)));
        render(panel, "weboard-predictions.png", "the", "ten", "tea");
        assertEquals(height, panel.getMeasuredHeight());
        activity.finish();
    }

    @Test public void darkKeyboardRendersTheActualWomanCandidates() throws Exception {
        renderWoman("dark", "weboard-dark.png");
    }

    @Test public void lightKeyboardRendersTheActualWomanCandidates() throws Exception {
        renderWoman("light", "weboard-light.png");
    }

    @Test public void expandedPanelRendersTheRenCandidates() throws Exception {
        Activity activity = activity("dark");
        KeyboardPanel panel = new KeyboardPanel(activity, new NoOpListener());
        activity.setContentView(panel);
        List<Candidate> candidates = new CandidateEngine(starterEntries(activity))
                .lookup("ren", false, false, Collections.emptyMap());
        assertTrue("Expanded preview must demonstrate more than six candidates", candidates.size() > 6);
        panel.setCandidates("ren", candidates);
        View expand = findDescription(panel, "Expand all " + candidates.size() + " suggestions");
        assertNotNull(expand);
        assertTrue(expand.performClick());
        assertTrue(panel.isExpanded());
        assertNotNull(findDescription(panel, "Collapse suggestions"));
        render(panel, "weboard-expanded.png", "ABC", "English", "人", "𒈗", "仁", "任");
        activity.finish();
    }

    @Test public void earlyLetterPreviewPaintsAlongsideThePaleoHebrewLetter() throws Exception {
        Activity activity = activity("light");
        KeyboardPanel panel = new KeyboardPanel(activity, new NoOpListener());
        activity.setContentView(panel);
        List<Candidate> candidates = new CandidateEngine(starterEntries(activity))
                .lookup("ox head", false, false, Collections.emptyMap());
        assertTrue(candidates.stream().anyMatch(candidate -> candidate.protoSinaitic));
        panel.setCandidates("ox head", candidates);
        assertTrue(findDescription(panel, "Expand all " + candidates.size() + " suggestions").performClick());
        render(panel, "weboard-early-letters.png", "𐤀", "𓃾");
        activity.finish();
    }

    private void renderWoman(String theme, String filename) throws Exception {
        Activity activity = activity(theme);
        KeyboardPanel panel = new KeyboardPanel(activity, new NoOpListener());
        activity.setContentView(panel);
        List<Candidate> mappings = new CandidateEngine(starterEntries(activity))
                .lookup("woman", false, false, Collections.emptyMap());
        List<Candidate> words = new TypingModel(activity).suggest("en-US", "woman", "");
        assertTrue(!words.isEmpty());
        List<Candidate> candidates = TypingModel.combine(words, mappings);
        panel.setCandidates("woman", candidates);
        assertEquals(4, mappings.size());
        assertNotNull(findDescription(panel, "Expand all " + candidates.size() + " suggestions"));
        assertTrue(candidates.get(0).word && candidates.get(1).word);
        List<String> labels = new ArrayList<>(List.of("?123", "English", ",", ".",
                candidates.get(0).output, candidates.get(1).output, "女"));
        for (char letter : "abcdefghijklmnopqrstuvwxyz".toCharArray()) labels.add(String.valueOf(letter));
        render(panel, filename, labels.toArray(String[]::new));
        assertTrue(findDescription(panel, "Expand all " + candidates.size() + " suggestions").performClick());
        assertTrue(panel.isExpanded());
        assertNotNull(findDescriptionStartingWith(panel, "𒃲𒊩, woman"));
        activity.finish();
    }

    private Activity activity(String theme) {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        new ImePreferences(activity).shared().edit().clear().putString("theme", theme)
                .putBoolean(ImePreferences.WE_BOARD, theme != null)
                .putBoolean("haptics", false).commit();
        return activity;
    }

    private List<Entry> starterEntries(Activity activity) throws Exception {
        try (InputStreamReader reader = new InputStreamReader(
                activity.getAssets().open("dictionary.txt"), StandardCharsets.UTF_8)) {
            return DictionaryParser.parse(reader).entries;
        }
    }

    private void render(KeyboardPanel panel, String filename, String... labels) throws Exception {
        int width = panel.getResources().getDisplayMetrics().widthPixels;
        assertTrue("Phone preview must be at least 1,000 pixels wide", width >= 1000);
        panel.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int height = panel.getMeasuredHeight();
        assertTrue("Keyboard should have a useful measured height", height > 600 && height < 1800);
        panel.layout(0, 0, width, height);
        panel.getViewTreeObserver().dispatchOnPreDraw();
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        panel.draw(new Canvas(bitmap));
        Set<Integer> colors = new HashSet<>();
        for (int y = 0; y < height; y += 13) {
            for (int x = 0; x < width; x += 13) colors.add(bitmap.getPixel(x, y));
        }
        assertTrue("Rendered View should contain actual UI, not a blank bitmap", colors.size() > 24);
        File directory = new File("build/previews");
        assertTrue(directory.isDirectory() || directory.mkdirs());
        File file = new File(directory, filename);
        try (FileOutputStream stream = new FileOutputStream(file)) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream));
        }
        assertTrue(file.isFile() && file.length() > 10_000);
        for (String label : labels) assertPaintedLabel(panel, bitmap, label);
        bitmap.recycle();
    }

    /** A nonblank keyboard background is insufficient: every tested glyph must actually paint. */
    private void assertPaintedLabel(KeyboardPanel panel, Bitmap bitmap, String label) {
        TextView text = findText(panel, label);
        assertNotNull("Missing visible label " + label, text);
        android.text.Layout layout = text.getLayout();
        assertNotNull("Label has no text layout: " + label, layout);
        assertTrue("Label has empty text bounds: " + label, layout.getLineWidth(0) > 0);
        assertTrue("Label centered outside its key: " + label,
                layout.getLineLeft(0) - text.getScrollX() < text.getWidth());
        Rect bounds = new Rect(0, 0, text.getWidth(), text.getHeight());
        panel.offsetDescendantRectToMyCoords(text, bounds);
        assertTrue("Label is outside the rendered keyboard: " + label,
                bounds.intersect(0, 0, bitmap.getWidth(), bitmap.getHeight()));
        int color = text.getCurrentTextColor();
        int paintedPixels = 0;
        for (int y = bounds.top; y < bounds.bottom; y++) {
            for (int x = bounds.left; x < bounds.right; x++) {
                int pixel = bitmap.getPixel(x, y);
                if (Color.alpha(pixel) > 200 && Math.abs(Color.red(pixel) - Color.red(color)) < 35
                        && Math.abs(Color.green(pixel) - Color.green(color)) < 35
                        && Math.abs(Color.blue(pixel) - Color.blue(color)) < 35) paintedPixels++;
            }
        }
        assertTrue("Label did not paint visible glyph pixels: " + label, paintedPixels > 8);
    }

    private TextView findText(View view, String label) {
        if (view instanceof TextView && label.contentEquals(((TextView) view).getText())) {
            return (TextView) view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView found = findText(group.getChildAt(i), label);
                if (found != null) return found;
            }
        }
        return null;
    }

    private View findDescription(View view, String description) {
        if (description.contentEquals(view.getContentDescription() == null ? ""
                : view.getContentDescription())) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findDescription(group.getChildAt(i), description);
                if (found != null) return found;
            }
        }
        return null;
    }

    private View findDescriptionStartingWith(View view, String prefix) {
        if (view.getContentDescription() != null
                && view.getContentDescription().toString().startsWith(prefix)) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findDescriptionStartingWith(group.getChildAt(i), prefix);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static class NoOpListener implements KeyboardPanel.Listener {
        @Override public void onText(String text) { }
        @Override public void onBackspace() { }
        @Override public void onSpace() { }
        @Override public void onEnter() { }
        @Override public void onShift(boolean lock) { }
        @Override public void onCandidate(Candidate candidate) { }
        @Override public void onRawText() { }
        @Override public void onSettings() { }
        @Override public void onSwitchIme() { }
        @Override public void onModeToggle() { }
        @Override public void onCursorMove(int delta) { }
        @Override public void onToggleIncognito() { }
        @Override public void onPaste() { }
        @Override public void onHideKeyboard() { }
    }
}
