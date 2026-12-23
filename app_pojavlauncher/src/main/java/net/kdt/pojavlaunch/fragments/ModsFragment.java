package net.kdt.pojavlaunch.fragments;

import android.os.Bundle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.kdt.mcgui.ProgressLayout;

import net.kdt.pojavlaunch.PojavApplication;
import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.utils.RwSilverUi;
import net.kdt.pojavlaunch.modloaders.modpacks.ModsAdapter;
import net.kdt.pojavlaunch.modloaders.modpacks.api.ModrinthModsApi;
import net.kdt.pojavlaunch.modloaders.modpacks.api.ModrinthModsApi.InstalledMod;
import net.kdt.pojavlaunch.modloaders.modpacks.api.ModrinthModsApi.ModrinthMod;
import net.kdt.pojavlaunch.modloaders.modpacks.api.ModrinthModsApi.ModrinthVersion;
import net.kdt.pojavlaunch.modloaders.modpacks.api.ModrinthModsApi.ProfileInfo;
import net.kdt.pojavlaunch.modloaders.modpacks.api.ModrinthModsApi.SearchPage;
import net.kdt.pojavlaunch.progresskeeper.ProgressKeeper;
import net.kdt.pojavlaunch.value.launcherprofiles.LauncherProfiles;
import net.kdt.pojavlaunch.value.launcherprofiles.MinecraftProfile;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Native Android Modrinth mod browser and local mod manager. */
public class ModsFragment extends Fragment implements ModsAdapter.ModsCallback {
    public static final String TAG = "ModsFragment";
    private static final List<String> LOADER_VALUES = Arrays.asList("", "fabric", "forge", "neoforge", "quilt");

    private ModsAdapter mAdapter;
    private ModrinthModsApi mApi;
    private EditText mSearchInput;
    private Spinner mMcVersionSpinner;
    private Spinner mLoaderSpinner;
    private Spinner mSortSpinner;
    private Button mSearchButton;
    private Button mBrowseButton;
    private Button mInstalledButton;
    private Button mRefreshButton;
    private TextView mProfileStatus;
    private TextView mStatusText;
    private ProgressBar mProgressBar;

    private MinecraftProfile mProfile;
    private File mModsDirectory;
    private String mTargetMcVersion = "";
    private String mTargetLoader = "";
    private String mSelectedMcVersion = "";
    private String mSelectedLoader = "";
    private List<String> mMcValues = new ArrayList<>();
    private final Set<String> mMcVersionChoices = new LinkedHashSet<>();
    private boolean mUpdatingMcSpinner;
    private boolean mInstalledMode;
    private boolean mSettingUp;
    private boolean mSearchInProgress;
    private boolean mInstalledLoading;
    private volatile boolean mOperationInProgress;
    private int mListRequestGeneration;
    private int mPage;
    private boolean mEndReached;

