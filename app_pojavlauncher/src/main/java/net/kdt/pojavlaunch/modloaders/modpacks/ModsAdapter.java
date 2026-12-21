package net.kdt.pojavlaunch.modloaders.modpacks;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.graphics.drawable.RoundedBitmapDrawable;
import androidx.core.graphics.drawable.RoundedBitmapDrawableFactory;
import androidx.recyclerview.widget.RecyclerView;

import net.kdt.pojavlaunch.PojavApplication;
import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.modloaders.modpacks.api.ModrinthModsApi;
import net.kdt.pojavlaunch.modloaders.modpacks.api.ModrinthModsApi.InstalledMod;
import net.kdt.pojavlaunch.modloaders.modpacks.api.ModrinthModsApi.ModrinthMod;
import net.kdt.pojavlaunch.modloaders.modpacks.api.ModrinthModsApi.ModrinthVersion;
import net.kdt.pojavlaunch.modloaders.modpacks.imagecache.ImageReceiver;
import net.kdt.pojavlaunch.modloaders.modpacks.imagecache.ModIconCache;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

/** RecyclerView adapter for Modrinth search results and the current profile's JARs. */
public class ModsAdapter extends RecyclerView.Adapter<ModsAdapter.ViewHolder> {
    public interface ModsCallback {
        void onInstall(ModrinthMod mod, ModrinthVersion version, String operationKey);
        void onUpdate(InstalledMod mod, String operationKey);
        void onUninstall(InstalledMod mod);
    }

    private final ModIconCache mIconCache = new ModIconCache();
    private final ModrinthModsApi mApi;
    private final ModsCallback mCallback;
    private final List<ModrinthMod> mBrowseItems = new ArrayList<>();
    private final List<InstalledMod> mInstalledItems = new ArrayList<>();
    private final Set<ViewHolder> mViewHolders = Collections.newSetFromMap(new WeakHashMap<>());
    private final float mCornerDimensionCache;

    private boolean mInstalledMode;
    private String mFilterMcVersion = "";
    private String mFilterLoader = "";
    private String mTargetMcVersion = "";
    private String mTargetLoader = "";
    private String mActiveKey;
    private int mActiveProgress;
    private String mActiveMessage = "";
    private int mBindCounter;

    public ModsAdapter(Resources resources, ModrinthModsApi api, ModsCallback callback) {
        mApi = api;
        mCallback = callback;
        mCornerDimensionCache = resources.getDimension(R.dimen._1sdp) / 250;
    }

    /**
     * Filters control browsing/compatibility. The target is the current profile;
     * installation is enabled only when those two contexts match.
     */
    public void setProfile(String filterMcVersion, String filterLoader,
                           String targetMcVersion, String targetLoader) {
        mFilterMcVersion = value(filterMcVersion);
        mFilterLoader = value(filterLoader);
        mTargetMcVersion = value(targetMcVersion);
        mTargetLoader = value(targetLoader);
        notifyDataSetChanged();
    }

    private static String value(String value) {
        return value == null ? "" : value;
    }

    public void setBrowseItems(List<ModrinthMod> items, boolean append) {
        if (!append) mBrowseItems.clear();
        if (items != null) mBrowseItems.addAll(items);
        notifyDataSetChanged();
    }

    public int getBrowseCount() {
        return mBrowseItems.size();
    }

    public void setInstalledItems(List<InstalledMod> items) {
        mInstalledItems.clear();
        if (items != null) mInstalledItems.addAll(items);
        notifyDataSetChanged();
    }

    public void setInstalledMode(boolean installedMode) {
        if (mInstalledMode == installedMode) return;
        mInstalledMode = installedMode;
        notifyDataSetChanged();
    }

    public boolean isInstalledMode() {
        return mInstalledMode;
    }

    public boolean canInstall() {
        return hasFilterContext() && hasTargetContext()
                && mFilterMcVersion.equals(mTargetMcVersion)
                && mFilterLoader.equals(mTargetLoader);
    }

    private boolean hasFilterContext() {
        return !mFilterMcVersion.isEmpty() && !mFilterLoader.isEmpty();
    }

    private boolean hasTargetContext() {
        return !mTargetMcVersion.isEmpty() && !mTargetLoader.isEmpty();
    }

