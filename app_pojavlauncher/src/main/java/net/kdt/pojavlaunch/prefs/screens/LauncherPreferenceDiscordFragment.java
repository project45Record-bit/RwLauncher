package net.kdt.pojavlaunch.prefs.screens;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.Toast;

import androidx.preference.EditTextPreference;
import androidx.preference.Preference;
import androidx.preference.SwitchPreferenceCompat;

import net.kdt.pojavlaunch.DiscordRpcManager;
import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.discord.DiscordRpcClient;

public class LauncherPreferenceDiscordFragment extends LauncherPreferenceFragment {
    @Override
    public void onCreatePreferences(Bundle bundle, String rootKey) {
        addPreferencesFromResource(R.xml.pref_discord);

        SwitchPreferenceCompat enabled = requirePreference(DiscordRpcManager.PREF_ENABLED,
                SwitchPreferenceCompat.class);
        enabled.setOnPreferenceChangeListener((preference, newValue) -> {
            if (!Boolean.TRUE.equals(newValue)) return true;
            if (!DiscordRpcClient.isPackaged()) {
                Toast.makeText(requireContext(), R.string.discord_rpc_toast_sdk_missing,
                        Toast.LENGTH_LONG).show();
                return false;
            }
            if (!DiscordRpcClient.isValidApplicationId(
                    DiscordRpcManager.getApplicationId(requireContext()))) {
                Toast.makeText(requireContext(), R.string.discord_rpc_toast_id_required,
                        Toast.LENGTH_LONG).show();
                return false;
            }
            return true;
        });

        EditTextPreference applicationId = requirePreference(DiscordRpcManager.PREF_APPLICATION_ID,
                EditTextPreference.class);
        applicationId.setOnPreferenceChangeListener((preference, newValue) -> {
            String value = newValue == null ? "" : newValue.toString().trim();
            if (!value.isEmpty() && !DiscordRpcClient.isValidApplicationId(value)) {
                Toast.makeText(requireContext(), R.string.discord_rpc_toast_id_invalid,
                        Toast.LENGTH_LONG).show();
                return false;
            }
            return true;
        });
        updateStatus();
    }

    @Override
    public void onResume() {
        super.onResume();
        DiscordRpcManager.refresh(requireContext());
        updateStatus();
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences preferences, String key) {
        super.onSharedPreferenceChanged(preferences, key);
        if (DiscordRpcManager.PREF_ENABLED.equals(key)
                || DiscordRpcManager.PREF_APPLICATION_ID.equals(key)
                || DiscordRpcManager.PREF_LARGE_IMAGE.equals(key)) {
            // Release the old client/lease before applying new RPC configuration.
            DiscordRpcManager.clear();
        }
        DiscordRpcManager.refresh(requireContext());
        updateStatus();
    }

    private void updateStatus() {
        if (getContext() == null) return;
        Preference status = requirePreference("discord_rpc_status");
        status.setSummary(DiscordRpcManager.getStatus(requireContext()));
    }
}
