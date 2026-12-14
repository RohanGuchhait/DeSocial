(function() {
    window.__desocialFilters = window.__desocialFilters || {};
    if (window.__desocialFilters['ig_remove_suggestions']) return;

    var enabled = false;

    // Matches uBlock Origin json-prune paths for Instagram home feed suggested posts.
    var PRUNE_PATHS = [
        [
            'require', '0', '3', '0', '__bbox',
            'require', '0', '3', '1', '__bbox',
            'result', 'data', 'xdt_api__v1__feed__timeline__connection', 'edges',
            '[-]', 'node', 'explore_story', 'media', 'explore', 'title'
        ],
        [
            'data', 'xdt_api__v1__feed__timeline__connection', 'edges',
            '[-]', 'node', 'explore_story', 'media', 'explore', 'title'
        ]
    ];

    function hasPath(obj, parts, startIndex) {
        var cur = obj;
        for (var i = startIndex; i < parts.length; i++) {
            if (cur === null || typeof cur !== 'object') return false;
            var key = parts[i];
            if (!Object.prototype.hasOwnProperty.call(cur, key)) return false;
            cur = cur[key];
        }
        return cur !== undefined;
    }

    function prunePath(obj, parts, index) {
        if (obj === null || typeof obj !== 'object') return;
        var key = parts[index];

        if (key === '[-]') {
            if (!Array.isArray(obj) || index >= parts.length - 1) return;
            for (var i = obj.length - 1; i >= 0; i--) {
                if (hasPath(obj[i], parts, index + 1)) {
                    obj.splice(i, 1);
                }
            }
            return;
        }

        if (!Object.prototype.hasOwnProperty.call(obj, key)) return;
        if (index === parts.length - 1) {
            delete obj[key];
            return;
        }
        prunePath(obj[key], parts, index + 1);
    }

    function pruneRoot(root) {
        if (!enabled || root === null || typeof root !== 'object') return root;
        try {
            for (var i = 0; i < PRUNE_PATHS.length; i++) {
                var path = PRUNE_PATHS[i];
                if (Object.prototype.hasOwnProperty.call(root, path[0])) {
                    prunePath(root, path, 0);
                }
            }
        } catch (e) {}
        return root;
    }

    var origParse = JSON.parse;
    JSON.parse = function() {
        var result = origParse.apply(this, arguments);
        return pruneRoot(result);
    };

    if (typeof Response !== 'undefined' && Response.prototype && Response.prototype.json) {
        var origJson = Response.prototype.json;
        Response.prototype.json = function() {
            return origJson.apply(this, arguments).then(function(result) {
                return pruneRoot(result);
            });
        };
    }

    window.__desocialFilters['ig_remove_suggestions'] = function(nextEnabled) {
        enabled = !!nextEnabled;
    };
})();
