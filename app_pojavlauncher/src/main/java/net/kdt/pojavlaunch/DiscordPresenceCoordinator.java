package net.kdt.pojavlaunch;

import android.content.Context;
import android.os.Bundle;
import android.util.Log;

/** IPC wrapper for the private presence ownership provider. */
final class DiscordPresenceCoordinator {
    private static final String TAG = "DiscordPresenceIPC";
    private static final String AUTHORITY_SUFFIX = ".discord_presence";

    private DiscordPresenceCoordinator() {}

    static Claim claim(Context context, String owner, String token, int pid, String mode) {
        Bundle extras = new Bundle();
        extras.putString(DiscordPresenceStateProvider.KEY_TOKEN, token);
        extras.putString(DiscordPresenceStateProvider.KEY_MODE, mode);
        extras.putInt(DiscordPresenceStateProvider.KEY_PID, pid);
        Bundle result = call(context, DiscordPresenceStateProvider.METHOD_CLAIM, owner, extras);
        if (result == null) return Claim.unavailable();
        return new Claim(true, result.getBoolean(DiscordPresenceStateProvider.KEY_ALLOWED, false),
                result.getBoolean(DiscordPresenceStateProvider.KEY_RETRY, false),
                result.getLong(DiscordPresenceStateProvider.KEY_GENERATION, 0L));
    }

    /** Returns null when the private provider is unavailable. */
    static Boolean beginClear(Context context, String token) {
        Bundle result = call(context, DiscordPresenceStateProvider.METHOD_BEGIN_CLEAR, null,
                tokenExtras(token));
        if (result == null) return null;
        return result.getBoolean(DiscordPresenceStateProvider.KEY_ALLOWED, false);
    }

    static Release release(Context context, String token) {
        Bundle result = call(context, DiscordPresenceStateProvider.METHOD_RELEASE, null,
                tokenExtras(token));
        if (result == null) return Release.unavailable();
        return new Release(true,
                result.getBoolean(DiscordPresenceStateProvider.KEY_ALLOWED, false));
    }

    /** Returns null when the private provider is unavailable. */
    static Boolean heartbeat(Context context, String token) {
        Bundle result = call(context, DiscordPresenceStateProvider.METHOD_HEARTBEAT, null,
                tokenExtras(token));
        if (result == null) return null;
        return result.getBoolean(DiscordPresenceStateProvider.KEY_ALLOWED, false);
    }

    private static Bundle tokenExtras(String token) {
        Bundle extras = new Bundle();
        extras.putString(DiscordPresenceStateProvider.KEY_TOKEN, token);
        return extras;
    }

    private static Bundle call(Context context, String method, String arg, Bundle extras) {
        try {
            return context.getContentResolver().call(context.getPackageName() + AUTHORITY_SUFFIX,
                    method, arg, extras);
        } catch (RuntimeException error) {
            Log.w(TAG, "Discord presence ownership IPC failed", error);
            return null;
        }
    }

    static final class Claim {
        final boolean available;
        final boolean allowed;
        final boolean retry;
        final long generation;

        Claim(boolean available, boolean allowed, boolean retry, long generation) {
            this.available = available;
            this.allowed = allowed;
            this.retry = retry;
            this.generation = generation;
        }

        static Claim unavailable() {
            return new Claim(false, false, false, 0L);
        }
    }

    static final class Release {
        final boolean available;
        final boolean released;

        Release(boolean available, boolean released) {
            this.available = available;
            this.released = released;
        }

        static Release unavailable() {
            return new Release(false, false);
        }
    }
}
