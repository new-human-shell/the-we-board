package org.weboard.ime;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.Toast;

import org.weboard.ime.data.ClipboardHistory;

/** The editor receives only a private clip ID. Edits never touch the caller's input connection. */
public final class EditClipActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        ClipboardHistory history = new ClipboardHistory(this);
        String id = getIntent().getStringExtra("id");
        ClipboardHistory.Clip clip = history.find(id, System.currentTimeMillis());
        if (clip == null || clip.image()) { finish(); return; }
        EditText edit = new EditText(this);
        edit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        edit.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        edit.setMinLines(2);
        edit.setFilters(new InputFilter[]{new InputFilter.LengthFilter(ClipboardHistory.MAX_TEXT)});
        edit.setText(state == null ? clip.text() : state.getString("draft", clip.text()));
        edit.setSelection(edit.length());
        editor = edit;
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Edit clip").setView(edit)
                .setPositiveButton("Save", null).setNegativeButton("Cancel", (d, w) -> finish()).create();
        dialog.setOnCancelListener(d -> finish());
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (edit.length() == 0) { edit.setError("Enter text"); return; }
            if (!history.edit(id, edit.getText().toString(), System.currentTimeMillis()))
                Toast.makeText(this, "This clip is no longer available", Toast.LENGTH_SHORT).show();
            finish();
        }));
        dialog.show();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }

    private EditText editor;
    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (editor != null) state.putString("draft", editor.getText().toString());
    }
}
