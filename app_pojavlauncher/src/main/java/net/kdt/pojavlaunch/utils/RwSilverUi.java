package net.kdt.pojavlaunch.utils;

import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;

import androidx.appcompat.widget.SwitchCompat;
import androidx.core.content.ContextCompat;

import net.kdt.pojavlaunch.R;

import java.io.IOException;
import java.io.InputStream;

/** Shared silver-glass presentation helpers for native launcher screens. */
public final class RwSilverUi {
    private static final String WALLPAPER_ASSET = "launcher-ui/assets/squid-coast.png";

    private RwSilverUi() { }

    /** Wraps a fragment's content without changing its existing view hierarchy or listeners. */
    public static View wrapWithWallpaper(Context context, View content) {
        if (content == null) return null;

        FrameLayout wrapper = new FrameLayout(context);
        wrapper.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        wrapper.setBackgroundResource(R.drawable.rw_settings_background);

        Bitmap bitmap = null;
        try (InputStream stream = context.getAssets().open(WALLPAPER_ASSET)) {
            bitmap = BitmapFactory.decodeStream(stream);
        } catch (IOException ignored) {
            // Keep the shared gradient fallback.
        }
        if (bitmap != null) {
            ImageView wallpaper = new ImageView(context);
            wallpaper.setImageBitmap(bitmap);
            wallpaper.setScaleType(ImageView.ScaleType.CENTER_CROP);
            wallpaper.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            wrapper.addView(wallpaper, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }

        View scrim = new View(context);
        scrim.setBackgroundResource(R.drawable.rw_settings_scrim);
        scrim.setClickable(false);
        scrim.setFocusable(false);
        scrim.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        wrapper.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        content.setBackgroundColor(Color.TRANSPARENT);
        wrapper.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return wrapper;
    }

    /** Applies the common native component tokens to an already inflated screen. */
    public static void applyLauncherTheme(View view) {
        applySilverText(view);
    }

    /** Applies the same tokens to dialog content after the dialog has been shown. */
    public static void applyDialog(Dialog dialog) {
        if (dialog == null) return;
        Window window = dialog.getWindow();
        if (window == null) return;
        window.setBackgroundDrawableResource(R.drawable.rw_settings_background);
        applySilverText(window.getDecorView());
        applyDialogButtons(window.getDecorView());
    }

    /** Makes legacy light text and plain controls readable on silver surfaces. */
    public static void applySilverText(View view) {
        if (view == null) return;
        int primary = ContextCompat.getColor(view.getContext(), R.color.rw_text_primary);
        int secondary = ContextCompat.getColor(view.getContext(), R.color.rw_text_secondary);
        int accent = ContextCompat.getColor(view.getContext(), R.color.rw_accent);
        int trackOff = ContextCompat.getColor(view.getContext(), R.color.rw_accent_soft);
        int thumb = ContextCompat.getColor(view.getContext(), R.color.rw_surface_strong);

        if (view instanceof Button) {
            Button button = (Button) view;
            button.setTextColor(primary);
            button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            button.setMinHeight(dp(view, R.dimen.rw_button_min_height));
            int padding = dp(view, R.dimen.rw_space_4);
            button.setPaddingRelative(padding, button.getPaddingTop(), padding, button.getPaddingBottom());
        } else if (view instanceof EditText) {
            EditText input = (EditText) view;
            input.setTextColor(primary);
            input.setHintTextColor(secondary);
            input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            input.setBackgroundResource(R.drawable.rw_glass_input);
            input.setMinHeight(dp(view, R.dimen.rw_input_min_height));
            int padding = dp(view, R.dimen.rw_space_3);
            input.setPadding(padding, padding, padding, padding);
        } else if (view instanceof TextView) {
            TextView text = (TextView) view;
            // Preserve intentional secondary and error colors; normalize legacy white text.
            if (isLight(text.getCurrentTextColor())) text.setTextColor(primary);
        } else if (view instanceof Spinner) {
            Spinner spinner = (Spinner) view;
            spinner.setBackgroundResource(R.drawable.rw_glass_input);
            spinner.setPopupBackgroundResource(R.drawable.rw_preference_card_default);
            spinner.setMinimumHeight(dp(view, R.dimen.rw_input_min_height));
            int padding = dp(view, R.dimen.rw_space_3);
            spinner.setPaddingRelative(padding, spinner.getPaddingTop(), padding, spinner.getPaddingBottom());
        }

        if (view instanceof SwitchCompat) {
            SwitchCompat button = (SwitchCompat) view;
            button.setTrackTintList(new ColorStateList(
                    new int[][]{{android.R.attr.state_checked}, {-android.R.attr.state_checked}},
                    new int[]{accent, trackOff}));
            button.setThumbTintList(ColorStateList.valueOf(thumb));
        } else if (view instanceof Switch) {
            Switch button = (Switch) view;
            button.setTrackTintList(new ColorStateList(
                    new int[][]{{android.R.attr.state_checked}, {-android.R.attr.state_checked}},
                    new int[]{accent, trackOff}));
            button.setThumbTintList(ColorStateList.valueOf(thumb));
        } else if (view instanceof CompoundButton) {
            ((CompoundButton) view).setButtonTintList(ColorStateList.valueOf(accent));
        } else if (view instanceof SeekBar) {
            SeekBar seekBar = (SeekBar) view;
            seekBar.setThumbTintList(ColorStateList.valueOf(accent));
            seekBar.setProgressTintList(ColorStateList.valueOf(accent));
        } else if (view instanceof ProgressBar) {
            ((ProgressBar) view).setIndeterminateTintList(ColorStateList.valueOf(accent));
            ((ProgressBar) view).setProgressTintList(ColorStateList.valueOf(accent));
        }

        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) applySilverText(group.getChildAt(i));
        }
    }

    /** Applies the same readable row geometry to Android's built-in list items. */
    public static void applyListItem(View view) {
        applySilverText(view);
        if (view instanceof TextView) {
            TextView text = (TextView) view;
            text.setTextColor(ContextCompat.getColor(view.getContext(), R.color.rw_text_primary));
            text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            text.setMinHeight(dp(view, R.dimen.rw_button_min_height));
            int padding = dp(view, R.dimen.rw_space_3);
            text.setPaddingRelative(padding, padding, padding, padding);
        }
    }

    private static void applyDialogButtons(View view) {
        if (view instanceof Button) {
            Button button = (Button) view;
            button.setBackgroundResource(view.getId() == android.R.id.button1
                    ? R.drawable.rw_button_primary : R.drawable.mine_button_background);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) applyDialogButtons(group.getChildAt(i));
        }
    }

    private static int dp(View view, int dimension) {
        return view.getResources().getDimensionPixelSize(dimension);
    }

    private static boolean isLight(int color) {
        int luminance = (Color.red(color) * 299 + Color.green(color) * 587
                + Color.blue(color) * 114) / 1000;
        return luminance >= 140;
    }
}
