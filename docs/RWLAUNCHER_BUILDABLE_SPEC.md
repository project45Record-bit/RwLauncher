# RwLauncher — Buildable Master Spec

*Revised from: "Ultimate Minecraft Launcher — Full Development Master Prompt"*
*Repo: `project45Record-bit/RwLauncher` (fork of PojavLauncher `v3_openjdk`, commit `b12ad04`)*
*Status of this document: the single source of truth for any future coding session on this feature. If a chat prompt and this file disagree, this file wins.*

---

## 0. How to use this document (read first)

The original prompt describes ~18 months of work by a team as if it were one task. It is not buildable as written because it:

1. Never chooses a tech stack, so every session re-decides architecture.
2. Mixes a **premium UI redesign** (weeks) with **net-new subsystems** — server browser pinging, NeoForge, skin/cape rendering, friends, recordings, a Windows port — that don't exist in this repo at all.
3. Promises cross-platform (Android + Windows + iOS) while this repo is Android-only and launches Minecraft through Android-specific JNI (`libpojavexec`, `VMLauncher.launchJVM`).
4. Has no acceptance criteria, so "done" is unverifiable.

This spec fixes all four:

- **§1** is the revised, copy-paste master prompt (short on purpose — it points at the rest of the doc).
- **§2** pins the exact tech stack. No substitutions without updating this file.
- **§3** is the implementation priority plan: phases P0–P5, each with a hard exit gate. **Implement one phase per PR/session. Do not start P2 until P1's gate passes.**
- **§4–§7** define project structure, the UI↔engine bridge contract, the theme system, and assets.
- **§8** lists build/install instructions.
- **§9** lists explicit non-goals and platform limitations (honest cuts that make the rest shippable).

### The one-sentence product definition

> RwLauncher = the existing PojavLauncher engine (real Minecraft: Java Edition on Android, real downloads, real modloaders, real Microsoft auth) wearing a new premium dashboard UI with 10 switchable themes, a live 3D skin preview, and a working Play button.

The engine already works. **This project is a UI + integration project, not a new launcher engine.** Any plan that rewrites `Tools.launchMinecraft`, `MinecraftDownloader`, or the JNI layer is out of scope.

---

## 1. The revised master prompt (copy-paste this)

```text
You are working in the RwLauncher repo (Android fork of PojavLauncher v3_openjdk).
Read docs/RWLAUNCHER_BUILDABLE_SPEC.md in full before writing any code. It overrides
this prompt wherever they differ.

CONTEXT
- The existing Pojav engine is functional: it downloads Minecraft versions/assets,
  embeds OpenJDK 8/17/21, installs Fabric/Forge/Quilt/OptiFine/BTA, does Microsoft
  OAuth + local accounts, and launches the game in-process via
  Tools.launchMinecraft -> JREUtils.launchJavaVM -> VMLauncher.launchJVM (native).
- Your job is ONLY the new dashboard UI (launcher-ui/, React+TS+Vite, built to static
  files and loaded in a WebView inside LauncherActivity) plus the Android bridge
  (net.kdt.pojavlaunch.bridge) that exposes engine features to it.
- Do NOT rewrite the engine, the JNI natives, the custom-controls editor
  (CustomControlsActivity), MainActivity (game screen), or the modloader installers.
  Call them. If a feature needs something the engine lacks, add the smallest bridge
  method, not a parallel implementation.

STACK (pinned in spec §2 — do not substitute)
- UI: React 19 + TypeScript 5.7 + Vite 6, plain CSS custom-property tokens (no
  Tailwind, no MUI), Zustand 5, lucide-react icons, skinview3d + three for the 3D
  character. npm + package-lock.json. Node 22 LTS.
- Android: existing stack unchanged — AGP 8.7.2, Gradle 8.13 wrapper, JDK 17 to run
  Gradle, compileSdk/targetSdk 34, minSdk 21, Java 8 source level, NDK 25.2.9519653
  ndkBuild. No Compose migration. No Kotlin migration.
- Desktop (Phase 5 ONLY, do not start early): Tauri 2 shell reusing the same built
  launcher-ui/ with a Rust backend implementing the same bridge contract.

PLAN (spec §3 — one phase per session/PR, each phase has an exit gate)
P0 Walking skeleton: reproducible APK build in CI + home dashboard (Silver theme
   only) in a WebView + bridge with mock data for browser dev + Play button wired
   to the real launch path with progress/error states.
P1 Functional core: versions, profiles, accounts (existing auth, tokens moved to
   Keystore-encrypted storage, never exposed to JS), downloads, settings, mods
   manager for already-supported loaders.
P2 Content: Modrinth/CurseForge browse (existing modpacks API), resource/shader
   packs, worlds, wardrobe, server browser (real ping), NeoForge spike-then-build.
P3 Themes: themes 02-10 to the spec's "distinctness checklist", Theme Store page,
   custom themes (accent/transparency/brightness/scale/anim-speed), wallpaper
   system, import/export/reset.
P4 Polish: performance page wiring, controls hub (link to existing editor),
   captures gallery, downloads history/queue, friends (manual+LAN list only).
P5 Desktop: Tauri Windows shell. Optional, last.

RULES
- Every button must do something real or be absent. No placeholder buttons, no
  lorem ipsum, no fake player counts / fake friends / fake downloads. If data is
  unavailable, show an honest empty/unavailable state.
- The bridge never returns access/refresh tokens to JavaScript. Ever.
- Theme switching is instant (CSS variables + data-theme attribute). No restart,
  no WebView reload.
- All downloads go through existing DownloadUtils/ProgressKeeper so progress,
  pause/resume and the foreground ProgressService keep working.
- Respect Mojang/Modrinth/CurseForge APIs and their rate limits/keys. CurseForge
  stays disabled when no API key is configured (existing behaviour).
- Original RwLauncher branding. Do not copy Mojang/Microsoft/other launchers'
  logos or trademarked names in UI copy (saying a version is "Minecraft Java
  Edition 1.21.4" is fine; branding the product as Minecraft is not).
- Commit per phase. Each phase ends with its exit-gate checklist in spec §3 ticked
  and the build green.

START: implement P0 only. Report which exit-gate items pass/fail before continuing.
```

