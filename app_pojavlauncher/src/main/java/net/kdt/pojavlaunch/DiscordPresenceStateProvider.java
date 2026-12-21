package net.kdt.pojavlaunch;

import android.app.ActivityManager;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Process;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.List;

/**
 * Private, non-exported ownership store shared by the launcher and game processes.
 * It does not contact Discord and does not own a Social SDK client.
 */
public final class DiscordPresenceStateProvider extends ContentProvider {
    static final String METHOD_CLAIM = "claim";
    static final String METHOD_BEGIN_CLEAR = "begin_clear";
    static final String METHOD_RELEASE = "release";
    static final String METHOD_HEARTBEAT = "heartbeat";

    static final String KEY_ALLOWED = "allowed";
    static final String KEY_RETRY = "retry";
    static final String KEY_TOKEN = "token";
    static final String KEY_PID = "pid";
    static final String KEY_MODE = "mode";
    static final String KEY_GENERATION = "generation";

    static final String OWNER_LAUNCHER = "launcher";
    static final String OWNER_GAME = "game";

    private static final String TAG = "DiscordPresenceStore";
    private static final String STATE_FILE = "discord_presence_state.bin";
    private static final long STALE_CLAIM_MS = 30_000L;
    private static final long CLEAR_TIMEOUT_MS = 5_000L;

    private State state = new State();

    @Override
    public boolean onCreate() {
        loadState();
        return true;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        if (getContext() == null) return null;
        synchronized (this) {
            if (METHOD_CLAIM.equals(method)) return claim(arg, extras);
            if (METHOD_BEGIN_CLEAR.equals(method)) return beginClear(extras);
            if (METHOD_RELEASE.equals(method)) return release(extras);
            if (METHOD_HEARTBEAT.equals(method)) return heartbeat(extras);
            return null;
        }
    }

    private Bundle claim(String owner, Bundle extras) {
        String token = stringExtra(extras, KEY_TOKEN);
        int pid = extras == null ? 0 : extras.getInt(KEY_PID, 0);
        String mode = stringExtra(extras, KEY_MODE);
        if (!OWNER_LAUNCHER.equals(owner) && !OWNER_GAME.equals(owner)
                || token.isEmpty() || pid <= 0) {
            return result(false, false);
        }

        final long now = System.currentTimeMillis();
        final boolean sameToken = state.token.equals(token);
        if (state.clearing && !sameToken && now - state.updatedAt > CLEAR_TIMEOUT_MS) {
            // A crashed clearing process must not block the lease forever.
            state.clearing = false;
        }
        if (state.clearing && !sameToken && isProcessAlive(state.pid, state.updatedAt)) {
            // A clear is draining in the old owner. Do not let a new update race its clear.
            return result(false, true);
        }
        if (state.clearing && !sameToken) state.clearing = false;

        if (OWNER_LAUNCHER.equals(owner)) {
            if (OWNER_GAME.equals(state.owner) && isProcessAlive(state.pid, state.updatedAt)) {
                return result(false, false);
            }
            // A different live launcher must not keep publishing over the current lease.
            if (OWNER_LAUNCHER.equals(state.owner) && !sameToken
                    && isProcessAlive(state.pid, state.updatedAt)) {
                return result(false, false);
            }
        }

        if (!sameToken || !state.owner.equals(owner)) {
            state.owner = owner;
            state.token = token;
            state.pid = pid;
            state.mode = mode;
            state.generation++;
        } else {
            state.pid = pid;
            state.mode = mode;
        }
        state.clearing = false;
        state.updatedAt = now;
        saveState();
        return result(true, false);
    }

    private Bundle beginClear(Bundle extras) {
        String token = stringExtra(extras, KEY_TOKEN);
        if (token.isEmpty() || !token.equals(state.token) || state.owner.isEmpty()) {
            return result(false, false);
        }
        // Keep the lease while the native clear drains. Other processes receive retry=true.
        state.clearing = true;
        state.updatedAt = System.currentTimeMillis();
        saveState();
        return result(true, false);
    }

    private Bundle release(Bundle extras) {
        String token = stringExtra(extras, KEY_TOKEN);
        if (token.isEmpty() || !token.equals(state.token)) return result(false, false);
        state.owner = "";
        state.token = "";
        state.mode = "";
        state.pid = 0;
        state.clearing = false;
        state.updatedAt = System.currentTimeMillis();
        state.generation++;
        saveState();
        return result(true, false);
    }

    private Bundle heartbeat(Bundle extras) {
        String token = stringExtra(extras, KEY_TOKEN);
        if (token.isEmpty() || !token.equals(state.token) || state.clearing) {
            return result(false, false);
        }
        state.updatedAt = System.currentTimeMillis();
        saveState();
        return result(true, false);
    }

