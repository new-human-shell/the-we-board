package org.rootenterprise.voiceqa;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Button;
import android.widget.LinearLayout;
import android.content.Intent;
import android.provider.Settings;
import java.lang.ref.WeakReference;
import org.vosk.Model;
import java.io.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public final class Editor extends Activity {
    static volatile Model model;
    static volatile boolean recordedFixture;
    private static WeakReference<Editor> screen = new WeakReference<>(null);
    private TextView recognition;
    private EditText field;
    static void noteRecognition(String words) {
        Editor editor = screen.get();
        if (editor != null) editor.runOnUiThread(() -> editor.recognition.setText("Speech recognized: " + words));
    }
    private void button(LinearLayout panel, String title, Runnable action) {
        Button b = new Button(this); b.setText(title); b.setAllCaps(false);
        b.setOnClickListener(v -> action.run()); panel.addView(b);
    }
    private void openSettings(String action) {
        try {startActivity(new Intent(action));}
        catch (android.content.ActivityNotFoundException unavailable) { recognition.setText("Open voice or keyboard preferences in Android Settings."); }
    }
    @Override protected void onDestroy() {
        if (screen.get() == this) screen.clear();
        super.onDestroy();
    }
    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        recordedFixture=getIntent().getBooleanExtra("recorded",true);
        screen = new WeakReference<>(this);
        LinearLayout panel = new LinearLayout(this); panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(12, 12, 12, 12);setContentView(panel);
        TextView ready = new TextView(this); ready.setText("Preparing recorded speech"); panel.addView(ready);
        recognition = new TextView(this); recognition.setText("No speech recognized yet"); panel.addView(recognition);
        LinearLayout settings=new LinearLayout(this); panel.addView(settings);
        button(settings,"Keyboard settings",() -> openSettings(Settings.ACTION_INPUT_METHOD_SETTINGS));
        button(settings,"Voice settings",() -> openSettings(Settings.ACTION_VOICE_INPUT_SETTINGS));
        button(panel,"Choose keyboard",() -> getSystemService(InputMethodManager.class).showInputMethodPicker());
        EditText text = new EditText(this);
        text.setId(11901);
        text.setSingleLine(true);
        text.setHint("QA dictation field");
        field=text;
        panel.addView(text);
        button(panel,"Clear test field",() -> {
            field.setText(""); recognition.setText("No speech recognized yet"); field.requestFocus();
            getSystemService(InputMethodManager.class).showSoftInput(field,InputMethodManager.SHOW_IMPLICIT);
        });
        text.requestFocus();
        text.postDelayed(() -> getSystemService(InputMethodManager.class).showSoftInput(text, InputMethodManager.SHOW_IMPLICIT), 300);
        if (model!=null){ready.setText("Recorded speech ready");return;}
        new Thread(() -> {
            try (ZipInputStream zip = new ZipInputStream(getAssets().open("model.zip"))) {
                File base = getFilesDir();
                for (ZipEntry entry; (entry=zip.getNextEntry())!=null;) {
                    File out = new File(base, entry.getName());
                    if (!out.getCanonicalPath().startsWith(base.getCanonicalPath()+File.separator)) throw new IOException("Invalid path");
                    if (entry.isDirectory()) { out.mkdirs(); continue; }
                    out.getParentFile().mkdirs();
                    try (OutputStream stream = new FileOutputStream(out)) {
                        byte[] buffer=new byte[16384]; int count;
                        while ((count=zip.read(buffer))!=-1) stream.write(buffer,0,count);
                    }
                }
                model=new Model(new File(base,"vosk-model-small-en-us-0.15").toString());
                runOnUiThread(() -> ready.setText("Recorded speech ready"));
                Log.i("MicProof","MODEL_READY");
            } catch (Exception e) { Log.e("MicProof","Model initialization failed",e); }
        }).start();
    }
}
