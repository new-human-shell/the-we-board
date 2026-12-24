package org.rootenterprise.voiceqa;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import org.vosk.Model;
import java.io.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public final class Editor extends Activity {
    static volatile Model model;
    static volatile boolean recordedFixture;
    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        recordedFixture=getIntent().getBooleanExtra("recorded",false);
        EditText text = new EditText(this);
        text.setId(11901);
        text.setSingleLine(true);
        text.setHint("QA dictation field");
        setContentView(text);
        text.requestFocus();
        text.postDelayed(() -> getSystemService(InputMethodManager.class).showSoftInput(text, InputMethodManager.SHOW_IMPLICIT), 300);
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
                Log.i("MicProof","MODEL_READY");
            } catch (Exception e) { Log.e("MicProof","Model initialization failed",e); }
        }).start();
    }
}