---

## 2. Exact tech stack (pinned)

### 2.1 Existing engine — unchanged (this repo today)

| Layer | Choice | Version / location |
|---|---|---|
| Build | Gradle wrapper | **8.13** (`gradle/wrapper/gradle-wrapper.properties`) |
| Android Gradle Plugin | `com.android.application` | **8.7.2** (root `build.gradle`) |
| JDK to run Gradle | Temurin | **17** (CI uses 21 for one step — keep 17 locally, see §8) |
| SDK | compileSdk / targetSdk / minSdk | **34 / 34 / 21** (`app_pojavlauncher/build.gradle`) |
| App language | Java | **8** source/target (`compileOptions`) |
| Native | `ndkBuild`, `Android.mk` (not CMake) | NDK **25.2.9519653**, `src/main/jni/Android.mk` |
| UI (legacy screens) | Views/XML + AndroidX (AppCompat, Preference 1.2.0, ConstraintLayout 2.1.4, ViewPager2) | existing deps in `app_pojavlauncher/build.gradle` |
| JSON | Gson 2.8.6 (bundled jar) + `org.json` in agents | `app_pojavlauncher/libs/` |
| Networking | OkHttp-less: `HttpURLConnection` via `DownloadUtils` | existing |
| Keystore signing | `debug.keystore` (debug), `upload.jks` + env pw (gplay) | existing |
| Architectures | arm64-v8a, armeabi-v7a, x86, x86_64 | prebuilt `jniLibs/*` + JREs from CI |

### 2.2 New dashboard UI — `launcher-ui/` (the work of this spec)

| Concern | Choice | Notes |
|---|---|---|
| Framework | **React 19** + **TypeScript 5.7** (strict) | pinned in `package-lock.json` at scaffold commit |
| Bundler/dev server | **Vite 6** | `npm run dev` = browser preview with mock bridge (§5.3) |
| Runtime | **Node 22 LTS**, npm 10+ | lockfile committed; CI runs `npm ci` |
| Styling | **Plain CSS + custom properties** (`src/themes/tokens.css`, one block per theme) | No Tailwind/MUI: theming is token-driven, utility classes would fight the 10-theme requirement |
| State | **Zustand 5** | UI prefs, theme, downloads mirror; engine state stays in Java |
| Icons | **lucide-react** (line set) + **1 custom pixel SVG set** for UI-09 only | Other themes vary icons by colour/glow/stroke via CSS, not 10 icon sets (§7) |
| 3D character | **skinview3d 3.x** on **three** (its peer dep) | Renders the player's real skin PNG, cape if supplied, idle/walk/crouch + emote animations, drag to rotate. Runs in the WebView on a transparent canvas |
| Fonts | **@fontsource** packages, bundled woff2 (no network at runtime) | Inter (UI, all themes); display: Orbitron (UI-01/07/10), Cinzel (UI-08), Press Start 2P (UI-09), Unbounded or Michroma (UI-02), Sora (UI-03)… final pick per theme in §6 |
| Particles | **One custom `<canvas>` component**, config-per-theme | Types: none / stars / snow / leaves / embers / gold-dust / rain / pixel-squares. No particle library |
| Testing | Vitest 3 (unit: theme merge, bridge mock contract) + manual device gate per phase | No E2E framework in P0–P4; exit gates are manual checklists (§3) |

