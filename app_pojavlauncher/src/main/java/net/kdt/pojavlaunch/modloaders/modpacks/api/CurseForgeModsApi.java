package net.kdt.pojavlaunch.modloaders.modpacks.api;

import com.kdt.mcgui.ProgressLayout;

import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.progresskeeper.ProgressKeeper;
import net.kdt.pojavlaunch.utils.DownloadUtils;
import net.kdt.pojavlaunch.utils.FileUtils;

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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * CurseForge for Studios client for individual Minecraft mods.
 *
 * <p>This is intentionally separate from {@link CommonApi} and {@link ModpackInstaller}:
 * a mod is a JAR in the active profile's mods directory, not a modpack archive. Every
 * selected file is checked against the profile again immediately before installation.</p>
 */
public class CurseForgeModsApi {
    public static final String BASE_URL = "https://api.curseforge.com";
    public static final int MINECRAFT_GAME_ID = 432;
    public static final int MODS_CLASS_ID = 6;
    public static final int PAGE_SIZE = 50;
    private static final String METADATA_FILE = ".rwlauncher-curseforge-mods.json";
    private static final int CONNECT_TIMEOUT = 15000;
    private static final int READ_TIMEOUT = 30000;
    private static final int REQUIRED_DEPENDENCY = 3;

    private final Map<String, String> mHeaders = new HashMap<>();
    private final String mApiKey;

    public CurseForgeModsApi(String apiKey) {
        mApiKey = apiKey == null ? "" : apiKey.trim();
        mHeaders.put("User-Agent", "RwLauncher/1.0 (https://github.com/project45Record-bit/RwLauncher)");
        mHeaders.put("Accept", "application/json");
        if (isUsableApiKey(mApiKey)) mHeaders.put("x-api-key", mApiKey);
    }

    public interface OperationCallback {
        void onProgress(int percent, String message);
    }

    public static class CurseForgeMod {
        public long id;
        public long gameId;
        public long classId;
        public String name;
        public String slug;
        public String summary;
        public boolean isAvailable = true;
        public Boolean allowModDistribution;
        public Logo logo;
        public Category[] categories;
        public LatestFileIndex[] latestFilesIndexes;
        /** Populated by the client for the dashboard, not expected from the API. */
        public String[] categoriesNames;
        public String[] loaders;
        public String[] gameVersions;
        public String iconUrl;
    }

    public static class Logo {
        public String thumbnailUrl;
        public String url;
    }

    public static class Category {
        public long id;
        public String name;
    }

    public static class LatestFileIndex {
        public String gameVersion;
        public long fileId;
        public int modLoader;
    }

    public static class CurseForgeFile {
        public long id;
        public long gameId;
        public long modId;
        public boolean isAvailable = true;
        public boolean isServerPack;
        public String displayName;
        public String fileName;
        public int releaseType;
        public Integer fileStatus;
        public long fileLength;
        public String fileDate;
        public String downloadUrl;
        public String[] gameVersions;
        public Hash[] hashes;
        public Dependency[] dependencies;
    }

    public static class Hash {
        public String value;
        public int algo;
    }

    public static class Dependency {
        public long modId;
        public int relationType;
    }

    public static class CurseForgeInstalledMod {
        public File file;
        public String fileName;
        public long projectId;
        public long fileId;
        public String title;
        public String iconUrl;
        public String versionName;
        public String datePublished;
        public boolean dependency;
    }

    public static class SearchPage {
        public final List<CurseForgeMod> items;
        public final long total;
        public final int offset;
        public final int resultCount;

        SearchPage(List<CurseForgeMod> items, long total, int offset, int resultCount) {
            this.items = items;
            this.total = total;
            this.offset = offset;
            this.resultCount = resultCount;
        }
    }

    private static class ModResponse {
        public CurseForgeMod data;
    }

    private static class FileResponse {
        public CurseForgeFile data;
    }

    private static class StringResponse {
        public String data;
    }

