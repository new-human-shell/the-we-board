package org.weboard.upgradecheck;

import android.app.Activity;
import android.os.Bundle;
import android.text.InputType;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;

public final class Editor extends Activity {
    public void onCreate(Bundle state) {
        super.onCreate(state);
        EditText field = new EditText(this);
        field.setSingleLine();
        field.setHint("Upgrade test editor");
        field.setInputType(InputType.TYPE_CLASS_TEXT);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.addView(field);
        Button copy = new Button(this);
        copy.setText("Copy editor text");
        copy.setFocusable(false);
        copy.setOnClickListener(v -> {
            field.selectAll();
            field.onTextContextMenuItem(android.R.id.copy);
            field.setSelection(field.length());
        });
        layout.addView(copy);
        setContentView(layout);
        field.requestFocus();
        field.post(() -> getSystemService(InputMethodManager.class).showSoftInput(field, InputMethodManager.SHOW_IMPLICIT));
    }
}
