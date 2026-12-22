package net.kdt.pojavlaunch;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.util.Log;

import androidx.preference.PreferenceManager;

import net.kdt.pojavlaunch.discord.DiscordRpcClient;

import java.lang.ref.WeakReference;
import java.util.UUID;

/** Process-local presence coordinator with a private cross-process ownership lease. */
public final class DiscordRpcManager {
    public static final String PREF_ENABLED = "discord_rpc_enabled";
    public static final String PREF_APPLICATION_ID = "discord_application_id";
    public static final String PREF_LARGE_IMAGE = "discord_rpc_large_image";

    private static final String TAG = "DiscordRpcManager";
    private static final String PROCESS_TOKEN = UUID.randomUUID().toString();
    private static final long HEARTBEAT_INTERVAL_MS = 10_000L;
    private static final long RETRY_DELAY_MS = 3_000L;
    private static final int MAX_RETRIES = 3;

    private static Context applicationContext;
    private static WeakReference<Activity> activityReference = new WeakReference<>(null);
    private static Handler handler;
    private static DiscordRpcClient client;
    private static String clientApplicationId;
    private static String mode;
    private static String currentName;
    private static String currentDetails;
    private static String currentState;
    private static String publishedKey;
    private static long startedAt;
    private static boolean claimed;
    private static boolean confirmed;
    private static boolean hasError;
    private static String lastError = "";
    private static int retryCount;
    private static Runnable retryRunnable;

    private static final Runnable HEARTBEAT = new Runnable() {
        @Override
        public void run() {
            heartbeat();
        }
    };

    private DiscordRpcManager() {}

    private static Handler handler() {
        if (handler == null) handler = new Handler(Looper.getMainLooper());
        return handler;
    }

    private static void rememberContext(Context context) {
        if (context == null) return;
        Context appContext = context.getApplicationContext();
        applicationContext = appContext == null ? context : appContext;
        if (context instanceof Activity) {
            activityReference = new WeakReference<>((Activity) context);
        }
    }

