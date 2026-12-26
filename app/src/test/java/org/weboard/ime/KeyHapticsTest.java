package org.weboard.ime;

import android.app.Application;
import android.os.Build;
import android.os.SystemClock;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.view.HapticFeedbackConstants;
import android.view.View;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowVibrator;
import org.weboard.ime.data.ImePreferences;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class KeyHapticsTest {
    @Test public void defaultUsesTheKeyboardTickAndReleasesOnlyAfterTwoHundredMilliseconds() {
        Application app = RuntimeEnvironment.getApplication();
        ImePreferences preferences = new ImePreferences(app);
        preferences.shared().edit().clear().commit();
        KeyHaptics haptics = new KeyHaptics(app, preferences);
        List<Integer> events = new ArrayList<>();
        View keyboard = new View(app) {
            @Override public boolean performHapticFeedback(int kind) {
                events.add(kind);
                return true;
            }
        };
        haptics.press(keyboard);
        SystemClock.sleep(200);
        haptics.release(keyboard);
        haptics.press(keyboard);
        SystemClock.sleep(201);
        haptics.release(keyboard);
        haptics.release(keyboard);
        keyboard.setHapticFeedbackEnabled(false);
        haptics.press(keyboard);
        assertEquals(List.of(HapticFeedbackConstants.KEYBOARD_PRESS, HapticFeedbackConstants.KEYBOARD_PRESS,
                HapticFeedbackConstants.KEYBOARD_RELEASE), events);
    }

    @Test public void systemKeyboardSettingsControlManagedDevicesEvenWithAnOldLocalOverride() {
        Application app = RuntimeEnvironment.getApplication();
        android.content.pm.ResolveInfo activity = new android.content.pm.ResolveInfo();
        activity.activityInfo = new android.content.pm.ActivityInfo();
        activity.activityInfo.applicationInfo = new android.content.pm.ApplicationInfo();
        activity.activityInfo.packageName = "com.android.settings";
        activity.activityInfo.applicationInfo.packageName = "com.android.settings";
        activity.activityInfo.name = "KeyboardVibration";
        activity.isDefault = true;
        Shadows.shadowOf(app.getPackageManager()).addResolveInfoForIntent(KeyHaptics.systemSettings(), activity);
        assertTrue(KeyHaptics.systemControlled(app));
        ImePreferences preferences = new ImePreferences(app);
        preferences.shared().edit().putBoolean(ImePreferences.HAPTICS, false)
                .putInt(ImePreferences.HAPTIC_INTENSITY, 0).commit();
        List<Integer> events = new ArrayList<>();
        View keyboard = new View(app) {
            @Override public boolean performHapticFeedback(int kind) { return events.add(kind); }
        };
        Settings.System.putInt(app.getContentResolver(), "vibrate_on", 1);
        Settings.System.putInt(app.getContentResolver(), "keyboard_vibration_enabled", 1);
        KeyHaptics haptics = new KeyHaptics(app, preferences);
        haptics.press(keyboard);
        Settings.System.putInt(app.getContentResolver(), "keyboard_vibration_enabled", 0);
        app.getContentResolver().notifyChange(Settings.System.getUriFor("keyboard_vibration_enabled"), null);
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        haptics.press(keyboard);
        haptics.hold(keyboard);
        haptics.step(keyboard);
        haptics.close();
        assertEquals(List.of(HapticFeedbackConstants.KEYBOARD_TAP), events);
    }

    @Test public void customDurationUsesMillisecondsEvenWhenClickPrimitivesAreAvailable() {
        Application app = RuntimeEnvironment.getApplication();
        ImePreferences preferences = new ImePreferences(app);
        Settings.System.putInt(app.getContentResolver(), Settings.System.HAPTIC_FEEDBACK_ENABLED, 1);
        preferences.shared().edit().clear().putInt(ImePreferences.HAPTIC_INTENSITY, 35).commit();
        ShadowVibrator shadow = Shadows.shadowOf(app.getSystemService(Vibrator.class));
        shadow.setHasVibrator(true);
        int click = VibrationEffect.Composition.PRIMITIVE_CLICK;
        shadow.setSupportedPrimitives(List.of(click));
        KeyHaptics haptics = new KeyHaptics(app, preferences);
        haptics.press(new View(app));
        assertEquals(35L, shadow.getMilliseconds());
        VibrationAttributes attributes = (VibrationAttributes) shadow.getVibrationAttributesFromLastVibration();
        assertEquals(VibrationAttributes.USAGE_TOUCH, attributes.getUsage());
    }

    @Test @Config(sdk = {28, 35})
    public void systemHoldAndSelectionUsePlatformFeedbackAndConsumeThePendingRelease() {
        Application app = RuntimeEnvironment.getApplication();
        ImePreferences preferences = new ImePreferences(app);
        preferences.shared().edit().clear().commit();
        KeyHaptics haptics = new KeyHaptics(app, preferences);
        List<Integer> events = new ArrayList<>();
        View keyboard = recordPlatformFeedback(app, events);
        haptics.press(keyboard);
        SystemClock.sleep(250);
        haptics.hold(keyboard);
        haptics.release(keyboard);
        haptics.press(keyboard);
        SystemClock.sleep(250);
        haptics.step(keyboard);
        haptics.release(keyboard);
        int hold = Build.VERSION.SDK_INT >= 34
                ? HapticFeedbackConstants.KEYBOARD_PRESS : HapticFeedbackConstants.LONG_PRESS;
        int step = Build.VERSION.SDK_INT >= 34
                ? HapticFeedbackConstants.KEYBOARD_RELEASE : HapticFeedbackConstants.TEXT_HANDLE_MOVE;
        assertEquals(List.of(HapticFeedbackConstants.KEYBOARD_PRESS, hold,
                HapticFeedbackConstants.KEYBOARD_PRESS, step), events);

        preferences.shared().edit().putBoolean(ImePreferences.HAPTICS, false).commit();
        KeyHaptics disabled = new KeyHaptics(app, preferences);
        events.clear();
        disabled.press(keyboard);
        disabled.hold(keyboard);
        disabled.step(keyboard);
        disabled.release(keyboard);
        assertTrue(events.isEmpty());
        assertFalse(Shadows.shadowOf(app.getSystemService(Vibrator.class)).isVibrating());
    }

    private static View recordPlatformFeedback(Application app, List<Integer> events) {
        return new View(app) {
            @Override public boolean performHapticFeedback(int kind) {
                events.add(kind);
                return true;
            }
        };
    }
}
