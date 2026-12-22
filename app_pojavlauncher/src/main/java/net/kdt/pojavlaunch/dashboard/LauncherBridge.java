package net.kdt.pojavlaunch.dashboard;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Environment;
import android.util.Base64;
import android.util.Log;
import android.webkit.JavascriptInterface;

import androidx.core.content.FileProvider;
import androidx.fragment.app.FragmentActivity;

import com.kdt.mcgui.ProgressLayout;

import net.kdt.pojavlaunch.CustomControlsActivity;
import net.kdt.pojavlaunch.LauncherActivity;
import net.kdt.pojavlaunch.PojavProfile;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.extra.ExtraConstants;
import net.kdt.pojavlaunch.extra.ExtraCore;
import net.kdt.pojavlaunch.fragments.LocalLoginFragment;
import net.kdt.pojavlaunch.fragments.ModsFragment;
import net.kdt.pojavlaunch.fragments.ProfileEditorFragment;
import net.kdt.pojavlaunch.fragments.ProfileTypeSelectFragment;
import net.kdt.pojavlaunch.fragments.SelectAuthFragment;
import net.kdt.pojavlaunch.prefs.LauncherPreferences;
import net.kdt.pojavlaunch.prefs.screens.LauncherPreferenceFragment;
import net.kdt.pojavlaunch.progresskeeper.ProgressKeeper;
import net.kdt.pojavlaunch.value.MinecraftAccount;
import net.kdt.pojavlaunch.value.launcherprofiles.LauncherProfiles;
import net.kdt.pojavlaunch.value.launcherprofiles.MinecraftProfile;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Token-free JavaScript boundary for the packaged RW dashboard.
 *
 * <p>Only summaries and files below known launcher directories cross this boundary. In
 * particular, account credentials and profile authentication data are never serialized.</p>
 */
public final class LauncherBridge {
    private static final String TAG = "LauncherBridge";
    private static final int MAX_IMAGE_BYTES = 4 * 1024 * 1024;

    private final Activity activity;
    private volatile MediaPlayer musicPlayer;
    private volatile String musicId;
    private volatile boolean musicCompleted;
    private volatile int musicVolume = 70;

    public LauncherBridge(Activity activity) {
        this.activity = activity;
    }

    // ---------------------------------------------------------------------
    // Accounts and profiles
    // ---------------------------------------------------------------------

    @JavascriptInterface
    public String getAccounts() {
        JSONArray result = new JSONArray();
        File directory = accountDirectory();
        File[] files = directory == null ? null : directory.listFiles((dir, name) -> name.endsWith(".json"));
        if (files == null) return result.toString();
        Arrays.sort(files, nameComparator());
        String selected = PojavProfile.getCurrentProfileName(activity);
        for (File file : files) {
            String id = file.getName().substring(0, file.getName().length() - ".json".length());
            MinecraftAccount account = MinecraftAccount.load(id);
            if (account == null) continue;
            try {
                JSONObject item = new JSONObject();
                item.put("id", id);
                item.put("name", value(account.username));
                item.put("username", value(account.username));
                item.put("uuid", value(account.profileId));
                item.put("type", account.isMicrosoft ? "Microsoft" : account.isDemo() ? "Demo" : "Local");
                item.put("selected", id.equals(selected));
                item.put("online", account.isMicrosoft && account.expiresAt > System.currentTimeMillis());
                item.put("session", sessionText(account));
                item.put("skinUrl", account.isMicrosoft && !value(account.profileId).isEmpty()
                        ? "https://mc-heads.net/head/" + Uri.encode(account.profileId) + "/100" : "");
                // Deliberately do not serialize accessToken, clientToken, msaRefreshToken,
                // xuid, expiresAt or skinFaceBase64.
                result.put(item);
            } catch (JSONException error) {
                Log.w(TAG, "Could not serialize account", error);
            }
        }
        return result.toString();
    }

    @JavascriptInterface
    public String switchAccount(String id) {
        File file = accountFile(id);
        if (file == null || !file.isFile() || MinecraftAccount.load(id) == null) {
            return error("Account not found");
        }
        PojavProfile.setCurrentProfile(activity, id);
        reloadNativeAccounts(id);
        return "ok";
    }

    @JavascriptInterface
    public String refreshAccount(String id) {
        MinecraftAccount account = loadAccount(id);
        if (account == null) return error("Account not found");
        if (!account.isMicrosoft) return error("This account does not use Microsoft refresh");
        if (value(account.msaRefreshToken).isEmpty() || "0".equals(account.msaRefreshToken)) {
            return error("No Microsoft refresh session is saved");
        }
        new MicrosoftBackgroundLoginRunner(account).start();
        return "started";
    }

