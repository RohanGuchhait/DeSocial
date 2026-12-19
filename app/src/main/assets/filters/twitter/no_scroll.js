(function() {
    window.__desocialFilters = window.__desocialFilters || {};
    if (window.__desocialFilters['tw_no_scroll']) return;

    var STYLE_ID = 'desocial-tw-no-scroll-style';
    var LOCK_ATTR = 'data-desocial-noscroll';
    var enabled = false;
    var active = false;
    var syncTimer = null;
    var startX = 0;
    var startY = 0;
    var allowGesture = false;
    var lockedElements = [];

    function isImmersiveVideoUrl() {
        var path = (location.pathname || '').toLowerCase();
        return path.indexOf('/immersive') !== -1 ||
            path.indexOf('/i/video') !== -1 ||
            path.indexOf('/explore/tabs/video') !== -1 ||
            /\/status\/\d+\/video/.test(path);
    }

    function isVisibleRect(rect) {
        return rect && rect.width > 0 && rect.height > 0 &&
            rect.bottom > 0 && rect.top < window.innerHeight &&
            rect.right > 0 && rect.left < window.innerWidth;
    }

    function findImmersiveVideos() {
        var matched = [];
        var videos = document.querySelectorAll('video');

        for (var i = 0; i < videos.length; i++) {
            var v = videos[i];
            if (!isVisibleRect(v.getBoundingClientRect())) continue;

            if (isImmersiveVideoUrl()) {
                matched.push(v);
                continue;
            }

            var el = v.parentElement;
            var isImmersive = false;
            while (el && el !== document.body && el !== document.documentElement) {
                if (el.getAttribute) {
                    var testId = el.getAttribute('data-testid') || '';
                    if (testId === 'immersiveMediaViewer' || testId === 'swipe-to-dismiss') {
                        isImmersive = true;
                        break;
                    }
                }
                var cs = getComputedStyle(el);
                if (cs.scrollSnapType && cs.scrollSnapType.indexOf('y') !== -1) {
                    isImmersive = true;
                    break;
                }
                el = el.parentElement;
            }
            if (isImmersive) matched.push(v);
        }
        return matched;
    }

    function isEditable(el) {
        if (!el || !el.tagName) return false;
        var tag = el.tagName;
        return tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT' || el.isContentEditable;
    }

    function isInsideRepliesOrSheet(target) {
        var el = target;
        while (el && el !== document.body && el !== document.documentElement) {
            if (el.hasAttribute && el.hasAttribute(LOCK_ATTR)) return false;
            if (el.getAttribute) {
                var testId = el.getAttribute('data-testid') || '';
                if (testId === 'sheetDialog' || testId === 'Dropdown') return true;
                var role = el.getAttribute('role') || '';
                if (role === 'menu' || role === 'listbox') return true;
                if (role === 'dialog' && !el.querySelector('video')) return true;
            }
            el = el.parentElement;
        }
        return false;
    }

    function unlockAll() {
        var style = document.getElementById(STYLE_ID);
        if (style) style.remove();
        for (var i = 0; i < lockedElements.length; i++) {
            var item = lockedElements[i];
            if (!item.el) continue;
            item.el.removeAttribute(LOCK_ATTR);
            item.el.style.removeProperty('overflow-y');
            item.el.style.removeProperty('touch-action');
            item.el.style.removeProperty('overscroll-behavior-y');
            item.el.style.removeProperty('scroll-snap-type');
        }
        lockedElements = [];
    }

    function lockElement(el) {
        if (!el || !el.style || el.hasAttribute(LOCK_ATTR)) return;
        el.setAttribute(LOCK_ATTR, '1');
        var lockedTop = el.scrollTop;
        el.style.setProperty('overflow-y', 'hidden', 'important');
        el.style.setProperty('touch-action', 'pan-x pinch-zoom', 'important');
        el.style.setProperty('overscroll-behavior-y', 'none', 'important');
        el.style.setProperty('scroll-snap-type', 'none', 'important');
        lockedElements.push({ el: el, top: lockedTop });
    }

    function lockVideoContainers(videos) {
        var snapLists = document.querySelectorAll('[data-testid="ScrollSnap-List"]');
        for (var s = 0; s < snapLists.length; s++) {
            if (snapLists[s].querySelector('video')) {
                lockElement(snapLists[s]);
            }
        }
        for (var i = 0; i < videos.length; i++) {
            var el = videos[i].parentElement;
            while (el && el !== document.documentElement) {
                if (!el.hasAttribute(LOCK_ATTR)) {
                    var cs = getComputedStyle(el);
                    var isScrollable = cs.overflowY === 'scroll' || cs.overflowY === 'auto' ||
                        (cs.scrollSnapType && cs.scrollSnapType !== 'none');
                    if (isScrollable && el.clientHeight >= window.innerHeight * 0.45) {
                        lockElement(el);
                    }
                }
                el = el.parentElement;
            }
        }
    }

    function syncLock() {
        var videos = enabled ? findImmersiveVideos() : [];
        active = enabled && (isImmersiveVideoUrl() || videos.length > 0);
        if (!active) {
            if (lockedElements.length > 0 || document.getElementById(STYLE_ID)) {
                unlockAll();
            }
            return;
        }
        if (!document.getElementById(STYLE_ID)) {
            var parent = document.head || document.documentElement;
            if (parent) {
                var style = document.createElement('style');
                style.id = STYLE_ID;
                style.textContent =
                    'html, body { overflow-y: hidden !important; touch-action: pan-x pinch-zoom !important; overscroll-behavior-y: none !important; }' +
                    ' [data-testid="ScrollSnap-List"] { scroll-snap-type: none !important; overflow-y: hidden !important; }';
                parent.appendChild(style);
            }
        }
        lockVideoContainers(videos);
    }

    function scheduleSync() {
        if (!enabled) return;
        syncLock();
        if (syncTimer) clearTimeout(syncTimer);
        syncTimer = setTimeout(function() {
            syncTimer = null;
            if (enabled) syncLock();
        }, 250);
    }

    function hookHistory() {
        if (typeof history === 'undefined') return;
        var origPush = history.pushState;
        var origReplace = history.replaceState;
        if (typeof origPush === 'function') {
            history.pushState = function() {
                var res = origPush.apply(this, arguments);
                scheduleSync();
                return res;
            };
        }
        if (typeof origReplace === 'function') {
            history.replaceState = function() {
                var res = origReplace.apply(this, arguments);
                scheduleSync();
                return res;
            };
        }
    }
    hookHistory();

    document.addEventListener('play', function(e) {
        if (enabled && e.target && e.target.tagName === 'VIDEO') {
            syncLock();
        }
    }, true);

    document.addEventListener('scroll', function(e) {
        if (!active) return;
        var target = e.target;
        for (var i = 0; i < lockedElements.length; i++) {
            if (lockedElements[i].el === target && target.scrollTop !== lockedElements[i].top) {
                target.scrollTop = lockedElements[i].top;
            }
        }
    }, true);

    document.addEventListener('ended', function(e) {
        if (!active) return;
        if (e.target && e.target.tagName === 'VIDEO') {
            e.target.pause();
            e.stopImmediatePropagation();
        }
    }, true);

    window.addEventListener('touchstart', function(e) {
        if (!enabled || !e.touches || e.touches.length !== 1) {
            allowGesture = true;
            return;
        }
        syncLock();
        if (!active) {
            allowGesture = true;
            return;
        }
        allowGesture = isInsideRepliesOrSheet(e.target);
        startX = e.touches[0].clientX;
        startY = e.touches[0].clientY;
    }, { capture: true, passive: true });

    window.addEventListener('touchmove', function(e) {
        if (!active || allowGesture || !e.touches || e.touches.length !== 1) return;
        var dx = Math.abs(e.touches[0].clientX - startX);
        var dy = Math.abs(e.touches[0].clientY - startY);
        if (dy >= dx) {
            e.preventDefault();
            e.stopImmediatePropagation();
        }
    }, { capture: true, passive: false });

    window.addEventListener('pointerdown', function(e) {
        if (!active) {
            allowGesture = true;
            return;
        }
        allowGesture = isInsideRepliesOrSheet(e.target);
        startX = e.clientX;
        startY = e.clientY;
    }, true);

    window.addEventListener('pointermove', function(e) {
        if (!active || allowGesture) return;
        var dx = Math.abs(e.clientX - startX);
        var dy = Math.abs(e.clientY - startY);
        if (dy >= dx && dy > 2) {
            e.preventDefault();
            e.stopImmediatePropagation();
        }
    }, true);

    window.addEventListener('wheel', function(e) {
        if (!active || isInsideRepliesOrSheet(e.target)) return;
        e.preventDefault();
        e.stopImmediatePropagation();
    }, { capture: true, passive: false });

    window.addEventListener('keydown', function(e) {
        if (!active || isEditable(e.target)) return;
        var key = e.key;
        if (key === 'ArrowDown' || key === 'ArrowUp' || key === 'PageDown' || key === 'PageUp') {
            e.preventDefault();
            e.stopImmediatePropagation();
        }
    }, true);

    window.addEventListener('popstate', scheduleSync, true);
    window.addEventListener('hashchange', scheduleSync, true);

    window.__desocialFilters['tw_no_scroll'] = function(nextEnabled) {
        enabled = !!nextEnabled;
        if (!enabled && syncTimer) {
            clearTimeout(syncTimer);
            syncTimer = null;
        }
        syncLock();
    };
})();