    public void setOperation(final String key, final int percent, final String message) {
        Tools.runOnUiThread(() -> {
            boolean changed = key == null ? mActiveKey != null : !key.equals(mActiveKey);
            mActiveKey = key;
            mActiveProgress = percent;
            mActiveMessage = value(message);
            if (changed) {
                for (ViewHolder holder : mViewHolders) hideOperation(holder);
            }
            for (ViewHolder holder : mViewHolders) {
                if (key != null && key.equals(holder.boundKey)) showOperation(holder);
            }
        });
    }

    public void clearOperation(final String key) {
        Tools.runOnUiThread(() -> {
            if (key != null && !key.equals(mActiveKey)) return;
            mActiveKey = null;
            mActiveProgress = 0;
            mActiveMessage = "";
            for (ViewHolder holder : mViewHolders) hideOperation(holder);
            notifyDataSetChanged();
        });
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.view_modrinth_mod, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        mViewHolders.add(holder);
        holder.bindId = ++mBindCounter;
        holder.boundKey = null;
        hideOperation(holder);
        if (mInstalledMode) bindInstalled(holder, mInstalledItems.get(position));
        else bindBrowse(holder, mBrowseItems.get(position));
        if (mActiveKey != null && mActiveKey.equals(holder.boundKey)) showOperation(holder);
    }

    @Override
    public int getItemCount() {
        return mInstalledMode ? mInstalledItems.size() : mBrowseItems.size();
    }

    @Override
    public void onViewRecycled(@NonNull ViewHolder holder) {
        if (holder.mImageReceiver != null) {
            mIconCache.cancelImage(holder.mImageReceiver);
            holder.mImageReceiver = null;
        }
        holder.boundKey = null;
        holder.bindId = -1;
        holder.mIconView.setImageDrawable(null);
        if (holder.mThumbnailBitmap != null) {
            holder.mThumbnailBitmap.recycle();
            holder.mThumbnailBitmap = null;
        }
        hideOperation(holder);
        mViewHolders.remove(holder);
        super.onViewRecycled(holder);
    }

    private void bindBrowse(final ViewHolder holder, final ModrinthMod mod) {
        final String key = browseKey(mod);
        holder.boundKey = key;
        holder.versions.clear();
        holder.versionSpinner.setAdapter(null);
        holder.title.setText(mod.title == null || mod.title.isEmpty() ? mod.id : mod.title);
        holder.description.setText(mod.description == null ? "" : mod.description);
        holder.compatibility.setText(hasFilterContext()
                ? R.string.mods_checking_compatibility : R.string.mods_filter_required);
        holder.versionSpinner.setVisibility(View.VISIBLE);
        holder.installButton.setVisibility(View.VISIBLE);
        holder.updateButton.setVisibility(View.GONE);
        holder.uninstallButton.setVisibility(View.GONE);
        holder.installButton.setEnabled(false);
        loadIcon(holder, key, "modrinth_" + mod.id, mod.iconUrl);
        loadCompatibleVersions(holder, mod, key, holder.bindId);
    }

    private void loadCompatibleVersions(final ViewHolder holder, final ModrinthMod mod,
                                        final String key, final int bindId) {
        if (!hasFilterContext()) {
            holder.compatibility.setText(R.string.mods_filter_required);
            return;
        }
        final String mcVersion = mFilterMcVersion;
        final String loader = mFilterLoader;
        PojavApplication.sExecutorService.execute(() -> {
            final List<ModrinthVersion> versions;
            try {
                versions = mApi.getCompatibleVersions(mod.id, mcVersion, loader);
            } catch (final Exception e) {
                Tools.runOnUiThread(() -> {
                    if (!isCurrent(holder, key, bindId)) return;
                    holder.compatibility.setText(R.string.mods_compatibility_error);
                    holder.installButton.setEnabled(false);
                });
                return;
            }
            Tools.runOnUiThread(() -> {
                if (!isCurrent(holder, key, bindId)) return;
                holder.versions = versions;
                Context context = holder.itemView.getContext();
                if (versions.isEmpty()) {
                    holder.compatibility.setText(context.getString(R.string.mods_no_compatible,
                            mcVersion, loader));
                } else if (!canInstall()) {
                    holder.compatibility.setText(R.string.mods_target_mismatch);
                } else {
                    holder.compatibility.setText(context.getString(R.string.mods_compatible_count,
                            versions.size(), mcVersion, loader));
                }
                List<String> names = new ArrayList<>();
                for (ModrinthVersion version : versions) names.add(versionName(version));
                ArrayAdapter<String> adapter = new ArrayAdapter<>(context,
                        android.R.layout.simple_spinner_item, names);
                adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
                holder.versionSpinner.setAdapter(adapter);
                updateBrowseButtons(holder);
            });
        });
    }