    private static class ModListResponse {
        public CurseForgeMod[] data;
        public Pagination pagination;
    }

    private static class FileListResponse {
        public CurseForgeFile[] data;
        public Pagination pagination;
    }

    private static class Pagination {
        public int index;
        public int pageSize;
        public int resultCount;
        public long totalCount;
    }

    private static class InstallRecord {
        public String fileName;
        public long projectId;
        public long fileId;
        public String title;
        public String iconUrl;
        public String versionName;
        public String datePublished;
        public boolean dependency;
    }

    private static class ResolvedFile {
        final CurseForgeMod mod;
        final CurseForgeFile file;

        ResolvedFile(CurseForgeMod mod, CurseForgeFile file) {
            this.mod = mod;
            this.file = file;
        }
    }

    private static class DownloadFile {
        final ResolvedFile resolved;
        final String fileName;
        final String url;

        DownloadFile(ResolvedFile resolved, String fileName, String url) {
            this.resolved = resolved;
            this.fileName = fileName;
            this.url = url;
        }
    }

    private static boolean isUsableApiKey(String key) {
        return key != null && !key.isEmpty() && !"DUMMY".equalsIgnoreCase(key);
    }

    private void requireApiKey() throws IOException {
        if (!isUsableApiKey(mApiKey)) {
            throw new IOException("CurseForge API key is not configured. Set CURSEFORGE_API_KEY when building the launcher.");
        }
    }

    private String encode(String value) throws IOException {
        try {
            return URLEncoder.encode(value == null ? "" : value, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IOException(e);
        }
    }

    private String path(long value) {
        return String.valueOf(value);
    }

    /** Perform a request without hiding HTTP errors behind a null response. */
    private <T> T get(String endpoint, Map<String, String> query, Class<T> type) throws IOException {
        requireApiKey();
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
            // Never forward the API key to a redirect target.
            connection.setInstanceFollowRedirects(false);
            for (Map.Entry<String, String> header : mHeaders.entrySet()) {
                connection.setRequestProperty(header.getKey(), header.getValue());
            }
            int responseCode = connection.getResponseCode();
            if (responseCode < 200 || responseCode >= 300) {
                // Do not reflect an API error body: it can contain request details and
                // the API key must never be written to logs or dashboard errors.
                if (responseCode == 401 || responseCode == 403) {
                    throw new IOException("CurseForge API key was rejected (HTTP " + responseCode
                            + "). Check the configured CURSEFORGE_API_KEY.");
                }
                if (responseCode == 429) {
                    throw new IOException("CurseForge rate limit reached (HTTP 429). Try again shortly.");
                }
                throw new IOException("CurseForge request failed (HTTP " + responseCode + ")"
                        + (connection.getResponseMessage() == null ? "" : ": " + connection.getResponseMessage()));
            }
            InputStream inputStream = connection.getInputStream();
            String raw = Tools.read(inputStream);
            try {
                T result = Tools.GLOBAL_GSON.fromJson(raw, type);
                if (result == null) throw new IOException("Empty CurseForge response: " + endpoint);
                return result;
            } catch (RuntimeException e) {
                throw new IOException("Invalid CurseForge response: " + endpoint, e);
            }
        } finally {
            connection.disconnect();
        }
    }

    public static int loaderType(String loader) {
        if (loader == null) return 0;
        String normalized = loader.toLowerCase(Locale.US).replace(" ", "").replace("_", "");
        if ("forge".equals(normalized)) return 1;
        if ("cauldron".equals(normalized)) return 2;
        if ("liteloader".equals(normalized)) return 3;
        if ("fabric".equals(normalized)) return 4;
        if ("quilt".equals(normalized)) return 5;
        if ("neoforge".equals(normalized)) return 6;
        return 0;
    }

    public static String loaderName(int type) {
        switch (type) {
            case 1: return "Forge";
            case 2: return "Cauldron";
            case 3: return "LiteLoader";
            case 4: return "Fabric";
            case 5: return "Quilt";
            case 6: return "NeoForge";
            default: return "";
        }
    }

