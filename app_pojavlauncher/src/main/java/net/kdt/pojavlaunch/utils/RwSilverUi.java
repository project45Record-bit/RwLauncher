package net.kdt.pojavlaunch.utils;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.Spinner;
import android.widget.TextView;

import net.kdt.pojavlaunch.R;

import java.io.IOException;
import java.io.InputStream;

/** Shared silver-glass presentation helpers for the launcher's older native screens. */
public final class RwSilverUi {
    private static final int TEXT_PRIMARY = Color.rgb(23, 32, 43);
    private static final int TEXT_SECONDARY = Color.rgb(82, 96, 109);
    private static final String WALLPAPER_ASSET = "launcher-ui/assets/squid-coast.png";

    private RwSilverUi() { }

    /** Wraps a fragment's content without changing its existing view hierarchy or listeners. */
    public static View wrapWithWallpaper(Context context, View content) {
        if (content == null) return null;

        FrameLayout wrapper = new FrameLayout(context);
        wrapper.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        // The gradient remains visible if the packaged wallpaper cannot be decoded.
        wrapper.setBackgroundResource(R.drawable.rw_settings_background);

        Bitmap bitmap = null;
        try (InputStream stream = context.getAssets().open(WALLPAPER_ASSET)) {
            bitmap = BitmapFactory.decodeStream(stream);
        } catch (IOException ignored) {
            // Keep the gradient fallback.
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

        // The wrapper supplies the background; the original content stays transparent.
        content.setBackgroundColor(Color.TRANSPARENT);
        wrapper.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return wrapper;
    }

    /** Makes legacy light text and plain buttons readable on the silver surfaces. */
    public static void applySilverText(View view) {
        if (view instanceof Button) {
            Button button = (Button) view;
            button.setBackgroundResource(R.drawable.mine_button_background);
            button.setTextColor(TEXT_PRIMARY);
        } else if (view instanceof EditText) {
            EditText input = (EditText) view;
            input.setTextColor(TEXT_PRIMARY);
            input.setHintTextColor(TEXT_SECONDARY);
            input.setBackgroundResource(R.drawable.rw_glass_input);
        } else if (view instanceof TextView) {
            TextView text = (TextView) view;
            if (isLight(text.getCurrentTextColor())) text.setTextColor(TEXT_PRIMARY);
        } else if (view instanceof Spinner) {
            Spinner spinner = (Spinner) view;
            spinner.setBackgroundResource(R.drawable.rw_glass_input);
            spinner.setPopupBackgroundResource(R.drawable.rw_preference_card_default);
        }

        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                applySilverText(group.getChildAt(i));
            }
        }
    }

    private static boolean isLight(int color) {
        int luminance = (Color.red(color) * 299 + Color.green(color) * 587
                + Color.blue(color) * 114) / 1000;
        return luminance >= 140;
    }
}
