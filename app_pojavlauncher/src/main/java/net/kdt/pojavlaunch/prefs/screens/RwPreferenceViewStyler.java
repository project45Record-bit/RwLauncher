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

import net.kdt.pojavlaunch.R;

/** Applies the launcher's silver-glass appearance to bound preference rows. */
public final class RwPreferenceViewStyler {
    private static final int TEXT_PRIMARY = Color.rgb(23, 32, 43);
    private static final int TEXT_SECONDARY = Color.rgb(82, 96, 109);
    private static final int ICON = Color.rgb(71, 85, 105);
    private static final int ACCENT = Color.rgb(100, 116, 139);
    private static final int TRACK_OFF = Color.rgb(168, 180, 194);
    private static final int THUMB = Color.rgb(248, 250, 252);

    private RwPreferenceViewStyler() { }

    public static void bind(View row) {
        boolean seekBar = row.findViewById(R.id.seekbar) != null;
        boolean category = !seekBar && row.findViewById(android.R.id.widget_frame) == null;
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
            // Legacy preference icons are white; tint them for the light glass cards.
            ((ImageView) iconView).setColorFilter(ICON, PorterDuff.Mode.SRC_IN);
        }
        tintControls(row);
    }

    private static void tintControls(View view) {
        ColorStateList trackTint = new ColorStateList(
                new int[][]{{android.R.attr.state_checked}, {-android.R.attr.state_checked}},
                new int[]{ACCENT, TRACK_OFF});
        ColorStateList thumbTint = ColorStateList.valueOf(THUMB);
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
            seekBar.setThumbTintList(ColorStateList.valueOf(ACCENT));
            seekBar.setProgressTintList(ColorStateList.valueOf(ACCENT));
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) tintControls(group.getChildAt(i));
        }
    }
}