    private static String normalizedTag(String value) {
        if (value == null) return "";
        return value.trim().toLowerCase(Locale.US).replace(" ", "").replace("_", "").replace("-", "");
    }

    private static boolean hasTag(String[] tags, String expected) {
        if (tags == null || expected == null) return false;
        String wanted = normalizedTag(expected);
        for (String tag : tags) if (wanted.equals(normalizedTag(tag))) return true;
        return false;
    }

    private static boolean hasExactTag(String[] tags, String expected) {
        if (tags == null || expected == null) return false;
        for (String tag : tags) if (expected.equals(tag == null ? null : tag.trim())) return true;
        return false;
    }

    /** Check identity and exact Minecraft/loader tags, not just the filename. */
    public static boolean isCompatible(CurseForgeFile file, long projectId, String mcVersion, String loader) {
        if (file == null || file.gameId != MINECRAFT_GAME_ID || file.modId != projectId
                || !file.isAvailable || file.isServerPack || file.releaseType < 1 || file.releaseType > 3
                || (file.fileStatus != null && file.fileStatus != 4 && file.fileStatus != 10)
                || mcVersion == null || mcVersion.trim().isEmpty() || loaderType(loader) == 0) return false;
        return hasExactTag(file.gameVersions, mcVersion.trim()) && hasTag(file.gameVersions, loader);
    }

