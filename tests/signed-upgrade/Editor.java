package org.weboard.upgradecheck;

import android.app.Activity;
import android.os.Bundle;
import android.text.InputType;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;

public final class Editor extends Activity {
    public void onCreate(Bundle state) {
        super.onCreate(state);
        EditText field = new EditText(this);
        field.setSingleLine();
        field.setHint("Upgrade test editor");
        field.setInputType(InputType.TYPE_CLASS_TEXT);
        setContentView(field);
        field.requestFocus();
        field.post(() -> getSystemService(InputMethodManager.class).showSoftInput(field, InputMethodManager.SHOW_IMPLICIT));
    }
}
