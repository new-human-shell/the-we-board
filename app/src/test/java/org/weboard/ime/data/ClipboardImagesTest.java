package org.weboard.ime.data;

import static org.junit.Assert.*;

import android.app.Application;
import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.net.Uri;
import android.provider.OpenableColumns;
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
