# Architecture

Technical overview of ModaFox (`org.modafox.browser`).

## Stack & Build Configuration

- **Language / Tooling:** Kotlin `2.5.0`, JVM `17`, AGP `9.5.3`, `compileSdk 37.2`, `targetSdk 37`, `minSdk 26`.
- **UI:** Jetpack Compose BOM `2026.12.00` + Material 3 (`0` XML layouts).
- **Engine:** Mozilla GeckoView `162.0.20261204170453` (telemetry, studies, and captive portal probes disabled).
- **Key Libraries:** Media3 `1.11.1` (ExoPlayer/HLS/DASH/Muxer), OkHttp `5.5.1`, Coroutines `1.11.0`, WorkManager `2.12.0`, ProfileInstaller `1.4.1`, Biometric `1.4.0`, Markwon `4.6.2`, AndroidSVG `1.4`, SimpleMagic `1.17`.
- **No Native Build:** Pure Kotlin/Java + GeckoView + JS assets (no NDK or CMake).

### Flavors, Build Types & Splits (`app/build.gradle.kts`)

- **Flavors (`distribution`):** `github` (`IS_FOSS = false`, includes GitHub update checker) and `foss` (`IS_FOSS = true`, no self-updater).
- **Build types:** `debug` (`.debug` suffix, debuggable) and `release` (R8 minification + resource shrinking; disable via `-PskipMinify`).
- **ABI splits:** `arm64-v8a`, `armeabi-v7a`, `x86_64`, plus universal APK. Pass `-PonlyAbi=arm64-v8a` for single-ABI dev builds.

## Runtime Layers

1. **GeckoView & Delegates (`browser/webview/`, `browser/delegates/`):**
   - `ModaFoxGecko` owns the shared `GeckoRuntime`, privacy/telemetry settings, `SecureDns`, `ModaFoxWebCompat`, `ModaFoxAutofill` (Credential Manager passkeys + autofill), and `GeckoWebNotifications`.
   - `ModaFoxWebView` wraps `GeckoView`/`GeckoSession` and feeds state into `MainUiState` and `MainActivity`.
2. **Built-in WebExtension (`app/src/main/assets/modafox-ext/`):**
   - ID `modafox@modafox.org` (`ModaFox Engine Bridge`).
   - Uses `geckoViewAddons`, `nativeMessaging`, `webRequestBlocking`, `cookies`, `browsingData`, `tabs`, and the `modafoxAddons` experiment API to bridge privileged Gecko functionality with Kotlin.
3. **Injected JS Runtime (`app/src/main/assets/JavaScript/`):**
   - Loaded via `JsAssetLoader` and coordinated by `modafox_runtime.js`.
   - Handles Readability extraction (`readability.js`), media detection/playback (`media_scanner.js`, `video_takeover.js`, `background_playback.js`), touch/scroll tracking, hit-testing, desktop mode, and notification/input bridges.
4. **Compose UI (`browser/`, `ui/theme/`, feature packages):**
   - Material 3 screens backed by immutable UI state models.
   - `BrandConfig.kt` centralizes repository, update manifest, issue, and legal document URLs.

## Package Map (`org.modafox.browser`)

| Package | Scope |
| --- | --- |
| `app`, `base`, `util` | `ModaFoxApplication`, shared Activity/lifecycle helpers, utilities. |
| `browser` | `MainActivity`, `MainScreen`, `MainUiState`, address bar, `SearchOverlay`, search engines/suggestions, plus `cookiescontrol`, `delegates`, `dialogs`, `find`, `home`, `menu`, `reader`, `sheets`, `siteinfo`, `toolbar`, `video`, `webview`. |
| `tabs` | `TabManager`, `TabDatabase`, `TabSessionManager`, `InactiveTabsPolicy` (suspension), `TabGroupCardAndModal`, `TabMenuScreen`, `TabStrip`, `RecentlyClosedSheet`, thumbnail cache. |
| `extensions` | AMO & `.xpi` installation, isolated extension process + crash recovery, `ExtensionHost`, `ExtensionPrompt`, `ExtensionUpdateWorker`, per-profile state, UI. |
| `downloads` | Multi-part `ParallelDownloader`, `ModaFoxDownloadManager`, workers/services, unified `DownloadsScreen`, scheduler, speed/host limiters, `mega/`. |
| `mediacapture`, `media` | Stream detection, HLS/DASH manifest parsing, Media3 muxing, previews, and `MediaPlaybackService` background playback. |
| `translation` | On-device GeckoView translations (`ModaFoxTranslations`, `TranslateBar`). |
| `privacy`, `profiles` | `AppLockActivity`, `DeviceAuthGate`, `BrowsingDataCleaner`, `DeleteBrowsingDataScreen`, `IncognitoNotification`, `TrackingParams`, `PrivacyGuard`, multi-profile isolation. |
| `bookmarks`, `history`, `shortcuts`, `customtab`, `setup`, `crash`, `update`, `settings`, `ui` | Bookmarks, history, home shortcuts, Custom Tabs, onboarding, local crash handling, SHA-256 update checker, modular Compose settings panes, shared theme & components. |

## Runtime & R8 Invariants

- **Built-in WebExtension ID (`modafox@modafox.org`)** must stay identical in `app/src/main/assets/modafox-ext/manifest.json`, `ModaFoxGecko.kt`, and `ModaFoxExtensions.kt`.
- **ProGuard / R8 (`app/proguard-rules.pro`):** Must keep `@JavascriptInterface` methods, `ListenableWorker` constructors, persisted `org.modafox.browser.**` enum `values()`/`valueOf()`, GeckoView, OkHttp/Okio, and AndroidSVG classes.
- **Dynamic `FileProvider`:** Uses `${applicationId}.fileprovider` / `$packageName.fileprovider` so debug and release builds coexist cleanly.
- **Intent/Broadcast Actions:** Always use the `org.modafox.browser.*` prefix.
