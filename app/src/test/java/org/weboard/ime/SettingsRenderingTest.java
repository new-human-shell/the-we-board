package org.weboard.ime;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Intent;
import android.content.res.XmlResourceParser;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodSubtype;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;

import org.weboard.core.SuggestionLanguages;
import org.weboard.core.SuggestionLanguages.Pairs;
import org.weboard.core.SuggestionLanguages.Input;
import org.weboard.core.SuggestionLanguages.Output;
import org.weboard.ime.data.ImePreferences;
import org.weboard.ime.data.Layouts;
import org.weboard.ime.data.Toolbar;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

/** Native Android View previews, not claims of physical-device verification. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w412dp-h915dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class SettingsRenderingTest {
    @Test public void dictionaryPageLoadsAndRendersTheSeedEntries() throws Exception {
        try (ActivityController<SettingsActivity> controller = start("light")) {
            SettingsActivity activity = controller.get();
            settle(activity);
            View root = content(activity);
            openSection(root, "We Board");
            openSection(root, "Dictionary");
            settle(activity);
            measure(root);
            assertNotNull(findText(root, "Import"));
            assertNotNull(findText(root, "Export"));
            assertNotNull(findText(root, "person"));
            render(root, "weboard-dictionary.png");
            activity.onBackPressed();
            openSection(root, "Dictionary format");
            settle(activity);
            assertNotNull(findText(root, "Add built-in words"));
            assertNotNull(findText(root, "Uninstall built-in words"));
        }
    }

    @Test public void settingsPageExposesWorkingControlsAndRenders() throws Exception {
        try (ActivityController<SettingsActivity> controller = start("dark")) {
            SettingsActivity activity = controller.get();
            settle(activity);
            View root = content(activity);
            measure(root);
            assertNotNull(findText(root, "We Board settings"));
            assertNotNull(findText(root, "Languages"));
            assertNotNull(findText(root, "Theme"));
            assertNotNull(findText(root, "We Board"));
            assertTrue(findText(root, "Suggestion languages") == null);
            assertTrue(findText(root, "Import") == null);
            render(root, "weboard-settings.png");

            openSection(root, "Preferences");
            assertNotNull(findText(root, "Touch & hold duration"));
            assertNotNull(findText(root, "150 ms"));
            assertNotNull(findText(root, "Touch & hold keys for symbols"));
            measure(root);
            render(root, "weboard-preferences.png");
            ImePreferences preferences = new ImePreferences(activity);
            assertTrue(preferences.languageSwitchKey());
            openSection(root, "Emoji key");
            assertTrue(preferences.emojiKey());
            assertFalse(preferences.languageSwitchKey());
            openSection(root, "Language switch key");
            assertFalse(preferences.emojiKey());
            assertTrue(preferences.languageSwitchKey());
            activity.onBackPressed();
            openSection(root, "We Board");
            assertTrue(preferences.weBoardEnabled());
            openSection(root, "Use We Board suggestions");
            assertFalse(preferences.weBoardEnabled());
            openSection(root, "Use We Board suggestions");
            assertTrue(preferences.weBoardEnabled());
            openSection(root, "Typing & candidates");
            assertNotNull(findText(root, "Prefix suggestions"));
            assertNotNull(findText(root, "Space selects exact matches"));
            activity.onBackPressed();
            assertNotNull(findText(root, "Suggestion languages"));
            activity.onBackPressed();
            openSection(root, "Theme");
            assertNotNull(findText(root, "Dark gray"));
            assertNotNull(findText(root, "Key borders"));
            measure(root);
            render(root, "weboard-theme.png");
        }
    }

    @Test public void trialTurnsOnEnglishMappingsAndPreservesTheEditorAcrossSettings() throws Exception {
        try (ActivityController<SettingsActivity> controller = start("dark")) {
            SettingsActivity activity = controller.get();
            ImePreferences prefs = new ImePreferences(activity);
            prefs.shared().edit().putString(ImePreferences.ENABLED_LAYOUTS, "el-GR").commit();
            View root = content(activity);
            openSection(root, "We Board");
            openSection(root, "Try it");
            settle(activity);
            measure(root);
            openSection(root, "Enable suggestions in English");
            assertTrue(prefs.weBoardEnabled());
            assertEquals(Arrays.asList("el-GR", "en-US"), prefs.enabledLayouts());
            assertEquals("en-US", prefs.activeLayout());
            EditText editor = (EditText) root.findFocus();
            assertNotNull(editor);
            editor.setText("sky");
            editor.setSelection(2);
            activity.onNewIntent(new Intent().putExtra(SettingsActivity.OPEN_SETTINGS, true));
            controller.pause().resume();
            assertEquals(editor, root.findFocus());
            assertEquals("sky", editor.getText().toString());
            assertEquals(2, editor.getSelectionStart());
        }
    }

    @Test public void settingsAndAndroidUseTheSameOrderedSubtypes() throws Exception {
        String ns = "http://schemas.android.com/apk/res/android";
        var app = RuntimeEnvironment.getApplication();
        try (XmlResourceParser xml = app.getResources().getXml(R.xml.input_method)) {
            List<String> ids = new ArrayList<>();
            Set<Integer> subtypeIds = new HashSet<>();
            while (xml.next() != XmlResourceParser.END_DOCUMENT) {
                if (xml.getEventType() != XmlResourceParser.START_TAG || !"subtype".equals(xml.getName())) continue;
                int subtype = xml.getAttributeIntValue(ns, "subtypeId", 0);
                assertTrue(subtype != 0 && subtypeIds.add(subtype));
                String extra = xml.getAttributeValue(ns, "imeSubtypeExtraValue");
                String id = Layouts.fromSubtype(new InputMethodSubtype.InputMethodSubtypeBuilder()
                        .setSubtypeId(subtype).setSubtypeExtraValue(extra).build());
                assertNotNull(id);
                assertEquals(Layouts.name(id), app.getString(xml.getAttributeResourceValue(ns, "label", 0)));
                ids.add(id);
            }
            assertEquals(Arrays.asList("en-US", "iw-IL", "el-GR", "ru-RU", "mul-chart", "zh-CN",
                    "ja-JP", "ko-KR", "zh-HK", "zh-TW", "mul-qwerty", "te-IN"), ids);
            assertEquals(ids, Layouts.ALL);
        }
    }

    @Test public void settingsPersistOrderHandleObsoleteIdsAndKeepAllTools() throws Exception {
        try (ActivityController<SettingsActivity> controller = start("dark")) {
            SettingsActivity activity = controller.get();
            View root = content(activity);
            ImePreferences prefs = new ImePreferences(activity);
            assertEquals(Layouts.ALL, prefs.enabledLayouts());
            assertEquals("en-US", prefs.activeLayout());
            openSection(root, "Languages");
            measure(root);
            render(root, "weboard-languages.png");
            openSection(root, "↓");
            assertEquals("iw-IL", prefs.enabledLayouts().get(0));
            prefs.setActiveLayout("mul-chart");
            assertEquals("mul-chart", new ImePreferences(activity).activeLayout());
            prefs.shared().edit().putString(ImePreferences.ENABLED_LAYOUTS, "gone,te-IN,te-IN,en-US").commit();
            assertEquals(Arrays.asList("te-IN", "en-US"), prefs.enabledLayouts());
            assertEquals("te-IN", prefs.activeLayout());
            prefs.shared().edit().putString(ImePreferences.ENABLED_LAYOUTS, "gone").commit();
            assertEquals(Layouts.ALL, prefs.enabledLayouts());
            activity.onBackPressed();
            openSection(root, "Preferences");
            openSection(root, "Toolbar");
            openSection(root, "↓");
            assertEquals("translate", prefs.toolbarOrder().get(0));
            assertEquals(Toolbar.ALL.size(), prefs.toolbarOrder().size());
            assertTrue(prefs.toolbarOrder().containsAll(Toolbar.ALL));
        }
    }

    @Test public void languageGridUpdatesCellsAndBothGroupToggles() throws Exception {
        try (ActivityController<SettingsActivity> controller = start("light")) {
            SettingsActivity activity = controller.get();
            settle(activity);
            View root = content(activity);
            openSection(root, "We Board");
            openSection(root, "Suggestion languages");
            measure(root);
            CheckBox cell = findToggle(root, "Mandarin Pinyin to Cuneiform");
            CheckBox row = findToggle(root, "All suggestions from Mandarin Pinyin");
            CheckBox column = findToggle(root, "All suggestions in Cuneiform");
            assertNotNull(cell);
            assertNotNull(row);
            assertNotNull(column);
            ImePreferences prefs = new ImePreferences(activity);
            assertEquals(SuggestionLanguages.OTHER_CUNEIFORM_READINGS, prefs.disabledLanguagePairs());
            assertTrue(findToggle(root, "Other cuneiform readings").performClick());
            assertEquals(Pairs.NONE, prefs.disabledLanguagePairs());
            assertTrue(cell.isChecked() && row.isChecked() && column.isChecked());
            assertTrue(cell.performClick());
            assertFalse(cell.isChecked());
            assertEquals("Partly enabled", row.getStateDescription());
            assertEquals("Partly enabled", column.getStateDescription());
            assertEquals(SuggestionLanguages.pair(Input.PINYIN, Output.CUNEIFORM), prefs.disabledLanguagePairs());
            assertTrue(row.performClick());
            assertTrue(row.isChecked());
            assertTrue(row.performClick());
            assertEquals(SuggestionLanguages.row(Input.PINYIN), prefs.disabledLanguagePairs());
            assertTrue(column.performClick());
            assertTrue(cell.isChecked());
            assertTrue(column.performClick());
            var expected = SuggestionLanguages.row(Input.PINYIN).or(SuggestionLanguages.column(Output.CUNEIFORM));
            assertEquals(expected, new ImePreferences(activity).disabledLanguagePairs());
        }
    }

    @Test public void hangulGridKeepsExistingPreferencesAndBookReadingsIndependent() throws Exception {
        try (ActivityController<SettingsActivity> controller = start("light")) {
            SettingsActivity activity = controller.get();
            settle(activity);
            ImePreferences prefs = new ImePreferences(activity);
            long oldBits = (1L << 11) | (1L << 49); // Pinyin to Hanzi and book readings
            prefs.shared().edit().putLong(ImePreferences.DISABLED_LANGUAGE_PAIRS, oldBits).commit();
            View root = content(activity);
            openSection(root, "We Board");
            openSection(root, "Suggestion languages");
            CheckBox cell = findToggle(root, "Korean to Hangul");
            CheckBox column = findToggle(root, "All suggestions in Hangul");
            CheckBox row = findToggle(root, "All suggestions from Korean");
            assertFalse(findToggle(root, "Mandarin Pinyin to Hanzi").isChecked());
            assertFalse(findToggle(root, "A Taste of Cun readings").isChecked());
            assertTrue(cell.isChecked() && column.isChecked());
            assertTrue(cell.performClick());
            assertEquals("Partly enabled", column.getStateDescription());
            assertTrue(row.performClick());
            assertTrue(cell.isChecked() && row.isChecked());
            assertTrue(column.performClick());
            assertFalse(cell.isChecked());
            assertFalse(findToggle(root, "English to Hangul").isChecked());
            assertEquals(oldBits, new ImePreferences(activity).disabledLanguagePairs().legacy());
            assertTrue(findToggle(root, "Proto-Sinaitic to Proto-Sinaitic").isChecked());
        }
    }

    @Test public void scriptShortcutsAndBookReadingsToggleIndependently() throws Exception {
        try (ActivityController<SettingsActivity> controller = start("light")) {
            SettingsActivity activity = controller.get();
            settle(activity);
            View root = content(activity);
            openSection(root, "We Board");
            openSection(root, "Suggestion languages");
            CheckBox hanzi = findToggle(root, "ASCII to Hanzi");
            CheckBox kanji = findToggle(root, "ASCII to Kanji");
            CheckBox book = findToggle(root, "A Taste of Cun readings");
            CheckBox other = findToggle(root, "Other cuneiform readings");
            assertTrue(hanzi.isChecked() && kanji.isChecked() && book.isChecked());
            assertFalse(other.isChecked());
            assertTrue(hanzi.performClick());
            assertFalse(hanzi.isChecked());
            assertTrue(kanji.isChecked());
            assertTrue(book.isChecked());
            assertFalse(findToggle(root, "Mandarin Pinyin to Hanzi").isChecked());
            assertTrue(book.performClick());
            assertFalse(book.isChecked());
            assertTrue(findToggle(root, "English to Cuneiform").isChecked());
            var disabled = SuggestionLanguages.column(Output.HANZI)
                    .or(SuggestionLanguages.row(Input.BOOK_SUMERIAN))
                    .or(SuggestionLanguages.OTHER_CUNEIFORM_READINGS);
            ImePreferences prefs = new ImePreferences(activity);
            assertEquals(disabled, prefs.disabledLanguagePairs());
            prefs.shared().edit().putLong(ImePreferences.DISABLED_LANGUAGE_PAIRS, 0).putLong(ImePreferences.EXTRA_PAIRS, 0).commit();
            assertEquals(Pairs.NONE, new ImePreferences(activity).disabledLanguagePairs());
        }
    }

    private void openSection(View root, String title) {
        View label = findText(root, title);
        assertNotNull(label);
        while (!label.isClickable() && label.getParent() instanceof View parent) label = parent;
        assertTrue(label.performClick());
    }

    private static CheckBox findToggle(View view, String description) {
        if (view instanceof CheckBox box && description.equals(box.getContentDescription())) return box;
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                CheckBox found = findToggle(group.getChildAt(i), description);
                if (found != null) return found;
            }
        }
        return null;
    }

    private ActivityController<SettingsActivity> start(String theme) {
        new ImePreferences(RuntimeEnvironment.getApplication()).shared().edit().clear()
                .putBoolean(KeyboardImport.OFFERED, true).putString("theme", theme).commit();
        return Robolectric.buildActivity(SettingsActivity.class).setup();
    }

    private void settle(SettingsActivity activity) throws Exception {
        Field field = SettingsActivity.class.getDeclaredField("worker");
        field.setAccessible(true);
        ExecutorService executor = (ExecutorService) field.get(activity);
        // Loading posts the page; constructing that page then queues its list filter.
        for (int pass = 0; pass < 3; pass++) {
            executor.submit(() -> { }).get(10, TimeUnit.SECONDS);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
        }
    }

    private View content(SettingsActivity activity) {
        return ((ViewGroup) activity.findViewById(android.R.id.content)).getChildAt(0);
    }

    private void measure(View root) {
        int width = root.getResources().getDisplayMetrics().widthPixels;
        int height = root.getResources().getDisplayMetrics().heightPixels;
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, width, height);
    }

    private void render(View root, String filename) throws Exception {
        Bitmap bitmap = Bitmap.createBitmap(root.getMeasuredWidth(), root.getMeasuredHeight(), Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(bitmap));
        Set<Integer> colors = new HashSet<>();
        for (int y = 0; y < bitmap.getHeight(); y += 17) {
            for (int x = 0; x < bitmap.getWidth(); x += 17) colors.add(bitmap.getPixel(x, y));
        }
        assertTrue("The settings page must draw actual UI", colors.size() > 24);
        File directory = new File("build/previews");
        assertTrue(directory.isDirectory() || directory.mkdirs());
        File file = new File(directory, filename);
        try (FileOutputStream stream = new FileOutputStream(file)) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream));
        }
        bitmap.recycle();
        assertTrue(file.isFile() && file.length() > 10_000);
    }

    private View findText(View view, String value) {
        if (view instanceof TextView && value.contentEquals(((TextView) view).getText())) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int index = 0; index < group.getChildCount(); index++) {
                View found = findText(group.getChildAt(index), value);
                if (found != null) return found;
            }
        }
        return null;
    }
}