    private static boolean validSha1(String value) {
        if (value == null || value.length() != 40) return false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F'))) return false;
        }
        return true;
    }

    public static String sha1(CurseForgeFile file) {
        if (file == null || file.hashes == null) return null;
        for (Hash hash : file.hashes) {
            if (hash != null && hash.algo == 1 && validSha1(hash.value)) return hash.value;
        }
        return null;
    }

    /** A file is installable only when its actual JAR and verification metadata are usable. */
    public static boolean isInstallable(CurseForgeFile file, long projectId, String mcVersion, String loader) {
        if (!isCompatible(file, projectId, mcVersion, loader) || file.fileLength <= 0 || sha1(file) == null) return false;
        try {
            safeFileName(file);
            return true;
        } catch (IOException ignored) {
            return false;
        }
    }

    private static String safeFileName(CurseForgeFile file) throws IOException {
        if (file == null || file.fileName == null || file.fileName.isEmpty()) {
            throw new IOException("CurseForge file has no file name");
        }
        String name = new File(file.fileName).getName();
        if (!name.equals(file.fileName) || name.contains("/") || name.contains("\\")
                || name.contains("..") || !name.toLowerCase(Locale.US).endsWith(".jar")) {
            throw new IOException("Invalid CurseForge mod file name: " + file.fileName);
        }
        return name;
    }

    /** CurseForge uses 1=release, 2=beta, 3=alpha; return a descending priority. */
    private static int releaseType(CurseForgeFile file) {
        if (file == null) return 0;
        if (file.releaseType == 1) return 3;
        if (file.releaseType == 2) return 2;
        if (file.releaseType == 3) return 1;
        return 0;
    }

    /** Stable releases sort first, then beta and alpha; newest files break ties. */
    static int compareCompatibleFiles(CurseForgeFile left, CurseForgeFile right) {
        int releaseComparison = releaseType(right) - releaseType(left);
        if (releaseComparison != 0) return releaseComparison;
        String leftDate = left.fileDate == null ? "" : left.fileDate;
        String rightDate = right.fileDate == null ? "" : right.fileDate;
        int dateComparison = rightDate.compareTo(leftDate);
        if (dateComparison != 0) return dateComparison;
        return Long.compare(right.id, left.id);
    }

    private static String releaseName(int type) {
        if (type == 1) return "release";
        if (type == 2) return "beta";
        if (type == 3) return "alpha";
        return "unknown";
    }

    public static String releaseTypeName(CurseForgeFile file) {
        return file == null ? "unknown" : releaseName(file.releaseType);
    }

    public static void populateMod(CurseForgeMod mod, String mcVersion, String loader) {
        if (mod == null) return;
        mod.iconUrl = mod.logo == null ? null : (mod.logo.thumbnailUrl == null ? mod.logo.url : mod.logo.thumbnailUrl);
        List<String> categories = new ArrayList<>();
        if (mod.categories != null) {
            for (Category category : mod.categories) if (category != null && category.name != null) categories.add(category.name);
        }
        mod.categoriesNames = categories.toArray(new String[0]);
        List<String> loaders = new ArrayList<>();
        List<String> versions = new ArrayList<>();
        if (mod.latestFilesIndexes != null) {
            for (LatestFileIndex index : mod.latestFilesIndexes) {
                if (index == null) continue;
                if (mcVersion != null && mcVersion.equals(index.gameVersion)) {
                    if (index.gameVersion != null && !versions.contains(index.gameVersion)) versions.add(index.gameVersion);
                    String loaderName = loaderName(index.modLoader);
                    if (!loaderName.isEmpty() && !loaders.contains(loaderName)) loaders.add(loaderName);
                }
            }
        }
        if (loaders.isEmpty() && loaderType(loader) != 0) loaders.add(loaderName(loaderType(loader)));
        if (versions.isEmpty() && mcVersion != null) versions.add(mcVersion);
        mod.loaders = loaders.toArray(new String[0]);
        mod.gameVersions = versions.toArray(new String[0]);
    }

    /** Return the loader tags declared by a CurseForge file. */
    public static String[] loadersForFile(CurseForgeFile file) {
        List<String> result = new ArrayList<>();
        if (file != null) {
            for (int type = 1; type <= 6; type++) {
                if (hasTag(file.gameVersions, loaderName(type))) result.add(loaderName(type));
            }
        }
        return result.toArray(new String[0]);
    }

    /** Search only individual Minecraft mods (class 6), never modpacks (class 4471). */
    public SearchPage searchAtOffset(String query, String mcVersion, String loader, String sort, int offset)
            throws IOException {
        if (offset < 0 || offset + PAGE_SIZE > 10000) throw new IOException("CurseForge search offset is out of range");
        int loaderType = loaderType(loader);
        if (loaderType == 0) throw new IOException("CurseForge requires a Forge, Fabric, Quilt or NeoForge profile");
        Map<String, String> params = new LinkedHashMap<>();
        params.put("gameId", String.valueOf(MINECRAFT_GAME_ID));
        params.put("classId", String.valueOf(MODS_CLASS_ID));
        params.put("gameVersion", mcVersion);
        params.put("modLoaderType", String.valueOf(loaderType));
        params.put("searchFilter", query == null ? "" : query);
        params.put("pageSize", String.valueOf(PAGE_SIZE));
        params.put("index", String.valueOf(offset));
        String sortField = "2";
        String sortOrder = "desc";
        if ("relevance".equals(sort)) {
            sortField = query == null || query.trim().isEmpty() ? "2" : "1";
        } else if ("downloads".equals(sort)) sortField = "6";
        else if ("updated".equals(sort)) sortField = "3";
        else if ("newest".equals(sort)) sortField = "11";
        else if ("name".equals(sort)) { sortField = "4"; sortOrder = "asc"; }
        params.put("sortField", sortField);
        params.put("sortOrder", sortOrder);
        ModListResponse response = get("v1/mods/search", params, ModListResponse.class);
        List<CurseForgeMod> items = new ArrayList<>();
        if (response.data != null) {
            for (CurseForgeMod mod : response.data) {
                if (mod == null || mod.gameId != MINECRAFT_GAME_ID || mod.classId != MODS_CLASS_ID
                        || !mod.isAvailable || Boolean.FALSE.equals(mod.allowModDistribution)) continue;
                populateMod(mod, mcVersion, loader);
                items.add(mod);
            }
        }
        long total = response.pagination == null ? items.size() : response.pagination.totalCount;
        int resultCount = response.data == null ? 0 : response.data.length;
        return new SearchPage(items, total, offset, resultCount);
    }

    public CurseForgeMod getMod(long projectId) throws IOException {
        ModResponse response = get("v1/mods/" + path(projectId), null, ModResponse.class);
        CurseForgeMod mod = response.data;
        if (mod == null || mod.id != projectId || mod.gameId != MINECRAFT_GAME_ID || mod.classId != MODS_CLASS_ID
                || Boolean.FALSE.equals(mod.allowModDistribution)) {
            throw new IOException("CurseForge project is not available for individual mod installation: " + projectId);
        }
        return mod;
    }

    public CurseForgeFile getFile(long projectId, long fileId) throws IOException {
        FileResponse response = get("v1/mods/" + path(projectId) + "/files/" + path(fileId), null, FileResponse.class);
        CurseForgeFile file = response.data;
        if (file == null || file.id != fileId || file.modId != projectId) {
            throw new IOException("CurseForge file does not belong to the selected project");
        }
        return file;
    }

    private List<CurseForgeFile> getFiles(long projectId, String mcVersion, String loader) throws IOException {
        int loaderType = loaderType(loader);
        if (loaderType == 0) throw new IOException("Unsupported CurseForge mod loader: " + loader);
        List<CurseForgeFile> files = new ArrayList<>();
        int offset = 0;
        while (offset + PAGE_SIZE <= 10000) {
            Map<String, String> params = new LinkedHashMap<>();
            params.put("gameVersion", mcVersion);
            params.put("modLoaderType", String.valueOf(loaderType));
            params.put("pageSize", String.valueOf(PAGE_SIZE));
            params.put("index", String.valueOf(offset));
            FileListResponse response = get("v1/mods/" + path(projectId) + "/files", params, FileListResponse.class);
            int count = response.data == null ? 0 : response.data.length;
            if (response.data != null) files.addAll(Arrays.asList(response.data));
            if (count < PAGE_SIZE || response.pagination == null
                    || offset + count >= response.pagination.totalCount || count == 0) break;
            offset += count;
        }
        return files;
    }

    public List<CurseForgeFile> getCompatibleVersions(long projectId, String mcVersion, String loader)
            throws IOException {
        List<CurseForgeFile> result = new ArrayList<>();
        for (CurseForgeFile file : getFiles(projectId, mcVersion, loader)) {
            if (isInstallable(file, projectId, mcVersion, loader)) result.add(file);
        }
        Collections.sort(result, new Comparator<CurseForgeFile>() {
            @Override
            public int compare(CurseForgeFile left, CurseForgeFile right) {
                return compareCompatibleFiles(left, right);
            }
        });
        return result;
    }

    private static String checkedDownloadUrl(String value) throws IOException {
        if (value == null || value.trim().isEmpty()) throw new IOException("CurseForge did not provide a download URL");
        final URL url;
        try {
            url = new URL(value.trim());
        } catch (Exception e) {
            throw new IOException("Invalid CurseForge download URL", e);
        }
        String host = url.getHost() == null ? "" : url.getHost().toLowerCase(Locale.US);
        boolean forgeCdn = "forgecdn.net".equals(host) || host.endsWith(".forgecdn.net");
        boolean curseCdn = "cursecdn.com".equals(host) || host.endsWith(".cursecdn.com");
        if (!"https".equalsIgnoreCase(url.getProtocol()) || url.getUserInfo() != null || (!forgeCdn && !curseCdn)) {
            throw new IOException("CurseForge returned an unsafe or non-CDN download URL");
        }
        return value.trim();
    }

    private String resolveDownloadUrl(CurseForgeFile file) throws IOException {
        String url = file.downloadUrl;
        if (url == null || url.trim().isEmpty()) {
            StringResponse response = get("v1/mods/" + path(file.modId) + "/files/" + path(file.id)
                    + "/download-url", null, StringResponse.class);
            url = response.data;
        }
        url = checkedDownloadUrl(url);
        file.downloadUrl = url;
        return url;
    }

    private static void progress(OperationCallback callback, int percent, String message) {
        if (callback != null) callback.onProgress(percent, message);
        ProgressKeeper.submitProgress(ProgressLayout.INSTALL_MOD, percent, -1, message);
    }

    private void collectRequired(CurseForgeMod mod, CurseForgeFile file, String mcVersion, String loader,
                                 LinkedHashMap<Long, ResolvedFile> resolved,
                                 Set<Long> visiting) throws IOException {
        if (mod == null || file == null) throw new IOException("Missing CurseForge mod or file");
        if (!isInstallable(file, mod.id, mcVersion, loader)) {
            throw new IOException("CurseForge file " + file.id + " is not compatible with " + mcVersion + " / " + loader
                    + " or has no verified JAR metadata");
        }
        ResolvedFile previous = resolved.get(mod.id);
        if (previous != null) {
            if (previous.file.id != file.id) throw new IOException("Conflicting required CurseForge versions for " + mod.name);
            return;
        }
        if (!visiting.add(file.id)) return;
        // Insert before walking dependencies so circular required dependencies cannot recurse forever.
        resolved.put(mod.id, new ResolvedFile(mod, file));
        if (file.dependencies != null) {
            for (Dependency dependency : file.dependencies) {
                if (dependency == null || dependency.relationType != REQUIRED_DEPENDENCY) continue;
                if (resolved.containsKey(dependency.modId)) continue;
                CurseForgeMod dependencyMod = getMod(dependency.modId);
                List<CurseForgeFile> choices = getCompatibleVersions(dependency.modId, mcVersion, loader);
                if (choices.isEmpty()) throw new IOException("No compatible required CurseForge dependency: " + dependencyMod.name);
                collectRequired(dependencyMod, choices.get(0), mcVersion, loader, resolved, visiting);
            }
        }
        visiting.remove(file.id);
    }

    public void install(CurseForgeMod mod, CurseForgeFile file, File modsDir, String mcVersion,
                        String loader, OperationCallback callback) throws IOException {
        installInternal(mod, file, modsDir, mcVersion, loader, null, callback);
    }

    private void installInternal(CurseForgeMod mod, CurseForgeFile file, File modsDir, String mcVersion,
                                 String loader, String oldFileName, OperationCallback callback) throws IOException {
        try {
            if (modsDir == null) throw new IOException("A profile mods directory is required");
            FileUtils.ensureDirectory(modsDir);
            progress(callback, 0, "Resolving required CurseForge dependencies…");
            LinkedHashMap<Long, ResolvedFile> resolved = new LinkedHashMap<>();
            collectRequired(mod, file, mcVersion, loader, resolved, new HashSet<Long>());
            LinkedHashMap<String, DownloadFile> downloads = new LinkedHashMap<>();
            for (ResolvedFile current : resolved.values()) {
                String fileName = safeFileName(current.file);
                String url = resolveDownloadUrl(current.file);
                DownloadFile previous = downloads.get(fileName);
                if (previous != null && !previous.url.equals(url)) {
                    throw new IOException("Conflicting CurseForge dependency files named " + fileName);
                }
                downloads.put(fileName, new DownloadFile(current, fileName, url));
            }

            ModDownloader downloader = new ModDownloader(modsDir, true);
            for (DownloadFile download : downloads.values()) {
                downloader.submitDownload(download.resolved.file.fileLength, download.fileName,
                        sha1(download.resolved.file), download.url);
            }
            downloader.awaitFinish((current, total) -> {
                int percent = total > 0 ? (int) Math.min(100, (float) current / total * 100) : 0;
                progress(callback, percent, "Downloading CurseForge mods (" + current + "/" + total + ")…");
            });
            for (DownloadFile download : downloads.values()) {
                File downloaded = new File(modsDir, download.fileName);
                if (!downloaded.isFile() || downloaded.length() <= 0
                        || !DownloadUtils.isValidDownload(downloaded, sha1(download.resolved.file),
                        download.resolved.file.fileLength)) {
                    throw new IOException("Downloaded CurseForge mod failed size or SHA-1 verification: " + download.fileName);
                }
            }
            progress(callback, 100, "Installing CurseForge mods…");

            List<InstallRecord> records = readRecords(modsDir);
            for (int i = records.size() - 1; i >= 0; i--) {
                InstallRecord record = records.get(i);
                if (record.projectId == mod.id || downloads.containsKey(record.fileName)) records.remove(i);
            }
            for (DownloadFile download : downloads.values()) {
                ResolvedFile current = download.resolved;
                boolean root = current.file.id == file.id && current.mod.id == mod.id;
                InstallRecord record = new InstallRecord();
                record.fileName = download.fileName;
                record.projectId = current.mod.id;
                record.fileId = current.file.id;
                record.title = root && mod.name != null ? mod.name : current.mod.name;
                if (record.title == null) record.title = download.fileName;
                record.iconUrl = root ? mod.iconUrl : null;
                record.versionName = current.file.displayName == null ? current.file.fileName : current.file.displayName;
                record.datePublished = current.file.fileDate;
                record.dependency = !root;
                records.add(record);
            }
            writeRecords(modsDir, records);

            if (oldFileName != null && !downloads.containsKey(oldFileName)) {
                File oldFile = new File(modsDir, oldFileName);
                if (oldFile.exists() && !oldFile.delete()) throw new IOException("Could not remove old mod " + oldFileName);
            }
        } finally {
            ProgressLayout.clearProgress(ProgressLayout.INSTALL_MOD);
        }
    }

    /** Install the newest compatible CurseForge file, returning false when already current. */
    public boolean update(CurseForgeInstalledMod installed, File modsDir, String mcVersion, String loader,
                          OperationCallback callback) throws IOException {
        if (installed == null || installed.projectId <= 0) {
            throw new IOException("This local JAR has no CurseForge update metadata");
        }
        List<CurseForgeFile> choices = getCompatibleVersions(installed.projectId, mcVersion, loader);
        if (choices.isEmpty()) throw new IOException("No compatible CurseForge update for this profile");
        CurseForgeFile latest = choices.get(0);
        if (latest.id == installed.fileId) {
            progress(callback, 100, "Already up to date");
            return false;
        }
        CurseForgeMod mod = getMod(installed.projectId);
        populateMod(mod, mcVersion, loader);
        installInternal(mod, latest, modsDir, mcVersion, loader, installed.fileName, callback);
        return true;
    }

    public void uninstall(CurseForgeInstalledMod installed, File modsDir) throws IOException {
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

    public List<CurseForgeInstalledMod> listInstalled(File modsDir) throws IOException {
        List<CurseForgeInstalledMod> result = new ArrayList<>();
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
            CurseForgeInstalledMod mod = new CurseForgeInstalledMod();
            mod.file = file;
            mod.fileName = file.getName();
            if (record != null) {
                mod.projectId = record.projectId;
                mod.fileId = record.fileId;
                mod.title = record.title;
                mod.iconUrl = record.iconUrl;
                mod.versionName = record.versionName;
                mod.datePublished = record.datePublished;
                mod.dependency = record.dependency;
            } else {
                mod.title = file.getName();
                mod.versionName = "Local JAR · no CurseForge metadata";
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
            throw new IOException("Could not read CurseForge install metadata", e);
        }
    }

    private void writeRecords(File modsDir, List<InstallRecord> records) throws IOException {
        FileUtils.ensureDirectory(modsDir);
        Tools.write(new File(modsDir, METADATA_FILE).getAbsolutePath(),
                Tools.GLOBAL_GSON.toJson(records.toArray(new InstallRecord[0])));
    }
}
