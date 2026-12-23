package net.kdt.pojavlaunch.prefs.screens;

import android.content.res.ColorStateList;
import android.graphics.Color;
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
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;

import net.kdt.pojavlaunch.R;

/** Applies the launcher's silver-glass appearance after AndroidX binds a preference. */
public final class RwPreferenceViewStyler {
    private static final int TEXT_PRIMARY = Color.rgb(23, 32, 43);
    private static final int TEXT_SECONDARY = Color.rgb(82, 96, 109);
    private static final int ICON = Color.rgb(71, 85, 105);
    private static final int ACCENT = Color.rgb(100, 116, 139);
    private static final int TRACK_OFF = Color.rgb(168, 180, 194);
    private static final int THUMB = Color.rgb(248, 250, 252);

    private static final ColorStateList TRACK_TINT = new ColorStateList(
            new int[][]{{android.R.attr.state_checked}, {-android.R.attr.state_checked}},
            new int[]{ACCENT, TRACK_OFF});
    private static final ColorStateList THUMB_TINT = ColorStateList.valueOf(THUMB);
    private static final ColorStateList SEEK_TINT = ColorStateList.valueOf(ACCENT);

    private RwPreferenceViewStyler() { }

    public static void bind(View row, Preference preference) {
        if (preference == null) return;
        boolean category = preference instanceof PreferenceCategory;
        row.setBackgroundResource(category
                ? android.R.color.transparent : R.drawable.rw_preference_card);

        View titleView = row.findViewById(android.R.id.title);
        if (titleView instanceof TextView) {
            TextView title = (TextView) titleView;
            title.setTextColor(category ? TEXT_SECONDARY : TEXT_PRIMARY);
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, category ? 14 : 17);
            title.setSingleLine(false);
            title.setMaxLines(category ? 1 : 2);
        }
        View summaryView = row.findViewById(android.R.id.summary);
        if (summaryView instanceof TextView) {
            TextView summary = (TextView) summaryView;
            summary.setTextColor(TEXT_SECONDARY);
            summary.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            summary.setMaxLines(4);
        }
        View seekValue = row.findViewById(R.id.seekbar_value);
        if (seekValue instanceof TextView) ((TextView) seekValue).setTextColor(TEXT_PRIMARY);

        View iconView = row.findViewById(android.R.id.icon);
        if (iconView instanceof ImageView) {
            String key = preference.getKey();
            boolean discord = "discord_screen_setting".equals(key)
                    || (key != null && key.startsWith("discord_rpc_"));
            if (discord) {
                // Keep Discord's brand color; other legacy white icons need a dark tint.
                ((ImageView) iconView).clearColorFilter();
            } else {
                ((ImageView) iconView).setColorFilter(ICON, PorterDuff.Mode.SRC_IN);
            }
        }
        tintControls(row);
    }

    private static void tintControls(View view) {
        if (view instanceof SwitchCompat) {
            SwitchCompat button = (SwitchCompat) view;
            button.setTrackTintList(TRACK_TINT);
            button.setThumbTintList(THUMB_TINT);
        } else if (view instanceof Switch) {
            Switch button = (Switch) view;
            button.setTrackTintList(TRACK_TINT);
            button.setThumbTintList(THUMB_TINT);
        } else if (view instanceof CompoundButton) {
            ((CompoundButton) view).setButtonTintList(THUMB_TINT);
        } else if (view instanceof SeekBar) {
            SeekBar seekBar = (SeekBar) view;
            seekBar.setThumbTintList(SEEK_TINT);
            seekBar.setProgressTintList(SEEK_TINT);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) tintControls(group.getChildAt(i));
        }
    }
}
