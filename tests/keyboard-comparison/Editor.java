package org.weboard.keyboardprobe;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.text.InputType;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;

public final class Editor extends Activity {
    EditText field;
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        field = new EditText(this);
        field.setSingleLine(false);
        field.setGravity(android.view.Gravity.TOP);
        field.setTextSize(24);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        String prefix = getIntent().getStringExtra("prefix");
        field.setText(prefix);
        field.setSelection(field.length());
        setContentView(field);
        field.requestFocus();
        field.postDelayed(() -> ((InputMethodManager)getSystemService(Context.INPUT_METHOD_SERVICE))
                .showSoftInput(field,InputMethodManager.SHOW_IMPLICIT), 200);
    }
}
