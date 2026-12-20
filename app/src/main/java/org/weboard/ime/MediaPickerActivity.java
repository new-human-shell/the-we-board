package org.weboard.ime;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.ResultReceiver;
import android.widget.Toast;

/** Private bridge because an input method cannot receive an activity result. */
public final class MediaPickerActivity extends Activity {
    static final String RECEIVER = "result";
    static final String URI = "uri";
    static final String MIME = "mime";
    private static final int PICK = 1;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (saved != null) return;
        String[] types = getIntent().getStringArrayExtra(Intent.EXTRA_MIME_TYPES);
        if (types == null || types.length == 0) {
            finish();
            return;
        }
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType(types.length == 1 ? types[0] : "image/*")
                .putExtra(Intent.EXTRA_MIME_TYPES, types)
                .putExtra(Intent.EXTRA_LOCAL_ONLY, true);
        try {
            startActivityForResult(picker, PICK);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "No image picker available", Toast.LENGTH_SHORT).show();
            finish();
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        ResultReceiver receiver = getIntent().getParcelableExtra(RECEIVER);
        if (request == PICK && result == RESULT_OK && data != null && receiver != null) {
            Uri uri = data.getData();
            try {
                String type = uri != null && "content".equals(uri.getScheme())
                        ? getContentResolver().getType(uri) : null;
                if (MediaPicker.accepts(getIntent().getStringArrayExtra(Intent.EXTRA_MIME_TYPES), type)) {
                    // Keep a temporary read grant for the IME after this Activity closes.
                    grantUriPermission(getPackageName(), uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    Bundle selection = new Bundle();
                    selection.putParcelable(URI, uri);
                    selection.putString(MIME, type);
                    receiver.send(RESULT_OK, selection);
                } else {
                    Toast.makeText(this, "This image format isn't supported here", Toast.LENGTH_SHORT).show();
                }
            } catch (SecurityException | IllegalArgumentException e) {
                Toast.makeText(this, "Unable to open this image", Toast.LENGTH_SHORT).show();
            }
        }
        finish();
    }
}
