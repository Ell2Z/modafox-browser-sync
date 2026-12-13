# ModaFox — AI Agent Instructions

Operating rules for AI coding agents working in this repository.
For architecture, features, roadmap, and local setup, see [docs/README.md](docs/README.md).

## Project Context

- **App / Package:** `ModaFox` (`org.modafox.browser`, debug: `org.modafox.browser.debug`)
- **Repository:** `abidhasansojib/modafox-browser` (`main` = active development)
- **Stack:** Kotlin `2.5.0`, AGP `9.5.3`, Compose BOM `2026.12.00`, GeckoView `162`, JDK `17`, `compileSdk 37.2`, `minSdk 26`, 0 XML layouts, no NDK/C++.
- **License:** GPLv3. Preserve `LICENSE`, `Attribution.md`, and upstream copyright headers; do not reintroduce Clint Gecko branding or donation links.

## Workflow Rules

- **Read docs before changing code:** Check [docs/FEATURES.md](docs/FEATURES.md) so you do not duplicate completed work or reintroduce intentionally removed upstream features.
- **Plan and read selectively:** Identify target files before editing. Use search/grep first and read only relevant line ranges.
- **Keep the repo clean:** No dead code, commented-out blocks, placeholder TODOs, or speculative abstractions. Remove unused code and string resources when deleting features.
- **Sync docs with changes:** Update [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) or [docs/FEATURES.md](docs/FEATURES.md) when behavior or features change.
- **Git hygiene:** Work on `main` or branches off `main` (`feat/*`, `fix/*`).

## Coding & UI Standards

- **100% Jetpack Compose + Material 3:**
  - Do not use XML layouts (`res/layout/*.xml`), `RecyclerView`/`Adapter`, `ViewPager2`, `Fragment`, `ViewBinding`, `AsyncTask`, Material 2 (`androidx.compose.material.*` except `material-icons-extended`), deprecated `Divider` (use `HorizontalDivider`), deprecated `onBackPressed()` (use `BackHandler` / `OnBackPressedDispatcher`), or deprecated `systemUiVisibility`.
  - Use Material 3 components, `WindowInsets`, `LazyColumn`/`LazyVerticalGrid` with stable keys, `remember`/`derivedStateOf`, and immutable state models.
  - Run disk, network, and heavy work on Kotlin Coroutines (`Dispatchers.IO` / `lifecycleScope`), never on the main thread.
- **Design reference (`abidhasansojib/onyx-browser`):**
  - Use only for visual/UX inspiration (palettes, spacing, icon style). Never copy legacy WebView/XML/`RecyclerView` code or Onyx branding.
  - If cloning locally, clone shallowly outside the repo (`/tmp/onyx-ref`).
- **Runtime & R8 invariants:**
  - Only use **stable** GeckoView releases (`org.mozilla.geckoview:geckoview`, never `geckoview-beta` or `geckoview-nightly`). Before or when updating GeckoView, check the official [GeckoView API Changelog](https://mozilla.github.io/geckoview/javadoc/mozilla-central/org/mozilla/geckoview/doc-files/CHANGELOG) for breaking changes, deprecations, and new APIs and adapt ModaFox accordingly.
  - Keep repository, update, and legal URLs centralized in [BrandConfig.kt](app/src/main/java/org/modafox/browser/BrandConfig.kt).
  - Keep the built-in WebExtension ID identical (`modafox@modafox.org`) across `app/src/main/assets/modafox-ext/manifest.json`, `ModaFoxGecko.kt`, and `ModaFoxExtensions.kt`.
  - Ensure any new `@JavascriptInterface`, WorkManager `ListenableWorker`, or persisted enum is covered by [app/proguard-rules.pro](app/proguard-rules.pro).
  - Keep `FileProvider` dynamic (`${applicationId}.fileprovider` / `$packageName.fileprovider`) and prefix custom intent/broadcast actions with `org.modafox.browser.`.

## Build & Environment Rules

- **Default iteration loop:**
  - Compile check: `./gradlew compileGithubDebugKotlin`
  - Install on device: `./gradlew installGithubDebug -PonlyAbi=arm64-v8a`
  - Launch: `adb shell monkey -p org.modafox.browser.debug -c android.intent.category.LAUNCHER 1`
- **Release builds:** Run `./gradlew assembleGithubRelease` only at release checkpoints.
- **Secrets & disk:** Never commit keystores (`*.jks`), `local.properties`, or tokens. Do not install Android Emulator/AVD images; test on a physical device over Wireless ADB.
