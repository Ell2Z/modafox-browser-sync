# Architecture

Technical overview of ModaFox (`org.modafox.browser`).

## Stack

| Layer | Details |
| --- | --- |
| Language & Build | Kotlin `2.5.0`, JDK `17`, AGP `9.5.3`, `compileSdk 37.2`, `targetSdk 37`, `minSdk 26` |
| UI | Jetpack Compose BOM `2026.12.00` + Material 3 (`0` XML layouts) |
| Browser Engine | Mozilla GeckoView `162.0.20261214154921` (telemetry, studies, and captive portal checks disabled) |
| Key Libraries | Media3 `1.11.1`, OkHttp `5.5.1`, Coroutines `1.11.0`, WorkManager `2.12.0`, ProfileInstaller `1.4.1`, Biometric `1.4.0`, Markwon `4.6.2`, AndroidSVG `1.4`, SimpleMagic `1.17`, ZXing Core `3.6.0`, CameraX `1.7.0` |
| Native Code | None — pure Kotlin/Java + GeckoView + JS assets (no NDK/CMake) |

### Build Variants (`app/build.gradle.kts`)

- **Flavors (`distribution`):** `github` (`IS_FOSS = false`, includes GitHub update checker) and `foss` (`IS_FOSS = true`, no self-updater).
- **Build types:** `debug` (`.debug` suffix, debuggable, silent startup update checks skipped), `dev` (`.dev` suffix, `ModaFox Dev` label, non-debuggable, R8 minification + resource shrinking, release keystore signing, `UPDATE_CHANNEL = "beta"`), and `release` (R8 minification + resource shrinking, `UPDATE_CHANNEL = "stable"`; bypass R8 with `-PskipMinify`).
- **ABI splits:** `arm64-v8a`, `armeabi-v7a`, `x86_64`, plus universal APK. Pass `-PonlyAbi=arm64-v8a` for fast single-ABI dev builds.
- **Generated resources:** `GenerateShortcutsXmlTask` substitutes `@APPLICATION_ID@` in `src/main/res-templates/xml/shortcuts.xml` per variant so static launcher shortcuts target the concrete package (`org.modafox.browser`, `.dev`, or `.debug`).
- **Baseline profile:** `app/src/main/baseline-prof.txt` covers cold start, UI overlays, DevTools, and library screens (packaged via `ProfileInstaller` in release builds).

## Runtime Layers

1. **GeckoView & Delegates (`browser/webview/`, `browser/delegates/`):**
   - `ModaFoxGecko` manages the shared `GeckoRuntime`, privacy preferences, `SecureDns`, `ModaFoxWebCompat`, `ModaFoxAutofill` (Credential Manager passkeys + autofill), and `GeckoWebNotifications`.
   - `ModaFoxWebView` wraps `GeckoView`/`GeckoSession` and pushes state updates to `MainUiState` and `MainActivity`.
2. **Built-in WebExtension (`app/src/main/assets/modafox-ext/`):**
   - ID: `modafox@modafox.org` (`ModaFox Engine Bridge`).
   - Bridges privileged Gecko APIs (`geckoViewAddons`, `nativeMessaging`, `webRequestBlocking`, `cookies`, `browsingData`, `tabs`, and the `modafoxAddons` experiment API) to Kotlin.
3. **Injected JS Runtime (`app/src/main/assets/JavaScript/`):**
   - Loaded via `JsAssetLoader` and coordinated by `modafox_runtime.js`.
   - Runs Readability (`readability.js`), media detection and video controls (`media_scanner.js`, `video_takeover.js`), image hit-testing (`image_hit_test.js`), and scroll/canvas/bottom-nav/link-touch tracking inside the CSP-immune built-in WebExtension content script; loads DevTools (`devtools_agent.js`) on demand, plus page-world bridges (`background_playback.js`, `web_notification_bridge.js`, input pickers, and fullscreen popup guard).
