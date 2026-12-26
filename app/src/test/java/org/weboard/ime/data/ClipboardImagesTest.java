package org.weboard.ime.data;

import static org.junit.Assert.*;

import android.app.Application;
import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.view.View;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputContentInfo;
import org.robolectric.Robolectric;
import org.weboard.ime.WeboardService;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.util.Set;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ClipboardImagesTest {
    private Application app;
    private ClipboardHistory history;
    private final Uri source = Uri.parse("content://example.photos/shared");
    private byte[] png;

    @Before public void setUp() {
        app = RuntimeEnvironment.getApplication();
        app.getSharedPreferences("weboard_clipboard", 0).edit().clear().commit();
        history = new ClipboardHistory(app);
        Bitmap bitmap = Bitmap.createBitmap(8, 6, Bitmap.Config.ARGB_8888);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, bytes));
        bitmap.recycle();
        png = bytes.toByteArray();
        register(png);
    }

    private void register(byte[] bytes) {
        Shadows.shadowOf(app.getContentResolver()).registerInputStreamSupplier(source,
                () -> new ByteArrayInputStream(bytes));
    }

    @Test public void savedImageSurvivesClipboardReplacementAndPinningButDeletionRevokesAccess() throws Exception {
        long now = System.currentTimeMillis();
        String id = ClipboardImages.copy(app, source);
        assertNotNull(id);
        Uri local = ClipboardImages.uri(app, id);
        assertNotEquals(source.getAuthority(), local.getAuthority());
        assertTrue(history.addImage(id, now, false, now));
        assertTrue(history.find(id, now).image());
        assertFalse(history.edit(id, "photo", now));
        register(new byte[]{1, 2, 3});
        ContentResolver resolver = app.getContentResolver();
        assertEquals("image/png", resolver.getType(local));
        try (var input = resolver.openInputStream(local)) {
            assertArrayEquals(png, input.readAllBytes());
        }
        try (var info = resolver.query(local, new String[]{OpenableColumns.SIZE}, null, null, null)) {
            assertTrue(info.moveToFirst());
            assertEquals(png.length, info.getInt(0));
        }
        assertThrows(java.io.FileNotFoundException.class, () -> resolver.openFileDescriptor(local, "rw"));
        history.change(Set.of(id), true, now);
        assertTrue(history.find(id, now + ClipboardHistory.LIFETIME + 1).pinned());
        history.clear(false, now);
        assertEquals("image/png", resolver.getType(local));
        history.change(Set.of(id), null, now);
        assertFalse(ClipboardImages.file(app, id).exists());
        assertNull(resolver.getType(local));
    }

    public static class ImageIme extends WeboardService {
        final EditorInfo editor = new EditorInfo();
        InputConnection connection;
        @Override public EditorInfo getCurrentInputEditorInfo() { return editor; }
        @Override public InputConnection getCurrentInputConnection() { return connection; }
    }

    @Test public void selectedImageCommitsOnlyToAnActiveCompatibleEditorWithAReadGrant() throws Exception {
        String id = ClipboardImages.copy(app, source);
        long now = System.currentTimeMillis();
        assertTrue(history.addImage(id, now, true, now));
        var service = Robolectric.buildService(ImageIme.class).create();
        try {
            ImageIme ime = service.get();
            java.util.List<Uri> committed = new java.util.ArrayList<>();
            ime.connection = new BaseInputConnection(new View(app), true) {
                @Override public boolean commitContent(InputContentInfo content, int flags, android.os.Bundle opts) {
                    assertEquals(InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, flags);
                    assertEquals("image/png", content.getDescription().getMimeType(0));
                    committed.add(content.getContentUri());
                    return true;
                }
            };
            ime.editor.inputType = InputType.TYPE_CLASS_TEXT;
            ime.editor.contentMimeTypes = new String[]{"image/jpeg"};
            ime.onStartInput(ime.editor, false);
            ime.onStartInputView(ime.editor, false);
            ime.onPasteClip(id);
            assertTrue(committed.isEmpty());
            ime.editor.contentMimeTypes = new String[]{"image/*"};
            ime.onPasteClip(id);
            assertEquals(java.util.List.of(ClipboardImages.uri(app, id)), committed);
            ime.onFinishInputView(false);
            ime.onPasteClip(id);
            assertEquals(1, committed.size());
        } finally {
            service.destroy();
        }
    }

    @Test public void oversizedAndNonImageSourcesLeaveNoFileAndRecentImagesExpire() throws Exception {
        register(new byte[ClipboardImages.MAX_BYTES + 1]);
        assertNull(ClipboardImages.copy(app, source));
        register(new byte[]{1, 2, 3});
        assertNull(ClipboardImages.copy(app, source));
        File folder = ClipboardImages.folder(app);
        assertEquals(0, folder.list().length);
        register(png);
        long now = System.currentTimeMillis();
        String id = ClipboardImages.copy(app, source);
        assertTrue(history.addImage(id, now, false, now));
        assertNull(history.find(id, now + ClipboardHistory.LIFETIME));
        assertFalse(ClipboardImages.file(app, id).exists());
        assertTrue(history.lastSeen() >= now);
    }
}