Versions above are *majors to pin at scaffold time*; the committed `package-lock.json` is the exact record. Do not float versions in CI.

### 2.3 Desktop shell — Phase 5 only

Tauri 2.x (Rust stable, WebView2 on Windows) wrapping the same `launcher-ui/dist`, with Rust commands implementing the §5 bridge contract over a normal `java` subprocess launch. Not started until P4's gate passes.

### 2.4 External services (only these)

| Service | Use | Endpoint / client |
|---|---|---|
| Mojang version manifest | version list + install | **via existing** `AsyncVersionList`/`MinecraftDownloader` (piston-meta) — UI does not fetch Mojang directly |
| Microsoft OAuth | account login | **via existing** `authenticator/microsoft/` WebView flow |
| mc-heads.net | skin/face images | already used by `MinecraftAccount.updateSkinFace` |
| Modrinth API | browse mods/packs/shaders | **via existing** `modloaders/modpacks/api/ModrinthApi.java` |
| CurseForge API | browse (optional) | **via existing** `CurseforgeApi.java`; disabled without key (existing `DUMMY` behaviour) |
| Server ping | player count/latency | Java socket SLP implementation added in bridge (P2) — only real results shown |

---

## 3. Implementation priority plan

Estimates are solo-dev elapsed time including testing. **The exit gate is the definition of done; dates are not.**

### P0 — Walking skeleton *(1–2 weeks)* — "It builds, it shows the dashboard, Play launches the real game"

Deliverables:
1. CI (.github/workflows) extended: `npm ci && npm run build` in `launcher-ui/` → copy `dist/` to `app_pojavlauncher/src/main/assets/launcher-ui/` (gitignored generated dir) **before** `./gradlew :app_pojavlauncher:assembleDebug`. Existing JRE/LTW download steps unchanged.
2. `LauncherActivity` hosts a full-screen `WebView` loading `assets/launcher-ui/index.html`; **legacy drawer UI remains reachable** behind a flag (`PREF_NEW_LAUNCHER_UI`, default on in debug builds only until P1 gate).
3. Bridge package `net.kdt.pojavlaunch.bridge.LauncherBridge` with §5 methods: `getUiState`, `getProfiles`, `getAccounts` (token-free), `getVersions(installed)`, `launch(...)`, `getSettings`, `setSetting`. JS→Java via `JavascriptInterface` returning JSON strings; Java→JS events via `evaluateJavascript("window.__rw.dispatch(...)")`.
4. Browser mock bridge (`launcher-ui/src/bridge/mock.ts`) implementing the same TS types with fixture data — this is what `npm run dev` uses.
5. Home dashboard matching the reference layout: left icon rail (Play/Profiles/Browse/Servers/Friends/Settings), top bar (logo, name, HOME badge, downloads, favourites, notifications, avatar+username+status), 5 left feature cards, 7 right feature cards, central 3D character (skinview3d, default/mod account skin), metallic angled Play Game button + slim info bar (Engine / Wallpaper / Emotes). **Silver theme (UI-01) only**, all other theme slots present in the switcher UI but showing Silver until P3 (greyed with "P3" tag — honest, not fake).
6. Play button: calls bridge `launch` → existing `Tools.launchMinecraft`; shows real progress stages (Checking → Downloading → Verifying → Launching) driven by existing `ProgressKeeper` events; errors surface the existing error dialog text, not a toast invention.
7. RwLauncher branding: name, logo SVG, splash (simple CSS fade of logo over bg, ≤1.2 s, skippable).

