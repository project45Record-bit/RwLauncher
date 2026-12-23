package net.kdt.pojavlaunch.prefs.screens;

import android.annotation.SuppressLint;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.ImageView;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceGroupAdapter;
import androidx.preference.PreferenceScreen;
import androidx.preference.PreferenceViewHolder;

import net.kdt.pojavlaunch.R;

/** Applies the launcher's silver-glass appearance after AndroidX binds each preference. */
@SuppressLint("RestrictedApi")
final class RwPreferenceGroupAdapter extends PreferenceGroupAdapter {
    private static final int TEXT_PRIMARY = Color.rgb(23, 32, 43);
    private static final int TEXT_SECONDARY = Color.rgb(82, 96, 109);
    private static final int ICON = Color.rgb(71, 85, 105);
    private static final int ACCENT = Color.rgb(100, 116, 139);
    private static final int TRACK_OFF = Color.rgb(168, 180, 194);
    private static final int THUMB = Color.rgb(248, 250, 252);

    RwPreferenceGroupAdapter(@NonNull PreferenceScreen screen) {
        super(screen);
    }

    @Override
    public void onBindViewHolder(@NonNull PreferenceViewHolder holder, int position) {
        super.onBindViewHolder(holder, position);
        bindAppearance(holder, getItem(position));
    }

    private void bindAppearance(PreferenceViewHolder holder, Preference preference) {
        if (preference == null) return;
        boolean category = preference instanceof PreferenceCategory;
        View row = holder.itemView;
        row.setBackgroundResource(category
                ? android.R.color.transparent : R.drawable.rw_preference_card);

        TextView title = holder.findViewById(android.R.id.title) instanceof TextView
                ? (TextView) holder.findViewById(android.R.id.title) : null;
        if (title != null) {
            title.setTextColor(category ? TEXT_SECONDARY : TEXT_PRIMARY);
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, category ? 14 : 17);
            title.setSingleLine(false);
            title.setMaxLines(category ? 1 : 2);
        }
        TextView summary = holder.findViewById(android.R.id.summary) instanceof TextView
                ? (TextView) holder.findViewById(android.R.id.summary) : null;
        if (summary != null) {
            summary.setTextColor(TEXT_SECONDARY);
            summary.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            summary.setMaxLines(4);
        }
        TextView seekValue = holder.findViewById(R.id.seekbar_value) instanceof TextView
                ? (TextView) holder.findViewById(R.id.seekbar_value) : null;
        if (seekValue != null) seekValue.setTextColor(TEXT_PRIMARY);

        ImageView icon = holder.findViewById(android.R.id.icon) instanceof ImageView
                ? (ImageView) holder.findViewById(android.R.id.icon) : null;
        if (icon != null) {
            if ("discord_screen_setting".equals(preference.getKey())) {
                // Keep Discord's brand color; all other legacy white icons need dark tint.
                icon.clearColorFilter();
            } else {
                icon.setColorFilter(ICON, PorterDuff.Mode.SRC_IN);
            }
        }
        tintControls(row);
    }

    private void tintControls(View view) {
        if (view instanceof CompoundButton) {
            CompoundButton button = (CompoundButton) view;
            button.setTrackTintList(new ColorStateList(
                    new int[]{android.R.attr.state_checked, -android.R.attr.state_checked},
                    new int[]{ACCENT, TRACK_OFF}));
            button.setThumbTintList(ColorStateList.valueOf(THUMB));
        } else if (view instanceof SeekBar) {
            SeekBar seekBar = (SeekBar) view;
            seekBar.setThumbTintList(ColorStateList.valueOf(ACCENT));
            seekBar.setProgressTintList(ColorStateList.valueOf(ACCENT));
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) tintControls(group.getChildAt(i));
        }
    }
}
