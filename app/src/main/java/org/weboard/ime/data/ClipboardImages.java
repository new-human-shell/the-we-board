package org.weboard.ime.data;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/** Private copies of explicitly copied clipboard images. Original URIs are never persisted. */
public final class ClipboardImages {
    private ClipboardImages() {}
    public static final int MAX_BYTES = 4 * 1024 * 1024;
    private static final Pattern IMAGE_ID = Pattern.compile("[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}\\.(png|jpg|gif|webp|heif|heic|avif)");
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ThreadPoolExecutor PREVIEWS = new ThreadPoolExecutor(0, 1, 20, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(24), new ThreadPoolExecutor.DiscardOldestPolicy());

    public static String type(String id) {
        if (id == null || !IMAGE_ID.matcher(id).matches()) return null;
        String extension = id.substring(id.lastIndexOf('.') + 1);
        return "jpg".equals(extension) ? "image/jpeg" : "image/" + extension;
    }

    static File folder(Context context) { return new File(context.getNoBackupFilesDir(), "clipboard-images"); }
    static File file(Context context, String id) {
        if (type(id) == null) throw new IllegalArgumentException("Invalid clipboard image");
        return new File(folder(context), id);
    }
    public static Uri uri(Context context, String id) {
        if (type(id) == null) throw new IllegalArgumentException("Invalid clipboard image");
        return new Uri.Builder().scheme("content").authority(context.getPackageName() + ".clipimages")
                .appendPath(id).build();
    }

    /** Recover files left by a process exit between copying bytes and recording their history row. */
    public static void cleanStale(Context context) {
        File[] files = folder(context).listFiles();
        if (files == null) return;
        ClipboardHistory history = new ClipboardHistory(context);
        long now = System.currentTimeMillis();
        for (File file : files) {
            if (file.lastModified() > now - ClipboardHistory.LIFETIME) continue;
            String name = file.getName();
            if (type(name) != null && !history.readableImage(name, now)) remove(context, name);
            else if (name.startsWith("incoming-") && name.endsWith(".tmp")) file.delete();
        }
    }

    /** Runs on a dedicated worker. Only decoded, size-bounded raster images become visible. */
    public static String copy(Context context, Uri source) throws IOException {
        if (!"content".equals(source.getScheme()) || source.getAuthority() == null
                || source.getAuthority().equals(context.getPackageName() + ".clipimages")) return null;
        File folder = folder(context);
        if (!folder.isDirectory() && !folder.mkdirs()) return null;
        String[] existing = folder.list();
        if (existing == null || existing.length >= 16) return null;
        File temp = File.createTempFile("incoming-", ".tmp", folder);
        try {
            try (InputStream input = context.getContentResolver().openInputStream(source);
                 FileOutputStream output = new FileOutputStream(temp)) {
                if (input == null) return null;
                byte[] buffer = new byte[16384];
                int total = 0, count;
                while ((count = input.read(buffer)) != -1) {
                    if (Thread.currentThread().isInterrupted() || count == 0 || count > MAX_BYTES - total) return null;
                    output.write(buffer, 0, count);
                    total += count;
                }
            }
            BitmapFactory.Options options = dimensions(temp);
            if (options == null || options.outMimeType == null) return null;
            String extension = switch (options.outMimeType) {
                case "image/png" -> "png";
                case "image/jpeg" -> "jpg";
                case "image/webp" -> "webp";
                case "image/gif" -> "gif";
                case "image/heif" -> "heif";
                case "image/heic" -> "heic";
                case "image/avif" -> "avif";
                default -> null;
            };
            if (extension == null) return null;
            String id = UUID.randomUUID() + "." + extension;
            if (!temp.renameTo(file(context, id))) throw new IOException("Cannot store clipboard image");
            return id;
        } finally {
            if (temp.exists()) temp.delete();
        }
    }

    private static BitmapFactory.Options dimensions(File file) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getPath(), options);
        if (options.outWidth <= 0 || options.outHeight <= 0 ||
                (long) options.outWidth * options.outHeight > 100_000_000L) return null;
        return options;
    }

    public static void thumbnail(TextView card, String id, int side) {
        WeakReference<TextView> owner = new WeakReference<>(card);
        File source = file(card.getContext(), id);
        PREVIEWS.execute(() -> {
            BitmapFactory.Options options = dimensions(source);
            if (options == null) return;
            options.inJustDecodeBounds = false;
            options.inSampleSize = 1;
            while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > 192)
                options.inSampleSize *= 2;
            Bitmap bitmap = BitmapFactory.decodeFile(source.getPath(), options);
            if (bitmap == null) return;
            MAIN.post(() -> {
                TextView target = owner.get();
                if (target == null || !target.isAttachedToWindow()) return;
                BitmapDrawable drawable = new BitmapDrawable(target.getResources(), bitmap);
                float scale = side / (float) Math.max(bitmap.getWidth(), bitmap.getHeight());
                drawable.setBounds(0, 0, Math.max(1, Math.round(bitmap.getWidth() * scale)),
                        Math.max(1, Math.round(bitmap.getHeight() * scale)));
                target.setCompoundDrawablesRelative(drawable, null, null, null);
            });
        });
    }

    public static void remove(Context context, String id) {
        if (type(id) == null) return;
        file(context, id).delete();
        context.revokeUriPermission(uri(context, id), Intent.FLAG_GRANT_READ_URI_PERMISSION);
    }
}
