package org.weboard.upgradecheck;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.util.Base64;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;

/** A private source with ordinary Android per-URI clipboard grants. */
public final class ImageSource extends ContentProvider {
    static final Uri URI = Uri.parse("content://org.weboard.upgradecheck.png/sample.png");
    static final byte[] PNG = Base64.decode("iVBORw0KGgoAAAANSUhEUgAAAEAAAAAoCAIAAADBrGu+AAAAQUlEQVR4nO3PMQ0AMAgAMF50zxReEMM0cPA1qYHGZJ2KfrcEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBDY+VV6W4rlWKqEAAAAASUVORK5CYII=", Base64.DEFAULT);
    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri uri) { return URI.equals(uri) ? "image/png" : null; }
    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        String[] columns = projection == null ? new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE} : projection;
        MatrixCursor cursor = new MatrixCursor(columns);
        if (!URI.equals(uri)) return cursor;
        MatrixCursor.RowBuilder row = cursor.newRow();
        for (String column : columns) {
            if (OpenableColumns.DISPLAY_NAME.equals(column)) row.add("sample.png");
            else if (OpenableColumns.SIZE.equals(column)) row.add(PNG.length);
            else row.add(null);
        }
        return cursor;
    }
    @Override public synchronized ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!URI.equals(uri) || !"r".equals(mode)) throw new FileNotFoundException();
        android.util.Log.i("WeBoardProbe", "private PNG requested by UID " + android.os.Binder.getCallingUid());
        File file = new File(getContext().getCacheDir(), "sample.png");
        try (FileOutputStream out = new FileOutputStream(file)) { out.write(PNG); }
        catch (IOException e) { throw new FileNotFoundException(e.toString()); }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String where, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues v, String s, String[] args) { throw new UnsupportedOperationException(); }
}