    private static String versionName(ModrinthVersion version) {
        if (version.name != null && !version.name.isEmpty()) return version.name;
        if (version.version_number != null && !version.version_number.isEmpty()) return version.version_number;
        return version.id == null ? "" : version.id;
    }

    private void updateBrowseButtons(ViewHolder holder) {
        holder.installButton.setEnabled(canInstall() && !holder.versions.isEmpty() && !isActive(holder.boundKey));
    }

    private void bindInstalled(final ViewHolder holder, final InstalledMod mod) {
        final String key = installedKey(mod);
        holder.boundKey = key;
        holder.versions.clear();
        holder.versionSpinner.setAdapter(null);
        Context context = holder.itemView.getContext();
        holder.title.setText(mod.title == null || mod.title.isEmpty() ? mod.fileName : mod.title);
        if (mod.projectId == null) {
            holder.description.setText(R.string.mods_local_jar);
            holder.compatibility.setText(R.string.mods_no_update_metadata);
        } else {
            holder.description.setText(context.getString(R.string.mods_installed_version,
                    mod.versionName == null ? mod.fileName : mod.versionName));
            holder.compatibility.setText(hasTargetContext()
                    ? R.string.mods_checking_update : R.string.mods_profile_required);
        }
        holder.versionSpinner.setVisibility(View.GONE);
        holder.installButton.setVisibility(View.GONE);
        holder.updateButton.setVisibility(View.VISIBLE);
        holder.uninstallButton.setVisibility(View.VISIBLE);
        holder.updateButton.setEnabled(mod.projectId != null && hasTargetContext() && !isActive(key));
        holder.uninstallButton.setEnabled(!isActive(key));
        String cacheTag = mod.projectId == null
                ? "local_" + Integer.toHexString(mod.fileName.hashCode()) : "modrinth_" + mod.projectId;
        loadIcon(holder, key, cacheTag, mod.iconUrl);
        if (mod.projectId != null && hasTargetContext()) {
            loadUpdateState(holder, mod, key, holder.bindId);
        }
    }

    private void loadUpdateState(final ViewHolder holder, final InstalledMod mod,
                                 final String key, final int bindId) {
        final String mcVersion = mTargetMcVersion;
        final String loader = mTargetLoader;
        PojavApplication.sExecutorService.execute(() -> {
            final List<ModrinthVersion> versions;
            try {
                versions = mApi.getCompatibleVersions(mod.projectId, mcVersion, loader);
            } catch (final Exception e) {
                Tools.runOnUiThread(() -> {
                    if (!isCurrent(holder, key, bindId)) return;
                    holder.compatibility.setText(R.string.mods_update_check_error);
                    holder.updateButton.setEnabled(false);
                });
                return;
            }
            Tools.runOnUiThread(() -> {
                if (!isCurrent(holder, key, bindId)) return;
                Context context = holder.itemView.getContext();
                if (versions.isEmpty()) {
                    holder.compatibility.setText(R.string.mods_no_compatible_update);
                    holder.updateButton.setEnabled(false);
                } else {
                    ModrinthVersion latest = versions.get(0);
                    if (latest.id != null && latest.id.equals(mod.versionId)) {
                        holder.compatibility.setText(R.string.mods_up_to_date);
                        holder.updateButton.setEnabled(false);
                    } else {
                        holder.compatibility.setText(context.getString(R.string.mods_update_available,
                                versionName(latest)));
                        holder.updateButton.setEnabled(!isActive(key));
                    }
                }
            });
        });
    }

    private boolean isCurrent(ViewHolder holder, String key, int bindId) {
        return holder.bindId == bindId && key.equals(holder.boundKey);
    }