    public ModsFragment() {
        super(R.layout.fragment_mods);
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mApi = new ModrinthModsApi();
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        return RwSilverUi.wrapWithWallpaper(inflater.getContext(),
                super.onCreateView(inflater, container, savedInstanceState));
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        RwSilverUi.applySilverText(view);
        mSearchInput = view.findViewById(R.id.mods_search_input);
        mMcVersionSpinner = view.findViewById(R.id.mods_mc_version_spinner);
        mLoaderSpinner = view.findViewById(R.id.mods_loader_spinner);
        mSortSpinner = view.findViewById(R.id.mods_sort_spinner);
        mSearchButton = view.findViewById(R.id.mods_search);
        mBrowseButton = view.findViewById(R.id.mods_browse);
        mInstalledButton = view.findViewById(R.id.mods_installed);
        mRefreshButton = view.findViewById(R.id.mods_refresh);
        mProfileStatus = view.findViewById(R.id.mods_profile_status);
        mStatusText = view.findViewById(R.id.mods_status);
        mProgressBar = view.findViewById(R.id.mods_progress);

        RecyclerView list = view.findViewById(R.id.mods_list);
        list.setLayoutManager(new LinearLayoutManager(getContext()));
        mAdapter = new ModsAdapter(getResources(), mApi, this);
        list.setAdapter(mAdapter);
        list.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                LinearLayoutManager manager = (LinearLayoutManager) recyclerView.getLayoutManager();
                if (manager != null && !mInstalledMode && dy > 0 && !mEndReached
                        && !mSearchInProgress && !mOperationInProgress
                        && manager.findLastVisibleItemPosition() >= mAdapter.getItemCount() - 3) {
                    search(false);
                }
            }
        });

        mSettingUp = true;
        setupProfile();
        setupSort();
        setupListeners();
        mSettingUp = false;
        updateControls();
        search(true);
        loadGameVersions();
    }

    private void setupProfile() {
        ProfileInfo info = new ProfileInfo();
        try {
            LauncherProfiles.load();
            try {
                mProfile = LauncherProfiles.getCurrentProfile();
            } catch (RuntimeException e) {
                if (LauncherProfiles.mainProfileJson != null
                        && LauncherProfiles.mainProfileJson.profiles != null
                        && !LauncherProfiles.mainProfileJson.profiles.isEmpty()) {
                    mProfile = LauncherProfiles.mainProfileJson.profiles.values().iterator().next();
                }
            }
            info = ModrinthModsApi.getProfileInfo(mProfile);
            if (mProfile != null) mModsDirectory = mApi.getModsDirectory(mProfile);
        } catch (Exception e) {
            mProfile = null;
            mModsDirectory = null;
            info = new ProfileInfo();
        }

        mTargetMcVersion = info.valid ? info.mcVersion : "";
        mTargetLoader = info.valid ? info.loader : "";
        mSelectedMcVersion = mTargetMcVersion;
        mSelectedLoader = mTargetLoader;

        mMcVersionChoices.clear();
        mMcVersionChoices.add("");
        if (LauncherProfiles.mainProfileJson != null
                && LauncherProfiles.mainProfileJson.profiles != null) {
            for (MinecraftProfile profile : LauncherProfiles.mainProfileJson.profiles.values()) {
                ProfileInfo profileInfo = ModrinthModsApi.getProfileInfo(profile);
                if (profileInfo.valid) mMcVersionChoices.add(profileInfo.mcVersion);
            }
        }
        if (info.valid) mMcVersionChoices.add(info.mcVersion);
        if (!mSelectedMcVersion.isEmpty()) mMcVersionChoices.add(mSelectedMcVersion);
        updateMcVersionSpinner();

        List<String> loaderLabels = new ArrayList<>();
        loaderLabels.add(getString(R.string.mods_all_loaders));
        loaderLabels.add(getString(R.string.mods_loader_fabric));
        loaderLabels.add(getString(R.string.mods_loader_forge));
        loaderLabels.add(getString(R.string.mods_loader_neoforge));
        loaderLabels.add(getString(R.string.mods_loader_quilt));
        setSpinnerItems(mLoaderSpinner, loaderLabels);
        int loaderIndex = LOADER_VALUES.indexOf(mSelectedLoader);
        mLoaderSpinner.setSelection(loaderIndex < 0 ? 0 : loaderIndex);

        if (mProfile == null || !info.valid) {
            mProfileStatus.setText(R.string.mods_profile_required);
        } else if (info.loader.isEmpty()) {
            mProfileStatus.setText(getString(R.string.mods_target_profile, info.mcVersion,
                    getString(R.string.mods_vanilla)));
        } else {
            mProfileStatus.setText(getString(R.string.mods_target_profile, info.mcVersion, info.loader));
        }
        mAdapter.setProfile(mSelectedMcVersion, mSelectedLoader, mTargetMcVersion, mTargetLoader);
    }

    private void updateMcVersionSpinner() {
        if (mMcVersionSpinner == null) return;
        mUpdatingMcSpinner = true;
        try {
            mMcValues = new ArrayList<>(mMcVersionChoices);
            List<String> mcLabels = new ArrayList<>();
            for (String value : mMcValues) {
                mcLabels.add(value.isEmpty() ? getString(R.string.mods_all_mc_versions) : value);
            }
            setSpinnerItems(mMcVersionSpinner, mcLabels);
            int mcIndex = mMcValues.indexOf(mSelectedMcVersion);
            int selectedIndex = mcIndex < 0 ? 0 : mcIndex;
            mMcVersionSpinner.setSelection(selectedIndex);
            mSelectedMcVersion = mMcValues.get(selectedIndex);
        } finally {
            mUpdatingMcSpinner = false;
        }
    }

    private void loadGameVersions() {
        PojavApplication.sExecutorService.execute(() -> {
            try {
                final List<String> versions = mApi.getGameVersions();
                Tools.runOnUiThread(() -> {
                    if (!isAdded() || getView() == null) return;
                    for (String version : versions) {
                        if (version != null && !version.isEmpty()) mMcVersionChoices.add(version);
                    }
                    updateMcVersionSpinner();
                });
            } catch (Exception e) {
                // Profile versions remain usable if the optional tag request fails.
                Log.w(TAG, "Could not load Modrinth game versions", e);
            }
        });
    }

    private void setupSort() {
        setSpinnerItems(mSortSpinner, Arrays.asList(
                getString(R.string.mods_sort_relevance), getString(R.string.mods_sort_downloads),
                getString(R.string.mods_sort_updates), getString(R.string.mods_sort_newest)));
    }

    private void setupListeners() {
        mSearchButton.setOnClickListener(v -> {
            mInstalledMode = false;
            mAdapter.setInstalledMode(false);
            search(true);
        });
        mBrowseButton.setOnClickListener(v -> {
            mSearchInput.setText("");
            mInstalledMode = false;
            mAdapter.setInstalledMode(false);
            search(true);
        });
        mInstalledButton.setOnClickListener(v -> showInstalled());
        mRefreshButton.setOnClickListener(v -> {
            if (mInstalledMode) showInstalled();
            else search(true);
        });
        mSearchInput.setOnEditorActionListener((v, actionId, event) -> {
            mInstalledMode = false;
            mAdapter.setInstalledMode(false);
            search(true);
            return true;
        });

        mMcVersionSpinner.setOnItemSelectedListener(new SimpleItemSelectedListener() {
            @Override
            public void onItemSelected(int position) {
                mSelectedMcVersion = position <= 0 || position >= mMcValues.size()
                        ? "" : mMcValues.get(position);
                onFiltersChanged();
            }
        });
        mLoaderSpinner.setOnItemSelectedListener(new SimpleItemSelectedListener() {
            @Override
            public void onItemSelected(int position) {
                mSelectedLoader = position <= 0 || position >= LOADER_VALUES.size()
                        ? "" : LOADER_VALUES.get(position);
                onFiltersChanged();
            }
        });
        mSortSpinner.setOnItemSelectedListener(new SimpleItemSelectedListener() {
            @Override
            public void onItemSelected(int position) {
                onFiltersChanged();
            }
        });
    }

    private void onFiltersChanged() {
        if (mSettingUp || mUpdatingMcSpinner || mAdapter == null) return;
        mAdapter.setProfile(mSelectedMcVersion, mSelectedLoader, mTargetMcVersion, mTargetLoader);
        if (mInstalledMode) showInstalled();
        else search(true);
    }

    private static void setSpinnerItems(Spinner spinner, List<String> items) {
        ArrayAdapter<String> adapter = new ArrayAdapter<>(spinner.getContext(),
                android.R.layout.simple_spinner_item, items);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
    }

    private String sort() {
        switch (mSortSpinner.getSelectedItemPosition()) {
            case 1: return "downloads";
            case 2: return "updated";
            case 3: return "newest";
            default: return "relevance";
        }
    }

    private void search(final boolean reset) {
        if (mOperationInProgress) return;
        if (!reset && (mSearchInProgress || mEndReached)) return;
        mInstalledMode = false;
        mAdapter.setInstalledMode(false);
        mInstalledLoading = false;
        if (reset) {
            mPage = 0;
            mEndReached = false;
        }
        final int requestedPage = reset ? 0 : mPage + 1;
        final int request = ++mListRequestGeneration;
        mSearchInProgress = true;
        mProgressBar.setVisibility(View.VISIBLE);
        mStatusText.setText(R.string.mods_searching);
        updateControls();

        final String query = mSearchInput.getText().toString().trim();
        final String mcVersion = mSelectedMcVersion;
        final String loader = mSelectedLoader;
        final String sort = sort();
        PojavApplication.sExecutorService.execute(() -> {
            try {
                final SearchPage page = mApi.search(query, mcVersion, loader, sort, requestedPage);
                Tools.runOnUiThread(() -> {
                    if (!isAdded() || getView() == null || request != mListRequestGeneration) return;
                    mPage = requestedPage;
                    mEndReached = page.items.size() < ModrinthModsApi.PAGE_SIZE
                            || page.offset + page.items.size() >= page.total;
                    mAdapter.setBrowseItems(page.items, !reset);
                    mStatusText.setText(mAdapter.getBrowseCount() == 0
                            ? getString(R.string.mods_no_mods)
                            : getString(R.string.mods_results_count, mAdapter.getBrowseCount()));
                    finishSearch(request);
                });
            } catch (final Exception e) {
                Tools.runOnUiThread(() -> {
                    if (!isAdded() || getView() == null || request != mListRequestGeneration) return;
                    mStatusText.setText(errorMessage(e));
                    finishSearch(request);
                    Tools.showError(getContext(), e);
                });
            }
        });
    }

    private void finishSearch(int request) {
        if (request != mListRequestGeneration) return;
        mSearchInProgress = false;
        mProgressBar.setVisibility(View.GONE);
        updateControls();
    }

    private void showInstalled() {
        if (mOperationInProgress) return;
        mInstalledMode = true;
        mAdapter.setInstalledMode(true);
        mSearchInProgress = false;
        mInstalledLoading = true;
        final int request = ++mListRequestGeneration;
        mProgressBar.setVisibility(View.VISIBLE);
        mStatusText.setText(R.string.mods_loading_installed);
        updateControls();
        PojavApplication.sExecutorService.execute(() -> {
            try {
                final List<InstalledMod> items = mApi.listInstalled(mModsDirectory);
                Tools.runOnUiThread(() -> {
                    if (!isAdded() || getView() == null || request != mListRequestGeneration) return;
                    mAdapter.setInstalledItems(items);
                    mStatusText.setText(items.isEmpty() ? getString(R.string.mods_no_installed)
                            : getString(R.string.mods_installed_count, items.size()));
                    mInstalledLoading = false;
                    mProgressBar.setVisibility(View.GONE);
                    updateControls();
                });
            } catch (final Exception e) {
                Tools.runOnUiThread(() -> {
                    if (!isAdded() || getView() == null || request != mListRequestGeneration) return;
                    mStatusText.setText(errorMessage(e));
                    mInstalledLoading = false;
                    mProgressBar.setVisibility(View.GONE);
                    updateControls();
                });
            }
        });
    }

    private void updateControls() {
        if (mSearchButton == null) return;
        boolean busy = mSearchInProgress || mInstalledLoading || mOperationInProgress;
        mSearchButton.setEnabled(!busy);
        mBrowseButton.setEnabled(!busy);
        mInstalledButton.setEnabled(!busy);
        mRefreshButton.setEnabled(!busy);
        mMcVersionSpinner.setEnabled(!busy);
        mLoaderSpinner.setEnabled(!busy);
        mSortSpinner.setEnabled(!busy);
        if (mOperationInProgress) mProgressBar.setVisibility(View.VISIBLE);
    }

    private static String errorMessage(Exception error) {
        return error.getMessage() == null || error.getMessage().isEmpty()
                ? error.getClass().getSimpleName() : error.getMessage();
    }

    @Override
    public void onInstall(ModrinthMod mod, ModrinthVersion version, String operationKey) {
        if (mModsDirectory == null || mTargetLoader.isEmpty()) {
            Toast.makeText(getContext(), R.string.mods_profile_required, Toast.LENGTH_SHORT).show();
            return;
        }
        if (!mAdapter.canInstall()) {
            Toast.makeText(getContext(), R.string.mods_target_mismatch, Toast.LENGTH_SHORT).show();
            return;
        }
        final File modsDirectory = mModsDirectory;
        final String mcVersion = mTargetMcVersion;
        final String loader = mTargetLoader;
        runOperation(operationKey, R.string.mods_install_success, () -> mApi.install(mod, version, modsDirectory,
                mcVersion, loader, (percent, message) -> mAdapter.setOperation(operationKey, percent, message)));
    }

    @Override
    public void onUpdate(InstalledMod mod, String operationKey) {
        if (mModsDirectory == null || mTargetLoader.isEmpty()) {
            Toast.makeText(getContext(), R.string.mods_profile_required, Toast.LENGTH_SHORT).show();
            return;
        }
        final File modsDirectory = mModsDirectory;
        final String mcVersion = mTargetMcVersion;
        final String loader = mTargetLoader;
        runOperation(operationKey, R.string.mods_updated, () -> mApi.update(mod, modsDirectory,
                mcVersion, loader, (percent, message) -> mAdapter.setOperation(operationKey, percent, message)));
    }

    @Override
    public void onUninstall(final InstalledMod mod) {
        if (mModsDirectory == null) {
            Toast.makeText(getContext(), R.string.mods_profile_required, Toast.LENGTH_SHORT).show();
            return;
        }
        RwSilverUi.applyDialog(new AlertDialog.Builder(requireContext())
                .setTitle(R.string.mods_uninstall)
                .setMessage(getString(R.string.mods_uninstall_confirm,
                        mod.title == null ? mod.fileName : mod.title))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.mods_uninstall, (dialog, which) -> {
                    final File modsDirectory = mModsDirectory;
                    runOperation("installed:" + mod.fileName, R.string.mods_uninstalled,
                            () -> mApi.uninstall(mod, modsDirectory));
                })
                .show());
    }

    private interface ModOperation {
        void run() throws Exception;
    }

    private void runOperation(final String key, final int successMessage, final ModOperation operation) {
        if (mOperationInProgress || ProgressKeeper.hasOngoingTasks()) {
            Toast.makeText(getContext(), R.string.tasks_ongoing, Toast.LENGTH_SHORT).show();
            return;
        }
        mOperationInProgress = true;
        mProgressBar.setVisibility(View.VISIBLE);
        mAdapter.setOperation(key, 0, getString(R.string.mods_preparing));
        ProgressLayout.setProgress(ProgressLayout.INSTALL_MOD, 0, getString(R.string.mods_preparing));
        updateControls();
        PojavApplication.sExecutorService.execute(() -> {
            Exception failure = null;
            try {
                operation.run();
            } catch (Exception e) {
                failure = e;
            }
            final Exception operationFailure = failure;
            ProgressLayout.clearProgress(ProgressLayout.INSTALL_MOD);
            mOperationInProgress = false;
            Tools.runOnUiThread(() -> {
                if (!isAdded() || getView() == null) return;
                mAdapter.clearOperation(key);
                mProgressBar.setVisibility(View.GONE);
                updateControls();
                if (operationFailure != null) {
                    Tools.showError(getContext(), operationFailure);
                } else {
                    Toast.makeText(getContext(), successMessage, Toast.LENGTH_SHORT).show();
                    showInstalled();
                }
            });
        });
    }

    @Override
    public void onDestroyView() {
        mListRequestGeneration++;
        super.onDestroyView();
    }

    private abstract static class SimpleItemSelectedListener implements android.widget.AdapterView.OnItemSelectedListener {
        public abstract void onItemSelected(int position);

        @Override
        public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
            onItemSelected(position);
        }

        @Override
        public void onNothingSelected(android.widget.AdapterView<?> parent) {
        }
    }
}
