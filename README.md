<div align="center">
  <img src="docs/assets/logo.svg" width="96" height="96" alt="ModaFox Logo" />
  <h1>ModaFox</h1>
  <p>Android browser built on Mozilla GeckoView with Firefox add-ons, media capture, and a built-in download manager.</p>
  <p>
    <a href="https://github.com/abidhasansojib/modafox-browser/releases/latest"><img src="https://img.shields.io/github/v/release/abidhasansojib/modafox-browser?style=flat-square&logo=github&color=F97316&label=Release" alt="Latest Release" /></a>
    <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=flat-square" alt="Android 8.0+" />
    <img src="https://img.shields.io/badge/GeckoView-162-FF7139?style=flat-square" alt="GeckoView 162" />
    <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPLv3-blue?style=flat-square" alt="GPLv3" /></a>
  </p>
  <p>
    <img src="docs/assets/preview.png" alt="ModaFox — Feature-Rich Android Browser" width="100%" />
  </p>
</div>

## Download

Signed APKs (`arm64-v8a`, `armeabi-v7a`, `x86_64`, `universal`) with SHA-256 checksums and built-in updates.

<p><a href="https://github.com/abidhasansojib/modafox-browser/releases/latest"><img src="https://raw.githubusercontent.com/Kunzisoft/Github-badge/main/get-it-on-github.png" alt="Get it on GitHub" height="60" /></a> <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/abidhasansojib/modafox-browser"><img src="https://raw.githubusercontent.com/ImranR98/Obtainium/main/assets/graphics/badge_obtainium.png" alt="Get it on Obtainium" height="60" /></a> <a href="https://rookieenough.github.io/Orion-Data/app/?id=modafox-browser"><img src="https://raw.githubusercontent.com/RookieEnough/Orion-Store/main/assets/orion-badge.png" alt="Get it on Orion Store" height="60" /></a></p>

> [!TIP]
> **Choose Your Release Channel — Stable & Dev Install Side-by-Side**
>
> | Channel | Package ID | Update Schedule | Best For |
> | :--- | :--- | :--- | :--- |
> | **Stable** · [Download Latest](https://github.com/abidhasansojib/modafox-browser/releases/latest) | `org.modafox.browser` | Every ~1–2 weeks (follows GeckoView releases) | Everyday browsing & stability |
> | **ModaFox Dev** · [Prereleases](https://github.com/abidhasansojib/modafox-browser/releases) | `org.modafox.browser.dev` | Whenever new features or fixes are ready (no fixed schedule) | Trying new features & fixes early |
>
> **ModaFox Dev** runs on its own package ID and built-in beta update channel, so you can install it alongside **Stable** without touching your Stable data or updates.

## Features

- **Privacy & Isolation** — No telemetry; Enhanced Tracking Protection, Total Cookie Protection, DNS-over-HTTPS, isolated profiles, and App / Incognito Lock.
- **Firefox Add-ons** — Install extensions from AMO or local `.xpi` files with isolated processes, auto-updates, and incognito support.
- **Customizable Browsing** — Top or bottom address bar, tab groups, auto-suspend, Reader Mode, QR scanner, search widgets, keyword shortcuts, Web Inspector, WebAuthn passkeys, and on-device translation.
- **Download Manager** — Multi-part parallel downloads with pause/resume, speed limits, scheduling, custom folders, and APK installs.
- **Media Capture** — Detects video, audio, HLS, and DASH streams for preview or download, with PiP and background playback.

## Screenshots

<details>
<summary>View app screenshots (6)</summary>

<p>
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="135" alt="Home screen" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/6.png" width="135" alt="Web browsing" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="135" alt="Tab switcher" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" width="135" alt="Browser menu" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" width="135" alt="Firefox add-ons" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/5.png" width="135" alt="Downloads" />
</p>

</details>

## Build from Source

Requires **JDK 17** and Android SDK (`compileSdk 37.2`, `minSdk 26`).

```bash
./gradlew installGithubDebug -PonlyAbi=arm64-v8a
```

Docs: [Website](https://abidhasansojib.github.io/modafox-browser/) · [Architecture](docs/ARCHITECTURE.md) · [Features](docs/FEATURES.md) · [Notes & Limitations](docs/NOTES.md) · [Development](docs/DEVELOPMENT.md) · [Changelog](CHANGELOG.md)

## License & Attribution

Licensed under [GPLv3](LICENSE). Based on [Clint Gecko](https://github.com/jhaiian/ClintGecko) (`v1.0.6-r2`, commit `143d24c`). See [Attribution.md](Attribution.md).
