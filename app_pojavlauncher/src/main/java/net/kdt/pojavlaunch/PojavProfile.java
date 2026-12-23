package net.kdt.pojavlaunch;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.kdt.pojavlaunch.value.MinecraftAccount;

public class PojavProfile {
	private static final String PROFILE_PREF = "pojav_profile";
	private static final String PROFILE_PREF_FILE = "file";

	public static SharedPreferences getPrefs(Context ctx) {
		return ctx.getSharedPreferences(PROFILE_PREF, Context.MODE_PRIVATE);
	}

    public static MinecraftAccount getCurrentProfileContent(@NonNull Context ctx, @Nullable String profileName) {
        return MinecraftAccount.load(profileName == null ? getCurrentProfileName(ctx) : profileName);
    }

    public static String getCurrentProfileName(Context ctx) {
        String name = getPrefs(ctx).getString(PROFILE_PREF_FILE, "");
        // A dirty fix
        if (!name.isEmpty() && name.startsWith(Tools.DIR_ACCOUNT_NEW) && name.endsWith(".json")) {
            name = name.substring(0, name.length() - 5).replace(Tools.DIR_ACCOUNT_NEW, "").replace(".json", "");
            setCurrentProfile(ctx, name);
        }
        return name;
    }
	
	public static void setCurrentProfile(@NonNull Context ctx, @Nullable  Object obj) {
		SharedPreferences.Editor pref = getPrefs(ctx).edit();
		
		try { if (obj instanceof String) {
                String acc = (String) obj;
				pref.putString(PROFILE_PREF_FILE, acc);
                //MinecraftAccount.clearTempAccount();
			} else if (obj == null) {
				pref.putString(PROFILE_PREF_FILE, "");
			} else {
				throw new IllegalArgumentException("Profile must be String.class or null");
			}
		} finally {
			pref.apply();
		}
        refreshStorageForSelection(obj);
	}

    private static void refreshStorageForSelection(Object selectedAccount) {
        // Storage paths are global launcher state, so changing the selected
        // account must also select the corresponding Demo or normal directory.
        // During early initialization the paths are not available yet;
        // initStorageConstants() will select them afterwards.
        if (Tools.DIR_DATA == null || Tools.DIR_GAME_HOME == null || Tools.DIR_ACCOUNT_NEW == null) return;
        if (!(selectedAccount == null || selectedAccount instanceof String)) return;
        String name = (String) selectedAccount;
        // getCurrentProfileName() normalizes legacy absolute paths and calls
        // setCurrentProfile() again with the plain account name.
        if (name != null && name.startsWith(Tools.DIR_ACCOUNT_NEW) && name.endsWith(".json")) return;
        MinecraftAccount account = name == null || name.isEmpty() ? null : MinecraftAccount.load(name);
        Tools.switchDemo(account != null && account.isDemo());
    }
}
