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
        assertNotNull(findDescriptionStartingWith(panel, "𒃲𒊩, woman"));
        List<String> labels = new ArrayList<>(List.of("?123", "English", ",", ".", "女", "𒊩", "𒃲𒊩"));
        for (char letter : "abcdefghijklmnopqrstuvwxyz".toCharArray()) labels.add(String.valueOf(letter));
        render(panel, filename, labels.toArray(String[]::new));
        assertEquals("Two-sign suggestions fit in the strip", 0,
                findText(panel, "𒃲𒊩").getLayout().getEllipsisCount(0));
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

    private static final class NoOpListener implements KeyboardPanel.Listener {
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