    @JavascriptInterface
    public String clearSession(String id) {
        File file = accountFile(id);
        MinecraftAccount account = loadAccount(id);
        if (file == null || account == null) return error("Account not found");
        account.accessToken = "0";
        account.clientToken = "0";
        account.msaRefreshToken = "0";
        account.expiresAt = 0;
        try {
            // Preserve the account's existing file name even if its display name changed.
            account.save(file.getAbsolutePath());
            reloadNativeAccounts(id);
            return "ok";
        } catch (IOException error) {
            return error("Could not clear the saved session");
        }
    }

    @JavascriptInterface
    public String removeAccount(String id) {
        File file = accountFile(id);
        if (file == null || !file.isFile()) return error("Account not found");
        if (!file.delete()) return error("Could not remove the account file");
        String selected = PojavProfile.getCurrentProfileName(activity);
        if (id.equals(selected)) {
            File[] remaining = accountDirectory() == null ? null : accountDirectory().listFiles(
                    (dir, name) -> name.endsWith(".json"));
            if (remaining != null && remaining.length > 0) {
                Arrays.sort(remaining, nameComparator());
                String next = remaining[0].getName();
                next = next.substring(0, next.length() - ".json".length());
                PojavProfile.setCurrentProfile(activity, next);
                reloadNativeAccounts(next);
            } else {
                PojavProfile.setCurrentProfile(activity, null);
                reloadNativeAccounts(null);
            }
        } else {
            reloadNativeAccounts(selected);
        }
        return "ok";
    }

    @JavascriptInterface
    public String getProfiles() {
        JSONObject result = new JSONObject();
        try {
            LauncherProfiles.load();
            String current = preferences().getString(LauncherPreferences.PREF_KEY_CURRENT_PROFILE, "");
            JSONArray profiles = new JSONArray();
            List<Map.Entry<String, MinecraftProfile>> entries = new ArrayList<>(
                    LauncherProfiles.mainProfileJson.profiles.entrySet());
            Collections.sort(entries, (first, second) -> {
                String firstName = first.getValue() == null ? "" : value(first.getValue().name);
                String secondName = second.getValue() == null ? "" : value(second.getValue().name);
                return firstName.compareToIgnoreCase(secondName);
            });
            for (Map.Entry<String, MinecraftProfile> entry : entries) {
                MinecraftProfile profile = entry.getValue();
                if (profile == null) continue;
                JSONObject item = new JSONObject();
                item.put("id", entry.getKey());
                item.put("name", value(profile.name));
                item.put("version", value(profile.lastVersionId));
                item.put("selected", entry.getKey().equals(current));
                item.put("gameDir", value(profile.gameDir));
                item.put("runtime", value(profile.javaDir));
                item.put("renderer", value(profile.pojavRendererName));
                item.put("controlFile", value(profile.controlFile));
                profiles.put(item);
            }
            result.put("current", current);
            result.put("profiles", profiles);
        } catch (RuntimeException | JSONException error) {
            Log.w(TAG, "Could not read launcher profiles", error);
        }
        return result.toString();
    }

    @JavascriptInterface
    public String selectProfile(String profileId) {
        if (!selectProfileInternal(profileId)) return error("Profile not found");
        runOnUiThread(() -> ExtraCore.setValue(ExtraConstants.REFRESH_VERSION_SPINNER, profileId));
        return "ok";
    }

    @JavascriptInterface
    public String launch() {
        runOnUiThread(() -> ExtraCore.setValue(ExtraConstants.LAUNCH_GAME, true));
        return "ok";
    }

    @JavascriptInterface
    public String launchProfile(String profileId) {
        if (!selectProfileInternal(profileId)) return error("Profile not found");
        runOnUiThread(() -> {
            ExtraCore.setValue(ExtraConstants.REFRESH_VERSION_SPINNER, profileId);
            ExtraCore.setValue(ExtraConstants.LAUNCH_GAME, true);
        });
        return "ok";
    }

    @JavascriptInterface
    public String editProfile(String profileId) {
        if (!(activity instanceof FragmentActivity)) return error("Native launcher unavailable");
        if (!selectProfileInternal(profileId)) return error("Profile not found");
        runOnUiThread(() -> {
            ExtraCore.setValue(ExtraConstants.REFRESH_VERSION_SPINNER, profileId);
            Tools.swapFragment((FragmentActivity) activity,
                    ProfileEditorFragment.class, ProfileEditorFragment.TAG, null);
        });
        return "ok";
    }

