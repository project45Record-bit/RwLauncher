package net.kdt.pojavlaunch.dashboard;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Environment;
import android.util.Log;
import android.webkit.JavascriptInterface;

import androidx.core.content.FileProvider;
import androidx.fragment.app.FragmentActivity;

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
import net.kdt.pojavlaunch.value.MinecraftAccount;
import net.kdt.pojavlaunch.value.launcherprofiles.LauncherProfiles;
import net.kdt.pojavlaunch.value.launcherprofiles.MinecraftProfile;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Small, token-free bridge between the packaged dashboard and the existing launcher.
 * Only local files below known launcher directories are exposed to JavaScript.
 */
public final class LauncherBridge {
    private static final String TAG = "LauncherBridge";

    private final Activity activity;

    public LauncherBridge(Activity activity) {
        this.activity = activity;
    }

    @JavascriptInterface
    public String getAccounts() {
        JSONArray result = new JSONArray();
        File directory = new File(Tools.DIR_ACCOUNT_NEW);
        File[] files = directory.listFiles((dir, name) -> name.endsWith(".json"));
        if (files == null) return result.toString();
        Arrays.sort(files, new Comparator<File>() {
            @Override
            public int compare(File first, File second) {
                return first.getName().compareToIgnoreCase(second.getName());
            }
        });
        String selected = PojavProfile.getCurrentProfileName(activity);
        for (File file : files) {
            String name = file.getName();
            name = name.substring(0, name.length() - ".json".length());
            MinecraftAccount account = MinecraftAccount.load(name);
            if (account == null) continue;
            try {
                JSONObject item = new JSONObject();
                item.put("name", value(account.username));
                item.put("uuid", value(account.profileId));
                item.put("type", account.isMicrosoft() ? "Microsoft" : account.isDemo() ? "Demo" : "Local");
                item.put("version", value(account.selectedVersion));
                item.put("selected", name.equals(selected));
                // Never serialize accessToken, clientToken, msaRefreshToken or skinFaceBase64.
                item.put("skinUrl", account.isLocal() || account.isDemo() ? ""
                        : "https://mc-heads.net/head/" + account.profileId + "/100");
                result.put(item);
            } catch (JSONException error) {
                Log.w(TAG, "Could not serialize account", error);
            }
        }
        return result.toString();
    }

