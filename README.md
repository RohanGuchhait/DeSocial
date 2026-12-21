# DeSocial

An open-source, distraction-free Android web container for social platforms and websites with built-in Shield filters, Content Blocker, and a Smart Timer.

## Join Closed Testing

1. **Join Google Group:** https://groups.google.com/g/desocial
2. **Become a Tester:** https://play.google.com/apps/testing/com.opensource.desocial
3. **Download on Android:** https://play.google.com/store/apps/details?id=com.opensource.desocial

---

## Features

- **Per-Platform Shield**:
  - Remove Shorts, Reels, Stories, Suggestions, Comments, Engagement metrics, Home Feed, Threads, and more on Shield-supported platforms.
  - **No Scroll**: Disable infinite scrolling on Shorts, Reels, and short-form video feeds.
  - **Content Blocker**: Block channels and videos directly from the 3-dot menu, or manage blocked channels, videos, and title keywords from the Content Blocker screen (with import/export).
  - **Remove Thumbnails**: Replace clickbait thumbnails with neutral video frames while preserving live streams, subscriptions, channels, and playlists.
- **Smart Timer**:
  - Shared usage timer across all added websites with Auto Gain, Active Recovery, Allowed Channels, 2x Double Penalty for Shorts & Reels, Cooldown breaks, Pause mode, and Anti-Tampering clock checks.
- **Clean Web Container**:
  - Add Shield-supported platforms or any website by domain name.
  - Website Theme control (Dark, Light, Default), Hide "Open in App" prompts, per-site Website Data clearing, and Home Screen shortcuts.

---

## Building

1. Clone this repository.
2. Open the project in Android Studio.
3. Sync Gradle and run the `app` configuration on an Android device or emulator (minSdk 24).

---

## License

DeSocial is free software licensed under the **GNU General Public License v3.0 (GPL-3.0)**.
See [LICENSE](LICENSE) for the full license text.

---

## Third-Party Credits & Licenses

See [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md) for complete notices.

- **BlockTube** — Copyright (c) [amitbl](https://github.com/amitbl/blocktube), licensed under **GPL-3.0**. Portions of the content filtering and 3-dot context menu injection logic are adapted from BlockTube.
- **DuckDuckGo Android** — Copyright (c) 2017–2020 [DuckDuckGo](https://github.com/duckduckgo/Android) (originally based on [webview-in-coordinatorlayout](https://github.com/takahirom/webview-in-coordinatorlayout)), licensed under **Apache-2.0**. Pull-to-refresh and nested WebView scrolling logic in `NestedScrollWebView.kt` and `ScrollAwareRefreshLayout.kt` is adapted from DuckDuckGo Android.

---

## Disclaimer

DeSocial is an independent web container and is not affiliated with or endorsed by any listed website.
