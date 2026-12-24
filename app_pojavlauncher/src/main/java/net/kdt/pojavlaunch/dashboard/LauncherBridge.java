package net.kdt.pojavlaunch.dashboard;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.util.Base64;
import android.util.Log;
import android.webkit.JavascriptInterface;

import androidx.core.content.FileProvider;
import androidx.fragment.app.FragmentActivity;

import com.kdt.mcgui.ProgressLayout;

import net.kdt.pojavlaunch.Architecture;
import net.kdt.pojavlaunch.CustomControlsActivity;
import net.kdt.pojavlaunch.DiscordRpcManager;
import net.kdt.pojavlaunch.LauncherActivity;
import net.kdt.pojavlaunch.PojavApplication;
import net.kdt.pojavlaunch.PojavProfile;
import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.extra.ExtraConstants;
import net.kdt.pojavlaunch.extra.ExtraCore;
import net.kdt.pojavlaunch.fragments.BTAInstallFragment;
import net.kdt.pojavlaunch.fragments.FabricInstallFragment;
import net.kdt.pojavlaunch.fragments.ForgeInstallFragment;
import net.kdt.pojavlaunch.fragments.GamepadMapperFragment;
import net.kdt.pojavlaunch.fragments.LocalLoginFragment;
import net.kdt.pojavlaunch.fragments.MicrosoftLoginFragment;
import net.kdt.pojavlaunch.fragments.OptiFineInstallFragment;
import net.kdt.pojavlaunch.fragments.ProfileEditorFragment;
import net.kdt.pojavlaunch.fragments.ProfileTypeSelectFragment;
import net.kdt.pojavlaunch.fragments.QuiltInstallFragment;
import net.kdt.pojavlaunch.fragments.SearchModFragment;
import net.kdt.pojavlaunch.modloaders.modpacks.api.CurseForgeModsApi;
import net.kdt.pojavlaunch.modloaders.modpacks.api.CurseForgeModsApi.CurseForgeFile;
import net.kdt.pojavlaunch.modloaders.modpacks.api.CurseForgeModsApi.CurseForgeMod;
import net.kdt.pojavlaunch.modloaders.modpacks.api.CurseForgeModsApi.CurseForgeInstalledMod;
import net.kdt.pojavlaunch.modloaders.modpacks.api.ModrinthModsApi;
import net.kdt.pojavlaunch.modloaders.modpacks.api.ModrinthModsApi.InstalledMod;
import net.kdt.pojavlaunch.modloaders.modpacks.api.ModrinthModsApi.ModrinthMod;
import net.kdt.pojavlaunch.modloaders.modpacks.api.ModrinthModsApi.ModrinthVersion;
import net.kdt.pojavlaunch.modloaders.modpacks.api.ModrinthModsApi.ProfileInfo;
import net.kdt.pojavlaunch.modloaders.modpacks.api.ModrinthModsApi.SearchPage;
import net.kdt.pojavlaunch.discord.DiscordRpcClient;
import net.kdt.pojavlaunch.multirt.MultiRTUtils;
import net.kdt.pojavlaunch.prefs.LauncherPreferences;
import net.kdt.pojavlaunch.utils.GLInfoUtils;
import net.kdt.pojavlaunch.prefs.screens.LauncherPreferenceFragment;
import net.kdt.pojavlaunch.progresskeeper.ProgressKeeper;
import net.kdt.pojavlaunch.utils.SkinImportUtils;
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

    private final ModrinthModsApi modrinthModsApi = new ModrinthModsApi();
    private final CurseForgeModsApi curseforgeModsApi;
    private final Object modRequestLock = new Object();
    private final Object modOperationLock = new Object();
    private int modSearchGeneration;
    private int modVersionsGeneration;
    private volatile int modOperationGeneration;
    private volatile String modSearchResult = "{\"items\":[],\"total\":0,\"offset\":0}";
    private volatile String modSearchSource = "modrinth";
    private volatile boolean modSearchLoading;
    private volatile String modSearchError = "";
    private volatile String modVersionsResult = "{\"items\":[]}";
    private volatile String modVersionsSource = "modrinth";
    private volatile boolean modVersionsLoading;
    private volatile String modVersionsError = "";
    private volatile String modOperationSource = "modrinth";
    private volatile boolean modOperationRunning;
    private volatile int modOperationProgress = -1;
    private volatile String modOperationMessage = "";
    private volatile String modOperationError = "";
    private volatile boolean modOperationSucceeded;

    public LauncherBridge(Activity activity) {
        this.activity = activity;
        this.curseforgeModsApi = new CurseForgeModsApi(activity.getString(R.string.curseforge_api_key));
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
                item.put("skinUrl", account.isMicrosoft && hasAccountSkinUuid(account)
                        ? "https://mc-heads.net/head/" + Uri.encode(account.profileId) + "/100" : "");
                // The home viewer needs the full 64x64/64x32 texture, not the head avatar.
                item.put("skinTextureUrl", account.isMicrosoft && hasAccountSkinUuid(account)
                        ? "https://mc-heads.net/skin/" + Uri.encode(account.profileId) : "");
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
    public String importSkin(String name, String encodedPng) {
        if (name == null || encodedPng == null || encodedPng.length() > MAX_IMAGE_BYTES * 4 / 3 + 16) {
            return error("Invalid skin image");
        }
        final byte[] bytes;
        try {
            bytes = Base64.decode(encodedPng, Base64.DEFAULT);
        } catch (IllegalArgumentException error) {
            return error("Choose a valid PNG image");
        }
        if (bytes.length > MAX_IMAGE_BYTES || !SkinImportUtils.isPng(bytes)) {
            return error("Choose a valid PNG image smaller than 4 MB");
        }
        try {
            SkinImportUtils.savePng(activity, name, bytes, currentGameDirectory());
            return "ok";
        } catch (IOException | RuntimeException error) {
            Log.w(TAG, "Could not import skin", error);
            return error("Could not save skin");
        }
    }

    @JavascriptInterface
    public String localLogin(String username, String skinId) {
        if (username == null || !username.matches("[a-zA-Z0-9_]{3,16}")
                || Tools.DIR_ACCOUNT_NEW == null) {
            return error("Use 3–16 letters, numbers or underscores");
        }
        File existing = new File(Tools.DIR_ACCOUNT_NEW, username + ".json");
        if (existing.exists()) return error("Account already exists");
        byte[] skin = null;
        if (skinId != null && !skinId.isEmpty()) {
            File skinFile = findFile("skins", skinId);
            if (skinFile == null || !skinFile.isFile() || skinFile.length() > MAX_IMAGE_BYTES) {
                return error("Skin not found");
            }
            try {
                skin = readBytes(skinFile);
            } catch (IOException error) {
                return error("Could not read skin");
            }
            if (!SkinImportUtils.isPng(skin)) return error("Choose a valid PNG image");
        }
        MinecraftAccount account = new MinecraftAccount();
        account.username = username;
        if (skin != null) account.skinFaceBase64 = SkinImportUtils.encode(skin);
        try {
            // This is the same local MinecraftAccount persistence used by the native
            // login event; no browser-side or mocked account is created.
            account.save();
        } catch (IOException | RuntimeException error) {
            Log.w(TAG, "Could not create local account", error);
            return error("Could not create local account");
        }
        reloadNativeAccounts(username);
        return "ok";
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
            result.put("mime", "image/png");
            result.put("data", encodeBitmap(bitmap));

            // Local login stores the imported PNG as skinFaceBase64. Keep that
            // full atlas in data for the 3D viewer, but also expose its real
            // front head for account avatars instead of showing the whole atlas
            // (or the launcher logo) in a small circular avatar.
            Bitmap avatar = accountAvatarBitmap(account, bitmap);
            if (avatar != null && avatar != bitmap) {
                result.put("avatarMime", "image/png");
                result.put("avatar", encodeBitmap(avatar));
                avatar.recycle();
            }
        } catch (JSONException error) {
            Log.w(TAG, "Could not serialize account skin", error);
        }
        return result.toString();
    }

    private static Bitmap accountAvatarBitmap(MinecraftAccount account, Bitmap bitmap) {
        if (account == null || account.isMicrosoft || value(account.skinFaceBase64).isEmpty()) return bitmap;
        int width = bitmap.getWidth();
        int height = bitmap.getHeight();
        if (width < 64 || width % 64 != 0 || (height != width / 2 && height != width)) return bitmap;
        int scale = width / 64;
        try {
            // Standard Minecraft skin front face: (8, 8), 8x8 in 64px space.
            return Bitmap.createBitmap(bitmap, 8 * scale, 8 * scale, 8 * scale, 8 * scale);
        } catch (RuntimeException error) {
            return bitmap;
        }
    }

    private static String encodeBitmap(Bitmap bitmap) {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.PNG, 90, output);
        return Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP);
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
        if (destination == null || !Arrays.asList("settings", "auth", "localAuth",
                "newProfile", "profileVanilla", "profileOptifine", "profileFabric", "profileQuilt",
                "profileForge", "profileModpack", "profileBta", "controls", "importControls",
                "gamepadMapper", "wipeController", "notifications", "home", "worlds", "music",
                "recordings", "captures").contains(destination)) {
            return error("Unknown destination");
        }
        if (!(activity instanceof FragmentActivity)) return error("Native launcher unavailable");
        if (("importControls".equals(destination) || "notifications".equals(destination))
                && !(activity instanceof LauncherActivity)) {
            return error("Native launcher action unavailable");
        }
        runOnUiThread(() -> {
            FragmentActivity fragmentActivity = (FragmentActivity) activity;
            switch (destination) {
                case "settings":
                    Tools.swapFragment(fragmentActivity, LauncherPreferenceFragment.class,
                            LauncherActivity.SETTING_FRAGMENT_TAG, null);
                    break;
                case "auth":
                    // Microsoft action goes straight to the existing secure native OAuth screen.
                    Tools.swapFragment(fragmentActivity, MicrosoftLoginFragment.class,
                            MicrosoftLoginFragment.TAG, null);
                    break;
                case "localAuth":
                    Tools.swapFragment(fragmentActivity, LocalLoginFragment.class,
                            LocalLoginFragment.TAG, null);
                    break;
                case "newProfile":
                    Tools.swapFragment(fragmentActivity, ProfileTypeSelectFragment.class,
                            ProfileTypeSelectFragment.TAG, null);
                    break;
                case "profileVanilla":
                    // Keep the same bundle contract as ProfileTypeSelectFragment's
                    // vanilla button so the existing editor initializes normally.
                    Tools.swapFragment(fragmentActivity, ProfileEditorFragment.class,
                            ProfileEditorFragment.TAG, new Bundle(1));
                    break;
                case "profileOptifine":
                    Tools.swapFragment(fragmentActivity, OptiFineInstallFragment.class,
                            OptiFineInstallFragment.TAG, null);
                    break;
                case "profileFabric":
                    Tools.swapFragment(fragmentActivity, FabricInstallFragment.class,
                            FabricInstallFragment.TAG, null);
                    break;
                case "profileQuilt":
                    Tools.swapFragment(fragmentActivity, QuiltInstallFragment.class,
                            QuiltInstallFragment.TAG, null);
                    break;
                case "profileForge":
                    Tools.swapFragment(fragmentActivity, ForgeInstallFragment.class,
                            ForgeInstallFragment.TAG, null);
                    break;
                case "profileModpack":
                    Tools.swapFragment(fragmentActivity, SearchModFragment.class,
                            SearchModFragment.TAG, null);
                    break;
                case "profileBta":
                    Tools.swapFragment(fragmentActivity, BTAInstallFragment.class,
                            BTAInstallFragment.TAG, null);
                    break;
                case "controls":
                    activity.startActivity(new Intent(activity, CustomControlsActivity.class));
                    break;
                case "importControls":
                    if (activity instanceof LauncherActivity) {
                        ((LauncherActivity) activity).importControlFiles();
                    }
                    break;
                case "gamepadMapper":
                    Tools.swapFragment(fragmentActivity, GamepadMapperFragment.class,
                            GamepadMapperFragment.TAG, null);
                    break;
                case "wipeController":
                    fr.spse.gamepad_remapper.Remapper.wipePreferences(activity);
                    break;
                case "notifications":
                    if (activity instanceof LauncherActivity) {
                        ((LauncherActivity) activity).askForNotificationPermission(null);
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
    // Packaged Mods page: real profile-local files and individual Modrinth/CurseForge data
    // ---------------------------------------------------------------------

    private static final class ModTarget {
        final String profileId;
        final String profileName;
        final ProfileInfo info;
        final File modsDirectory;

        ModTarget(String profileId, String profileName, ProfileInfo info, File modsDirectory) {
            this.profileId = profileId;
            this.profileName = profileName;
            this.info = info;
            this.modsDirectory = modsDirectory;
        }
    }

    private ModTarget currentModTarget() throws IOException {
        try {
            LauncherProfiles.load();
            String current = preferences().getString(LauncherPreferences.PREF_KEY_CURRENT_PROFILE, "");
            MinecraftProfile profile = LauncherProfiles.mainProfileJson.profiles.get(current);
            if (profile == null) throw new IOException("Select a launcher profile first.");
            File gameDirectory = Tools.getGameDirPath(profile);
            if (gameDirectory == null) throw new IOException("The selected profile has no game folder.");
            return new ModTarget(current, value(profile.name), ModrinthModsApi.getProfileInfo(profile),
                    new File(gameDirectory, "mods"));
        } catch (RuntimeException error) {
            throw new IOException("Could not read the selected launcher profile", error);
        }
    }

    private ModTarget requireModTarget() throws IOException {
        ModTarget target = currentModTarget();
        if (!target.info.valid) {
            throw new IOException("Select a profile with a concrete Minecraft version first.");
        }
        return target;
    }

    private static String errorMessage(Exception error) {
        String message = error.getMessage();
        return message == null || message.trim().isEmpty() ? error.getClass().getSimpleName() : message;
    }

    private static boolean validModrinthId(String id) {
        return id != null && id.matches("[A-Za-z0-9_-]{1,128}");
    }

    private static boolean validModProjectId(String source, String id) {
        if ("curseforge".equals(source)) {
            if (id == null || !id.matches("[0-9]{1,18}")) return false;
            try {
                return Long.parseLong(id) > 0;
            } catch (NumberFormatException ignored) {
                return false;
            }
        }
        return validModrinthId(id);
    }

    private static boolean validModFileName(String fileName) {
        if (fileName == null || fileName.isEmpty() || fileName.contains("/") || fileName.contains("\\")
                || fileName.contains("..") || !fileName.equals(new File(fileName).getName())) return false;
        String lower = fileName.toLowerCase(java.util.Locale.US);
        return lower.endsWith(".jar") || lower.endsWith(".jar.disabled")
                || lower.endsWith(".zip") || lower.endsWith(".zip.disabled");
    }

    private static JSONArray stringArray(String[] values) {
        JSONArray result = new JSONArray();
        if (values != null) for (String item : values) if (item != null) result.put(item);
        return result;
    }

    private static JSONObject modJson(ModrinthMod mod) throws JSONException {
        JSONObject item = new JSONObject();
        item.put("id", value(mod.id));
        item.put("slug", value(mod.slug));
        item.put("title", value(mod.title));
        item.put("description", value(mod.description));
        item.put("iconUrl", value(mod.iconUrl));
        item.put("categories", stringArray(mod.categories));
        item.put("loaders", stringArray(mod.loaders));
        item.put("gameVersions", stringArray(mod.gameVersions));
        item.put("source", "modrinth");
        return item;
    }

    private static JSONObject versionJson(ModrinthVersion version) throws JSONException {
        JSONObject item = new JSONObject();
        item.put("id", value(version.id));
        item.put("projectId", value(version.project_id));
        item.put("name", value(version.name));
        item.put("versionNumber", value(version.version_number));
        item.put("versionType", value(version.version_type));
        item.put("datePublished", value(version.date_published));
        item.put("gameVersions", stringArray(version.game_versions));
        item.put("loaders", stringArray(version.loaders));
        item.put("source", "modrinth");
        return item;
    }

    private static JSONObject installedModJson(InstalledMod mod) throws JSONException {
        JSONObject item = new JSONObject();
        item.put("fileName", value(mod.fileName));
        item.put("title", value(mod.title));
        item.put("versionName", value(mod.versionName));
        item.put("projectId", value(mod.projectId));
        item.put("versionId", value(mod.versionId));
        item.put("iconUrl", value(mod.iconUrl));
        item.put("dependency", mod.dependency);
        item.put("source", "modrinth");
        return item;
    }

    private static JSONObject curseforgeModJson(CurseForgeMod mod) throws JSONException {
        JSONObject item = new JSONObject();
        item.put("id", String.valueOf(mod.id));
        item.put("slug", value(mod.slug));
        item.put("title", value(mod.name));
        item.put("description", value(mod.summary));
        item.put("iconUrl", value(mod.iconUrl));
        item.put("categories", stringArray(mod.categoriesNames));
        item.put("loaders", stringArray(mod.loaders));
        item.put("gameVersions", stringArray(mod.gameVersions));
        item.put("source", "curseforge");
        return item;
    }

    private static JSONObject curseforgeVersionJson(CurseForgeFile file) throws JSONException {
        JSONObject item = new JSONObject();
        item.put("id", String.valueOf(file.id));
        item.put("projectId", String.valueOf(file.modId));
        item.put("name", value(file.displayName));
        item.put("versionNumber", value(file.displayName == null ? file.fileName : file.displayName));
        item.put("versionType", CurseForgeModsApi.releaseTypeName(file));
        item.put("datePublished", value(file.fileDate));
        item.put("gameVersions", stringArray(file.gameVersions));
        item.put("loaders", stringArray(CurseForgeModsApi.loadersForFile(file)));
        item.put("fileName", value(file.fileName));
        item.put("size", file.fileLength);
        item.put("source", "curseforge");
        return item;
    }

    private static JSONObject curseforgeInstalledModJson(CurseForgeInstalledMod mod) throws JSONException {
        JSONObject item = new JSONObject();
        item.put("fileName", value(mod.fileName));
        item.put("title", value(mod.title));
        item.put("versionName", value(mod.versionName));
        item.put("projectId", mod.projectId > 0 ? String.valueOf(mod.projectId) : "");
        item.put("versionId", mod.fileId > 0 ? String.valueOf(mod.fileId) : "");
        item.put("iconUrl", value(mod.iconUrl));
        item.put("dependency", mod.dependency);
        item.put("source", "curseforge");
        return item;
    }

    @JavascriptInterface
    public String getModProfile() {
        JSONObject result = new JSONObject();
        try {
            ModTarget target = currentModTarget();
            result.put("valid", target.info.valid);
            result.put("profileId", target.profileId);
            result.put("profileName", target.profileName);
            result.put("mcVersion", target.info.mcVersion);
            result.put("loader", target.info.loader);
            result.put("canInstall", target.info.valid && !target.info.loader.isEmpty());
            result.put("message", !target.info.valid
                    ? "Select a profile with a concrete Minecraft version first."
                    : target.info.loader.isEmpty()
                    ? "This profile has no mod loader. Choose a Forge, Fabric, Quilt or NeoForge profile to install mods."
                    : "Mods compatible with " + target.info.mcVersion + " / " + target.info.loader);
        } catch (Exception error) {
            try {
                result.put("valid", false);
                result.put("canInstall", false);
                result.put("message", errorMessage(error));
            } catch (JSONException ignored) { }
        }
        return result.toString();
    }

    @JavascriptInterface
    public String getModrinthInstalled() {
        try {
            ModTarget target = currentModTarget();
            JSONArray result = new JSONArray();
            for (InstalledMod mod : modrinthModsApi.listInstalled(target.modsDirectory)) {
                result.put(installedModJson(mod));
            }
            return result.toString();
        } catch (Exception error) {
            return error(errorMessage(error));
        }
    }

    @JavascriptInterface
    public String getCurseForgeInstalled() {
        try {
            ModTarget target = currentModTarget();
            JSONArray result = new JSONArray();
            for (CurseForgeInstalledMod mod : curseforgeModsApi.listInstalled(target.modsDirectory)) {
                result.put(curseforgeInstalledModJson(mod));
            }
            return result.toString();
        } catch (Exception error) {
            return error(errorMessage(error));
        }
    }

    @JavascriptInterface
    public String startModSearch(String query, String sort, int offset) {
        return startModSearchInternal("modrinth", query, sort, offset);
    }

    @JavascriptInterface
    public String startModSearchForSource(String source, String query, String sort, int offset) {
        if (!"modrinth".equals(source) && !"curseforge".equals(source)) return error("Unknown mod source");
        return startModSearchInternal(source, query, sort, offset);
    }

    private String startModSearchInternal(String source, String query, String sort, int offset) {
        final ModTarget target;
        try {
            target = requireModTarget();
        } catch (Exception error) {
            return error(errorMessage(error));
        }
        final boolean curseforge = "curseforge".equals(source);
        final String safeQuery = value(query).trim();
        final String safeSort = curseforge && "name".equals(sort) ? "name"
                : Arrays.asList("relevance", "downloads", "updated", "newest").contains(sort) ? sort : "relevance";
        final int safeOffset = Math.max(0, offset);
        final int request;
        synchronized (modRequestLock) {
            request = ++modSearchGeneration;
            modSearchSource = source;
            modSearchLoading = true;
            modSearchError = "";
            modSearchResult = "{\"items\":[],\"total\":0,\"offset\":" + safeOffset + "}";
        }
        PojavApplication.sExecutorService.execute(() -> {
            try {
                JSONArray items = new JSONArray();
                long total;
                int nextOffset;
                if (curseforge) {
                    CurseForgeModsApi.SearchPage page = curseforgeModsApi.searchAtOffset(safeQuery,
                            target.info.mcVersion, target.info.loader, safeSort, safeOffset);
                    for (CurseForgeMod mod : page.items) items.put(curseforgeModJson(mod));
                    total = page.total;
                    nextOffset = safeOffset + page.resultCount;
                } else {
                    SearchPage page = modrinthModsApi.searchAtOffset(safeQuery, target.info.mcVersion,
                            target.info.loader, safeSort, safeOffset);
                    for (ModrinthMod mod : page.items) items.put(modJson(mod));
                    total = page.total;
                    nextOffset = safeOffset + page.items.size();
                }
                JSONObject result = new JSONObject();
                result.put("items", items);
                result.put("total", total);
                result.put("offset", safeOffset);
                result.put("nextOffset", nextOffset);
                result.put("source", source);
                synchronized (modRequestLock) {
                    if (request != modSearchGeneration) return;
                    modSearchResult = result.toString();
                    modSearchLoading = false;
                }
            } catch (Exception error) {
                synchronized (modRequestLock) {
                    if (request != modSearchGeneration) return;
                    modSearchError = errorMessage(error);
                    modSearchLoading = false;
                }
            }
        });
        return "started";
    }

    @JavascriptInterface
    public String getModSearch() {
        synchronized (modRequestLock) {
            try {
                JSONObject result = new JSONObject(modSearchResult);
                result.put("loading", modSearchLoading);
                result.put("error", modSearchError);
                result.put("source", modSearchSource);
                return result.toString();
            } catch (JSONException error) {
                return error("Could not read mod search state");
            }
        }
    }

    @JavascriptInterface
    public String startModVersions(String projectId) {
        return startModVersionsInternal("modrinth", projectId);
    }

    @JavascriptInterface
    public String startModVersionsForSource(String source, String projectId) {
        if (!"modrinth".equals(source) && !"curseforge".equals(source)) return error("Unknown mod source");
        return startModVersionsInternal(source, projectId);
    }

    private String startModVersionsInternal(String source, String projectId) {
        final ModTarget target;
        if (!validModProjectId(source, projectId)) return error("Invalid mod project");
        try {
            target = requireModTarget();
        } catch (Exception error) {
            return error(errorMessage(error));
        }
        final boolean curseforge = "curseforge".equals(source);
        final int request;
        synchronized (modRequestLock) {
            request = ++modVersionsGeneration;
            modVersionsSource = source;
            modVersionsLoading = true;
            modVersionsError = "";
            modVersionsResult = "{\"items\":[]}";
        }
        PojavApplication.sExecutorService.execute(() -> {
            try {
                JSONArray items = new JSONArray();
                if (curseforge) {
                    long project = Long.parseLong(projectId);
                    for (CurseForgeFile file : curseforgeModsApi.getCompatibleVersions(project,
                            target.info.mcVersion, target.info.loader)) items.put(curseforgeVersionJson(file));
                } else {
                    for (ModrinthVersion version : modrinthModsApi.getCompatibleVersions(projectId,
                            target.info.mcVersion, target.info.loader)) items.put(versionJson(version));
                }
                JSONObject result = new JSONObject();
                result.put("projectId", projectId);
                result.put("items", items);
                result.put("source", source);
                synchronized (modRequestLock) {
                    if (request != modVersionsGeneration) return;
                    modVersionsResult = result.toString();
                    modVersionsLoading = false;
                }
            } catch (Exception error) {
                synchronized (modRequestLock) {
                    if (request != modVersionsGeneration) return;
                    modVersionsError = errorMessage(error);
                    modVersionsLoading = false;
                }
            }
        });
        return "started";
    }

    @JavascriptInterface
    public String getModVersions() {
        synchronized (modRequestLock) {
            try {
                JSONObject result = new JSONObject(modVersionsResult);
                result.put("loading", modVersionsLoading);
                result.put("error", modVersionsError);
                result.put("source", modVersionsSource);
                return result.toString();
            } catch (JSONException error) {
                return error("Could not read mod version state");
            }
        }
    }

    @JavascriptInterface
    public String startModInstall(String projectId, String versionId) {
        return startModInstallInternal("modrinth", projectId, versionId);
    }

    @JavascriptInterface
    public String startModInstallForSource(String source, String projectId, String versionId) {
        if (!"modrinth".equals(source) && !"curseforge".equals(source)) return error("Unknown mod source");
        return startModInstallInternal(source, projectId, versionId);
    }

    private String startModInstallInternal(String source, String projectId, String versionId) {
        if (!validModProjectId(source, projectId) || !validModProjectId(source, versionId)) {
            return error("Invalid mod version");
        }
        return startModOperation(source, "install", projectId, versionId, "");
    }

    @JavascriptInterface
    public String startModUpdate(String fileName) {
        return startModUpdateInternal("modrinth", fileName);
    }

    @JavascriptInterface
    public String startModUpdateForSource(String source, String fileName) {
        if (!"modrinth".equals(source) && !"curseforge".equals(source)) return error("Unknown mod source");
        return startModUpdateInternal(source, fileName);
    }

    private String startModUpdateInternal(String source, String fileName) {
        if (!validModFileName(fileName)) return error("Invalid mod file name");
        return startModOperation(source, "update", "", "", fileName);
    }

    private String startModOperation(String source, String kind, String projectId, String versionId, String fileName) {
        final ModTarget target;
        try {
            target = requireModTarget();
            if (target.info.loader.isEmpty()) {
                throw new IOException("This profile has no mod loader. Choose a Forge, Fabric, Quilt or NeoForge profile.");
            }
        } catch (Exception error) {
            return error(errorMessage(error));
        }
        final int request;
        synchronized (modOperationLock) {
            if (modOperationRunning) return error("Wait for the current mod operation to finish.");
            if (ProgressKeeper.hasOngoingTasks()) return error("Another launcher task is already active.");
            request = ++modOperationGeneration;
            modOperationSource = source;
            modOperationRunning = true;
            modOperationProgress = 0;
            modOperationMessage = "Preparing mod operation…";
            modOperationError = "";
            modOperationSucceeded = false;
        }
        PojavApplication.sExecutorService.execute(() -> runModOperation(request, source, kind, target,
                projectId, versionId, fileName));
        return "started";
    }

    private void runModOperation(int request, String source, String kind, ModTarget target,
                                 String projectId, String versionId, String fileName) {
        String message = "";
        String failure = "";
        boolean succeeded = false;
        try {
            boolean curseforge = "curseforge".equals(source);
            if ("install".equals(kind)) {
                if (curseforge) {
                    long project = Long.parseLong(projectId);
                    long fileId = Long.parseLong(versionId);
                    CurseForgeFile file = curseforgeModsApi.getFile(project, fileId);
                    if (!CurseForgeModsApi.isInstallable(file, project, target.info.mcVersion, target.info.loader)) {
                        throw new IOException("This CurseForge file is not a verified JAR compatible with the selected profile.");
                    }
                    CurseForgeMod mod = curseforgeModsApi.getMod(project);
                    CurseForgeModsApi.populateMod(mod, target.info.mcVersion, target.info.loader);
                    curseforgeModsApi.install(mod, file, target.modsDirectory, target.info.mcVersion,
                            target.info.loader, (percent, text) -> updateModOperation(request, percent, text));
                    message = "Installed " + (mod.name == null ? file.fileName : mod.name);
                } else {
                    ModrinthVersion version = modrinthModsApi.getVersion(versionId);
                    if (!projectId.equals(version.project_id)) {
                        throw new IOException("The Modrinth version does not belong to the selected project.");
                    }
                    if (!modrinthModsApi.isCompatible(version, target.info.mcVersion, target.info.loader)) {
                        throw new IOException("This version is not compatible with the selected profile.");
                    }
                    ModrinthMod mod = new ModrinthMod();
                    mod.id = value(version.project_id);
                    mod.title = value(version.name);
                    modrinthModsApi.install(mod, version, target.modsDirectory, target.info.mcVersion,
                            target.info.loader, (percent, text) -> updateModOperation(request, percent, text));
                    message = "Installed " + value(version.name);
                }
                succeeded = true;
            } else if ("update".equals(kind)) {
                if (curseforge) {
                    CurseForgeInstalledMod installed = null;
                    for (CurseForgeInstalledMod candidate : curseforgeModsApi.listInstalled(target.modsDirectory)) {
                        if (fileName.equals(candidate.fileName)) {
                            installed = candidate;
                            break;
                        }
                    }
                    if (installed == null) throw new IOException("Installed CurseForge mod not found: " + fileName);
                    boolean updated = curseforgeModsApi.update(installed, target.modsDirectory,
                            target.info.mcVersion, target.info.loader,
                            (percent, text) -> updateModOperation(request, percent, text));
                    message = updated ? "Updated " + value(installed.title) : "Already up to date";
                } else {
                    InstalledMod installed = null;
                    for (InstalledMod candidate : modrinthModsApi.listInstalled(target.modsDirectory)) {
                        if (fileName.equals(candidate.fileName)) {
                            installed = candidate;
                            break;
                        }
                    }
                    if (installed == null) throw new IOException("Installed mod not found: " + fileName);
                    boolean updated = modrinthModsApi.update(installed, target.modsDirectory,
                            target.info.mcVersion, target.info.loader,
                            (percent, text) -> updateModOperation(request, percent, text));
                    message = updated ? "Updated " + value(installed.title) : "Already up to date";
                }
                succeeded = true;
            }
        } catch (Exception error) {
            failure = errorMessage(error);
        } finally {
            ProgressLayout.clearProgress(ProgressLayout.INSTALL_MOD);
            synchronized (modOperationLock) {
                if (request == modOperationGeneration) {
                    modOperationRunning = false;
                    modOperationProgress = succeeded ? 100 : -1;
                    modOperationMessage = succeeded ? message : "Mod operation failed";
                    modOperationError = failure;
                    modOperationSucceeded = succeeded;
                }
            }
        }
    }

    private void updateModOperation(int request, int percent, String message) {
        synchronized (modOperationLock) {
            if (request == modOperationGeneration && modOperationRunning) {
                modOperationProgress = Math.max(0, Math.min(100, percent));
                modOperationMessage = value(message);
            }
        }
    }

    @JavascriptInterface
    public String getModOperation() {
        synchronized (modOperationLock) {
            JSONObject result = new JSONObject();
            try {
                result.put("id", modOperationGeneration);
                result.put("running", modOperationRunning);
                result.put("progress", modOperationProgress);
                result.put("message", modOperationMessage);
                result.put("error", modOperationError);
                result.put("succeeded", modOperationSucceeded);
                result.put("source", modOperationSource);
            } catch (JSONException error) {
                return error("Could not read mod operation state");
            }
            return result.toString();
        }
    }

    @JavascriptInterface
    public String uninstallMod(String fileName) {
        if (!validModFileName(fileName)) return error("Invalid mod file name");
        try {
            if (modOperationRunning || ProgressKeeper.hasOngoingTasks()) {
                return error("Wait for the current launcher task to finish.");
            }
            ModTarget target = currentModTarget();
            File modsDirectory = target.modsDirectory.getCanonicalFile();
            File file = new File(modsDirectory, fileName).getCanonicalFile();
            if (!modsDirectory.equals(file.getParentFile()) || !file.isFile()) return error("Mod not found");
            InstalledMod installed = new InstalledMod();
            installed.file = file;
            installed.fileName = fileName;
            modrinthModsApi.uninstall(installed, modsDirectory);
            CurseForgeInstalledMod curseforgeInstalled = new CurseForgeInstalledMod();
            curseforgeInstalled.file = file;
            curseforgeInstalled.fileName = fileName;
            curseforgeModsApi.uninstall(curseforgeInstalled, modsDirectory);
            return "ok";
        } catch (Exception error) {
            return error(errorMessage(error));
        }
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
            result.put("maxRam", maxRamAllocation());
            result.put("javaArgs", value(preferences.getString("javaArgs", "")));
            result.put("javaSandbox", preferences.getBoolean("java_sandbox", true));
            result.put("renderer", value(preferences.getString("renderer", "opengles2")));
            result.put("runtime", value(preferences.getString("defaultRuntime", "")));
            result.put("resolution", preferences.getInt("resolutionRatio", 100));
            result.put("ignoreNotch", preferences.getBoolean("ignoreNotch", false));
            result.put("sustainedPerformance", preferences.getBoolean("sustainedPerformance",
                    LauncherPreferences.PREF_SUSTAINED_PERFORMANCE));
            result.put("alternateSurface", preferences.getBoolean("alternate_surface",
                    LauncherPreferences.PREF_USE_ALTERNATE_SURFACE));
            result.put("forceVsync", preferences.getBoolean("force_vsync",
                    LauncherPreferences.PREF_FORCE_VSYNC));
            result.put("vsyncInZink", preferences.getBoolean("vsync_in_zink", true));
            result.put("disableGestures", preferences.getBoolean("disableGestures", false));
            result.put("disableDoubleTap", preferences.getBoolean("disableDoubleTap", false));
            result.put("longPress", preferences.getInt("timeLongPressTrigger",
                    LauncherPreferences.PREF_LONGPRESS_TRIGGER));
            result.put("buttonScale", preferences.getInt("buttonscale",
                    (int) LauncherPreferences.PREF_BUTTONSIZE));
            result.put("buttonAllCaps", preferences.getBoolean("buttonAllCaps", true));
            result.put("mouseScale", preferences.getInt("mousescale",
                    (int) (LauncherPreferences.PREF_MOUSESCALE * 100)));
            result.put("mouseSpeed", preferences.getInt("mousespeed",
                    (int) (LauncherPreferences.PREF_MOUSESPEED * 100)));
            result.put("mouseStart", preferences.getBoolean("mouse_start", false));
            result.put("gyroAvailable", gyroAvailable());
            result.put("enableGyro", preferences.getBoolean("enableGyro", false));
            result.put("gyroSensitivity", preferences.getInt("gyroSensitivity", 100));
            result.put("gyroSampleRate", preferences.getInt("gyroSampleRate", 16));
            result.put("gyroSmoothing", preferences.getBoolean("gyroSmoothing", true));
            result.put("gyroInvertX", preferences.getBoolean("gyroInvertX", false));
            result.put("gyroInvertY", preferences.getBoolean("gyroInvertY", false));
            result.put("gamepadDeadzone", preferences.getInt("gamepad_deadzone_scale", 100));
            result.put("checkLibraries", preferences.getBoolean("checkLibraries", true));
            result.put("arcCapes", preferences.getBoolean("arc_capes", false));
            result.put("downloadSource", value(preferences.getString("downloadSource", "default")));
            result.put("verifyManifest", preferences.getBoolean("verifyManifest", true));
            result.put("zinkPreferSystemDriver", preferences.getBoolean("zinkPreferSystemDriver", false));
            result.put("systemDriverAvailable", systemDriverAvailable());
            result.put("dumpShaders", preferences.getBoolean("dump_shaders", false));
            result.put("bigCoreAffinity", preferences.getBoolean("bigCoreAffinity", false));
            result.put("discordEnabled", preferences.getBoolean(DiscordRpcManager.PREF_ENABLED, false));
            result.put("discordApplicationId", DiscordRpcManager.getApplicationId(activity));
            result.put("discordLargeImage", DiscordRpcManager.getLargeImage(activity));
            result.put("discordStatus", DiscordRpcManager.getStatus(activity));
            result.put("discordSdkAvailable", DiscordRpcClient.isPackaged());
            result.put("theme", value(preferences.getString("dashboard_theme", "csx")));
            result.put("wallpaper", value(preferences.getString("dashboard_wallpaper", "squid-coast")));
            result.put("lowEnd", preferences.getBoolean("dashboard_low_end", false));
            result.put("notificationsEnabled", activity instanceof LauncherActivity
                    && ((LauncherActivity) activity).checkForNotificationPermission());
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

    /** Returns only renderers which the current device can actually use. */
    @JavascriptInterface
    public String getRendererOptions() {
        JSONArray result = new JSONArray();
        try {
            Tools.RenderersList renderers = Tools.getCompatibleRenderers(activity);
            for (int i = 0; i < renderers.rendererIds.size(); i++) {
                JSONObject item = new JSONObject();
                item.put("id", renderers.rendererIds.get(i));
                item.put("name", value(renderers.rendererDisplayNames[i]));
                result.put(item);
            }
        } catch (RuntimeException | JSONException error) {
            Log.w(TAG, "Could not read renderers", error);
            return error("Could not read compatible renderers");
        }
        return result.toString();
    }

    /** Returns real MultiRT installations, including the requested fixed Java versions. */
    @JavascriptInterface
    public String getRuntimeOptions() {
        try {
            JSONObject result = new JSONObject();
            JSONArray runtimes = new JSONArray();
            JSONArray versions = new JSONArray();
            int[] majors = {17, 21, 25};
            for (int major : majors) {
                JSONObject version = new JSONObject();
                version.put("major", major);
                version.put("runtimes", new JSONArray());
                version.put("installed", 0);
                version.put("incompatible", 0);
                versions.put(version);
            }
            String selected = value(preferences().getString("defaultRuntime", ""));
            int invalid = 0;
            File runtimeFolder = new File(Tools.MULTIRT_HOME);
            if (!runtimeFolder.exists() && !runtimeFolder.mkdirs()) {
                throw new RuntimeException("Failed to create runtime directory");
            }
            File[] installedEntries = runtimeFolder.listFiles();
            if (installedEntries == null) throw new RuntimeException("The runtime directory does not exist");
            for (File installedEntry : installedEntries) {
                // Read each entry independently: one malformed release must not hide valid runtimes.
                net.kdt.pojavlaunch.multirt.Runtime runtime;
                try {
                    runtime = MultiRTUtils.forceReread(installedEntry.getName());
                } catch (RuntimeException error) {
                    invalid++;
                    continue;
                }
                if (runtime.versionString == null || runtime.arch == null || runtime.javaVersion <= 0) {
                    invalid++;
                    continue;
                }
                final boolean compatible;
                try {
                    compatible = Tools.DEVICE_ARCHITECTURE == Architecture.archAsInt(runtime.arch);
                } catch (RuntimeException error) {
                    invalid++;
                    continue;
                }
                JSONObject item = runtimeJson(runtime, selected, compatible);
                runtimes.put(item);
                for (int i = 0; i < majors.length; i++) {
                    if (runtime.javaVersion != majors[i]) continue;
                    JSONObject version = versions.getJSONObject(i);
                    version.getJSONArray("runtimes").put(item);
                    if (compatible) version.put("installed", version.getInt("installed") + 1);
                    else version.put("incompatible", version.getInt("incompatible") + 1);
                }
            }
            result.put("runtimes", runtimes);
            result.put("versions", versions);
            result.put("selected", selected);
            result.put("invalid", invalid);
            result.put("deviceArch", Architecture.archAsString(Tools.DEVICE_ARCHITECTURE));
            result.put("importAvailable", activity instanceof LauncherActivity);
            return result.toString();
        } catch (RuntimeException | JSONException error) {
            Log.w(TAG, "Could not read runtimes", error);
            return error("Could not read installed runtimes");
        }
    }

    private static JSONObject runtimeJson(net.kdt.pojavlaunch.multirt.Runtime runtime,
                                          String selected, boolean compatible) throws JSONException {
        JSONObject item = new JSONObject();
        item.put("name", runtime.name);
        item.put("version", value(runtime.versionString));
        item.put("major", runtime.javaVersion);
        item.put("arch", value(runtime.arch));
        item.put("compatible", compatible);
        item.put("selected", runtime.name.equals(selected));
        return item;
    }

    /** Selects an installed runtime using the same defaultRuntime preference as native settings. */
    @JavascriptInterface
    public String selectRuntime(String name) {
        if (name == null) return error("Invalid runtime");
        if (name.isEmpty()) {
            preferences().edit().putString("defaultRuntime", "").apply();
            reloadEnginePreferences();
            return "ok";
        }
        if (name.length() > 255 || name.contains("/") || name.contains("\\")
                || name.equals(".") || name.equals("..") || name.indexOf('\0') >= 0) {
            return error("Invalid runtime name");
        }
        try {
            File runtimeDirectory = new File(Tools.MULTIRT_HOME, name);
            if (!runtimeDirectory.isDirectory()) return error("Runtime is not installed");
            net.kdt.pojavlaunch.multirt.Runtime runtime = MultiRTUtils.forceReread(name);
            if (runtime.versionString == null || runtime.arch == null || runtime.javaVersion <= 0) {
                return error("Runtime metadata is incomplete");
            }
            if (Tools.DEVICE_ARCHITECTURE != Architecture.archAsInt(runtime.arch)) {
                return error("This runtime is for a different device architecture");
            }
            preferences().edit().putString("defaultRuntime", name).apply();
            reloadEnginePreferences();
            return "ok";
        } catch (RuntimeException error) {
            Log.w(TAG, "Could not select runtime", error);
            return error("Could not read installed runtimes");
        }
    }

    /** Opens Android's document picker; installation is performed by the existing MultiRT code. */
    @JavascriptInterface
    public String importRuntime() {
        if (!(activity instanceof LauncherActivity)) return error("Native runtime importer unavailable");
        runOnUiThread(() -> ((LauncherActivity) activity).runtimeImportLauncher.launch(null));
        return "ok";
    }

    @JavascriptInterface
    public String setSetting(String key, String value) {
        if (key == null || value == null) return error("Invalid setting");
        SharedPreferences.Editor editor = preferences().edit();
        boolean enginePreference = false;
        boolean discordPreference = false;
        try {
            switch (key) {
                case "forceEnglish":
                    editor.putBoolean("force_english", parseBoolean(value));
                    enginePreference = true;
                    break;
                case "ram": {
                    int ram = parseInteger(value, 296, maxRamAllocation());
                    editor.putInt("allocation", ram);
                    enginePreference = true;
                    break;
                }
                case "javaArgs":
                    if (value.length() > 4096 || value.contains("\n") || value.contains("\r")) {
                        return error("JVM arguments must be one line of at most 4096 characters");
                    }
                    editor.putString("javaArgs", value);
                    enginePreference = true;
                    break;
                case "javaSandbox":
                    editor.putBoolean("java_sandbox", parseBoolean(value));
                    enginePreference = true;
                    break;
                case "renderer":
                    if (!Tools.checkRendererCompatible(activity, value)) {
                        return error("Renderer is not compatible with this device");
                    }
                    editor.putString("renderer", value);
                    enginePreference = true;
                    break;
                case "runtime":
                    return selectRuntime(value);
                case "resolution":
                    editor.putInt("resolutionRatio", parseInteger(value, 25, 100));
                    enginePreference = true;
                    break;
                case "ignoreNotch":
                    editor.putBoolean("ignoreNotch", parseBoolean(value));
                    enginePreference = true;
                    break;
                case "sustainedPerformance":
                    editor.putBoolean("sustainedPerformance", parseBoolean(value));
                    enginePreference = true;
                    break;
                case "alternateSurface":
                    editor.putBoolean("alternate_surface", parseBoolean(value));
                    enginePreference = true;
                    break;
                case "forceVsync":
                    editor.putBoolean("force_vsync", parseBoolean(value));
                    enginePreference = true;
                    break;
                case "vsyncInZink":
                    editor.putBoolean("vsync_in_zink", parseBoolean(value));
                    enginePreference = true;
                    break;
                case "disableGestures":
                    editor.putBoolean("disableGestures", parseBoolean(value));
                    enginePreference = true;
                    break;
                case "disableDoubleTap":
                    editor.putBoolean("disableDoubleTap", parseBoolean(value));
                    enginePreference = true;
                    break;
                case "longPress":
                    editor.putInt("timeLongPressTrigger", parseInteger(value, 100, 1000));
                    enginePreference = true;
                    break;
                case "buttonScale":
                    editor.putInt("buttonscale", parseInteger(value, 80, 250));
                    enginePreference = true;
                    break;
                case "buttonAllCaps":
                    editor.putBoolean("buttonAllCaps", parseBoolean(value));
                    enginePreference = true;
                    break;
                case "mouseScale":
                    editor.putInt("mousescale", parseInteger(value, 25, 300));
                    enginePreference = true;
                    break;
                case "mouseSpeed":
                    editor.putInt("mousespeed", parseInteger(value, 25, 300));
                    enginePreference = true;
                    break;
                case "mouseStart":
                    editor.putBoolean("mouse_start", parseBoolean(value));
                    enginePreference = true;
                    break;
                case "enableGyro":
                    editor.putBoolean("enableGyro", parseBoolean(value));
                    enginePreference = true;
                    break;
                case "gyroSensitivity":
                    editor.putInt("gyroSensitivity", parseInteger(value, 25, 300));
                    enginePreference = true;
                    break;
                case "gyroSampleRate":
                    editor.putInt("gyroSampleRate", parseInteger(value, 5, 50));
                    enginePreference = true;
                    break;
                case "gyroSmoothing":
                    editor.putBoolean("gyroSmoothing", parseBoolean(value));
                    enginePreference = true;
                    break;
                case "gyroInvertX":
                    editor.putBoolean("gyroInvertX", parseBoolean(value));
                    enginePreference = true;
                    break;
                case "gyroInvertY":
                    editor.putBoolean("gyroInvertY", parseBoolean(value));
                    enginePreference = true;
                    break;
                case "gamepadDeadzone":
                    editor.putInt("gamepad_deadzone_scale", parseInteger(value, 50, 200));
                    enginePreference = true;
                    break;
                case "checkLibraries":
                    editor.putBoolean("checkLibraries", parseBoolean(value));
                    enginePreference = true;
                    break;
                case "arcCapes":
                    editor.putBoolean("arc_capes", parseBoolean(value));
                    enginePreference = true;
                    break;
                case "downloadSource":
                    if (!value.equals("default") && !value.equals("bmclapi")) {
                        return error("Unknown download source");
                    }
                    editor.putString("downloadSource", value);
                    enginePreference = true;
                    break;
                case "verifyManifest":
                    editor.putBoolean("verifyManifest", parseBoolean(value));
                    enginePreference = true;
                    break;
                case "zinkPreferSystemDriver":
                    if (parseBoolean(value) && !systemDriverAvailable()) {
                        return error("System Vulkan driver is not available on this device");
                    }
                    editor.putBoolean("zinkPreferSystemDriver", parseBoolean(value));
                    enginePreference = true;
                    break;
                case "dumpShaders":
                    editor.putBoolean("dump_shaders", parseBoolean(value));
                    enginePreference = true;
                    break;
                case "bigCoreAffinity":
                    editor.putBoolean("bigCoreAffinity", parseBoolean(value));
                    enginePreference = true;
                    break;
                case "discordEnabled": {
                    boolean enabled = parseBoolean(value);
                    String enabledApplicationId = DiscordRpcManager.getApplicationId(activity);
                    if (enabled && (!DiscordRpcClient.isPackaged()
                            || !DiscordRpcClient.isValidApplicationId(enabledApplicationId))) {
                        return error("Discord SDK and a valid numeric application ID are required");
                    }
                    editor.putBoolean(DiscordRpcManager.PREF_ENABLED, enabled);
                    discordPreference = true;
                    break;
                }
                case "discordApplicationId":
                    String newApplicationId = value.trim();
                    if (!newApplicationId.isEmpty() && !DiscordRpcClient.isValidApplicationId(newApplicationId)) {
                        return error("Discord application ID must be numeric");
                    }
                    editor.putString(DiscordRpcManager.PREF_APPLICATION_ID, newApplicationId);
                    discordPreference = true;
                    break;
                case "discordLargeImage":
                    String largeImage = value.trim();
                    if (largeImage.length() > 128 || largeImage.matches(".*[\\p{Cntrl}].*")) {
                        return error("Invalid Discord image key");
                    }
                    editor.putString(DiscordRpcManager.PREF_LARGE_IMAGE, largeImage);
                    discordPreference = true;
                    break;
                case "theme":
                    if (!value.matches("[a-z0-9_-]{1,32}")) return error("Invalid theme");
                    editor.putString("dashboard_theme", value);
                    break;
                case "wallpaper":
                    if (!value.matches("village|forest|village-raid|forest-dusk|forest-night|golden-hour|squid-coast")) {
                        return error("Invalid wallpaper");
                    }
                    editor.putString("dashboard_wallpaper", value);
                    break;
                case "lowEnd":
                    editor.putBoolean("dashboard_low_end", parseBoolean(value));
                    break;
                default:
                    return error("Setting is not exposed by the dashboard");
            }
        } catch (IllegalArgumentException error) {
            return error(error.getMessage() == null ? "Invalid setting value" : error.getMessage());
        } catch (RuntimeException error) {
            Log.w(TAG, "Could not update setting " + key, error);
            return error("Could not update setting");
        }
        editor.apply();
        if (enginePreference) reloadEnginePreferences();
        if (discordPreference) {
            DiscordRpcManager.clear();
            DiscordRpcManager.refresh(activity);
        }
        return "ok";
    }

    private static boolean parseBoolean(String value) {
        if ("true".equals(value)) return true;
        if ("false".equals(value)) return false;
        throw new IllegalArgumentException("Expected true or false");
    }

    private static int parseInteger(String value, int min, int max) {
        final int parsed;
        try {
            parsed = Integer.parseInt(value);
        } catch (NumberFormatException error) {
            throw new IllegalArgumentException("Expected a whole number");
        }
        if (parsed < min || parsed > max) {
            throw new IllegalArgumentException("Value must be between " + min + " and " + max);
        }
        return parsed;
    }

    private int maxRamAllocation() {
        int deviceRam = Tools.getTotalDeviceMemory(activity);
        if (deviceRam <= 0) return 1024;
        if (Architecture.is32BitsDevice() || deviceRam < 2048) {
            return Math.max(296, Math.min(1024, deviceRam));
        }
        return Math.max(296, deviceRam - (deviceRam < 3064 ? 800 : 1024));
    }

    private boolean systemDriverAvailable() {
        try {
            return Tools.checkVulkanSupport(activity.getPackageManager())
                    && GLInfoUtils.getGlInfo().isAdreno();
        } catch (RuntimeException error) {
            return false;
        }
    }

    private boolean gyroAvailable() {
        try {
            return Tools.deviceSupportsGyro(activity);
        } catch (RuntimeException error) {
            return false;
        }
    }

    private void reloadEnginePreferences() {
        try {
            LauncherPreferences.loadPreferences(activity);
        } catch (RuntimeException error) {
            Log.w(TAG, "Could not reload launcher preferences", error);
        }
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
            invalidateModRequests();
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

    private void invalidateModRequests() {
        synchronized (modRequestLock) {
            modSearchGeneration++;
            modVersionsGeneration++;
            modSearchLoading = false;
            modVersionsLoading = false;
            modSearchError = "";
            modVersionsError = "";
            modSearchResult = "{\"items\":[],\"total\":0,\"offset\":0}";
            modVersionsResult = "{\"items\":[]}";
        }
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

    private static boolean hasAccountSkinUuid(MinecraftAccount account) {
        String uuid = value(account.profileId).replace("-", "");
        return !uuid.isEmpty() && !uuid.matches("0+");
    }

    private static String value(String value) {
        return value == null ? "" : value;
    }

    private static String error(String message) {
        return "error:" + message;
    }
}
