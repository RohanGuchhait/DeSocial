/*
 * DeSocial - YouTube Content Blocker Engine (Channels, Videos & Titles)
 *
 * Portions derived from BlockTube (https://github.com/amitbl/blocktube)
 * Copyright (c) amitbl
 *
 * Modified for DeSocial on 2026-11-30: added title keyword blocking and Android WebView bridge.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

(function() {
    if (window.__desocialContentBlocker) return;

    var masterEnabled = false;
    var blockedChannels = [];
    var blockedVideos = [];
    var blockedTitles = [];
    var videoChannelCache = new Map();
    var observer = null;
    var throttleTimer = null;

    var CONTENT_CARD_SELECTORS = [
        'ytd-rich-item-renderer',
        'ytd-video-renderer',
        'ytd-compact-video-renderer',
        'ytd-grid-video-renderer',
        'ytd-reel-item-renderer',
        'ytd-channel-renderer',
        'ytd-playlist-renderer',
        'ytd-compact-playlist-renderer',
        'ytd-radio-renderer',
        'ytd-compact-radio-renderer',
        'yt-lockup-view-model',
        'channel-renderer-view-model',
        'yt-channel-renderer-view-model',
        'a.ytp-suggestion-set',
        'a.ytp-videowall-still',
        'ytm-rich-item-renderer',
        'ytm-compact-channel-renderer',
        'ytm-channel-renderer',
        'ytm-media-item',
        'ytm-compact-video-renderer',
        'ytm-video-with-context-renderer',
        'ytm-reel-item-renderer',
        'ytm-shorts-lockup-view-model',
        'ytm-playlist-renderer',
        'ytm-compact-playlist-renderer',
        'ytm-radio-renderer',
        'ytm-lockup-view-model',
        'lockup-view-model',
        '.ytm-lockup-view-model'
    ].join(', ');

    function extractVideoId(str) {
        if (!str) return null;
        var trimmed = String(str).trim();
        if (/^[a-zA-Z0-9_-]{11}$/.test(trimmed)) return trimmed;
        var m = trimmed.match(/(?:[?&]v=|\/watch\?v=|\/shorts\/|\/embed\/|youtu\.be\/)([a-zA-Z0-9_-]{11})/);
        if (m && m[1]) return m[1];
        var imgMatch = trimmed.match(/\/(?:vi|vi_webp)\/([a-zA-Z0-9_-]{11})\//);
        return imgMatch && imgMatch[1] ? imgMatch[1] : null;
    }

    function ensureBlockerStyles() {
        var styleId = 'declutter-content-blocker-style';
        var style = document.getElementById(styleId);
        if (!style) {
            style = document.createElement('style');
            style.id = styleId;
            var target = document.head || document.documentElement;
            if (target) target.appendChild(style);
        }
        style.textContent =
            '.declutter-content-blocked,' +
            'ytm-video-with-context-renderer:has(.declutter-content-blocked),' +
            'ytm-compact-video-renderer:has(.declutter-content-blocked),' +
            'ytm-rich-item-renderer:has(.declutter-content-blocked),' +
            'ytd-rich-item-renderer:has(.declutter-content-blocked),' +
            'ytd-video-renderer:has(.declutter-content-blocked),' +
            'ytd-compact-video-renderer:has(.declutter-content-blocked),' +
            'yt-lockup-view-model:has(.declutter-content-blocked),' +
            'ytm-item-section-renderer:has(> lazy-list > ytm-video-with-context-renderer.declutter-content-blocked:only-child),' +
            'ytm-item-section-renderer:has(> ytm-video-with-context-renderer.declutter-content-blocked:only-child),' +
            'ytm-item-section-renderer:has(> lazy-list > .declutter-content-blocked:only-child),' +
            'ytm-item-section-renderer:has(> .declutter-content-blocked:only-child) {' +
            '  display: none !important;' +
            '}' +
            'html[data-declutter-blocker-enabled="false"] [data-declutter-action],' +
            'html[data-declutter-blocker-enabled="false"] .declutter-block-btn,' +
            'html[data-declutter-blocker-enabled="false"] ytd-menu-service-item-renderer[data-declutter-action],' +
            'html[data-declutter-blocker-enabled="false"] yt-list-item-view-model[data-declutter-action],' +
            'html[data-declutter-blocker-enabled="false"] ytm-menu-service-item-renderer[data-declutter-action],' +
            'html[data-declutter-blocker-enabled="false"] ytm-menu-navigation-item-renderer[data-declutter-action],' +
            'html[data-declutter-blocker-enabled="false"] ytm-menu-item[data-declutter-action],' +
            'html[data-declutter-blocker-enabled="false"] tp-yt-paper-item:has(.declutter-block-btn),' +
            'html[data-declutter-blocker-enabled="false"] yt-list-item-view-model:has(.declutter-block-btn) {' +
            '  display: none !important;' +
            '}';
    }

    function updateBlockerState(enabled) {
        masterEnabled = !!enabled;
        if (document.documentElement) {
            document.documentElement.setAttribute('data-declutter-blocker-enabled', masterEnabled ? 'true' : 'false');
        }
        window.postMessage({ from: 'DECLUTTER_CONTENT', type: 'setBlockerState', enabled: masterEnabled }, '*');
    }

    function isCurrentChannelPageOf(entry) {
        if (!entry) return false;
        var p = (window.location.pathname || '').toLowerCase();
        var cid = (entry.channelId || '').toLowerCase();
        var handle = (entry.handle || '').toLowerCase();
        var id = (entry.id || '').toLowerCase();
        if (handle && p.indexOf('/' + (handle.charAt(0) === '@' ? handle : '@' + handle)) === 0) return true;
        if (cid && p.indexOf('/channel/' + cid) === 0) return true;
        if (id.indexOf('@') === 0 && p.indexOf('/' + id) === 0) return true;
        if (id.indexOf('uc') === 0 && p.indexOf('/channel/' + id) === 0) return true;
        return false;
    }

    function extractCardVideoId(card) {
        if (!card) return null;
        if (card.matches && card.matches('a[href*="watch"], a[href*="/shorts/"], a[href*="youtu.be/"]')) {
            var direct = extractVideoId(card.getAttribute('href') || '');
            if (direct) return direct;
        }
        var dVid = card.getAttribute('data-video-id') || (card.dataset && card.dataset.videoId);
        if (dVid) return dVid;

        var links = card.querySelectorAll('a[href*="watch"], a[href*="/shorts/"], a[href*="youtu.be/"]');
        for (var i = 0; i < links.length; i++) {
            if (links[i] !== card && links[i].closest(CONTENT_CARD_SELECTORS) !== card) continue;
            var vid = extractVideoId(links[i].getAttribute('href') || '');
            if (vid) return vid;
        }

        var imgs = card.querySelectorAll('img');
        for (var j = 0; j < imgs.length; j++) {
            if (imgs[j] !== card && imgs[j].closest(CONTENT_CARD_SELECTORS) !== card) continue;
            var src = imgs[j].currentSrc || imgs[j].src || imgs[j].getAttribute('data-src') || '';
            var ivid = extractVideoId(src);
            if (ivid) return ivid;
        }
        return null;
    }

    function extractCardTitle(card) {
        if (!card) return '';
        var titleSelectors =
            'h3, h4, #video-title, .media-item-headline, .compact-media-item-headline, ' +
            '.yt-lockup-metadata-view-model__title, a#video-title-link, ' +
            '.shortsLockupViewModelHostMetadataTitle, .reel-item-endpoint';
        var el = card.querySelector(titleSelectors);
        if (el) {
            var t = (el.getAttribute('title') || el.textContent || '').trim();
            if (t) return t;
        }
        var link = card.querySelector('a[title]');
        if (link) {
            var lt = (link.getAttribute('title') || '').trim();
            if (lt) return lt;
        }
        return '';
    }

    function extractCardChannelData(card) {
        var handles = new Set();
        var channelIds = new Set();
        var customUrls = new Set();
        var names = new Set();
        if (!card) return { handles: handles, channelIds: channelIds, customUrls: customUrls, names: names };

        var vId = extractCardVideoId(card);
        if (vId && videoChannelCache.has(vId)) {
            var cached = videoChannelCache.get(vId);
            if (cached.channelId && cached.channelId.indexOf('UC') === 0) channelIds.add(cached.channelId);
            if (cached.channelHandle) {
                var ch = cached.channelHandle.toLowerCase();
                handles.add(ch.charAt(0) === '@' ? ch : '@' + ch);
            }
            if (cached.channelName && cached.channelName.trim()) {
                names.add(cached.channelName.trim().toLowerCase());
            }
        }

        var stampedVid = card.getAttribute('data-declutter-video-id');
        if (!stampedVid || !vId || stampedVid === vId) {
            var attrs = [card].concat(Array.from(card.querySelectorAll(
                '[data-declutter-channel-id], [data-declutter-channel-handle], [data-declutter-channel-name], ' +
                '[channel-id], [data-channel-id], [browse-id], [data-browse-id]'
            )));
            for (var i = 0; i < attrs.length; i++) {
                var el = attrs[i];
                if (el !== card && el.closest(CONTENT_CARD_SELECTORS) !== card) continue;
                var cid = el.getAttribute('data-declutter-channel-id') || el.getAttribute('channel-id') ||
                    el.getAttribute('data-channel-id') || el.getAttribute('browse-id') || el.getAttribute('data-browse-id');
                if (cid && cid.indexOf('UC') === 0) channelIds.add(cid);
                else if (cid && cid.charAt(0) === '@') handles.add(cid.toLowerCase());

                var h = el.getAttribute('data-declutter-channel-handle');
                if (h) handles.add(h.charAt(0) === '@' ? h.toLowerCase() : '@' + h.toLowerCase());

                var n = el.getAttribute('data-declutter-channel-name');
                if (n && n.trim()) names.add(n.trim().toLowerCase());
            }
        }

        var links = card.matches('a[href]') ? [card].concat(Array.from(card.querySelectorAll('a[href]'))) : Array.from(card.querySelectorAll('a[href]'));
        for (var j = 0; j < links.length; j++) {
            var a = links[j];
            if (a !== card && a.closest(CONTENT_CARD_SELECTORS) !== card) continue;
            var href = a.getAttribute('href') || '';
            var hMatch = href.match(/\/@([a-zA-Z0-9_.-]+)(?:[/?#]|$)/i);
            if (hMatch) handles.add('@' + hMatch[1].toLowerCase());
            var cMatch = href.match(/\/channel\/([a-zA-Z0-9_-]+)(?:[/?#]|$)/i);
            if (cMatch) channelIds.add(cMatch[1]);
            var uMatch = href.match(/\/(?:c|user)\/([a-zA-Z0-9_.-]+)(?:[/?#]|$)/i);
            if (uMatch) customUrls.add(uMatch[1].toLowerCase());
        }

        var bylines = card.querySelectorAll(
            'ytd-channel-name, #channel-name, .ytm-badge-and-byline-renderer, ytm-badge-and-byline-renderer, ' +
            '#byline-container, #byline, .media-channel, .compact-media-item-byline, .media-item-byline, ' +
            'ytm-video-with-context-renderer .subhead, ytm-channel-name, .slim-owner-icon-and-title, ' +
            'yt-lockup-byline-view-model, yt-content-metadata-view-model, ' +
            '.yt-lockup-metadata-view-model, .yt-content-metadata-view-model__metadata-row, .yt-core-attributed-string'
        );
        for (var k = 0; k < bylines.length; k++) {
            var b = bylines[k];
            if (b !== card && b.closest(CONTENT_CARD_SELECTORS) !== card) continue;
            var linkEl = b.querySelector('a');
            var raw = linkEl ? (linkEl.textContent || '') : ((b.querySelector('span, .ytm-badge-and-byline-item-byline') || b).textContent || '');
            var clean = raw.split(/[•·|\n]/)[0].replace(/[✔✓]/g, '').trim().toLowerCase();
            if (clean.length > 1 &&
                !/^\d+(\.\d+)?[kmb]?\s+views$/i.test(clean) &&
                !/^\d+\s+(sec|min|hour|day|week|month|year)s?\s+ago$/i.test(clean)) {
                names.add(clean);
                var noSpace = clean.replace(/\s+/g, '');
                if (noSpace.length > 1) handles.add('@' + noSpace);
            }
        }

        return { handles: handles, channelIds: channelIds, customUrls: customUrls, names: names };
    }

    function isChannelMatch(channelData) {
        if (!blockedChannels.length) return null;
        for (var i = 0; i < blockedChannels.length; i++) {
            var item = blockedChannels[i];
            var val = (item.id || '').toLowerCase();
            var cid = (item.channelId || (val.indexOf('uc') === 0 ? val : '')).toLowerCase();
            var handle = (item.handle || (val.charAt(0) === '@' ? val : '')).toLowerCase();
            var name = (item.name || (item.display && item.display.charAt(0) !== '@' && item.display.indexOf('UC') !== 0 ? item.display : '')).toLowerCase();

            if (cid && cid.indexOf('uc') === 0) {
                var matchedCid = false;
                channelData.channelIds.forEach(function(c) { if (c.toLowerCase() === cid) matchedCid = true; });
                if (matchedCid) return item;
            }
            if (handle) {
                var cleanH = handle.charAt(0) === '@' ? handle : '@' + handle;
                var noAt = cleanH.slice(1);
                if (channelData.handles.has(cleanH) || channelData.customUrls.has(noAt)) return item;
                var matchedH = false;
                channelData.names.forEach(function(n) {
                    if (n === noAt || n === cleanH || n.replace(/\s+/g, '') === noAt) matchedH = true;
                });
                if (matchedH) return item;
            }
            if (name && name.length > 1) {
                var noSpace = name.replace(/\s+/g, '');
                if (channelData.customUrls.has(name) || channelData.customUrls.has(noSpace) || channelData.handles.has('@' + noSpace)) return item;
                var matchedN = false;
                channelData.names.forEach(function(n) {
                    if (n === name || n.replace(/\s+/g, '') === noSpace) matchedN = true;
                });
                if (matchedN) return item;
            }
        }
        return null;
    }

    function isVideoMatch(videoId) {
        if (!videoId || !blockedVideos.length) return null;
        for (var i = 0; i < blockedVideos.length; i++) {
            if (blockedVideos[i].videoId === videoId) return blockedVideos[i];
        }
        return null;
    }

    function isTitleMatch(title) {
        if (!title || !blockedTitles.length) return null;
        var lower = title.toLowerCase();
        for (var i = 0; i < blockedTitles.length; i++) {
            var kw = blockedTitles[i];
            if (kw && lower.indexOf(kw.toLowerCase()) !== -1) return kw;
        }
        return null;
    }

    function clearBlockedElement(el) {
        el.classList.remove('declutter-content-blocked');
        delete el.dataset.declutterBlockedReason;
        delete el.dataset.declutterBlockedShelf;
        if (el.style.display === 'none') el.style.removeProperty('display');
        el.removeAttribute('is-dismissed');
    }

    function processContentBlocker() {
        ensureBlockerStyles();

        if (!masterEnabled) {
            var allBlocked = document.querySelectorAll('.declutter-content-blocked, [data-declutter-blocked-reason], [data-declutter-blocked-shelf]');
            for (var b = 0; b < allBlocked.length; b++) clearBlockedElement(allBlocked[b]);
            return;
        }

        var cards = document.querySelectorAll(CONTENT_CARD_SELECTORS);
        for (var i = 0; i < cards.length; i++) {
            var card = cards[i];
            var reason = null;

            if (blockedChannels.length) {
                var chData = extractCardChannelData(card);
                var matchedCh = isChannelMatch(chData);
                if (matchedCh && !isCurrentChannelPageOf(matchedCh)) {
                    reason = 'channel:' + matchedCh.display;
                }
            }

            if (!reason && blockedVideos.length) {
                var vid = extractCardVideoId(card);
                if (vid && isVideoMatch(vid)) reason = 'video:' + vid;
            }

            if (!reason && blockedTitles.length) {
                var title = extractCardTitle(card);
                var matchedKw = isTitleMatch(title);
                if (matchedKw) reason = 'title:' + matchedKw;
            }

            var outer = card.closest('ytm-video-with-context-renderer, ytm-compact-video-renderer, ytm-rich-item-renderer, ytd-rich-item-renderer, ytd-video-renderer, ytd-compact-video-renderer, yt-lockup-view-model');
            if (reason) {
                card.classList.add('declutter-content-blocked');
                card.dataset.declutterBlockedReason = reason;
                if (outer && outer !== card) {
                    outer.classList.add('declutter-content-blocked');
                    outer.dataset.declutterBlockedReason = reason;
                }
            } else if (card.classList.contains('declutter-content-blocked') || card.dataset.declutterBlockedReason) {
                clearBlockedElement(card);
                if (outer && outer !== card && !outer.querySelector('.declutter-content-blocked')) {
                    clearBlockedElement(outer);
                }
            }
        }

        var shelves = document.querySelectorAll('ytd-shelf-renderer, ytm-shelf-renderer, ytd-reel-shelf-renderer, grid-shelf-view-model, ytm-item-section-renderer');
        for (var s = 0; s < shelves.length; s++) {
            var shelf = shelves[s];
            var items = shelf.querySelectorAll('ytm-video-with-context-renderer, ytm-compact-video-renderer, ytm-media-item, ytm-rich-item-renderer, ytd-rich-item-renderer, ytd-video-renderer, ytd-grid-video-renderer, ytd-reel-item-renderer');
            if (items.length > 0) {
                var allHidden = true;
                for (var k = 0; k < items.length; k++) {
                    if (!items[k].classList.contains('declutter-content-blocked') && !items[k].closest('.declutter-content-blocked')) {
                        allHidden = false;
                        break;
                    }
                }
                if (allHidden) {
                    shelf.classList.add('declutter-content-blocked');
                    shelf.dataset.declutterBlockedShelf = 'true';
                } else if (shelf.dataset.declutterBlockedShelf) {
                    clearBlockedElement(shelf);
                }
            }
        }
    }

    function scheduleProcess() {
        if (!masterEnabled || throttleTimer) return;
        throttleTimer = setTimeout(function() {
            throttleTimer = null;
            processContentBlocker();
        }, 100);
    }

    function showToast(message) {
        var el = document.getElementById('desocial-blocker-toast');
        if (!el) {
            el = document.createElement('div');
            el.id = 'desocial-blocker-toast';
            el.style.cssText = 'position:fixed;bottom:24px;left:50%;transform:translateX(-50%);' +
                'background:rgba(20,20,24,0.92);color:#FAFAFA;font-family:sans-serif;' +
                'font-size:13px;font-weight:600;padding:8px 16px;border-radius:999px;' +
                'pointer-events:none;z-index:2147483647;opacity:0;transition:opacity 0.18s ease;';
            (document.body || document.documentElement).appendChild(el);
        }
        el.textContent = message;
        el.style.opacity = '1';
        clearTimeout(el.__hideTimer);
        el.__hideTimer = setTimeout(function() {
            el.style.opacity = '0';
        }, 2000);
    }

    function handleContextBlock(blockData) {
        if (!blockData || !masterEnabled) return;
        var type = blockData.type;
        var info = blockData.info || {};

        if (type === 'channel') {
            var channelId = (info.id || '').trim();
            var channelHandle = (info.handle || '').trim();
            var channelName = (info.name || '').trim();
            if (!channelId && !channelHandle && !channelName) {
                showToast('Could not resolve channel');
                return;
            }
            if (channelId.indexOf('http') === 0) {
                var cMatch = channelId.match(/\/channel\/(UC[a-zA-Z0-9_-]{22})/i);
                var hMatch = channelId.match(/\/@([a-zA-Z0-9_.-]+)/i);
                if (cMatch) channelId = cMatch[1];
                else if (hMatch && !channelHandle) channelHandle = '@' + hMatch[1];
            }
            if (channelId.charAt(0) === '@' && !channelHandle) channelHandle = channelId;

            var display = channelHandle
                ? (channelHandle.charAt(0) === '@' ? channelHandle : '@' + channelHandle)
                : (channelName ? '@' + channelName.toLowerCase().replace(/\s+/g, '') : channelId);
            if (!display || display === '@unknown') return;

            var isUc = channelId.indexOf('UC') === 0 && channelId.length === 24;
            var entry = {
                id: isUc ? channelId : display.toLowerCase(),
                display: display,
                channelId: isUc ? channelId : '',
                handle: display.charAt(0) === '@' ? display : '',
                name: channelName,
                _localAddedAt: Date.now()
            };
            blockedChannels.unshift(entry);
            processContentBlocker();
            showToast('Blocked ' + display);
            try {
                if (window.DeSocialBlocker && typeof window.DeSocialBlocker.onBlockChannel === 'function') {
                    window.DeSocialBlocker.onBlockChannel(JSON.stringify(entry));
                }
            } catch (e) {}
        } else if (type === 'video') {
            var vid = extractVideoId(info.id || info.videoId || '');
            if (!vid) return;
            var title = (info.title || info.name || '').trim();
            var vEntry = { videoId: vid, title: title, _localAddedAt: Date.now() };
            blockedVideos.unshift(vEntry);
            processContentBlocker();
            showToast('Video blocked');
            try {
                if (window.DeSocialBlocker && typeof window.DeSocialBlocker.onBlockVideo === 'function') {
                    window.DeSocialBlocker.onBlockVideo(vid, title);
                }
            } catch (e) {}
        }
    }

    window.addEventListener('message', function(event) {
        if (event.source !== window || !event.data || event.data.from !== 'DECLUTTER_PAGE') return;
        if (event.data.type === 'contextBlockData') {
            handleContextBlock(event.data.data);
        } else if (event.data.type === 'videoChannelMapUpdate' && Array.isArray(event.data.data)) {
            for (var i = 0; i < event.data.data.length; i++) {
                var pair = event.data.data[i];
                if (pair && pair[0] && pair[1]) videoChannelCache.set(pair[0], pair[1]);
            }
            if (masterEnabled) scheduleProcess();
        }
    });

    function startObserver() {
        if (observer || !(document.body || document.documentElement)) return;
        observer = new MutationObserver(function(mutations) {
            if (!masterEnabled) return;
            for (var i = 0; i < mutations.length; i++) {
                if (mutations[i].type === 'childList' && mutations[i].addedNodes.length > 0) {
                    scheduleProcess();
                    break;
                }
            }
        });
        observer.observe(document.body || document.documentElement, { childList: true, subtree: true });
    }

    window.__desocialContentBlocker = {
        sync: function(config) {
            if (!config) return;
            var now = Date.now();
            var nextChannels = Array.isArray(config.channels) ? config.channels.slice() : [];
            var nextVideos = Array.isArray(config.videos) ? config.videos.slice() : [];

            // Preserve items just blocked via 3-dot menu if a stale sync arrives before Android finishes saving.
            for (var i = 0; i < blockedChannels.length; i++) {
                var ch = blockedChannels[i];
                if (ch._localAddedAt && (now - ch._localAddedAt) < 2000) {
                    var chExists = nextChannels.some(function(c) {
                        return (c.id && ch.id && c.id.toLowerCase() === ch.id.toLowerCase()) ||
                            (c.display && ch.display && c.display.toLowerCase() === ch.display.toLowerCase());
                    });
                    if (!chExists) nextChannels.unshift(ch);
                }
            }
            for (var j = 0; j < blockedVideos.length; j++) {
                var v = blockedVideos[j];
                if (v._localAddedAt && (now - v._localAddedAt) < 2000) {
                    var vExists = nextVideos.some(function(item) { return item.videoId === v.videoId; });
                    if (!vExists) nextVideos.unshift(v);
                }
            }

            blockedChannels = nextChannels;
            blockedVideos = nextVideos;
            blockedTitles = Array.isArray(config.titles) ? config.titles : [];
            updateBlockerState(config.enabled === true);
            ensureBlockerStyles();
            if (masterEnabled) startObserver();
            processContentBlocker();
        }
    };
})();
