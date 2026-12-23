package net.kdt.pojavlaunch.utils;

import android.content.ContentResolver;
import android.content.Context;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.util.Base64;

import net.kdt.pojavlaunch.Tools;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;

/** Reads and stores user-selected Minecraft skin images without cropping them. */
public final class SkinImportUtils {
    public static final int MAX_SKIN_BYTES = 4 * 1024 * 1024;
    private static final byte[] PNG_SIGNATURE = new byte[]{
            (byte) 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a
    };

    private SkinImportUtils() { }

    /** Read a PNG from a SAF URI, rejecting empty, oversized and non-PNG files. */
    public static byte[] readPng(ContentResolver resolver, Uri uri) throws IOException {
        if (resolver == null || uri == null) throw new IOException("No image selected");
        try (InputStream input = resolver.openInputStream(uri)) {
            if (input == null) throw new IOException("Could not open image");
            return readPng(input);
        }
    }

    public static byte[] readPng(File file) throws IOException {
        if (file == null || !file.isFile() || file.length() > MAX_SKIN_BYTES) {
            throw new IOException("Skin image is unavailable or too large");
        }
        try (InputStream input = new FileInputStream(file)) {
            return readPng(input);
        }
    }

    private static byte[] readPng(InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = input.read(buffer)) != -1) {
            if (output.size() + count > MAX_SKIN_BYTES) {
                throw new IOException("Skin image is larger than 4 MB");
            }
            output.write(buffer, 0, count);
        }
        byte[] bytes = output.toByteArray();
        if (!isPng(bytes)) throw new IOException("Choose a valid PNG image");
        return bytes;
    }

    /** Check both the PNG signature and Android's image decoder bounds. */
    public static boolean isPng(byte[] bytes) {
        if (bytes == null || bytes.length < PNG_SIGNATURE.length) return false;
        for (int i = 0; i < PNG_SIGNATURE.length; i++) {
            if (bytes[i] != PNG_SIGNATURE[i]) return false;
        }
        try {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
            // Large images can exhaust a launcher's bitmap heap even when the file is small.
            return options.outWidth > 0 && options.outHeight > 0
                    && options.outWidth <= 4096 && options.outHeight <= 4096
                    && (long) options.outWidth * options.outHeight <= 16 * 1024 * 1024;
        } catch (RuntimeException error) {
            return false;
        }
    }

    /**
     * Store the original PNG in the game skins folder, falling back to app-private storage
     * when the game folder is not writable. The dashboard reads both locations.
     */
    public static File savePng(Context context, String fileName, byte[] bytes) throws IOException {
        return savePng(context, fileName, bytes,
                Tools.DIR_GAME_NEW == null ? null : new File(Tools.DIR_GAME_NEW));
    }

    public static File savePng(Context context, String fileName, byte[] bytes, File gameHome) throws IOException {
        if (context == null || !isPng(bytes)) throw new IOException("Choose a valid PNG image");
        String safeName = new File(fileName == null ? "" : fileName).getName();
        if (safeName.isEmpty() || safeName.length() > 128
                || !safeName.toLowerCase(Locale.ROOT).endsWith(".png")) {
            safeName = "skin.png";
        }
        IOException lastError = null;
        File internalDirectory = new File(context.getFilesDir(), "skins");
        File gameDirectory = gameHome == null ? null : new File(gameHome, "skins");
        File[] directories = gameDirectory == null
                ? new File[]{internalDirectory} : new File[]{gameDirectory, internalDirectory};
        for (File directory : directories) {
            try {
                return writePng(directory, safeName, bytes);
            } catch (IOException | RuntimeException error) {
                lastError = error instanceof IOException
                        ? (IOException) error : new IOException("Could not save skin", error);
            }
        }
        throw lastError == null ? new IOException("Could not save skin") : lastError;
    }

    private static File writePng(File directory, String name, byte[] bytes) throws IOException {
        if (!directory.isDirectory() && !directory.mkdirs()) {
            throw new IOException("Could not create skin folder");
        }
        File target = new File(directory, name);
        File temporary = new File(directory, name + ".tmp");
        try (FileOutputStream output = new FileOutputStream(temporary)) {
            output.write(bytes);
        }
        if (target.exists() && !target.delete()) {
            temporary.delete();
            throw new IOException("Could not replace existing skin");
        }
        if (!temporary.renameTo(target)) {
            temporary.delete();
            throw new IOException("Could not save skin");
        }
        return target;
    }

    public static String encode(byte[] bytes) {
        return bytes == null ? "" : Base64.encodeToString(bytes, Base64.DEFAULT);
    }
}
