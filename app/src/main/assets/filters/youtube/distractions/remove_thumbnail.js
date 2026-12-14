(function() {
    window.__desocialFilters = window.__desocialFilters || {};
    if (window.__desocialFilters['yt_remove_thumbnail']) return;

    var ATTR = 'data-desocial-clean-thumb';
    var enabled = false;
    var observer = null;
    var throttleTimer = null;
    var validFrames = new Set();
    var invalidFrames = new Set();
    var pendingProbes = new Set();

    var THUMB_SELECTOR =
        'a[href*="watch"] img, ' +
        'a[href*="/shorts/"] img, ' +
        'ytm-media-item img, ' +
        'ytm-video-with-context-renderer img, ' +
        'ytm-compact-video-renderer img, ' +
        'ytm-rich-item-renderer img, ' +
        'yt-thumbnail-view-model img, ' +
        'a.media-item-thumbnail-container img, ' +
        '.video-thumbnail-container-compact img, ' +
        '.yt-lockup-view-model__content-image img, ' +
        'ytd-rich-item-renderer img, ' +
        'ytd-video-renderer img, ' +
        'ytd-compact-video-renderer img, ' +
        'ytd-thumbnail img, ' +
        'a#thumbnail img';

    var AVATAR_SELECTOR =
        '#avatar, #avatar-section, yt-img-shadow#avatar, .channel-avatar, ' +
        'ytm-channel-avatar, #channel-thumbnail, #avatar-link, yt-avatar-shape, ' +
        '.yt-spec-avatar-shape, .channel-thumbnail-icon, ytm-profile-icon, ' +
        '.media-channel, a[href^="/@"], a[href^="/channel/"]';

    var CARD_SELECTOR =
        'ytm-media-item, ytm-video-with-context-renderer, ytm-compact-video-renderer, ' +
        'ytm-rich-item-renderer, .yt-lockup-view-model, ytd-video-renderer, ' +
        'ytd-rich-item-renderer, ytd-compact-video-renderer, ytd-grid-video-renderer';

    var PLAYLIST_SELECTOR =
        'ytm-playlist-video-renderer, ytm-playlist-panel-video-renderer, ' +
        'ytm-playlist-renderer, ytm-playlist-panel-renderer, ' +
        'ytd-playlist-video-renderer, ytd-playlist-panel-video-renderer, ' +
        'ytd-playlist-renderer, ytd-grid-playlist-renderer, ' +
        'ytd-playlist-panel-renderer, #playlist-items, .playlist-video, [is-playlist-video]';

    var LIVE_BADGE_SELECTOR =
        '.badge-style-type-live-now, [overlay-style="LIVE"], [overlay-style="UPCOMING"], ' +
        '.badge-shape-wiz--thumbnail-live, .badge-shape-wiz--live, ' +
        '.yt-badge-shape--thumbnail-live, ' +
        'ytd-thumbnail-overlay-time-status-renderer[aria-label*="LIVE"], ' +
        'ytd-thumbnail-overlay-time-status-renderer[aria-label*="Live"]';

    function isEligiblePage() {
        var path = (window.location.pathname || '').toLowerCase();
        if (path.indexOf('/feed/subscriptions') === 0) return false;
        if (path.indexOf('/@') === 0 || path.indexOf('/channel/') === 0 ||
            path.indexOf('/c/') === 0 || path.indexOf('/user/') === 0) return false;
        if (path.indexOf('/playlist') === 0) return false;
        return true;
    }

    function extractVideoId(str) {
        if (!str) return null;
        var m = str.match(/(?:[?&]v=|\/watch\?v=|\/shorts\/|\/embed\/|youtu\.be\/)([a-zA-Z0-9_-]{11})/);
        if (m && m[1]) return m[1];
        var imgMatch = str.match(/\/(?:vi|vi_webp)\/([a-zA-Z0-9_-]{11})\//);
        return imgMatch && imgMatch[1] ? imgMatch[1] : null;
    }

    function isLiveCard(img) {
        var card = img.closest(CARD_SELECTOR);
        if (!card) return false;
        if (card.querySelector(LIVE_BADGE_SELECTOR)) return true;

        var badges = card.querySelectorAll('.badge-shape-wiz, yt-badge-shape, ytd-badge-supported-renderer, .yt-badge, .badge');
        for (var i = 0; i < badges.length; i++) {
            var txt = (badges[i].textContent || '').trim().toUpperCase();
            if (txt === 'LIVE' || txt === 'UPCOMING' || txt === 'PREMIERE') return true;
        }

        var meta = card.querySelector('#metadata-line, .ytm-badge-and-byline-renderer, .media-item-metadata, ytd-video-meta-block');
        if (meta && /watching|waiting|streamed|premiere/i.test(meta.textContent || '')) return true;

        return /streamed\s+\d+|live\s+now|premieres\s+in/i.test(card.textContent || '');
    }

    function isPlaylistCard(img) {
        if (img.closest(PLAYLIST_SELECTOR)) return true;
        if (img.closest('a[href*="list="], a[href*="/playlist"]')) return true;
        var card = img.closest(CARD_SELECTOR);
        return !!(card && card.querySelector('a[href*="list="], a[href*="/playlist"]'));
    }

    function clearImage(img) {
        if (!img.hasAttribute(ATTR)) return;
        img.style.removeProperty('content');
        img.style.removeProperty('object-fit');
        img.removeAttribute(ATTR);
    }

    function applyFrame(img, videoId) {
        var frameUrl = 'https://i.ytimg.com/vi/' + videoId + '/hq2.jpg';
        img.setAttribute(ATTR, videoId);
        img.style.setProperty('content', 'url("' + frameUrl + '")', 'important');
        img.style.setProperty('object-fit', 'cover', 'important');
    }

    function restoreAll() {
        var images = document.querySelectorAll('img[' + ATTR + ']');
        for (var i = 0; i < images.length; i++) {
            clearImage(images[i]);
        }
    }

    function scheduleProcess() {
        if (!enabled || throttleTimer) return;
        throttleTimer = setTimeout(function() {
            throttleTimer = null;
            processThumbnails();
        }, 100);
    }

    function probeFrame(videoId) {
        if (pendingProbes.has(videoId)) return;
        pendingProbes.add(videoId);

        var probe = new Image();
        probe.onload = function() {
            pendingProbes.delete(videoId);
            // YouTube serves a 120x90 grey placeholder when hq2.jpg does not exist.
            if (probe.naturalWidth <= 120 || probe.naturalHeight <= 90) {
                invalidFrames.add(videoId);
                return;
            }
            validFrames.add(videoId);
            if (enabled) scheduleProcess();
        };
        probe.onerror = function() {
            pendingProbes.delete(videoId);
            invalidFrames.add(videoId);
        };
        probe.src = 'https://i.ytimg.com/vi/' + videoId + '/hq2.jpg';
    }

    function processThumbnails() {
        if (!enabled) return;
        if (!isEligiblePage()) {
            restoreAll();
            return;
        }

        var images = document.querySelectorAll(THUMB_SELECTOR);
        for (var i = 0; i < images.length; i++) {
            var img = images[i];
            if (img.closest(AVATAR_SELECTOR)) {
                clearImage(img);
                continue;
            }

            var anchor = img.closest('a[href*="watch"], a[href*="/shorts/"]');
            var videoId = anchor ? extractVideoId(anchor.getAttribute('href')) : null;
            if (!videoId) {
                var card = img.closest(CARD_SELECTOR);
                if (card) {
                    var cardAnchor = card.querySelector('a[href*="watch"], a[href*="/shorts/"]');
                    if (cardAnchor) videoId = extractVideoId(cardAnchor.getAttribute('href'));
                }
            }
            if (!videoId) {
                videoId = extractVideoId(img.currentSrc || img.src || img.getAttribute('data-src'));
            }
            if (!videoId) {
                clearImage(img);
                continue;
            }

            if (isLiveCard(img)) {
                invalidFrames.add(videoId);
                clearImage(img);
                continue;
            }

            if (isPlaylistCard(img) || invalidFrames.has(videoId)) {
                clearImage(img);
                continue;
            }

            if (validFrames.has(videoId)) {
                if (img.getAttribute(ATTR) !== videoId || !img.style.content) {
                    applyFrame(img, videoId);
                }
                continue;
            }

            // Clear stale override if YouTube recycled this img element for a different video.
            if (img.getAttribute(ATTR) && img.getAttribute(ATTR) !== videoId) {
                clearImage(img);
            }
            probeFrame(videoId);
        }
    }

    function onNavigate() {
        if (enabled) scheduleProcess();
    }

    window.__desocialFilters['yt_remove_thumbnail'] = function(nextEnabled) {
        enabled = !!nextEnabled;
        if (enabled) {
            processThumbnails();
            if (!observer && (document.body || document.documentElement)) {
                observer = new MutationObserver(function(mutations) {
                    for (var i = 0; i < mutations.length; i++) {
                        var m = mutations[i];
                        if ((m.type === 'childList' && m.addedNodes.length > 0) ||
                            (m.type === 'attributes' && (m.attributeName === 'src' || m.attributeName === 'data-src' || m.attributeName === 'href'))) {
                            scheduleProcess();
                            break;
                        }
                    }
                });
                observer.observe(document.body || document.documentElement, {
                    childList: true,
                    subtree: true,
                    attributes: true,
                    attributeFilter: ['src', 'data-src', 'href']
                });
                window.addEventListener('popstate', onNavigate);
                window.addEventListener('yt-navigate-finish', onNavigate);
            }
        } else {
            if (observer) {
                observer.disconnect();
                observer = null;
            }
            if (throttleTimer) {
                clearTimeout(throttleTimer);
                throttleTimer = null;
            }
            window.removeEventListener('popstate', onNavigate);
            window.removeEventListener('yt-navigate-finish', onNavigate);
            restoreAll();
        }
    };
})();
