package org.weboard.upgradecheck;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Process;
import android.text.InputType;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputConnectionWrapper;
import android.view.inputmethod.InputContentInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.File;
import java.io.FileInputStream;
import java.util.Arrays;

public final class Editor extends Activity {
    private TextView mediaResult;
    private int receivedImages, receivedScreenshots;

    public void onCreate(Bundle state) {
        super.onCreate(state);
        EditText field = new EditText(this) {
            @Override public InputConnection onCreateInputConnection(EditorInfo info) {
                InputConnection base = super.onCreateInputConnection(info);
                if (base == null) return null;
                info.contentMimeTypes = new String[]{"image/*"};
                return new InputConnectionWrapper(base, false) {
                    @Override public boolean commitContent(InputContentInfo image, int flags, Bundle opts) {
                        return receiveImage(image, flags);
                    }
                };
            }
        };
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
        Button copyImage = new Button(this);
        copyImage.setText("Copy test PNG");
        copyImage.setFocusable(false);
        copyImage.setOnClickListener(v -> {
            ClipData source = ClipData.newUri(getContentResolver(), "Two-color sample", ImageSource.URI);
            getSystemService(ClipboardManager.class).setPrimaryClip(source);
            mediaResult.setText(source.getDescription().hasMimeType("image/*")
                    ? "External app copied image/png" : "Unexpected clipboard type " + source.getDescription());
        });
        layout.addView(copyImage);
        mediaResult = new TextView(this);
        layout.addView(mediaResult);
        setContentView(layout);
        field.requestFocus();
        field.post(() -> getSystemService(InputMethodManager.class).showSoftInput(field, InputMethodManager.SHOW_IMPLICIT));
    }

    private boolean receiveImage(InputContentInfo image, int flags) {
        boolean acquired = false;
        try {
            boolean screenshot = getSharedPreferences("fixture", 0).getBoolean("screenshot", false);
            if (image == null || !image.getDescription().hasMimeType(screenshot ? "image/*" : "image/png"))
                throw new IllegalArgumentException("Unexpected content type");
            if ((flags & InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION) == 0)
                throw new IllegalStateException("Missing input-content read permission flag");
            Uri uri = image.getContentUri();
            if (!"org.weboard.ime.preview.clipimages".equals(uri.getAuthority()))
                throw new IllegalStateException("Unexpected clipboard owner " + uri.getAuthority());
            image.requestPermission();
            acquired = true;
            if (checkUriPermission(uri, Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    != PackageManager.PERMISSION_GRANTED) throw new IllegalStateException("Missing read permission");
            try (InputStream input = getContentResolver().openInputStream(uri);
                    ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[4096];
                for (int count; (count = input.read(buffer)) >= 0;) out.write(buffer, 0, count);
                File expectedScreenshot = new File(getFilesDir(), "expected-screenshot");
                byte[] expected = ImageSource.PNG;
                if (screenshot) {
                    try (FileInputStream original = new FileInputStream(expectedScreenshot);
                            ByteArrayOutputStream reference = new ByteArrayOutputStream()) {
                        for (int n; (n = original.read(buffer)) != -1;) reference.write(buffer, 0, n);
                        expected = reference.toByteArray();
                    }
                }
                if (!Arrays.equals(expected, out.toByteArray())) throw new IllegalStateException("Image bytes differ");
            }
            mediaResult.setText(screenshot ? "Fresh screenshot received " + (++receivedScreenshots) + " with matching bytes and grant"
                    : "WeBoard PNG received " + (++receivedImages) + " with matching bytes and grant");
            return true;
        } catch (Exception e) {
            mediaResult.setText("Image failed: " + e);
            return false;
        } finally {
            if (acquired) image.releasePermission();
        }
    }
}
