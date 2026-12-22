(function () {
    'use strict';

    var bridge = window.AndroidBridge || null;
    var state = {accounts: [], profiles: [], selectedAccount: 0};
    var toastTimer = null;
    var pageIds = ['homePage', 'accountPage', 'modsPage', 'instancePage', 'musicPage',
        'socialPage', 'signinPage', 'voicePage', 'battlePage', 'assistantPage',
        'worldsPage', 'recordingsPage', 'controlsPage', 'promoPage', 'settingsPage',
        'serversPage', 'wardrobePage', 'capturesPage', 'downloadsPage'];

    function byId(id) { return document.getElementById(id); }
    function parseJSON(value, fallback) {
        try {
            var parsed = JSON.parse(value);
            return parsed == null ? fallback : parsed;
        } catch (error) { return fallback; }
    }
    function escapeHTML(value) {
        return String(value == null ? '' : value).replace(/[&<>"']/g, function (character) {
            return {'&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'}[character];
        });
    }
    function toast(message) {
        var element = byId('toast');
        element.textContent = message;
        element.classList.add('show');
        clearTimeout(toastTimer);
        toastTimer = setTimeout(function () { element.classList.remove('show'); }, 3200);
    }
    function formatSize(bytes, directory) {
        if (directory) return 'Folder';
        var value = Number(bytes) || 0;
        if (value < 1024) return value + ' B';
        if (value < 1024 * 1024) return (value / 1024).toFixed(1) + ' KB';
        if (value < 1024 * 1024 * 1024) return (value / 1024 / 1024).toFixed(1) + ' MB';
        return (value / 1024 / 1024 / 1024).toFixed(1) + ' GB';
    }
    function showPage(id) {
        if (pageIds.indexOf(id) === -1) return;
        pageIds.forEach(function (pageId) {
            var page = byId(pageId);
            if (page) page.classList.toggle('active', pageId === id);
        });
        document.querySelectorAll('.railbtn').forEach(function (button) {
            button.classList.toggle('active', button.getAttribute('data-page') === id);
        });
        byId('content').scrollTop = 0;
        refreshPage(id);
    }
    function nativeAction(destination) {
        if (!bridge) { toast('Native Android bridge is unavailable in this preview.'); return; }
        if (destination === 'importMod') bridge.importMod();
        else bridge.openNative(destination);
        toast('Opening native ' + destination + ' screen…');
    }
    function readAccounts() {
        state.accounts = bridge ? parseJSON(bridge.getAccounts(), []) : [];
        if (!Array.isArray(state.accounts)) state.accounts = [];
        return state.accounts;
    }
    function readProfiles() {
        var value = bridge ? parseJSON(bridge.getProfiles(), {profiles: [], current: ''}) : {profiles: []};
        state.profiles = Array.isArray(value.profiles) ? value.profiles : [];
        return value;
    }
    function selectedAccount() {
        var accounts = state.accounts;
        if (!accounts.length) return null;
        if (state.selectedAccount >= accounts.length) state.selectedAccount = 0;
        for (var i = 0; i < accounts.length; i++) {
            if (accounts[i].selected) { state.selectedAccount = i; break; }
        }
        return accounts[state.selectedAccount];
    }
    function updateTop(account) {
        byId('topAccountName').textContent = account ? account.name : 'No account';
        byId('topAccountStatus').textContent = account ? account.type + ' · ' + account.version : 'Add an account to continue';
        byId('topAvatar').src = account && account.skinUrl ? account.skinUrl : 'assets/rw-launcher-logo.png';
    }
    function renderAccountDetail(account) {
        var detail = byId('accountDetail');
        if (!account) {
            detail.innerHTML = '<h2>No account selected</h2><p class="muted">Use the native authentication flow to add an account.</p>';
            return;
        }
        detail.innerHTML = '<div class="status">' + escapeHTML(account.type.toUpperCase()) + ' ACCOUNT</div>' +
            '<h2 style="margin-top:8px">' + escapeHTML(account.name) + '</h2>' +
            '<p class="muted">Minecraft version: ' + escapeHTML(account.version) + '<br>UUID: ' + escapeHTML(account.uuid) + '</p>' +
            (account.skinUrl ? '<img class="skin" src="' + escapeHTML(account.skinUrl) + '" alt="Account skin">' : '');
    }
    function renderAccounts() {
        var accounts = readAccounts();
        var list = byId('accountList');
        if (!accounts.length) {
            list.innerHTML = '<div class="empty">No launcher accounts found. Add a Microsoft or local account using the native flow.</div>';
        } else {
            list.innerHTML = accounts.map(function (account, index) {
                return '<div class="row" data-account-index="' + index + '" style="cursor:pointer">' +
                    '<div class="grow"><div class="rowname">' + escapeHTML(account.name) +
                    (account.selected ? ' · ACTIVE' : '') + '</div><small>' + escapeHTML(account.type) +
                    ' · Minecraft ' + escapeHTML(account.version) + '</small></div>' +
                    '<span class="status">' + (account.selected ? 'SELECTED' : 'AVAILABLE') + '</span></div>';
            }).join('');
            list.querySelectorAll('[data-account-index]').forEach(function (row) {
                row.onclick = function () {
                    state.selectedAccount = Number(row.getAttribute('data-account-index'));
                    renderAccountDetail(state.accounts[state.selectedAccount]);
                };
            });
        }
        var account = selectedAccount();
        updateTop(account);
        renderAccountDetail(account);
        renderSkin(accounts);
    }
    function renderProfiles() {
        var value = readProfiles();
        var profiles = state.profiles;
        var list = byId('profileList');
        if (!profiles.length) {
            list.innerHTML = '<div class="empty">No launcher profiles found. Create a profile in the native profile manager.</div>';
        } else {
            list.innerHTML = profiles.map(function (profile) {
                return '<div class="row"><div class="grow"><div class="rowname">' + escapeHTML(profile.name) +
                    (profile.selected ? ' · CURRENT' : '') + '</div><small>Minecraft ' + escapeHTML(profile.version) + '</small></div>' +
                    '<button class="btn primary" data-profile-play="' + escapeHTML(profile.id) + '">Play</button>' +
                    '<button class="btn" data-profile-edit="' + escapeHTML(profile.id) + '">Edit</button></div>';
            }).join('');
            list.querySelectorAll('[data-profile-play]').forEach(function (button) {
                button.onclick = function () {
                    if (!bridge) { toast('Native Android bridge is unavailable.'); return; }
                    bridge.launchProfile(button.getAttribute('data-profile-play'));
                    toast('Launch requested for ' + button.getAttribute('data-profile-play') + '…');
                };
            });
            list.querySelectorAll('[data-profile-edit]').forEach(function (button) {
                button.onclick = function () {
                    if (!bridge) { toast('Native Android bridge is unavailable.'); return; }
                    bridge.editProfile(button.getAttribute('data-profile-edit'));
                    toast('Opening the native profile editor…');
                };
            });
        }
        return value;
    }
    function renderSkin(accounts) {
        var image = byId('skinPreview');
        var status = byId('skinStatus');
        var account = null;
        (accounts || state.accounts).forEach(function (item) { if (!account && item.skinUrl) account = item; });
        if (account && account.skinUrl) {
            image.src = account.skinUrl;
            image.style.display = 'block';
            status.textContent = 'Skin supplied by ' + account.name + '’s Minecraft profile.';
            image.onerror = function () { image.style.display = 'none'; status.textContent = 'Account skin is currently unavailable.'; };
        } else {
            image.style.display = 'none';
            status.textContent = 'No account skin is available. Add or select a Microsoft account to load its real skin.';
        }
    }
    function renderFiles(type, elementId, emptyMessage) {
        var element = byId(elementId);
        if (!element) return;
        var files = bridge ? parseJSON(bridge.getFiles(type), []) : [];
        if (!Array.isArray(files)) files = [];
        if (!files.length) {
            element.innerHTML = '<div class="empty">' + escapeHTML(emptyMessage) + '</div>';
            return;
        }
        element.innerHTML = files.map(function (file, index) {
            return '<div class="row"><div class="grow"><div class="rowname">' + escapeHTML(file.name) + '</div>' +
                '<small>' + formatSize(file.size, file.directory) + (file.modified ? ' · ' + new Date(file.modified).toLocaleString() : '') + '</small></div>' +
                '<button class="btn" data-open-file="' + type + ':' + index + '">Open</button>' +
                (type === 'music' || type === 'recordings' || type === 'captures' ?
                    '<button class="btn" data-share-file="' + type + ':' + index + '">Share</button>' : '') + '</div>';
        }).join('');
        element.querySelectorAll('[data-open-file]').forEach(function (button) {
            button.onclick = function () {
                var parts = button.getAttribute('data-open-file').split(':');
                if (!bridge) { toast('Native Android bridge is unavailable.'); return; }
                bridge.openLocal(parts[0], Number(parts[1]));
                toast('Opening ' + files[Number(parts[1])].name + ' with the native file handler…');
            };
        });
        element.querySelectorAll('[data-share-file]').forEach(function (button) {
            button.onclick = function () {
                var parts = button.getAttribute('data-share-file').split(':');
                if (!bridge) { toast('Native Android bridge is unavailable.'); return; }
                bridge.shareLocal(parts[0], Number(parts[1]));
                toast('Opening native share dialog…');
            };
        });
    }
    function refreshPage(id) {
        if (id === 'accountPage') renderAccounts();
        else if (id === 'instancePage') renderProfiles();
        else if (id === 'modsPage') renderFiles('mods', 'modList', 'No installed mod JARs found. Use the native Mod Manager or Import Mod.');
        else if (id === 'musicPage') renderFiles('music', 'musicList', 'No audio files found in the game music folder or device Music folder.');
        else if (id === 'worldsPage') renderFiles('worlds', 'worldList', 'No saved worlds found in the active profile’s saves folder.');
        else if (id === 'recordingsPage') renderFiles('recordings', 'recordingList', 'No video recordings found in the game folder.');
        else if (id === 'controlsPage') renderFiles('controls', 'controlList', 'No control JSON layouts found. Open the native editor to create one.');
        else if (id === 'capturesPage') renderFiles('captures', 'captureList', 'No screenshots found in the game folder.');
        else if (id === 'wardrobePage') renderSkin(state.accounts);
    }
    function refresh() {
        renderAccounts();
        renderProfiles();
        var active = document.querySelector('.page.active');
        if (active) refreshPage(active.id);
    }

    var themes = [
        ['csx', '01 Silver'], ['lunar', '02 Lunar'], ['feather', '03 Feather'],
        ['shadow', '04 Shadow'], ['crystal', '05 Crystal'], ['emerald', '06 Emerald'],
        ['galaxy', '07 Galaxy'], ['royal', '08 Royal'], ['pixel', '09 Pixel'], ['phantom', '10 Phantom']
    ];
    function setTheme(id) {
        document.body.setAttribute('data-theme', id);
        document.querySelectorAll('.theme').forEach(function (button) {
            button.classList.toggle('active', button.getAttribute('data-theme-id') === id);
        });
        try { localStorage.setItem('rw-dashboard-theme', id); } catch (error) { /* private mode */ }
    }
    function initThemes() {
        var dock = byId('dock');
        themes.forEach(function (theme) {
            var button = document.createElement('button');
            button.className = 'theme';
            button.setAttribute('data-theme-id', theme[0]);
            button.textContent = theme[1];
            button.onclick = function () { setTheme(theme[0]); };
            dock.appendChild(button);
        });
        var saved = 'csx';
        try { saved = localStorage.getItem('rw-dashboard-theme') || saved; } catch (error) { /* private mode */ }
        setTheme(saved);
    }

    document.querySelectorAll('[data-page]').forEach(function (element) {
        element.addEventListener('click', function () { showPage(element.getAttribute('data-page')); });
    });
    document.querySelectorAll('[data-native]').forEach(function (element) {
        element.addEventListener('click', function () {
            var destination = element.getAttribute('data-native');
            if (destination.indexOf('profile:') === 0 && bridge) bridge.editProfile(destination.substring(8));
            else nativeAction(destination);
        });
    });
    byId('playButton').onclick = function () {
        if (!bridge) { toast('Native Android bridge is unavailable in this preview.'); return; }
        bridge.launch();
        toast('Launch requested through the native launcher. Its real validation/progress will appear there.');
    };
    byId('notificationButton').onclick = function () { toast('No new dashboard events.'); };
    byId('topAvatar').onerror = function () { this.src = 'assets/rw-launcher-logo.png'; };
    if (!bridge) byId('bridgeNotice').classList.add('show');
    initThemes();
    refresh();
    window.addEventListener('resize', function () { /* responsive CSS handles layout */ });
    window.__rwDashboardRefresh = refresh;
})();
