package com.opensource.desocial.data

import android.content.Context
import com.opensource.desocial.model.ShieldFilters
import org.json.JSONObject
import java.util.Locale

object ShieldFilterLoader {

    private const val STYLE_ELEMENT_ID = "desocial-shield-style"

    fun buildCombinedCss(context: Context, platformId: String, prefs: AppPrefs): String {
        val sections = ShieldFilters.sectionsFor(platformId)
        if (sections.isEmpty()) return ""

        val chunks = mutableListOf<String>()
        for ((_, filters) in sections) {
            for (filter in filters) {
                if (!prefs.isFilterEnabled(filter.id)) continue
                filter.cssAsset?.let { path ->
                    FilterSync.readCss(context, path).takeIf { it.isNotBlank() }?.let(chunks::add)
                }
                if (filter.hasTierToggle && prefs.isFilterAdvance(filter.id)) {
                    filter.advanceCssAsset?.let { path ->
                        FilterSync.readCss(context, path).takeIf { it.isNotBlank() }?.let(chunks::add)
                    }
                }
            }
        }
        if (prefs.hideOpenInAppPrompts) {
            FilterSync.readCss(context, "filters/open_app_prompts/$platformId.css")
                .takeIf { it.isNotBlank() }
                ?.let(chunks::add)
        }
        return chunks.joinToString("\n")
    }

    fun buildDocumentStartScripts(context: Context, platformId: String, prefs: AppPrefs): List<String> {
        val sections = ShieldFilters.sectionsFor(platformId)
        if (sections.isEmpty()) return emptyList()

        val scripts = mutableListOf<String>()
        val css = buildCombinedCss(context, platformId, prefs)
        if (css.isNotBlank()) {
            scripts.add(buildDocumentStartCssScript(css))
        }
        for ((_, filters) in sections) {
            for ((id, _, _, _, _, jsAsset, runAtDocumentStart) in filters) {
                val path = jsAsset ?: continue
                if (!runAtDocumentStart || !prefs.isFilterEnabled(id)) continue
                val source = readAsset(context, path)
                if (source.isBlank()) continue
                val quotedId = JSONObject.quote(id)
                scripts.add("$source\nif (window.__desocialFilters && window.__desocialFilters[$quotedId]) { window.__desocialFilters[$quotedId](true); }")
            }
        }
        return scripts
    }

    private fun buildDocumentStartCssScript(css: String): String {
        val quotedCss = JSONObject.quote(css)
        return """
            (function() {
                var cssText = $quotedCss;
                function apply() {
                    var target = document.head || document.documentElement;
                    if (!target) return false;
                    var el = document.getElementById('$STYLE_ELEMENT_ID');
                    if (!el) {
                        el = document.createElement('style');
                        el.id = '$STYLE_ELEMENT_ID';
                        target.appendChild(el);
                    }
                    el.textContent = cssText;
                    return true;
                }
                if (apply()) return;
                var observer = new MutationObserver(function() {
                    if (apply()) observer.disconnect();
                });
                observer.observe(document, { childList: true, subtree: true });
            })();
        """.trimIndent()
    }

    fun buildFilterScripts(context: Context, platformId: String, prefs: AppPrefs): String {
        val sections = ShieldFilters.sectionsFor(platformId)
        if (sections.isEmpty()) return ""

        val chunks = mutableListOf<String>()
        for ((_, filters) in sections) {
            for ((id, _, _, _, _, jsAsset) in filters) {
                val path = jsAsset ?: continue
                val quotedId = JSONObject.quote(id)
                if (prefs.isFilterEnabled(id)) {
                    val source = readAsset(context, path)
                    if (source.isNotBlank()) {
                        chunks.add(source)
                        chunks.add("if (window.__desocialFilters && window.__desocialFilters[$quotedId]) { window.__desocialFilters[$quotedId](true); }")
                    }
                } else {
                    chunks.add("if (window.__desocialFilters && window.__desocialFilters[$quotedId]) { window.__desocialFilters[$quotedId](false); }")
                }
            }
        }
        return chunks.joinToString("\n")
    }

    fun buildInjectionScript(css: String): String {
        if (css.isBlank()) {
            return """
                (function() {
                    var el = document.getElementById('$STYLE_ELEMENT_ID');
                    if (el) el.remove();
                })();
            """.trimIndent()
        }

        val quotedCss = JSONObject.quote(css)
        return """
            (function() {
                var el = document.getElementById('$STYLE_ELEMENT_ID');
                if (!el) {
                    el = document.createElement('style');
                    el.id = '$STYLE_ELEMENT_ID';
                    (document.head || document.documentElement).appendChild(el);
                }
                el.textContent = $quotedCss;
            })();
        """.trimIndent()
    }