4. **Compose UI & OS Integrations (`browser/`, `ui/`, feature packages):**
   - Material 3 screens driven by immutable UI state models, hardware keyboard shortcut dispatch (`MainKeyboardDelegate`), home screen search widgets (`ModaFoxSearchWidgetProvider` — Pill & Rounded Square), Android 14+ share sheet receiver (`ShareActionReceiver`), and optional incognito share target (`IncognitoShareTarget`).
   - `BrandConfig.kt` centralizes repository, update, issue, and legal URLs.

## Package Map (`org.modafox.browser`)

| Package | Responsibility |
| --- | --- |
| `app`, `base`, `util` | `ModaFoxApplication`, shared Activity/lifecycle helpers, utilities |
| `browser` | `MainActivity`, `MainScreen`, `MainUiState`, address bar, `SearchOverlay`, search engines/suggestions/keyword shortcuts (`SearchShortcutStore`, `SearchShortcutIcon`), `ShareActionReceiver`, plus subpackages (`cookiescontrol`, `delegates`, `devtools`, `dialogs`, `find`, `home`, `localfile`, `menu`, `qr`, `reader`, `sheets`, `siteinfo`, `suggestions`, `toolbar`, `video`, `webview`, `widget`) |
| `tabs` | Tab lifecycle & persistence (`TabManager`, `TabDatabase`, `TabSessionManager`), inactive suspension (`InactiveTabsPolicy`), desktop `TabStrip`, tab groups, switcher UI, thumbnails, recently closed |
| `extensions` | AMO & `.xpi` installs, isolated extension process + crash recovery, `ExtensionDelegates` (`DownloadDelegate`, `BrowsingDataDelegate`), `DebuggerDelegate`, `ExtensionHost` popup/options session parity, `ExtensionUpdateWorker`, per-profile & unsigned state persistence |
| `downloads` | Multi-part `ParallelDownloader`, `ModaFoxDownloadManager`, auto-tuning, background workers/services, unified `DownloadsScreen`, scheduler, limiters, `mega/` |
| `mediacapture`, `media` | Stream detection, HLS/DASH parsing, Media3 muxing, previews, `MediaPlaybackService` background playback |
| `translation` | On-device GeckoView translations (`ModaFoxTranslations`, `TranslateBar`) |
| `privacy`, `profiles` | `AppLockActivity`, `DeviceAuthGate`, `IncognitoLockOverlay`, `IncognitoShareTarget`, `BrowsingDataCleaner`, `TrackingParams`, `PrivacyGuard`, incognito helpers, isolated multi-profile support |
| `bookmarks`, `history`, `shortcuts` | Nested bookmarks with import/export, browsing history, customizable home shortcuts |
| `customtab`, `setup`, `backup`, `crash`, `update`, `settings`, `ui` | Android Custom Tabs, onboarding, SAF `.modafox` AES-256-GCM backup & restore, local crash logs, dual-channel (`Stable`/`Beta`) SHA-256 update checker, modular adaptive list-detail Compose settings, shared theme & components |

## Runtime & R8 Invariants

- **Built-in WebExtension ID (`modafox@modafox.org`):** Must match across `app/src/main/assets/modafox-ext/manifest.json`, `ModaFoxGecko.kt`, and `ModaFoxExtensions.kt`.
- **ProGuard / R8 (`app/proguard-rules.pro`):** Keep `@JavascriptInterface` methods, `ListenableWorker` constructors, persisted `org.modafox.browser.**` enum `values()`/`valueOf()`, GeckoView, OkHttp/Okio, and AndroidSVG classes.
- **Dynamic `FileProvider`:** Always use `${applicationId}.fileprovider` / `$packageName.fileprovider` so `release`, `dev`, and `debug` builds coexist.
- **Intent & Broadcast Actions:** Always prefix custom actions with `org.modafox.browser.`.
- **Centralized URLs:** Keep repository, update, and legal links in [BrandConfig.kt](../app/src/main/java/org/modafox/browser/BrandConfig.kt).
