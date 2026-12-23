package net.kdt.pojavlaunch.fragments;

import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import net.kdt.pojavlaunch.PojavApplication;
import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.extra.ExtraConstants;
import net.kdt.pojavlaunch.extra.ExtraCore;
import net.kdt.pojavlaunch.utils.RwSilverUi;
import net.kdt.pojavlaunch.utils.SkinImportUtils;

import java.io.File;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class LocalLoginFragment extends Fragment {
    public static final String TAG = "LOCAL_LOGIN_FRAGMENT";
    private static final String STATE_SKIN_PATH = "local_login_imported_skin_path";
    private static final String STATE_SKIN_NAME = "local_login_imported_skin_name";

    private final Pattern mUsernameValidationPattern;
    private EditText mUsernameEditText;
    private ImageView mSkinPreview;
    private TextView mSkinEmpty;
    private TextView mSkinStatus;
    private byte[] mImportedSkin;
    private File mImportedSkinFile;
    private String mImportedSkinName;

    private final ActivityResultLauncher<String[]> mSkinPicker = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(), this::onSkinPicked);

    public LocalLoginFragment(){
        super(R.layout.fragment_local_login);
        mUsernameValidationPattern = Pattern.compile("^[a-zA-Z0-9_]*$");
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            mImportedSkinName = savedInstanceState.getString(STATE_SKIN_NAME);
            String path = savedInstanceState.getString(STATE_SKIN_PATH);
            if (path != null) {
                mImportedSkinFile = new File(path);
                try {
                    mImportedSkin = SkinImportUtils.readPng(mImportedSkinFile);
                } catch (Exception error) {
                    Log.w(TAG, "Could not restore imported skin", error);
                    mImportedSkinFile = null;
                }
            }
        }
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        // Use the same Squid Coast wallpaper and silver scrim as the other RW
        // native screens, while leaving the existing form and listeners intact.
        return RwSilverUi.wrapWithWallpaper(inflater.getContext(),
                super.onCreateView(inflater, container, savedInstanceState));
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        RwSilverUi.applySilverText(view);
        // Keep the dashboard's light silver action gradients instead of the
        // flat legacy button background applied by the shared helper.
        view.findViewById(R.id.login_button).setBackgroundResource(
                R.drawable.local_login_button_background);
        view.findViewById(R.id.local_skin_import).setBackgroundResource(
                R.drawable.local_login_import_background);
        mUsernameEditText = view.findViewById(R.id.login_edit_email);
        mUsernameEditText.setBackgroundResource(R.drawable.local_login_input_background);
        mSkinPreview = view.findViewById(R.id.local_skin_preview);
        mSkinEmpty = view.findViewById(R.id.local_skin_empty);
        mSkinStatus = view.findViewById(R.id.local_skin_status);
        view.findViewById(R.id.local_skin_import).setOnClickListener(v ->
                mSkinPicker.launch(new String[]{"image/png"}));
        view.findViewById(R.id.login_button).setOnClickListener(v -> {
            if(!checkEditText()) {
                Context context = v.getContext();
                Tools.dialog(context, context.getString(R.string.local_login_bad_username_title), context.getString(R.string.local_login_bad_username_text));
                return;
            }

            String username = mUsernameEditText.getText().toString();
            // The existing account spinner creates the real local account. The optional
            // third value carries only the already validated, user-selected PNG.
            ExtraCore.setValue(ExtraConstants.MOJANG_LOGIN_TODO, new String[]{
                    username, "", SkinImportUtils.encode(mImportedSkin) });

            // Return to the dashboard root after creating the real local account.
            Tools.backToMainMenu(requireActivity());
        });
        if (mImportedSkin != null) showImportedSkin();
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_SKIN_PATH, mImportedSkinFile == null ? null : mImportedSkinFile.getAbsolutePath());
        outState.putString(STATE_SKIN_NAME, mImportedSkinName);
    }

    private void onSkinPicked(Uri uri) {
        if (uri == null) return;
        Context context = requireContext().getApplicationContext();
        String fileName = skinFileName(context, uri);
        if (mSkinStatus != null) mSkinStatus.setText(R.string.local_login_skin_loading);
        PojavApplication.sExecutorService.execute(() -> {
            try {
                byte[] bytes = SkinImportUtils.readPng(context.getContentResolver(), uri);
                File saved = SkinImportUtils.savePng(context, fileName, bytes);
                Tools.runOnUiThread(() -> {
                    mImportedSkin = bytes;
                    mImportedSkinFile = saved;
                    mImportedSkinName = saved.getName();
                    if (getView() != null) showImportedSkin();
                });
            } catch (final Exception error) {
                Log.w(TAG, "Could not import skin", error);
                Tools.runOnUiThread(() -> {
                    if (getView() != null) mSkinStatus.setText(R.string.local_login_skin_error);
                });
            }
        });
    }

    private String skinFileName(Context context, Uri uri) {
        String name = null;
        try (Cursor cursor = context.getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (column >= 0) name = cursor.getString(column);
            }
        } catch (RuntimeException error) {
            Log.w(TAG, "Could not read selected image name", error);
        }
        if (name == null) name = uri.getLastPathSegment();
        if (name == null || !name.toLowerCase(Locale.ROOT).endsWith(".png")) name = "skin.png";
        return name;
    }

    private void showImportedSkin() {
        if (mImportedSkin == null || mSkinPreview == null) return;
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(mImportedSkin, 0, mImportedSkin.length, bounds);
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = Math.max(1, Math.min(bounds.outWidth, bounds.outHeight) / 1024);
        Bitmap bitmap = BitmapFactory.decodeByteArray(mImportedSkin, 0, mImportedSkin.length, options);
        if (bitmap == null) {
            mSkinStatus.setText(R.string.local_login_skin_error);
            return;
        }
        mSkinPreview.setImageBitmap(bitmap);
        mSkinPreview.setVisibility(View.VISIBLE);
        mSkinEmpty.setVisibility(View.GONE);
        mSkinStatus.setText(getString(R.string.local_login_skin_saved, mImportedSkinName));
    }

    /** @return Whether the mail (and password) text are eligible to make an auth request  */
    private boolean checkEditText(){
        String text = mUsernameEditText.getText().toString();
        Matcher matcher = mUsernameValidationPattern.matcher(text);
        return !(text.isEmpty()
                || text.length() < 3
                || text.length() > 16
                || !matcher.matches()
                || Tools.DIR_ACCOUNT_NEW == null
                || new File(Tools.DIR_ACCOUNT_NEW, text + ".json").exists()
        );
    }
}