    fun buildContentBlockerScript(
        context: Context,
        enabled: Boolean,
        store: ContentBlockerStore,
    ): String {
        val configJson = store.buildConfigJson(enabled)
        if (!enabled) {
            return "if (window.__desocialContentBlocker) { window.__desocialContentBlocker.sync($configJson); }"
        }
        val source = readAsset(context, "filters/youtube/features/content_blocker.js")
        if (source.isBlank()) return ""
        return "$source\nif (window.__desocialContentBlocker) { window.__desocialContentBlocker.sync($configJson); }"
    }

    fun buildYouTubeChannelWatcherScript(): String {
        return """
            (function() {
                if (window.__desocialChannelWatcher) {
                    window.__desocialChannelWatcher.check(true);
                    return;
                }

                var lastKey = null;

                function getWatchVideoId() {
                    if (location.pathname !== '/watch') return '';
                    try {
                        return new URLSearchParams(location.search).get('v') || '';
                    } catch (e) {
                        var m = location.search.match(/[?&]v=([a-zA-Z0-9_-]{11})/);
                        return m ? m[1] : '';
                    }
                }

                function isVideoPlaying() {
                    var videos = document.querySelectorAll('video');
                    for (var i = 0; i < videos.length; i++) {
                        var v = videos[i];
                        if (!v.paused && !v.ended && v.readyState >= 2) return true;
                    }
                    return false;
                }

                function report(videoId, cid, handle, name, playing, force) {
                    var key = videoId + '|' + cid + '|' + handle + '|' + name + '|' + (playing ? '1' : '0');
                    if (!force && key === lastKey) return;
                    lastKey = key;
                    if (window.DeSocialTimer && typeof window.DeSocialTimer.onChannelChanged === 'function') {
                        window.DeSocialTimer.onChannelChanged(videoId, cid, handle, name, !!playing);
                    }
                }

                function check(force) {
                    var videoId = getWatchVideoId();
                    if (!videoId) {
                        report('', '', '', '', false, force);
                        return;
                    }

                    var cid = '';
                    var handle = '';
                    var name = '';

                    function readUrl(url) {
                        if (!url) return;
                        if (!handle) {
                            var hm = url.match(/\/@([a-zA-Z0-9_.-]+)/);
                            if (hm) handle = '@' + hm[1];
                        }
                        if (!cid) {
                            var cm = url.match(/\/channel\/(UC[a-zA-Z0-9_-]{22})/i);
                            if (cm) cid = cm[1];
                        }
                    }

                    function readPlayerResponse(resp) {
                        if (!resp) return;
                        var vd = resp.videoDetails;
                        if (!vd || vd.videoId !== videoId) return;
                        if (!cid && vd.channelId) cid = String(vd.channelId);
                        if (!name && vd.author) name = String(vd.author);
                        var mf = resp.microformat && resp.microformat.playerMicroformatRenderer;
                        if (mf) {
                            if (!cid && mf.externalChannelId) cid = String(mf.externalChannelId);
                            if (!name && mf.ownerChannelName) name = String(mf.ownerChannelName);
                            readUrl(mf.ownerProfileUrl);
                        }
                    }

                    try {
                        var mp = document.getElementById('movie_player');
                        if (mp) {
                            if (typeof mp.getPlayerResponse === 'function') {
                                readPlayerResponse(mp.getPlayerResponse());
                            }
                            if (!name && typeof mp.getVideoData === 'function') {
                                var vdata = mp.getVideoData();
                                if (vdata && vdata.video_id === videoId && vdata.author) {
                                    name = String(vdata.author);
                                }
                            }
                        }
                    } catch (e) {}

                    try {
                        readPlayerResponse(window.ytInitialPlayerResponse);
                    } catch (e) {}

                    var ownerRoot = document.querySelector(
                        'ytm-slim-owner-renderer, ytm-video-owner-renderer, .slim-owner-icon-and-title, ytd-video-owner-renderer'
                    );
                    if (ownerRoot) {
                        var links = ownerRoot.querySelectorAll('a[href]');
                        for (var i = 0; i < links.length; i++) {
                            readUrl(links[i].getAttribute('href') || '');
                        }
                        if (!name) {
                            var nameEl = ownerRoot.querySelector(
                                '.slim-owner-channel-name, ytm-channel-name, #channel-name, a[href^="/@"], a[href^="/channel/"]'
                            );
                            if (nameEl && nameEl.textContent) {
                                name = nameEl.textContent.trim();
                            }
                        }
                    }

                    report(videoId, cid, handle, name, isVideoPlaying(), force);
                }

                window.__desocialChannelWatcher = { check: check };
                window.addEventListener('state-navigateend', function() { check(false); }, true);
                window.addEventListener('yt-navigate-finish', function() { check(false); }, true);
                window.addEventListener('popstate', function() { check(false); }, true);
                setInterval(function() { check(false); }, 800);
                check(true);
            })();
        """.trimIndent()
    }

