package net.kdt.pojavlaunch.modloaders.modpacks.api;

import com.google.gson.JsonArray;
import com.kdt.mcgui.ProgressLayout;

import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.progresskeeper.ProgressKeeper;
import net.kdt.pojavlaunch.utils.DownloadUtils;
import net.kdt.pojavlaunch.utils.FileUtils;
import net.kdt.pojavlaunch.value.launcherprofiles.MinecraftProfile;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Modrinth v2 client for individual mods. This class deliberately does not share
 * the modpack installer: modpacks and mods have different destination layouts.
 */
public class ModrinthModsApi {
    public static final String BASE_URL = "https://api.modrinth.com/v2";
    public static final int PAGE_SIZE = 50;
    private static final String METADATA_FILE = ".rwlauncher-modrinth-mods.json";
    private static final int CONNECT_TIMEOUT = 15000;
    private static final int READ_TIMEOUT = 30000;

    private final Map<String, String> mHeaders = new HashMap<>();

    public ModrinthModsApi() {
        mHeaders.put("User-Agent", "RwLauncher/1.0 (https://github.com/project45Record-bit/RwLauncher)");
        mHeaders.put("Accept", "application/json");
    }

    public interface OperationCallback {
        void onProgress(int percent, String message);
    }

    public static class ProfileInfo {
        public String mcVersion = "";
        public String loader = "";
        /** True when lastVersionId contains a concrete Minecraft version. */
        public boolean valid = false;
    }

    public static class ModrinthMod {
        public String id;
        public String slug;
        public String title;
        public String description;
        public String iconUrl;
        public String[] categories;
        public String[] loaders;
        public String[] gameVersions;
    }

    public static class ModrinthVersion {
        public String id;
        public String project_id;
        public String name;
        public String version_number;
        public String date_published;
        public String version_type;
        public String[] game_versions;
        public String[] loaders;
        public Dependency[] dependencies;
        public ModrinthFile[] files;
    }

    public static class Dependency {
        public String version_id;
        public String project_id;
        public String dependency_type;
    }

    public static class ModrinthFile {
        public String url;
        public String filename;
        public long size;
        public boolean primary;
        public Hashes hashes;
    }

    public static class Hashes {
        public String sha1;
        public String sha512;
    }

    public static class InstalledMod {
        public File file;
        public String fileName;
        public String projectId;
        public String versionId;
        public String title;
        public String iconUrl;
        public String versionName;
        public String datePublished;
        public boolean dependency;
    }

    public static class SearchPage {
        public final List<ModrinthMod> items;
        public final int total;
        public final int offset;

        SearchPage(List<ModrinthMod> items, int total, int offset) {
            this.items = items;
            this.total = total;
            this.offset = offset;
        }
    }

    private static class InstallRecord {
        public String fileName;
        public String projectId;
        public String versionId;
        public String title;
        public String iconUrl;
        public String versionName;
        public String datePublished;
        public boolean dependency;
    }

    private static class DownloadFile {
        final ModrinthVersion version;
        final ModrinthFile file;
        final String fileName;

        DownloadFile(ModrinthVersion version, ModrinthFile file, String fileName) {
            this.version = version;
            this.file = file;
            this.fileName = fileName;
        }
    }

    private static class SearchHit {
        public String project_id;
        public String slug;
        public String title;
        public String description;
        public String icon_url;
        public String[] categories;
        public String[] loaders;
        public String[] versions;
        public String[] game_versions;
    }

    private static class SearchResponse {
        public List<SearchHit> hits;
        public int total_hits;
    }

    private static class GameVersionTag {
        public String version;
        public String version_type;
        public String date;
        public boolean major;
    }

