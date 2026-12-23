package net.kdt.pojavlaunch.prefs.screens;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.PorterDuff;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.ImageView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import androidx.appcompat.widget.SwitchCompat;
import androidx.core.content.ContextCompat;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;

import net.kdt.pojavlaunch.R;

/** Applies the launcher's shared silver-glass appearance after AndroidX binds a preference. */
public final class RwPreferenceViewStyler {
    private RwPreferenceViewStyler() { }

    public static void bind(View row, Preference preference) {
        if (preference == null) return;
        Context context = row.getContext();
        int textPrimary = ContextCompat.getColor(context, R.color.rw_text_primary);
        int textSecondary = ContextCompat.getColor(context, R.color.rw_text_secondary);
        int icon = ContextCompat.getColor(context, R.color.rw_accent_strong);
        int accent = ContextCompat.getColor(context, R.color.rw_accent);
        int trackOff = ContextCompat.getColor(context, R.color.rw_accent_soft);
        int thumb = ContextCompat.getColor(context, R.color.rw_surface_strong);
        boolean category = preference instanceof PreferenceCategory;
        row.setBackgroundResource(category
                ? android.R.color.transparent : R.drawable.rw_preference_card);

        View titleView = row.findViewById(android.R.id.title);
        if (titleView instanceof TextView) {
            TextView title = (TextView) titleView;
            title.setTextColor(category ? textSecondary : textPrimary);
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, category ? 14 : 17);
            title.setSingleLine(false);
            title.setMaxLines(category ? 1 : 2);
        }
        View summaryView = row.findViewById(android.R.id.summary);
        if (summaryView instanceof TextView) {
            TextView summary = (TextView) summaryView;
            summary.setTextColor(textSecondary);
            summary.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            summary.setMaxLines(4);
        }
        View seekValue = row.findViewById(R.id.seekbar_value);
        if (seekValue instanceof TextView) ((TextView) seekValue).setTextColor(textPrimary);

        View iconView = row.findViewById(android.R.id.icon);
        if (iconView instanceof ImageView) {
            String key = preference.getKey();
            boolean discord = "discord_screen_setting".equals(key)
                    || (key != null && key.startsWith("discord_rpc_"));
            if (discord) {
                // Keep Discord's brand color; other legacy white icons need a dark tint.
                ((ImageView) iconView).clearColorFilter();
            } else {
                ((ImageView) iconView).setColorFilter(icon, PorterDuff.Mode.SRC_IN);
            }
        }
        tintControls(row, accent, trackOff, thumb);
    }

    private static void tintControls(View view, int accent, int trackOff, int thumb) {
        ColorStateList trackTint = new ColorStateList(
                new int[][]{{android.R.attr.state_checked}, {-android.R.attr.state_checked}},
                new int[]{accent, trackOff});
        ColorStateList thumbTint = ColorStateList.valueOf(thumb);
        if (view instanceof SwitchCompat) {
            SwitchCompat button = (SwitchCompat) view;
            button.setTrackTintList(trackTint);
            button.setThumbTintList(thumbTint);
        } else if (view instanceof Switch) {
            Switch button = (Switch) view;
            button.setTrackTintList(trackTint);
            button.setThumbTintList(thumbTint);
        } else if (view instanceof CompoundButton) {
            ((CompoundButton) view).setButtonTintList(thumbTint);
        } else if (view instanceof SeekBar) {
            SeekBar seekBar = (SeekBar) view;
            seekBar.setThumbTintList(ColorStateList.valueOf(accent));
            seekBar.setProgressTintList(ColorStateList.valueOf(accent));
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                tintControls(group.getChildAt(i), accent, trackOff, thumb);
            }
        }
    }
}
