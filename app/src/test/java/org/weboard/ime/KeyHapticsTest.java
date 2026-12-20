package org.weboard.ime;

import android.app.Application;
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

    @Test public void customClickUsesSelectedPercentageAndTouchUsage() {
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
        assertEquals(List.of(new ShadowVibrator.PrimitiveEffect(click, .35f, 0)),
                shadow.getPrimitiveSegmentsInPrimitiveEffects());
        VibrationAttributes attributes = (VibrationAttributes) shadow.getVibrationAttributesFromLastVibration();
        assertEquals(VibrationAttributes.USAGE_TOUCH, attributes.getUsage());
    }
}
