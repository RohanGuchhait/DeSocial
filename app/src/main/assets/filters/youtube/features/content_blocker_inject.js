/*
 * DeSocial - YouTube 3-Dot Context Menu Injection Script
 *
 * Portions of InnerTube data interception and context menu injection are adapted from:
 * BlockTube (https://github.com/amitbl/blocktube)
 * Copyright (c) amitbl
 *
 * Modified for DeSocial on 2026-11-30.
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

(function declutterInject() {
  'use strict';

  if (window.__declutterInjected) return;
  window.__declutterInjected = true;

  const has = Object.prototype.hasOwnProperty;
  const isMobileInterface = document.location.hostname.startsWith('m.');

  function isMobileMode() {
    return isMobileInterface || Boolean(document.location.hostname.startsWith('m.')) || Boolean(document.querySelector('ytm-app, ytm-mobile-topbar-renderer'));
  }

  let isContentBlockerEnabled = document.documentElement.getAttribute('data-declutter-blocker-enabled') !== 'false';

  window.addEventListener('message', (event) => {
    if (event.source !== window || !event.data || event.data.from !== 'DECLUTTER_CONTENT') return;
    if (event.data.type === 'setBlockerState') {
      isContentBlockerEnabled = event.data.enabled !== false;
    }
  });

  // Context menu target objects
  const contextMenuObjects = [
    'lockupViewModel',
    'videoRenderer',
    'gridVideoRenderer',
    'compactVideoRenderer',
    'playlistVideoRenderer',
    'playlistPanelVideoRenderer',
    'movieRenderer',
    'compactMovieRenderer',
    'videoCardRenderer',
    'reelItemRenderer',
    'shortsLockupViewModel',
    'postRenderer',
    'backstagePostRenderer',
    'commentRenderer',
    'videoPrimaryInfoRenderer',
    // Mobile
    'videoWithContextRenderer'
  ];

  const baseRules = {
    videoId: 'videoId',
    channelId: [
      'shortBylineText.runs.navigationEndpoint.browseEndpoint.browseId',
      'longBylineText.runs.navigationEndpoint.browseEndpoint.browseId',
      'bylineText.runs.navigationEndpoint.browseEndpoint.browseId',
      'channelThumbnailSupportedRenderers.channelThumbnailWithLinkRenderer.navigationEndpoint.browseEndpoint.browseId',
      'channelThumbnailWithLinkRenderer.navigationEndpoint.browseEndpoint.browseId',
      'channelEndpoint.browseEndpoint.browseId'
    ],
    channelName: [
      'shortBylineText',
      'longBylineText',
      'bylineText',
      'ownerText'
    ],
    title: ['title', 'headline']
  };

  const filterRules = {
    lockupViewModel: {
      videoId: 'contentId',
      title: 'metadata.lockupMetadataViewModel.title.content',
      channelName: 'metadata.lockupMetadataViewModel.metadata.contentMetadataViewModel.metadataRows.metadataParts.text.content',
      channelId: [
        'metadata.lockupMetadataViewModel.image.decoratedAvatarViewModel.rendererContext.commandContext.onTap.innertubeCommand.browseEndpoint.browseId',
        'metadata.lockupMetadataViewModel.metadata.contentMetadataViewModel.metadataRows.metadataParts.text.commandRuns.onTap.innertubeCommand.browseEndpoint.browseId'
      ]
    },
    videoRenderer: baseRules,
    gridVideoRenderer: baseRules,
    compactVideoRenderer: baseRules,
    playlistVideoRenderer: baseRules,
    playlistPanelVideoRenderer: baseRules,
    videoCardRenderer: {
      videoId: 'videoId',
      title: 'title',
      channelName: 'bylineText',
      channelId: ['bylineText.runs.navigationEndpoint.browseEndpoint.browseId']
    },
    movieRenderer: {
      videoId: 'videoId',
      title: ['title']
    },
    compactMovieRenderer: {
      videoId: 'videoId',
      title: ['title']
    },
    reelItemRenderer: {
      videoId: 'videoId',
      channelId: 'navigationEndpoint.reelWatchEndpoint.overlay.reelPlayerOverlayRenderer.reelPlayerHeaderSupportedRenderers.reelPlayerHeaderRenderer.channelNavigationEndpoint.browseEndpoint.browseId',
      channelName: 'navigationEndpoint.reelWatchEndpoint.overlay.reelPlayerOverlayRenderer.reelPlayerHeaderSupportedRenderers.reelPlayerHeaderRenderer.channelTitleText',
      title: ['headline']
    },
    videoWithContextRenderer: {
      ...baseRules,
      title: 'headline'
    },
    postRenderer: {
      channelId: 'authorEndpoint.browseEndpoint.browseId',
      channelName: ['authorText']
    },
    backstagePostRenderer: {
      channelId: 'authorEndpoint.browseEndpoint.browseId',
      channelName: ['authorText']
    },
    commentRenderer: {
      channelId: 'authorEndpoint.browseEndpoint.browseId',
      channelName: ['authorText'],
      comment: ['contentText']
    }
  };

  // Utilities
  function flattenRuns(arr) {
    if (!arr) return '';
    if (typeof arr === 'string') return arr;
    if (arr.simpleText !== undefined) return arr.simpleText;
    if (arr.content !== undefined) return arr.content;
    if (Array.isArray(arr.runs)) {
      return arr.runs.map(v => (v && v.text) || '').join(' ');
    }
    if (Array.isArray(arr)) {
      return arr.map(v => (typeof v === 'string' ? v : (v && (v.text || v.simpleText || v.content)) || '')).join(' ');
    }
    return '';
  }

  function getObjectByPath(obj, path, def = undefined) {
    if (!obj || !path) return def;
    const paths = (path instanceof Array) ? path : path.split('.');
    let nextObj = obj;

    const exist = paths.every((v) => {
      if (/\[.*\]/.test(v)) {
        const parts = [];
        const baseMatch = v.match(/^([^\[]+)/);
        if (baseMatch && baseMatch[1]) parts.push(baseMatch[1]);
        const idxMatches = [...v.matchAll(/\[(\d+)\]/g)].map(m => parseInt(m[1], 10));

        for (let p = 0; p < parts.length; p += 1) {
          const key = parts[p];
          if (!nextObj || !has.call(nextObj, key)) return false;
          nextObj = nextObj[key];
        }

        for (let k = 0; k < idxMatches.length; k += 1) {
          const idx = idxMatches[k];
          if (!Array.isArray(nextObj) || idx < 0 || idx >= nextObj.length) return false;
          nextObj = nextObj[idx];
        }

        return true;
      }

      if (nextObj instanceof Array) {
        const found = nextObj.find(o => o && has.call(o, v));
        if (found === undefined) return false;
        nextObj = found[v];
      } else {
        if (!nextObj || typeof nextObj !== 'object' || !has.call(nextObj, v)) return false;
        nextObj = nextObj[v];
      }
      return true;
    });

    return exist ? nextObj : def;
  }

  function getFlattenByPath(obj, filterPath) {
    if (!obj || filterPath === undefined) return '';
    const filterPathArr = Array.isArray(filterPath) ? filterPath : [filterPath];
    for (let idx = 0; idx < filterPathArr.length; idx += 1) {
      const value = getObjectByPath(obj, filterPathArr[idx]);
      if (value !== undefined && value !== null) {
        const flattened = flattenRuns(value);
        if (flattened) return flattened;
      }
    }
    return '';
  }

  function deepClone(obj) {
    try {
      return JSON.parse(JSON.stringify(obj));
    } catch (e) {
      return obj;
    }
  }

  function postMessageToBridge(type, data) {
    window.postMessage({ from: 'DECLUTTER_PAGE', type, data }, '*');
  }

  // Video-to-Channel mapping cache (keeps UC... channel ID, @handle, and name for every video)
  const videoChannelMap = new Map();
  let mapUpdateTimer = null;

  function broadcastVideoChannelMap() {
    if (mapUpdateTimer) return;
    mapUpdateTimer = setTimeout(() => {
      mapUpdateTimer = null;
      try {
        const entries = Array.from(videoChannelMap.entries()).slice(-500);
        postMessageToBridge('videoChannelMapUpdate', entries);
      } catch (e) {}
    }, 100);
  }

  function recordVideoChannelData(videoId, channelData) {
    if (!videoId || !channelData) return;
    if (!channelData.id && !channelData.channelId && !channelData.handle && !channelData.channelHandle && !channelData.name && !channelData.channelName) return;
    const existing = videoChannelMap.get(videoId) || {};
    const updated = {
      channelId: channelData.id || channelData.channelId || existing.channelId || '',
      channelHandle: channelData.handle || channelData.channelHandle || existing.channelHandle || '',
      channelName: channelData.name || channelData.channelName || existing.channelName || ''
    };
    if (updated.channelId || updated.channelHandle || updated.channelName) {
      videoChannelMap.set(videoId, updated);
      broadcastVideoChannelMap();
    }
  }

  // Deep recursive extraction of Channel ID (UC...), Handle (@...), and Name
  function findChannelDataFromObject(obj) {
    let channelId = '';
    let channelHandle = '';
    let channelName = '';

    const skipKeys = new Set([
      'watchEndpoint', 'reelWatchEndpoint', 'badges', 'ownerBadges',
      'standaloneBadgeSupportedRenderers', 'expandableMetadata', 'serviceEndpoint',
      'feedbackEndpoint', 'trackingParams', 'clickTrackingParams', 'richThumbnail',
      'thumbnail', 'thumbnails', 'accessibility', 'accessibilityData', 'icon'
    ]);

    const authorKeys = [
      'ownerText', 'bylineText', 'shortBylineText', 'longBylineText',
      'channelThumbnailSupportedRenderers', 'channelThumbnailWithLinkRenderer',
      'channelEndpoint', 'authorEndpoint', 'authorText'
    ];

    function search(node, depth = 0) {
      if (!node || depth > 10) return;
      if (typeof node !== 'object') return;

      if (node.browseEndpoint) {
        const bId = node.browseEndpoint.browseId;
        const cUrl = node.browseEndpoint.canonicalBaseUrl;
        if (typeof bId === 'string') {
          if (bId.startsWith('UC') && bId.length === 24) {
            channelId = bId;
          } else if (bId.startsWith('@') && !channelHandle) {
            channelHandle = bId;
          } else if (!channelId && bId.startsWith('UC')) {
            channelId = bId;
          }
        }
        if (typeof cUrl === 'string') {
          const hMatch = cUrl.match(/\/@([a-zA-Z0-9_.-]+)/i);
          const cMatch = cUrl.match(/\/channel\/(UC[a-zA-Z0-9_-]{22})/i);
          if (hMatch && !channelHandle) channelHandle = '@' + hMatch[1];
          if (cMatch && !channelId) channelId = cMatch[1];
        }
      }

      if (node.browseId && typeof node.browseId === 'string') {
        if (node.browseId.startsWith('UC') && node.browseId.length === 24) {
          channelId = node.browseId;
        } else if (node.browseId.startsWith('@') && !channelHandle) {
          channelHandle = node.browseId;
        }
      }

      if (node.canonicalBaseUrl && typeof node.canonicalBaseUrl === 'string') {
        const hMatch = node.canonicalBaseUrl.match(/\/@([a-zA-Z0-9_.-]+)/i);
        const cMatch = node.canonicalBaseUrl.match(/\/channel\/(UC[a-zA-Z0-9_-]{22})/i);
        if (hMatch && !channelHandle) channelHandle = '@' + hMatch[1];
        if (cMatch && !channelId) channelId = cMatch[1];
      }

      // Check command runs (common in Lit contentMetadataViewModel)
      if (Array.isArray(node.commandRuns)) {
        for (let i = 0; i < node.commandRuns.length; i++) {
          const r = node.commandRuns[i];
          const cUrl = r?.onTap?.innertubeCommand?.browseEndpoint?.canonicalBaseUrl;
          if (cUrl && !channelHandle) {
            const hMatch = cUrl.match(/\/@([a-zA-Z0-9_.-]+)/i);
            if (hMatch) channelHandle = '@' + hMatch[1];
          }
          const bId = r?.onTap?.innertubeCommand?.browseEndpoint?.browseId;
          if (bId && bId.startsWith('UC') && !channelId) {
            channelId = bId;
          }
        }
      }

      if (!channelName) {
        if (node.ownerText?.runs?.[0]?.text) {
          channelName = node.ownerText.runs[0].text;
        } else if (node.shortBylineText?.runs?.[0]?.text) {
          channelName = node.shortBylineText.runs[0].text;
        } else if (node.longBylineText?.runs?.[0]?.text) {
          channelName = node.longBylineText.runs[0].text;
        } else if (node.bylineText?.runs?.[0]?.text) {
          channelName = node.bylineText.runs[0].text;
        } else if (typeof node.channelTitle === 'string' && node.channelTitle) {
          channelName = node.channelTitle;
        }
      }

      if (Array.isArray(node)) {
        for (let i = 0; i < node.length; i++) {
          if (channelId && channelHandle && channelName) break;
          search(node[i], depth + 1);
        }
      } else {
        // Prioritize known author/owner containers first
        for (let i = 0; i < authorKeys.length; i++) {
          const aKey = authorKeys[i];
          if (node[aKey] && typeof node[aKey] === 'object') {
            search(node[aKey], depth + 1);
            if (channelId && channelHandle && channelName) return;
          }
        }

        const keys = Object.keys(node);
        for (let i = 0; i < keys.length; i++) {
          if (channelId && channelHandle && channelName) break;
          if (skipKeys.has(keys[i])) continue;
          search(node[keys[i]], depth + 1);
        }
        // Also inspect Lit Symbols
        const symbols = Object.getOwnPropertySymbols(node);
        for (let i = 0; i < symbols.length; i++) {
          if (channelId && channelHandle && channelName) break;
          search(node[symbols[i]], depth + 1);
        }
      }
    }

    search(obj);
    return { channelId, channelHandle, channelName };
  }

  // ==========================================================================
  // Modern Lockup View Model Extraction & Injection
  // ==========================================================================
  function extractFromLockupViewModel(renderer) {
    const path = 'metadata.lockupMetadataViewModel.menuButton.buttonViewModel.onTap.innertubeCommand.showSheetCommand.panelLoadingStrategy.inlineContent.sheetViewModel';
    const sheetmodel = getObjectByPath(renderer, path);
    if (!sheetmodel) return null;

    const items = sheetmodel.content?.listViewModel?.listItems;
    if (!Array.isArray(items)) return null;

    const searchIn = filterRules['lockupViewModel'];
    let channelId = getFlattenByPath(renderer, searchIn.channelId);
    let channelName = getFlattenByPath(renderer, searchIn.channelName);
    const videoId = getFlattenByPath(renderer, searchIn.videoId);
    const videoName = getFlattenByPath(renderer, searchIn.title);

    // Deep extraction fallback to ensure Channel ID (UC...) or Handle (@...) is NEVER missed
    const deepData = findChannelDataFromObject(renderer);
    if (!channelId && deepData.channelId) channelId = deepData.channelId;
    else if (!channelId && deepData.channelHandle) channelId = deepData.channelHandle;

    if (!channelName && deepData.channelName) {
      channelName = deepData.channelName;
    }

    // Check lockup metadata rows directly for channel title & handle
    const rows = renderer.metadata?.lockupMetadataViewModel?.metadata?.contentMetadataViewModel?.metadataRows;
    if (Array.isArray(rows) && rows.length > 0) {
      const parts = rows[0]?.metadataParts;
      if (Array.isArray(parts) && parts.length > 0) {
        if (!channelName && typeof parts[0]?.text?.content === 'string') {
          channelName = parts[0].text.content;
        }
        const runs = parts[0]?.text?.commandRuns;
        if (Array.isArray(runs)) {
          for (const r of runs) {
            const cUrl = r?.onTap?.innertubeCommand?.browseEndpoint?.canonicalBaseUrl;
            if (cUrl && !deepData.channelHandle) {
              const hMatch = cUrl.match(/\/@([a-zA-Z0-9_.-]+)/i);
              if (hMatch) deepData.channelHandle = '@' + hMatch[1];
            }
            const bId = r?.onTap?.innertubeCommand?.browseEndpoint?.browseId;
            if (bId && bId.startsWith('UC') && !channelId) {
              channelId = bId;
            }
          }
        }
      }
    }

    let channelHandle = deepData.channelHandle || '';
    if (!channelHandle && channelName) {
      channelHandle = '@' + channelName.toLowerCase().replace(/\s+/g, '');
    }

    const meta = {
      channelId: channelId || channelHandle || '',
      channelHandle: channelHandle,
      channelName: channelName || '',
      videoId: videoId || '',
      videoName: videoName || ''
    };
    if (videoId && (channelId || channelHandle || channelName)) {
      recordVideoChannelData(videoId, {
        id: channelId,
        handle: channelHandle,
        name: channelName
      });
    }

    return items;
  }

  function isChannelOrSubscriptionsPage() {
    const p = (window.location.pathname || '').toLowerCase();
    if (p.startsWith('/feed/subscriptions') || p.startsWith('/feed/channels')) {
      return true;
    }
    if (p.startsWith('/@') || p.startsWith('/channel/') || p.startsWith('/c/') || p.startsWith('/user/')) {
      return true;
    }
    return false;
  }

  function createCleanContext(items, isChannel, currentObj) {
    const baseContext = items[0]?.listItemViewModel?.rendererContext;
    if (!baseContext) return null;

    const cleanContext = deepClone(baseContext);

    if (cleanContext.commandContext?.onTap) {
      const onTap = cleanContext.commandContext.onTap;
      onTap.innertubeCommand = {
        clickTrackingParams: 'Cg==',
        commandMetadata: {
          webCommandMetadata: {
            sendPost: true,
            apiUrl: 'data:text/plain;base64,Cg=='
          }
        }
      };
    }

    return cleanContext;
  }

  function createLockupButtonItem(title, rendererContext, data) {
    return {
      listItemViewModel: {
        title: { content: title },
        leadingImage: {
          sources: [{ clientResource: { imageName: 'NOT_INTERESTED' } }]
        },
        rendererContext,
        _declutterAction: title === 'Block Channel' ? 'block_channel' : 'block_video',
        _declutterData: data
      }
    };
  }

  function injectLockupViewModelButtons(items, hasChannel, hasVideo, currentObj) {
    if (!Array.isArray(items) || items.length === 0) return;

    const onChannelOrSub = isChannelOrSubscriptionsPage();

    // If on channel/sub page, remove any existing "Block Channel" button
    if (onChannelOrSub) {
      for (let i = items.length - 1; i >= 0; i--) {
        const t = items[i]?.listItemViewModel?.title?.content;
        const act = items[i]?.listItemViewModel?._declutterAction;
        if (t === 'Block Channel' || act === 'block_channel') {
          items.splice(i, 1);
        }
      }
    }

    const cleanChannelContext = createCleanContext(items, true, currentObj);
    const cleanVideoContext = createCleanContext(items, false, currentObj);

    const meta = currentObj?._declutterBlockData || {};
    const channelData = {
      id: meta.channelId || meta.channelHandle || '',
      handle: meta.channelHandle || '',
      name: meta.channelName || ''
    };
    const videoData = {
      id: meta.videoId || '',
      title: meta.videoName || ''
    };

    if (hasChannel && !onChannelOrSub) {
      const hasChBtn = items.some(it => {
        const t = it?.listItemViewModel?.title?.content;
        return t === 'Block Channel' || it?.listItemViewModel?._declutterAction === 'block_channel';
      });
      if (!hasChBtn) {
        items.push(createLockupButtonItem('Block Channel', cleanChannelContext, channelData));
      }
    }

    if (hasVideo) {
      const hasVidBtn = items.some(it => {
        const t = it?.listItemViewModel?.title?.content;
        return t === 'Block Video' || it?.listItemViewModel?._declutterAction === 'block_video';
      });
      if (!hasVidBtn) {
        items.push(createLockupButtonItem('Block Video', cleanVideoContext, videoData));
      }
    }

    if (videoData.id && (channelData.id || channelData.handle || channelData.name)) {
      recordVideoChannelData(videoData.id, channelData);
    }
  }

  // ==========================================================================
  // Standard & Mobile Menu Injection
  // ==========================================================================
  function createStandardBlockItem(text, isChannel, channelData, videoData, attr) {
    const action = isChannel ? 'block_channel' : 'block_video';
    const data = isChannel ? channelData : videoData;
    return {
      menuServiceItemRenderer: {
        _declutterOriginalAttr: attr,
        _declutterAction: action,
        _declutterData: data,
        text: { runs: [{ text }] },
        icon: { iconType: 'NOT_INTERESTED' },
        trackingParams: 'Cg==',
        serviceEndpoint: {
          commandMetadata: {
            webCommandMetadata: {
              sendPost: true,
              apiUrl: 'data:text/plain;base64,Cg=='
            }
          }
        }
      }
    };
  }

  function injectStandardMenuButtons(items, hasChannel, hasVideo, parentData, attr) {
    if (!Array.isArray(items)) return;

    const onChannelOrSub = isChannelOrSubscriptionsPage();

    // If on channel/sub page, remove any existing "Block Channel" button
    if (onChannelOrSub) {
      for (let i = items.length - 1; i >= 0; i--) {
        const txt = items[i]?.menuServiceItemRenderer?.text?.runs?.[0]?.text;
        const act = items[i]?.menuServiceItemRenderer?._declutterAction;
        if (txt === 'Block Channel' || act === 'block_channel') {
          items.splice(i, 1);
        }
      }
    }

    const rules = filterRules[attr] || baseRules;
    const deepData = findChannelDataFromObject(parentData || {});

    let chId = getFlattenByPath(parentData, rules.channelId);
    let chName = getFlattenByPath(parentData, rules.channelName) || deepData.channelName || '';
    if (!chId && deepData.channelId) chId = deepData.channelId;
    else if (!chId && deepData.channelHandle) chId = deepData.channelHandle;

    let chHandle = deepData.channelHandle || '';
    if (!chHandle && chName) chHandle = '@' + chName.toLowerCase().replace(/\s+/g, '');
    if (!chName && chHandle) chName = chHandle.replace(/^@/, '');

    const channelData = {
      id: chId || chHandle || '',
      handle: chHandle,
      name: chName
    };

    const videoData = {
      id: getFlattenByPath(parentData, rules.videoId),
      title: getFlattenByPath(parentData, rules.title)
    };

    if (hasChannel && !onChannelOrSub) {
      const hasChBtn = items.some(it => {
        const txt = it?.menuServiceItemRenderer?.text?.runs?.[0]?.text;
        return txt === 'Block Channel' || it?.menuServiceItemRenderer?._declutterAction === 'block_channel';
      });
      if (!hasChBtn) {
        items.push(createStandardBlockItem('Block Channel', true, channelData, videoData, attr));
      }
    }

    if (hasVideo) {
      const hasVidBtn = items.some(it => {
        const txt = it?.menuServiceItemRenderer?.text?.runs?.[0]?.text;
        return txt === 'Block Video' || it?.menuServiceItemRenderer?._declutterAction === 'block_video';
      });
      if (!hasVidBtn) {
        items.push(createStandardBlockItem('Block Video', false, channelData, videoData, attr));
      }
    }

    if (parentData) {
      parentData._declutterBlockData = {
        channelId: channelData.id,
        channelHandle: channelData.handle,
        channelName: channelData.name,
        videoId: videoData.id,
        videoName: videoData.title
      };
    }

    if (videoData?.id && (channelData.id || channelData.handle || channelData.name)) {
      recordVideoChannelData(videoData.id, channelData);
    }
  }

  function extractMenuItems(obj, attr) {
    let items = null;
    let hasChannel = false;
    let hasVideo = false;
    let isLockupViewModel = false;

    const onChannelOrSub = isChannelOrSubscriptionsPage();

    if (has.call(obj[attr], 'videoActions')) {
      items = obj[attr].videoActions.menuRenderer?.items;
      hasChannel = !onChannelOrSub;
      hasVideo = true;
    } else if (has.call(obj[attr], 'actionMenu')) {
      items = obj[attr].actionMenu.menuRenderer?.items;
      hasChannel = !onChannelOrSub;
    } else if (attr === 'lockupViewModel') {
      items = extractFromLockupViewModel(obj[attr]);
      if (!items) return null;
      hasChannel = !onChannelOrSub;
      hasVideo = true;
      isLockupViewModel = true;
    } else {
      items = getObjectByPath(obj[attr], 'menu.menuRenderer.items');
      if (!items) {
        const topLevel = getObjectByPath(obj[attr], 'menu.menuRenderer.topLevelButtons');
        if (has.call(obj[attr], 'menu') && obj[attr].menu?.menuRenderer) {
          if (!Array.isArray(obj[attr].menu.menuRenderer.items)) {
            obj[attr].menu.menuRenderer.items = [];
          }
          items = obj[attr].menu.menuRenderer.items;
        } else if (!has.call(obj[attr], 'menu')) {
          obj[attr].menu = { menuRenderer: { items: [] } };
          items = obj[attr].menu.menuRenderer.items;
        }
      }
      if (!items) return null;
      hasVideo = true;
      hasChannel = !onChannelOrSub;
    }

    return { items, hasChannel, hasVideo, isLockupViewModel };
  }

  function addContextMenus(obj) {
    const attr = contextMenuObjects.find(e => has.call(obj, e));
    if (!attr) return;

    const extracted = extractMenuItems(obj, attr);
    if (!extracted || !Array.isArray(extracted.items)) return;

    const { items, hasChannel, hasVideo, isLockupViewModel } = extracted;

    if (isLockupViewModel) {
      injectLockupViewModelButtons(items, hasChannel, hasVideo, obj[attr]);
    } else {
      injectStandardMenuButtons(items, hasChannel, hasVideo, obj[attr], attr);
    }

    if (hasChannel || hasVideo) {
      obj[attr]._declutterOriginalAttr = attr;
    }
  }

  // Recursive walk to inject menus across all nodes
  function injectContextMenus(obj) {
    if (!obj || typeof obj !== 'object') return;

    if (Array.isArray(obj)) {
      for (let i = 0; i < obj.length; i += 1) {
        injectContextMenus(obj[i]);
      }
      return;
    }

    addContextMenus(obj);

    const keys = Object.keys(obj);
    for (let i = 0; i < keys.length; i += 1) {
      const key = keys[i];
      if (obj[key] && typeof obj[key] === 'object') {
        injectContextMenus(obj[key]);
      }
    }
  }

  function getRawCardData(card) {
    if (!card) return null;
    let d = card.data || card.__data;
    if (!d && card.componentProps?.data) {
      d = card.componentProps.data;
      const symbols = Object.getOwnPropertySymbols(d);
      for (let i = 0; i < symbols.length; i++) {
        const val = d[symbols[i]];
        if (val && typeof val === 'object') {
          d = val.value || val;
          break;
        }
      }
    }
    if (d && typeof d === 'object') {
      if (d.compactVideoRenderer) return d.compactVideoRenderer;
      if (d.videoRenderer) return d.videoRenderer;
      if (d.lockupViewModel) return d.lockupViewModel;
      if (d.gridVideoRenderer) return d.gridVideoRenderer;
      if (d.reelItemRenderer) return d.reelItemRenderer;
    }
    return d;
  }

  // ==========================================================================
  // Helper to stamp card channel data attributes into DOM
  function stampCardData(card) {
    if (!card) return;
    const cardData = getRawCardData(card);
    let deep = cardData ? findChannelDataFromObject(cardData) : { channelId: '', channelHandle: '', channelName: '' };

    let videoId = cardData?.videoId || cardData?.contentId || '';
    if (!videoId) {
      const vAnchor = card.querySelector('a[href*="watch?v="], a[href*="/shorts/"], a[href*="youtu.be/"]');
      if (vAnchor) {
        const vMatch = (vAnchor.getAttribute('href') || '').match(/(?:v=|\/shorts\/)([a-zA-Z0-9_-]{11})/);
        if (vMatch) videoId = vMatch[1];
      }
    }

    // Check if DOM card was recycled for a new video
    const prevVideoId = card.dataset.declutterVideoId;
    if (videoId && prevVideoId && prevVideoId !== videoId) {
      // Clear stale channel data and block classes from previous video
      card.removeAttribute('data-declutter-channel-id');
      card.removeAttribute('data-declutter-channel-handle');
      card.removeAttribute('data-declutter-channel-name');
      card.removeAttribute('data-declutter-blocked-reason');
      card.classList.remove('declutter-content-blocked');
    }
    if (videoId) {
      card.dataset.declutterVideoId = videoId;
    }

    if (videoId && videoChannelMap.has(videoId)) {
      const cached = videoChannelMap.get(videoId);
      if (!deep.channelId && cached.channelId) deep.channelId = cached.channelId;
      if (!deep.channelHandle && cached.channelHandle) deep.channelHandle = cached.channelHandle;
      if (!deep.channelName && cached.channelName) deep.channelName = cached.channelName;
    }

    // DOM anchor fallback if deep search did not find channel info
    if (!deep.channelId || !deep.channelHandle || !deep.channelName) {
      const chAnchor = card.querySelector(
        'a[href*="/@"], a[href*="/channel/"], a[href*="/c/"], #channel-name a, ytd-channel-name a, ' +
        '#byline a, .ytm-badge-and-byline-renderer a, ytm-badge-and-byline-renderer a, .media-channel'
      );
      if (chAnchor) {
        const href = chAnchor.getAttribute('href') || '';
        const hMatch = href.match(/\/@([a-zA-Z0-9_.-]+)/i);
        const cMatch = href.match(/\/channel\/(UC[a-zA-Z0-9_-]{22})/i);
        if (cMatch && !deep.channelId) deep.channelId = cMatch[1];
        if (hMatch && !deep.channelHandle) deep.channelHandle = '@' + hMatch[1];
        if (!deep.channelName) deep.channelName = (chAnchor.textContent || '').trim();
      }
    }

    if (videoId && (deep.channelId || deep.channelHandle || deep.channelName)) {
      recordVideoChannelData(videoId, deep);
    }

    if (deep.channelId) {
      card.setAttribute('data-declutter-channel-id', deep.channelId);
    }
    if (deep.channelHandle) {
      card.setAttribute('data-declutter-channel-handle', deep.channelHandle);
    }
    if (deep.channelName) {
      card.setAttribute('data-declutter-channel-name', deep.channelName);
    }
  }

  function stampAllCardsData(root = document) {
    if (!root || !root.querySelectorAll) return;
    const cards = root.querySelectorAll(
      'ytd-rich-item-renderer, ytd-video-renderer, ytd-compact-video-renderer, ytd-grid-video-renderer, ' +
      'ytd-reel-item-renderer, ytd-playlist-video-renderer, ytd-movie-renderer, yt-lockup-view-model, ' +
      'ytm-media-item, ytm-compact-video-renderer, ytm-video-with-context-renderer, ytm-reel-item-renderer, ' +
      'ytm-shorts-lockup-view-model, ytm-rich-item-renderer, ' +
      'ytm-channel-renderer, ytd-channel-renderer, ytm-compact-channel-renderer, ' +
      'ytm-lockup-view-model, lockup-view-model, .yt-lockup-view-model'
    );
    for (let i = 0; i < cards.length; i++) {
      stampCardData(cards[i]);
    }
  }

  // Click Trapping Handlers (Desktop & Mobile)
  // ==========================================================================
  // Helper to tag block button elements in DOM
  function tagBlockButtonsInDom(root = document) {
    if (!root || !root.querySelectorAll) return;
    stampAllCardsData(root);
    const onChannelOrSub = isChannelOrSubscriptionsPage();

    const candidates = root.querySelectorAll(
      'ytd-menu-service-item-renderer, yt-list-item-view-model, ytm-menu-service-item-renderer, ' +
      'ytm-menu-navigation-item-renderer, ytm-menu-item, tp-yt-paper-item, [role="menuitem"], .yt-list-item-view-model'
    );
    candidates.forEach((el) => {
      // Never tag, modify, or hide 3-dot menu trigger buttons on video cards
      if (el.matches('.media-item-menu, .yt-lockup-metadata-view-model__menu-button, [c3-icon="more_vert"], [aria-label*="action menu" i], [aria-label*="more actions" i]')) {
        return;
      }

      const txt = (el.innerText || el.textContent || '').trim();
      const itemData = getObjectByPath(el, '__instance.props.data') ||
                       el.data ||
                       el.__data ||
                       el._declutterData ||
                       el.componentProps?.data;
      const isBlockChannel = Boolean(
        itemData?._declutterAction === 'block_channel' ||
        itemData?.listItemViewModel?._declutterAction === 'block_channel' ||
        itemData?.menuServiceItemRenderer?._declutterAction === 'block_channel' ||
        txt.includes('Block Channel')
      );
      const isBlockVideo = Boolean(
        itemData?._declutterAction === 'block_video' ||
        itemData?.listItemViewModel?._declutterAction === 'block_video' ||
        itemData?.menuServiceItemRenderer?._declutterAction === 'block_video' ||
        txt.includes('Block Video')
      );

      if (isBlockChannel && onChannelOrSub) {
        el.style.setProperty('display', 'none', 'important');
        return;
      }

      if (isBlockChannel && !onChannelOrSub) {
        if (el.style.display === 'none') {
          el.style.removeProperty('display');
        }
      }

      if (isBlockChannel || isBlockVideo) {
        el.setAttribute('data-declutter-action', 'true');
        el.classList.add('declutter-block-btn');
      }
    });
  }

  let lastInteractedCard = null;

  function trackTrigger(e) {
    tagBlockButtonsInDom();
    const btn = e.target?.closest?.(
      'button, yt-icon-button, [role="button"], .yt-spec-button-shape-next, .media-item-menu, ' +
      'ytd-menu-renderer, ytm-menu-renderer, ytm-button-renderer, .yt-lockup-metadata-view-model__menu-button'
    );
    if (btn) {
      // Clear any temporary hidden style on sheet singletons so new 3-dot menu opens cleanly
      const isMobile = isMobileMode();
      const sheets = document.querySelectorAll(
        isMobile
          ? 'ytm-bottom-sheet-renderer, ytd-sheet-view-model, yt-sheet-view-model, ytm-menu-popup-renderer, tp-yt-paper-dialog, [role="dialog"]'
          : 'ytm-bottom-sheet-renderer, ytd-sheet-view-model, yt-sheet-view-model, ytm-menu-popup-renderer'
      );
      sheets.forEach(s => {
        try {
          s.removeAttribute('hidden');
          s.style.removeProperty('display');
        } catch (err) {}
      });
      const scrims = document.querySelectorAll(
        isMobile
          ? '.bottom-sheet-scrim, .ytm-menu-popup-scrim, tp-yt-paper-dialog, tp-yt-iron-overlay-backdrop'
          : '.bottom-sheet-scrim, .ytm-menu-popup-scrim'
      );
      scrims.forEach(s => {
        try {
          s.style.removeProperty('display');
        } catch (err) {}
      });

      let card = btn.closest(
        'ytm-rich-item-renderer, ytd-rich-item-renderer, ytd-video-renderer, ytd-compact-video-renderer, ytd-grid-video-renderer, ' +
        'ytd-reel-item-renderer, ytd-playlist-video-renderer, ytd-movie-renderer, yt-lockup-view-model, ' +
        'ytm-media-item, ytm-compact-video-renderer, ytm-video-with-context-renderer, ytm-reel-item-renderer, ' +
        'ytm-shorts-lockup-view-model, ytm-lockup-view-model, lockup-view-model, .yt-lockup-view-model, ' +
        'ytm-channel-renderer, ytd-channel-renderer, ytm-compact-channel-renderer'
      );
      if (card) {
        const outerCard = card.closest('ytm-video-with-context-renderer, ytm-compact-video-renderer, ytm-rich-item-renderer, ytd-rich-item-renderer, ytd-video-renderer') || card;
        lastInteractedCard = card;
        stampCardData(card);
        if (outerCard !== card) stampCardData(outerCard);
        const cardData = card.data || card.__data || card.componentProps?.data || outerCard.data || outerCard.__data || outerCard.componentProps?.data;
        if (cardData) {
          injectContextMenus(cardData);
        }

        // Store active card context on bottom sheets to prevent stale data retention
        const activeSheets = document.querySelectorAll(
          isMobile
            ? 'ytm-bottom-sheet-renderer, ytd-sheet-view-model, yt-sheet-view-model, ytm-menu-popup-renderer, tp-yt-paper-dialog, [role="dialog"]'
            : 'ytm-bottom-sheet-renderer, ytd-sheet-view-model, yt-sheet-view-model, ytm-menu-popup-renderer'
        );
        const resolvedCid = card.getAttribute('data-declutter-channel-id') || card.dataset?.declutterChannelId || '';
        const resolvedHandle = card.getAttribute('data-declutter-channel-handle') || card.dataset?.declutterChannelHandle || '';
        const resolvedName = card.getAttribute('data-declutter-channel-name') || card.dataset?.declutterChannelName || '';
        const resolvedVid = card.dataset?.declutterVideoId || '';
        activeSheets.forEach(s => {
          s._declutterCurrentCard = card;
          if (resolvedCid || resolvedHandle || resolvedName || resolvedVid) {
            s._declutterBlockData = {
              channelId: resolvedCid,
              channelHandle: resolvedHandle,
              channelName: resolvedName,
              videoId: resolvedVid
            };
          }
        });
      }
    }
    setTimeout(tagBlockButtonsInDom, 50);
    setTimeout(tagBlockButtonsInDom, 200);
  }

  let stampThrottleTimer = null;
  function throttledStampAllCards() {
    if (stampThrottleTimer) return;
    stampThrottleTimer = setTimeout(() => {
      stampThrottleTimer = null;
      stampAllCardsData();
    }, 150);
  }

  try {
    const cardObserver = new MutationObserver(() => {
      throttledStampAllCards();
    });
    const targetEl = document.body || document.documentElement;
    if (targetEl) {
      cardObserver.observe(targetEl, { childList: true, subtree: true });
    }
  } catch (e) {}

  stampAllCardsData();

  document.addEventListener('click', trackTrigger, true);
  document.addEventListener('touchstart', trackTrigger, true);
  document.addEventListener('pointerdown', trackTrigger, true);

  function getActionMenuData(context) {
    let menuAction = '';
    let isDataFromRightHandSide = false;

    const formatted = context.getElementsByTagName('yt-formatted-string');
    if (formatted && formatted.length === 1) {
      menuAction = (formatted[0]?.textContent || '').trim();
    } else {
      isDataFromRightHandSide = true;
      menuAction = (context.innerText || context.textContent || '').trim();
    }

    return { isDataFromRightHandSide, menuAction };
  }

  function getParentDomAndData(isDataFromRightHandSide, element) {
    let parentDom = null;
    let parentData = null;

    const cardSelector = 'ytm-rich-item-renderer, ytd-rich-item-renderer, ytd-video-renderer, ' +
                         'ytd-compact-video-renderer, ytd-grid-video-renderer, ytd-reel-item-renderer, ' +
                         'ytd-playlist-video-renderer, ytd-movie-renderer, yt-lockup-view-model, ' +
                         'ytm-media-item, ytm-compact-video-renderer, ytm-video-with-context-renderer, ' +
                         'ytm-reel-item-renderer, ytm-shorts-lockup-view-model, ytm-lockup-view-model, lockup-view-model, .yt-lockup-view-model, ' +
                         'ytm-channel-renderer, ytd-channel-renderer, ytm-compact-channel-renderer';

    // Direct closest lookup
    parentDom = element?.closest ? element.closest(cardSelector) : null;

    if (!parentDom && isDataFromRightHandSide) {
      const candidate = element?.parentElement?.parentElement?.parentElement?.parentElement;
      if (candidate && (candidate.matches?.(cardSelector) || candidate.closest?.(cardSelector))) {
        parentDom = candidate.matches?.(cardSelector) ? candidate : candidate.closest(cardSelector);
      }
    }

    if (!parentDom && !isDataFromRightHandSide) {
      const eventSink =
        getObjectByPath(element?.parentElement?.parentElement, 'polymerController.forwarder_.eventSink') ||
        getObjectByPath(element?.parentElement, '__dataHost.eventSink_') ||
        getObjectByPath(element?.parentElement, '__dataHost.forwarder_.eventSink') ||
        getObjectByPath(element?.parentElement, '__dataHost.hostElement.inst.eventSink_');

      if (eventSink) {
        const sinkCandidate = eventSink.parentComponent || eventSink.parentElement?.__dataHost?.hostElement || eventSink.parentElement?.parentElement;
        if (sinkCandidate && (sinkCandidate.matches?.(cardSelector) || sinkCandidate.closest?.(cardSelector))) {
          parentDom = sinkCandidate.matches?.(cardSelector) ? sinkCandidate : sinkCandidate.closest(cardSelector);
        }
      }
    }

    // On mobile or when element is in a bottom sheet/detached popup, fallback to lastInteractedCard
    if (!parentDom && lastInteractedCard) {
      parentDom = lastInteractedCard;
    }

    if (parentDom) {
      parentDom = parentDom.closest('ytm-rich-item-renderer, ytd-rich-item-renderer') || parentDom;
      parentData = getRawCardData(parentDom);
    }

    return { parentDom, parentData };
  }

  function freezeMobileHeader() {
    const selectors = [
      'ytm-header-bar',
      'ytm-mobile-topbar-renderer',
      '#header-bar',
      '.header-bar',
      '.mobile-topbar-header',
      'ytm-pivot-bar-renderer',
      '.pivot-bar-renderer'
    ].join(', ');

    const headers = document.querySelectorAll(selectors);
    headers.forEach((h) => {
      try {
        const computed = window.getComputedStyle(h);
        const transform = computed.transform || 'none';
        const visibility = computed.visibility || 'visible';
        const opacity = computed.opacity || '1';
        const top = computed.top || '0px';

        h.style.setProperty('transition', 'none', 'important');
        h.style.setProperty('transform', transform, 'important');
        h.style.setProperty('visibility', visibility, 'important');
        h.style.setProperty('opacity', opacity, 'important');
        h.style.setProperty('top', top, 'important');

        if (h.__declutterHeaderFreezeTimer) clearTimeout(h.__declutterHeaderFreezeTimer);
        h.__declutterHeaderFreezeTimer = setTimeout(() => {
          h.style.removeProperty('transition');
          h.style.removeProperty('transform');
          h.style.removeProperty('visibility');
          h.style.removeProperty('opacity');
          h.style.removeProperty('top');
        }, 500);
      } catch (e) {}
    });
  }

  function closeDropdowns() {
    freezeMobileHeader();

    if (document.activeElement && typeof document.activeElement.blur === 'function') {
      try { document.activeElement.blur(); } catch (e) {}
    }

    lastInteractedCard = null;

    const isMobile = isMobileMode();

    // 1. Mobile Bottom Sheets and Dialogs
    const sheets = document.querySelectorAll(
      isMobile
        ? 'ytm-bottom-sheet-renderer, ytd-sheet-view-model, yt-sheet-view-model, ytm-menu-popup-renderer, tp-yt-paper-dialog, [role="dialog"]'
        : 'ytm-bottom-sheet-renderer, ytd-sheet-view-model, yt-sheet-view-model, ytm-menu-popup-renderer'
    );

    sheets.forEach((sheet) => {
      try { sheet.opened = false; } catch (e) {}
      let closed = false;
      if (typeof sheet.dismiss === 'function') {
        try { sheet.dismiss(); closed = true; } catch (e) {}
      }
      if (!closed && typeof sheet.close === 'function') {
        try { sheet.close(); closed = true; } catch (e) {}
      }
      if (!closed) {
        const scrim = sheet.querySelector('.bottom-sheet-scrim, .scrim, .menu-popup-scrim, .dialog-scrim');
        if (scrim) {
          try { scrim.click(); closed = true; } catch (e) {}
        }
      }
      if (!closed) {
        const closeBtn = sheet.querySelector('button[aria-label*="close" i], button[aria-label*="cancel" i], .bottom-sheet-drag-line');
        if (closeBtn) {
          try { closeBtn.click(); closed = true; } catch (e) {}
        }
      }
      try { sheet.setAttribute('hidden', ''); } catch (e) {}
      try { sheet.style.display = 'none'; } catch (e) {}
    });

    // 2. Desktop & Paper Iron Dropdowns
    const ironDropdowns = document.querySelectorAll('ytd-popup-container tp-yt-iron-dropdown, tp-yt-iron-dropdown');
    ironDropdowns.forEach((d) => {
      try {
        if (typeof d.close === 'function') d.close();
        d.opened = false;
      } catch (e) {}
    });

    // 3. Fallback backdrop scrims
    const topScrims = document.querySelectorAll(
      isMobile
        ? '.bottom-sheet-scrim, .ytm-menu-popup-scrim, tp-yt-iron-overlay-backdrop'
        : '.bottom-sheet-scrim, .ytm-menu-popup-scrim'
    );
    topScrims.forEach((s) => {
      try {
        if (typeof s.click === 'function') s.click();
        s.style.display = 'none';
      } catch (e) {}
    });
  }

  function lockMobileHeader() {
    freezeMobileHeader();
  }

  let lastActionTime = 0;
  let lastActionKey = '';
  let lastTouchTime = 0;

  function removeParentDom(parentDom, blockReason = '') {
    if (!parentDom) return;
    const tag = (parentDom.tagName || '').toUpperCase();

    // Never modify or hide popup containers, dialogs, sheets, or feed containers
    if (tag.includes('POPUP') || tag.includes('DROPDOWN') || tag.includes('SHEET') || tag.includes('OVERLAY') || tag.includes('FEED')) {
      return;
    }

    const outerCard = parentDom.closest(
      'ytm-video-with-context-renderer, ytm-compact-video-renderer, ytm-rich-item-renderer, ' +
      'ytd-rich-item-renderer, ytd-video-renderer, ytd-grid-video-renderer, ytd-compact-video-renderer, yt-lockup-view-model'
    ) || parentDom;
    const outerTag = (outerCard.tagName || '').toUpperCase();
    if (outerTag.includes('FEED') || outerTag.includes('SHEET') || outerTag.includes('POPUP')) {
      return;
    }

    lockMobileHeader();

    // Capture current scroll state and card dimensions before hiding
    const initialScrollY = window.scrollY;
    const cardRect = outerCard.getBoundingClientRect();
    const cardHeight = outerCard.offsetHeight || cardRect.height || 0;
    const isAboveViewport = cardRect.bottom <= 0;

    outerCard.classList.add('declutter-content-blocked');
    parentDom.classList.add('declutter-content-blocked');
    if (blockReason) {
      outerCard.dataset.declutterBlockedReason = blockReason;
      parentDom.dataset.declutterBlockedReason = blockReason;
    }

    // Check if enclosing section or shelf is now completely empty
    const section = outerCard.closest('ytm-item-section-renderer, ytm-shelf-renderer, ytd-shelf-renderer, ytd-reel-shelf-renderer, grid-shelf-view-model');
    if (section) {
      const allCards = section.querySelectorAll('ytm-video-with-context-renderer, ytm-compact-video-renderer, ytm-media-item, ytm-rich-item-renderer, ytd-rich-item-renderer, ytd-video-renderer');
      if (allCards.length > 0 && Array.from(allCards).every(c => c.classList.contains('declutter-content-blocked') || c === outerCard || c === parentDom)) {
        section.classList.add('declutter-content-blocked');
        section.dataset.declutterBlockedShelf = 'true';
      }
    }

    // Stabilize mobile viewport scroll position to eliminate visual jump
    if (isAboveViewport && cardHeight > 0) {
      const targetScroll = Math.max(0, initialScrollY - cardHeight);
      window.scrollTo(0, targetScroll);
    } else {
      const lockScroll = () => {
        if (Math.abs(window.scrollY - initialScrollY) > 2) {
          window.scrollTo(0, initialScrollY);
        }
      };
      requestAnimationFrame(lockScroll);
      setTimeout(lockScroll, 40);
      setTimeout(lockScroll, 120);
      setTimeout(lockScroll, 250);
    }
  }

  // Gesture/Swipe Tracking to prevent accidental trigger during scroll/slide
  let touchStartX = 0;
  let touchStartY = 0;
  let isTouchSwiping = false;

  document.addEventListener('touchstart', (e) => {
    if (e.touches && e.touches.length > 0) {
      touchStartX = e.touches[0].clientX;
      touchStartY = e.touches[0].clientY;
      isTouchSwiping = false;
    }
  }, { capture: true, passive: true });

  document.addEventListener('touchmove', (e) => {
    if (e.touches && e.touches.length > 0) {
      const dx = e.touches[0].clientX - touchStartX;
      const dy = e.touches[0].clientY - touchStartY;
      if (Math.hypot(dx, dy) > 8) {
        isTouchSwiping = true;
      }
    }
  }, { capture: true, passive: true });

  document.addEventListener('touchend', () => {
    setTimeout(() => {
      isTouchSwiping = false;
    }, 300);
  }, { capture: true, passive: true });

  function menuOnTap(event) {
    if (!isContentBlockerEnabled) return;
    if (isTouchSwiping) return;

    const { isDataFromRightHandSide, menuAction } = getActionMenuData(this);

    if (!['Block Channel', 'Block Video'].includes(menuAction)) {
      return;
    }

    let { parentDom, parentData } = getParentDomAndData(isDataFromRightHandSide, this);

    let channelData = { id: '', name: '', handle: '' };
    let videoData = { id: '', title: '' };
    let removeParent = true;
    let stopPlayer = false;

    // 0. Priority: Direct item data attached when menu item was created
    const directItemData = this._declutterData ||
                           this.data?._declutterData ||
                           this.data?.menuServiceItemRenderer?._declutterData ||
                           this.data?.listItemViewModel?._declutterData ||
                           this.componentProps?.data?._declutterData ||
                           this.componentProps?.data?.listItemViewModel?._declutterData ||
                           this._declutterBlockData ||
                           this.data?._declutterBlockData;

    if (directItemData) {
      if (menuAction === 'Block Channel') {
        channelData = {
          id: directItemData.id || directItemData.channelId || '',
          handle: directItemData.handle || directItemData.channelHandle || '',
          name: directItemData.name || directItemData.channelName || ''
        };
      } else {
        videoData = {
          id: directItemData.id || directItemData.videoId || '',
          title: directItemData.title || directItemData.videoName || directItemData.videoTitle || ''
        };
      }
      if (directItemData.videoId && !videoData.id) {
        videoData.id = directItemData.videoId;
      }
    }

    const cardSelector = 'ytm-rich-item-renderer, ytd-rich-item-renderer, ytd-video-renderer, ' +
                         'ytd-compact-video-renderer, ytd-grid-video-renderer, ytd-reel-item-renderer, ' +
                         'ytd-playlist-video-renderer, ytd-movie-renderer, yt-lockup-view-model, ' +
                         'ytm-media-item, ytm-compact-video-renderer, ytm-video-with-context-renderer, ' +
                         'ytm-reel-item-renderer, ytm-shorts-lockup-view-model, ytm-lockup-view-model, lockup-view-model, .yt-lockup-view-model, ' +
                         'ytm-channel-renderer, ytd-channel-renderer, ytm-compact-channel-renderer';

    // If popup was detached in popup container and parentDom wasn't found, find card via videoId
    if (!parentDom && videoData.id) {
      const vAnchor = document.querySelector(`a[href*="${videoData.id}"]`);
      if (vAnchor) {
        parentDom = vAnchor.closest(cardSelector);
        if (parentDom && !parentData) {
          parentData = getRawCardData(parentDom);
        }
      }
    }

    // 1. Video player context (Desktop & Mobile)
    const isPlayerContext = parentDom && (
      parentDom.tagName === 'YTD-VIDEO-PRIMARY-INFO-RENDERER' ||
      parentDom.tagName === 'YTD-WATCH-METADATA' ||
      parentDom.tagName === 'YTM-SLIM-VIDEO-METADATA-RENDERER' ||
      parentDom.tagName === 'YTM-SLIM-OWNER-RENDERER' ||
      Boolean(parentDom.closest?.('ytm-slim-video-metadata-renderer, ytm-slim-owner-renderer'))
    );

    if (isPlayerContext) {
      const pageManager = document.getElementsByTagName('ytd-page-manager')[0];
      const playerData = pageManager?.data || (pageManager?.getCurrentData && pageManager.getCurrentData());
      const player = playerData?.playerResponse;

      const ownerRenderer = document.getElementsByTagName('ytd-video-owner-renderer')[0];
      const owner = ownerRenderer?.data || (ownerRenderer?.getCurrentData && ownerRenderer.getCurrentData());

      const ownerUCID = owner?.title?.runs?.[0]?.navigationEndpoint?.browseEndpoint?.browseId;
      let playerUCID = player?.videoDetails?.channelId || ownerUCID;
      let authorName = player?.videoDetails?.author || owner?.title?.runs?.[0]?.text || '';
      let vId = player?.videoDetails?.videoId || '';
      let videoTitle = player?.videoDetails?.title || '';

      // Mobile player extraction fallback
      if (!playerUCID || !authorName) {
        const slimOwner = document.querySelector('ytm-slim-owner-renderer, .slim-owner-icon-and-title');
        if (slimOwner) {
          const a = slimOwner.querySelector('a[href*="/@"], a[href*="/channel/"]') || (slimOwner.matches('a') ? slimOwner : null);
          if (a) {
            const href = a.getAttribute('href') || '';
            const hMatch = href.match(/\/@([a-zA-Z0-9_.-]+)/i);
            const cMatch = href.match(/\/channel\/(UC[a-zA-Z0-9_-]{22})/i);
            if (cMatch) playerUCID = cMatch[1];
            if (hMatch && !channelData.handle) channelData.handle = '@' + hMatch[1];
            if (!authorName) authorName = (a.textContent || '').trim();
          }
        }
        if (!vId) {
          const urlParams = new URLSearchParams(window.location.search);
          vId = urlParams.get('v') || '';
        }
      }

      channelData = {
        id: playerUCID || channelData.id || '',
        handle: channelData.handle || (authorName ? '@' + authorName.toLowerCase().replace(/\s+/g, '') : ''),
        name: authorName || channelData.name || ''
      };
      videoData = {
        id: vId || videoData.id || '',
        title: videoTitle || videoData.title || ''
      };
      removeParent = false;
      stopPlayer = true;
    } else if (isDataFromRightHandSide) {
      // Modern lockup card in Recommendations / Home / Sheets
      const meta = parentData?._declutterBlockData || parentData?.declutterData;
      if (meta) {
        if (!channelData.id) channelData.id = meta.channelId || '';
        if (!channelData.handle) channelData.handle = meta.channelHandle || '';
        if (!channelData.name) channelData.name = meta.channelName || '';
        if (!videoData.id) videoData.id = meta.videoId || '';
        if (!videoData.title) videoData.title = meta.videoName || meta.title || '';
      }
      removeParent = false;
      stopPlayer = false;
    } else if (parentData) {
      const attrKey = parentData._declutterOriginalAttr || 'videoRenderer';
      const searchIn = filterRules[attrKey] || baseRules;
      const deepData = findChannelDataFromObject(parentData);

      let chId = getFlattenByPath(parentData, searchIn.channelId);
      if (!chId && deepData.channelId) chId = deepData.channelId;
      else if (!chId && deepData.channelHandle) chId = deepData.channelHandle;

      if (!channelData.id) channelData.id = chId || parentData._declutterBlockData?.channelId || '';
      if (!channelData.handle) channelData.handle = deepData.channelHandle || parentData._declutterBlockData?.channelHandle || '';
      if (!channelData.name) channelData.name = getFlattenByPath(parentData, searchIn.channelName) || parentData._declutterBlockData?.channelName || '';
      if (!videoData.id) videoData.id = getFlattenByPath(parentData, searchIn.videoId) || parentData._declutterBlockData?.videoId || '';
      if (!videoData.title) videoData.title = getFlattenByPath(parentData, searchIn.title) || parentData._declutterBlockData?.videoName || '';
    }

    // 2. Extract from card DOM or cache if data lookup was partial
    if (parentDom) {
      if (!videoData.id) {
        const videoAnchor = parentDom.querySelector('a[href*="watch?v="], a[href*="/shorts/"], a[href*="youtu.be/"]');
        if (videoAnchor) {
          const href = videoAnchor.getAttribute('href') || '';
          const vMatch = href.match(/(?:v=|\/shorts\/)([a-zA-Z0-9_-]{11})/);
          if (vMatch) videoData.id = vMatch[1];
        }
      }

      // Check videoChannelMap cache
      if (videoData.id && videoChannelMap.has(videoData.id)) {
        const cached = videoChannelMap.get(videoData.id);
        if (!channelData.id && cached.channelId) channelData.id = cached.channelId;
        if (!channelData.handle && cached.channelHandle) channelData.handle = cached.channelHandle;
        if (!channelData.name && cached.channelName) channelData.name = cached.channelName;
      }

      // Check stamped DOM attributes only if matching current video
      const parentVid = parentDom.dataset?.declutterVideoId;
      const isCardVidMatch = !parentVid || !videoData.id || parentVid === videoData.id;
      if (isCardVidMatch) {
        const dtCid = parentDom.getAttribute('data-declutter-channel-id') || parentDom.dataset?.declutterChannelId;
        const dtHandle = parentDom.getAttribute('data-declutter-channel-handle') || parentDom.dataset?.declutterChannelHandle;
        const dtName = parentDom.getAttribute('data-declutter-channel-name') || parentDom.dataset?.declutterChannelName;
        if (dtCid && !channelData.id) channelData.id = dtCid;
        if (dtHandle && !channelData.handle) channelData.handle = dtHandle;
        if (dtName && !channelData.name) channelData.name = dtName;
      }

      // Check DOM anchor tags
      if (!channelData.id || !channelData.handle || !channelData.name) {
        const channelAnchor = parentDom.querySelector(
          'a[href*="/@"], a[href*="/channel/"], a[href*="/c/"], #channel-name a, ytd-channel-name a, #byline a, .ytm-badge-and-byline-renderer a, ytm-badge-and-byline-renderer a, .media-channel'
        );
        if (channelAnchor) {
          const href = channelAnchor.getAttribute('href') || '';
          const hMatch = href.match(/\/@([a-zA-Z0-9_.-]+)/i);
          const cMatch = href.match(/\/channel\/(UC[a-zA-Z0-9_-]{22})/i);
          if (cMatch && !channelData.id) channelData.id = cMatch[1];
          if (hMatch && !channelData.handle) channelData.handle = '@' + hMatch[1];
          if (!channelData.name) channelData.name = (channelAnchor.textContent || '').trim();
        }

        if (!channelData.handle) {
          const handleAnchor = parentDom.querySelector('a[href*="/@"]');
          if (handleAnchor) {
            const href = handleAnchor.getAttribute('href') || '';
            const hMatch = href.match(/\/@([a-zA-Z0-9_.-]+)/i);
            if (hMatch) channelData.handle = '@' + hMatch[1];
          }
        }

        if (!channelData.name) {
          const nameEl = parentDom.querySelector('#channel-name, ytd-channel-name, #byline, .ytm-badge-and-byline-renderer, .media-channel');
          if (nameEl) {
            channelData.name = (nameEl.textContent || '').trim();
          }
        }
      }
    }

    if (channelData.handle && !channelData.handle.startsWith('@')) {
      channelData.handle = '@' + channelData.handle;
    }
    if (!channelData.handle && channelData.name) {
      channelData.handle = '@' + channelData.name.toLowerCase().replace(/\s+/g, '');
    }
    if (!channelData.name && channelData.handle) {
      channelData.name = channelData.handle.replace(/^@/, '');
    }

    const type = (menuAction === 'Block Channel') ? 'channel' : 'video';
    const info = (type === 'channel') ? channelData : videoData;
    const actionKey = type + ':' + (info.id || info.videoId || info.handle || info.name || '');

    if (event) {
      try {
        event.preventDefault();
        event.stopPropagation();
      } catch (e) {}
    }

    if (Date.now() - lastActionTime < 500 && lastActionKey === actionKey) {
      closeDropdowns();
      return;
    }
    lastActionTime = Date.now();
    lastActionKey = actionKey;

    postMessageToBridge('contextBlockData', { type, info });

    if (parentDom && !isPlayerContext) {
      removeParentDom(parentDom, actionKey);
    } else if (stopPlayer) {
      try {
        document.getElementById('movie_player')?.stopVideo();
      } catch (e) {}
      try {
        document.querySelector('video')?.pause();
      } catch (e) {}
    }

    closeDropdowns();
  }

  // Global Tap/Click Fallback Handler for Desktop & Mobile
  function handleMenuTapGlobal(event) {
    if (!isContentBlockerEnabled) return;
    if (isTouchSwiping) return;

    const target = event?.target;
    if (!target) return;

    if (event.type === 'touchend') {
      lastTouchTime = Date.now();
    }

    const itemEl = target.closest(
      'ytd-menu-service-item-renderer, yt-list-item-view-model, ytm-menu-service-item-renderer, ' +
      'ytm-button-renderer, ytm-menu-navigation-item-renderer, ytm-menu-item, ' +
      'tp-yt-paper-item, [role="menuitem"], [role="option"], .yt-list-item-view-model'
    ) || (target.innerText && (target.innerText.includes('Block Channel') || target.innerText.includes('Block Video')) ? target : null);

    if (!itemEl) return;

    const txt = (itemEl.innerText || itemEl.textContent || '').trim();
    const isBlockChannel = txt.includes('Block Channel');
    const isBlockVideo = txt.includes('Block Video');

    if (!isBlockChannel && !isBlockVideo) return;

    if (event) {
      try {
        event.preventDefault();
        event.stopPropagation();
      } catch (e) {}
    }

    const type = isBlockChannel ? 'channel' : 'video';

    // Ensure menuItem is resolved to container if user clicked on nested child element
    const menuItemContainer = itemEl.closest(
      'ytd-menu-service-item-renderer, ytm-menu-service-item-renderer, yt-list-item-view-model, tp-yt-paper-item, ytm-menu-item, [data-declutter-action]'
    ) || itemEl;

    // Check direct item data on container or itemEl
    let itemData = getObjectByPath(menuItemContainer, '__instance.props.data') ||
                   menuItemContainer.data ||
                   menuItemContainer.__data ||
                   menuItemContainer._declutterData ||
                   menuItemContainer.componentProps?.data ||
                   getObjectByPath(itemEl, '__instance.props.data') ||
                   itemEl.data ||
                   itemEl.__data ||
                   itemEl._declutterData ||
                   itemEl.componentProps?.data;

    let info = itemData?._declutterData ||
               itemData?.menuServiceItemRenderer?._declutterData ||
               itemData?.listItemViewModel?._declutterData ||
               menuItemContainer._declutterData ||
               itemEl._declutterData ||
               itemData?.declutterData;

    if (!info || (!info.id && !info.name && !info.handle && !info.title && !info.videoId)) {
      const sheet = itemEl.closest('ytm-bottom-sheet-renderer, ytd-sheet-view-model, yt-sheet-view-model, ytm-menu-popup-renderer, ytd-popup-container');
      if (sheet?._declutterBlockData) {
        const meta = sheet._declutterBlockData;
        info = (type === 'channel')
          ? { id: meta.channelId, handle: meta.channelHandle, name: meta.channelName, videoId: meta.videoId }
          : { id: meta.videoId, title: meta.videoName, videoId: meta.videoId };
      }
    }

    const cardSelector = 'ytm-rich-item-renderer, ytd-rich-item-renderer, ytd-video-renderer, ytd-compact-video-renderer, ytd-grid-video-renderer, ' +
                         'ytd-reel-item-renderer, ytd-playlist-video-renderer, ytd-movie-renderer, yt-lockup-view-model, ' +
                         'ytm-media-item, ytm-compact-video-renderer, ytm-video-with-context-renderer, ytm-reel-item-renderer, ' +
                         'ytm-shorts-lockup-view-model, ytm-lockup-view-model, lockup-view-model, .yt-lockup-view-model, ' +
                         'ytm-channel-renderer, ytd-channel-renderer, ytm-compact-channel-renderer';

    let card = (lastInteractedCard && document.contains(lastInteractedCard)) ? lastInteractedCard : itemEl.closest(cardSelector);
    if (!card && info?.videoId) {
      const vAnchor = document.querySelector(`a[href*="${info.videoId}"]`);
      if (vAnchor) {
        card = vAnchor.closest(cardSelector);
      }
    }
    if (card) {
      card = card.closest('ytm-rich-item-renderer, ytd-rich-item-renderer, ytd-compact-video-renderer, yt-lockup-view-model') || card;
    }

    let cardVideoId = card?.dataset?.declutterVideoId || '';
    if (card && !cardVideoId) {
      const vAnchor = card.querySelector('a[href*="watch?v="], a[href*="/shorts/"], a[href*="youtu.be/"]');
      if (vAnchor) {
        const vMatch = (vAnchor.getAttribute('href') || '').match(/(?:v=|\/shorts\/)([a-zA-Z0-9_-]{11})/);
        if (vMatch) cardVideoId = vMatch[1];
      }
    }
    // Discard stale info if it was attached to a reused menu item for a different video
    if (info?.videoId && cardVideoId && info.videoId !== cardVideoId) {
      info = null;
    }

    let channelData = { id: '', name: '', handle: '' };
    let videoData = { id: '', title: '' };

    if (info) {
      if (type === 'channel') {
        channelData = {
          id: info.id || info.channelId || '',
          handle: info.handle || info.channelHandle || '',
          name: info.name || info.channelName || ''
        };
      } else {
        videoData = {
          id: info.id || info.videoId || '',
          title: info.title || info.videoName || info.videoTitle || ''
        };
      }
      if (info.videoId && !videoData.id) {
        videoData.id = info.videoId;
      }
    }

    if (card) {
      const cardData = getRawCardData(card);
      if (cardData) {
        const deep = findChannelDataFromObject(cardData);
        if (!channelData.id && deep.channelId) channelData.id = deep.channelId;
        if (!channelData.handle && deep.channelHandle) channelData.handle = deep.channelHandle;
        if (!channelData.name && deep.channelName) channelData.name = deep.channelName;
        if (!videoData.id && cardData.videoId) videoData.id = cardData.videoId;
        if (!videoData.title && cardData.title) videoData.title = flattenRuns(cardData.title);
      }

      if (!videoData.id) {
        const vAnchor = card.querySelector('a[href*="watch?v="], a[href*="/shorts/"], a[href*="youtu.be/"]');
        if (vAnchor) {
          const vMatch = (vAnchor.getAttribute('href') || '').match(/(?:v=|\/shorts\/)([a-zA-Z0-9_-]{11})/);
          if (vMatch) videoData.id = vMatch[1];
        }
      }

      // Check stamped DOM attributes only if matching current video
      const cardVid = card.dataset?.declutterVideoId;
      const isCardVidMatch = !cardVid || !videoData.id || cardVid === videoData.id;
      if (isCardVidMatch) {
        const dtCid = card.getAttribute('data-declutter-channel-id') || card.dataset?.declutterChannelId;
        const dtHandle = card.getAttribute('data-declutter-channel-handle') || card.dataset?.declutterChannelHandle;
        const dtName = card.getAttribute('data-declutter-channel-name') || card.dataset?.declutterChannelName;
        if (dtCid && !channelData.id) channelData.id = dtCid;
        if (dtHandle && !channelData.handle) channelData.handle = dtHandle;
        if (dtName && !channelData.name) channelData.name = dtName;
      }

      if (videoData.id && videoChannelMap.has(videoData.id)) {
        const cached = videoChannelMap.get(videoData.id);
        if (!channelData.id && cached.channelId) channelData.id = cached.channelId;
        if (!channelData.handle && cached.channelHandle) channelData.handle = cached.channelHandle;
        if (!channelData.name && cached.channelName) channelData.name = cached.channelName;
      }

      if (!channelData.id || !channelData.handle || !channelData.name) {
        const chAnchor = card.querySelector(
          'a[href*="/@"], a[href*="/channel/"], a[href*="/c/"], #channel-name a, ytd-channel-name a, ' +
          '#byline a, .ytm-badge-and-byline-renderer a, ytm-badge-and-byline-renderer a, .media-channel'
        );
        if (chAnchor) {
          const href = chAnchor.getAttribute('href') || '';
          const hMatch = href.match(/\/@([a-zA-Z0-9_.-]+)/i);
          const cMatch = href.match(/\/channel\/(UC[a-zA-Z0-9_-]{22})/i);
          if (cMatch && !channelData.id) channelData.id = cMatch[1];
          if (hMatch && !channelData.handle) channelData.handle = '@' + hMatch[1];
          if (!channelData.name) channelData.name = (chAnchor.textContent || '').trim();
        }

        if (!channelData.handle) {
          const hAnchor = card.querySelector('a[href*="/@"]');
          if (hAnchor) {
            const hMatch = (hAnchor.getAttribute('href') || '').match(/\/@([a-zA-Z0-9_.-]+)/i);
            if (hMatch) channelData.handle = '@' + hMatch[1];
          }
        }

        if (!channelData.name) {
          const nameEl = card.querySelector('#channel-name, ytd-channel-name, #byline, .ytm-badge-and-byline-renderer, .media-channel');
          if (nameEl) {
            channelData.name = (nameEl.textContent || '').trim();
          }
        }
      }
    }

    if (channelData.handle && !channelData.handle.startsWith('@')) {
      channelData.handle = '@' + channelData.handle;
    }
    if (!channelData.handle && channelData.name) {
      channelData.handle = '@' + channelData.name.toLowerCase().replace(/\s+/g, '');
    }
    if (!channelData.name && channelData.handle) {
      channelData.name = channelData.handle.replace(/^@/, '');
    }

    const payload = (type === 'channel') ? channelData : videoData;
    const payloadKey = type + ':' + (payload.id || payload.videoId || payload.handle || payload.name || '');

    if (Date.now() - lastActionTime < 500 && lastActionKey === payloadKey) {
      closeDropdowns();
      return;
    }
    lastActionTime = Date.now();
    lastActionKey = payloadKey;

    postMessageToBridge('contextBlockData', { type, info: payload });

    if (card) {
      removeParentDom(card, payloadKey);
    }

    closeDropdowns();
  }

  document.addEventListener('click', handleMenuTapGlobal, true);

  // Hook Custom Elements
  const origDefine = window.customElements.define;
  Object.defineProperty(window.customElements, 'define', {
    configurable: true,
    enumerable: false,
    value: function (name, constructor) {
      if ([
        'ytd-menu-service-item-renderer',
        'yt-list-item-view-model',
        'ytm-menu-service-item-renderer',
        'ytm-menu-navigation-item-renderer',
        'ytm-menu-item'
      ].includes(name)) {
        const origCallback = constructor.prototype.connectedCallback;
        constructor.prototype.connectedCallback = function () {
          this.onclick = menuOnTap;

          const tagEl = () => {
            const onChannelOrSub = isChannelOrSubscriptionsPage();
            const txt = (this.innerText || this.textContent || '').trim();
            const itemData = getObjectByPath(this, '__instance.props.data') ||
                             this.data ||
                             this.__data ||
                             this._declutterData ||
                             this.componentProps?.data;
            const isBlockChannel = Boolean(
              itemData?._declutterAction === 'block_channel' ||
              itemData?.listItemViewModel?._declutterAction === 'block_channel' ||
              itemData?.menuServiceItemRenderer?._declutterAction === 'block_channel' ||
              txt.includes('Block Channel')
            );
            const isBlockVideo = Boolean(
              itemData?._declutterAction === 'block_video' ||
              itemData?.listItemViewModel?._declutterAction === 'block_video' ||
              itemData?.menuServiceItemRenderer?._declutterAction === 'block_video' ||
              txt.includes('Block Video')
            );

            if (isBlockChannel && onChannelOrSub) {
              this.style.setProperty('display', 'none', 'important');
              return;
            }

            if (isBlockChannel && !onChannelOrSub) {
              if (this.style.display === 'none') {
                this.style.removeProperty('display');
              }
            }

            if (isBlockChannel || isBlockVideo) {
              this.setAttribute('data-declutter-action', 'true');
              this.classList.add('declutter-block-btn');
            }
          };
          tagEl();
          setTimeout(tagEl, 0);

          if (origCallback) origCallback.call(this);
        };
      }
      return origDefine.call(window.customElements, name, constructor);
    }
  });

  // ==========================================================================
  // Hook Network & Data Streams (fetch, ytInitialData)
  // ==========================================================================
  const fetchEndpoints = [
    '/youtubei/v1/search',
    '/youtubei/v1/guide',
    '/youtubei/v1/browse',
    '/youtubei/v1/next',
    '/youtubei/v1/player',
    '/youtubei/v1/get_watch'
  ];

  const orgFetch = window.fetch;
  window.fetch = function (resource, init = undefined) {
    const urlStr = (resource instanceof Request) ? resource.url : String(resource);
    const isMatched = fetchEndpoints.some(u => urlStr.includes(u));

    if (!isMatched) {
      return orgFetch(resource, init);
    }

    return new Promise((resolve, reject) => {
      orgFetch(resource, init).then((resp) => {
        resp.clone().json().then((jsonResp) => {
          try {
            injectContextMenus(jsonResp);
          } catch (e) {
            console.error('[Declutter] Error transforming response:', e);
          }
          resolve(new Response(JSON.stringify(jsonResp), {
            status: resp.status,
            statusText: resp.statusText,
            headers: resp.headers
          }));
        }).catch(() => {
          resolve(resp);
        });
      }).catch(reject);
    });
  };

  // Property trap on ytInitialData
  if (typeof window.ytInitialData === 'object' && window.ytInitialData !== null) {
    injectContextMenus(window.ytInitialData);
  } else {
    let _ytInitialData = undefined;
    Object.defineProperty(window, 'ytInitialData', {
      configurable: true,
      enumerable: true,
      get() {
        return _ytInitialData;
      },
      set(val) {
        _ytInitialData = val;
        if (_ytInitialData && typeof _ytInitialData === 'object') {
          try {
            injectContextMenus(_ytInitialData);
          } catch (e) {
            console.error('[Declutter] Error injecting ytInitialData:', e);
          }
        }
      }
    });
  }

  console.log('[Declutter] Injected 3-dot context menu blocker hook.');
}());
