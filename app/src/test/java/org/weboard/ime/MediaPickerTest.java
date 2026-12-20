package org.weboard.ime;

import android.content.Intent;
import android.net.Uri;
import android.text.InputType;
import android.view.inputmethod.EditorInfo;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.android.controller.ActivityController;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class MediaPickerTest {
    @Test public void pickerUsesOnlyTheIntersectionOfToolAndEditorFormats() {
        assertArrayEquals(new String[]{"image/gif"},
                MediaPicker.filters("gif_search", new String[]{"text/plain", "image/*"}));
        assertArrayEquals(new String[]{"image/png"},
                MediaPicker.filters("sticker", new String[]{"image/gif", "image/png"}));
        assertArrayEquals(new String[0], MediaPicker.filters("gif_search", new String[]{"image/png"}));
        assertArrayEquals(new String[0], MediaPicker.filters("sticker", null));
        assertArrayEquals(new String[]{"image/*"}, MediaPicker.filters("image", new String[]{"*/*"}));
        assertFalse(MediaPicker.accepts(new String[]{"*/*"}, "video/mp4"));
        assertFalse(MediaPicker.accepts(new String[]{"image/*"}, "image/*"));
        assertFalse(MediaPicker.accepts(new String[]{"image/gif"}, null));
    }

    @Test public void selectionBelongsToTheSameFieldAndSupportedType() {
        EditorInfo editor = new EditorInfo();
        editor.packageName = "app.example";
        editor.fieldId = 1;
        editor.inputType = InputType.TYPE_CLASS_TEXT;
        editor.contentMimeTypes = new String[]{"image/*"};
        MediaPicker.Pending image = new MediaPicker.Pending(editor, "GIF", "image/gif",
                Uri.parse("content://example/1"));
        assertTrue(image.matches(editor));
        editor.packageName = "other.example";
        assertFalse(image.matches(editor));
        editor.packageName = "app.example";
        editor.fieldId++;
        assertFalse(image.matches(editor));
        editor.fieldId--;
        editor.inputType |= InputType.TYPE_TEXT_VARIATION_PASSWORD;
        assertFalse(image.matches(editor));
        editor.inputType = InputType.TYPE_CLASS_TEXT;
        editor.contentMimeTypes = new String[]{"image/jpeg"};
        assertFalse(image.matches(editor));
    }

    @Test public void documentPickerIsLocalAndSingleSelection() {
        Intent launch = new Intent().putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/gif"});
        try (ActivityController<MediaPickerActivity> bridge =
                     Robolectric.buildActivity(MediaPickerActivity.class, launch).setup()) {
            Intent picker = Shadows.shadowOf(bridge.get()).getNextStartedActivityForResult().intent;
            assertEquals(Intent.ACTION_OPEN_DOCUMENT, picker.getAction());
            assertTrue(picker.hasCategory(Intent.CATEGORY_OPENABLE));
            assertEquals("image/gif", picker.getType());
            assertTrue(picker.getBooleanExtra(Intent.EXTRA_LOCAL_ONLY, false));
            assertFalse(picker.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false));
        }
    }
}
