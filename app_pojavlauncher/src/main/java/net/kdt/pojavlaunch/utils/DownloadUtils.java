package net.kdt.pojavlaunch.utils;

import android.system.ErrnoException;
import android.system.Os;
import android.util.Log;

import androidx.annotation.Nullable;

import java.io.*;
import java.net.*;
import java.nio.charset.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.concurrent.Callable;

import net.kdt.pojavlaunch.*;
import org.apache.commons.io.*;

@SuppressWarnings("IOStreamConstructor")
public class DownloadUtils {
    public static final String USER_AGENT = Tools.APP_NAME;
    private static final int TIME_OUT = 10000;

    /*
     * ensureSha1() historically accepted a callback which writes to the path captured by
     * the caller. Keep that API source-compatible while making the write transactional:
     * callbacks using DownloadUtils are redirected to a staging file on this thread.
     */
    private static final ThreadLocal<File> sVerificationTarget = new ThreadLocal<>();

    private static HttpURLConnection openConnection(URL url) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setRequestProperty("User-Agent", USER_AGENT);
        connection.setConnectTimeout(TIME_OUT);
        connection.setReadTimeout(TIME_OUT);
        connection.setDoInput(true);
        connection.setInstanceFollowRedirects(true);
        return connection;
    }

    private static void checkResponse(HttpURLConnection connection, URL url) throws IOException {
        int responseCode = connection.getResponseCode();
        if (responseCode == HttpURLConnection.HTTP_NOT_FOUND) {
            throw new FileNotFoundException("Server returned HTTP 404: " + url);
        }
        if (responseCode < 200 || responseCode >= 300) {
            throw new IOException("Server returned HTTP " + responseCode + ": "
                    + connection.getResponseMessage() + ": " + url);
        }
    }

    private static boolean isNotFoundResponse(HttpURLConnection connection) {
        try {
            return connection.getResponseCode() == HttpURLConnection.HTTP_NOT_FOUND;
        } catch (IOException e) {
            return false;
        }
    }

    public static void download(String url, OutputStream os) throws IOException {
        download(new URL(url), os);
    }

    public static void download(URL url, OutputStream os) throws IOException {
        HttpURLConnection connection = openConnection(url);
        InputStream input = null;
        try {
            checkResponse(connection, url);
            input = connection.getInputStream();
            IOUtils.copy(input, os);
        } catch (FileNotFoundException e) {
            throw e;
        } catch (IOException e) {
            throw new IOException("Unable to download from " + url, e);
        } finally {
            if (input != null) {
                try {
                    input.close();
                } catch (IOException e) {
                    Log.w("DownloadUtils", "Could not close download stream", e);
                }
            }
            connection.disconnect();
        }
    }

    public static String downloadString(String url) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        download(url, output);
        return new String(output.toByteArray(), StandardCharsets.UTF_8);
    }

    private static File verificationTarget(File outputFile) {
        File staged = sVerificationTarget.get();
        return staged == null ? outputFile : staged;
    }

    private static File temporaryFile(File destination) throws IOException {
        File parent = destination.getAbsoluteFile().getParentFile();
        if (parent == null) throw new IOException("Download destination has no parent: " + destination);
        FileUtils.ensureDirectory(parent);
        return File.createTempFile("rw-download-", ".part", parent);
    }

    private static long contentLength(HttpURLConnection connection) {
        String value = connection.getHeaderField("Content-Length");
        if (value == null) return -1;
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    private static void checkCancelled() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedIOException("Download cancelled");
        }
    }

    /** Download to an already-created temporary file. The caller owns that file. */
    private static void downloadToFile(String urlInput, File outputFile, @Nullable byte[] buffer,
                                       @Nullable Tools.DownloaderFeedback monitor) throws IOException {
        FileUtils.ensureParentDirectory(outputFile);
        HttpURLConnection connection = openConnection(new URL(urlInput));
        InputStream input = null;
        try {
            checkResponse(connection, new URL(urlInput));
            input = connection.getInputStream();
            long expectedSize = contentLength(connection);
            long overall = 0;
            if (buffer == null) buffer = new byte[65535];
            try (FileOutputStream output = new FileOutputStream(outputFile)) {
                int current;
                while ((current = input.read(buffer)) != -1) {
                    checkCancelled();
                    output.write(buffer, 0, current);
                    overall += current;
                    if (monitor != null) {
                        int progress = (int) Math.min(Integer.MAX_VALUE, overall);
                        // Avoid a zero denominator for servers which omit Content-Length.
                        int maximum = expectedSize > 0
                                ? (int) Math.min(Integer.MAX_VALUE, expectedSize)
                                : Integer.MAX_VALUE;
                        monitor.updateProgress(progress, maximum);
                    }
                }
                checkCancelled();
                output.getFD().sync();
            }
            if (overall <= 0) {
                throw new IOException("Downloaded file is empty: " + urlInput);
            }
            if (expectedSize >= 0 && overall != expectedSize) {
                throw new IOException("Incomplete download from " + urlInput + ": expected "
                        + expectedSize + " bytes but received " + overall);
            }
        } catch (FileNotFoundException e) {
            if (isNotFoundResponse(connection)) throw e;
            throw new IOException("Unable to download from " + urlInput, e);
        } catch (IOException e) {
            if (e instanceof InterruptedIOException) throw e;
            throw new IOException("Unable to download from " + urlInput, e);
        } finally {
            if (input != null) {
                try {
                    input.close();
                } catch (IOException e) {
                    Log.w("DownloadUtils", "Could not close download stream", e);
                }
            }
            connection.disconnect();
        }
    }

    private static File downloadToTemporaryFile(String urlInput, File destination,
                                                 @Nullable byte[] buffer,
                                                 @Nullable Tools.DownloaderFeedback monitor) throws IOException {
        File temporary = temporaryFile(destination);
        try {
            downloadToFile(urlInput, temporary, buffer, monitor);
            return temporary;
        } catch (IOException e) {
            if (temporary.exists() && !temporary.delete()) {
                Log.w("DownloadUtils", "Could not remove partial download " + temporary);
            }
            throw e;
        } catch (RuntimeException e) {
            if (temporary.exists()) temporary.delete();
            throw e;
        }
    }

    /** Atomically replace destination with a completely downloaded file. */
    private static void replaceFile(File source, File destination) throws IOException {
        FileUtils.ensureParentDirectory(destination);
        if (!destination.exists() && source.renameTo(destination)) return;
        try {
            // POSIX rename replaces an existing destination on Android and is atomic
            // when source and destination are in the same directory.
            Os.rename(source.getAbsolutePath(), destination.getAbsolutePath());
            return;
        } catch (ErrnoException e) {
            // Do not delete an existing destination and then rename: that would expose
            // a missing/partial file if the second operation failed.
            if (!destination.exists() && source.renameTo(destination)) return;
            throw new IOException("Could not finalize download " + destination, e);
        }
    }

    public static void downloadFile(String url, File out) throws IOException {
        downloadFileMonitored(url, out, null, null);
    }

    public static void downloadFileMonitored(String urlInput, File outputFile, @Nullable byte[] buffer,
                                             @Nullable Tools.DownloaderFeedback monitor) throws IOException {
        File destination = verificationTarget(outputFile);
        File temporary = downloadToTemporaryFile(urlInput, destination, buffer, monitor);
        try {
            replaceFile(temporary, destination);
        } finally {
            if (temporary.exists()) temporary.delete();
        }
    }

    private static boolean matchesSha1(File file, String expectedSha1) {
        if (expectedSha1 == null) return true;
        if (expectedSha1.length() != 40) return false;
        for (int i = 0; i < expectedSha1.length(); i++) {
            char c = expectedSha1.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f')
                    || (c >= 'A' && c <= 'F'))) return false;
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-1");
            byte[] buffer = new byte[8192];
            try (InputStream input = new FileInputStream(file)) {
                int count;
                while ((count = input.read(buffer)) != -1) {
                    digest.update(buffer, 0, count);
                }
            }
            StringBuilder actual = new StringBuilder(40);
            char[] hex = "0123456789abcdef".toCharArray();
            for (byte value : digest.digest()) {
                int unsigned = value & 0xff;
                actual.append(hex[unsigned >>> 4]).append(hex[unsigned & 0x0f]);
            }
            return actual.toString().equalsIgnoreCase(expectedSha1);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-1 is unavailable", e);
        } catch (IOException e) {
            // Tools.compareSHA1 historically returned true on read errors. A failed
            // read must never make an artifact look verified.
            return false;
        }
    }

    /** A file is usable only when it is non-empty and satisfies all supplied checks. */
    public static boolean isValidDownload(File file, @Nullable String sha1, long expectedSize) {
        if (file == null || !file.isFile() || !file.canRead() || file.length() <= 0) return false;
        if (expectedSize > 0 && file.length() != expectedSize) return false;
        return matchesSha1(file, sha1);
    }

    /**
     * Download to a temporary file, verify size and SHA-1 when available, and only then
     * replace the destination. An existing invalid destination is removed rather than
     * being mistaken for an installed artifact.
     */
    public static void downloadFileVerified(String urlInput, File outputFile, @Nullable String sha1,
                                            long expectedSize, @Nullable byte[] buffer,
                                            @Nullable Tools.DownloaderFeedback monitor) throws IOException {
        File destination = verificationTarget(outputFile);
        if (isValidDownload(destination, sha1, expectedSize)) return;
        if (destination.exists() && !destination.delete() && destination.exists()) {
            throw new IOException("Could not remove invalid download " + destination);
        }
        File temporary = downloadToTemporaryFile(urlInput, destination, buffer, monitor);
        try {
            if (temporary.length() <= 0) {
                throw new IOException("Downloaded file is empty: " + destination.getName());
            }
            if (expectedSize > 0 && temporary.length() != expectedSize) {
                throw new IOException("Downloaded size does not match metadata for " + destination);
            }
            if (!matchesSha1(temporary, sha1)) {
                throw new SHA1VerificationException("SHA1 verification failed for " + destination.getName());
            }
            replaceFile(temporary, destination);
        } finally {
            if (temporary.exists()) temporary.delete();
        }
    }

    /** Copy a complete local artifact without exposing a partial destination file. */
    public static void copyFile(File source, File destination) throws IOException {
        if (!isValidDownload(source, null, -1)) {
            throw new IOException("Source file is missing or empty: " + source);
        }
        File temporary = temporaryFile(destination);
        try {
            org.apache.commons.io.FileUtils.copyFile(source, temporary);
            if (!isValidDownload(temporary, null, source.length())) {
                throw new IOException("Copied file size does not match source: " + destination);
            }
            replaceFile(temporary, destination);
        } finally {
            if (temporary.exists() && !temporary.delete()) {
                Log.w("DownloadUtils", "Could not remove partial copy " + temporary);
            }
        }
    }

    public static <T> T downloadStringCached(String url, String cacheName, ParseCallback<T> parseCallback) throws IOException, ParseException{
        File cacheDestination = new File(Tools.DIR_CACHE, "string_cache/"+cacheName);
        if(cacheDestination.isFile() &&
                cacheDestination.canRead() &&
                System.currentTimeMillis() < (cacheDestination.lastModified() + 86400000)) {
            try {
                String cachedString = Tools.read(new FileInputStream(cacheDestination));
                return parseCallback.process(cachedString);
            }catch(IOException e) {
                Log.i("DownloadUtils", "Failed to read the cached file", e);
            }catch (ParseException e) {
                Log.i("DownloadUtils", "Failed to parse the cached file", e);
            }
        }
        String urlContent = DownloadUtils.downloadString(url);
        T parseResult = parseCallback.process(urlContent);

        boolean tryWriteCache;
        if(cacheDestination.exists()) {
            tryWriteCache = cacheDestination.canWrite();
        } else {
            tryWriteCache = FileUtils.ensureParentDirectorySilently(cacheDestination);
        }

        if(tryWriteCache) try {
            Tools.write(cacheDestination.getAbsolutePath(), urlContent);
        }catch(IOException e) {
            Log.i("DownloadUtils", "Failed to cache the string", e);
        }
        return parseResult;
    }

    private static <T> T downloadFile(Callable<T> downloadFunction) throws IOException{
        try {
            return downloadFunction.call();
        } catch (IOException e){
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("Download callback interrupted");
        } catch (Exception e) {
            throw new IOException("Download callback failed", e);
        }
    }

    private static boolean verifyFile(File file, String sha1) {
        return isValidDownload(file, sha1, -1);
    }

    /**
     * Verify an existing file or download into a staging file. The staging file is
     * promoted only after all requested checks pass.
     */
    public static <T> T ensureSha1(File outputFile, @Nullable String sha1, Callable<T> downloadFunction) throws IOException {
        File destination = verificationTarget(outputFile);
        if (verifyFile(destination, sha1)) return null;
        if (destination.exists() && !destination.delete() && destination.exists()) {
            throw new IOException("Could not remove invalid download " + destination);
        }

        File parent = destination.getAbsoluteFile().getParentFile();
        if (parent == null) throw new IOException("Download destination has no parent: " + destination);
        FileUtils.ensureDirectory(parent);
        File staging = File.createTempFile("rw-verify-", ".part", parent);
        File previous = sVerificationTarget.get();
        sVerificationTarget.set(staging);
        try {
            int attempts = 0;
            while (attempts < 5) {
                checkCancelled();
                attempts++;
                if (staging.exists() && !staging.delete()) {
                    throw new IOException("Could not reset staging download " + staging);
                }
                T result = downloadFile(downloadFunction);
                checkCancelled();
                if (verifyFile(staging, sha1)) {
                    replaceFile(staging, destination);
                    return result;
                }
                if (sha1 != null) {
                    Log.w("DownloadUtils", "SHA1 verification failed for " + destination.getName()
                            + " (attempt " + attempts + "/5)");
                } else {
                    throw new IOException("Download did not produce a non-empty file: " + destination.getName());
                }
            }
            throw new SHA1VerificationException("SHA1 verification failed after 5 download attempts");
        } finally {
            if (previous == null) sVerificationTarget.remove();
            else sVerificationTarget.set(previous);
            if (staging.exists()) staging.delete();
        }
    }

    /** Get the content length for a given URL, or -1 when it is unavailable. */
    public static long getContentLength(String url) throws IOException {
        HttpURLConnection connection = openConnection(new URL(url));
        try {
            connection.setRequestMethod("HEAD");
            connection.setDoInput(false);
            connection.setDoOutput(false);
            connection.connect();
            int responseCode = connection.getResponseCode();
            if(responseCode >= 200 && responseCode <= 299) return contentLength(connection);
            return -1;
        } finally {
            connection.disconnect();
        }
    }

    public interface ParseCallback<T> {
        T process(String input) throws ParseException;
    }
    public static class ParseException extends Exception {
        public ParseException(Exception e) {
            super(e);
        }
    }

    public static class SHA1VerificationException extends IOException {
        public SHA1VerificationException(String message) {
            super(message);
        }
    }
}
