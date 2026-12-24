package org.weboard.ime;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.speech.RecognizerIntent;
import android.view.WindowManager;
import android.widget.Toast;

/** Short-lived permission or legacy-provider handoff. The keyboard owns the session. */
public final class DictationActivity extends Activity {
    static final String EXTRA_SESSION = "org.weboard.ime.DICTATION_SESSION";
    private static final int AUDIO = 50, SPEECH = 51;
    private String token;
    private boolean explaining;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        token = getIntent().getStringExtra(EXTRA_SESSION);
        DictationSession.Step step = DictationSession.operation(token);
        if (step == DictationSession.Step.IDLE) { finish(); return; }
        if (state != null && !state.getBoolean("explaining")) return;
        if (step == DictationSession.Step.HELP || state != null) { help(step); return; }
        try {
            if (step == DictationSession.Step.PERMISSION) {
                requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, AUDIO);
            } else if (step == DictationSession.Step.EXTERNAL) {
                startActivityForResult(DictationSession.speechIntent(), SPEECH);
            } else finish();
        } catch (RuntimeException unavailable) { help(step); }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putBoolean("explaining", explaining);
        super.onSaveInstanceState(state);
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(code, permissions, grants);
        if (code != AUDIO) return;
        if (DictationSession.operation(token) != DictationSession.Step.PERMISSION) { finish(); return; }
        if (grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            DictationSession.returned(token, null);
            finish();
        } else help(DictationSession.Step.PERMISSION);
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code != SPEECH) return;
        if (DictationSession.operation(token) != DictationSession.Step.EXTERNAL) { finish(); return; }
        String words = result == RESULT_OK && data != null
                ? DictationSession.first(data.getExtras(), RecognizerIntent.EXTRA_RESULTS) : null;
        if (words != null) {
            DictationSession.returned(token, words);
            finish();
        } else if (result == RESULT_CANCELED) {
            Toast.makeText(this, "Voice typing canceled. Check your speech app’s microphone permission if blocked.",
                    Toast.LENGTH_LONG).show();
            finish();
        } else help(DictationSession.Step.EXTERNAL);
    }

    private void help(DictationSession.Step step) {
        explaining = true;
        boolean external = step == DictationSession.Step.EXTERNAL;
        new AlertDialog.Builder(this)
                .setTitle(external ? "Android speech input unavailable" : "Microphone access needed")
                .setMessage(external ? "Enable a speech input app and check its microphone permission. Then tap the mic again."
                        : "Allow microphone access for We Board in Android Settings. Check that your phone’s microphone is enabled, then tap the mic again.")
                .setNegativeButton(android.R.string.cancel, (d, w) -> finish())
                .setPositiveButton("Open settings", (d, w) -> {
                    openSettings(external);
                    finish();
                }).setOnCancelListener(d -> finish()).show();
    }

    private void openSettings(boolean external) {
        try {
            String app = getPackageName();
            if (external) {
                ComponentName provider = DictationSession.speechIntent().resolveActivity(getPackageManager());
                app = provider == null ? null : provider.getPackageName();
            }
            if (app != null && !"android".equals(app)) {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", app, null)));
                return;
            }
        } catch (RuntimeException unavailable) {}
        try {
            startActivity(new Intent(external ? Settings.ACTION_VOICE_INPUT_SETTINGS : Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS));
        } catch (RuntimeException unavailable) {
            Toast.makeText(this, "Open Android Settings, then Apps and Permissions.", Toast.LENGTH_LONG).show();
        }
    }

    @Override protected void onDestroy() {
        if (!isChangingConfigurations()) DictationSession.cancel(token);
        super.onDestroy();
    }
}
