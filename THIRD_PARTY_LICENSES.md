# Third-Party Licenses & Attributions

DeSocial is licensed under the **GNU General Public License v3.0 (GPL-3.0)**. See [LICENSE](LICENSE) for the full license text.

This project incorporates and adapts code from the following open-source projects:

---

## 1. BlockTube

- **Author / Copyright:** Copyright (c) amitbl
- **Repository:** https://github.com/amitbl/blocktube
- **License:** GNU General Public License v3.0 (GPL-3.0)
- **Used in:**
  - `app/src/main/assets/filters/youtube/features/content_blocker_inject.js`
  - `app/src/main/assets/filters/youtube/features/content_blocker.js`
- **Modifications:** Adapted for Android WebView (`m.youtube.com`), adding title-keyword blocking and an Android `JavascriptInterface` bridge for persisting blocked channels and videos in DeSocial (modified 2026-11-30).

---

## 2. DuckDuckGo Android & webview-in-coordinatorlayout

- **Copyright:** Copyright (c) 2017–2020 DuckDuckGo
- **Repository:** https://github.com/duckduckgo/Android
- **Originally based on:** https://github.com/takahirom/webview-in-coordinatorlayout
- **License:** Apache License, Version 2.0 (compatible with GPL-3.0)
- **Used in:**
  - `app/src/main/java/com/opensource/desocial/ui/web/NestedScrollWebView.kt`
  - `app/src/main/java/com/opensource/desocial/ui/web/ScrollAwareRefreshLayout.kt`
- **Modifications:** Adapted pull-to-refresh top-overscroll tracking and `NestedScrollingChild3` handling for DeSocial's WebView container.

```text
Licensed under the Apache License, Version 2.0 (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at

    http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.
```