    private void loadIcon(final ViewHolder holder, final String key, String cacheTag, String iconUrl) {
        if (holder.mImageReceiver != null) mIconCache.cancelImage(holder.mImageReceiver);
        holder.mImageReceiver = null;
        holder.mIconView.setImageDrawable(null);
        if (holder.mThumbnailBitmap != null) {
            holder.mThumbnailBitmap.recycle();
            holder.mThumbnailBitmap = null;
        }
        if (iconUrl == null || iconUrl.isEmpty()) return;
        final int bindId = holder.bindId;
        holder.mImageReceiver = bitmap -> {
            if (!key.equals(holder.boundKey) || bindId != holder.bindId) {
                bitmap.recycle();
                return;
            }
            holder.mThumbnailBitmap = bitmap;
            RoundedBitmapDrawable drawable = RoundedBitmapDrawableFactory.create(
                    holder.mIconView.getResources(), bitmap);
            drawable.setCornerRadius(mCornerDimensionCache * bitmap.getHeight());
            holder.mIconView.setImageDrawable(drawable);
            holder.mImageReceiver = null;
        };
        mIconCache.getImage(holder.mImageReceiver, cacheTag, iconUrl);
    }

    private boolean isActive(String key) {
        return key != null && key.equals(mActiveKey);
    }

    private void showOperation(ViewHolder holder) {
        holder.operationKey = holder.boundKey;
        holder.progress.setVisibility(View.VISIBLE);
        holder.progress.setProgress(mActiveProgress);
        holder.operationStatus.setText(mActiveMessage);
        holder.operationStatus.setVisibility(View.VISIBLE);
        holder.installButton.setEnabled(false);
        holder.updateButton.setEnabled(false);
        holder.uninstallButton.setEnabled(false);
    }

    private void hideOperation(ViewHolder holder) {
        holder.operationKey = null;
        holder.progress.setVisibility(View.GONE);
        holder.operationStatus.setVisibility(View.GONE);
    }

    private static String browseKey(ModrinthMod mod) {
        return "browse:" + mod.id;
    }

    private static String installedKey(InstalledMod mod) {
        return "installed:" + mod.fileName;
    }

    public class ViewHolder extends RecyclerView.ViewHolder {
        final ImageView mIconView;
        final TextView title;
        final TextView description;
        final TextView compatibility;
        final TextView operationStatus;
        final Spinner versionSpinner;
        final Button installButton;
        final Button updateButton;
        final Button uninstallButton;
        final ProgressBar progress;
        String boundKey;
        String operationKey;
        int bindId = -1;
        List<ModrinthVersion> versions = new ArrayList<>();
        ImageReceiver mImageReceiver;
        Bitmap mThumbnailBitmap;

        ViewHolder(View view) {
            super(view);
            mIconView = view.findViewById(R.id.modrinth_mod_icon);
            title = view.findViewById(R.id.modrinth_mod_title);
            description = view.findViewById(R.id.modrinth_mod_description);
            compatibility = view.findViewById(R.id.modrinth_mod_compatibility);
            operationStatus = view.findViewById(R.id.modrinth_mod_operation_status);
            versionSpinner = view.findViewById(R.id.modrinth_mod_version_spinner);
            installButton = view.findViewById(R.id.modrinth_mod_install);
            updateButton = view.findViewById(R.id.modrinth_mod_update);
            uninstallButton = view.findViewById(R.id.modrinth_mod_uninstall);
            progress = view.findViewById(R.id.modrinth_mod_progress);

            installButton.setOnClickListener(v -> {
                int position = versionSpinner.getSelectedItemPosition();
                if (position < 0 || position >= versions.size() || boundKey == null) return;
                for (ModrinthMod item : mBrowseItems) {
                    if (browseKey(item).equals(boundKey)) {
                        mCallback.onInstall(item, versions.get(position), boundKey);
                        return;
                    }
                }
            });
            updateButton.setOnClickListener(v -> {
                if (!mInstalledMode || boundKey == null) return;
                for (InstalledMod item : mInstalledItems) {
                    if (installedKey(item).equals(boundKey)) {
                        mCallback.onUpdate(item, boundKey);
                        return;
                    }
                }
            });
            uninstallButton.setOnClickListener(v -> {
                if (!mInstalledMode || boundKey == null) return;
                for (InstalledMod item : mInstalledItems) {
                    if (installedKey(item).equals(boundKey)) {
                        mCallback.onUninstall(item);
                        return;
                    }
                }
            });
        }
    }
}