    fun buildVideoSpeedScript(enabled: Boolean, speed: Float): String {
        val safeSpeed = String.format(
            Locale.US,
            "%.2f",
            speed.coerceIn(AppPrefs.MIN_VIDEO_SPEED, AppPrefs.MAX_VIDEO_SPEED),
        )
        val speedLabel = JSONObject.quote(AppPrefs.formatVideoSpeed(speed))
        return """
            (function() {
                var STORAGE_KEY = '__desocial_speed_paused';
                var TOAST_ID = 'desocial-speed-toast';
                var HOLD_MS = 450;
                var MOVE_SLOP = 12;
                var LIVE_ENTER_EDGE_SEC = 8;
                var LIVE_EXIT_EDGE_SEC = 15;
                var LIVE_LOW_BUFFER_SEC = 5;
                var LIVE_SAFE_BUFFER_SEC = 10;

                function readPaused() {
                    try { return sessionStorage.getItem(STORAGE_KEY) === '1'; } catch (e) { return false; }
                }

                function writePaused(paused) {
                    try {
                        if (paused) sessionStorage.setItem(STORAGE_KEY, '1');
                        else sessionStorage.removeItem(STORAGE_KEY);
                    } catch (e) {}
                }

                function forEachVideo(root, fn) {
                    if (!root || !root.querySelectorAll) return;
                    if (root.tagName === 'VIDEO') fn(root);
                    var videos = root.querySelectorAll('video');
                    for (var i = 0; i < videos.length; i++) fn(videos[i]);
                    var all = root.querySelectorAll('*');
                    for (var j = 0; j < all.length; j++) {
                        if (all[j].shadowRoot) forEachVideo(all[j].shadowRoot, fn);
                    }
                }

                function getFullscreenElement() {
                    return document.fullscreenElement || document.webkitFullscreenElement || null;
                }

                function pointInRect(rect, x, y) {
                    return rect && rect.width > 40 && rect.height > 40 &&
                        x >= rect.left && x <= rect.right &&
                        y >= rect.top && y <= rect.bottom;
                }

                function hasVideoAtPoint(x, y) {
                    var fs = getFullscreenElement();
                    if (fs && pointInRect(fs.getBoundingClientRect(), x, y)) {
                        return true;
                    }
                    var found = false;
                    forEachVideo(document, function(v) {
                        if (found) return;
                        if (pointInRect(v.getBoundingClientRect(), x, y)) {
                            found = true;
                            return;
                        }
                        var container = v.closest('#player-container-id, #movie_player, .html5-video-player, [data-testid="videoPlayer"], [data-testid="videoComponent"]');
                        if (container && pointInRect(container.getBoundingClientRect(), x, y)) {
                            found = true;
                            return;
                        }
                        var outerPlayer = v.closest('#player-container-id');
                        if (outerPlayer && pointInRect(outerPlayer.getBoundingClientRect(), x, y)) {
                            found = true;
                            return;
                        }
                        var root = v.getRootNode && v.getRootNode();
                        if (root && root.host && pointInRect(root.host.getBoundingClientRect(), x, y)) {
                            found = true;
                        }
                    });
                    return found;
                }

                function getYouTubePlayer(video) {
                    var mp = document.getElementById('movie_player');
                    if (mp && (!video || mp.contains(video))) return mp;
                    return null;
                }

                function isYouTubeAd(video) {
                    if (!video) return false;
                    var player = video.closest('#movie_player, .html5-video-player, #player-container-id') || getYouTubePlayer(video);
                    if (!player) return false;
                    if (player.classList.contains('ad-showing') || player.classList.contains('ad-interrupting')) {
                        return true;
                    }
                    try {
                        if (typeof player.getAdState === 'function' && player.getAdState() === 1) {
                            return true;
                        }
                    } catch (e) {}
                    if (player.querySelector('.ytp-ad-player-overlay, .ytp-ad-player-overlay-layout, .ytp-ad-skip-button-modern, .ytp-skip-ad-button')) {
                        return true;
                    }
                    return false;
                }

                function isLiveVideo(video) {
                    if (!video) return false;
                    if (video.duration === Infinity) return true;
                    try {
                        var mp = getYouTubePlayer(video);
                        if (mp) {
                            if (typeof mp.getVideoData === 'function') {
                                var data = mp.getVideoData();
                                if (data && (data.isLive || data.isWindowedLive || data.isManifestless)) {
                                    return true;
                                }
                            }
                            if (typeof mp.getPlayerResponse === 'function') {
                                var resp = mp.getPlayerResponse();
                                if (resp && resp.videoDetails && resp.videoDetails.isLive) {
                                    return true;
                                }
                            }
                        }
                    } catch (e) {}
                    var player = video.closest('#movie_player, .html5-video-player, #player-container-id');
                    if (player && player.classList.contains('ytp-live')) return true;
                    return false;
                }

                function getBufferedAhead(video) {
                    try {
                        var b = video.buffered;
                        var t = video.currentTime;
                        for (var i = 0; i < b.length; i++) {
                            if (t >= b.start(i) - 0.5 && t <= b.end(i) + 0.5) {
                                return Math.max(0, b.end(i) - t);
                            }
                        }
                        if (b.length > 0) {
                            return Math.max(0, b.end(b.length - 1) - t);
                        }
                    } catch (e) {}
                    return NaN;
                }

                function getBehindLiveEdge(video) {
                    try {
                        var mp = getYouTubePlayer(video);
                        if (mp && typeof mp.getDuration === 'function' && typeof mp.getCurrentTime === 'function') {
                            var mpDur = mp.getDuration();
                            var mpCur = mp.getCurrentTime();
                            if (isFinite(mpDur) && mpDur > 0 && isFinite(mpCur)) {
                                return Math.max(0, mpDur - mpCur);
                            }
                        }
                    } catch (e) {}
                    try {
                        if (video.seekable && video.seekable.length > 0) {
                            var sEnd = video.seekable.end(video.seekable.length - 1);
                            if (isFinite(sEnd) && sEnd > 0) {
                                return Math.max(0, sEnd - video.currentTime);
                            }
                        }
                    } catch (e) {}
                    if (isFinite(video.duration) && video.duration > 0) {
                        return Math.max(0, video.duration - video.currentTime);
                    }
                    return 0;
                }

                function isLiveAtEdge(video) {
                    if (!isLiveVideo(video)) {
                        video.__desocialAtLiveEdge = false;
                        return false;
                    }
                    var behind = getBehindLiveEdge(video);
                    var bufAhead = getBufferedAhead(video);

                    if (video.__desocialAtLiveEdge) {
                        // Stay at 1x until clearly rewound behind the live edge to avoid 1x/2x oscillation.
                        if (behind > LIVE_EXIT_EDGE_SEC && (isNaN(bufAhead) || bufAhead > LIVE_SAFE_BUFFER_SEC)) {
                            video.__desocialAtLiveEdge = false;
                            return false;
                        }
                        return true;
                    }

                    if (behind <= LIVE_ENTER_EDGE_SEC || (!isNaN(bufAhead) && bufAhead <= LIVE_LOW_BUFFER_SEC)) {
                        video.__desocialAtLiveEdge = true;
                        return true;
                    }
                    return false;
                }

                function isEditableTarget(target) {
                    if (!target || !target.tagName) return false;
                    var tag = target.tagName;
                    return tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT' || target.isContentEditable;
                }

                var ctrl = window.__desocialSpeedCtrl;
                if (!ctrl) {
                    ctrl = {
                        enabled: false,
                        speed: $safeSpeed,
                        speedLabel: $speedLabel,
                        paused: false,
                        installed: false,
                        applying: false,
                        holdTimer: null,
                        startX: 0,
                        startY: 0,
                        suppressUntil: 0,
                        toastTimer: null,
                        intervalId: null,
                        seenVideos: typeof WeakSet !== 'undefined' ? new WeakSet() : null
                    };
                    window.__desocialSpeedCtrl = ctrl;
                }

                function showToast(text) {
                    var fs = getFullscreenElement();
                    var host = (fs && fs.tagName !== 'VIDEO') ? fs : (document.body || document.documentElement);
                    if (!host) return;
                    var el = document.getElementById(TOAST_ID);
                    if (!el) {
                        el = document.createElement('div');
                        el.id = TOAST_ID;
                        el.style.cssText = 'position:fixed;top:72px;left:50%;transform:translateX(-50%);' +
                            'background:rgba(20,20,24,0.88);color:#FAFAFA;font-family:sans-serif;' +
                            'font-size:13px;font-weight:600;padding:7px 14px;border-radius:999px;' +
                            'pointer-events:none;z-index:2147483647;opacity:0;transition:opacity 0.18s ease;';
                    }
                    if (el.parentNode !== host) {
                        host.appendChild(el);
                    }
                    el.style.top = fs ? '24px' : '72px';
                    el.textContent = text;
                    el.style.opacity = '1';
                    if (ctrl.toastTimer) clearTimeout(ctrl.toastTimer);
                    ctrl.toastTimer = setTimeout(function() {
                        el.style.opacity = '0';
                    }, 1200);
                }

                function isAnyYouTubeAdPlaying() {
                    var adPlaying = false;
                    forEachVideo(document, function(v) {
                        if (!adPlaying && isYouTubeAd(v)) adPlaying = true;
                    });
                    return adPlaying;
                }

                function setRate(video, rate) {
                    if (Math.abs(video.playbackRate - rate) < 0.01) return;
                    ctrl.applying = true;
                    try { video.playbackRate = rate; } catch (e) {}
                    ctrl.applying = false;
                }

                function effectiveRateFor(video) {
                    if (ctrl.paused) return 1;
                    if (ctrl.speed > 1.0 && isLiveAtEdge(video)) return 1;
                    return ctrl.speed;
                }

                function applyVideoRate(video) {
                    if (isYouTubeAd(video)) {
                        // Leave YouTube ads untouched; only undo our own rate if we sped up this element before the ad.
                        if (video.__desocialRateApplied) {
                            video.__desocialRateApplied = false;
                            setRate(video, 1);
                        }
                        return;
                    }
                    var rate = effectiveRateFor(video);
                    video.__desocialRateApplied = rate !== 1;
                    setRate(video, rate);
                }

                function enforceVideo(video) {
                    if (!ctrl.enabled || ctrl.paused || ctrl.applying) return;
                    applyVideoRate(video);
                }

                function watchVideo(video) {
                    if (ctrl.seenVideos) {
                        if (ctrl.seenVideos.has(video)) return;
                        ctrl.seenVideos.add(video);
                    } else if (video.__desocialWatched) {
                        return;
                    } else {
                        video.__desocialWatched = true;
                    }
                    var onMediaEvent = function() { enforceVideo(video); };
                    video.addEventListener('play', onMediaEvent);
                    video.addEventListener('playing', onMediaEvent);
                    video.addEventListener('loadedmetadata', onMediaEvent);
                    video.addEventListener('ratechange', onMediaEvent);
                    video.addEventListener('waiting', function() {
                        if (!ctrl.enabled || ctrl.paused || ctrl.speed <= 1.0) return;
                        if (isYouTubeAd(video)) return;
                        if (isLiveVideo(video)) {
                            video.__desocialAtLiveEdge = true;
                            video.__desocialRateApplied = false;
                            setRate(video, 1);
                        }
                    });
                    video.addEventListener('timeupdate', function() {
                        if (!ctrl.enabled || ctrl.paused) return;
                        enforceVideo(video);
                    });
                }

                function applyToAll(watch) {
                    forEachVideo(document, function(v) {
                        if (watch) watchVideo(v);
                        applyVideoRate(v);
                    });
                }

                function resetAllToNormal() {
                    forEachVideo(document, function(v) {
                        v.__desocialRateApplied = false;
                        if (!isYouTubeAd(v)) {
                            setRate(v, 1);
                        }
                    });
                }

                function cancelHold() {
                    if (ctrl.holdTimer) {
                        clearTimeout(ctrl.holdTimer);
                        ctrl.holdTimer = null;
                    }
                }

                function install() {
                    if (ctrl.installed) return;
                    ctrl.installed = true;

                    window.addEventListener('touchstart', function(e) {
                        if (!ctrl.enabled || isAnyYouTubeAdPlaying()) return;
                        if (!e.touches || e.touches.length !== 1) {
                            cancelHold();
                            return;
                        }
                        if (isEditableTarget(e.target)) return;
                        var touch = e.touches[0];
                        if (!hasVideoAtPoint(touch.clientX, touch.clientY)) return;

                        cancelHold();
                        ctrl.startX = touch.clientX;
                        ctrl.startY = touch.clientY;
                        ctrl.holdTimer = setTimeout(function() {
                            ctrl.holdTimer = null;
                            if (!ctrl.enabled) return;
                            ctrl.paused = !ctrl.paused;
                            writePaused(ctrl.paused);
                            ctrl.suppressUntil = Date.now() + 500;
                            applyToAll(true);
                            showToast(ctrl.paused ? 'Speed: Original' : 'Speed: ' + ctrl.speedLabel);
                            try { if (navigator.vibrate) navigator.vibrate(25); } catch (err) {}
                        }, HOLD_MS);
                    }, { capture: true, passive: true });

                    window.addEventListener('touchmove', function(e) {
                        if (!ctrl.holdTimer || !e.touches || e.touches.length !== 1) return;
                        var dx = e.touches[0].clientX - ctrl.startX;
                        var dy = e.touches[0].clientY - ctrl.startY;
                        if (dx * dx + dy * dy > MOVE_SLOP * MOVE_SLOP) {
                            cancelHold();
                        }
                    }, { capture: true, passive: true });

                    var onTouchEnd = function() {
                        cancelHold();
                        if (ctrl.enabled && Date.now() < ctrl.suppressUntil) {
                            // Re-apply after release in case the site's native long-press handler resets speed.
                            setTimeout(function() {
                                if (ctrl.enabled) applyToAll(false);
                            }, 60);
                        }
                    };
                    window.addEventListener('touchend', onTouchEnd, { capture: true, passive: true });
                    window.addEventListener('touchcancel', onTouchEnd, { capture: true, passive: true });

                    window.addEventListener('click', function(e) {
                        if (ctrl.enabled && Date.now() < ctrl.suppressUntil) {
                            e.preventDefault();
                            e.stopImmediatePropagation();
                        }
                    }, true);

                    window.addEventListener('contextmenu', function(e) {
                        if (ctrl.enabled && (ctrl.holdTimer !== null || Date.now() < ctrl.suppressUntil)) {
                            e.preventDefault();
                            e.stopImmediatePropagation();
                        }
                    }, true);

                    if (typeof MutationObserver !== 'undefined') {
                        var root = document.documentElement || document;
                        if (root) {
                            var observer = new MutationObserver(function(mutations) {
                                if (!ctrl.enabled) return;
                                for (var i = 0; i < mutations.length; i++) {
                                    var added = mutations[i].addedNodes;
                                    for (var j = 0; j < added.length; j++) {
                                        var node = added[j];
                                        if (node.nodeType !== 1) continue;
                                        forEachVideo(node, function(v) {
                                            watchVideo(v);
                                            if (!ctrl.paused) applyVideoRate(v);
                                        });
                                    }
                                }
                            });
                            observer.observe(root, { childList: true, subtree: true });
                        }
                    }
                }

                var nextEnabled = $enabled;
                if (!nextEnabled) {
                    var wasEnabled = ctrl.enabled;
                    ctrl.enabled = false;
                    ctrl.paused = false;
                    cancelHold();
                    writePaused(false);
                    if (ctrl.intervalId) {
                        clearInterval(ctrl.intervalId);
                        ctrl.intervalId = null;
                    }
                    if (wasEnabled) {
                        resetAllToNormal();
                    }
                    return;
                }

                var newlyEnabled = !ctrl.enabled;
                var wasInstalled = ctrl.installed;
                ctrl.enabled = true;
                ctrl.speed = $safeSpeed;
                ctrl.speedLabel = $speedLabel;

                if (!wasInstalled) {
                    ctrl.paused = readPaused();
                    install();
                } else if (newlyEnabled) {
                    ctrl.paused = false;
                    writePaused(false);
                }

                if (!ctrl.intervalId) {
                    ctrl.intervalId = setInterval(function() {
                        if (!ctrl.enabled || ctrl.paused) return;
                        applyToAll(true);
                    }, 1000);
                }

                if (!ctrl.paused) {
                    applyToAll(true);
                } else {
                    forEachVideo(document, watchVideo);
                }
            })();
        """.trimIndent()
    }

    private fun readAsset(context: Context, assetPath: String): String {
        return try {
            context.assets.open(assetPath).bufferedReader().use { it.readText() }
        } catch (_: Exception) {
            ""
        }
    }
}