**Exit gate P0:** ☐ clean-clone CI build green ☐ APK installs on a physical Android device ☐ dashboard renders in landscape ☐ character rotates with touch-drag ☐ Play launches an already-installed version into the real game ☐ Play with a missing version shows real download progress ☐ `npm run dev` preview works with mock ☐ legacy UI still reachable.

### P1 — Functional core *(3–5 weeks)* — "Everything the old launcher could do, reachable from the new UI"

1. **Versions:** list all/installed/snapshots (existing `AsyncVersionList`), search/filter, install/uninstall with real progress, per-profile version + separate game dir (existing profile fields). Java runtime auto-selected per version via existing `MultiRTUtils`; manual runtime override in settings.
2. **Profiles:** create/edit/delete/duplicate vanilla profiles; profile switch animates the dashboard accent (uses existing `MinecraftProfile`).
3. **Accounts:** add Microsoft (existing WebView OAuth fragment launched via bridge intent), add local, switch, delete, logout. **Security change (mandatory in P1):** move `accessToken`/`msaRefreshToken` out of plaintext `MinecraftAccount` JSON into an Android-Keystore AES/GCM-encrypted file in app-private storage, with one-time migration from the old JSON files. Bridge account DTO contains only `username, uuid, type(local/microsoft/demo), online, avatarUrl` — tokens never cross into JS. Session refresh via existing `MicrosoftBackgroundLogin`.
4. **Downloads manager page:** live list from `ProgressService`/`ProgressKeeper` (speed, ETA, size), cancel + retry; pause/resume only where the underlying downloader supports it (today: retry/cancel — pause is a P1 stretch item, not promised). History = persisted list of completed/failed jobs (JSON file via bridge).
5. **Settings page:** all §16 categories that map to existing preferences — General, Appearance (theme quick-pick), Game (default version, game dir), Performance (RAM slider clamped to free memory like `Tools.launchMinecraft` does, renderer, render distance via `MCOptionUtils`), Java (runtime select, custom JVM args), Accounts, Downloads (mirrors/concurrency where existing), Storage (open game folder via existing scoped provider), Language (existing locale list), About. Controls-cheat-region: link out to existing screens (below).
6. **Mods manager (installed):** list `mods/` of active profile, enable/disable (`.jar` ↔ `.jar.disabled`), delete, import via SAF file picker (bridge intent), show loader + MC version parsed from filename/`fabric.mod.json` where present; incompatible entries flagged, not hidden. Resource packs + shader packs: same list/enable via `resourcepacks/` + `shaderpacks/` folders.
7. **Controls:** dashboard Controls card deep-links to existing `CustomControlsActivity` (touch editor) and `LauncherPreferenceControlFragment` settings — do not rebuild the editor in React.

**Exit gate P1:** ☐ fresh install → Microsoft or local login → install 1.21.x → Play ☐ second profile with Fabric + one mod via manager launches ☐ RAM slider warns when exceeding free RAM (existing dialog path) ☐ token migration tested on an upgrade install, old tokens unreadable in JS bridge ☐ airplane-mode launch of installed version works or shows honest offline error ☐ all old settings screens still accessible or fully replaced (no orphaned prefs).

### P2 — Content expansion *(4–6 weeks)*

1. **Discover/Browse:** Modrinth search (existing API client) for mods, resource packs, shaders, modpacks; filter by MC version + loader; install into active profile; CurseForge tab only if a key is configured. Content descriptions/icons from API responses only.
2. **NeoForge:** *2-day spike gate first* — verify installer flow against `neoforged.net` maven + the existing `forge_installer` agent approach. If spike fails, NeoForge ships as P4 stretch and the UI hides it (no dead button).
3. **Worlds:** list `saves/` with thumbnail (`icon.png` if present, else generated gradient), play-world shortcut (launch + auto-connect args), import/export `.zip` via SAF, backup/restore to dated zip, delete with confirm.
4. **Wardrobe:** skin preview page (skinview3d large), install skin by uploading PNG (SAF) and/or applying from account UUID via mc-heads/Mojang skin API through Java bridge, skin collection = folder of saved PNGs with thumbnails. **Capes:** rendered only when a cape PNG/URL is supplied (skinview3d supports it); no fake capes.
5. **Servers:** manual add/edit/delete/favourite (JSON store via bridge), real SLP ping from Java (status, players online/max, latency ms, MOTD), quick-join = launch with `--server` args, recent servers = last joins. Offline/unreachable shows "Offline", never invented numbers.