    private Bundle result(boolean allowed, boolean retry) {
        Bundle result = new Bundle();
        result.putBoolean(KEY_ALLOWED, allowed);
        result.putBoolean(KEY_RETRY, retry);
        result.putString(KEY_TOKEN, state.token);
        result.putLong(KEY_GENERATION, state.generation);
        return result;
    }

    private static String stringExtra(Bundle extras, String key) {
        if (extras == null) return "";
        String value = extras.getString(key);
        return value == null ? "" : value;
    }

    private boolean isProcessAlive(int pid, long updatedAt) {
        if (pid <= 0) return false;
        if (pid == Process.myPid()) return true;
        String packageName = getContext().getPackageName();
        ActivityManager manager = (ActivityManager) getContext().getSystemService(Context.ACTIVITY_SERVICE);
        if (manager != null) {
            try {
                List<ActivityManager.RunningAppProcessInfo> processes = manager.getRunningAppProcesses();
                if (processes != null) {
                    for (ActivityManager.RunningAppProcessInfo info : processes) {
                        if (info.pid == pid && info.processName != null
                                && info.processName.startsWith(packageName)) return true;
                    }
                }
            } catch (RuntimeException ignored) {
                // Some devices restrict process inspection; /proc and the lease age are fallbacks.
            }
        }
        try {
            File commandFile = new File("/proc/" + pid + "/cmdline");
            if (commandFile.isFile()) {
                String command = readCommandLine(commandFile);
                // A readable, non-empty cmdline also protects against a reused PID belonging to
                // another app. Empty cmdlines are hidden on some devices; use the lease fallback.
                if (!command.isEmpty()) return command.contains(packageName);
            }
        } catch (IOException | RuntimeException ignored) {
            // Fall through to the short lease-age fallback.
        }
        long leaseAge = System.currentTimeMillis() - updatedAt;
        return leaseAge >= 0 && leaseAge < STALE_CLAIM_MS;
    }

    private static String readCommandLine(File file) throws IOException {
        try (FileInputStream input = new FileInputStream(file);
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[512];
            int count;
            int total = 0;
            while (total < 4096 && (count = input.read(buffer, 0,
                    Math.min(buffer.length, 4096 - total))) != -1) {
                output.write(buffer, 0, count);
                total += count;
            }
            return new String(output.toByteArray(), "UTF-8").replace('\0', ' ');
        }
    }

    private File stateFile() {
        return new File(getContext().getFilesDir(), STATE_FILE);
    }

    private void loadState() {
        File file = stateFile();
        if (!file.isFile()) return;
        try (DataInputStream input = new DataInputStream(new FileInputStream(file))) {
            State loaded = new State();
            loaded.owner = input.readUTF();
            loaded.token = input.readUTF();
            loaded.mode = input.readUTF();
            loaded.pid = input.readInt();
            loaded.generation = input.readLong();
            loaded.updatedAt = input.readLong();
            loaded.clearing = input.readBoolean();
            if (OWNER_LAUNCHER.equals(loaded.owner) || OWNER_GAME.equals(loaded.owner)
                    || loaded.owner.isEmpty()) state = loaded;
        } catch (IOException | RuntimeException error) {
            Log.w(TAG, "Could not restore the Discord presence lease", error);
            state = new State();
        }
    }

    private void saveState() {
        File destination = stateFile();
        File temporary = new File(destination.getPath() + ".tmp");
        try (FileOutputStream output = new FileOutputStream(temporary);
             DataOutputStream data = new DataOutputStream(output)) {
            data.writeUTF(state.owner);
            data.writeUTF(state.token);
            data.writeUTF(state.mode);
            data.writeInt(state.pid);
            data.writeLong(state.generation);
            data.writeLong(state.updatedAt);
            data.writeBoolean(state.clearing);
            data.flush();
            output.getFD().sync();
        } catch (IOException | RuntimeException error) {
            Log.w(TAG, "Could not save the Discord presence lease", error);
            return;
        }
        try {
            if (!temporary.renameTo(destination)) {
                Log.w(TAG, "Could not replace the Discord presence lease file");
            }
        } catch (RuntimeException error) {
            Log.w(TAG, "Could not replace the Discord presence lease file", error);
        }
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection,
                                  String[] selectionArgs, String sortOrder) { return null; }
    @Override public String getType(Uri uri) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String selection, String[] selectionArgs) { return 0; }
    @Override public int update(Uri uri, ContentValues values, String selection,
                                String[] selectionArgs) { return 0; }

    private static final class State {
        String owner = "";
        String token = "";
        String mode = "";
        int pid;
        long generation;
        long updatedAt;
        boolean clearing;
    }
}