    @JavascriptInterface
    public String deleteProfile(String profileId) {
        try {
            LauncherProfiles.load();
            if (profileId == null || !LauncherProfiles.mainProfileJson.profiles.containsKey(profileId)
                    || LauncherProfiles.mainProfileJson.profiles.size() <= 1) {
                return error("Keep at least one profile");
            }
            LauncherProfiles.mainProfileJson.profiles.remove(profileId);
            LauncherProfiles.write();
            String current = preferences().getString(LauncherPreferences.PREF_KEY_CURRENT_PROFILE, "");
            if (profileId.equals(current) && !LauncherProfiles.mainProfileJson.profiles.isEmpty()) {
                String next = LauncherProfiles.mainProfileJson.profiles.keySet().iterator().next();
                preferences().edit().putString(LauncherPreferences.PREF_KEY_CURRENT_PROFILE, next).apply();
            }
            runOnUiThread(() -> ExtraCore.setValue(ExtraConstants.REFRESH_VERSION_SPINNER,
                    ProfileEditorFragment.DELETED_PROFILE));
            return "ok";
        } catch (RuntimeException error) {
            Log.w(TAG, "Could not delete profile", error);
            return error("Could not delete profile");
        }
    }

    @JavascriptInterface
    public String getVersions() {
        JSONArray result = new JSONArray();
        File root = Tools.DIR_HOME_VERSION == null ? null : new File(Tools.DIR_HOME_VERSION);
        File[] directories = root == null ? null : root.listFiles(File::isDirectory);
        if (directories == null) return result.toString();
        Arrays.sort(directories, nameComparator());
        for (File directory : directories) {
            try {
                JSONObject item = new JSONObject();
                item.put("id", directory.getName());
                item.put("name", directory.getName());
                item.put("installed", new File(directory, directory.getName() + ".json").isFile());
                result.put(item);
            } catch (JSONException error) {
                Log.w(TAG, "Could not serialize installed version", error);
            }
        }
        return result.toString();
    }

    // ---------------------------------------------------------------------
    // Installed content and local files
    // ---------------------------------------------------------------------

    @JavascriptInterface
    public String getContent() {
        JSONArray result = new JSONArray();
        for (String type : new String[]{"mods", "packs", "shaders"}) {
            for (File file : localFiles(type)) {
                try {
                    JSONObject item = fileJson(file, type);
                    item.put("displayName", displayName(file.getName()));
                    item.put("canToggle", "mods".equals(type));
                    item.put("enabled", !file.getName().toLowerCase().endsWith(".disabled"));
                    result.put(item);
                } catch (JSONException error) {
                    Log.w(TAG, "Could not serialize content", error);
                }
            }
        }
        return result.toString();
    }

    @JavascriptInterface
    public String setContentEnabled(String id, boolean enabled) {
        File file = findFile("mods", id);
        if (file == null || !file.isFile()) return error("Mod not found");
        String name = file.getName();
        if (!enabled && name.toLowerCase().endsWith(".disabled")) return "ok";
        String targetName = enabled ? removeDisabledSuffix(name) : name + ".disabled";
        File target = new File(file.getParentFile(), targetName);
        if (target.exists() || !file.renameTo(target)) return error("Could not change mod state");
        return "ok";
    }

    @JavascriptInterface
    public String getFiles(String type) {
        JSONArray result = new JSONArray();
        for (File file : localFiles(type)) {
            try {
                JSONObject item = fileJson(file, type);
                if ("controls".equals(type)) addControlSummary(item, file);
                result.put(item);
            } catch (JSONException error) {
                Log.w(TAG, "Could not serialize local file", error);
            }
        }
        return result.toString();
    }

    @JavascriptInterface
    public String getImage(String type, String id) {
        JSONObject result = new JSONObject();
        try {
            File file = findFile(type, id);
            if ("worlds".equals(type) && file != null) file = new File(file, "icon.png");
            if (file == null || !file.isFile() || file.length() > MAX_IMAGE_BYTES) {
                result.put("mime", "");
                result.put("data", "");
                return result.toString();
            }
            String mime = Tools.getMimeType(file);
            if (mime == null || !mime.startsWith("image/")) {
                result.put("mime", "");
                result.put("data", "");
                return result.toString();
            }
            result.put("mime", mime);
            result.put("data", Base64.encodeToString(readBytes(file), Base64.NO_WRAP));
        } catch (IOException | JSONException error) {
            Log.w(TAG, "Could not read local image", error);
            try {
                result.put("mime", "");
                result.put("data", "");
            } catch (JSONException ignored) { }
        }
        return result.toString();
    }

