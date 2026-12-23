package net.kdt.pojavlaunch.prefs.screens;

import android.annotation.SuppressLint;

import androidx.annotation.NonNull;
import androidx.preference.PreferenceGroupAdapter;
import androidx.preference.PreferenceScreen;
import androidx.preference.PreferenceViewHolder;

/** Binds every preference row through the silver-glass appearance styler. */
@SuppressLint("RestrictedApi")
final class RwPreferenceGroupAdapter extends PreferenceGroupAdapter {
    RwPreferenceGroupAdapter(@NonNull PreferenceScreen screen) {
        super(screen);
    }

    @Override
    public void onBindViewHolder(@NonNull PreferenceViewHolder holder, int position) {
        super.onBindViewHolder(holder, position);
        RwPreferenceViewStyler.bind(holder.itemView, getItem(position));
    }
}
