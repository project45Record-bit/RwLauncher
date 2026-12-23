(function () {
    'use strict';

    // A small, dependency-free Minecraft skin viewer for the packaged dashboard.
    // Texture coordinates are expressed in the standard 64-pixel skin space.
    var U = 12;
    var EMPTY_IMAGE = 'data:image/gif;base64,R0lGODlhAQABAAD/ACwAAAAAAQABAAACADs=';
    var stage = document.getElementById('stage');
    var charStage = document.getElementById('charstage');
    var rot = document.getElementById('charrot');
    // Keep the rotating model as a direct child of charstage. An extra
    // positioned wrapper can flatten preserve-3d in Android WebView.
    var viewer = rot;
    var backdrop = document.getElementById('skinBackdrop');
    var anim = document.getElementById('charanim');
    var menu = document.getElementById('emoteMenu');
    var trigger = document.getElementById('emoteTrigger');
    var status = document.getElementById('skinPreviewStatus');
    var fallback = document.getElementById('homeSkinFallback');
    var homeSkin = document.getElementById('homeSkin');
    var hint = charStage ? charStage.querySelector('.hintdrag') : null;
    if (!stage || !charStage || !viewer || !rot || !anim || !menu || !trigger) return;

    var faces = [];
    var requestId = 0;
    var lastRequest = null;
    var currentLegacy = false;
    var currentEmote = 'idle';
    var yaw = -18;
    var pitch = 2;
    var drag = null;
    var emoteLabels = {idle: 'Idle', wave: 'Wave', dance: 'Dance'};

    function boxFaceRects(u, v, w, h, d) {
        return {
            '+y': {u: u + d, v: v, w: w, h: d},
            '-y': {u: u + d + w, v: v, w: w, h: d},
            '-x': {u: u, v: v + d, w: d, h: h},
            '+z': {u: u + d, v: v + d, w: w, h: h},
            '+x': {u: u + d + w, v: v + d, w: d, h: h},
            '-z': {u: u + d + w + d, v: v + d, w: w, h: h}
        };
    }

    function cssUrl(value) {
        return String(value || '').replace(/["\\\n\r]/g, '');
    }

    function hasImage(value) {
        return !!value && value !== EMPTY_IMAGE;
    }

    function addFace(cube, part, overlay, faceName, width, height, transform, left, top) {
        var face = document.createElement('div');
        face.className = 'face';
        face.style.width = width + 'px';
        face.style.height = height + 'px';
        face.style.left = left + 'px';
        face.style.top = top + 'px';
        face.style.transform = transform;
        cube.appendChild(face);
        faces.push({element: face, cube: cube, part: part, overlay: overlay, face: faceName, baseTransform: transform});
    }

    function makeCube(part, overlay) {
        var inflate = overlay ? (part.inflate || 0) * U : 0;
        var w = part.w + inflate;
        var h = part.h + inflate;
        var d = part.d + inflate;
        var cube = document.createElement('div');
        cube.className = 'cube' + (overlay ? ' overlay-cube' : '');
        cube.style.width = w + 'px';
        cube.style.height = h + 'px';
        cube.style.left = (-inflate / 2) + 'px';
        cube.style.top = (-inflate / 2) + 'px';

        addFace(cube, part, overlay, '+z', w, h, 'translateZ(' + (d / 2) + 'px)', 0, 0);
        addFace(cube, part, overlay, '-z', w, h, 'rotateY(180deg) translateZ(' + (d / 2) + 'px)', 0, 0);
        addFace(cube, part, overlay, '+x', d, h, 'rotateY(90deg) translateZ(' + (w / 2) + 'px)', (w - d) / 2, 0);
        addFace(cube, part, overlay, '-x', d, h, 'rotateY(-90deg) translateZ(' + (w / 2) + 'px)', (w - d) / 2, 0);
        addFace(cube, part, overlay, '+y', w, d, 'rotateX(90deg) translateZ(' + (h / 2) + 'px)', 0, (h - d) / 2);
        addFace(cube, part, overlay, '-y', w, d, 'rotateX(-90deg) translateZ(' + (h / 2) + 'px)', 0, (h - d) / 2);
        return cube;
    }

    function addPart(part) {
        var wrapper = document.createElement('div');
        wrapper.className = 'part';
        wrapper.style.left = part.x + 'px';
        wrapper.style.top = part.y + 'px';
        wrapper.style.width = part.w + 'px';
        wrapper.style.height = part.h + 'px';
        var parent = wrapper;
        if (part.limb) {
            var limb = document.createElement('div');
            limb.className = 'limb ' + part.limb;
            wrapper.appendChild(limb);
            parent = limb;
        }
        parent.appendChild(makeCube(part, false));
        if (part.overlayUV) parent.appendChild(makeCube(part, true));
        anim.appendChild(wrapper);
    }

    function buildModel() {
        rot.style.width = (16 * U) + 'px';
        rot.style.height = (32 * U) + 'px';
        rot.style.marginLeft = (-8 * U) + 'px';
        rot.style.bottom = '52px';
        anim.style.width = (16 * U) + 'px';
        anim.style.height = (32 * U) + 'px';

        addPart({x: 4 * U, y: 0, w: 8 * U, h: 8 * U, d: 8 * U,
            tw: 8, th: 8, td: 8, uv: {u: 0, v: 0}, overlayUV: {u: 32, v: 0},
            overlayLegacy: true, inflate: 1});
        addPart({x: 4 * U, y: 8 * U, w: 8 * U, h: 12 * U, d: 4 * U,
            tw: 8, th: 12, td: 4, uv: {u: 16, v: 16}, overlayUV: {u: 16, v: 32},
            overlayLegacy: false, inflate: 0.5});
        addPart({x: 0, y: 8 * U, w: 4 * U, h: 12 * U, d: 4 * U, limb: 'armL',
            tw: 4, th: 12, td: 4, uv: {u: 40, v: 16}, legacyUV: {u: 40, v: 16},
            overlayUV: {u: 40, v: 32}, overlayLegacy: false, inflate: 0.5});
        addPart({x: 12 * U, y: 8 * U, w: 4 * U, h: 12 * U, d: 4 * U, limb: 'armR', mirrorLegacy: true,
            tw: 4, th: 12, td: 4, uv: {u: 32, v: 48}, legacyUV: {u: 40, v: 16},
            overlayUV: {u: 48, v: 48}, overlayLegacy: false, inflate: 0.5});
        addPart({x: 4 * U, y: 20 * U, w: 4 * U, h: 12 * U, d: 4 * U, limb: 'legL',
            tw: 4, th: 12, td: 4, uv: {u: 0, v: 16}, legacyUV: {u: 0, v: 16},
            overlayUV: {u: 0, v: 32}, overlayLegacy: false, inflate: 0.5});
        addPart({x: 8 * U, y: 20 * U, w: 4 * U, h: 12 * U, d: 4 * U, limb: 'legR', mirrorLegacy: true,
            tw: 4, th: 12, td: 4, uv: {u: 16, v: 48}, legacyUV: {u: 0, v: 16},
            overlayUV: {u: 0, v: 48}, overlayLegacy: false, inflate: 0.5});
        applyRotation();
    }

    function applyRotation() {
        rot.style.transform = 'rotateX(' + pitch + 'deg) rotateY(' + yaw + 'deg)';
    }

    function applyAtlas(source, width, height) {
        var scale = width / 64;
        faces.forEach(function (face) {
            var part = face.part;
            if (currentLegacy && face.overlay && part.overlayLegacy !== true) {
                face.cube.style.display = 'none';
                return;
            }
            face.cube.style.display = '';
            var uv = face.overlay ? part.overlayUV : part.uv;
            if (currentLegacy && !face.overlay && part.legacyUV) uv = part.legacyUV;
            if (!uv) {
                face.cube.style.display = 'none';
                return;
            }
            var mirror = currentLegacy && !face.overlay && part.mirrorLegacy === true;
            face.element.style.transform = face.baseTransform + (mirror ? ' scaleX(-1)' : '');
            var rect = boxFaceRects(uv.u, uv.v, part.tw, part.th, part.td)[face.face];
            var sx = rect.u * scale;
            var sy = rect.v * scale;
            var sw = rect.w * scale;
            var sh = rect.h * scale;
            var fw = parseFloat(face.element.style.width) || 1;
            var fh = parseFloat(face.element.style.height) || 1;
            face.element.style.backgroundImage = 'url("' + cssUrl(source) + '")';
            face.element.style.backgroundSize = (width / sw * fw) + 'px ' + (height / sh * fh) + 'px';
            face.element.style.backgroundPosition = (-sx / sw * fw) + 'px ' + (-sy / sh * fh) + 'px';
        });
    }

    function closeEmoteMenu() {
        menu.classList.add('hidden');
        trigger.setAttribute('aria-expanded', 'false');
    }

    function openEmoteMenu() {
        if (trigger.disabled || viewer.classList.contains('hidden')) return;
        menu.classList.remove('hidden');
        trigger.setAttribute('aria-expanded', 'true');
    }

    function setEmote(name) {
        if (!emoteLabels[name]) name = 'idle';
        currentEmote = name;
        stage.classList.remove('anim-idle', 'anim-wave', 'anim-walk', 'anim-dance');
        stage.classList.add('anim-' + name);
        trigger.textContent = 'Emote: ' + emoteLabels[name] + ' ▾';
        menu.querySelectorAll('[data-emote]').forEach(function (button) {
            var selected = button.getAttribute('data-emote') === name;
            button.classList.toggle('selected', selected);
            button.setAttribute('aria-checked', selected ? 'true' : 'false');
        });
        closeEmoteMenu();
    }

    function setFallback(source, message) {
        viewer.classList.add('hidden');
        if (backdrop) backdrop.classList.add('hidden');
        charStage.classList.remove('skin-ready');
        closeEmoteMenu();
        trigger.disabled = true;
        setEmote('idle');
        if (hint) hint.textContent = 'ACCOUNT SKIN PREVIEW';
        if (hasImage(source)) {
            homeSkin.src = source;
            homeSkin.classList.remove('hidden');
            homeSkin.classList.add('head-fallback');
            fallback.classList.add('hidden');
        } else {
            homeSkin.classList.add('hidden');
            fallback.classList.remove('hidden');
        }
        if (status) {
            status.textContent = message;
            status.classList.remove('hidden');
        }
    }

    function clear() {
        requestId += 1;
        lastRequest = null;
        setFallback(null, 'No account skin available');
    }

    function load(account, textureSource, headSource) {
        var accountId = account && account.id ? String(account.id) : '';
        // renderTop runs periodically. Do not restart the image request or reset
        // the user's rotation whenever the same account/texture is refreshed.
        if (lastRequest && lastRequest.accountId === accountId &&
                lastRequest.textureSource === textureSource && lastRequest.headSource === headSource) return;
        lastRequest = {accountId: accountId, textureSource: textureSource, headSource: headSource};
        var id = ++requestId;
        viewer.classList.add('hidden');
        if (backdrop) backdrop.classList.add('hidden');
        charStage.classList.remove('skin-ready');
        closeEmoteMenu();
        if (!hasImage(textureSource)) {
            setFallback(headSource, hasImage(headSource) ? 'Full-body skin unavailable · showing head' : 'No full skin texture available');
            return;
        }
        var image = new Image();
        image.onload = function () {
            if (id !== requestId) return;
            var width = image.naturalWidth || image.width;
            var height = image.naturalHeight || image.height;
            // Head avatars are not skin atlases. Only accept standard or HD Minecraft textures.
            if (width < 64 || width % 64 !== 0 || (height !== width / 2 && height !== width)) {
                setFallback(headSource, 'Full-body skin unavailable · showing head');
                return;
            }
            currentLegacy = height < width;
            applyAtlas(textureSource, width, height);
            viewer.classList.remove('hidden');
            if (backdrop) backdrop.classList.remove('hidden');
            charStage.classList.add('skin-ready');
            homeSkin.classList.add('hidden');
            fallback.classList.add('hidden');
            if (status) status.classList.add('hidden');
            trigger.disabled = false;
            if (hint) hint.textContent = 'DRAG TO ROTATE · TAP SKIN FOR EMOTES';
        };
        image.onerror = function () {
            if (id === requestId) setFallback(headSource, 'Skin texture could not be loaded');
        };
        image.src = textureSource;
    }

    function setAccount(account, textureSource, headSource) {
        if (!account) {
            clear();
            return;
        }
        load(account, textureSource, headSource);
    }

    function handleImageError() {
        if (!charStage.classList.contains('skin-ready')) setFallback(null, 'Account skin unavailable');
    }

    function bindEvents() {
        charStage.addEventListener('pointerdown', function (event) {
            drag = {x: event.clientX, y: event.clientY, yaw: yaw, pitch: pitch, moved: false};
            try { charStage.setPointerCapture(event.pointerId); } catch (error) { }
        });
        charStage.addEventListener('pointermove', function (event) {
            if (!drag) return;
            var dx = event.clientX - drag.x;
            var dy = event.clientY - drag.y;
            if (Math.abs(dx) + Math.abs(dy) > 3) drag.moved = true;
            yaw = drag.yaw + dx * 0.45;
            pitch = Math.max(-18, Math.min(18, drag.pitch - dy * 0.18));
            applyRotation();
        });
        charStage.addEventListener('pointerup', function () {
            if (!drag) return;
            var wasDrag = drag.moved;
            drag = null;
            if (!wasDrag) openEmoteMenu();
        });
        charStage.addEventListener('pointercancel', function () { drag = null; });
        // HTMLElement.click()/keyboard activation has detail 0 and does not emit
        // pointer events in every WebView version.
        charStage.addEventListener('click', function (event) {
            if (event.detail === 0) openEmoteMenu();
        });
        trigger.addEventListener('pointerdown', function (event) { event.stopPropagation(); });
        trigger.addEventListener('click', function (event) {
            event.stopPropagation();
            if (menu.classList.contains('hidden')) openEmoteMenu(); else closeEmoteMenu();
        });
        menu.addEventListener('pointerdown', function (event) { event.stopPropagation(); });
        menu.querySelectorAll('[data-emote]').forEach(function (button) {
            button.addEventListener('click', function (event) {
                event.stopPropagation();
                setEmote(button.getAttribute('data-emote'));
            });
        });
        document.addEventListener('click', function (event) {
            if (!menu.contains(event.target) && event.target !== trigger && !charStage.contains(event.target)) closeEmoteMenu();
        });
        document.addEventListener('keydown', function (event) {
            if (event.key === 'Escape') closeEmoteMenu();
        });
    }

    buildModel();
    bindEvents();
    setEmote('idle');
    window.RwSkinViewer = {
        setAccount: setAccount,
        clear: clear,
        openEmoteMenu: openEmoteMenu,
        closeEmoteMenu: closeEmoteMenu,
        selectEmote: setEmote,
        handleImageError: handleImageError,
        getState: function () {
            return {ready: !viewer.classList.contains('hidden'), emote: currentEmote, yaw: yaw, pitch: pitch};
        }
    };
})();
