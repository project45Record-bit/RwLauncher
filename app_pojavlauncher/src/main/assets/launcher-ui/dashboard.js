(function () {
    'use strict';

    var bridge = window.AndroidBridge || null;
    var EMPTY_IMAGE = 'data:image/gif;base64,R0lGODlhAQABAAD/ACwAAAAAAQABAAACADs=';
    var state = {
        accounts: [], profiles: [], content: [], files: {}, downloads: [],
        selectedAccountId: null, accountSelectionPinned: false, selectedProfileId: null, selectedWorldId: null,
        selectedRecordingId: null, selectedControlId: null,
        contentFilter: 'all', contentGrid: false, musicFilter: 'all',
        musicFavorites: {}, shuffle: false, repeat: false,
        modTab: 'browse', modSource: 'modrinth', modProfile: {}, modInstalledMetadata: [], modInstalledError: '',
        modSearch: {started: false, items: [], total: 0, offset: 0, nextOffset: 0, loading: false, error: '', query: '', sort: 'relevance', source: 'modrinth'},
        modVersions: {started: false, projectId: '', items: [], loading: false, error: '', loaded: false, source: 'modrinth'},
        selectedMod: null, selectedVersionId: '', modOperationRunning: false,
        settings: {}, settingsCategory: 'general', rendererOptions: [],
        runtimeOptions: {versions: [], runtimes: [], selected: '', importAvailable: false},
        runtimeImportPending: false, runtimePollTimer: null,
        runtimeImportBaseline: null, runtimeImportBaselineInvalid: 0, runtimeImportBaselineError: '',
        launchRequested: false, launchPanelOpen: false, launchSawTasks: false, launchFinished: false, launchError: '',
        toastTimer: null, armed: null, localSkinFileId: null,
        newInstanceVersion: '1.21.4', newInstanceLoader: 'Fabric'
    };
    var pageIds = ['accountPage', 'modsPage', 'instancePage', 'profileTypePage', 'newInstancePage', 'musicPage', 'socialPage',
        'signinPage', 'localLoginPage', 'voicePage', 'battlePage', 'assistantPage', 'worldsPage',
        'recordingsPage', 'controlsPage', 'promoPage', 'settingsPage', 'serversPage',
        'wardrobePage', 'capturesPage', 'downloadsPage'];
    var pageLabels = {
        home: 'HOME', accountPage: 'ACCOUNTS', modsPage: 'MODS', instancePage: 'PROFILES', profileTypePage: 'NEW PROFILE', newInstancePage: 'NEW INSTANCE',
        musicPage: 'MUSIC', socialPage: 'SOCIAL', signinPage: 'SIGN IN', localLoginPage: 'LOCAL LOGIN', voicePage: 'VOICE',
        battlePage: 'BATTLE PASS', assistantPage: 'AI ASSISTANT', worldsPage: 'WORLDS',
        recordingsPage: 'RECORDINGS', controlsPage: 'CONTROLS HUB', promoPage: 'CRATES & PROMO',
        settingsPage: 'SETTINGS', serversPage: 'SERVERS', wardrobePage: 'WARDROBE',
        capturesPage: 'CAPTURES', downloadsPage: 'DOWNLOADS'
    };
    var themes = [
        ['verdant', '00 · Verdant Green', '#a3e635'],
        ['csx', '01 · CS X Silver', '#d7dee8'], ['lunar', '02 · Lunar Purple', '#a855f7'],
        ['feather', '03 · Feather Clean', '#e2e8f0'], ['shadow', '04 · Shadow Red', '#ef4444'],
        ['crystal', '05 · Crystal Ice', '#7dd3fc'], ['emerald', '06 · Emerald', '#4ade80'],
        ['galaxy', '07 · Galaxy', '#8b5cf6'], ['royal', '08 · Royal Gold', '#d4af37'],
        ['pixel', '09 · Pixel Retro', '#35d07f'], ['phantom', '10 · Phantom Cyber', '#22d3ee']
    ];
    var wallpapers = [
        ['village', 'Village Raid', 'assets/bg-village.jpg', ''],
        ['forest', 'Forest Dusk', 'assets/bg-forest.jpg', ''],
        ['forest-night', 'Forest Night', 'assets/bg-forest.jpg', 'brightness(.55) hue-rotate(180deg) saturate(.7)'],
        ['golden-hour', 'Golden Hour', 'assets/bg-forest.jpg', 'sepia(.35) saturate(1.4) brightness(1.05)'],
        ['squid-coast', 'Squid Coast', 'assets/squid-coast.png', 'saturate(.82) brightness(.88)']
    ];

    function byId(id) { return document.getElementById(id); }
    function parseJSON(value, fallback) {
        try {
            var parsed = JSON.parse(value);
            return parsed == null ? fallback : parsed;
        } catch (error) { return fallback; }
    }
    function call(method, args, fallback) {
        if (!bridge || typeof bridge[method] !== 'function') return fallback;
        try { return bridge[method].apply(bridge, args || []); }
        catch (error) { return fallback; }
    }
    function ok(result) { return result === 'ok' || result === 'started'; }
    function errorText(result, fallback) {
        return typeof result === 'string' && result.indexOf('error:') === 0
            ? result.substring(6) : (fallback || 'Native action could not be completed.');
    }
    function escapeHTML(value) {
        return String(value == null ? '' : value).replace(/[&<>"']/g, function (character) {
            return {'&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'}[character];
        });
    }
    function cssUrl(value) { return String(value || '').replace(/["\\\n\r]/g, ''); }
    function toast(message) {
        var element = byId('toast');
        if (!element) return;
        element.textContent = message;
        element.classList.add('show');
        clearTimeout(state.toastTimer);
        state.toastTimer = setTimeout(function () { element.classList.remove('show'); }, 3200);
    }
    function formatSize(bytes, directory) {
        if (directory) return 'Folder';
        var value = Number(bytes) || 0;
        if (value < 1024) return value + ' B';
        if (value < 1048576) return (value / 1024).toFixed(1) + ' KB';
        if (value < 1073741824) return (value / 1048576).toFixed(1) + ' MB';
        return (value / 1073741824).toFixed(1) + ' GB';
    }
    function formatTime(milliseconds) {
        var seconds = Math.max(0, Math.floor((Number(milliseconds) || 0) / 1000));
        return Math.floor(seconds / 60) + ':' + String(seconds % 60).padStart(2, '0');
    }
    function formatDate(milliseconds) {
        return milliseconds ? new Date(Number(milliseconds)).toLocaleString() : '';
    }
    function readArray(method, args) {
        var value = parseJSON(call(method, args, '[]'), []);
        return Array.isArray(value) ? value : [];
    }
    function readFiles(type) {
        state.files[type] = readArray('getFiles', [type]);
        return state.files[type];
    }
    function findById(items, id, key) {
        key = key || 'id';
        for (var i = 0; i < items.length; i++) if (String(items[i][key]) === String(id)) return items[i];
        return null;
    }
    function imageData(type, id) {
        var image = parseJSON(call('getImage', [type, id], '{}'), {});
        return image && image.data ? 'data:' + (image.mime || 'image/png') + ';base64,' + image.data : EMPTY_IMAGE;
    }
    function accountSkinData(account) {
        if (!account) return {};
        return parseJSON(call('getSkin', [account.id], '{}'), {});
    }
    function accountSkin(account) {
        if (!account) return EMPTY_IMAGE;
        var cached = accountSkinData(account);
        if (cached && cached.data) return 'data:' + (cached.mime || 'image/png') + ';base64,' + cached.data;
        return usableSkinSource(account, account.skinUrl) ? (account.skinUrl || EMPTY_IMAGE) : EMPTY_IMAGE;
    }
    function usableSkinSource(account, source) {
        var text = String(source || '');
        var match = text.match(/^https?:\/\/mc-heads\.net\/(?:head|skin)\/([^/?]+)/i);
        return !match || !/^0+$/.test(match[1].replace(/-/g, ''));
    }
    function validAccountUuid(account) {
        var uuid = String(account && account.uuid || '').replace(/-/g, '');
        return !!uuid && !/^0+$/.test(uuid);
    }
    function accountSkinTexture(account, headSource) {
        if (!account) return EMPTY_IMAGE;
        // Local accounts store the imported PNG in the existing skin field. Reuse
        // the headSource result so renderTop does not compress it a second time.
        // The viewer validates whether it is a full 64x64/64x32 texture.
        if (account.type === 'Local' || account.type === 'Demo') {
            return headSource && headSource !== EMPTY_IMAGE ? headSource : EMPTY_IMAGE;
        }
        if (account.skinTextureUrl && usableSkinSource(account, account.skinTextureUrl)) return account.skinTextureUrl;
        // Backward compatibility for older bridges and browser mocks: a data URL
        // may already be a full texture, while a UUID can supply the raw skin.
        if (account.skinUrl && usableSkinSource(account, account.skinUrl) && String(account.skinUrl).indexOf('data:') === 0) return account.skinUrl;
        if (validAccountUuid(account)) return 'https://mc-heads.net/skin/' + encodeURIComponent(account.uuid);
        if (account.skinUrl && usableSkinSource(account, account.skinUrl)) {
            var skinUrl = String(account.skinUrl);
            var headPrefix = skinUrl.indexOf('https://mc-heads.net/head/') === 0 ? 'https://mc-heads.net/head/' :
                (skinUrl.indexOf('http://mc-heads.net/head/') === 0 ? 'http://mc-heads.net/head/' : '');
            if (headPrefix) {
                var identifier = skinUrl.substring(headPrefix.length).split('/')[0];
                if (identifier) return 'https://mc-heads.net/skin/' + identifier;
            }
            return skinUrl;
        }
        return EMPTY_IMAGE;
    }
    function accountAvatarSources(account) {
        if (!account) return ['assets/rw-launcher-logo.png'];
        var sources = [];
        function add(source) {
            if (source && source !== EMPTY_IMAGE && usableSkinSource(account, source) && sources.indexOf(source) === -1) sources.push(source);
        }
        var cached = accountSkinData(account);
        // Newer native bridges provide a cropped head separately from the full
        // atlas. Older bridges still get the cached image/head URL below.
        if (cached && cached.avatar) add('data:' + (cached.avatarMime || 'image/png') + ';base64,' + cached.avatar);
        if (cached && cached.data) add('data:' + (cached.mime || 'image/png') + ';base64,' + cached.data);
        add(account.skinUrl);
        if (validAccountUuid(account)) add('https://mc-heads.net/head/' + encodeURIComponent(account.uuid) + '/100');
        add(account.skinTextureUrl);
        add(accountSkinTexture(account, cached && cached.data
            ? 'data:' + (cached.mime || 'image/png') + ';base64,' + cached.data : accountSkin(account)));
        return sources;
    }
    function accountAvatar(account) {
        var sources = accountAvatarSources(account);
        // No account retains the existing brand mark. An account without any
        // real skin source gets an initial fallback, never a fake skin/logo.
        return sources.length ? sources[0] : EMPTY_IMAGE;
    }
    function accountSkinLabel(account) {
        var cached = accountSkinData(account);
        if (cached && cached.data) return 'Real cached account skin';
        if (account.skinUrl) return 'Account profile skin';
        return 'No cached skin available';
    }
    function avatarInitial(account) {
        return account ? String(account.name || account.username || '?').charAt(0).toUpperCase() : '';
    }
    function showAvatarInitial(element, account) {
        element.style.backgroundImage = 'none';
        element.classList.add('avatar-unavailable');
        element.setAttribute('data-initial', avatarInitial(account));
    }
    function showAvatarSource(element, source) {
        element.style.backgroundImage = 'url("' + cssUrl(source) + '")';
        element.classList.remove('avatar-unavailable');
        element.removeAttribute('data-initial');
    }
    function avatarHeadFromImage(image, account, source) {
        var width = image.naturalWidth || image.width;
        var height = image.naturalHeight || image.height;
        var atlas = width >= 64 && width % 64 === 0 && (height === width / 2 || height === width);
        if (!atlas) return source;
        var cached = accountSkinData(account);
        var cachedData = cached && cached.data
            ? 'data:' + (cached.mime || 'image/png') + ';base64,' + cached.data : '';
        var localAtlas = (account.type === 'Local' || account.type === 'Demo') && source === cachedData;
        var remoteAtlas = source === account.skinTextureUrl ||
            (source === account.skinUrl && String(account.skinUrl).indexOf('data:') === 0);
        if (!localAtlas && !remoteAtlas) return source;
        try {
            var scale = width / 64;
            var canvas = document.createElement('canvas');
            canvas.width = 64;
            canvas.height = 64;
            var context = canvas.getContext('2d');
            context.imageSmoothingEnabled = false;
            context.drawImage(image, 8 * scale, 8 * scale, 8 * scale, 8 * scale, 0, 0, 64, 64);
            // Include the hat layer when the atlas provides it.
            if (height === width) context.drawImage(image, 40 * scale, 8 * scale, 8 * scale, 8 * scale, 0, 0, 64, 64);
            else context.drawImage(image, 32 * scale, 0, 8 * scale, 8 * scale, 0, 0, 64, 64);
            return canvas.toDataURL('image/png');
        } catch (error) {
            // A cross-origin atlas can be displayed but not read by canvas. It is
            // still the account's real skin, so keep it rather than showing a logo.
            return source;
        }
    }
    function setAvatar(element, account) {
        if (!element) return;
        if (!account) {
            element.__avatarRequest = (element.__avatarRequest || 0) + 1;
            element.__avatarSignature = '';
            element.__avatarLoading = false;
            element.__avatarLoaded = false;
            showAvatarSource(element, 'assets/rw-launcher-logo.png');
            return;
        }
        var sources = accountAvatarSources(account);
        var signature = String(account.id || account.name || '') + '|' + sources.join('|');
        if (element.__avatarSignature === signature && (element.__avatarLoading || element.__avatarLoaded)) return;
        var request = (element.__avatarRequest || 0) + 1;
        element.__avatarRequest = request;
        element.__avatarSignature = signature;
        element.__avatarLoading = true;
        element.__avatarLoaded = false;
        showAvatarInitial(element, account);
        if (!sources.length) {
            element.__avatarLoading = false;
            element.__avatarLoaded = true;
            return;
        }
        function attempt(index) {
            if (request !== element.__avatarRequest) return;
            if (index >= sources.length) {
                element.__avatarLoading = false;
                element.__avatarSignature = '';
                showAvatarInitial(element, account);
                return;
            }
            var source = sources[index];
            var image = new Image();
            image.onload = function () {
                if (request !== element.__avatarRequest) return;
                showAvatarSource(element, avatarHeadFromImage(image, account, source));
                element.__avatarLoading = false;
                element.__avatarLoaded = true;
            };
            image.onerror = function () { attempt(index + 1); };
            image.src = source;
        }
        attempt(0);
    }
    function activeAccount() {
        return state.accounts.filter(function (item) { return item.selected; })[0] || null;
    }
    function selectedAccount() {
        if (!state.accounts.length) return null;
        var account = findById(state.accounts, state.selectedAccountId);
        if (!account) account = activeAccount() || state.accounts[0];
        return account;
    }
    function currentProfile() {
        return state.profiles.filter(function (item) { return item.selected; })[0] || null;
    }
    function confirmAction(message, action) {
        if (window.confirm(message)) action();
    }
    function nativeAction(destination) {
        if (!bridge) { toast('Native Android bridge is unavailable in this browser preview.'); return; }
        var result;
        if (destination === 'importMod') result = call('importMod', [], 'error:native unavailable');
        else result = call('openNative', [destination], 'error:native unavailable');
        if (ok(result)) {
            var labels = {
                auth: 'Microsoft login', localAuth: 'local account login', newProfile: 'profile type',
                profileVanilla: 'vanilla profile', profileOptifine: 'OptiFine profile',
                profileFabric: 'Fabric profile', profileQuilt: 'Quilt profile', profileForge: 'Forge profile',
                profileModpack: 'modpack profile', profileBta: 'BTA profile'
            };
            var label = labels[destination] || destination;
            if (destination === 'wipeController') toast('Controller mapping reset requested.');
            else if (destination === 'notifications') toast('Android notification permission request opened.');
            else if (destination === 'importControls' || destination === 'importMod') toast('Android file picker requested.');
            else toast('Opening native ' + label + ' screen…');
        } else toast(errorText(result, 'Native screen is unavailable.'));
    }

    function newInstanceJava(version, automatic) {
        if (!automatic) return 'Manual · native settings';
        var number = parseFloat(version);
        var runtime = number >= 1.205 ? 'OpenJDK 21' : (number >= 1.17 ? 'OpenJDK 17' : 'OpenJDK 8');
        return runtime + ' (auto)';
    }
    function updateNewInstancePreview() {
        var nameElement = byId('newInstanceName');
        if (!nameElement) return;
        var name = nameElement.value.trim() || 'My Instance';
        var ram = byId('newInstanceRam').value;
        var automaticJava = byId('newInstanceAutoJava').classList.contains('on');
        var loader = state.newInstanceLoader;
        var styles = {
            Vanilla: ['#64748b', 'V'], OptiFine: ['#0284c7', 'O'], Fabric: ['#2563eb', 'F'],
            Forge: ['#ea580c', 'F'], Quilt: ['#7c3aed', 'Q'], BTA: ['#dc2626', 'B']
        };
        var style = styles[loader] || styles.Fabric;
        var slug = name.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '') || 'my-instance';
        byId('newInstanceIcon').style.background = style[0];
        byId('newInstanceIcon').textContent = style[1];
        byId('newInstancePreviewName').textContent = name;
        byId('newInstancePreviewMeta').textContent = 'Minecraft ' + state.newInstanceVersion + ' · ' + loader;
        byId('newInstanceVersionPreview').textContent = state.newInstanceVersion;
        byId('newInstanceLoaderPreview').textContent = loader;
        byId('newInstanceJavaPreview').textContent = newInstanceJava(state.newInstanceVersion, automaticJava);
        byId('newInstanceRamPreview').textContent = ram + ' MB';
        byId('newInstanceRamValue').textContent = ram + ' MB';
        byId('newInstanceFolderPreview').textContent = '/instances/' + slug;
        byId('newInstanceJavaHint').textContent = automaticJava
            ? 'Version ke hisaab se OpenJDK auto-select' : 'Manual runtime · native settings me chuno';
    }

    // ---------------------------------------------------------------
    // Navigation, appearance and home state
    // ---------------------------------------------------------------
    function showPage(id) {
        if (id !== 'home' && pageIds.indexOf(id) === -1) return;
        // Authentication pages use the same saved wallpaper as every other page.
        var authPage = id === 'signinPage' || id === 'localLoginPage';
        byId('stage').classList.toggle('auth-page-open', authPage);
        byId('stage').classList.toggle('profile-type-open', id === 'profileTypePage');
        byId('stage').classList.toggle('new-instance-open', id === 'newInstancePage');
        byId('stage').classList.toggle('dashboard-page-open', id !== 'home');
        document.querySelectorAll('.dashboard-page').forEach(function (page) {
            page.classList.toggle('open', id !== 'home' && page.id === id);
        });
        document.querySelectorAll('.railbtn').forEach(function (button) {
            button.classList.toggle('on', button.getAttribute('data-page') === id);
        });
        byId('pageBadge').textContent = pageLabels[id] || 'HOME';
        if (id === 'home') byId('notif').classList.remove('open');
        if (id === 'accountPage') { refreshAccounts(); renderAccounts(); }
        if (id === 'signinPage') refreshAccounts();
        if (id === 'localLoginPage') { refreshAccounts(); renderLocalLogin(); }
        if (id === 'instancePage') { refreshProfiles(); renderProfiles(); }
        if (id === 'newInstancePage') updateNewInstancePreview();
        if (id === 'modsPage') openModsPage();
        if (id === 'musicPage') { readFiles('music'); renderMusic(); updateMusicState(); }
        if (id === 'worldsPage') renderWorlds();
        if (id === 'recordingsPage') renderRecordings();
        if (id === 'controlsPage') renderControls();
        if (id === 'settingsPage') {
            renderSettings();
            if (state.runtimeImportPending) startRuntimeImportRefresh();
        }
        if (id === 'wardrobePage') renderWardrobe();
        if (id === 'capturesPage') renderCaptures();
        if (id === 'downloadsPage') renderDownloads();
    }
    function applyTheme(id, persist) {
        if (!themes.some(function (theme) { return theme[0] === id; })) id = 'csx';
        if (persist !== false && bridge) {
            var result = call('setSetting', ['theme', id], 'error:no bridge');
            if (!ok(result)) { toast(errorText(result)); return false; }
        }
        byId('stage').setAttribute('data-theme', id);
        byId('stage').classList.toggle('silver-glass', id === 'csx');
        byId('stage').style.removeProperty('--bgfilter');
        state.settings.theme = id;
        if (persist !== false) {
            try { localStorage.setItem('rw-dashboard-theme', id); } catch (error) { }
        }
        applyWallpaper(state.settings.wallpaper || 'squid-coast', false);
        return true;
    }
    function applyWallpaper(id, persist) {
        var wallpaper = wallpapers.filter(function (item) { return item[0] === id; })[0] ||
            wallpapers.filter(function (item) { return item[0] === 'squid-coast'; })[0] || wallpapers[0];
        if (persist !== false && bridge) {
            var result = call('setSetting', ['wallpaper', wallpaper[0]], 'error:no bridge');
            if (!ok(result)) { toast(errorText(result)); return false; }
        }
        state.settings.wallpaper = wallpaper[0];
        byId('backgroundImage').src = wallpaper[2];
        byId('wallLbl').textContent = wallpaper[1];
        if (wallpaper[3]) byId('stage').style.setProperty('--bgfilter', wallpaper[3]);
        else byId('stage').style.removeProperty('--bgfilter');
        if (persist !== false) {
            try { localStorage.setItem('rw-dashboard-wallpaper', wallpaper[0]); } catch (error) { }
        }
        return true;
    }
    function initThemes() {
        var savedTheme = 'csx', savedWallpaper = 'squid-coast';
        if (bridge) {
            readSettings();
            savedTheme = state.settings.theme || savedTheme;
            savedWallpaper = state.settings.wallpaper || savedWallpaper;
        } else {
            try {
                savedTheme = localStorage.getItem('rw-dashboard-theme') || savedTheme;
                savedWallpaper = localStorage.getItem('rw-dashboard-wallpaper') || savedWallpaper;
            } catch (error) { }
        }
        state.settings.theme = savedTheme;
        state.settings.wallpaper = savedWallpaper;
        byId('stage').classList.toggle('low-end', state.settings.lowEnd === true);
        applyTheme(savedTheme, false);
        applyWallpaper(savedWallpaper, false);
    }
    function renderTop() {
        var account = activeAccount();
        byId('stiName').textContent = account ? account.name : 'No account';
        byId('stiText').textContent = account ? (account.type === 'Microsoft' ? (account.online === true ? 'Online' : 'Offline') : 'Active') : 'Add an account to continue';
        byId('stiDot').classList.toggle('hidden', !account);
        byId('stiDot').classList.toggle('off', !account || (account.type === 'Microsoft' && account.online !== true));
        setAvatar(byId('avatar'), account);
        var profile = currentProfile();
        byId('profileLbl').textContent = profile ? profile.name + ' · ' + profile.version : 'No profile';
        var headSource = account ? accountSkin(account) : EMPTY_IMAGE;
        var textureSource = account ? accountSkinTexture(account, headSource) : EMPTY_IMAGE;
        if (window.RwSkinViewer) {
            window.RwSkinViewer.setAccount(account, textureSource, headSource);
        } else {
            // Keep the original head fallback if the optional viewer did not load.
            var skin = byId('homeSkin'), fallback = byId('homeSkinFallback');
            if (account && account.type !== 'Local' && account.type !== 'Demo' && headSource && headSource !== EMPTY_IMAGE) {
                skin.src = headSource;
                skin.classList.remove('hidden');
                fallback.classList.add('hidden');
            } else {
                skin.classList.add('hidden');
                fallback.classList.remove('hidden');
            }
        }
    }

    // ---------------------------------------------------------------
    // Accounts and profiles
    // ---------------------------------------------------------------
    function refreshAccounts() {
        state.accounts = readArray('getAccounts', []);
        var active = activeAccount();
        var selectionMissing = !state.selectedAccountId || !findById(state.accounts, state.selectedAccountId);
        // A row selection is only a detail selection until Switch Account is pressed.
        // Keep it while the native account list refreshes; otherwise follow the active account.
        if (selectionMissing) state.accountSelectionPinned = false;
        if (!state.accountSelectionPinned) {
            state.selectedAccountId = active ? active.id : (state.accounts.length ? state.accounts[0].id : null);
            if (!state.accounts.length) state.accountSelectionPinned = false;
        }
        renderTop();
        renderAuthStatus();
    }
    function renderAuthStatus() {
        var status = byId('authStatusText'), preview = byId('authAccountPreview');
        if (!status) return;
        if (!bridge) {
            status.textContent = 'Native account data is unavailable in this browser preview.';
            if (preview) { preview.classList.add('hidden'); preview.innerHTML = ''; }
            return;
        }
        var count = state.accounts.length;
        var microsoft = state.accounts.filter(function (account) { return account.type === 'Microsoft'; }).length;
        var online = state.accounts.filter(function (account) {
            return account.type === 'Microsoft' && account.online === true;
        }).length;
        status.textContent = count
            ? count + ' saved account' + (count === 1 ? '' : 's') + ' · ' + microsoft + ' Microsoft · ' + online + ' online'
            : 'No saved accounts';
        if (preview) {
            if (!count) {
                preview.classList.add('hidden');
                preview.innerHTML = '';
            } else {
                preview.innerHTML = state.accounts.slice(0, 3).map(function (account) {
                    var name = String(account.name || account.username || 'Account');
                    return '<span class="auth-mini-account"><span class="auth-mini-avatar">' + escapeHTML(name.charAt(0).toUpperCase()) +
                        '</span><span>' + escapeHTML(name) + '<small>' + escapeHTML(account.type || 'Account') + '</small></span></span>';
                }).join('') + (count > 3 ? '<span class="auth-mini-account">+' + (count - 3) + ' more</span>' : '');
                preview.classList.remove('hidden');
            }
        }
    }
    function renderAccounts() {
        refreshAccounts();
        var list = byId('accList');
        byId('accCount').textContent = state.accounts.length;
        if (!state.accounts.length) {
            list.innerHTML = '<div class="empty-state"><b>No launcher accounts found</b>Use the native Microsoft or local account flow to add one.</div>';
        } else {
            list.innerHTML = state.accounts.map(function (account) {
                var selected = String(account.id) === String(state.selectedAccountId);
                var active = account.selected === true;
                var local = account.type === 'Local' || account.type === 'Demo';
                var status = active && (local || account.online === true) ? 'ACTIVE' : (account.online === true ? 'ONLINE' : 'OFFLINE');
                var avatar = accountAvatar(account);
                var avatarClass = avatar && avatar !== EMPTY_IMAGE ? '' : 'avatar-unavailable';
                return '<div class="accrow glass ' + (selected ? 'sel' : '') + '" data-account-id="' + escapeHTML(account.id) + '">' +
                    '<div class="accav ' + avatarClass + '" style="background-image:url(&quot;' + cssUrl(avatar) + '&quot;)"></div>' +
                    '<div style="flex:1;min-width:0"><div class="track-name">' + escapeHTML(account.name) +
                    (active ? ' <span class="active-marker">· ACTIVE</span>' : '') + '</div><div class="track-meta">' + escapeHTML(account.type) + ' · ' + escapeHTML(account.session) + '</div></div>' +
                    '<span class="apill"><span class="onl ' + (status === 'OFFLINE' ? 'off' : '') + '"></span>' + status + '</span></div>';
            }).join('');
            list.querySelectorAll('[data-account-id]').forEach(function (row) {
                var account = findById(state.accounts, row.getAttribute('data-account-id'));
                setAvatar(row.querySelector('.accav'), account);
                row.onclick = function () {
                    // Match the reference: select a row first, then use the real Switch Account action.
                    state.selectedAccountId = row.getAttribute('data-account-id');
                    state.accountSelectionPinned = true;
                    renderAccounts();
                };
            });
        }
        renderAccountDetail(selectedAccount());
        renderTop();
    }
    function renderAccountDetail(account) {
        var detail = byId('accountDetail');
        if (!account) {
            detail.innerHTML = '<div class="empty-state account-empty"><b>No account selected</b>Add a real Microsoft or local account using the buttons on the left.</div>';
            return;
        }
        var active = account.selected === true;
        var local = account.type === 'Local' || account.type === 'Demo';
        var online = account.online === true;
        var status = active && (local || online) ? 'Active now' : (local ? 'Ready to switch' : (online ? 'Online' : 'Offline'));
        var pill = active && (local || online) ? 'Active' : (local ? 'Local' : (online ? 'Online' : 'Offline'));
        var dotClass = !local && !online ? 'off' : (!active && local ? 'off' : '');
        var avatar = accountAvatar(account);
        var avatarClass = avatar && avatar !== EMPTY_IMAGE ? '' : 'avatar-unavailable';
        detail.innerHTML = '<div class="seclabel">SELECTED ACCOUNT</div>' +
            '<div class="account-selected-head">' +
            '<div id="dAvatar" class="accav ' + avatarClass + '" style="background-image:url(&quot;' + cssUrl(avatar) + '&quot;)"></div>' +
            '<div><div id="dName" class="account-name">' + escapeHTML(account.name) + '</div>' +
            '<div id="dType" class="account-type">' + escapeHTML(account.type) + ' account</div>' +
            '<span id="dPill" class="apill" style="margin-top:10px"><span id="dDot" class="onl ' + dotClass + '"></span><span id="dPillTxt">' + pill + '</span></span></div></div>' +
            '<div class="account-fields">' +
            '<div class="drow"><span>Status</span><b id="dvStatus">' + escapeHTML(status) + '</b></div>' +
            '<div class="drow"><span>Account type</span><b id="dvType">' + escapeHTML(account.type) + '</b></div>' +
            '<div class="drow"><span>UUID</span><b id="dvUuid">' + escapeHTML(account.uuid || 'Unavailable') + '</b></div>' +
            '<div class="drow"><span>Session</span><b id="dvSession">' + escapeHTML(account.session || 'Unavailable') + '</b></div>' +
            '<div class="drow"><span>Skin</span><b id="dvSkin">' + escapeHTML(accountSkinLabel(account)) + '</b></div></div>' +
            '<div class="account-security"><b>Secure session:</b> access tokens never cross the dashboard bridge. Native Android account storage remains in use.</div>' +
            '<div class="account-actions"><button class="abtn pri" id="btnSwitch"' + (active ? ' disabled' : '') + '>' + (active ? 'Current Account' : 'Switch Account') + '</button>' +
            (account.type === 'Microsoft' ? '<button class="abtn g" id="btnRefresh">Refresh Session</button><button class="abtn g" id="btnClear">Clear Saved Session</button>' : '') +
            '<button class="abtn g danger" id="btnRemove">Remove Account</button></div>';
        setAvatar(byId('dAvatar'), account);
        byId('btnSwitch').onclick = function () {
            if (active) return;
            var result = call('switchAccount', [account.id], 'error:no bridge');
            if (ok(result)) {
                state.selectedAccountId = account.id;
                state.accountSelectionPinned = false;
                refreshAll();
                toast('Switched to ' + account.name);
            } else toast(errorText(result));
        };
        if (byId('btnRefresh')) byId('btnRefresh').onclick = function () {
            var result = call('refreshAccount', [account.id], 'error:no bridge');
            toast(ok(result) ? 'Microsoft refresh started; native progress will show the result.' : errorText(result));
            refreshAccounts(); renderAccounts();
        };
        if (byId('btnClear')) byId('btnClear').onclick = function () {
            confirmAction('Clear the saved Microsoft session for ' + account.name + '?', function () {
                var result = call('clearSession', [account.id], 'error:no bridge');
                toast(ok(result) ? 'Saved session cleared.' : errorText(result));
                refreshAll();
            });
        };
        byId('btnRemove').onclick = function () {
            confirmAction('Remove ' + account.name + ' from this launcher? This deletes its local account file.', function () {
                var result = call('removeAccount', [account.id], 'error:no bridge');
                if (ok(result)) {
                    state.selectedAccountId = null;
                    state.accountSelectionPinned = false;
                    toast('Account removed.');
                    refreshAll();
                } else toast(errorText(result));
            });
        };
    }

    function refreshProfiles() {
        var value = parseJSON(call('getProfiles', [], '{}'), {});
        state.profiles = value && Array.isArray(value.profiles) ? value.profiles : [];
        var active = currentProfile();
        if (active) state.selectedProfileId = active.id;
        else if (state.selectedProfileId && !findById(state.profiles, state.selectedProfileId)) state.selectedProfileId = null;
        renderTop();
    }
    function renderProfiles() {
        refreshProfiles();
        var list = byId('instList');
        if (!state.profiles.length) {
            list.innerHTML = '<div class="empty-state"><b>No launcher profiles found</b>Create a profile in the native profile manager.</div>';
            return;
        }
        list.innerHTML = state.profiles.map(function (profile) {
            var selected = profile.selected === true;
            return '<div class="modrow glass ' + (selected ? '' : 'off') + '" data-profile-row="' + escapeHTML(profile.id) + '">' +
                '<div class="modico">' + escapeHTML((profile.name || '?').charAt(0).toUpperCase()) + '</div>' +
                '<div style="flex:1;min-width:0"><div class="track-name">' + escapeHTML(profile.name) + (profile.selected ? ' · CURRENT' : '') + '</div>' +
                '<div class="track-meta">Minecraft ' + escapeHTML(profile.version) + ' · ' + escapeHTML(profile.runtime || 'Default runtime') + '</div></div>' +
                '<button class="chip" data-profile-play="' + escapeHTML(profile.id) + '">Play</button>' +
                '<button class="chip" data-profile-edit="' + escapeHTML(profile.id) + '">Edit</button>' +
                '<button class="trash" data-profile-delete="' + escapeHTML(profile.id) + '" title="Delete profile">✕</button></div>';
        }).join('');
        list.querySelectorAll('[data-profile-row]').forEach(function (row) {
            row.onclick = function (event) {
                if (event.target.closest('button')) return;
                var id = row.getAttribute('data-profile-row');
                var profile = findById(state.profiles, id);
                var result = call('selectProfile', [id], 'error:no bridge');
                if (ok(result)) {
                    state.selectedProfileId = id;
                    refreshProfiles();
                    renderProfiles();
                    toast('Selected profile: ' + (profile ? profile.name : id));
                } else toast(errorText(result));
            };
        });
        list.querySelectorAll('[data-profile-play]').forEach(function (button) {
            button.onclick = function () {
                var id = button.getAttribute('data-profile-play');
                var result = call('launchProfile', [id], 'error:no bridge');
                if (ok(result)) {
                    state.selectedProfileId = id;
                    refreshProfiles();
                    renderProfiles();
                    showLaunchPanel();
                    toast('Launch requested through the native launcher.');
                } else toast(errorText(result));
            };
        });
        list.querySelectorAll('[data-profile-edit]').forEach(function (button) {
            button.onclick = function () {
                var result = call('editProfile', [button.getAttribute('data-profile-edit')], 'error:no bridge');
                toast(ok(result) ? 'Opening the native profile editor…' : errorText(result));
            };
        });
        list.querySelectorAll('[data-profile-delete]').forEach(function (button) {
            button.onclick = function () {
                var id = button.getAttribute('data-profile-delete');
                confirmAction('Delete this launcher profile? Its game folder will not be deleted.', function () {
                    var result = call('deleteProfile', [id], 'error:no bridge');
                    toast(ok(result) ? 'Profile deleted; game folder retained.' : errorText(result)); refreshProfiles(); renderProfiles();
                });
            };
        });
    }

    // ---------------------------------------------------------------
    // Installed mods, resource packs and shaders
    // ---------------------------------------------------------------
    function renderContent() {
        var query = (byId('modContentSearch').value || '').toLowerCase();
        var items = state.content.filter(function (item) {
            return (state.contentFilter === 'all' || item.type === state.contentFilter) &&
                ((item.displayName || '') + ' ' + (item.name || '')).toLowerCase().indexOf(query) !== -1;
        });
        byId('modGrid').classList.toggle('hidden', !state.contentGrid);
        byId('modContentList').classList.toggle('hidden', state.contentGrid);
        var html = items.map(contentRow).join('');
        if (!html) html = '<div class="empty-state"><b>No local content found</b>Try another filter or import a real file.</div>';
        if (state.contentGrid) {
            byId('modGrid').innerHTML = items.map(function (item) {
                var name = item.displayName || item.name || '?';
                return '<div class="image-card"><div class="modico">' + escapeHTML(name.charAt(0).toUpperCase()) + '</div>' +
                    '<div class="track-name">' + escapeHTML(name) + '</div><div class="track-meta">' + escapeHTML(item.type) + ' · ' + formatSize(item.size, false) + '</div>' +
                    contentActions(item) + '</div>';
            }).join('') || html;
        } else byId('modContentList').innerHTML = html;
        bindContentActions(byId('modContentPanel'));
    }
    function contentRow(item) {
        var name = item.displayName || item.name || '?';
        return '<div class="modrow glass ' + (item.enabled ? '' : 'off') + '"><div class="modico">' + escapeHTML(name.charAt(0).toUpperCase()) + '</div>' +
            '<div style="flex:1;min-width:0"><div class="track-name">' + escapeHTML(name) + '</div><div class="track-meta">' + escapeHTML(item.type) + ' · ' + formatSize(item.size, false) + ' · ' + formatDate(item.modified) + '</div></div>' +
            contentActions(item) + '</div>';
    }
    function contentActions(item) {
        var toggle = item.canToggle ? '<button class="tgl ' + (item.enabled ? 'on' : '') + '" data-content-toggle="' + escapeHTML(item.id) + '" title="Enable or disable"></button>' : '';
        return toggle + '<button class="trash" data-content-delete="' + escapeHTML(item.id) + '" data-content-type="' + escapeHTML(item.type) + '" title="Remove">✕</button>';
    }
    function bindContentActions(root) {
        root.querySelectorAll('[data-content-toggle]').forEach(function (button) {
            button.onclick = function (event) {
                event.stopPropagation();
                var id = button.getAttribute('data-content-toggle');
                var item = findById(state.content, id);
                var result = call('setContentEnabled', [id, !item.enabled], 'error:no bridge');
                toast(ok(result) ? 'Mod state updated.' : errorText(result)); refreshModFiles();
            };
        });
        root.querySelectorAll('[data-content-delete]').forEach(function (button) {
            button.onclick = function (event) {
                event.stopPropagation();
                var id = button.getAttribute('data-content-delete'), type = button.getAttribute('data-content-type');
                confirmAction('Delete this installed file? This cannot be undone.', function () {
                    var item = findById(state.content, id);
                    var result = type === 'mods' && item ? call('uninstallMod', [item.name], 'error:no bridge')
                        : call('removeContent', [type, id], 'error:no bridge');
                    toast(ok(result) ? 'File deleted.' : errorText(result));
                    refreshModFiles();
                });
            };
        });
    }

    // ---------------------------------------------------------------
    // Modrinth and CurseForge browser and installed mod actions
    // ---------------------------------------------------------------
    function modSourceName() { return state.modSource === 'curseforge' ? 'CurseForge' : 'Modrinth'; }

    function renderModSource() {
        var source = byId('modSource');
        if (source) source.value = state.modSource;
        var input = byId('modSearch');
        if (input) {
            input.placeholder = 'Search ' + modSourceName() + ' mods…';
            input.setAttribute('aria-label', 'Search ' + modSourceName() + ' mods');
        }
        var sort = byId('modSort');
        if (sort) sort.setAttribute('aria-label', modSourceName() + ' sort order');
    }

    function openModsPage() {
        refreshProfiles();
        refreshModContext();
        refreshModFiles();
        renderModTabs();
        renderModSource();
        if (state.modTab === 'browse' && !state.modSearch.started) searchMods(0);
        updateModSearchState();
        updateModVersionsState();
        updateModOperation();
    }

    function renderModProfileOptions() {
        var select = byId('modProfile');
        if (!select) return;
        select.innerHTML = state.profiles.length ? state.profiles.map(function (profile) {
            return '<option value="' + escapeHTML(profile.id) + '">' + escapeHTML(profile.name || profile.id) +
                ' · ' + escapeHTML(profile.version || 'Unknown version') + '</option>';
        }).join('') : '<option value="">No launcher profiles</option>';
        var active = currentProfile();
        if (active) select.value = active.id;
        select.disabled = !state.profiles.length;
    }

    function resetModBrowser() {
        state.modSearch = {started: false, items: [], total: 0, offset: 0, nextOffset: 0, loading: false, error: '', query: '', sort: 'relevance', source: state.modSource};
        state.modVersions = {started: false, projectId: '', items: [], loading: false, error: '', loaded: false, source: state.modSource};
        state.selectedMod = null;
        state.selectedVersionId = '';
        byId('modVersionsPanel').classList.add('hidden');
    }

    function setModSource(source) {
        if (source !== 'modrinth' && source !== 'curseforge') return;
        if (state.modOperationRunning) {
            byId('modSource').value = state.modSource;
            toast('Wait for the current mod operation to finish.');
            return;
        }
        if (state.modSource === source) { renderModSource(); return; }
        state.modSource = source;
        resetModBrowser();
        renderModSource();
        renderModSearch();
        if (state.modTab === 'browse') searchMods(0);
    }

    function refreshModContext() {
        var previousProfileId = state.modProfile.profileId;
        var value = parseJSON(call('getModProfile', [], '{}'), {});
        var nextProfile = value && typeof value === 'object' ? value : {};
        if (previousProfileId && previousProfileId !== nextProfile.profileId) resetModBrowser();
        state.modProfile = nextProfile;
        var status = byId('modProfileStatus');
        if (!bridge || typeof bridge.getModProfile !== 'function') {
            status.textContent = 'Native Android bridge is unavailable in this browser preview.';
        } else status.textContent = state.modProfile.message || 'No profile context is available.';
        renderModProfileOptions();
        renderModInstallAvailability();
    }

    function renderModTabs() {
        document.querySelectorAll('[data-mod-tab]').forEach(function (button) {
            button.classList.toggle('sel', button.getAttribute('data-mod-tab') === state.modTab);
        });
        byId('modBrowsePanel').classList.toggle('hidden', state.modTab !== 'browse');
        byId('modInstalledPanel').classList.toggle('hidden', state.modTab !== 'installed');
        byId('modContentPanel').classList.toggle('hidden', state.modTab !== 'content');
    }

    function refreshModFiles() {
        state.content = readArray('getContent', []);
        var metadata = [], errors = [];
        [['getModrinthInstalled', 'modrinth'], ['getCurseForgeInstalled', 'curseforge']].forEach(function (entry) {
            var raw = call(entry[0], [], 'error:no bridge');
            if (typeof raw === 'string' && raw.indexOf('error:') === 0) {
                // The browser preview may only implement the original Modrinth method.
                if (entry[1] === 'curseforge' && raw === 'error:no bridge' && !bridge) return;
                errors.push(errorText(raw, entry[1] + ' metadata is unavailable.'));
                return;
            }
            var parsed = parseJSON(raw, []);
            if (!Array.isArray(parsed)) return;
            parsed.forEach(function (item) { item.source = entry[1]; metadata.push(item); });
        });
        state.modInstalledMetadata = metadata;
        state.modInstalledError = errors.join(' · ');
        renderContent();
        renderInstalledMods();
    }

    function renderInstalledMods() {
        var items = state.content.filter(function (item) { return item.type === 'mods'; });
        var metadata = {};
        state.modInstalledMetadata.forEach(function (item) { metadata[item.fileName] = item; });
        byId('modInstalledSummary').textContent = items.length + ' local mod file' + (items.length === 1 ? '' : 's') +
            (state.modInstalledError ? ' · metadata unavailable' : '');
        if (!items.length) {
            byId('modInstalledList').innerHTML = '<div class="empty-state"><b>No installed mods found</b>Add a real JAR to the active profile’s mods folder or install one from Modrinth or CurseForge.</div>';
            return;
        }
        byId('modInstalledList').innerHTML = items.map(function (item) {
            var baseName = item.name.replace(/\.disabled$/i, '');
            var info = metadata[item.name] || metadata[baseName] || null;
            var name = info && info.title ? info.title : (item.displayName || item.name);
            var details = item.name + ' · ' + formatSize(item.size, false);
            if (info && info.versionName) details += ' · ' + info.versionName;
            else if (!state.modInstalledError) details += ' · Local file / no provider metadata';
            var toggle = '<button class="tgl ' + (item.enabled ? 'on' : '') + '" data-installed-toggle="' + escapeHTML(item.id) + '" title="Enable or disable"></button>';
            var update = info && info.projectId && info.versionId && item.enabled
                ? '<button class="abtn g" data-mod-update="' + escapeHTML(item.name) + '" data-mod-update-source="' + escapeHTML(info.source || 'modrinth') + '">Update</button>' : '';
            return '<div class="modrow glass ' + (item.enabled ? '' : 'off') + '"><div class="modico">' + escapeHTML(name.charAt(0).toUpperCase()) + '</div>' +
                '<div style="flex:1;min-width:0"><div class="track-name">' + escapeHTML(name) + '</div><div class="track-meta">' + escapeHTML(details) + '</div></div>' +
                update + toggle + '<button class="trash" data-installed-delete="' + escapeHTML(item.name) + '" title="Remove">✕</button></div>';
        }).join('');
        var list = byId('modInstalledList');
        list.querySelectorAll('[data-installed-toggle]').forEach(function (button) {
            button.onclick = function () {
                var item = findById(state.content, button.getAttribute('data-installed-toggle'));
                if (!item) return;
                var result = call('setContentEnabled', [item.id, !item.enabled], 'error:no bridge');
                toast(ok(result) ? 'Mod state updated.' : errorText(result)); refreshModFiles();
            };
        });
        list.querySelectorAll('[data-installed-delete]').forEach(function (button) {
            button.onclick = function () {
                var fileName = button.getAttribute('data-installed-delete');
                confirmAction('Remove ' + fileName + ' from the active profile?', function () {
                    var result = call('uninstallMod', [fileName], 'error:no bridge');
                    toast(ok(result) ? 'Mod removed.' : errorText(result)); refreshModFiles();
                });
            };
        });
        list.querySelectorAll('[data-mod-update]').forEach(function (button) {
            button.onclick = function () {
                var source = button.getAttribute('data-mod-update-source') || 'modrinth';
                var fileName = button.getAttribute('data-mod-update');
                var result = source === 'curseforge'
                    ? call('startModUpdateForSource', [source, fileName], 'error:no bridge')
                    : call('startModUpdate', [fileName], 'error:no bridge');
                if (ok(result)) { state.modOperationRunning = true; toast('Mod update started through ' + (source === 'curseforge' ? 'CurseForge.' : 'Modrinth.')); }
                else toast(errorText(result));
                updateModOperation();
            };
        });
    }

    function remoteModIcon(mod) {
        var name = mod.title || mod.slug || mod.id || '?';
        if (mod.iconUrl && /^https:\/\//i.test(mod.iconUrl)) {
            return '<img class="mod-thumb" src="' + escapeHTML(mod.iconUrl) + '" alt="" loading="lazy">';
        }
        return '<div class="modico">' + escapeHTML(name.charAt(0).toUpperCase()) + '</div>';
    }

    function remoteModCard(mod) {
        var name = mod.title || mod.slug || mod.id || 'Untitled mod';
        var tags = (mod.loaders || []).concat(mod.categories || []).slice(0, 4).map(function (tag) {
            return '<span class="mod-tag">' + escapeHTML(tag) + '</span>';
        }).join('');
        return '<div class="mod-card glass">' + remoteModIcon(mod) + '<div class="mod-card-body">' +
            '<div class="track-name">' + escapeHTML(name) + '</div><div class="mod-card-desc">' + escapeHTML(mod.description || '') + '</div>' +
            (tags ? '<div class="mod-tags">' + tags + '</div>' : '') + '</div>' +
            '<button class="abtn pri" data-mod-open="' + escapeHTML(mod.id) + '">Versions</button></div>';
    }

    function renderModSearch() {
        var search = state.modSearch, list = byId('modrinthList'), status = byId('modSearchStatus');
        var provider = search.source === 'curseforge' ? 'CurseForge' : 'Modrinth';
        status.classList.toggle('error', !!search.error);
        if (!search.started) {
            status.textContent = 'Search ' + provider + ' with the active profile’s Minecraft version and loader.';
            list.innerHTML = '';
        } else if (search.error) {
            status.textContent = search.error;
            list.innerHTML = '<div class="empty-state"><b>' + provider + ' search unavailable</b>' + escapeHTML(search.error) + '</div>';
        } else if (search.loading && !search.items.length) {
            status.textContent = 'Searching ' + provider + '…';
            list.innerHTML = '<div class="empty-state">Loading real ' + provider + ' results…</div>';
        } else if (!search.items.length) {
            status.textContent = 'No ' + provider + ' mods matched this search and profile.';
            list.innerHTML = '<div class="empty-state"><b>No mods found</b>Try another search or profile.</div>';
        } else {
            status.textContent = search.loading ? 'Loading more ' + provider + ' results…' : provider + ' results for the active profile.';
            list.innerHTML = search.items.map(remoteModCard).join('');
            list.querySelectorAll('[data-mod-open]').forEach(function (button) {
                button.onclick = function () { openModVersions(button.getAttribute('data-mod-open')); };
            });
        }
        byId('modSummary').textContent = search.started && !search.error
            ? search.items.length + ' loaded · ' + search.total + ' total results' : '';
        byId('modMoreBtn').classList.toggle('hidden', !search.started || search.loading || search.error ||
            !search.total || search.nextOffset >= search.total);
    }

    function searchMods(offset) {
        var query = (byId('modSearch').value || '').trim(), sort = byId('modSort').value || 'relevance';
        var source = state.modSource;
        if (offset === 0) { state.modSearch.items = []; state.modSearch.total = 0; state.modSearch.nextOffset = 0; }
        state.modSearch.started = true;
        state.modSearch.source = source;
        state.modSearch.query = query;
        state.modSearch.sort = sort;
        state.modSearch.loading = true;
        state.modSearch.error = '';
        var useSourceBridge = source === 'curseforge' || (bridge && typeof bridge.startModSearchForSource === 'function');
        var result = useSourceBridge
            ? call('startModSearchForSource', [source, query, sort, Math.max(0, offset || 0)], 'error:no bridge')
            : call('startModSearch', [query, sort, Math.max(0, offset || 0)], 'error:no bridge');
        if (!ok(result)) {
            state.modSearch.loading = false;
            state.modSearch.error = errorText(result, 'Native ' + modSourceName() + ' search is unavailable.');
        }
        renderModSearch();
    }

    function updateModSearchState() {
        if (!state.modSearch.started || !byId('modsPage').classList.contains('open')) return;
        var raw = call('getModSearch', [], 'error:no bridge');
        if (typeof raw === 'string' && raw.indexOf('error:') === 0) {
            state.modSearch.loading = false;
            state.modSearch.error = errorText(raw, modSourceName() + ' search state is unavailable.');
            renderModSearch();
            return;
        }
        var data = parseJSON(raw, {});
        if (data.source && data.source !== state.modSource) return;
        if (data.loading) { state.modSearch.loading = true; renderModSearch(); return; }
        if (!state.modSearch.loading) return;
        state.modSearch.loading = false;
        if (data.error) state.modSearch.error = data.error;
        else {
            var incoming = Array.isArray(data.items) ? data.items : [];
            state.modSearch.items = (state.modSearch.nextOffset > 0 ? state.modSearch.items : []).concat(incoming);
            state.modSearch.total = Number(data.total) || 0;
            state.modSearch.offset = Number(data.offset) || 0;
            var nextOffset = Number(data.nextOffset);
            state.modSearch.nextOffset = isFinite(nextOffset) && nextOffset >= 0
                ? nextOffset : state.modSearch.offset + incoming.length;
        }
        renderModSearch();
    }

    function openModVersions(projectId) {
        var mod = findById(state.modSearch.items, projectId);
        if (!mod) return;
        var source = state.modSource;
        state.selectedMod = mod;
        state.selectedVersionId = '';
        state.modVersions = {started: true, projectId: projectId, items: [], loading: true, error: '', loaded: false, source: source};
        byId('modVersionsPanel').classList.remove('hidden');
        var useSourceBridge = source === 'curseforge' || (bridge && typeof bridge.startModVersionsForSource === 'function');
        var result = useSourceBridge
            ? call('startModVersionsForSource', [source, projectId], 'error:no bridge')
            : call('startModVersions', [projectId], 'error:no bridge');
        if (!ok(result)) {
            state.modVersions.loading = false;
            state.modVersions.loaded = true;
            state.modVersions.error = errorText(result, 'Native ' + modSourceName() + ' versions are unavailable.');
        }
        renderModVersions();
        updateModVersionsState();
    }

    function updateModVersionsState() {
        if (!state.modVersions.started || !byId('modsPage').classList.contains('open')) return;
        var raw = call('getModVersions', [], 'error:no bridge');
        if (typeof raw === 'string' && raw.indexOf('error:') === 0) {
            state.modVersions.loading = false;
            state.modVersions.loaded = true;
            state.modVersions.error = errorText(raw, modSourceName() + ' version state is unavailable.');
            renderModVersions();
            return;
        }
        var data = parseJSON(raw, {});
        if (data.source && data.source !== state.modVersions.source) return;
        if (data.loading) { state.modVersions.loading = true; renderModVersions(); return; }
        if (!state.modVersions.loading) return;
        state.modVersions.loading = false;
        state.modVersions.loaded = true;
        if (data.error) state.modVersions.error = data.error;
        else {
            state.modVersions.items = Array.isArray(data.items) ? data.items : [];
            if (!findById(state.modVersions.items, state.selectedVersionId, 'id') && state.modVersions.items.length) {
                state.selectedVersionId = state.modVersions.items[0].id;
            }
        }
        renderModVersions();
    }

    function renderModVersions() {
        if (!state.selectedMod) return;
        var versions = state.modVersions, status = byId('modVersionsStatus');
        var provider = versions.source === 'curseforge' ? 'CurseForge' : 'Modrinth';
        byId('modVersionTitle').textContent = state.selectedMod.title || state.selectedMod.slug || state.selectedMod.id;
        status.classList.toggle('error', !!versions.error);
        if (versions.loading) status.textContent = 'Loading compatible ' + provider + ' versions…';
        else if (versions.error) status.textContent = versions.error;
        else if (!versions.items.length) status.textContent = 'No compatible versions were returned for this profile.';
        else status.textContent = versions.items.length + ' compatible version' + (versions.items.length === 1 ? '' : 's') + ' from ' + provider + '.';
        var select = byId('modVersionSelect');
        select.innerHTML = versions.items.map(function (version) {
            var label = version.versionNumber || version.name || version.id;
            return '<option value="' + escapeHTML(version.id) + '">' + escapeHTML(label + ' · ' + (version.versionType || 'version')) + '</option>';
        }).join('');
        select.disabled = versions.loading || !!versions.error || !versions.items.length;
        if (state.selectedVersionId) select.value = state.selectedVersionId;
        renderModInstallAvailability();
    }

    function renderModInstallAvailability() {
        var button = byId('modInstallBtn');
        if (!button) return;
        var canInstall = !!(state.modProfile && state.modProfile.canInstall) && !state.modOperationRunning &&
            !!state.selectedVersionId && !state.modVersions.loading && !state.modVersions.error;
        button.disabled = !canInstall;
        var sourceSelect = byId('modSource');
        if (sourceSelect) sourceSelect.disabled = state.modOperationRunning;
        if (state.modProfile && state.modProfile.message && !state.modProfile.canInstall &&
                !state.modVersions.error && !state.modVersions.loading) {
            byId('modVersionsStatus').textContent = state.modProfile.message;
        }
    }

    function renderModOperation(data) {
        var element = byId('modOperationStatus');
        if (!element) return;
        data = data || {};
        var progress = Number(data.progress);
        var known = progress >= 0 && progress <= 100;
        element.className = 'mod-operation' + (data.error ? ' error' : data.succeeded ? ' success' : '');
        element.innerHTML = escapeHTML(data.message || '') + (data.error ? '<div>' + escapeHTML(data.error) + '</div>' : '') +
            (data.running ? '<div class="mod-operation-track"><div class="mod-operation-fill' +
                (known ? '' : ' indeterminate') + '"' + (known ? ' style="width:' + progress + '%"' : '') + '></div></div>' : '');
    }

    function updateModOperation() {
        var raw = call('getModOperation', [], 'error:no bridge');
        if (typeof raw === 'string' && raw.indexOf('error:') === 0) return;
        var data = parseJSON(raw, {});
        if (data.running) state.modOperationRunning = true;
        if (state.modOperationRunning && !data.running) {
            state.modOperationRunning = false;
            if (data.error) toast(data.error);
            else if (data.succeeded) {
                var operationProvider = data.source === 'curseforge' ? 'CurseForge' : 'Modrinth';
                toast((data.message || 'Mod operation finished.') + ' (' + operationProvider + ')');
                refreshModFiles();
                refreshModContext();
            }
        }
        renderModOperation(data);
        renderModInstallAvailability();
    }

    // ---------------------------------------------------------------
    // Worlds, recordings, captures, controls and skins
    // ---------------------------------------------------------------
    function renderWorlds() {
        var files = readFiles('worlds');
        var query = (byId('worldSearch').value || '').toLowerCase();
        files = files.filter(function (file) { return file.name.toLowerCase().indexOf(query) !== -1; });
        if (!state.selectedWorldId || !findById(files, state.selectedWorldId)) state.selectedWorldId = files.length ? files[0].id : null;
        byId('worldList').innerHTML = files.length ? files.map(function (file) {
            return '<div class="worldrow glass ' + (file.id === state.selectedWorldId ? 'sel' : '') + '" data-world-id="' + escapeHTML(file.id) + '">' +
                '<img class="worldthumb" src="' + imageData('worlds', file.id) + '" alt="World thumbnail">' +
                '<div style="flex:1;min-width:0"><div class="track-name">' + escapeHTML(file.name) + '</div><div class="track-meta">' + formatSize(file.size, true) + ' · ' + formatDate(file.modified) + '</div></div></div>';
        }).join('') : '<div class="empty-state"><b>No saved worlds found</b>Add a world with a level.dat file in the active profile’s saves folder.</div>';
        byId('worldList').querySelectorAll('[data-world-id]').forEach(function (row) {
            row.onclick = function () { state.selectedWorldId = row.getAttribute('data-world-id'); renderWorlds(); };
        });
        var world = findById(files, state.selectedWorldId);
        byId('worldDetail').innerHTML = world ? '<div class="seclabel">SELECTED WORLD</div><h2 style="margin-top:12px">' + escapeHTML(world.name) + '</h2>' +
            '<div class="detail-grid"><div class="drow"><span>Type</span><b>World folder</b></div><div class="drow"><span>Modified</span><b>' + escapeHTML(formatDate(world.modified)) + '</b></div></div>' +
            '<div class="page-actions"><button class="abtn pri" id="btnWorldOpen">Open world folder</button><button class="abtn g danger" id="btnWorldDelete">Delete World</button></div>' +
            '<p class="small-note">Use the native profile Play button to launch the active profile. Automatic world selection is not claimed by this dashboard.</p>' : '<div class="empty-state">Select a real world folder to see its details.</div>';
        if (byId('btnWorldOpen')) byId('btnWorldOpen').onclick = function () {
            var result = call('openLocal', ['worlds', world.id], 'error:no bridge'); toast(ok(result) ? 'Opening world folder…' : errorText(result));
        };
        if (byId('btnWorldDelete')) byId('btnWorldDelete').onclick = function () {
            confirmAction('Delete world ' + world.name + ' and all of its files?', function () {
                var result = call('deleteLocal', ['worlds', world.id], 'error:no bridge');
                toast(ok(result) ? 'World deleted.' : errorText(result)); state.selectedWorldId = null; renderWorlds();
            });
        };
    }

    function renderRecordings() {
        var files = readFiles('recordings');
        var query = (byId('recordingSearch').value || '').toLowerCase();
        files = files.filter(function (file) { return file.name.toLowerCase().indexOf(query) !== -1; });
        if (!state.selectedRecordingId || !findById(files, state.selectedRecordingId)) state.selectedRecordingId = files.length ? files[0].id : null;
        byId('recordingList').innerHTML = files.length ? files.map(function (file) {
            return '<div class="recording-row glass ' + (file.id === state.selectedRecordingId ? 'sel' : '') + '" data-recording-id="' + escapeHTML(file.id) + '">' +
                '<div class="recording-thumb" style="display:grid;place-items:center;color:var(--accent);background:var(--panel2)">▶</div>' +
                '<div style="flex:1;min-width:0"><div class="track-name">' + escapeHTML(file.name) + '</div><div class="track-meta">' + formatSize(file.size, false) + ' · ' + formatDate(file.modified) + '</div></div></div>';
        }).join('') : '<div class="empty-state"><b>No recordings found</b>Video files will appear here when present in the game folder.</div>';
        byId('recordingList').querySelectorAll('[data-recording-id]').forEach(function (row) {
            row.onclick = function () { state.selectedRecordingId = row.getAttribute('data-recording-id'); renderRecordings(); };
        });
        var recording = findById(files, state.selectedRecordingId);
        byId('recordingDetail').innerHTML = recording ? '<div class="seclabel">SELECTED RECORDING</div><h2 style="margin-top:12px">' + escapeHTML(recording.name) + '</h2>' +
            '<p class="muted">' + formatSize(recording.size, false) + '<br>' + escapeHTML(formatDate(recording.modified)) + '</p>' +
            '<div class="page-actions"><button class="abtn pri" id="btnRecordingPlay">Play with device player</button><button class="abtn g" id="btnRecordingShare">Share</button><button class="abtn g danger" id="btnRecordingDelete">Delete</button></div>' : '<div class="empty-state">Select a real recording to see its details.</div>';
        if (byId('btnRecordingPlay')) byId('btnRecordingPlay').onclick = function () {
            var result = call('openLocal', ['recordings', recording.id], 'error:no bridge'); toast(ok(result) ? 'Opening video player…' : errorText(result));
        };
        if (byId('btnRecordingShare')) byId('btnRecordingShare').onclick = function () {
            var result = call('shareLocal', ['recordings', recording.id], 'error:no bridge'); toast(ok(result) ? 'Opening share dialog…' : errorText(result));
        };
        if (byId('btnRecordingDelete')) byId('btnRecordingDelete').onclick = function () {
            confirmAction('Delete recording ' + recording.name + '?', function () {
                var result = call('deleteLocal', ['recordings', recording.id], 'error:no bridge');
                toast(ok(result) ? 'Recording deleted.' : errorText(result)); state.selectedRecordingId = null; renderRecordings();
            });
        };
    }

    function renderCaptures() {
        var files = readFiles('captures');
        byId('captureList').innerHTML = files.length ? files.map(function (file) {
            return '<div class="image-card"><img src="' + imageData('captures', file.id) + '" alt="' + escapeHTML(file.name) + '"><div class="track-name">' + escapeHTML(file.name) + '</div>' +
                '<div class="track-meta">' + formatSize(file.size, false) + '</div><div class="page-actions"><button class="abtn g" data-capture-open="' + escapeHTML(file.id) + '">View</button><button class="abtn g" data-capture-share="' + escapeHTML(file.id) + '">Share</button><button class="abtn g danger" data-capture-delete="' + escapeHTML(file.id) + '">Delete</button></div></div>';
        }).join('') : '<div class="empty-state"><b>No screenshots found</b>Captures will appear here when present in the screenshots folder.</div>';
        byId('captureList').querySelectorAll('[data-capture-open]').forEach(function (button) {
            button.onclick = function () { var result = call('openLocal', ['captures', button.getAttribute('data-capture-open')], 'error:no bridge'); toast(ok(result) ? 'Opening image…' : errorText(result)); };
        });
        byId('captureList').querySelectorAll('[data-capture-share]').forEach(function (button) {
            button.onclick = function () { var result = call('shareLocal', ['captures', button.getAttribute('data-capture-share')], 'error:no bridge'); toast(ok(result) ? 'Opening share dialog…' : errorText(result)); };
        });
        byId('captureList').querySelectorAll('[data-capture-delete]').forEach(function (button) {
            button.onclick = function () {
                confirmAction('Delete this screenshot?', function () {
                    var result = call('deleteLocal', ['captures', button.getAttribute('data-capture-delete')], 'error:no bridge');
                    toast(ok(result) ? 'Screenshot deleted.' : errorText(result)); renderCaptures();
                });
            };
        });
    }

    function renderControls() {
        var files = readFiles('controls');
        var query = (byId('controlSearch').value || '').toLowerCase();
        files = files.filter(function (file) { return ((file.title || file.name) + ' ' + (file.controlType || '')).toLowerCase().indexOf(query) !== -1; });
        if (!state.selectedControlId || !findById(files, state.selectedControlId)) state.selectedControlId = files.length ? files[0].id : null;
        byId('controlLayoutList').innerHTML = files.length ? files.map(function (file) {
            return '<div class="control-row glass ' + (file.id === state.selectedControlId ? 'sel' : '') + '" data-control-id="' + escapeHTML(file.id) + '">' +
                '<div class="control-type-icon">' + escapeHTML((file.controlType || 'J').charAt(0)) + '</div><div style="flex:1;min-width:0"><div class="track-name">' + escapeHTML(file.title || file.name) + '</div>' +
                '<div class="track-meta">' + escapeHTML(file.controlType || 'Custom') + ' · ' + (file.mappingCount || 0) + ' mappings</div></div></div>';
        }).join('') : '<div class="empty-state"><b>No control layouts found</b>Import a real JSON layout with the native importer.</div>';
        byId('controlLayoutList').querySelectorAll('[data-control-id]').forEach(function (row) {
            row.onclick = function () { state.selectedControlId = row.getAttribute('data-control-id'); renderControls(); };
        });
        var control = findById(files, state.selectedControlId);
        byId('controlDetail').innerHTML = control ? '<div class="seclabel">SELECTED LAYOUT</div><h2 style="margin-top:12px">' + escapeHTML(control.title || control.name) + '</h2>' +
            '<p class="muted">' + escapeHTML(control.controlType || 'Custom') + ' · ' + (control.mappingCount || 0) + ' mappings</p><div class="page-actions">' +
            '<button class="abtn pri" data-native="controls">Open native editor</button><button class="abtn g" id="btnControlShare">Share JSON</button><button class="abtn g danger" id="btnControlDelete">Delete</button></div>' : '<div class="empty-state">Select a real control layout.</div>';
        if (byId('btnControlShare')) byId('btnControlShare').onclick = function () {
            var result = call('shareLocal', ['controls', control.id], 'error:no bridge'); toast(ok(result) ? 'Opening share dialog…' : errorText(result));
        };
        if (byId('btnControlDelete')) byId('btnControlDelete').onclick = function () {
            confirmAction('Delete control layout ' + (control.title || control.name) + '?', function () {
                var result = call('deleteLocal', ['controls', control.id], 'error:no bridge');
                toast(ok(result) ? 'Control layout deleted.' : errorText(result)); state.selectedControlId = null; renderControls();
            });
        };
    }

    function setLocalSkinPreview(source, statusText, isError) {
        var image = byId('localSkinPreview'), empty = byId('localSkinEmpty'), status = byId('localSkinStatus');
        if (source && source !== EMPTY_IMAGE) {
            image.src = source;
            image.classList.remove('hidden');
            empty.classList.add('hidden');
        } else {
            image.classList.add('hidden');
            empty.classList.remove('hidden');
        }
        status.textContent = statusText;
        status.classList.toggle('error', isError === true);
    }
    function renderLocalLogin() {
        var files = readFiles('skins').filter(function (file) { return /\.png$/i.test(file.name || ''); });
        var selected = findById(files, state.localSkinFileId, 'id') || (files.length ? files[0] : null);
        if (selected) {
            state.localSkinFileId = selected.id;
            var data = imageData('skins', selected.id);
            setLocalSkinPreview(data, selected.name + (data !== EMPTY_IMAGE ? ' · saved skin' : ' · preview unavailable'), data === EMPTY_IMAGE);
        } else {
            state.localSkinFileId = null;
            setLocalSkinPreview('', 'Import a real PNG skin to see it here.', false);
        }
        var count = state.accounts.length;
        byId('localSavedStatus').textContent = count
            ? count + ' saved account' + (count === 1 ? '' : 's') : 'No saved accounts';
    }
    function submitLocalLogin() {
        var input = byId('localUsername'), status = byId('localLoginStatus');
        var username = input.value.trim();
        if (!/^[a-zA-Z0-9_]{3,16}$/.test(username)) {
            status.textContent = 'Use 3–16 letters, numbers or underscores.';
            status.classList.add('error');
            input.focus();
            return;
        }
        status.classList.remove('error');
        status.textContent = 'Creating local account through the native launcher…';
        var result = call('localLogin', [username, state.localSkinFileId || ''], 'error:native unavailable');
        if (ok(result)) {
            refreshAccounts();
            status.textContent = 'Local account created successfully.';
            status.classList.remove('error');
            input.value = '';
            byId('localSavedStatus').textContent = state.accounts.length + ' saved account' + (state.accounts.length === 1 ? '' : 's');
            toast('Local account created through the native launcher.');
        }
        else {
            status.textContent = errorText(result, 'Native local login is unavailable.');
            status.classList.add('error');
            toast(errorText(result, 'Native local login is unavailable.'));
        }
    }
    function importLocalSkin(file) {
        if (!file) return;
        var input = byId('localSkinInput');
        if (file.size <= 0 || file.size > 4 * 1024 * 1024 || (file.type && file.type !== 'image/png') || !/\.png$/i.test(file.name)) {
            setLocalSkinPreview('', 'Choose a valid PNG image smaller than 4 MB.', true);
            input.value = '';
            return;
        }
        var reader = new FileReader();
        reader.onload = function () {
            var dataUrl = String(reader.result || ''), comma = dataUrl.indexOf(',');
            if (comma < 0) {
                setLocalSkinPreview('', 'Could not read that PNG image.', true);
                return;
            }
            setLocalSkinPreview(dataUrl, file.name + ' · importing…', false);
            var result = call('importSkin', [file.name, dataUrl.substring(comma + 1)], 'error:native unavailable');
            if (ok(result)) {
                var files = readFiles('skins');
                var saved = files.filter(function (item) { return item.name === file.name; })[0];
                if (saved) {
                    state.localSkinFileId = saved.id;
                    renderLocalLogin();
                } else setLocalSkinPreview(dataUrl, file.name + ' · imported skin', false);
                toast('Skin imported to the launcher skin folder.');
            } else {
                var message = errorText(result, 'Native skin import is unavailable.');
                setLocalSkinPreview(dataUrl, file.name + ' · preview only: ' + message, true);
                toast(message);
            }
            input.value = '';
        };
        reader.onerror = function () {
            setLocalSkinPreview('', 'Could not read that PNG image.', true);
            input.value = '';
        };
        reader.readAsDataURL(file);
    }

    function renderWardrobe() {
        var account = selectedAccount();
        var image = byId('skinPreview'), status = byId('skinStatus');
        if (account) {
            var src = accountSkin(account);
            if (src !== EMPTY_IMAGE) { image.src = src; image.classList.remove('hidden'); status.textContent = account.name + ' · real cached/profile skin'; }
            else { image.classList.add('hidden'); status.textContent = 'No cached account skin is available.'; }
        } else { image.classList.add('hidden'); status.textContent = 'Select an account to see its real skin.'; }
        var files = readFiles('skins');
        byId('skinList').innerHTML = files.length ? files.map(function (file) {
            return '<div class="image-card"><img src="' + imageData('skins', file.id) + '" alt="' + escapeHTML(file.name) + '"><div class="track-name">' + escapeHTML(file.name) + '</div><div class="page-actions"><button class="abtn g" data-skin-open="' + escapeHTML(file.id) + '">View</button><button class="abtn g" data-skin-share="' + escapeHTML(file.id) + '">Share</button></div></div>';
        }).join('') : '<div class="empty-state"><b>No local skin PNGs found</b>Add PNG files to the launcher skin folder to see them here.</div>';
        byId('skinList').querySelectorAll('[data-skin-open]').forEach(function (button) {
            button.onclick = function () { var result = call('openLocal', ['skins', button.getAttribute('data-skin-open')], 'error:no bridge'); toast(ok(result) ? 'Opening image…' : errorText(result)); };
        });
        byId('skinList').querySelectorAll('[data-skin-share]').forEach(function (button) {
            button.onclick = function () { var result = call('shareLocal', ['skins', button.getAttribute('data-skin-share')], 'error:no bridge'); toast(ok(result) ? 'Opening share dialog…' : errorText(result)); };
        });
    }

    // ---------------------------------------------------------------
    // Music player
    // ---------------------------------------------------------------
    function renderMusic() {
        var files = readFiles('music');
        var tracks = files.filter(function (file) { return state.musicFilter !== 'fav' || state.musicFavorites[file.id]; });
        byId('trackList').innerHTML = tracks.length ? tracks.map(function (file) {
            var playing = state.musicState && state.musicState.id === file.id && state.musicState.playing;
            return '<div class="trackrow glass ' + (playing ? 'playing' : '') + '" data-track-id="' + escapeHTML(file.id) + '"><div class="modico">♪</div>' +
                '<div style="flex:1;min-width:0"><div class="track-name">' + escapeHTML(file.name) + '</div><div class="track-meta">' + formatSize(file.size, false) + ' · ' + formatDate(file.modified) + '</div></div>' +
                '<button class="favbtn ' + (state.musicFavorites[file.id] ? 'fav' : '') + '" data-track-fav="' + escapeHTML(file.id) + '">' + (state.musicFavorites[file.id] ? '♥' : '♡') + '</button></div>';
        }).join('') : '<div class="empty-state"><b>No audio files found</b>Add MP3, OGG, WAV, M4A or FLAC files to the game music folder or device Music folder.</div>';
        byId('trackList').querySelectorAll('[data-track-id]').forEach(function (row) {
            row.onclick = function (event) {
                if (event.target.closest('[data-track-fav]')) return;
                playTrack(row.getAttribute('data-track-id'));
            };
        });
        byId('trackList').querySelectorAll('[data-track-fav]').forEach(function (button) {
            button.onclick = function (event) {
                event.stopPropagation(); var id = button.getAttribute('data-track-fav');
                state.musicFavorites[id] = !state.musicFavorites[id]; renderMusic();
            };
        });
        updateMusicState();
    }
    function playTrack(id) {
        var result = call('playMusic', [id], 'error:no bridge');
        if (!ok(result)) { toast(errorText(result)); return; }
        state.musicState = parseJSON(call('getMusicState', [], '{}'), {});
        toast('Audio start requested through Android MediaPlayer…'); updateMusicState();
    }
    function updateMusicState() {
        var previous = state.musicState || {};
        state.musicState = parseJSON(call('getMusicState', [], '{}'), {});
        var music = state.musicState || {};
        if (music.completed && !previous.completed && state.repeat && music.id) {
            changeTrack(1);
            return;
        }
        byId('npTitle').textContent = music.name || 'No track selected';
        byId('npArtist').textContent = music.id ? 'Android MediaPlayer · device file' : 'Choose a real audio file below';
        byId('npCur').textContent = formatTime(music.current);
        byId('npDur').textContent = formatTime(music.duration);
        var percent = music.duration ? Math.min(100, (music.current || 0) / music.duration * 100) : 0;
        byId('progFill').style.width = percent + '%';
        byId('btnPlay').textContent = music.playing ? '❚❚' : '▶';
        byId('stage').classList.toggle('is-playing', !!music.playing);
        byId('vol').value = music.volume == null ? 70 : music.volume;
        byId('volVal').textContent = (music.volume == null ? 70 : music.volume) + '%';
        if (byId('musicPage').classList.contains('open')) {
            document.querySelectorAll('#trackList [data-track-id]').forEach(function (row) {
                row.classList.toggle('playing', row.getAttribute('data-track-id') === music.id && music.playing);
            });
        }
    }

    // ---------------------------------------------------------------
    // Downloads and launch status
    // ---------------------------------------------------------------
    function readDownloads() {
        state.downloads = readArray('getDownloads', []);
        return state.downloads;
    }
    function progressOf(download) {
        if (!download || download.progress === null || typeof download.progress === 'undefined' || download.progress === '') return null;
        var value = Number(download.progress);
        return isFinite(value) && value >= 0 && value <= 100 ? value : null;
    }
    function taskMessage(download) {
        return String(download && (download.message || download.id) || 'Native launcher task');
    }
    function taskTitle(download) {
        var id = String(download && download.id || '').toLowerCase();
        if (id.indexOf('download') !== -1) return 'DOWNLOADING GAME';
        if (id.indexOf('extract') !== -1 || id.indexOf('unpack') !== -1 || id.indexOf('install') !== -1) return 'PREPARING GAME';
        if (id.indexOf('verif') !== -1 || id.indexOf('check') !== -1) return 'VERIFYING FILES';
        return 'LAUNCH TASK ACTIVE';
    }
    function renderTaskList(downloads, emptyMessage) {
        var list = byId('ltaskList');
        if (!list) return;
        if (!downloads.length) {
            list.innerHTML = '<div class="task-empty">' + escapeHTML(emptyMessage) + '</div>';
            return;
        }
        list.innerHTML = downloads.map(function (item) {
            var download = item || {}, progress = progressOf(download), known = progress !== null;
            var message = taskMessage(download), id = String(download.id || 'Native task');
            return '<div class="task-row"><span class="task-row-icon" aria-hidden="true">↓</span>' +
                '<div class="task-row-title">' + escapeHTML(message) + '</div><div class="task-row-value">' + (known ? Math.round(progress) + '%' : 'Working') + '</div>' +
                '<div class="task-row-sub">' + escapeHTML(id) + '</div>' +
                '<div class="task-row-bar"><div style="width:' + (known ? progress : 35) + '%" ' + (known ? '' : 'class="progress-indeterminate"') + '></div></div></div>';
        }).join('');
    }
    function updatePlayState(downloads) {
        var active = downloads.length > 0;
        var starting = state.launchRequested && !active && !state.launchFinished;
        var label = byId('playLabel');
        if (label) label.textContent = active ? 'TASK RUNNING' : starting ? 'STARTING…' : 'PLAY GAME';
        var button = byId('playbtn');
        button.classList.toggle('task-running', active || starting);
        button.setAttribute('aria-busy', active || starting ? 'true' : 'false');
    }
    function setLaunchPanelVisibility(open) {
        state.launchPanelOpen = open;
        byId('launch').classList.toggle('open', open);
        byId('launch').setAttribute('aria-hidden', open ? 'false' : 'true');
        byId('taskScrim').classList.toggle('open', open);
    }
    function renderDownloads() {
        var downloads = readDownloads();
        byId('downloadCount').textContent = downloads.length;
        byId('downloadCount').classList.toggle('hidden', downloads.length === 0);
        byId('notificationDot').classList.toggle('hidden', downloads.length === 0);
        byId('downloadsCardSub').textContent = downloads.length ? downloads.length + ' active task' + (downloads.length === 1 ? '' : 's') : 'No active tasks';
        byId('downloadList').innerHTML = downloads.length ? downloads.map(function (download) {
            var progress = progressOf(download), known = progress !== null;
            return '<div class="download-row"><div class="download-head"><span>' + escapeHTML(download.id) + '</span><span>' + (known ? Math.round(progress) + '%' : 'Working') + '</span></div>' +
                '<div class="download-bar"><div style="width:' + (known ? progress : 35) + '%" ' + (known ? '' : 'class="progress-indeterminate"') + '></div></div>' +
                '<div class="download-meta">' + escapeHTML(download.message || download.id) + '</div></div>';
        }).join('') : '<div class="empty-state"><b>No active downloads</b>Install or update content from the native launcher to see real progress here.</div>';
        byId('notificationList').innerHTML = downloads.length ? downloads.map(function (download) {
            var progress = progressOf(download);
            return '<div class="nitem">⬇️<div>' + escapeHTML(download.message || download.id) + '<small>Active launcher task · ' + (progress !== null ? Math.round(progress) + '%' : 'working') + '</small></div></div>';
        }).join('') : '<div class="empty-state">No active dashboard events.</div>';
        updatePlayState(downloads);
        if (state.launchPanelOpen && state.launchRequested) updateLaunchStatus(downloads);
    }
    function showLaunchPanel() {
        state.launchRequested = true;
        state.launchSawTasks = false;
        state.launchFinished = false;
        state.launchError = '';
        setLaunchPanelVisibility(true);
        byId('ltitle').textContent = 'LAUNCH REQUESTED';
        byId('ltaskEyebrow').textContent = 'LAUNCH TASK';
        byId('lstage').textContent = 'Waiting for the native launcher to report a task…';
        byId('lpct').textContent = '—';
        byId('ltaskCount').textContent = 'Waiting for native task';
        byId('lspeed').textContent = 'Real ProgressKeeper data';
        byId('lnote').textContent = 'No percentage is shown until the native launcher reports progress.';
        byId('lfill').classList.add('progress-indeterminate');
        byId('lfill').style.width = '35%';
        byId('lbar').removeAttribute('aria-valuenow');
        byId('lagain').disabled = true;
        renderTaskList([], 'Waiting for native task details…');
        renderDownloads();
    }
    function showLaunchError(message) {
        state.launchRequested = false;
        state.launchSawTasks = false;
        state.launchFinished = false;
        state.launchError = message || 'Native launcher could not start the task.';
        setLaunchPanelVisibility(true);
        byId('ltitle').textContent = 'LAUNCH ERROR';
        byId('ltaskEyebrow').textContent = 'NATIVE LAUNCHER';
        byId('lstage').textContent = state.launchError;
        byId('lpct').textContent = '—';
        byId('ltaskCount').textContent = 'No task started';
        byId('lspeed').textContent = 'Request was not accepted';
        byId('lnote').textContent = 'No progress was invented. Close this panel or try Launch again.';
        byId('lfill').classList.add('progress-indeterminate');
        byId('lfill').style.width = '35%';
        byId('lbar').removeAttribute('aria-valuenow');
        byId('lagain').disabled = false;
        renderTaskList([], 'No native task was started.');
        updatePlayState(readDownloads());
    }
    function hideLaunchPanel() {
        setLaunchPanelVisibility(false);
        state.launchRequested = false;
        state.launchSawTasks = false;
        state.launchFinished = false;
        state.launchError = '';
        updatePlayState(readDownloads());
    }
    function updateLaunchStatus(downloads) {
        if (!state.launchPanelOpen || state.launchError) return;
        if (downloads.length) {
            state.launchSawTasks = true;
            state.launchFinished = false;
            var download = downloads[0] || {}, progress = progressOf(download), known = progress !== null;
            byId('ltitle').textContent = taskTitle(download);
            byId('ltaskEyebrow').textContent = 'NATIVE TASK ACTIVE';
            byId('lstage').textContent = taskMessage(download);
            byId('lpct').textContent = known ? Math.round(progress) + '%' : '—';
            byId('ltaskCount').textContent = downloads.length + ' active task' + (downloads.length === 1 ? '' : 's');
            byId('lspeed').textContent = downloads.length > 1 ? 'Showing first of ' + downloads.length + ' tasks' : 'Live native progress';
            byId('lnote').textContent = known ? 'Progress is reported by the native launcher.' : 'The native task is working; its percentage is not available yet.';
            byId('lfill').classList.toggle('progress-indeterminate', !known);
            byId('lfill').style.width = known ? progress + '%' : '35%';
            if (known) byId('lbar').setAttribute('aria-valuenow', String(Math.round(progress)));
            else byId('lbar').removeAttribute('aria-valuenow');
            byId('lagain').disabled = true;
        } else if (state.launchSawTasks) {
            state.launchFinished = true;
            state.launchRequested = false;
            byId('ltitle').textContent = 'NATIVE TASK CLOSED';
            byId('ltaskEyebrow').textContent = 'LAUNCH TASK';
            byId('lstage').textContent = 'No active native tasks remain. Check the launcher or game for the result.';
            byId('lpct').textContent = '—';
            byId('ltaskCount').textContent = 'No active tasks';
            byId('lspeed').textContent = 'Native task finished';
            byId('lnote').textContent = 'This does not confirm whether Minecraft launched successfully.';
            byId('lfill').classList.add('progress-indeterminate');
            byId('lfill').style.width = '35%';
            byId('lbar').removeAttribute('aria-valuenow');
            byId('lagain').disabled = false;
        } else {
            byId('ltitle').textContent = 'LAUNCH REQUESTED';
            byId('ltaskEyebrow').textContent = 'LAUNCH TASK';
            byId('lstage').textContent = 'Waiting for the native launcher to report a task…';
            byId('lpct').textContent = '—';
            byId('ltaskCount').textContent = 'Waiting for native task';
            byId('lspeed').textContent = 'Real ProgressKeeper data';
            byId('lnote').textContent = 'No percentage is shown until the native launcher reports progress.';
            byId('lfill').classList.add('progress-indeterminate');
            byId('lfill').style.width = '35%';
            byId('lbar').removeAttribute('aria-valuenow');
            byId('lagain').disabled = true;
        }
        renderTaskList(downloads, state.launchSawTasks ? 'No active native tasks.' : 'Waiting for native task details…');
        updatePlayState(downloads);
    }
    function requestLaunch() {
        if (!bridge) { showLaunchError('Native Android bridge is unavailable in this browser preview.'); return; }
        var result = call('launch', [], 'error:no bridge');
        if (ok(result)) showLaunchPanel();
        else showLaunchError(errorText(result));
    }

    // ---------------------------------------------------------------
    // Real settings
    // ---------------------------------------------------------------
    function readSettings() {
        var parsed = parseJSON(call('getSettings', [], '{}'), null);
        if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) {
            state.settings = Object.assign(state.settings, parsed);
        }
        return state.settings;
    }
    function readRendererOptions() {
        var raw = call('getRendererOptions', [], '[]');
        var parsed = parseJSON(raw, []);
        state.rendererOptions = Array.isArray(parsed) ? parsed : [];
        return state.rendererOptions;
    }
    function readRuntimeOptions() {
        var raw = call('getRuntimeOptions', [], '');
        var parsed = parseJSON(raw, null);
        if (parsed && typeof parsed === 'object' && Array.isArray(parsed.versions)) {
            state.runtimeOptions = parsed;
        } else {
            state.runtimeOptions = {versions: [], runtimes: [], selected: '', importAvailable: false,
                error: typeof raw === 'string' && raw.indexOf('error:') === 0 ? raw.substring(6) : 'Runtime data is unavailable'};
        }
        return state.runtimeOptions;
    }
    function renderSettings() {
        readSettings();
        var categories = [
            ['general', 'General'], ['appearance', 'Appearance'], ['game', 'Game'],
            ['video', 'Renderer / Video'], ['java', 'Java Runtime'], ['controls', 'Controls'],
            ['misc', 'Misc'], ['discord', 'Discord'], ['experimental', 'Experimental'], ['about', 'About']
        ];
        var icons = {general: '⚙', appearance: '◐', game: '◇', video: '▣', java: 'J',
            controls: '⌁', misc: '…', discord: 'D', experimental: '∑', about: 'i'};
        if (!categories.some(function (category) { return category[0] === state.settingsCategory; })) {
            state.settingsCategory = 'general';
        }
        var category = state.settingsCategory;
        if (category === 'video') readRendererOptions();
        if (category === 'java') readRuntimeOptions();
        byId('settingsNav').innerHTML = categories.map(function (item) {
            return '<button class="settings-nav-button ' + (category === item[0] ? 'sel' : '') + '" data-settings-category="' + item[0] + '"><span class="settings-nav-icon">' + icons[item[0]] + '</span><span>' + escapeHTML(item[1]) + '</span></button>';
        }).join('');
        byId('settingsNav').querySelectorAll('[data-settings-category]').forEach(function (button) {
            button.onclick = function () {
                state.settingsCategory = button.getAttribute('data-settings-category');
                renderSettings();
            };
        });
        var previewNotice = !bridge ? '<div class="settings-note">Browser preview: native Android data and saving require the launcher bridge.</div>' : '';
        byId('settingsContent').innerHTML = previewNotice + renderSettingsCategory(category);
        bindSettingsEvents();
    }
    function renderSettingsCategory(category) {
        if (category === 'general') {
            return settingToggle('forceEnglish', 'Force English', 'Use English in the native launcher and game UI', state.settings.forceEnglish) +
                settingToggle('lowEnd', 'Dashboard low-end mode', 'Disable dashboard particles and animations only', state.settings.lowEnd) +
                '<div class="setting-row"><div><div class="setting-title">Notification permission</div><div class="setting-desc">' + (state.settings.notificationsEnabled ? 'Android notification permission is granted.' : 'Allow launcher download and launch notifications.') + '</div></div><button class="abtn g" data-native="notifications" ' + (state.settings.notificationsEnabled ? 'disabled' : '') + '>' + (state.settings.notificationsEnabled ? 'Granted' : 'Allow notifications') + '</button></div>' +
                '<div class="settings-note">These controls write real launcher/dashboard preferences. Android may still require you to confirm the system permission dialog.</div>';
        }
        if (category === 'appearance') {
            return '<div class="seclabel">DASHBOARD THEME</div><div class="setting-choice">' + themes.map(function (theme) {
                return '<button class="abtn g settings-choice ' + (state.settings.theme === theme[0] ? 'on' : '') + '" data-setting-theme="' + theme[0] + '">' + escapeHTML(theme[1]) + '</button>';
            }).join('') + '</div><div class="seclabel settings-section-label">WALLPAPER</div><div class="setting-choice">' + wallpapers.map(function (wallpaper) {
                return '<button class="abtn g settings-choice ' + (state.settings.wallpaper === wallpaper[0] ? 'on' : '') + '" data-setting-wallpaper="' + wallpaper[0] + '">' + escapeHTML(wallpaper[1]) + '</button>';
            }).join('') + '</div>' + settingToggle('lowEnd', 'Low-end mode', 'Disable dashboard particles and animations', state.settings.lowEnd);
        }
        if (category === 'game') {
            return '<div class="setting-row"><div><div class="setting-title">Active profile version</div><div class="setting-desc">' + escapeHTML(state.settings.currentVersion || 'No version selected') + '</div></div><button class="abtn g" data-native="newProfile">Manage Profiles</button></div>' +
                '<div class="setting-row"><div><div class="setting-title">Profile and game files</div><div class="setting-desc">Launch and mod management use the selected real launcher profile and its device folders.</div></div><button class="abtn g" data-native="home">Native launcher</button></div>' +
                '<div class="settings-note">No profile, world, or game data is generated by these settings.</div>';
        }
        if (category === 'video') return renderVideoSettings();
        if (category === 'java') return renderJavaSettings();
        if (category === 'controls') return renderControlsSettings();
        if (category === 'misc') return renderMiscSettings();
        if (category === 'discord') return renderDiscordSettings();
        if (category === 'experimental') {
            return settingToggle('dumpShaders', 'Dump shaders', 'Write shader diagnostics when the renderer requests them', state.settings.dumpShaders) +
                settingToggle('bigCoreAffinity', 'Force big-core affinity', 'Experimental CPU affinity behavior; may not help every device', state.settings.bigCoreAffinity) +
                '<div class="settings-note">Experimental options are real launcher preferences. Disable them if the game becomes unstable.</div>';
        }
        return '<div class="drow"><span>Product</span><b>RW LAUNCHER Android Dashboard</b></div><div class="drow settings-spaced"><span>Data source</span><b>Device + existing launcher services</b></div><div class="drow settings-spaced"><span>Active version</span><b>' + escapeHTML(state.settings.currentVersion || 'No version selected') + '</b></div><div class="settings-note">Backend-only social, rewards and AI features remain unavailable until their real service configuration is supplied.</div><div class="page-actions"><button class="abtn g" data-native="settings">Open native advanced settings</button></div>';
    }
    function renderVideoSettings() {
        var current = state.settings.renderer || '';
        var compatible = state.rendererOptions.some(function (option) { return option.id === current; });
        var html = settingSelect('renderer', 'Renderer', 'Only renderers compatible with this device are offered', current, state.rendererOptions) +
            settingRange('resolution', 'Render resolution', 'Scale the game rendering resolution', state.settings.resolution, 25, 100, 5, '%') +
            settingToggle('ignoreNotch', 'Ignore notch', 'Ignore display cutout in supported Android versions', state.settings.ignoreNotch) +
            settingToggle('sustainedPerformance', 'Sustained performance', 'Request sustained performance mode on supported devices', state.settings.sustainedPerformance) +
            settingToggle('alternateSurface', 'Alternate surface', 'Use the alternate Android surface implementation', state.settings.alternateSurface) +
            settingToggle('forceVsync', 'Force V-Sync', 'Force V-Sync when the alternate surface is used', state.settings.forceVsync) +
            settingToggle('vsyncInZink', 'V-Sync with Zink', 'Allow internal V-Sync APIs for the Zink renderer', state.settings.vsyncInZink);
        if (!state.rendererOptions.length) html += '<div class="settings-note">Compatible renderer information is unavailable. Open native advanced settings for device diagnostics.</div>';
        else if (!compatible && current) html += '<div class="settings-note">The saved renderer is not in the current compatible list. Choose a listed renderer before launching.</div>';
        return html;
    }
    function renderJavaSettings() {
        var maxRam = Number(state.settings.maxRam) || 8192;
        var selectedRuntime = state.settings.runtime || '';
        var html = '<div class="setting-row"><div><div class="setting-title">Current default runtime</div><div class="setting-desc">' + escapeHTML(selectedRuntime || 'Native automatic selection') + '</div></div></div>' +
            '<div class="settings-note">A valid profile-specific runtime in Manage Profiles takes precedence over this global default.</div>' +
            settingRange('ram', 'RAM allocation', 'Memory assigned to the Minecraft JVM', state.settings.ram, 296, maxRam, 8, ' MB') +
            settingText('javaArgs', 'Custom JVM arguments', 'Arguments passed to the Java virtual machine', state.settings.javaArgs, 'Native Java arguments', 'Save JVM arguments', 'javaArgsInput', 'saveJavaArgs') +
            settingToggle('javaSandbox', 'Java sandbox', 'Use the launcher Java security sandbox', state.settings.javaSandbox) +
            '<div class="seclabel settings-section-label">JAVA 17 / 21 / 25 · INSTALLED RUNTIMES</div>' +
            '<div class="settings-note">Select an installed archive or import a real .tar.xz runtime. Missing runtimes are never marked as installed. The release metadata in the archive determines its actual version and architecture. Java 21/25 compatibility depends on the device, game and modloader.</div>';
        var versions = state.runtimeOptions.versions;
        var runtimeDataUnavailable = state.runtimeOptions.error || !versions.length;
        if (runtimeDataUnavailable) {
            versions = [17, 21, 25].map(function (major) {
                return {major: major, runtimes: [], installed: 0, incompatible: 0, unavailable: true};
            });
        }
        if (state.runtimeOptions.error) html += '<div class="settings-note settings-error">' + escapeHTML(state.runtimeOptions.error) + '</div>';
        if (typeof bridge !== 'undefined' && !bridge) html += '<div class="settings-note">Native Android bridge is required to read or import runtimes.</div>';
        html += '<div class="runtime-grid">' + versions.map(renderRuntimeVersion).join('') + '</div>';
        if (!runtimeDataUnavailable) {
            if (state.runtimeOptions.invalid) html += '<div class="settings-note">' + state.runtimeOptions.invalid + ' installed runtime entr' + (state.runtimeOptions.invalid === 1 ? 'y has' : 'ies have') + ' incomplete metadata and cannot be selected.</div>';
            if (selectedRuntime && !(state.runtimeOptions.runtimes || []).some(function (runtime) { return runtime.name === selectedRuntime; })) {
                html += '<div class="settings-note">The saved default runtime is not in the readable installed list. Select a listed runtime before launching.</div>';
            }
        }
        if (state.runtimeImportPending) html += '<div class="settings-note">Runtime import or list refresh is pending. The installed list updates only from real device data; no success is assumed.</div>';
        html += '<div class="page-actions"><button class="abtn g" data-native="settings">Native advanced settings</button></div>';
        return html;
    }
    function renderRuntimeVersion(version) {
        var major = Number(version.major) || 0;
        var runtimes = Array.isArray(version.runtimes) ? version.runtimes : [];
        var installed = Number(version.installed) || 0;
        var incompatible = Number(version.incompatible) || 0;
        var html = '<div class="runtime-card"><div class="runtime-card-head"><b>Java ' + major + '</b><span>' + (version.unavailable ? 'Status unknown' : installed + ' compatible') + '</span></div>';
        if (incompatible) html += '<div class="runtime-card-note">' + incompatible + ' installed with incompatible architecture</div>';
        if (!runtimes.length) html += '<div class="runtime-empty">' + (version.unavailable ? 'Runtime data unavailable' : 'Not installed') + '</div>';
        runtimes.forEach(function (runtime) {
            var selectable = runtime.compatible === true;
            var selected = runtime.selected === true;
            var label = selected ? 'Selected' : selectable ? 'Select' : 'Wrong architecture';
            html += '<div class="runtime-item"><div><b>' + escapeHTML(runtime.name) + '</b><div class="runtime-meta">' + escapeHTML(runtime.version || 'Version unknown') + ' · ' + escapeHTML(runtime.arch || 'unknown arch') + '</div></div><button class="abtn g" data-select-runtime="' + escapeHTML(runtime.name) + '" ' + (!selectable || selected ? 'disabled' : '') + '>' + label + '</button></div>';
        });
        var importDisabled = typeof bridge === 'undefined' || !bridge || state.runtimeOptions.importAvailable === false ? 'disabled' : '';
        html += '<div class="page-actions"><button class="abtn g" data-import-runtime data-runtime-major="' + major + '" ' + importDisabled + '>Import Java ' + major + ' .tar.xz</button></div></div>';
        return html;
    }
    function renderControlsSettings() {
        var gyroAvailable = state.settings.gyroAvailable === true;
        var gyroEnabled = state.settings.enableGyro === true;
        var html = '<div class="page-actions"><button class="abtn pri" data-native="controls">Custom Controls Editor</button><button class="abtn g" data-native="importControls">Import Control JSON</button><button class="abtn g" data-native="gamepadMapper">Remap controller</button><button class="abtn g" data-native="wipeController">Reset controller mappings</button></div>' +
            settingToggle('disableGestures', 'Disable gestures', 'Disable touch gestures in the game', state.settings.disableGestures) +
            settingToggle('disableDoubleTap', 'Disable double-tap swap', 'Disable double-tap hand swapping', state.settings.disableDoubleTap) +
            settingRange('longPress', 'Long-press delay', 'Touch gesture trigger delay', state.settings.longPress, 100, 1000, 10, ' ms', state.settings.disableGestures === true) +
            settingRange('buttonScale', 'Button scale', 'Virtual button size', state.settings.buttonScale, 80, 250, 5, '%') +
            settingToggle('buttonAllCaps', 'Button labels in capitals', 'Use capital letters on virtual buttons', state.settings.buttonAllCaps) +
            settingRange('mouseScale', 'Mouse scale', 'Virtual mouse cursor size', state.settings.mouseScale, 25, 300, 5, '%') +
            settingRange('mouseSpeed', 'Mouse speed', 'Virtual mouse movement speed', state.settings.mouseSpeed, 25, 300, 5, '%') +
            settingToggle('mouseStart', 'Start with mouse enabled', 'Enable the virtual mouse when the game starts', state.settings.mouseStart) +
            settingRange('gamepadDeadzone', 'Gamepad deadzone', 'Controller stick deadzone', state.settings.gamepadDeadzone, 50, 200, 5, '%');
        html += settingToggle('enableGyro', 'Enable gyroscope', 'Use the device gyroscope for camera control', gyroEnabled, !gyroAvailable && !gyroEnabled) +
            settingRange('gyroSensitivity', 'Gyro sensitivity', 'Gyroscope camera sensitivity', state.settings.gyroSensitivity, 25, 300, 5, '%', !gyroEnabled || !gyroAvailable) +
            settingRange('gyroSampleRate', 'Gyro sample rate', 'Gyroscope sampling interval', state.settings.gyroSampleRate, 5, 50, 1, ' ms', !gyroEnabled || !gyroAvailable) +
            settingToggle('gyroSmoothing', 'Gyro smoothing', 'Smooth gyroscope input', state.settings.gyroSmoothing, !gyroEnabled || !gyroAvailable) +
            settingToggle('gyroInvertX', 'Invert gyro X axis', 'Reverse horizontal gyroscope input', state.settings.gyroInvertX, !gyroEnabled || !gyroAvailable) +
            settingToggle('gyroInvertY', 'Invert gyro Y axis', 'Reverse vertical gyroscope input', state.settings.gyroInvertY, !gyroEnabled || !gyroAvailable);
        if (!gyroAvailable) html += '<div class="settings-note">No gyroscope was detected on this device. Gyroscope controls are shown but unavailable.</div>';
        return html;
    }
    function renderMiscSettings() {
        var driverAvailable = state.settings.systemDriverAvailable === true;
        return settingToggle('checkLibraries', 'Check library hashes', 'Verify downloaded library integrity', state.settings.checkLibraries) +
            settingToggle('arcCapes', 'Arc capes', 'Enable the launcher Arc capes preference', state.settings.arcCapes) +
            settingSelect('downloadSource', 'Game download source', 'Choose the official source or the configured BMCLAPI mirror', state.settings.downloadSource == null ? 'default' : state.settings.downloadSource, [
                {id: 'default', name: 'Official / default'}, {id: 'bmclapi', name: 'BMCLAPI'}
            ]) +
            settingToggle('verifyManifest', 'Verify game manifest', 'Check the game version manifest and libraries', state.settings.verifyManifest) +
            settingToggle('zinkPreferSystemDriver', 'Prefer system Vulkan driver', 'Use the device system driver with Zink when supported', state.settings.zinkPreferSystemDriver, !driverAvailable && state.settings.zinkPreferSystemDriver !== true) +
            '<div class="settings-note">' + (driverAvailable ? 'System Vulkan driver support was detected.' : 'System Vulkan driver preference is unavailable on this device.') + '</div>';
    }
    function renderDiscordSettings() {
        var sdkAvailable = state.settings.discordSdkAvailable === true;
        var applicationId = state.settings.discordApplicationId || '';
        var validId = /^[0-9]{1,20}$/.test(applicationId) && !/^0+$/.test(applicationId);
        var canEnable = sdkAvailable && validId;
        return '<div class="setting-row"><div><div class="setting-title">Rich presence status</div><div class="setting-desc">' + escapeHTML(state.settings.discordStatus || 'Status unavailable') + '</div></div></div>' +
            settingToggle('discordEnabled', 'Discord Rich Presence', 'Use the official Discord SDK when it is packaged', state.settings.discordEnabled, !state.settings.discordEnabled && !canEnable) +
            settingText('discordApplicationId', 'Discord application ID', 'Numeric application ID from your Discord developer application', applicationId, 'Numeric application ID', 'Save application ID') +
            settingText('discordLargeImage', 'Large image key', 'Image asset key configured in the Discord application', state.settings.discordLargeImage == null ? 'rwlauncher' : state.settings.discordLargeImage, 'rwlauncher', 'Save image key') +
            '<div class="settings-note">' + (sdkAvailable ? 'The official Discord SDK is packaged. Presence still depends on Discord being available.' : 'The official Discord SDK is not packaged in this build; enabling is blocked rather than simulated.') + '</div>';
    }
    function settingBlock(title, description, control) {
        return '<div class="setting-row setting-block"><div><div class="setting-title">' + escapeHTML(title) + '</div><div class="setting-desc">' + escapeHTML(description) + '</div></div>' + control + '</div>';
    }
    function settingToggle(key, title, description, enabled, disabled) {
        return '<div class="setting-row"><div><div class="setting-title">' + escapeHTML(title) + '</div><div class="setting-desc">' + escapeHTML(description) + '</div></div><button class="tgl ' + (enabled ? 'on' : '') + '" data-setting-toggle="' + key + '" aria-label="' + escapeHTML(title) + '" ' + (disabled ? 'disabled aria-disabled="true"' : '') + '></button></div>';
    }
    function settingRange(key, title, description, value, min, max, step, suffix, disabled) {
        var number = Number(value);
        if (!isFinite(number)) number = min;
        number = Math.max(min, Math.min(max, number));
        return settingBlock(title, description, '<output class="setting-range-value" id="settingValue-' + key + '">' + number + escapeHTML(suffix || '') + '</output><input class="setting-range" type="range" min="' + min + '" max="' + max + '" step="' + step + '" value="' + number + '" data-setting-range="' + key + '" data-suffix="' + escapeHTML(suffix || '') + '" ' + (disabled ? 'disabled' : '') + '>');
    }
    function settingSelect(key, title, description, value, options, disabled) {
        var current = String(value == null ? '' : value);
        var items = Array.isArray(options) ? options : [];
        var hasCurrent = items.some(function (option) {
            var id = Array.isArray(option) ? option[0] : option.id;
            return String(id) === current;
        });
        var htmlOptions = items.map(function (option) {
            var id = Array.isArray(option) ? option[0] : option.id;
            var name = Array.isArray(option) ? option[1] : option.name;
            return '<option value="' + escapeHTML(id) + '" ' + (String(id) === current ? 'selected' : '') + '>' + escapeHTML(name) + '</option>';
        }).join('');
        if (current && !hasCurrent) htmlOptions = '<option value="' + escapeHTML(current) + '" selected disabled>' + escapeHTML(current) + ' (unavailable)</option>' + htmlOptions;
        if (!current && items.length) htmlOptions = '<option value="" selected>Select…</option>' + htmlOptions;
        if (!current && !htmlOptions) htmlOptions = '<option value="">Unavailable</option>';
        return settingBlock(title, description, '<select class="mod-select setting-select" data-setting-select="' + key + '" ' + (disabled || !items.length ? 'disabled' : '') + '>' + htmlOptions + '</select>');
    }
    function settingText(key, title, description, value, placeholder, buttonLabel, inputId, buttonId) {
        return settingBlock(title, description, '<input id="' + escapeHTML(inputId || ('settingInput-' + key)) + '" data-setting-input="' + key + '" class="tin setting-text" value="' + escapeHTML(value || '') + '" placeholder="' + escapeHTML(placeholder || '') + '"><div class="page-actions"><button class="abtn pri" ' + (buttonId ? 'id="' + escapeHTML(buttonId) + '" ' : '') + 'data-save-setting="' + key + '">' + escapeHTML(buttonLabel || 'Save') + '</button></div>');
    }
    function bindSettingsEvents() {
        var content = byId('settingsContent');
        content.querySelectorAll('[data-setting-toggle]').forEach(function (button) {
            button.onclick = function () {
                if (button.disabled) return;
                var key = button.getAttribute('data-setting-toggle'), enabled = !state.settings[key];
                var result = call('setSetting', [key, String(enabled)], 'error:no bridge');
                if (ok(result)) {
                    state.settings[key] = enabled;
                    if (key === 'lowEnd') byId('stage').classList.toggle('low-end', enabled);
                    renderSettings();
                    toast((enabled ? 'Enabled' : 'Disabled') + ' · ' + key);
                } else toast(errorText(result));
            };
        });
        content.querySelectorAll('[data-setting-select]').forEach(function (select) {
            select.onchange = function () {
                var key = select.getAttribute('data-setting-select');
                var result = call('setSetting', [key, select.value], 'error:no bridge');
                if (ok(result)) { state.settings[key] = select.value; renderSettings(); toast('Setting saved · ' + key); }
                else { renderSettings(); toast(errorText(result)); }
            };
        });
        content.querySelectorAll('[data-setting-range]').forEach(function (input) {
            input.oninput = function () {
                var output = byId('settingValue-' + input.getAttribute('data-setting-range'));
                if (output) output.textContent = input.value + (input.getAttribute('data-suffix') || '');
            };
            input.onchange = function () {
                var key = input.getAttribute('data-setting-range');
                var result = call('setSetting', [key, input.value], 'error:no bridge');
                toast(ok(result) ? 'Setting saved · ' + key : errorText(result));
                renderSettings();
            };
        });
        content.querySelectorAll('[data-setting-theme]').forEach(function (button) {
            button.onclick = function () { if (applyTheme(button.getAttribute('data-setting-theme'), true)) renderSettings(); };
        });
        content.querySelectorAll('[data-setting-wallpaper]').forEach(function (button) {
            button.onclick = function () { if (applyWallpaper(button.getAttribute('data-setting-wallpaper'), true)) renderSettings(); };
        });
        content.querySelectorAll('[data-save-setting]').forEach(function (button) {
            button.onclick = function () {
                var key = button.getAttribute('data-save-setting');
                var input = content.querySelector('[data-setting-input="' + key + '"]');
                if (!input) return;
                var result = call('setSetting', [key, input.value], 'error:no bridge');
                toast(ok(result) ? 'Setting saved · ' + key : errorText(result));
                renderSettings();
            };
        });
        content.querySelectorAll('[data-select-runtime]').forEach(function (button) {
            button.onclick = function () {
                if (button.disabled) return;
                var name = button.getAttribute('data-select-runtime');
                var result = call('selectRuntime', [name], 'error:no bridge');
                if (ok(result)) { state.settings.runtime = name; renderSettings(); toast('Default runtime selected · ' + name); }
                else toast(errorText(result));
            };
        });
        content.querySelectorAll('[data-import-runtime]').forEach(function (button) {
            button.onclick = function () {
                if (button.disabled) return;
                var result = call('importRuntime', [], 'error:no bridge');
                if (ok(result)) {
                    clearTimeout(state.runtimePollTimer);
                    state.runtimePollTimer = null;
                    state.runtimeImportBaseline = runtimeSignature(state.runtimeOptions);
                    state.runtimeImportBaselineInvalid = Number(state.runtimeOptions.invalid) || 0;
                    state.runtimeImportBaselineError = state.runtimeOptions.error || '';
                    state.runtimeImportPending = true;
                    var major = button.getAttribute('data-runtime-major');
                    toast('Runtime file picker requested' + (major ? ' for the Java ' + major + ' category' : '') + '. Choose a real .tar.xz archive; return to the dashboard to refresh the list.');
                    renderSettings();
                } else toast(errorText(result));
            };
        });
        content.querySelectorAll('[data-native]').forEach(function (button) {
            button.onclick = function () {
                if (button.disabled) return;
                var destination = button.getAttribute('data-native');
                if (destination === 'wipeController') {
                    confirmAction('Reset all saved controller key mappings?', function () { nativeAction(destination); });
                } else nativeAction(destination);
            };
        });
    }
    function runtimeSignature(options) {
        return JSON.stringify(((options && options.runtimes) || []).map(function (runtime) {
            return {name: runtime.name, version: runtime.version, arch: runtime.arch, major: runtime.major, compatible: runtime.compatible};
        }));
    }
    function startRuntimeImportRefresh() {
        clearTimeout(state.runtimePollTimer);
        var attempts = 0, lastSignature = '', stableReads = 0;
        function signature() { return runtimeSignature(state.runtimeOptions); }
        var before = state.runtimeImportBaseline == null ? signature() : state.runtimeImportBaseline;
        var beforeInvalid = Number(state.runtimeImportBaselineInvalid) || 0;
        var lastError = state.runtimeImportBaselineError || '';
        function check() {
            if (!state.runtimeImportPending) return;
            readRuntimeOptions();
            var currentSignature = signature();
            var invalid = Number(state.runtimeOptions.invalid) || 0;
            var error = state.runtimeOptions.error || '';
            var errorChanged = error !== lastError;
            lastError = error;
            stableReads = currentSignature === lastSignature ? stableReads + 1 : 1;
            lastSignature = currentSignature;
            // A partially extracted directory must not be reported as a completed install.
            var changed = !state.runtimeOptions.error && invalid <= beforeInvalid
                && currentSignature !== before && stableReads >= 2;
            if (changed) {
                state.runtimeImportPending = false;
                state.runtimeImportBaseline = null;
            }
            if ((changed || errorChanged) && state.settingsCategory === 'java'
                    && byId('settingsPage').classList.contains('open')) renderSettings();
            attempts++;
            if (changed) {
                toast('Installed runtime list changed. Review the actual version and architecture before selecting it.');
            } else if (attempts < 80) {
                state.runtimePollTimer = setTimeout(check, 1500);
            } else {
                state.runtimeImportPending = false;
                state.runtimeImportBaseline = null;
                if (state.settingsCategory === 'java' && byId('settingsPage').classList.contains('open')) renderSettings();
                toast('No new runtime was detected yet. Check native advanced settings for the actual import error.');
            }
        }
        state.runtimePollTimer = setTimeout(check, 1500);
    }

    // ---------------------------------------------------------------
    // Small visual effects and global events
    // ---------------------------------------------------------------
    function initParticles() {
        var canvas = byId('particles'), context = canvas.getContext('2d'), particles = [];
        function seed() {
            particles = [];
            if (state.settings.lowEnd || byId('stage').getAttribute('data-theme') === 'verdant') { context.clearRect(0, 0, canvas.width, canvas.height); return; }
            for (var i = 0; i < 32; i++) particles.push({x: Math.random() * canvas.width, y: Math.random() * canvas.height, speed: .15 + Math.random() * .35});
        }
        function tick() {
            var theme = byId('stage').getAttribute('data-theme');
            var paused = state.settings.lowEnd || theme === 'verdant' || document.hidden;
            context.clearRect(0, 0, canvas.width, canvas.height);
            if (paused) {
                // Do not run a 60fps canvas loop for performance themes or hidden tabs.
                window.setTimeout(tick, 1000);
                return;
            }
            context.fillStyle = theme === 'shadow' ? 'rgba(255,120,80,.45)' : theme === 'crystal' ? 'rgba(220,245,255,.55)' : 'rgba(255,244,214,.35)';
            particles.forEach(function (particle) {
                particle.y -= particle.speed; particle.x += Math.sin(particle.y / 90) * .08;
                if (particle.y < 0) { particle.y = canvas.height; particle.x = Math.random() * canvas.width; }
                context.fillRect(particle.x, particle.y, 2, 2);
            });
            window.requestAnimationFrame(tick);
        }
        seed(); tick();
        window.addEventListener('resize', seed);
    }
    function fitStage() {
        var stage = byId('stage'), fit = byId('fit');
        var style = window.getComputedStyle(fit);
        var horizontalPadding = (parseFloat(style.paddingLeft) || 0) + (parseFloat(style.paddingRight) || 0);
        var verticalPadding = (parseFloat(style.paddingTop) || 0) + (parseFloat(style.paddingBottom) || 0);
        var width = Math.max(1, (fit.clientWidth || window.innerWidth) - horizontalPadding);
        var height = Math.max(1, (fit.clientHeight || window.innerHeight) - verticalPadding);
        var portrait = height > width * 1.05;
        stage.classList.toggle('portrait', portrait);
        // Keep a usable design coordinate system while filling the safe area.
        // Narrow phones use their real width instead of shrinking a 720px
        // tablet layout; larger portrait screens retain the 720px design.
        var designWidth = portrait ? Math.min(720, width) : 1280;
        var designHeight = portrait ? designWidth * height / width : 720;
        if (!portrait) designWidth = Math.max(designWidth, designHeight * width / height);
        var scale = Math.min(width / designWidth, height / designHeight);
        stage.style.width = designWidth + 'px';
        stage.style.height = designHeight + 'px';
        stage.style.transform = 'scale(' + scale + ')';
    }
    function refreshAll() {
        refreshAccounts(); refreshProfiles(); renderTop();
        if (byId('accountPage').classList.contains('open')) renderAccounts();
        if (byId('instancePage').classList.contains('open')) renderProfiles();
        if (byId('modsPage').classList.contains('open')) {
            refreshModContext(); refreshModFiles(); renderModTabs();
            updateModSearchState(); updateModVersionsState(); updateModOperation();
        }
        if (byId('musicPage').classList.contains('open')) renderMusic();
        if (byId('worldsPage').classList.contains('open')) renderWorlds();
        if (byId('recordingsPage').classList.contains('open')) renderRecordings();
        if (byId('controlsPage').classList.contains('open')) renderControls();
        if (byId('wardrobePage').classList.contains('open')) renderWardrobe();
        if (byId('capturesPage').classList.contains('open')) renderCaptures();
        if (byId('settingsPage').classList.contains('open')) renderSettings();
        renderDownloads();
    }

    document.querySelectorAll('[data-page]').forEach(function (element) {
        element.addEventListener('click', function () { showPage(element.getAttribute('data-page')); });
    });
    document.querySelectorAll('[data-native]').forEach(function (element) {
        element.addEventListener('click', function () { nativeAction(element.getAttribute('data-native')); });
    });
    byId('newInstanceName').oninput = updateNewInstancePreview;
    byId('newInstanceRam').oninput = updateNewInstancePreview;
    document.querySelectorAll('#newInstanceVersions .opt').forEach(function (button) {
        button.onclick = function () {
            state.newInstanceVersion = button.getAttribute('data-version');
            document.querySelectorAll('#newInstanceVersions .opt').forEach(function (other) {
                other.classList.toggle('sel', other === button);
            });
            updateNewInstancePreview();
        };
    });
    document.querySelectorAll('#newInstanceLoaders .opt').forEach(function (button) {
        button.onclick = function () {
            state.newInstanceLoader = button.getAttribute('data-loader');
            document.querySelectorAll('#newInstanceLoaders .opt').forEach(function (other) {
                other.classList.toggle('sel', other === button);
            });
            updateNewInstancePreview();
        };
    });
    byId('newInstanceAutoJava').onclick = function () {
        var enabled = this.classList.toggle('on');
        this.setAttribute('aria-pressed', enabled ? 'true' : 'false');
        updateNewInstancePreview();
    };
    byId('newInstanceAutoMods').onclick = function () {
        var enabled = this.classList.toggle('on');
        this.setAttribute('aria-pressed', enabled ? 'true' : 'false');
    };
    byId('newInstanceCreate').onclick = function () {
        var selected = document.querySelector('#newInstanceLoaders .opt.sel');
        nativeAction(selected ? selected.getAttribute('data-destination') : 'newProfile');
    };
    updateNewInstancePreview();
    byId('localLoginButton').onclick = submitLocalLogin;
    byId('localUsername').onkeydown = function (event) {
        if (event.key === 'Enter') { event.preventDefault(); submitLocalLogin(); }
    };
    byId('localSkinImport').onclick = function () { byId('localSkinInput').click(); };
    byId('localSkinInput').onchange = function () { importLocalSkin(this.files[0]); };
    byId('playbtn').onclick = requestLaunch;
    byId('lclose').onclick = hideLaunchPanel;
    byId('taskScrim').onclick = hideLaunchPanel;
    byId('lview').onclick = function () { hideLaunchPanel(); showPage('downloadsPage'); };
    byId('lagain').onclick = requestLaunch;
    byId('bellbtn').onclick = function () { byId('notif').classList.toggle('open'); renderDownloads(); };
    byId('modContentSearch').oninput = renderContent;
    byId('modSource').onchange = function () { setModSource(this.value); };
    byId('modSearchBtn').onclick = function () { searchMods(0); };
    byId('modSearch').onkeydown = function (event) {
        if (event.key === 'Enter') { event.preventDefault(); searchMods(0); }
    };
    byId('modSort').onchange = function () { if (state.modSearch.started) searchMods(0); };
    byId('modMoreBtn').onclick = function () { searchMods(state.modSearch.nextOffset); };
    document.querySelectorAll('[data-mod-tab]').forEach(function (button) {
        button.onclick = function () {
            state.modTab = button.getAttribute('data-mod-tab');
            renderModTabs();
            if (state.modTab === 'installed') refreshModFiles();
            if (state.modTab === 'browse') {
                updateModSearchState(); updateModVersionsState();
                if (!state.modSearch.started) searchMods(0);
            }
        };
    });
    byId('modProfile').onchange = function () {
        var id = this.value;
        if (!id) return;
        var result = call('selectProfile', [id], 'error:no bridge');
        if (!ok(result)) { toast(errorText(result)); return; }
        state.selectedProfileId = id;
        resetModBrowser();
        refreshProfiles(); refreshModContext(); refreshModFiles();
        if (state.modTab === 'browse') searchMods(0);
        toast('Active mod profile changed.');
    };
    byId('modRefreshBtn').onclick = refreshModFiles;
    byId('modVersionsClose').onclick = function () {
        byId('modVersionsPanel').classList.add('hidden');
        state.selectedMod = null;
        state.modVersions.started = false;
    };
    byId('modVersionSelect').onchange = function () {
        state.selectedVersionId = this.value;
        renderModInstallAvailability();
    };
    byId('modInstallBtn').onclick = function () {
        if (!state.selectedMod || !state.selectedVersionId) return;
        if (!state.modProfile.canInstall) { toast(state.modProfile.message || 'Select a modded profile first.'); return; }
        var source = state.modSource;
        var useSourceBridge = source === 'curseforge' || (bridge && typeof bridge.startModInstallForSource === 'function');
        var result = useSourceBridge
            ? call('startModInstallForSource', [source, state.selectedMod.id, state.selectedVersionId], 'error:no bridge')
            : call('startModInstall', [state.selectedMod.id, state.selectedVersionId], 'error:no bridge');
        if (ok(result)) { state.modOperationRunning = true; toast('Mod install started through ' + modSourceName() + '.'); }
        else toast(errorText(result));
        updateModOperation();
    };
    byId('worldSearch').oninput = renderWorlds;
    byId('recordingSearch').oninput = renderRecordings;
    byId('controlSearch').oninput = renderControls;
    byId('santaCrateSpin').onclick = function () {
        toast('Santa Crate spins and 10% off require a real rewards backend. No spins, discounts or rewards are simulated.');
    };
    document.querySelectorAll('[data-content-filter]').forEach(function (button) {
        button.onclick = function () {
            state.contentFilter = button.getAttribute('data-content-filter');
            document.querySelectorAll('[data-content-filter]').forEach(function (other) { other.classList.toggle('sel', other === button); });
            renderContent();
        };
    });
    byId('viewGridBtn').onclick = function () { state.contentGrid = !state.contentGrid; byId('viewGridBtn').textContent = state.contentGrid ? 'List UI' : 'Grid UI'; renderContent(); };
    document.querySelectorAll('[data-music-filter]').forEach(function (button) {
        button.onclick = function () {
            state.musicFilter = button.getAttribute('data-music-filter');
            document.querySelectorAll('[data-music-filter]').forEach(function (other) { other.classList.toggle('sel', other === button); });
            renderMusic();
        };
    });
    byId('btnPlay').onclick = function () {
        if (!state.musicState || !state.musicState.id) { toast('Select a real audio file first.'); return; }
        var result = state.musicState.playing ? call('pauseMusic', [], 'error:no bridge') : call('resumeMusic', [], 'error:no bridge');
        toast(ok(result) ? 'Playback updated.' : errorText(result)); updateMusicState();
    };
    byId('btnPrev').onclick = function () { changeTrack(-1); };
    byId('btnNext').onclick = function () { changeTrack(1); };
    byId('btnShuffle').onclick = function () {
        state.shuffle = !state.shuffle;
        this.classList.toggle('on', state.shuffle);
        toast('Shuffle ' + (state.shuffle ? 'enabled' : 'disabled'));
    };
    byId('btnRepeat').onclick = function () {
        state.repeat = !state.repeat;
        this.classList.toggle('on', state.repeat);
        toast('Repeat playlist ' + (state.repeat ? 'enabled' : 'disabled'));
    };
    byId('vol').oninput = function () { byId('volVal').textContent = byId('vol').value + '%'; };
    byId('vol').onchange = function () { call('setMusicVolume', [Number(byId('vol').value)], 'error:no bridge'); };
    byId('progWrap').onclick = function (event) {
        if (!state.musicState || !state.musicState.duration) return;
        var rect = this.getBoundingClientRect();
        var position = Math.max(0, Math.min(1, (event.clientX - rect.left) / rect.width)) * state.musicState.duration;
        call('seekMusic', [Math.round(position)], 'error:no bridge'); updateMusicState();
    };
    function changeTrack(direction, shuffle) {
        var files = state.files.music || readFiles('music');
        if (!files.length) { toast('No real audio files to play.'); return; }
        var index = files.findIndex(function (file) { return file.id === (state.musicState && state.musicState.id); });
        var randomized = shuffle || state.shuffle;
        if (!randomized && direction > 0 && index === files.length - 1 && !state.repeat) {
            call('stopMusic', [], 'error:no bridge');
            toast('End of playlist'); updateMusicState(); return;
        }
        if (randomized) index = Math.floor(Math.random() * files.length);
        else index = (index + direction + files.length) % files.length;
        playTrack(files[index].id);
    }
    byId('homeSkin').onerror = function () {
        if (window.RwSkinViewer) window.RwSkinViewer.handleImageError();
        else { this.classList.add('hidden'); byId('homeSkinFallback').classList.remove('hidden'); }
    };
    window.addEventListener('resize', fitStage);
    window.addEventListener('orientationchange', fitStage);
    if (window.visualViewport) window.visualViewport.addEventListener('resize', fitStage);
    window.__rwDashboardRefresh = refreshAll;
    window.__rwDashboardRefreshAccounts = function () {
        refreshAccounts();
        if (byId('accountPage').classList.contains('open')) renderAccounts();
    };
    window.__rwDashboardRefreshSettings = function () {
        if (byId('settingsPage').classList.contains('open')) renderSettings();
        // The document picker pauses the dashboard. Poll only after returning to it,
        // using the snapshot taken before the picker opened.
        if (state.runtimeImportPending) startRuntimeImportRefresh();
    };
    window.__rwDashboardShowPage = showPage;

    if (bridge) document.body.classList.add('native-dashboard');
    initThemes(); initParticles(); fitStage(); refreshAll();
    setInterval(function () {
        if (document.hidden) return;
        renderDownloads(); updateMusicState();
        if (byId('modsPage').classList.contains('open')) {
            updateModSearchState(); updateModVersionsState();
        }
        updateModOperation();
    }, 1500);
    setInterval(function () {
        if (document.hidden) return;
        refreshAccounts(); refreshProfiles(); renderTop();
        if (byId('modsPage').classList.contains('open')) { renderModProfileOptions(); refreshModContext(); }
    }, 5000);
})();