**Exit gate P2:** ☐ install a Modrinth modpack end-to-end ☐ import/export a world zip round-trip ☐ custom skin PNG applied and visible in 3D + in-game ☐ server entry shows real player count for a known public server and honest Offline for a dead one ☐ NeoForge either launches or is hidden per spike result.

### P3 — Ten themes + Theme Store *(3–4 weeks; theme *engine* from P0, themes 02–10 here)*

Each theme must pass the §6 distinctness checklist — a recolour alone fails the gate.
Deliver the Theme Store page: grid preview (live-apply on tap with revert-on-cancel), per-theme wallpaper, customisation controls (accent colour picker, panel transparency, brightness, bg blur, dark-overlay, animation speed multiplier, UI scale, particle toggle, play-button style among the theme's variants), save custom theme → JSON (schema §6.3) in app storage, import/export via SAF, reset-to-default per theme and global.

**Exit gate P3:** ☐ all 10 themes switch instantly (<100 ms, no reload) on device ☐ custom theme saved → app restart → still applied ☐ export→import on second install reproduces it ☐ Pixel theme uses pixel font + pixel icon set + square panels ☐ readability check: text contrast passes on every theme's default wallpaper.

### P4 — Polish & power features *(2–3 weeks)*

1. **Performance page:** hardware detection surfaced from Java (free RAM, ABI, GPU renderer string), graphics presets (existing render-distance/FPS options via `MCOptionUtils`), low-end mode toggle (disables particles/animations — wired to the same flags the UI reads), performance-mod recommendations (static, honest list linking to Discover search — no fake "installed" claims).
2. **Captures:** gallery over `screenshots/` (real files), view/share/delete; Recordings page lists screen recordings found in the game dir/MediaStore with share/delete — **no in-game replay system is built** (see §9).
3. **Friends:** manual friends list + "LAN friends" = entries added manually with a note field. **No Xbox/social API in v1** — the card says so plainly.
4. **Controls Hub:** list/import/export custom-control layout JSON files (existing `CustomControls` serialisation via bridge), preset download = shipped preset files only.
5. Notifications = in-app event log (download finished, launch failed) persisted locally; no push infrastructure.

**Exit gate P4:** ☐ low-end mode measurably reduces animations (flag check + jank-free scroll on a 3 GB device) ☐ captures of real screenshots display ☐ control layout export→import round-trips into the native editor ☐ no UI element promises Xbox friends, replays, or Bedrock play.

### P5 — Windows desktop *(optional, 3+ weeks, only after P4)*

Tauri 2 shell + Rust backend implementing the §5 contract: Mojang manifest download, system Java 17/21 detection/install prompt, classpath launch as subprocess (standard desktop launching — the Android JNI path does **not** apply), same `launcher-ui` build. Android remains the primary platform; desktop is a second frontend on the same UI, not a rewrite.

**Exit gate P5:** ☐ Windows build launches vanilla 1.21.x ☐ same saved custom theme JSON works on both platforms.

---

## 4. Project structure (target)

```
RwLauncher/
├── app_pojavlauncher/                  # existing Android app (engine) — minimal changes
│   └── src/main/java/net/kdt/pojavlaunch/
│       ├── bridge/                     # NEW: WebView <-> engine boundary (P0)
│       │   ├── LauncherBridge.java     #   JavascriptInterface entry points (§5)
│       │   ├── BridgeDtos.java         #   token-free DTOs (Gson)
│       │   └── BridgeEvents.java       #   progress/launch/auth events -> JS
│       ├── MainActivity.java           # unchanged (game screen)
│       ├── LauncherActivity.java       # hosts WebView dashboard (flagged, P0)
│       └── ...                         # everything else unchanged
│   └── src/main/assets/launcher-ui/    # GENERATED by npm build (gitignored)
├── launcher-ui/                        # NEW: React dashboard (this spec's main work)
│   ├── package.json / vite.config.ts / index.html
│   └── src/
│       ├── main.tsx  App.tsx
│       ├── bridge/  types.ts (contract) · android.ts (real) · mock.ts (browser dev)
│       ├── themes/  definitions.ts · tokens.css · particles.ts (config per theme)
│       ├── components/ Sidebar · TopBar · FeatureCard · PlayButton ·
│       │               CharacterView (skinview3d) · ParticleLayer · Slider/Picker kit
│       ├── pages/   Home · Profiles · Browse · Servers · Friends · Settings ·
│       │            Downloads · ModsManager · Worlds · Wardrobe · Captures ·
│       │            ThemeStore · ControlsHub
│       ├── store/   zustand stores (theme, accounts mirror, downloads mirror)
│       └── assets/  wallpapers/ (webp) · fonts/ (bundled woff2) · logo.svg
├── docs/RWLAUNCHER_BUILDABLE_SPEC.md   # this file
├── forge_installer/  arc_dns_injector/  jre_lwjgl3glfw/   # existing agents/LWJGL (unchanged)
└── desktop/                            # P5 only: Tauri shell — do not scaffold before P4
```

Rules: `launcher-ui` never talks to Mojang/Modrinth directly (bridge does, so the desktop port and rate-limits stay consistent); Java engine code never parses theme/CSS concerns; the only new Java package is `bridge/`.

---

## 5. Bridge contract (UI ↔ engine)

### 5.1 Transport
- JS → Java: `window.AndroidBridge.<method>(jsonArgs) → JSON string` (synchronous, cheap calls only) and callback-style for long ops (`launch`, `installVersion` return a job id; progress arrives as events).
- Java → JS: `window.__rwEvents.dispatch({type, payload})`.
- Every payload is versioned: `{v:1, data:{…}}`. Unknown fields are ignored by both sides.

### 5.2 Methods (P0 subset marked ●, rest arrive in their phase)

| Group | Methods | Phase |
|---|---|---|
| System | `getUiState` (locale, scale, flags) ● · `getDeviceInfo` (RAM/ABI/GPU) P4 · `openPath`/`pickFiles` (SAF) P1 | P0+ |
| Accounts | `listAccounts` ● · `addMicrosoftAccount` (opens existing OAuth UI) P1 · `addLocalAccount` · `switchAccount` · `removeAccount` · `logout` — **DTO: id, username, uuid, type, online, avatarUrl. Never tokens.** | P1 |
| Profiles/Versions | `listProfiles` ● · `createProfile/updateProfile/deleteProfile` P1 · `listVersions(filter)` ● installed-only in P0 · `installVersion(versionId) → jobId` P0 · `uninstallVersion` P1 · `listRuntimes` P1 | P0+ |
| Launch | `launch({profileId, versionId}) → jobId` ● · events `launch.stage(name,%)`, `launch.failed(message)` ● | P0 |
| Downloads | `listDownloads` · `cancelDownload(jobId)` · `retryDownload(jobId)` · `downloadHistory` · events `download.progress/speed/completed/failed` | P0 stages, P1 page |
| Settings | `getSettings` ● · `setSetting(key,value)` P1 (keys mirror `LauncherPreferences` + `MCOptionUtils`) | P0+ |
| Content | `listMods/listResourcePacks/listShaders` P1 · `setContentEnabled/removeContent/importContent(fileUri)` P1 · `searchContent(source,query,filters)` P2 · `installContent(...)` P2 | P1+ |
| Worlds | `listWorlds` · `importWorld/exportWorld/backupWorld/deleteWorld` | P2 |
| Wardrobe | `getSkin(accountId) → png data/file path` ● (for CharacterView) · `applySkin(fileUri)` · `listSkins/saveSkin` | P0 read, P2 write |
| Servers | `listServers/addServer/updateServer/removeServer` · `pingServers → {status,players,latency,motd}` · `joinServer(serverId)` (launch w/ args) | P2 |
| Themes/UX | `saveCustomTheme(json)/loadCustomThemes/deleteCustomTheme` (files in app-private `themes/`) P3 · `openControlsEditor()` / `openLegacyScreen(name)` P1 | P3 |

### 5.3 Mock bridge
`src/bridge/mock.ts` implements the same TS signatures with fixtures (fake profile, fake downloads ticking via timers labelled clearly as preview data in dev). It exists so the UI is developable/verifiable in a browser with zero Android tooling. Mock data must be visually marked in dev builds and must never ship enabled in release.

---

## 6. Theme system

### 6.1 Architecture
- One `data-theme="<id>"` attribute on `<html>`; theme CSS in `tokens.css` sets **design tokens**: `--bg`, `--panel`, `--panel-alpha` (transparency slider), `--border`, `--accent`, `--accent-2`, `--text`, `--text-dim`, `--radius`, `--clip` (corner-cut shape), `--font-display`, `--font-ui`, `--glow`, `--btn-metal-*` (play button gradient stops), `--shadow`.
- User customisation = inline custom-property overrides on `:root` (accent, transparency, brightness filter, blur, overlay opacity, anim-speed multiplier `--anim-speed`, UI scale via root `font-size`). Applied live, persisted via bridge (`saveCustomTheme`), restored at startup before first paint.
- Switching = change attribute + overrides. No reload, no restart. Target <100 ms on a mid-range phone.

### 6.2 The 10 themes — distinctness checklist (P3 gate)

A theme is done only when **all** differ from UI-01, not just colours: ① wallpaper image ② display font ③ panel geometry (radius/clip/texture) ④ Play-button style ⑤ icon treatment ⑥ particle type ⑦ lighting/glow treatment.

| # | Theme | Palette | Wallpaper | Display font | Play button | Particles |
|---|---|---|---|---|---|---|
| 01 | CS Launcher X · Premium Silver | black/charcoal/silver | MC forest dusk | Orbitron | brushed silver, angled cuts | faint dust |
| 02 | Lunar · Neon Purple | black/neon purple | cosmic/End sky | Michroma | purple gradient glow | stars |
| 03 | Feather · Minimal Clean | white/grey/charcoal | soft bright plains | Sora | flat light, subtle shadow | none |
| 04 | Shadow · Dark Red | black/crimson | Nether | Archivo Black/russo | red metallic sharp | embers |
| 05 | Crystal · Ice Blue | ice blue/white/silver | frozen biome | Orbitron | icy frosted glass | snow |
| 06 | Emerald · Nature | emerald/black | lush forest | Sora | green metallic | leaves |
| 07 | Galaxy · Space | navy/violet/cyan | space/skyblock void | Unbounded | cyan-violet glow | stars+drift |
| 08 | Royal · Black & Gold | black/gold | castle dusk | Cinzel | gold metallic | gold dust |
| 09 | Pixel · Retro | charcoal/multicolour | village day | Press Start 2P | blocky pixel steps | pixel squares |
| 10 | Phantom · Cyberpunk | black/cyan/pink | cyberpunk city | Orbitron | hologram cyan/pink | rain |

UI-03 (light theme) and UI-09 (pixel) are the stress tests: tokens must support light surfaces and `border-radius:0` + `image-rendering:pixelated` icons without layout breaks.

### 6.3 Custom theme JSON (schema v1)
```json
{ "v":1, "name":"My Silver+", "baseTheme":"csx", "tokens":{ "--accent":"#8be9fd" },
  "wallpaper":"custom:<bridge-file-id>", "panelAlpha":0.72, "brightness":1.05,
  "blur":6, "overlay":0.45, "animSpeed":1.0, "uiScale":1.0, "particles":"stars" }
```
Export = download this JSON; import = validate keys against the token allowlist (reject unknown/`url(javascript:…)`-style values) then apply.

---

## 7. Assets to produce

| Asset | Spec | Phase |
|---|---|---|
| Logo (SVG) + app icon (adaptive/mipmap set) | original "RW" mark, works monochrome + gold | P0 |
| 10 theme wallpapers | 2560×1440 WebP, original generated art in MC-esque biomes (no copied Mojang key art), darkened centres for readability | P3 (01 in P0) |
| 8 extra wallpapers for the wallpaper picker | forest/Nether/End/frozen/castle/city/space/village + user-upload (bridge file copy) | P3 |
| Pixel icon set (~20 icons, 16×16 gritty SVG) | UI-09 only | P3 |
| Default character skin | programmatic placeholder skin PNG (clearly a stand-in until account skin loads) | P0 |
| Fonts (woff2, OFL-licensed) | Inter + per-theme display fonts (§6.2), subsetted | P0–P3 |
| Splash | logo + progress shimmer over UI-01 wallpaper, skippable, ≤1.2 s | P0 |

Character rendering is the player's **own skin file** fetched via bridge (account UUID → skin PNG on disk, or user-uploaded PNG in Wardrobe) — there is no bundled "stock Steve" 3D model to license or fake.

---

## 8. Build & install instructions

### Prerequisites
- JDK **17** (Gradle) — also JDK 21 available for CI parity; Android SDK 34 + NDK **25.2.9519653** (`sdkmanager "ndk;25.2.9519653" "platforms;android-34" "build-tools;34.0.0"`).
- Node **22 LTS** + npm (UI only).
- The three CI-fetched artefacts (§2.1 note): JREs 8/17/21 into `app_pojavlauncher/src/main/assets/components/{jre,jre-new,jre-21}`, `ltw-release.aar` into `app_pojavlauncher/libs/`. Reproduce locally from `.github/workflows/android.yml` steps — a plain clone will compile but cannot launch the game without them.

### UI (browser preview, no Android needed)
```bash
cd launcher-ui
npm ci
npm run dev        # mock bridge, http://localhost:5173
npm run build      # -> launcher-ui/dist (copied into APK assets by CI/local script)
```

### Android APK
```bash
bash scripts/languagelist_updater.sh       # regenerate language_list.txt
./gradlew :jre_lwjgl3glfw:jar :forge_installer:jar :arc_dns_injector:jar
./gradlew :app_pojavlauncher:assembleDebug # -> app_pojavlauncher/build/outputs/apk/debug/
```
With the new UI: run the npm build first and copy `dist/*` → `app_pojavlauncher/src/main/assets/launcher-ui/` (CI does this; a matching Gradle `Copy` task wired into `mergeDebugAssets` is a P0 deliverable if preferred — pick one, document it in the PR).

### Install
`sideload the debug APK` (or `adb install -r app-...-debug.apk`), launch, grant storage on first run, log in (Microsoft or local), install a version, Play. Release/Google Play builds: existing `release`/`gplay` types + `upload.jks` env password — unchanged.

---

## 9. Explicit non-goals & platform limitations

These are deliberate cuts that keep the promise honest. The UI must not imply otherwise.

| Item from the original prompt | Decision |
|---|---|
| Minecraft **Bedrock** on Android | **Not supported.** This engine is Java Edition via Pojav. No Bedrock button exists. |
| iOS | **Out of scope for this repo** (separate upstream `PojavLauncher_iOS` repo). |
| Windows/macOS/Linux | Phase 5 Tauri port (Windows first). Until then: "Desktop — coming in P5" is not shown in the Android UI at all. |
| Xbox/Microsoft **friends list** | Not in v1. Friends page = manual + LAN entries only, labelled as such (P4). |
| Gameplay **recordings / replays** | No replay-mod system. Page lists existing recording files/screenshots only (P4). |
| **Capes** for accounts that don't own one | Rendered only if a cape asset is supplied (Wardrobe upload / skin provider). Never faked. |
| **Pause/resume** downloads | Only if the existing downloader gains it; P1 ships cancel+retry, pause is a stretch goal. |
| Server player counts | Real SLP ping only; unreachable = "Offline/Unknown". No directory scraping of third-party server lists. |
| NeoForge | P2 spike-gated (§3). Hidden in UI until it launches for real. |
| CurseForge browse | Only with a configured API key (existing behaviour); otherwise the tab explains it's disabled. |
| Performance promises | No FPS numbers in UI copy beyond what the game/settings actually report. |

---

## 10. Risks & mitigations

| Risk | Mitigation in this plan |
|---|---|
| WebView performance on low-end devices (blur/particles/animations) | P0: cap particle count by device RAM; P4 low-end mode disables blur+particles; backdrop-blur used sparingly (tokens can zero it) |
| skinview3d in Android WebView (WebGL) | P0 gate includes on-device render check across one Adreno + one Mali device; fallback = static skin render via mc-heads 3D image service if WebGL fails |
| Token migration bug locks users out | P1: migration keeps original JSON backed up until first successful refresh; rollback path documented in PR |
| Scope creep (10 themes × everything) | Theme *engine* in P0, themes 02–10 strictly in P3; each phase's gate blocks the next |
| Bridge becomes a god-object | §5 contract is the ceiling: new method ⇒ spec update + DTO review; engine logic stays in existing classes |
| Upstream discontinued | This fork is the product now; CI JRE/LTW artefact URLs are pinned dependencies — if they disappear, §8 steps must be re-pointed (tracked risk, P0 note) |

---

## 11. Definition of "finished" (replaces the original §23)

The original prompt's final-output section asked for everything at once. The shippable equivalent:

- **v1.0 = P0–P3 gates green** on Android: real login, real version installs, real mod management, real server pings, real skin preview, 10 genuinely distinct instant-switch themes, custom themes that persist and export/import.
- **v1.1 = P4** polish (captures, controls hub, low-end mode, honest friends/recordings pages).
- **v2.0 = P5** Windows desktop on the same UI/engine contract.

Anything not listed in a phase gate above is not promised, however it was phrased in the original prompt.
