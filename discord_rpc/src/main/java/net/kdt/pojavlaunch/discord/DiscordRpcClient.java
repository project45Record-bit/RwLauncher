package net.kdt.pojavlaunch.discord;

import android.app.Activity;
import android.os.Build;
import android.util.Log;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** JNI facade for Discord's official Android Rich Presence RPC transport. */
public final class DiscordRpcClient implements AutoCloseable {
    public interface ResultListener {
        void onResult(boolean success, String message);
    }

    private static final String TAG = "DiscordRpcClient";
    private static boolean engineActivityAttached;

    /** Lazily loads JNI only after the engine activity has been registered. */
    private static final class NativeHolder {
        private static final boolean LOADED = loadNativeLibrary();
    }

    private final long nativeHandle;
    private final ScheduledExecutorService callbackExecutor;
    private volatile boolean closed;
    private volatile ResultListener resultListener;

    private static boolean loadNativeLibrary() {
        // Discord Social SDK Android currently requires API 24 (Android 7.0).
        if (!BuildConfig.HAS_DISCORD_SDK || Build.VERSION.SDK_INT < 24) return false;
        try {
            System.loadLibrary("discord_rpc_bridge");
            return true;
        } catch (UnsatisfiedLinkError | SecurityException error) {
            Log.w(TAG, "Discord RPC native library could not be loaded", error);
            return false;
        }
    }

    /** Returns whether this build contains the SDK without loading any native code. */
    public static boolean isPackaged() {
        return BuildConfig.HAS_DISCORD_SDK && Build.VERSION.SDK_INT >= 24;
    }

    /** Returns true only when the official SDK and its JNI bridge are actually packaged. */
    public static boolean isAvailable() {
        if (!NativeHolder.LOADED) return false;
        try {
            return nativeSdkAvailable();
        } catch (UnsatisfiedLinkError error) {
            Log.w(TAG, "Discord RPC native symbol is unavailable", error);
            return false;
        }
    }

    public static boolean isValidApplicationId(String applicationId) {
        return applicationId != null && applicationId.matches("[0-9]{1,20}")
                && !applicationId.matches("0+");
    }

    /**
     * Registers the current activity with the SDK when it is present. Reflection keeps
     * ordinary builds source-compatible when the proprietary AAR is not installed.
     * This must only be called after the user opts in; SDK initialization can start networking.
     */
    public static synchronized boolean initializeEngineActivity(Activity activity) {
        if (engineActivityAttached) return true;
        if (!isPackaged() || activity == null) return false;
        try {
            Class<?> initClass = Class.forName("com.discord.socialsdk.DiscordSocialSdkInit");
            initClass.getMethod("setEngineActivity", Activity.class).invoke(null, activity);
            engineActivityAttached = true;
            return true;
        } catch (Exception | LinkageError error) {
            Log.w(TAG, "Could not register the Discord SDK engine activity", error);
            return false;
        }
    }

    public DiscordRpcClient(String applicationId, ResultListener listener) {
        if (!isAvailable()) {
            throw new IllegalStateException("Official Discord Social SDK is not available");
        }
        if (!isValidApplicationId(applicationId)) {
            throw new IllegalArgumentException("Expected a numeric Discord Application ID");
        }
        resultListener = listener;
        long handle = nativeCreate(applicationId);
        if (handle == 0L) throw new IllegalStateException("Discord RPC initialization failed");
        nativeHandle = handle;
        callbackExecutor = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "DiscordRpcCallbacks");
            thread.setDaemon(true);
            return thread;
        });
        callbackExecutor.scheduleWithFixedDelay(this::pumpSafely, 250, 250, TimeUnit.MILLISECONDS);
    }

    public synchronized void updatePresence(String name, String details, String state,
                                             long startEpochSeconds, String largeImage) {
        if (closed) return;
        nativeUpdatePresence(nativeHandle, nullToEmpty(name), nullToEmpty(details),
                nullToEmpty(state), Math.max(0L, startEpochSeconds), nullToEmpty(largeImage));
    }

    public synchronized void clearPresence() {
        if (!closed) nativeClearPresence(nativeHandle);
    }

    private void pumpSafely() {
        final String status;
        final ResultListener listener;
        synchronized (this) {
            if (closed) return;
            try {
                status = nativePump(nativeHandle);
                listener = resultListener;
            } catch (Throwable error) {
                Log.w(TAG, "Discord RPC callback pump failed", error);
                return;
            }
        }
        if (status == null || status.isEmpty() || listener == null || closed) return;
        boolean success = "SUCCESS".equals(status);
        String message = success ? "" : status.startsWith("ERROR:")
                ? status.substring("ERROR:".length()) : status;
        try {
            listener.onResult(success, message);
        } catch (Throwable error) {
            Log.w(TAG, "Discord RPC result listener failed", error);
        }
    }

    @Override
    public void close() {
        close(true);
    }

    /**
     * Releases the native client. A process that no longer owns the shared presence lease
     * must pass false so its teardown cannot clear another process's activity.
     */
    public synchronized void close(boolean clearPresence) {
        if (closed) return;
        closed = true;
        callbackExecutor.shutdownNow();
        try {
            nativeDestroy(nativeHandle, clearPresence);
        } catch (Throwable error) {
            Log.w(TAG, "Discord RPC shutdown failed", error);
        }
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private static native boolean nativeSdkAvailable();
    private static native long nativeCreate(String applicationId);
    private static native void nativeUpdatePresence(long handle, String name, String details,
                                                     String state, long startEpochSeconds,
                                                     String largeImage);
    private static native void nativeClearPresence(long handle);
    private static native String nativePump(long handle);
    private static native void nativeDestroy(long handle, boolean clearPresence);
}
