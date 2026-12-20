package org.weboard.ime;

import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.SystemClock;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.view.HapticFeedbackConstants;
import android.view.View;

import org.weboard.ime.data.ImePreferences;

/** Cache the selected effect outside the touch path. The system owns the default tick. */
final class KeyHaptics {
    private static final int RELEASE_AFTER_MS = 200;
    private final Vibrator motor;
    private final boolean system;
    private final VibrationEffect custom;
    private long lastPress = -1;

    static Intent systemSettings() {
        return new Intent("android.settings.KEYBOARD_VIBRATION_SETTINGS")
                .setPackage("com.android.settings");
    }

    static boolean systemControlled(Context context) {
        return Build.VERSION.SDK_INT >= 34
                && systemSettings().resolveActivity(context.getPackageManager()) != null;
    }

    static boolean supportsClick(Vibrator motor) {
        return Build.VERSION.SDK_INT >= 30 && motor != null
                && motor.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_CLICK);
    }

    KeyHaptics(Context context, ImePreferences preferences) {
        motor = context.getSystemService(Vibrator.class);
        int strength = preferences.haptics() ? preferences.hapticIntensity() : 0;
        system = strength != 0 && (strength < 0 || systemControlled(context));
        if (system || strength <= 0 || motor == null || !motor.hasVibrator()) {
            custom = null;
        } else if (Build.VERSION.SDK_INT >= 30 && supportsClick(motor)) {
            custom = VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, strength * .01f)
                    .compose();
        } else {
            custom = VibrationEffect.createOneShot(strength, VibrationEffect.DEFAULT_AMPLITUDE);
        }
    }

    void press(View keyboard) {
        lastPress = -1;
        if (keyboard == null || !keyboard.isHapticFeedbackEnabled()) return;
        if (system) {
            keyboard.performHapticFeedback(Build.VERSION.SDK_INT >= 27
                    ? HapticFeedbackConstants.KEYBOARD_PRESS : HapticFeedbackConstants.KEYBOARD_TAP);
            lastPress = SystemClock.uptimeMillis();
        } else if (custom != null && Settings.System.getInt(keyboard.getContext().getContentResolver(),
                Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) != 0) {
            if (Build.VERSION.SDK_INT >= 33) {
                motor.vibrate(custom, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH));
            } else {
                motor.vibrate(custom);
            }
        }
    }

    void release(View keyboard) {
        long down = lastPress;
        lastPress = -1;
        if (down < 0 || SystemClock.uptimeMillis() - down <= RELEASE_AFTER_MS
                || keyboard == null || !keyboard.isHapticFeedbackEnabled()) return;
        // Android 8.0 has KEYBOARD_TAP but no supported release effect.
        if (Build.VERSION.SDK_INT >= 27)
            keyboard.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_RELEASE);
    }
}
