package org.weboard.ime;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipDescription;
import android.content.Context;
import android.content.Intent;
import android.inputmethodservice.InputMethodService;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ResultReceiver;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputContentInfo;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Objects;

/** Offers a local image only to the editor that opened the picker. */
final class MediaPicker {
    private final Handler main = new Handler(Looper.getMainLooper());
    private int generation;
    private boolean allowed;
    private AlertDialog prompt;
    private Pending pending;

    static boolean accepts(String[] supported, String type) {
        if (supported == null || type == null || !type.startsWith("image/") || type.contains("*")) {
            return false;
        }
        for (String mime : supported) {
            if (mime != null && ClipDescription.compareMimeTypes(type, mime)) return true;
        }
        return false;
    }

    static String[] filters(String id, String[] supported) {
        ArrayList<String> types = new ArrayList<>();
        if (supported != null) {
            if ("gif_search".equals(id)) {
                if (accepts(supported, "image/gif")) types.add("image/gif");
            } else if ("sticker".equals(id)) {
                for (String type : new String[]{"image/webp", "image/png"}) {
                    if (accepts(supported, type)) types.add(type);
                }
            } else {
                for (String type : supported) {
                    if ("*/*".equals(type)) types.add("image/*");
                    else if (type != null && type.startsWith("image/")) types.add(type);
                }
            }
        }
        return types.toArray(new String[0]);
    }

    // Never retain the original InputConnection or editor text during the picker.
    static final class Pending {
        final String targetPackage;
        final String fieldName;
        final int fieldId;
        final int inputType;
        final String label;
        final String type;
        final Uri uri;

        Pending(EditorInfo editor, String label, String type, Uri uri) {
            targetPackage = editor.packageName;
            fieldName = editor.fieldName;
            fieldId = editor.fieldId;
            inputType = editor.inputType;
            this.label = label;
            this.type = type;
            this.uri = uri;
        }

        boolean matches(EditorInfo editor) {
            return editor != null && targetPackage != null && targetPackage.equals(editor.packageName)
                    && fieldId == editor.fieldId && inputType == editor.inputType
                    && Objects.equals(fieldName, editor.fieldName) && accepts(editor.contentMimeTypes, type);
        }
    }

    void open(InputMethodService ime, String id) {
        close();
        EditorInfo editor = ime.getCurrentInputEditorInfo();
        if (!allowed || editor == null || ime.getCurrentInputConnection() == null) return;
        String[] types = filters(id, editor.contentMimeTypes);
        String label = "gif_search".equals(id) ? "GIF" : "sticker".equals(id) ? "sticker" : "image";
        if (types.length == 0) {
            Toast.makeText(ime, "This field doesn't accept " + label + "s", Toast.LENGTH_SHORT).show();
            return;
        }
        int request = generation;
        EditorInfo target = new EditorInfo();
        target.packageName = editor.packageName;
        target.fieldId = editor.fieldId;
        target.fieldName = editor.fieldName;
        target.inputType = editor.inputType;
        Context context = ime.getApplicationContext();
        ResultReceiver receiver = new ResultReceiver(main) {
            @Override protected void onReceiveResult(int result, Bundle data) {
                if (result != Activity.RESULT_OK || data == null) return;
                Uri uri = data.getParcelable(MediaPickerActivity.URI);
                String mime = data.getString(MediaPickerActivity.MIME);
                if (uri == null) return;
                // Give the receiving app time to take its own temporary read grant.
                main.postDelayed(() -> context.revokeUriPermission(context.getPackageName(), uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION), 60_000);
                if (request != generation || !accepts(types, mime)) return;
                pending = new Pending(target, label, mime, uri);
                main.postDelayed(() -> {
                    if (request == generation) close();
                }, 30_000);
                main.postDelayed(() -> offer(ime), 250);
            }
        };
        ime.startActivity(new Intent(ime, MediaPickerActivity.class)
                .putExtra(MediaPickerActivity.RECEIVER, receiver)
                .putExtra(Intent.EXTRA_MIME_TYPES, types)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    void onEditor(InputMethodService ime, boolean allowed) {
        this.allowed = allowed;
        if (pending == null) return;
        if (!allowed || !pending.matches(ime.getCurrentInputEditorInfo())) close();
        else main.post(() -> offer(ime));
    }

    private void offer(InputMethodService ime) {
        Pending selection = pending;
        if (selection == null || prompt != null || !ime.isInputViewShown() || !allowed) return;
        EditorInfo current = ime.getCurrentInputEditorInfo();
        InputConnection connection = ime.getCurrentInputConnection();
        if (connection == null || !selection.matches(current)) return;
        // Two conversations can use the same package and field ID. Always require
        // an explicit tap with the destination visible before granting access.
        prompt = new AlertDialog.Builder(ime, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Insert " + selection.label + " here?")
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton("Insert", (dialog, which) -> {
                    if (pending != selection || !allowed || !ime.isInputViewShown()
                            || connection != ime.getCurrentInputConnection()
                            || current != ime.getCurrentInputEditorInfo() || !selection.matches(current)) return;
                    if (!insertImage(connection, selection.uri, selection.type, selection.label))
                        Toast.makeText(ime, "Unable to insert image", Toast.LENGTH_SHORT).show();
                }).create();
        prompt.setOnDismissListener(dialog -> {
            if (selection == pending) close();
        });
        Window window = prompt.getWindow();
        window.getAttributes().token = ime.getWindow().getWindow().getDecorView().getWindowToken();
        window.setType(WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG);
        window.addFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
        try {
            prompt.show();
        } catch (WindowManager.BadTokenException e) {
            close();
        }
    }

    static boolean insertImage(InputConnection connection, Uri uri, String type, CharSequence label) {
        if (uri == null || !"content".equals(uri.getScheme())) return false;
        ClipDescription description = new ClipDescription(label, new String[]{type});
        InputContentInfo image = new InputContentInfo(uri, description, null);
        try {
            return connection.commitContent(image, InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null);
        } catch (SecurityException expiredGrant) {
            return false;
        }
    }

    void close() {
        generation++;
        pending = null;
        if (prompt != null) prompt.dismiss();
        prompt = null;
    }
}