    @JavascriptInterface
    public String getSkin(String accountId) {
        JSONObject result = new JSONObject();
        try {
            MinecraftAccount account = loadAccount(accountId);
            Bitmap bitmap = account == null ? null : account.getSkinFace();
            if (bitmap == null) {
                result.put("mime", "");
                result.put("data", "");
                return result.toString();
            }
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            bitmap.compress(Bitmap.CompressFormat.PNG, 90, output);
            result.put("mime", "image/png");
            result.put("data", Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP));
        } catch (JSONException error) {
            Log.w(TAG, "Could not serialize account skin", error);
        }
        return result.toString();
    }

    @JavascriptInterface
    public String openLocal(String type, String id) {
        File file = findFile(type, id);
        if (file == null || !file.exists()) return error("File not found");
        runOnUiThread(() -> openFile(file, false));
        return "ok";
    }

    @JavascriptInterface
    public String shareLocal(String type, String id) {
        File file = findFile(type, id);
        if (file == null || !file.isFile()) return error("File not found");
        runOnUiThread(() -> openFile(file, true));
        return "ok";
    }

    @JavascriptInterface
    public String removeContent(String type, String id) {
        return deleteLocal(type, id);
    }

    @JavascriptInterface
    public String deleteLocal(String type, String id) {
        File file = findFile(type, id);
        if (file == null || !file.exists()) return error("File not found");
        if ("worlds".equals(type)) {
            if (!deleteRecursively(file)) return error("Could not delete world");
        } else if (!file.delete()) {
            return error("Could not delete file");
        }
        return "ok";
    }

    // ---------------------------------------------------------------------
    // Native navigation and existing launcher actions
    // ---------------------------------------------------------------------

    @JavascriptInterface
    public String openNative(String destination) {
        if (destination == null || !Arrays.asList("mods", "settings", "auth", "localAuth",
                "newProfile", "controls", "importControls", "home", "worlds", "music",
                "recordings", "captures").contains(destination)) {
            return error("Unknown destination");
        }
        if (!(activity instanceof FragmentActivity)) return error("Native launcher unavailable");
        if ("importControls".equals(destination) && !(activity instanceof LauncherActivity)) {
            return error("Native control importer unavailable");
        }
        runOnUiThread(() -> {
            FragmentActivity fragmentActivity = (FragmentActivity) activity;
            switch (destination) {
                case "mods":
                    Tools.swapFragment(fragmentActivity, ModsFragment.class, ModsFragment.TAG, null);
                    break;
                case "settings":
                    Tools.swapFragment(fragmentActivity, LauncherPreferenceFragment.class,
                            LauncherActivity.SETTING_FRAGMENT_TAG, null);
                    break;
                case "auth":
                    Tools.swapFragment(fragmentActivity, SelectAuthFragment.class,
                            SelectAuthFragment.TAG, null);
                    break;
                case "localAuth":
                    Tools.swapFragment(fragmentActivity, LocalLoginFragment.class,
                            LocalLoginFragment.TAG, null);
                    break;
                case "newProfile":
                    Tools.swapFragment(fragmentActivity, ProfileTypeSelectFragment.class,
                            ProfileTypeSelectFragment.TAG, null);
                    break;
                case "controls":
                    activity.startActivity(new Intent(activity, CustomControlsActivity.class));
                    break;
                case "importControls":
                    if (activity instanceof LauncherActivity) {
                        ((LauncherActivity) activity).importControlFiles();
                    }
                    break;
                case "home":
                    Tools.backToMainMenu(fragmentActivity);
                    break;
                case "worlds":
                    openFolder(new File(currentGameDirectory(), "saves"));
                    break;
                case "music":
                    openFolder(new File(currentGameDirectory(), "music"));
                    break;
                case "recordings":
                    openFolder(new File(currentGameDirectory(), "recordings"));
                    break;
                case "captures":
                    openFolder(new File(currentGameDirectory(), "screenshots"));
                    break;
                default:
                    Log.w(TAG, "Unknown native destination: " + destination);
            }
        });
        return "ok";
    }

    @JavascriptInterface
    public String importMod() {
        if (!(activity instanceof LauncherActivity)) return error("Native launcher unavailable");
        runOnUiThread(() -> ((LauncherActivity) activity).modInstallerLauncher.launch(null));
        return "ok";
    }

    // ---------------------------------------------------------------------
    // Real settings and active download state
    // ---------------------------------------------------------------------

    @JavascriptInterface
    public String getSettings() {
        JSONObject result = new JSONObject();
        try {
            SharedPreferences preferences = preferences();
            result.put("forceEnglish", preferences.getBoolean("force_english", false));
            result.put("ram", preferences.getInt("allocation", LauncherPreferences.PREF_RAM_ALLOCATION));
            result.put("javaArgs", value(preferences.getString("javaArgs", "")));
            result.put("renderer", value(preferences.getString("renderer", "opengles2")));
            result.put("runtime", value(preferences.getString("defaultRuntime", "")));
            result.put("theme", value(preferences.getString("dashboard_theme", "csx")));
            result.put("wallpaper", value(preferences.getString("dashboard_wallpaper", "village")));
            result.put("lowEnd", preferences.getBoolean("dashboard_low_end", false));
            String current = preferences.getString(LauncherPreferences.PREF_KEY_CURRENT_PROFILE, "");
            result.put("currentProfile", current);
            LauncherProfiles.load();
            MinecraftProfile profile = LauncherProfiles.mainProfileJson.profiles.get(current);
            result.put("currentVersion", profile == null ? "" : value(profile.lastVersionId));
        } catch (RuntimeException | JSONException error) {
            Log.w(TAG, "Could not read settings", error);
        }
        return result.toString();
    }

    @JavascriptInterface
    public String setSetting(String key, String value) {
        if (key == null || value == null) return error("Invalid setting");
        SharedPreferences.Editor editor = preferences().edit();
        boolean enginePreference = false;
        switch (key) {
            case "forceEnglish":
                editor.putBoolean("force_english", Boolean.parseBoolean(value));
                enginePreference = true;
                break;
            case "ram":
                try {
                    int ram = Integer.parseInt(value);
                    if (ram < 296 || ram > 8192) return error("RAM must be between 296 and 8192 MB");
                    editor.putInt("allocation", ram);
                    enginePreference = true;
                } catch (NumberFormatException error) {
                    return error("Invalid RAM value");
                }
                break;
            case "javaArgs":
                editor.putString("javaArgs", value);
                enginePreference = true;
                break;
            case "theme":
                if (!value.matches("[a-z0-9_-]{1,32}")) return error("Invalid theme");
                editor.putString("dashboard_theme", value);
                break;
            case "wallpaper":
                if (!value.matches("village|forest|village-raid|forest-dusk|forest-night|golden-hour")) {
                    return error("Invalid wallpaper");
                }
                editor.putString("dashboard_wallpaper", value);
                break;
            case "lowEnd":
                editor.putBoolean("dashboard_low_end", Boolean.parseBoolean(value));
                break;
            default:
                return error("Setting is not exposed by the dashboard");
        }
        editor.apply();
        if (enginePreference) {
            try {
                LauncherPreferences.loadPreferences(activity);
            } catch (RuntimeException error) {
                Log.w(TAG, "Could not reload launcher preferences", error);
            }
        }
        return "ok";
    }

    @JavascriptInterface
    public String getDownloads() {
        JSONArray result = new JSONArray();
        for (ProgressKeeper.Snapshot snapshot : ProgressKeeper.getSnapshots()) {
            try {
                JSONObject item = new JSONObject();
                item.put("id", snapshot.key);
                item.put("progress", snapshot.progress);
                item.put("message", progressMessage(snapshot));
                result.put(item);
            } catch (JSONException error) {
                Log.w(TAG, "Could not serialize progress", error);
            }
        }
        return result.toString();
    }

    // ---------------------------------------------------------------------
    // Audio playback (real device files, no bundled sample music)
    // ---------------------------------------------------------------------

    @JavascriptInterface
    public String playMusic(String id) {
        File file = findFile("music", id);
        if (file == null || !file.isFile()) return error("Audio file not found");
        runOnUiThread(() -> {
            try {
                releaseMusicPlayer();
                Uri uri = FileProvider.getUriForFile(activity,
                        activity.getPackageName() + ".dashboard_files", file);
                MediaPlayer player = new MediaPlayer();
                player.setDataSource(activity, uri);
                player.setVolume(musicVolume / 100f, musicVolume / 100f);
                musicCompleted = false;
                player.setOnCompletionListener(mp -> {
                    musicCompleted = true;
                    Log.i(TAG, "Music playback completed");
                });
                player.setOnErrorListener((mp, what, extra) -> {
                    musicCompleted = true;
                    Log.w(TAG, "Music playback error: " + what + "/" + extra);
                    return true;
                });
                player.prepare();
                player.start();
                musicPlayer = player;
                musicId = id;
            } catch (Exception error) {
                Log.w(TAG, "Could not play audio file", error);
                releaseMusicPlayer();
            }
        });
        return "ok";
    }

    @JavascriptInterface
    public String pauseMusic() {
        runOnUiThread(() -> {
            try {
                if (musicPlayer != null && musicPlayer.isPlaying()) musicPlayer.pause();
            } catch (IllegalStateException error) {
                Log.w(TAG, "Could not pause music", error);
            }
        });
        return "ok";
    }

    @JavascriptInterface
    public String resumeMusic() {
        runOnUiThread(() -> {
            try {
                if (musicPlayer != null && !musicPlayer.isPlaying()) musicPlayer.start();
            } catch (IllegalStateException error) {
                Log.w(TAG, "Could not resume music", error);
            }
        });
        return "ok";
    }

    @JavascriptInterface
    public String stopMusic() {
        runOnUiThread(this::releaseMusicPlayer);
        return "ok";
    }

    @JavascriptInterface
    public String seekMusic(int positionMs) {
        runOnUiThread(() -> {
            try {
                if (musicPlayer != null) musicPlayer.seekTo(Math.max(0, positionMs));
            } catch (IllegalStateException error) {
                Log.w(TAG, "Could not seek music", error);
            }
        });
        return "ok";
    }

    @JavascriptInterface
    public String setMusicVolume(int percent) {
        musicVolume = Math.max(0, Math.min(100, percent));
        runOnUiThread(() -> {
            try {
                if (musicPlayer != null) {
                    musicPlayer.setVolume(musicVolume / 100f, musicVolume / 100f);
                }
            } catch (IllegalStateException error) {
                Log.w(TAG, "Could not set music volume", error);
            }
        });
        return "ok";
    }

    @JavascriptInterface
    public String getMusicState() {
        JSONObject result = new JSONObject();
        try {
            MediaPlayer player = musicPlayer;
            File musicFile = musicId == null ? null : findFile("music", musicId);
            result.put("id", value(musicId));
            result.put("name", musicFile == null ? "" : musicFile.getName());
            result.put("playing", player != null && player.isPlaying());
            result.put("current", player == null ? 0 : player.getCurrentPosition());
            result.put("duration", player == null ? 0 : player.getDuration());
            result.put("completed", musicCompleted);
            result.put("volume", musicVolume);
        } catch (IllegalStateException | JSONException error) {
            Log.w(TAG, "Could not read music state", error);
        }
        return result.toString();
    }

    /** Releases resources when the WebView view is destroyed. */
    public void close() {
        runOnUiThread(this::releaseMusicPlayer);
    }

    // ---------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------

    private final class MicrosoftBackgroundLoginRunner {
        private final MinecraftAccount account;

        private MicrosoftBackgroundLoginRunner(MinecraftAccount account) {
            this.account = account;
        }

        private void start() {
            new net.kdt.pojavlaunch.authenticator.microsoft.MicrosoftBackgroundLogin(
                    true, account.msaRefreshToken).performLogin(
                    step -> ProgressLayout.setProgress(ProgressLayout.AUTHENTICATE_MICROSOFT,
                            step * 20, "Refreshing Microsoft session…"),
                    done -> {
                        if (done != null) {
                            PojavProfile.setCurrentProfile(activity, done.username);
                            reloadNativeAccounts(done.username);
                        }
                    },
                    error -> Log.w(TAG, "Microsoft session refresh failed", error));
        }
    }

    private void runOnUiThread(Runnable runnable) {
        activity.runOnUiThread(runnable);
    }

    private boolean selectProfileInternal(String profileId) {
        try {
            LauncherProfiles.load();
            if (profileId == null || !LauncherProfiles.mainProfileJson.profiles.containsKey(profileId)) {
                return false;
            }
            preferences().edit().putString(LauncherPreferences.PREF_KEY_CURRENT_PROFILE, profileId).apply();
            return true;
        } catch (RuntimeException error) {
            Log.w(TAG, "Could not select profile", error);
            return false;
        }
    }

    private SharedPreferences preferences() {
        if (LauncherPreferences.DEFAULT_PREF != null) return LauncherPreferences.DEFAULT_PREF;
        return android.preference.PreferenceManager.getDefaultSharedPreferences(activity);
    }

    private File accountDirectory() {
        return Tools.DIR_ACCOUNT_NEW == null ? null : new File(Tools.DIR_ACCOUNT_NEW);
    }

    private File accountFile(String id) {
        if (!validAccountId(id)) return null;
        File directory = accountDirectory();
        if (directory == null) return null;
        try {
            File file = new File(directory, id + ".json").getCanonicalFile();
            return directory.getCanonicalFile().equals(file.getParentFile()) ? file : null;
        } catch (IOException error) {
            return null;
        }
    }

    private MinecraftAccount loadAccount(String id) {
        File file = accountFile(id);
        return file == null || !file.isFile() ? null : MinecraftAccount.load(id);
    }

    private static boolean validAccountId(String id) {
        return id != null && !id.isEmpty() && id.length() <= 128 && !id.contains("/")
                && !id.contains("\\") && !id.contains("..");
    }

    private static String sessionText(MinecraftAccount account) {
        if (account.isMicrosoft) {
            return account.expiresAt > System.currentTimeMillis()
                    ? "Saved Microsoft session" : "Microsoft refresh may be required";
        }
        return account.isDemo() ? "Demo account" : "Local account · no online session";
    }

    private void reloadNativeAccounts(String selected) {
        if (activity instanceof LauncherActivity) {
            runOnUiThread(() -> ((LauncherActivity) activity).selectDashboardAccount(selected));
        }
    }

    private File currentGameDirectory() {
        try {
            LauncherProfiles.load();
            String current = preferences().getString(LauncherPreferences.PREF_KEY_CURRENT_PROFILE, "");
            MinecraftProfile profile = LauncherProfiles.mainProfileJson.profiles.get(current);
            if (profile != null) {
                File directory = Tools.getGameDirPath(profile);
                if (directory != null) return directory;
            }
        } catch (RuntimeException error) {
            Log.w(TAG, "Could not resolve current game directory", error);
        }
        if (Tools.DIR_GAME_NEW != null) return new File(Tools.DIR_GAME_NEW);
        if (Tools.DIR_GAME_HOME == null) return Environment.getExternalStorageDirectory();
        return new File(Tools.DIR_GAME_HOME);
    }

    private List<File> localFiles(String type) {
        List<File> result = new ArrayList<>();
        if (type == null) return result;
        File gameDirectory = currentGameDirectory();
        switch (type) {
            case "worlds":
                addWorldDirectories(result, new File(gameDirectory, "saves"));
                break;
            case "music":
                addFiles(result, new File(gameDirectory, "music"), "audio");
                addFiles(result, Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "audio");
                break;
            case "recordings":
                addFiles(result, new File(gameDirectory, "recordings"), "video");
                addFiles(result, new File(gameDirectory, "videos"), "video");
                break;
            case "captures":
                addFiles(result, new File(gameDirectory, "screenshots"), "image");
                break;
            case "controls":
                String controlPath = Tools.CTRLMAP_PATH == null
                        ? new File(Tools.DIR_GAME_HOME, "controlmap").getAbsolutePath() : Tools.CTRLMAP_PATH;
                addFiles(result, new File(controlPath), "json");
                break;
            case "skins":
                addFiles(result, new File(gameDirectory, "skins"), "image");
                addFiles(result, new File(activity.getFilesDir(), "skins"), "image");
                break;
            case "mods":
            case "packs":
            case "shaders":
                addContentFiles(result, contentDirectory(gameDirectory, type));
                break;
            default:
                break;
        }
        Collections.sort(result, nameComparator());
        return result;
    }

    private static File contentDirectory(File gameDirectory, String type) {
        if ("mods".equals(type)) return new File(gameDirectory, "mods");
        if ("packs".equals(type)) return new File(gameDirectory, "resourcepacks");
        return new File(gameDirectory, "shaderpacks");
    }

    private void addWorldDirectories(List<File> result, File root) {
        File[] directories = root == null ? null : root.listFiles(File::isDirectory);
        if (directories == null) return;
        for (File directory : directories) {
            if (new File(directory, "level.dat").isFile()) result.add(directory);
        }
    }

    private void addContentFiles(List<File> result, File root) {
        File[] files = root == null ? null : root.listFiles();
        if (files == null) return;
        for (File file : files) {
            if (!file.isFile()) continue;
            String name = file.getName().toLowerCase();
            if (name.endsWith(".jar") || name.endsWith(".jar.disabled")
                    || name.endsWith(".zip") || name.endsWith(".zip.disabled")) result.add(file);
        }
    }

    private void addFiles(List<File> result, File root, String kind) {
        if (root == null) return;
        File[] files = root.listFiles();
        if (files == null) return;
        for (File file : files) {
            if (!file.isFile()) continue;
            String name = file.getName().toLowerCase();
            boolean matches;
            switch (kind) {
                case "audio":
                    matches = name.endsWith(".mp3") || name.endsWith(".ogg") || name.endsWith(".wav")
                            || name.endsWith(".m4a") || name.endsWith(".flac");
                    break;
                case "video":
                    matches = name.endsWith(".mp4") || name.endsWith(".webm") || name.endsWith(".mkv");
                    break;
                case "image":
                    matches = name.endsWith(".png") || name.endsWith(".jpg") || name.endsWith(".jpeg")
                            || name.endsWith(".webp");
                    break;
                case "json":
                    matches = name.endsWith(".json");
                    break;
                default:
                    matches = false;
            }
            if (matches) result.add(file);
        }
    }

    private File findFile(String type, String id) {
        if (id == null) return null;
        for (File file : localFiles(type)) if (fileId(file).equals(id)) return file;
        return null;
    }

    private static String fileId(File file) {
        try {
            return Base64.encodeToString(file.getCanonicalPath().getBytes(StandardCharsets.UTF_8),
                    Base64.URL_SAFE | Base64.NO_WRAP);
        } catch (IOException error) {
            return Base64.encodeToString(file.getAbsolutePath().getBytes(StandardCharsets.UTF_8),
                    Base64.URL_SAFE | Base64.NO_WRAP);
        }
    }

    private static JSONObject fileJson(File file, String type) throws JSONException {
        JSONObject item = new JSONObject();
        item.put("id", fileId(file));
        item.put("name", file.getName());
        item.put("type", type);
        item.put("size", file.isDirectory() ? directorySize(file) : file.length());
        item.put("modified", file.lastModified());
        item.put("directory", file.isDirectory());
        return item;
    }

    private static void addControlSummary(JSONObject item, File file) throws JSONException {
        try {
            JSONObject control = new JSONObject(Tools.read(file.getAbsolutePath()));
            item.put("title", control.optString("name", displayName(file.getName())));
            item.put("controlType", control.optString("type", "Custom"));
            JSONArray mappings = control.optJSONArray("mControlDataList");
            item.put("mappingCount", mappings == null ? 0 : mappings.length());
        } catch (IOException | JSONException error) {
            item.put("title", displayName(file.getName()));
            item.put("controlType", "Unreadable JSON");
            item.put("mappingCount", 0);
        }
    }

    private void openFile(File file, boolean share) {
        if (file == null || !file.exists()) return;
        if (file.isDirectory()) {
            openFolder(file);
            return;
        }
        try {
            Uri uri = FileProvider.getUriForFile(activity,
                    activity.getPackageName() + ".dashboard_files", file);
            String mimeType = Tools.getMimeType(file);
            Intent intent = new Intent(share ? Intent.ACTION_SEND : Intent.ACTION_VIEW);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            if (share) {
                intent.setType(mimeType);
                intent.putExtra(Intent.EXTRA_STREAM, uri);
                activity.startActivity(Intent.createChooser(intent, file.getName()));
            } else {
                intent.setDataAndType(uri, mimeType);
                activity.startActivity(intent);
            }
        } catch (RuntimeException error) {
            Log.w(TAG, "Could not open local file with FileProvider", error);
            try {
                Tools.openPath(activity, file, share);
            } catch (RuntimeException fallbackError) {
                Log.w(TAG, "Could not open local file with fallback", fallbackError);
            }
        }
    }

    private void openFolder(File file) {
        if (file == null || !file.exists()) {
            Log.w(TAG, "Local folder does not exist: " + file);
            return;
        }
        try {
            Tools.openPath(activity, file, false);
        } catch (RuntimeException error) {
            Log.w(TAG, "Could not open local path", error);
        }
    }

    private void releaseMusicPlayer() {
        MediaPlayer player = musicPlayer;
        musicPlayer = null;
        musicId = null;
        musicCompleted = false;
        if (player != null) {
            try {
                player.stop();
            } catch (IllegalStateException ignored) { }
            player.release();
        }
    }

    private String progressMessage(ProgressKeeper.Snapshot snapshot) {
        if (snapshot.resource > 0) {
            try {
                return snapshot.arguments.length == 0
                        ? activityString(snapshot.resource) : activityString(snapshot.resource, (Object[]) snapshot.arguments);
            } catch (RuntimeException ignored) { }
        }
        if (snapshot.arguments.length == 0) return snapshot.key;
        StringBuilder message = new StringBuilder();
        for (String argument : snapshot.arguments) {
            if (argument == null || argument.isEmpty()) continue;
            if (message.length() > 0) message.append(" · ");
            message.append(argument);
        }
        return message.length() == 0 ? snapshot.key : message.toString();
    }

    private String activityString(int resource, Object... arguments) {
        // Progress resources are application strings; the bridge only receives their
        // localized text, never a credential or arbitrary object.
        return activity.getString(resource, arguments);
    }

    private static byte[] readBytes(File file) throws IOException {
        try (FileInputStream input = new FileInputStream(file);
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            return output.toByteArray();
        }
    }

    private static long directorySize(File directory) {
        long size = 0;
        File[] files = directory.listFiles();
        if (files == null) return 0;
        for (File file : files) size += file.isDirectory() ? directorySize(file) : file.length();
        return size;
    }

    private static boolean deleteRecursively(File file) {
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) if (!deleteRecursively(child)) return false;
        }
        return file.delete();
    }

    private static String displayName(String name) {
        String result = name;
        for (String suffix : new String[]{".disabled", ".jar", ".zip"}) {
            if (result.toLowerCase().endsWith(suffix)) result = result.substring(0, result.length() - suffix.length());
        }
        return result;
    }

    private static String removeDisabledSuffix(String name) {
        return name.toLowerCase().endsWith(".disabled")
                ? name.substring(0, name.length() - ".disabled".length()) : name;
    }

    private static Comparator<File> nameComparator() {
        return (first, second) -> first.getName().compareToIgnoreCase(second.getName());
    }

    private static String value(String value) {
        return value == null ? "" : value;
    }

    private static String error(String message) {
        return "error:" + message;
    }
}