    private static SharedPreferences preferences(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context);
    }

    public static boolean isEnabled(Context context) {
        return context != null && preferences(context).getBoolean(PREF_ENABLED, false);
    }

    public static String getApplicationId(Context context) {
        if (context == null) return "";
        String defaultApplicationId = context.getString(R.string.discord_rpc_default_application_id);
        String value = preferences(context).getString(PREF_APPLICATION_ID, defaultApplicationId);
        return value == null ? "" : value.trim();
    }

    public static String getLargeImage(Context context) {
        if (context == null) return "rwlauncher";
        String value = preferences(context).getString(PREF_LARGE_IMAGE, "rwlauncher");
        return value == null ? "" : value.trim();
    }

    public static synchronized String getStatus(Context context) {
        rememberContext(context);
        if (!isEnabled(context)) return context.getString(R.string.discord_rpc_status_off);
        if (!DiscordRpcClient.isPackaged()) {
            return context.getString(R.string.discord_rpc_status_sdk_missing);
        }
        if (!DiscordRpcClient.isValidApplicationId(getApplicationId(context))) {
            return context.getString(R.string.discord_rpc_status_id_missing);
        }
        if (hasError) return context.getString(R.string.discord_rpc_status_error);
        if (client != null && confirmed) {
            return context.getString(R.string.discord_rpc_status_active);
        }
        if (client != null && publishedKey != null) {
            return context.getString(R.string.discord_rpc_status_requested);
        }
        return context.getString(R.string.discord_rpc_status_ready);
    }

    public static synchronized void showLauncher(Context context) {
        rememberContext(context);
        setPresence(DiscordPresenceStateProvider.OWNER_LAUNCHER, "RwLauncher",
                "Browsing launcher", "In launcher");
        publishIfReady(context, DiscordPresenceStateProvider.OWNER_LAUNCHER);
    }

    public static synchronized void showGame(Context context, String version) {
        rememberContext(context);
        String safeVersion = version == null ? "" : version.trim();
        if (safeVersion.length() > 64) safeVersion = safeVersion.substring(0, 64);
        String name = "Minecraft" + (safeVersion.isEmpty() ? "" : " " + safeVersion);
        setPresence(DiscordPresenceStateProvider.OWNER_GAME, name,
                "Playing Minecraft", "In game");
        publishIfReady(context, DiscordPresenceStateProvider.OWNER_GAME);
    }

    /** Re-applies the current state after a preference or activity lifecycle change. */
    public static synchronized void refresh(Context context) {
        rememberContext(context);
        if (!isEnabled(context)) {
            clear();
            return;
        }
        if (currentName == null) {
            showLauncher(context);
            return;
        }
        publishIfReady(context, mode);
    }

    /**
     * Clears only this process's lease. If another process owns the activity, this client is
     * released without calling ClearRichPresence, so it cannot erase that process's update.
     */
    public static synchronized void clear() {
        Context context = applicationContext;
        Boolean beganClear = context == null ? null
                : DiscordPresenceCoordinator.beginClear(context, PROCESS_TOKEN);
        if (Boolean.TRUE.equals(beganClear)) {
            // Keep the lease until the native clear has drained, then release it.
            closeClient(true);
            DiscordPresenceCoordinator.release(context, PROCESS_TOKEN);
        } else {
            // IPC unavailable or another owner: failing safe is better than clearing their activity.
            closeClient(false);
        }
        claimed = false;
        mode = null;
        currentName = null;
        currentDetails = null;
        currentState = null;
        startedAt = 0L;
        confirmed = false;
        hasError = false;
        lastError = "";
        retryCount = 0;
        cancelCallbacks();
    }

    private static void setPresence(String newMode, String name, String details, String state) {
        boolean changed = mode == null || !mode.equals(newMode)
                || !name.equals(currentName) || !details.equals(currentDetails)
                || !state.equals(currentState);
        if (changed) {
            mode = newMode;
            startedAt = System.currentTimeMillis() / 1000L;
            retryCount = 0;
        }
        currentName = name;
        currentDetails = details;
        currentState = state;
        hasError = false;
        lastError = "";
    }

    private static void publishIfReady(Context context, String requestedOwner) {
        if (currentName == null || requestedOwner == null) return;
        if (!isEnabled(context)) {
            clear();
            return;
        }
        if (!DiscordRpcClient.isPackaged()) {
            releaseLease(publishedKey != null);
            hasError = false;
            return;
        }
        String applicationId = getApplicationId(context);
        String largeImage = getLargeImage(context);
        if (!DiscordRpcClient.isValidApplicationId(applicationId)) {
            releaseLease(publishedKey != null);
            hasError = false;
            return;
        }

        DiscordPresenceCoordinator.Claim claim = DiscordPresenceCoordinator.claim(context,
                requestedOwner, PROCESS_TOKEN, Process.myPid(), requestedOwner);
        if (!claim.available) {
            releaseLease(publishedKey != null);
            hasError = true;
            lastError = "Presence ownership store is unavailable";
            return;
        }
        if (!claim.allowed) {
            closeClient(false);
            if (claim.retry) scheduleRetry();
            return;
        }
        claimed = true;

        if (!ensureClient(context, applicationId)) {
            releaseLease(publishedKey != null);
            return;
        }
        String key = applicationId + "|" + requestedOwner + "|" + currentName + "|"
                + currentDetails + "|" + currentState + "|" + startedAt + "|" + largeImage
                + "|" + claim.generation;
        if (key.equals(publishedKey)) {
            scheduleHeartbeat();
            return;
        }

        // Recheck the lease immediately before the native call. A newer owner wins.
        Boolean stillOwner = DiscordPresenceCoordinator.heartbeat(context, PROCESS_TOKEN);
        if (stillOwner == null || !stillOwner) {
            releaseLease(publishedKey != null);
            return;
        }
        try {
            confirmed = false;
            client.updatePresence(currentName, currentDetails, currentState, startedAt, largeImage);
            publishedKey = key;
            hasError = false;
            lastError = "";
            retryCount = 0;
            scheduleHeartbeat();
        } catch (Throwable error) {
            hasError = true;
            lastError = error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
            publishedKey = null;
            releaseLease(true);
            Log.e(TAG, "Could not publish Discord Rich Presence", error);
            scheduleRetry();
        }
    }

    private static boolean ensureClient(Context context, String applicationId) {
        if (client != null && applicationId.equals(clientApplicationId)) return true;
        if (!isDiscordAppInstalled(context)) {
            hasError = true;
            lastError = "Discord app is not installed";
            return false;
        }
        if (!attachEngineActivity()) {
            hasError = true;
            lastError = "Could not attach the Discord engine activity";
            return false;
        }
        if (client != null) closeClient(true);
        try {
            client = new DiscordRpcClient(applicationId, DiscordRpcManager::onRpcResult);
            clientApplicationId = applicationId;
            hasError = false;
            lastError = "";
            return true;
        } catch (Throwable error) {
            hasError = true;
            lastError = error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
            Log.e(TAG, "Could not initialize Discord Rich Presence", error);
            return false;
        }
    }

    private static boolean isDiscordAppInstalled(Context context) {
        try {
            return context.getPackageManager().getLaunchIntentForPackage("com.discord") != null;
        } catch (RuntimeException error) {
            // If package visibility prevents the check, let the SDK report the actual RPC result.
            return true;
        }
    }

    private static boolean attachEngineActivity() {
        Activity activity = activityReference.get();
        // The SDK starts networking when this method is called, so it is only reached after opt-in.
        return DiscordRpcClient.initializeEngineActivity(activity);
    }

    private static synchronized void onRpcResult(boolean success, String message) {
        if (client == null) return;
        if (success) {
            confirmed = true;
            hasError = false;
            lastError = "";
        } else {
            confirmed = false;
            hasError = true;
            lastError = message == null || message.isEmpty() ? "Discord rejected the update" : message;
            publishedKey = null;
            Log.w(TAG, "Discord Rich Presence update failed: " + lastError);
            scheduleRetry();
        }
    }

    private static void scheduleRetry() {
        if (retryRunnable != null || applicationContext == null) return;
        if (retryCount >= MAX_RETRIES) {
            releaseLease(true);
            return;
        }
        retryCount++;
        retryRunnable = () -> {
            retryRunnable = null;
            retry();
        };
        handler().postDelayed(retryRunnable, RETRY_DELAY_MS);
    }

    private static synchronized void retry() {
        Context context = applicationContext;
        if (context != null && currentName != null && mode != null && isEnabled(context)) {
            refresh(context);
        }
    }

    private static synchronized void heartbeat() {
        Context context = applicationContext;
        if (context == null || client == null || !claimed) return;
        Boolean alive = DiscordPresenceCoordinator.heartbeat(context, PROCESS_TOKEN);
        if (alive == null || !alive) {
            // Do not clear a presence owned by the other process during teardown.
            closeClient(false);
            return;
        }
        handler().postDelayed(HEARTBEAT, HEARTBEAT_INTERVAL_MS);
    }

    private static void scheduleHeartbeat() {
        handler().removeCallbacks(HEARTBEAT);
        handler().postDelayed(HEARTBEAT, HEARTBEAT_INTERVAL_MS);
    }

    /** Releases a failed/abandoned lease without resetting the desired presence state. */
    private static void releaseLease(boolean clearPresence) {
        Context context = applicationContext;
        Boolean beganClear = context == null ? null
                : DiscordPresenceCoordinator.beginClear(context, PROCESS_TOKEN);
        if (Boolean.TRUE.equals(beganClear)) {
            closeClient(clearPresence);
            DiscordPresenceCoordinator.release(context, PROCESS_TOKEN);
        } else {
            closeClient(false);
        }
        claimed = false;
    }

    private static void closeClient(boolean clearPresence) {
        if (client != null) {
            try {
                client.close(clearPresence);
            } catch (Throwable error) {
                Log.w(TAG, "Could not close Discord RPC client", error);
            }
        }
        client = null;
        clientApplicationId = null;
        publishedKey = null;
        claimed = false;
        confirmed = false;
        handler().removeCallbacks(HEARTBEAT);
    }

    private static void cancelCallbacks() {
        handler().removeCallbacks(HEARTBEAT);
        if (retryRunnable != null) {
            handler().removeCallbacks(retryRunnable);
            retryRunnable = null;
        }
    }
}
