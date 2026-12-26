package org.weboard.ime;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.database.ContentObserver;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.view.HapticFeedbackConstants;
import android.view.View;

import org.weboard.ime.data.ImePreferences;

/** Resolve settings outside the touch path. Android supplies the device-specific keyboard tick. */
final class KeyHaptics {
    private static final int RELEASE_AFTER_MS = 200;
    private static final String KEYBOARD_ENABLED = "keyboard_vibration_enabled";
    private static final String KEYBOARD_INTENSITY = "keyboard_vibration_intensity";
    private final Vibrator motor;
    private final boolean system;
    private final VibrationEffect custom;
    private final VibrationEffect selectionTick;
    private final ContentResolver resolver;
    private ContentObserver observer;
    private boolean enabled = true;
    private long lastPress = -1;

    static Intent systemSettings() {
        return new Intent("android.settings.KEYBOARD_VIBRATION_SETTINGS").setPackage("com.android.settings");
    }

    static boolean systemControlled(Context context) {
        return Build.VERSION.SDK_INT >= 34 && context.getPackageManager()
                .resolveActivity(systemSettings(), PackageManager.MATCH_DEFAULT_ONLY) != null;
    }

    private static boolean supportsSystemIntensity(Resources resources) {
        if (Build.VERSION.SDK_INT < 37) return false;
        try {
            // Compile against API 35. SDK_INT_FULL is public on newer Android releases.
            if (Build.VERSION.class.getField("SDK_INT_FULL").getInt(null) < 3_700_002) return false;
            int id = resources.getIdentifier("config_keyboardVibrationSettingsIntensitySupported", "bool", "android");
            return id != 0 && resources.getBoolean(id);
        } catch (ReflectiveOperationException | Resources.NotFoundException unavailable) { return false; }
    }

    KeyHaptics(Context context, ImePreferences preferences) {
        motor = context.getSystemService(Vibrator.class);
        resolver = context.getContentResolver();
        boolean managed = systemControlled(context);
        int strength = preferences.hapticIntensity();
        system = managed || preferences.haptics() && strength < 0;
        custom = !system && preferences.haptics() && strength > 0 && motor != null && motor.hasVibrator()
                ? VibrationEffect.createOneShot(strength, VibrationEffect.DEFAULT_AMPLITUDE) : null;
        selectionTick = custom == null ? null : VibrationEffect.createOneShot(
                Math.max(1, Math.min(8, strength / 2)), VibrationEffect.DEFAULT_AMPLITUDE);
        if (managed) {
            boolean intensity = supportsSystemIntensity(context.getResources());
            observer = new ContentObserver(new Handler(Looper.getMainLooper())) {
                @Override public void onChange(boolean selfChange) { readSystem(intensity); }
            };
            for (String key : new String[]{"vibrate_on", KEYBOARD_ENABLED, KEYBOARD_INTENSITY}) {
                try { resolver.registerContentObserver(Settings.System.getUriFor(key), false, observer); }
                catch (SecurityException ignored) { /* Android still applies its own haptic policy. */ }
            }
            readSystem(intensity);
        }
    }

    private void readSystem(boolean supportsIntensity) {
        try {
            int level = supportsIntensity ? Settings.System.getInt(resolver, KEYBOARD_INTENSITY, -1) : -1;
            enabled = Settings.System.getInt(resolver, "vibrate_on", 1) != 0 &&
                    (level >= 0 ? level > 0 : Settings.System.getInt(resolver, KEYBOARD_ENABLED, 1) != 0);
        } catch (SecurityException unavailable) { enabled = true; }
    }

    void close() {
        if (observer != null) resolver.unregisterContentObserver(observer);
        observer = null;
    }

    void press(View keyboard) {
        lastPress = -1;
        int type = Build.VERSION.SDK_INT >= 27
                ? HapticFeedbackConstants.KEYBOARD_PRESS : HapticFeedbackConstants.KEYBOARD_TAP;
        if (emit(keyboard, type, custom) && system)
            lastPress = SystemClock.uptimeMillis();
    }

    void hold(View keyboard) {
        lastPress = -1;
        // Use the IME category on newer Android so the keyboard vibration switch
        // also governs a successful hold and the quieter steps within a gesture.
        int type = Build.VERSION.SDK_INT >= 34 ? HapticFeedbackConstants.KEYBOARD_PRESS
                : HapticFeedbackConstants.LONG_PRESS;
        emit(keyboard, type, custom);
    }

    void step(View keyboard) {
        lastPress = -1;
        int type = Build.VERSION.SDK_INT >= 34 ? HapticFeedbackConstants.KEYBOARD_RELEASE
                : Build.VERSION.SDK_INT >= 27 ? HapticFeedbackConstants.TEXT_HANDLE_MOVE
                : HapticFeedbackConstants.CLOCK_TICK;
        emit(keyboard, type, selectionTick);
    }

    private boolean emit(View keyboard, int type, VibrationEffect effect) {
        if (!enabled || keyboard == null || !keyboard.isHapticFeedbackEnabled()) return false;
        if (system) return keyboard.performHapticFeedback(type);
        if (effect == null) return false;
        if (Build.VERSION.SDK_INT >= 33) {
            motor.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH));
        } else {
            motor.vibrate(effect);
        }
        return true;
    }

    void release(View keyboard) {
        long down = lastPress;
        lastPress = -1;
        if (!enabled || down < 0 || SystemClock.uptimeMillis() - down <= RELEASE_AFTER_MS
                || keyboard == null || !keyboard.isHapticFeedbackEnabled()) return;
        if (Build.VERSION.SDK_INT >= 27) keyboard.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_RELEASE);
    }
}
