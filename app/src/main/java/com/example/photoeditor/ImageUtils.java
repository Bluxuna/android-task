package com.example.photoeditor;

import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;

public class ImageUtils {
    private ImageUtils() {
    }

    public static Bitmap loadBitmapFromUri(Context context, Uri uri) throws IOException {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            ImageDecoder.Source source = ImageDecoder.createSource(context.getContentResolver(), uri);
            return ImageDecoder.decodeBitmap(source, (decoder, info, source1) ->
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE)
            );
        }
        return MediaStore.Images.Media.getBitmap(context.getContentResolver(), uri);
    }

    public static Bitmap ensureArgb8888(Bitmap bitmap) {
        if (bitmap == null) {
            return null;
        }
        if (bitmap.getConfig() == Bitmap.Config.ARGB_8888) {
            return bitmap;
        }
        Bitmap converted = bitmap.copy(Bitmap.Config.ARGB_8888, false);
        if (converted != null && converted != bitmap) {
            bitmap.recycle();
        }
        return converted;
    }

    public static boolean saveBitmapToGallery(Context context, Bitmap bitmap) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return saveWithMediaStore(context, bitmap);
        }
        return saveWithFile(context, bitmap);
    }

    private static boolean saveWithMediaStore(Context context, Bitmap bitmap) {
        ContentValues values = new ContentValues();
        String fileName = "IMG_" + System.currentTimeMillis() + ".jpg";
        values.put(MediaStore.Images.Media.DISPLAY_NAME, fileName);
        values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
        values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/PhotoEditor");
        Uri uri = context.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
        if (uri == null) {
            return false;
        }
        try (OutputStream outputStream = context.getContentResolver().openOutputStream(uri)) {
            return outputStream != null && bitmap.compress(Bitmap.CompressFormat.JPEG, 95, outputStream);
        } catch (IOException e) {
            return false;
        }
    }

    private static boolean saveWithFile(Context context, Bitmap bitmap) {
        File picturesDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES);
        File editorDir = new File(picturesDir, "PhotoEditor");
        if (!editorDir.exists() && !editorDir.mkdirs()) {
            return false;
        }
        File file = new File(editorDir, "IMG_" + System.currentTimeMillis() + ".jpg");
        try (FileOutputStream outputStream = new FileOutputStream(file)) {
            boolean success = bitmap.compress(Bitmap.CompressFormat.JPEG, 95, outputStream);
            MediaScannerConnection.scanFile(context, new String[]{file.getAbsolutePath()}, null, null);
            return success;
        } catch (IOException e) {
            return false;
        }
    }
}