    @JavascriptInterface
    public String getProfiles() {
        JSONObject result = new JSONObject();
        try {
            LauncherProfiles.load();
            String current = LauncherPreferences.DEFAULT_PREF.getString(
                    LauncherPreferences.PREF_KEY_CURRENT_PROFILE, "");
            JSONArray profiles = new JSONArray();
            for (Map.Entry<String, MinecraftProfile> entry
                    : LauncherProfiles.mainProfileJson.profiles.entrySet()) {
                MinecraftProfile profile = entry.getValue();
                if (profile == null) continue;
                JSONObject item = new JSONObject();
                item.put("id", entry.getKey());
                item.put("name", value(profile.name));
                item.put("version", value(profile.lastVersionId));
                item.put("selected", entry.getKey().equals(current));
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
    public String getFiles(String type) {
        JSONArray result = new JSONArray();
        for (File file : localFiles(type)) {
            try {
                JSONObject item = new JSONObject();
                item.put("name", file.getName());
                item.put("size", file.isDirectory() ? directorySize(file) : file.length());
                item.put("modified", file.lastModified());
                item.put("directory", file.isDirectory());
                result.put(item);
            } catch (JSONException error) {
                Log.w(TAG, "Could not serialize local file", error);
            }
        }
        return result.toString();
    }

    @JavascriptInterface
    public String launch() {
        runOnUiThread(() -> ExtraCore.setValue(ExtraConstants.LAUNCH_GAME, true));
        return "ok";
    }

    @JavascriptInterface
    public String launchProfile(String profileId) {
        runOnUiThread(() -> {
            if (!selectProfile(profileId)) return;
            ExtraCore.setValue(ExtraConstants.LAUNCH_GAME, true);
        });
        return "ok";
    }

    @JavascriptInterface
    public String editProfile(String profileId) {
        runOnUiThread(() -> {
            if (!selectProfile(profileId) || !(activity instanceof FragmentActivity)) return;
            Tools.swapFragment((FragmentActivity) activity, ProfileEditorFragment.class,
                    ProfileEditorFragment.TAG, null);
        });
        return "ok";
    }

    @JavascriptInterface
    public String openNative(String destination) {
        runOnUiThread(() -> {
            if (!(activity instanceof FragmentActivity)) return;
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
                    activity.startActivity(new android.content.Intent(activity, CustomControlsActivity.class));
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
        runOnUiThread(() -> {
            if (activity instanceof LauncherActivity) {
                ((LauncherActivity) activity).modInstallerLauncher.launch(null);
            }
        });
        return "ok";
    }

    @JavascriptInterface
    public String openLocal(String type, int index) {
        runOnUiThread(() -> {
            List<File> files = localFiles(type);
            if (index < 0 || index >= files.size()) return;
            openFile(files.get(index), false);
        });
        return "ok";
    }

    @JavascriptInterface
    public String shareLocal(String type, int index) {
        runOnUiThread(() -> {
            List<File> files = localFiles(type);
            if (index < 0 || index >= files.size() || files.get(index).isDirectory()) return;
            openFile(files.get(index), true);
        });
        return "ok";
    }

    private void runOnUiThread(Runnable runnable) {
        activity.runOnUiThread(runnable);
    }

    private boolean selectProfile(String profileId) {
        try {
            LauncherProfiles.load();
            if (profileId == null || !LauncherProfiles.mainProfileJson.profiles.containsKey(profileId)) {
                return false;
            }
            LauncherPreferences.DEFAULT_PREF.edit()
                    .putString(LauncherPreferences.PREF_KEY_CURRENT_PROFILE, profileId)
                    .apply();
            ExtraCore.setValue(ExtraConstants.REFRESH_VERSION_SPINNER, profileId);
            return true;
        } catch (RuntimeException error) {
            Log.w(TAG, "Could not select profile", error);
            return false;
        }
    }

    private File currentGameDirectory() {
        try {
            LauncherProfiles.load();
            String current = LauncherPreferences.DEFAULT_PREF.getString(
                    LauncherPreferences.PREF_KEY_CURRENT_PROFILE, "");
            MinecraftProfile profile = LauncherProfiles.mainProfileJson.profiles.get(current);
            if (profile != null) return Tools.getGameDirPath(profile);
        } catch (RuntimeException error) {
            Log.w(TAG, "Could not resolve current game directory", error);
        }
        return new File(Tools.DIR_GAME_NEW);
    }

    private List<File> localFiles(String type) {
        List<File> result = new ArrayList<>();
        File gameDirectory = currentGameDirectory();
        if ("worlds".equals(type)) {
            addWorldDirectories(result, new File(gameDirectory, "saves"));
        } else if ("music".equals(type)) {
            addFiles(result, new File(gameDirectory, "music"), "audio");
            addFiles(result, Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "audio");
        } else if ("recordings".equals(type)) {
            addFiles(result, new File(gameDirectory, "recordings"), "video");
            addFiles(result, new File(gameDirectory, "videos"), "video");
        } else if ("captures".equals(type)) {
            addFiles(result, new File(gameDirectory, "screenshots"), "image");
        } else if ("controls".equals(type)) {
            String controlPath = Tools.CTRLMAP_PATH == null
                    ? new File(Tools.DIR_GAME_HOME, "controlmap").getAbsolutePath() : Tools.CTRLMAP_PATH;
            addFiles(result, new File(controlPath), "json");
        } else if ("mods".equals(type)) {
            addFiles(result, new File(gameDirectory, "mods"), "mod");
        }
        Collections.sort(result, new Comparator<File>() {
            @Override
            public int compare(File first, File second) {
                return first.getName().compareToIgnoreCase(second.getName());
            }
        });
        return result;
    }

    private void addWorldDirectories(List<File> result, File root) {
        File[] directories = root.listFiles(File::isDirectory);
        if (directories == null) return;
        for (File directory : directories) {
            if (new File(directory, "level.dat").isFile()) result.add(directory);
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
                case "mod":
                    matches = name.endsWith(".jar") || name.endsWith(".jar.disabled");
                    break;
                default:
                    matches = false;
            }
            if (matches) result.add(file);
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
            intent.setType(mimeType);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            if (share) {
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
        if (file == null || !file.exists()) return;
        try {
            Tools.openPath(activity, file, false);
        } catch (RuntimeException error) {
            Log.w(TAG, "Could not open local path", error);
        }
    }

    private static long directorySize(File directory) {
        long size = 0;
        File[] files = directory.listFiles();
        if (files == null) return 0;
        for (File file : files) size += file.isDirectory() ? directorySize(file) : file.length();
        return size;
    }

    private static String value(String value) {
        return value == null ? "" : value;
    }
}