    private String encode(String value) throws IOException {
        try {
            return URLEncoder.encode(value, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IOException(e);
        }
    }

    private String path(String value) throws IOException {
        return encode(value == null ? "" : value);
    }

    /** Perform a request without hiding HTTP errors behind a null response. */
    private <T> T get(String endpoint, Map<String, String> query, Class<T> type) throws IOException {
        StringBuilder url = new StringBuilder(BASE_URL).append('/').append(endpoint);
        if (query != null && !query.isEmpty()) {
            url.append('?');
            boolean first = true;
            for (Map.Entry<String, String> entry : query.entrySet()) {
                if (!first) url.append('&');
                first = false;
                url.append(encode(entry.getKey())).append('=').append(encode(entry.getValue()));
            }
        }

        HttpURLConnection connection = (HttpURLConnection) new URL(url.toString()).openConnection();
        try {
            connection.setConnectTimeout(CONNECT_TIMEOUT);
            connection.setReadTimeout(READ_TIMEOUT);
            connection.setRequestMethod("GET");
            for (Map.Entry<String, String> header : mHeaders.entrySet()) {
                connection.setRequestProperty(header.getKey(), header.getValue());
            }
            int responseCode = connection.getResponseCode();
            if (responseCode < 200 || responseCode >= 300) {
                InputStream errorStream = connection.getErrorStream();
                String errorBody = errorStream == null ? "" : Tools.read(errorStream);
                throw new IOException("Modrinth request failed (HTTP " + responseCode + "): "
                        + (errorBody.isEmpty() ? connection.getResponseMessage() : errorBody));
            }
            InputStream inputStream = connection.getInputStream();
            String raw = Tools.read(inputStream);
            try {
                T result = Tools.GLOBAL_GSON.fromJson(raw, type);
                if (result == null) throw new IOException("Empty Modrinth response: " + endpoint);
                return result;
            } catch (RuntimeException e) {
                throw new IOException("Invalid Modrinth response: " + endpoint, e);
            }
        } finally {
            connection.disconnect();
        }
    }

    private static JsonArray facet(String value) {
        JsonArray array = new JsonArray();
        array.add(value);
        return array;
    }

    /**
     * Search mods using Modrinth's real v2 search endpoint. Pages are zero based.
     */
    public SearchPage search(String query, String mcVersion, String loader, String index, int page)
            throws IOException {
        return searchAtOffset(query, mcVersion, loader, index, Math.max(0, page) * PAGE_SIZE);
    }

    public SearchPage searchAtOffset(String query, String mcVersion, String loader, String index, int offset)
            throws IOException {
        JsonArray facets = new JsonArray();
        facets.add(facet("project_type:mod"));
        if (mcVersion != null && !mcVersion.isEmpty()) facets.add(facet("versions:" + mcVersion));
        if (loader != null && !loader.isEmpty()) facets.add(facet("categories:" + loader));

        Map<String, String> params = new LinkedHashMap<>();
        params.put("query", query == null ? "" : query);
        params.put("facets", facets.toString());
        params.put("limit", String.valueOf(PAGE_SIZE));
        params.put("offset", String.valueOf(offset));
        params.put("index", index == null || index.isEmpty() ? "relevance" : index);
        SearchResponse response = get("search", params, SearchResponse.class);

        List<ModrinthMod> items = new ArrayList<>();
        if (response.hits != null) {
            for (SearchHit hit : response.hits) {
                if (hit == null || hit.project_id == null) continue;
                ModrinthMod mod = new ModrinthMod();
                mod.id = hit.project_id;
                mod.slug = hit.slug;
                mod.title = hit.title;
                mod.description = hit.description;
                mod.iconUrl = hit.icon_url;
                mod.categories = hit.categories;
                mod.loaders = hit.loaders;
                mod.gameVersions = hit.versions != null ? hit.versions : hit.game_versions;
                items.add(mod);
            }
        }
        return new SearchPage(items, response.total_hits, offset);
    }

    /** Convenience overload for callers that already use an offset. */
    public SearchPage search(String query, String mcVersion, String loader, int offset) throws IOException {
        return searchAtOffset(query, mcVersion, loader, "relevance", Math.max(0, offset));
    }

    /** Official Modrinth game-version tags, used to populate the native filter. */
    public List<String> getGameVersions() throws IOException {
        GameVersionTag[] tags = get("tag/game_version", null, GameVersionTag[].class);
        List<String> versions = new ArrayList<>();
        if (tags != null) {
            for (GameVersionTag tag : tags) {
                if (tag != null && tag.version != null && !tag.version.isEmpty()) versions.add(tag.version);
            }
        }
        return versions;
    }

    public List<ModrinthVersion> getVersions(String projectId) throws IOException {
        ModrinthVersion[] versions = get("project/" + path(projectId) + "/version", null,
                ModrinthVersion[].class);
        return versions == null ? new ArrayList<>() : new ArrayList<>(Arrays.asList(versions));
    }

    public ModrinthVersion getVersion(String versionId) throws IOException {
        return get("version/" + path(versionId), null, ModrinthVersion.class);
    }

    public boolean isCompatible(ModrinthVersion version, String mcVersion, String loader) {
        if (version == null) return false;
        if (mcVersion != null && !mcVersion.isEmpty()
                && (version.game_versions == null
                || !Arrays.asList(version.game_versions).contains(mcVersion))) return false;
        if (loader != null && !loader.isEmpty()
                && (version.loaders == null || !Arrays.asList(version.loaders).contains(loader))) return false;
        return true;
    }

    public List<ModrinthVersion> getCompatibleVersions(String projectId, String mcVersion, String loader)
            throws IOException {
        List<ModrinthVersion> result = new ArrayList<>();
        for (ModrinthVersion version : getVersions(projectId)) {
            if (isCompatible(version, mcVersion, loader)) result.add(version);
        }
        Collections.sort(result, new Comparator<ModrinthVersion>() {
            @Override
            public int compare(ModrinthVersion left, ModrinthVersion right) {
                String leftDate = left.date_published == null ? "" : left.date_published;
                String rightDate = right.date_published == null ? "" : right.date_published;
                int dateComparison = rightDate.compareTo(leftDate);
                if (dateComparison != 0) return dateComparison;
                return versionType(right) - versionType(left);
            }
        });
        return result;
    }

    private static int versionType(ModrinthVersion version) {
        if (version == null || version.version_type == null) return 0;
        if ("release".equals(version.version_type)) return 3;
        if ("beta".equals(version.version_type)) return 2;
        if ("alpha".equals(version.version_type)) return 1;
        return 0;
    }

    /** Parse the version IDs written by Pojav's vanilla, Forge, Fabric and Quilt installers. */
    public static ProfileInfo getProfileInfo(MinecraftProfile profile) {
        ProfileInfo info = new ProfileInfo();
        if (profile == null || profile.lastVersionId == null || profile.lastVersionId.isEmpty()) return info;
        String id = profile.lastVersionId;
        if (id.startsWith("fabric-loader-")) {
            info.loader = "fabric";
            info.mcVersion = afterLoaderVersion(id, "fabric-loader-");
        } else if (id.startsWith("quilt-loader-")) {
            info.loader = "quilt";
            info.mcVersion = afterLoaderVersion(id, "quilt-loader-");
        } else if (id.startsWith("fabric-")) {
            info.loader = "fabric";
            info.mcVersion = afterLoaderVersion(id, "fabric-");
        } else if (id.startsWith("quilt-")) {
            info.loader = "quilt";
            info.mcVersion = afterLoaderVersion(id, "quilt-");
        } else if (id.startsWith("neoforge-")) {
            info.loader = "neoforge";
            info.mcVersion = afterLoaderVersion(id, "neoforge-");
        } else if (id.startsWith("forge-")) {
            info.loader = "forge";
            info.mcVersion = afterLoaderVersion(id, "forge-");
        } else {
            int neoForge = id.indexOf("-neoforge-");
            int forge = id.indexOf("-forge-");
            if (neoForge >= 0) {
                info.loader = "neoforge";
                info.mcVersion = id.substring(0, neoForge);
            } else if (forge >= 0) {
                info.loader = "forge";
                info.mcVersion = id.substring(0, forge);
            } else {
                info.mcVersion = id;
            }
        }
        info.valid = isConcreteVersion(info.mcVersion);
        return info;
    }

    private static String afterLoaderVersion(String value, String prefix) {
        String remainder = value.substring(prefix.length());
        int dash = remainder.indexOf('-');
        return dash < 0 ? "" : remainder.substring(dash + 1);
    }

    private static boolean isConcreteVersion(String value) {
        return value != null && !value.isEmpty() && !value.startsWith("latest-")
                && !"Unknown".equals(value);
    }

    /** Return the mods directory belonging to the selected launcher profile. */
    public File getModsDirectory(MinecraftProfile profile) {
        if (profile == null) throw new IllegalArgumentException("A launcher profile is required");
        return new File(Tools.getGameDirPath(profile), "mods");
    }

    private List<ModrinthVersion> resolveRequiredVersions(ModrinthVersion root, String mcVersion,
                                                           String loader) throws IOException {
        LinkedHashMap<String, ModrinthVersion> versions = new LinkedHashMap<>();
        HashMap<String, String> projects = new HashMap<>();
        collectRequired(root, mcVersion, loader, versions, projects);
        return new ArrayList<>(versions.values());
    }

    private void collectRequired(ModrinthVersion version, String mcVersion, String loader,
                                 LinkedHashMap<String, ModrinthVersion> versions,
                                 HashMap<String, String> projects) throws IOException {
        if (version == null || version.id == null) throw new IOException("Invalid Modrinth version");
        if (version.project_id != null) {
            String previous = projects.get(version.project_id);
            if (previous != null && !previous.equals(version.id)) {
                throw new IOException("Conflicting required versions for " + version.project_id);
            }
        }
        if (versions.containsKey(version.id)) return;
        if (!isCompatible(version, mcVersion, loader)) {
            throw new IOException("Version " + version.id + " is not compatible with " + mcVersion + " / " + loader);
        }
        if (version.project_id != null) projects.put(version.project_id, version.id);
        // Insert before walking dependencies so circular required dependencies cannot recurse forever.
        versions.put(version.id, version);
        if (version.dependencies == null) return;
        for (Dependency dependency : version.dependencies) {
            if (dependency == null || !"required".equals(dependency.dependency_type)) continue;
            ModrinthVersion dependencyVersion;
            if (dependency.version_id != null && !dependency.version_id.isEmpty()) {
                dependencyVersion = getVersion(dependency.version_id);
            } else if (dependency.project_id != null && !dependency.project_id.isEmpty()) {
                List<ModrinthVersion> choices = getCompatibleVersions(dependency.project_id, mcVersion, loader);
                if (choices.isEmpty()) {
                    throw new IOException("No compatible required dependency: " + dependency.project_id);
                }
                dependencyVersion = choices.get(0);
            } else {
                throw new IOException("Required dependency has no project or version id");
            }
            collectRequired(dependencyVersion, mcVersion, loader, versions, projects);
        }
    }

    private static String safeFileName(ModrinthFile file) throws IOException {
        if (file == null || file.filename == null || file.filename.isEmpty()) {
            throw new IOException("Modrinth version has no file name");
        }
        String name = new File(file.filename).getName();
        if (!name.equals(file.filename) || name.contains("/") || name.contains("\\")
                || !name.toLowerCase(Locale.US).endsWith(".jar")) {
            throw new IOException("Invalid mod file name: " + file.filename);
        }
        return name;
    }

    private static ModrinthFile primaryJar(ModrinthVersion version) throws IOException {
        ModrinthFile fallback = null;
        if (version.files != null) {
            for (ModrinthFile file : version.files) {
                if (file == null || file.filename == null
                        || !file.filename.toLowerCase(Locale.US).endsWith(".jar")) continue;
                if (fallback == null) fallback = file;
                if (file.primary) return file;
            }
        }
        if (fallback == null) throw new IOException("No JAR file in Modrinth version " + version.id);
        return fallback;
    }

    private static void progress(OperationCallback callback, int percent, String message) {
        if (callback != null) callback.onProgress(percent, message);
        ProgressKeeper.submitProgress(ProgressLayout.INSTALL_MOD, percent, -1, message);
    }

    public void install(ModrinthMod mod, ModrinthVersion version, File modsDir, String mcVersion,
                        String loader, OperationCallback callback) throws IOException {
        try {
            installInternal(mod, version, modsDir, mcVersion, loader, null, callback);
        } finally {
            ProgressLayout.clearProgress(ProgressLayout.INSTALL_MOD);
        }
    }

    private void installInternal(ModrinthMod mod, ModrinthVersion version, File modsDir, String mcVersion,
                                 String loader, String oldFileName, OperationCallback callback) throws IOException {
        if (mod == null || version == null) throw new IOException("Missing Modrinth mod or version");
        if (modsDir == null) throw new IOException("A profile mods directory is required");
        FileUtils.ensureDirectory(modsDir);
        progress(callback, 0, "Resolving required dependencies…");
        List<ModrinthVersion> versions = resolveRequiredVersions(version, mcVersion, loader);
        LinkedHashMap<String, DownloadFile> downloads = new LinkedHashMap<>();
        for (ModrinthVersion current : versions) {
            ModrinthFile file = primaryJar(current);
            String fileName = safeFileName(file);
            if (file.url == null || file.url.isEmpty()) {
                throw new IOException("No download URL for " + fileName);
            }
            DownloadFile previous = downloads.get(fileName);
            if (previous != null && !previous.file.url.equals(file.url)) {
                throw new IOException("Conflicting dependency files named " + fileName);
            }
            downloads.put(fileName, new DownloadFile(current, file, fileName));
        }

        // File-count progress avoids integer overflow for large dependency sets.
        ModDownloader downloader = new ModDownloader(modsDir, true);
        for (DownloadFile download : downloads.values()) {
            ModrinthFile file = download.file;
            String sha1 = file.hashes == null ? null : file.hashes.sha1;
            downloader.submitDownload(file.size, download.fileName, sha1, file.url);
        }
        downloader.awaitFinish((current, total) -> {
            int percent = total > 0 ? (int) Math.min(100, (float) current / total * 100) : 0;
            progress(callback, percent, "Downloading mods (" + current + "/" + total + ")…");
        });
        // Never record an incomplete install, even if a caller interrupted the pool.
        for (DownloadFile download : downloads.values()) {
            File downloaded = new File(modsDir, download.fileName);
            if (!downloaded.isFile() || downloaded.length() <= 0) {
                throw new IOException("Downloaded mod is missing or empty: " + download.fileName);
            }
            String sha1 = download.file.hashes == null ? null : download.file.hashes.sha1;
            if (!DownloadUtils.isValidDownload(downloaded, sha1, download.file.size)) {
                throw new IOException("Downloaded mod failed size or SHA-1 verification: " + download.fileName);
            }
        }
        progress(callback, 100, "Installing mods…");

        List<InstallRecord> records = readRecords(modsDir);
        String rootProject = version.project_id == null ? mod.id : version.project_id;
        for (int i = records.size() - 1; i >= 0; i--) {
            InstallRecord record = records.get(i);
            if ((rootProject != null && rootProject.equals(record.projectId)) || downloads.containsKey(record.fileName)) {
                records.remove(i);
            }
        }
        for (DownloadFile download : downloads.values()) {
            ModrinthVersion current = download.version;
            boolean root = current.id.equals(version.id);
            InstallRecord record = new InstallRecord();
            record.fileName = download.fileName;
            record.projectId = current.project_id == null && root ? mod.id : current.project_id;
            record.versionId = current.id;
            record.title = root && mod.title != null ? mod.title : current.name;
            if (record.title == null) record.title = download.fileName;
            record.iconUrl = root ? mod.iconUrl : null;
            record.versionName = current.version_number == null ? current.name : current.version_number;
            if (record.versionName == null) record.versionName = current.id;
            record.datePublished = current.date_published;
            record.dependency = !root;
            records.add(record);
        }
        writeRecords(modsDir, records);

        if (oldFileName != null && !downloads.containsKey(oldFileName)) {
            File oldFile = new File(modsDir, oldFileName);
            if (oldFile.exists() && !oldFile.delete()) throw new IOException("Could not remove old mod " + oldFileName);
        }
    }

    /** Install the newest compatible version, returning false when already up to date. */
    public boolean update(InstalledMod installed, File modsDir, String mcVersion, String loader,
                          OperationCallback callback) throws IOException {
        try {
            if (installed == null || installed.projectId == null) {
                throw new IOException("This local JAR has no Modrinth update metadata");
            }
            List<ModrinthVersion> choices = getCompatibleVersions(installed.projectId, mcVersion, loader);
            if (choices.isEmpty()) throw new IOException("No compatible update for this profile");
            ModrinthVersion latest = choices.get(0);
            if (latest.id != null && latest.id.equals(installed.versionId)) {
                progress(callback, 100, "Already up to date");
                return false;
            }
            ModrinthMod mod = new ModrinthMod();
            mod.id = installed.projectId;
            mod.title = installed.title;
            mod.iconUrl = installed.iconUrl;
            installInternal(mod, latest, modsDir, mcVersion, loader, installed.fileName, callback);
            return true;
        } finally {
            ProgressLayout.clearProgress(ProgressLayout.INSTALL_MOD);
        }
    }

    public void uninstall(InstalledMod installed, File modsDir) throws IOException {
        if (installed == null || installed.fileName == null) return;
        if (modsDir == null) throw new IOException("A profile mods directory is required");
        String fileName = new File(installed.fileName).getName();
        if (!fileName.equals(installed.fileName)) throw new IOException("Invalid installed mod file name");
        File file = new File(modsDir, fileName);
        if (file.exists() && !file.delete()) throw new IOException("Could not delete " + fileName);
        String recordFileName = fileName.toLowerCase(Locale.US).endsWith(".disabled")
                ? fileName.substring(0, fileName.length() - ".disabled".length()) : fileName;
        List<InstallRecord> records = readRecords(modsDir);
        for (int i = records.size() - 1; i >= 0; i--) {
            String installedName = records.get(i).fileName;
            if (fileName.equals(installedName) || recordFileName.equals(installedName)) records.remove(i);
        }
        writeRecords(modsDir, records);
    }

    public List<InstalledMod> listInstalled(File modsDir) throws IOException {
        List<InstalledMod> result = new ArrayList<>();
        if (modsDir == null || !modsDir.isDirectory()) return result;
        Map<String, InstallRecord> records = new HashMap<>();
        for (InstallRecord record : readRecords(modsDir)) records.put(record.fileName, record);
        File[] files = modsDir.listFiles((dir, name) -> name.toLowerCase(Locale.US).endsWith(".jar"));
        if (files == null) return result;
        Arrays.sort(files, new Comparator<File>() {
            @Override
            public int compare(File left, File right) {
                return left.getName().compareToIgnoreCase(right.getName());
            }
        });
        for (File file : files) {
            InstallRecord record = records.get(file.getName());
            InstalledMod mod = new InstalledMod();
            mod.file = file;
            mod.fileName = file.getName();
            if (record != null) {
                mod.projectId = record.projectId;
                mod.versionId = record.versionId;
                mod.title = record.title;
                mod.iconUrl = record.iconUrl;
                mod.versionName = record.versionName;
                mod.datePublished = record.datePublished;
                mod.dependency = record.dependency;
            } else {
                mod.title = file.getName();
                mod.versionName = "Local JAR · no Modrinth metadata";
            }
            result.add(mod);
        }
        return result;
    }

    private List<InstallRecord> readRecords(File modsDir) throws IOException {
        File file = new File(modsDir, METADATA_FILE);
        if (!file.isFile()) return new ArrayList<>();
        try {
            InstallRecord[] records = Tools.GLOBAL_GSON.fromJson(Tools.read(file), InstallRecord[].class);
            return records == null ? new ArrayList<>() : new ArrayList<>(Arrays.asList(records));
        } catch (RuntimeException e) {
            throw new IOException("Could not read Modrinth install metadata", e);
        }
    }

    private void writeRecords(File modsDir, List<InstallRecord> records) throws IOException {
        FileUtils.ensureDirectory(modsDir);
        Tools.write(new File(modsDir, METADATA_FILE).getAbsolutePath(),
                Tools.GLOBAL_GSON.toJson(records.toArray(new InstallRecord[0])));
    }
}
