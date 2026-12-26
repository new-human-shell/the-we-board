package org.weboard.ime.data;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/** Android grants the receiving editor read access to one saved image through commitContent. */
public final class ClipboardImageProvider extends ContentProvider {
    @Override public boolean onCreate() { return true; }

    private String id(Uri uri) {
        String id = uri.getLastPathSegment();
        if (ClipboardImages.type(id) == null || !ClipboardImages.uri(getContext(), id).equals(uri)) return null;
        return new ClipboardHistory(getContext()).readableImage(id, System.currentTimeMillis()) ? id : null;
    }

    @Override public String getType(Uri uri) { return ClipboardImages.type(id(uri)); }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        String id = id(uri);
        if (id == null || !"r".equals(mode)) throw new FileNotFoundException("Image unavailable");
        return ParcelFileDescriptor.open(ClipboardImages.file(getContext(), id), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        String[] columns = projection != null ? projection : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor result = new MatrixCursor(columns);
        String id = id(uri);
        if (id == null) return result;
        File image = ClipboardImages.file(getContext(), id);
        MatrixCursor.RowBuilder row = result.newRow();
        for (String column : columns) {
            if (OpenableColumns.DISPLAY_NAME.equals(column)) row.add("Clipboard" + id.substring(id.lastIndexOf('.')));
            else if (OpenableColumns.SIZE.equals(column)) row.add(image.length());
            else row.add(null);
        }
        return result;
    }

    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String selection, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { throw new UnsupportedOperationException(); }
}
