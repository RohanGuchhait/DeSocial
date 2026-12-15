# DeSocial

An open-source, distraction-free Android web container for social media platforms with built-in Shield filters, YouTube Content Blocker, Playback Speed controls, and a Smart Timer.

## Join Closed Testing

1. **Join Google Group:** https://groups.google.com/g/desocial
2. **Download on Android:** https://play.google.com/store/apps/details?id=com.opensource.desocial
3. **Opt in via Web (if the Android link doesn't work):** https://play.google.com/apps/testing/com.opensource.desocial

---

## Features

- **Per-Platform Shield**:
  - Remove Reels, Shorts, Stories, Suggestions, Comments, Engagement metrics, Home Feed, and more across YouTube, Instagram, X (Twitter), and Reddit.
  - **Playback Speed**: Set custom video playback speed (`0.25x`–`3x`) per platform, with hold-on-video to temporarily switch between original and custom speed, and live-edge protection for live streams.
  - **YouTube Content Blocker**: Block channels and videos directly from YouTube's 3-dot menu, or block channels, videos, and video title keywords from the dedicated Content Blocker manager.
  - **Remove Thumbnails**: Replace clickbait YouTube thumbnails with neutral video frames (`hq2.jpg`) while preserving live streams, subscriptions, channels, and playlists.
- **Smart Timer**:
  - Shared daily/session usage timer across web apps with Auto Recovery, 2x Double Penalty for Shorts/Reels, Cooldown breaks, Anti-Tampering clock checks, and optional YouTube exclusion.
- **Clean Web Container**:
  - Website theme control (Dark, Light, Default), Hide "Open in App" prompts, per-site Website Data clearing, and pinned home screen shortcuts.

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

- **BlockTube** — Copyright (c) [amitbl](https://github.com/amitbl/blocktube), licensed under **GPL-3.0**. Portions of the YouTube InnerTube interception and 3-dot context menu injection logic are adapted from BlockTube.
- **DuckDuckGo Android** — Copyright (c) 2017–2020 [DuckDuckGo](https://github.com/duckduckgo/Android) (originally based on [webview-in-coordinatorlayout](https://github.com/takahirom/webview-in-coordinatorlayout)), licensed under **Apache-2.0**. Pull-to-refresh and nested WebView scrolling logic in `NestedScrollWebView.kt` and `ScrollAwareRefreshLayout.kt` is adapted from DuckDuckGo Android.

---

## Disclaimer

DeSocial is an independent web container and is not affiliated with or endorsed by any listed website.
