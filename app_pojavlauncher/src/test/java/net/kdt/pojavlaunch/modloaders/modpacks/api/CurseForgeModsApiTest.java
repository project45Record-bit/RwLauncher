package net.kdt.pojavlaunch.modloaders.modpacks.api;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class CurseForgeModsApiTest {
    private static final long PROJECT_ID = 238222L;
    private static final String SHA1 = "0123456789abcdef0123456789abcdef01234567";

    private CurseForgeModsApi.CurseForgeFile file(String... gameVersions) {
        CurseForgeModsApi.CurseForgeFile file = new CurseForgeModsApi.CurseForgeFile();
        file.id = 3847103L;
        file.gameId = CurseForgeModsApi.MINECRAFT_GAME_ID;
        file.modId = PROJECT_ID;
        file.isAvailable = true;
        file.isServerPack = false;
        file.releaseType = 1;
        file.fileStatus = 4;
        file.fileLength = 123456L;
        file.fileName = "jei-1.20.1.jar";
        file.gameVersions = gameVersions;
        CurseForgeModsApi.Hash hash = new CurseForgeModsApi.Hash();
        hash.algo = 1;
        hash.value = SHA1;
        file.hashes = new CurseForgeModsApi.Hash[]{hash};
        return file;
    }

    @Test
    public void acceptsExactMinecraftVersionAndLoader() {
        CurseForgeModsApi.CurseForgeFile file = file("Client", "1.20.1", "Forge", "Server");
        assertTrue(CurseForgeModsApi.isInstallable(file, PROJECT_ID, "1.20.1", "forge"));
        assertTrue(CurseForgeModsApi.isInstallable(file, PROJECT_ID, "1.20.1", "Forge"));
    }

    @Test
    public void rejectsDifferentMinecraftVersion() {
        CurseForgeModsApi.CurseForgeFile file = file("1.20.1", "Forge");
        assertFalse(CurseForgeModsApi.isInstallable(file, PROJECT_ID, "1.20.2", "forge"));
    }

    @Test
    public void doesNotTreatLoaderNormalizationAsMinecraftVersionNormalization() {
        CurseForgeModsApi.CurseForgeFile file = file("1-20-1", "Forge");
        assertFalse(CurseForgeModsApi.isInstallable(file, PROJECT_ID, "1.20.1", "forge"));
    }

    @Test
    public void rejectsDifferentLoader() {
        CurseForgeModsApi.CurseForgeFile file = file("1.20.1", "Forge");
        assertFalse(CurseForgeModsApi.isInstallable(file, PROJECT_ID, "1.20.1", "fabric"));
        assertFalse(CurseForgeModsApi.isInstallable(file, PROJECT_ID, "1.20.1", "neoforge"));
    }

    @Test
    public void usesCurseForgeReleaseTypeValues() {
        CurseForgeModsApi.CurseForgeFile release = file("1.20.1", "Forge");
        release.releaseType = 1;
        assertEquals("release", CurseForgeModsApi.releaseTypeName(release));
        CurseForgeModsApi.CurseForgeFile beta = file("1.20.1", "Forge");
        beta.releaseType = 2;
        assertEquals("beta", CurseForgeModsApi.releaseTypeName(beta));
        CurseForgeModsApi.CurseForgeFile alpha = file("1.20.1", "Forge");
        alpha.releaseType = 3;
        assertEquals("alpha", CurseForgeModsApi.releaseTypeName(alpha));
    }

    @Test
    public void rejectsKnownRejectedOrDeletedFiles() {
        CurseForgeModsApi.CurseForgeFile rejected = file("1.20.1", "Forge");
        rejected.fileStatus = 5;
        assertFalse(CurseForgeModsApi.isInstallable(rejected, PROJECT_ID, "1.20.1", "forge"));
        CurseForgeModsApi.CurseForgeFile deleted = file("1.20.1", "Forge");
        deleted.fileStatus = 7;
        assertFalse(CurseForgeModsApi.isInstallable(deleted, PROJECT_ID, "1.20.1", "forge"));
    }

    @Test
    public void rejectsServerPacksAndUnavailableFiles() {
        CurseForgeModsApi.CurseForgeFile serverPack = file("1.20.1", "Forge");
        serverPack.isServerPack = true;
        assertFalse(CurseForgeModsApi.isInstallable(serverPack, PROJECT_ID, "1.20.1", "forge"));

        CurseForgeModsApi.CurseForgeFile unavailable = file("1.20.1", "Forge");
        unavailable.isAvailable = false;
        assertFalse(CurseForgeModsApi.isInstallable(unavailable, PROJECT_ID, "1.20.1", "forge"));
    }

    @Test
    public void rejectsMissingVerificationMetadata() {
        CurseForgeModsApi.CurseForgeFile noHash = file("1.20.1", "Forge");
        noHash.hashes = null;
        assertFalse(CurseForgeModsApi.isInstallable(noHash, PROJECT_ID, "1.20.1", "forge"));

        CurseForgeModsApi.CurseForgeFile noSize = file("1.20.1", "Forge");
        noSize.fileLength = 0;
        assertFalse(CurseForgeModsApi.isInstallable(noSize, PROJECT_ID, "1.20.1", "forge"));
    }

    @Test
    public void rejectsUnsafeOrNonJarNames() {
        CurseForgeModsApi.CurseForgeFile nested = file("1.20.1", "Forge");
        nested.fileName = "../jei.jar";
        assertFalse(CurseForgeModsApi.isInstallable(nested, PROJECT_ID, "1.20.1", "forge"));

        CurseForgeModsApi.CurseForgeFile zip = file("1.20.1", "Forge");
        zip.fileName = "jei.zip";
        assertFalse(CurseForgeModsApi.isInstallable(zip, PROJECT_ID, "1.20.1", "forge"));
    }

    @Test
    public void mapsOfficialLoaderIdsAndTags() {
        assertEquals(1, CurseForgeModsApi.loaderType("forge"));
        assertEquals(4, CurseForgeModsApi.loaderType("Fabric"));
        assertEquals(5, CurseForgeModsApi.loaderType("quilt"));
        assertEquals(6, CurseForgeModsApi.loaderType("NeoForge"));
        assertEquals(0, CurseForgeModsApi.loaderType("unknown"));

        CurseForgeModsApi.CurseForgeFile file = file("1.20.1", "Forge", "Fabric");
        String[] loaders = CurseForgeModsApi.loadersForFile(file);
        assertEquals(2, loaders.length);
        assertEquals("Forge", loaders[0]);
        assertEquals("Fabric", loaders[1]);
    }

    @Test
    public void usesMinecraftModsClassAndPrioritizesStableReleases() {
        assertEquals(6, CurseForgeModsApi.MODS_CLASS_ID);

        CurseForgeModsApi.CurseForgeFile release = file("1.20.1", "Forge");
        release.id = 1L;
        release.releaseType = 1;
        release.fileDate = "2024-01-01T00:00:00Z";
        CurseForgeModsApi.CurseForgeFile beta = file("1.20.1", "Forge");
        beta.id = 2L;
        beta.releaseType = 2;
        beta.fileDate = "2025-01-01T00:00:00Z";
        CurseForgeModsApi.CurseForgeFile alpha = file("1.20.1", "Forge");
        alpha.id = 3L;
        alpha.releaseType = 3;
        alpha.fileDate = "2026-01-01T00:00:00Z";

        assertTrue(CurseForgeModsApi.compareCompatibleFiles(release, beta) < 0);
        assertTrue(CurseForgeModsApi.compareCompatibleFiles(beta, alpha) < 0);
        assertTrue(CurseForgeModsApi.compareCompatibleFiles(alpha, release) > 0);
    }
}
