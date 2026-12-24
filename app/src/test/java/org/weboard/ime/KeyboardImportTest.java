package org.weboard.ime;

import static org.junit.Assert.*;

import android.app.Application;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.view.inputmethod.InputMethodSubtype;
import android.widget.TextView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.weboard.ime.KeyboardProfile.Source;
import org.weboard.ime.data.ImePreferences;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class KeyboardImportTest {
    private Application app;
    private ImePreferences preferences;

    @Before public void reset() {
        app = RuntimeEnvironment.getApplication();
        preferences = new ImePreferences(app);
        preferences.shared().edit().clear().commit();
    }

    @Test public void promptDetectsGboardAndOffersEditableReviewBeforeAnyChanges() {
        Settings.Secure.putString(app.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD,
                "com.google.android.inputmethod.latin/.LatinIME");
        Shadows.shadowOf(app.getSystemService(InputMethodManager.class)).setCurrentInputMethodSubtype(
                new InputMethodSubtype.InputMethodSubtypeBuilder().setSubtypeMode("keyboard")
                        .setLanguageTag("zh-Hans-CN").build());
        Settings.System.putInt(app.getContentResolver(), Settings.System.TEXT_AUTO_CAPS, 0);
        Settings.System.putInt(app.getContentResolver(), Settings.System.TEXT_AUTO_REPLACE, 1);
        try (var controller = Robolectric.buildActivity(SettingsActivity.class).setup()) {
            View root = controller.get().findViewById(android.R.id.content);
            tap(root, "Review Gboard");
            assertNotNull(find(root, "From Android settings"));
            tap(root, "Auto-correction");
            assertTrue(preferences.autoCorrect());
            assertTrue(preferences.autoCaps());
            controller.recreate();
            root = controller.get().findViewById(android.R.id.content);
            tap(root, "Apply settings");
            assertFalse(preferences.autoCaps());
            assertFalse(preferences.autoCorrect());
            assertTrue(preferences.bool(KeyboardImport.OFFERED, false));
            assertEquals("zh-CN", preferences.activeLayout());
        }
        try (var controller = Robolectric.buildActivity(SettingsActivity.class).setup()) {
            View root = controller.get().findViewById(android.R.id.content);
            assertNull(find(root, "Review Gboard"));
            tap(root, "Import keyboard settings");
            tap(root, "Apple Keyboard");
            tap(root, "Auto-correction");
            tap(root, "Cancel");
            tap(root, "Skip for now");
            assertFalse(preferences.autoCorrect());
            assertFalse(preferences.sound());
        }
    }

    @Test public void comparingAnEnabledKeyboardOpensItsSettingsWithoutApplyingTheDraft() {
        String source = "com.google.android.inputmethod.latin";
        Settings.Secure.putString(app.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD, source + "/.LatinIME");
        InputMethodInfo info = new InputMethodInfo(source, source + ".LatinIME", "Gboard", ".Settings");
        Shadows.shadowOf(app.getSystemService(InputMethodManager.class))
                .setEnabledInputMethodInfoList(java.util.List.of(info));
        try (var controller = Robolectric.buildActivity(SettingsActivity.class).setup()) {
            View root = controller.get().findViewById(android.R.id.content);
            tap(root, "Review Gboard");
            tap(root, "Check Gboard settings");
            var opened = Shadows.shadowOf(controller.get()).getNextStartedActivity();
            assertEquals(source, opened.getComponent().getPackageName());
            assertEquals(source + ".Settings", opened.getComponent().getClassName());
            assertNull(opened.getExtras());
            assertTrue(preferences.shared().getAll().isEmpty());
        }
    }

    @Test public void skipThenRetryPreservesSettingsAndMicrophoneTogglePersists() {
        Settings.Secure.putString(app.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD,
                "com.samsung.android.honeyboard/.service.HoneyBoardService");
        try (var controller = Robolectric.buildActivity(SettingsActivity.class).setup()) {
            View root = controller.get().findViewById(android.R.id.content);
            assertNotNull(find(root, "Review Samsung Keyboard"));
            tap(root, "Skip for now");
            tap(root, "Voice typing");
            assertFalse(preferences.hideMicWhileTyping());
            PreferenceSwitch mic = root.findViewWithTag(ImePreferences.HIDE_MIC_WHILE_TYPING);
            assertFalse(mic.isChecked());
            tap(root, "Hide microphone while typing");
            assertTrue(mic.isChecked());
            assertTrue(new ImePreferences(app).hideMicWhileTyping());
            controller.get().onBackPressed();
            tap(root, "Import keyboard settings");
            tap(root, "Review Samsung Keyboard");
            tap(root, "Apply settings");
            assertTrue(preferences.numberRow());
            assertTrue(preferences.hideMicWhileTyping());
        }
    }

    @Test public void languageTagsAndPackageNamesUseOnlySupportedMatches() {
        assertEquals(Source.SAMSUNG, Source.of("com.sec.android.inputmethod"));
        assertNull(Source.of("com.google.android.inputmethod.latin.other"));
        assertEquals("iw-IL", KeyboardProfile.layoutFor("he_IL"));
        assertEquals("en-US", KeyboardProfile.layoutFor("en-GB"));
        assertEquals("zh-TW", KeyboardProfile.layoutFor("zh-Hant"));
        assertEquals("zh-CN", KeyboardProfile.layoutFor("zh-Hans-CN"));
        assertEquals("zh-HK", KeyboardProfile.layoutFor("yue-Hant-HK"));
        assertEquals("mul-qwerty", KeyboardProfile.layoutFor("mul-qwerty"));
        assertNull(KeyboardProfile.layoutFor("it-IT"));
    }

    @Test public void exportedFileIncludesOnlyPortableSettingsAndRoundTrips() throws Exception {
        preferences.shared().edit().putString(ImePreferences.ENABLED_LAYOUTS, "zh-CN,en-US")
                .putString(ImePreferences.ACTIVE_LAYOUT, "en-US")
                .putBoolean("auto_correct", false).putString("pinned_clip", "PRIVATE").commit();
        String file = KeyboardProfile.export(preferences);
        assertFalse(file.contains("PRIVATE"));
        preferences.shared().edit().clear().putBoolean("incognito", true).commit();
        KeyboardProfile draft = read(file);
        assertTrue(preferences.autoCorrect());
        draft.apply(preferences);
        assertFalse(preferences.autoCorrect());
        assertEquals(Arrays.asList("en-US", "zh-CN"), preferences.enabledLayouts());
        assertTrue(preferences.incognito());
    }

    @Test public void partialFileLeavesOmittedAndNonPortableOptionsAlone() throws Exception {
        preferences.shared().edit().putBoolean("incognito", true).putInt(ImePreferences.HAPTIC_INTENSITY, 68)
                .putString(ImePreferences.ENABLED_LAYOUTS, "el-GR").commit();
        read("{\"format\":\"weboard-settings-v1\",\"haptics\":false,\"haptic_intensity\":88,"
                + "\"languages\":[\"fr\"],\"incognito\":false}").apply(preferences);
        assertFalse(preferences.haptics());
        assertTrue(preferences.incognito());
        assertEquals(68, preferences.integer(ImePreferences.HAPTIC_INTENSITY, 0));
        assertEquals("el-GR", preferences.activeLayout());
    }

    @Test public void invalidOrUnsupportedFilesNeverApplyPartialData() {
        for (String bad : new String[]{"{}", "{\"auto_caps\":false}", "{\"format\":\"wrong\",\"auto_caps\":false}",
                "{\"format\":\"weboard-settings-v1\",\"auto_caps\":false,\"sound\":1}",
                "{\"format\":\"weboard-settings-v1\",\"auto_caps\":false,\"auto_caps\":true}",
                "{\"format\":\"weboard-settings-v1\",\"languages\":[\"fr\"]}", new String(new char[65537])}) {
            assertThrows(IOException.class, () -> read(bad));
        }
        assertTrue(preferences.shared().getAll().isEmpty());
    }

    private KeyboardProfile read(String json) throws IOException {
        return KeyboardProfile.read(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
    }

    private static View find(View view, String label) {
        if (view instanceof TextView text && label.contentEquals(text.getText())) return view;
        if (view instanceof ViewGroup group) {
            for (int index = 0; index < group.getChildCount(); index++) {
                View found = find(group.getChildAt(index), label);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static void tap(View root, String label) {
        View target = find(root, label);
        assertNotNull(label, target);
        while (!target.isClickable() && target.getParent() instanceof View parent) target = parent;
        assertTrue(label, target.performClick());
    }
}
