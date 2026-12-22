# ModaFox — AI Agent Instructions

Operating rules for AI coding agents working in this repository.
For architecture, features, and local setup, see [docs/README.md](docs/README.md).

## Project Context

- **App / Package:** `ModaFox` (`org.modafox.browser`, debug: `org.modafox.browser.debug`)
- **Repository:** `abidhasansojib/modafox-browser` (`dev` = active development & PR target, `main` = stable releases)
- **Stack:** Kotlin `2.5.0`, AGP `9.5.3`, Compose BOM `2026.12.00`, GeckoView `162`, JDK `17`, `compileSdk 37.2`, `minSdk 26`, 0 XML layouts, no NDK/C++.
- **License:** GPLv3. Preserve `LICENSE`, `Attribution.md`, and upstream copyright headers; never reintroduce Clint Gecko branding or donation links.

## Workflow Rules

- **Read docs first:** Check [docs/FEATURES.md](docs/FEATURES.md) so you do not duplicate work or reintroduce intentionally removed upstream features.
- **Plan and read selectively:** Identify target files with search/grep first and read only the needed line ranges.
- **Keep the repo clean:** No dead code, commented-out blocks, placeholder TODOs, or speculative abstractions. Remove unused code and strings when deleting features.
- **Keep docs in sync:** Update [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) or [docs/FEATURES.md](docs/FEATURES.md) when behavior or features change.
- **Git hygiene:** Open pull requests against `dev` (branching `feat/*`, `fix/*` off `dev`); `main` is promoted from `dev` for stable releases. Use Conventional Commits (`feat(scope):`, `fix(scope):`, `perf(scope):`); the release workflow builds `CHANGELOG.md` from them, so never hand-edit it for unreleased work. `docs`, `chore`, `style`, `ci`, `test`, and `build` commits are excluded.
- **Translations:** When adding or changing a string in `values/strings.xml`, add it to every `values-<lang>/strings.xml` in the same change. Keep keys, placeholders (`%s`, `%1$d`), and `\uXXXX` escapes intact; escape apostrophes (`\'`). Never finish a task that touches strings without verifying every locale has the same keys (except `translatable="false"`), and never leave a string untranslated or in English.

## Documentation Format

Write docs for both humans and AI agents, following the style of [docs/FEATURES.md](docs/FEATURES.md):

- **Scannable:** One bullet per capability, led by a bold label (`- **Label:** ...`) under a short `###` heading; no long prose paragraphs.
- **Anchored:** Name the real package, class, or file in backticks (`tabs/`, `InactiveTabsPolicy`) so agents can grep it.
- **Factual and current:** Describe behavior that exists now. Record removed upstream features only in the "Removed" sections of FEATURES.md.
- **One home per fact:** Features in `FEATURES.md`, structure and invariants in `ARCHITECTURE.md`, setup and CI in `DEVELOPMENT.md`; link instead of duplicating.
- **Tables for maps and lists of files/commands;** fenced code blocks for commands.
- Keep the root `README.md` a short overview that links into `docs/`.

## Coding & UI Standards

- **100% Jetpack Compose + Material 3:**
  - Never use XML layouts (`res/layout/*.xml`), `RecyclerView`/`Adapter`, `ViewPager2`, `Fragment`, `ViewBinding`, `AsyncTask`, Material 2 (`androidx.compose.material.*` except `material-icons-extended`), deprecated `Divider` (use `HorizontalDivider`), `onBackPressed()` (use `BackHandler` / `OnBackPressedDispatcher`), or `systemUiVisibility`.
  - Use Material 3 components, `WindowInsets`, `LazyColumn`/`LazyVerticalGrid` with stable keys, `remember`/`derivedStateOf`, and immutable state models.
  - Keep disk, network, and heavy work off the main thread using Coroutines (`Dispatchers.IO` / `lifecycleScope`).
- **Design reference (`abidhasansojib/onyx-browser`):**
  - Use only for visual/UX inspiration (palettes, spacing, icon style). Never copy legacy WebView/XML/`RecyclerView` code or Onyx branding.
  - If cloning locally, shallow-clone outside the repo (`/tmp/onyx-ref`).
- **Runtime & R8 invariants:**
  - Use **stable** GeckoView releases only (`org.mozilla.geckoview:geckoview`, never `geckoview-beta` or `geckoview-nightly`). Check the [GeckoView API Changelog](https://mozilla.github.io/geckoview/javadoc/mozilla-central/org/mozilla/geckoview/doc-files/CHANGELOG) before bumping and adapt callers/delegates accordingly.
  - Keep repository, update, and legal URLs centralized in [BrandConfig.kt](app/src/main/java/org/modafox/browser/BrandConfig.kt).
  - Keep the built-in WebExtension ID identical (`modafox@modafox.org`) across `app/src/main/assets/modafox-ext/manifest.json`, `ModaFoxGecko.kt`, and `ModaFoxExtensions.kt`.
  - Cover any new `@JavascriptInterface`, WorkManager `ListenableWorker`, or persisted enum in [app/proguard-rules.pro](app/proguard-rules.pro).
  - Keep `FileProvider` dynamic (`${applicationId}.fileprovider` / `$packageName.fileprovider`) and prefix custom intent/broadcast actions with `org.modafox.browser.`.

## Build & Environment Rules

- **Default iteration loop:**
  - Compile check: `./gradlew compileGithubDebugKotlin`
  - Install on device: `./gradlew installGithubDebug -PonlyAbi=arm64-v8a`
  - Launch: `adb shell monkey -p org.modafox.browser.debug -c android.intent.category.LAUNCHER 1`
- **Release builds:** Run `./gradlew assembleGithubRelease` only at release checkpoints.
- **Secrets & disk:** Never commit keystores (`*.jks`), `local.properties`, or tokens. Do not install Android Emulator/AVD images; test on a physical device over Wireless ADB.
