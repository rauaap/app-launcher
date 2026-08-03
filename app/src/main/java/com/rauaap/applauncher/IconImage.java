package com.rauaap.applauncher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Shader;
import android.net.Uri;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Turns a picture the user chose into a file's icon: centre-cropped to a square,
 * scaled down, then masked to a circle so it sits in the results list at the
 * same weight as the round app icons beside it.
 *
 * <p>The circle is baked into the saved PNG rather than applied at draw time,
 * so the results list stays a plain {@code ImageView} with nothing to clip per
 * frame.
 */
final class IconImage {

    /** Side length of the stored icon. Comfortably above the 36dp row icon. */
    private static final int SIZE_PX = 144;

    private IconImage() {
    }

    /**
     * Reads {@code source}, writes the circular icon to {@code destination}.
     * Runs off the UI thread — it decodes an arbitrarily large picture.
     *
     * <p>The whole image is decoded before {@code destination} is opened, so an
     * unreadable pick leaves the previous icon alone. A failure while writing
     * can still truncate it — the file then decodes to nothing and the entry
     * falls back to its app's icon, which is the same outcome as having none.
     *
     * @return false if the image could not be read or written
     */
    static boolean saveCircular(Context context, Uri source, File destination) {
        Bitmap square = decodeCenterSquare(context, source, SIZE_PX);
        if (square == null) {
            return false;
        }

        Bitmap circle = circleOf(square, SIZE_PX);
        square.recycle();

        try (FileOutputStream out = new FileOutputStream(destination)) {
            circle.compress(Bitmap.CompressFormat.PNG, 100, out);
            return true;
        } catch (IOException e) {
            return false;
        } finally {
            circle.recycle();
        }
    }

    /** Masks a square bitmap to a circle inscribed in it, on transparency. */
    private static Bitmap circleOf(Bitmap square, int size) {
        Bitmap output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setShader(new BitmapShader(square, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));

        float radius = size / 2f;
        new Canvas(output).drawCircle(radius, radius, radius, paint);
        return output;
    }

    /** Reads an image, centre-crops it to a square and scales it to {@code size}. */
    private static Bitmap decodeCenterSquare(Context context, Uri uri, int size) {
        try {
            // First pass: read the dimensions so the real decode can subsample.
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream in = context.getContentResolver().openInputStream(uri)) {
                BitmapFactory.decodeStream(in, null, bounds);
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return null;
            }

            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, size);
            Bitmap decoded;
            try (InputStream in = context.getContentResolver().openInputStream(uri)) {
                decoded = BitmapFactory.decodeStream(in, null, options);
            }
            if (decoded == null) {
                return null;
            }

            int side = Math.min(decoded.getWidth(), decoded.getHeight());
            Bitmap cropped = Bitmap.createBitmap(decoded,
                    (decoded.getWidth() - side) / 2,
                    (decoded.getHeight() - side) / 2,
                    side, side);
            Bitmap scaled = Bitmap.createScaledBitmap(cropped, size, size, true);

            if (cropped != decoded) {
                decoded.recycle();
            }
            if (scaled != cropped) {
                cropped.recycle();
            }
            return scaled;
        } catch (Exception e) {
            // Unreadable, unsupported, or out of memory — all mean "no icon".
            return null;
        }
    }

    /** Largest power-of-two subsample that keeps both sides >= {@code target}. */
    private static int sampleSize(int width, int height, int target) {
        int sample = 1;
        while (width / (sample * 2) >= target && height / (sample * 2) >= target) {
            sample *= 2;
        }
        return sample;
    }
}
