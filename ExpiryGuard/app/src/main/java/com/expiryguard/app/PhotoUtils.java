package com.expiryguard.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.FileOutputStream;
import java.util.UUID;

public final class PhotoUtils {
    private PhotoUtils() { }

    private static File dir(Context c) {
        File d = new File(c.getFilesDir(), "photos");
        if (!d.exists()) //noinspection ResultOfMethodCallIgnored
            d.mkdirs();
        return d;
    }

    public static File createImageFile(Context c) {
        return new File(dir(c), "img_" + UUID.randomUUID() + ".jpg");
    }

    /** Copies a picked gallery image into private storage so it stays available. */
    public static File copyToPrivate(Context c, Uri src) throws IOException {
        File out = createImageFile(c);
        try (InputStream in = c.getContentResolver().openInputStream(src);
             OutputStream os = new FileOutputStream(out)) {
            if (in == null) throw new IOException("No stream");
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
        } catch (IOException | RuntimeException e) {
            out.delete();
            throw e;
        }
        if (out.length() == 0) {
            out.delete();
            throw new IOException("Empty image");
        }
        return out;
    }

    /** True if the file exists and is not empty. */
    public static boolean hasContent(String path) {
        if (path == null) return false;
        try {
            File f = new File(path);
            return f.isFile() && f.length() > 0;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** True if the file can be decoded as an image. */
    public static boolean isReadableImage(String path) {
        Bitmap bmp = load(path, 64);
        if (bmp == null) return false;
        bmp.recycle();
        return true;
    }

    public static void delete(String path) {
        if (path == null) return;
        try {
            File f = new File(path);
            if (f.exists()) //noinspection ResultOfMethodCallIgnored
                f.delete();
        } catch (RuntimeException ignored) { } // cleanup must never crash the screen
    }

    /** Loads a down-sampled, correctly rotated bitmap, or null if it cannot be read. */
    public static Bitmap load(String path, int maxPx) {
        try {
            return decode(path, maxPx);
        } catch (RuntimeException | OutOfMemoryError e) {
            // Corrupt, unsupported or unexpectedly large images are treated as unreadable.
            return null;
        }
    }

    private static Bitmap decode(String path, int maxPx) {
        if (path == null) return null;
        File f = new File(path);
        if (!f.exists() || f.length() == 0) return null;

        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, o);
        if (o.outWidth <= 0 || o.outHeight <= 0 || maxPx <= 0) return null;
        int sample = 1;
        int longest = Math.max(o.outWidth, o.outHeight);
        while (longest / sample > 2L * maxPx) sample *= 2;

        o = new BitmapFactory.Options();
        o.inSampleSize = sample;
        Bitmap bmp = BitmapFactory.decodeFile(path, o);
        if (bmp == null) return null;

        int degrees = 0;
        try {
            int orientation = new ExifInterface(path)
                    .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            if (orientation == ExifInterface.ORIENTATION_ROTATE_90) degrees = 90;
            else if (orientation == ExifInterface.ORIENTATION_ROTATE_180) degrees = 180;
            else if (orientation == ExifInterface.ORIENTATION_ROTATE_270) degrees = 270;
        } catch (IOException ignored) { }

        if (degrees != 0) {
            Matrix m = new Matrix();
            m.postRotate(degrees);
            Bitmap rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), m, true);
            if (rotated != bmp) bmp.recycle();
            bmp = rotated;
        }
        int longestDecoded = Math.max(bmp.getWidth(), bmp.getHeight());
        if (longestDecoded > maxPx) {
            float factor = maxPx / (float) longestDecoded;
            Bitmap scaled = Bitmap.createScaledBitmap(bmp,
                    Math.max(1, Math.round(bmp.getWidth() * factor)),
                    Math.max(1, Math.round(bmp.getHeight() * factor)), true);
            if (scaled != bmp) bmp.recycle();
            bmp = scaled;
        }
        return bmp;
    }
}
