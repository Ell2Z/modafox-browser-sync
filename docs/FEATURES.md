# Features

Current ModaFox capabilities and a record of upstream features intentionally removed.

## Implemented Features

### Browsing & Web Platform
- **GeckoView Engine:** Mozilla GeckoView `162.x` with telemetry, studies, and captive portal checks disabled.
- **Address Bar & Search:** Top or Bottom bar placement with a quick New Tab (`+`) toolbar button; horizontal tab-swipe with threshold haptics and adjacent-tab preview; Brave Search default with custom engines; Search Suggestions auto-matched to the active engine; Search Overlay with clean input + clickable current-page quick card (`Share`/`Copy`/`Edit URL`), quick Home button, cached IME position, and a privacy-safe clipboard card (`Link you copied` / `Text you copied`) with preview reveal and search-bar fill actions.
- **Homepage:** Single clean responsive homepage with Fox-M hero branding, customizable shortcut grid (with folders & drag-reorder), and optional Recently Visited card.
- **Error Pages (`ModaFoxErrorPage`):** Material-themed error pages with hero fox illustrations (`ModaFoxErrorIllustrations`), `ConnectivityManager` auto-retry when back online, crash-loop detection with `SessionState` recovery, and web-search fallback on DNS/connection failures.
- **Reader Mode (`browser/reader/`):** Mozilla Readability extraction with article header and live typography/theme controls.
- **Web Platform:** Android 14+ Credential Manager WebAuthn passkeys and Autofill (`ModaFoxAutofill`), native Gecko Web Notifications (`GeckoWebNotifications`), unified queued Material 3 web permission bottom sheet (`WebPermissionDialog`) for camera/mic/location/notifications/clipboard/local-network/storage-access, Web Share API, form resubmission confirmation, folder upload prompts, Desktop Mode, Find in Page, Site Info, Cookies Control, and Android Custom Tabs (with downloads, file uploads, JS dialogs, cross-origin popup guard, fullscreen video, and per-site Desktop Mode).
- **Bookmarks (`bookmarks/`):** Nested folder hierarchy with live recursive folder search, create/edit bookmark and create/rename/move folder dialogs, item & folder context menus, multi-select batch actions, sort controls, and HTML/JSON import & export (`BookmarkManager`).

### Tabs & Groups (`tabs/`)
- **Tab Switcher:** Segmented Normal/Incognito switcher, active tab highlighting, drag reorder, multi-select, recently closed tabs, empty state without auto-spawning tabs, floating title-based close Undo toast, and Delete Browsing Data / Close All Tabs actions.
- **Tab Groups:** Chrome-style 2×2 preview folder cards with a floating inline-editable group modal.
- **Tab Suspension & Session Restore:** Manual suspension and configurable inactive auto-suspend (`InactiveTabsPolicy`), Sleeping card badges, session/translation restoration on resume, and persisted GeckoView `SessionState` across app restarts (preserving back/forward history, scroll position, and form state for both active and deferred tabs).

### Extensions (`extensions/`)
- Install from Mozilla Add-ons (AMO) or local `.xpi` files (including direct `ACTION_VIEW` intents).
- Isolated extension process with foreground auto-respawn and crash recovery dialog, `onPageAction`, full `SessionTabDelegate` (`onCloseTab`, `onUpdateTab`, private `onNewTab`), `openOptionsPageInTab`, popup back navigation, per-extension incognito toggle, per-profile state, and WorkManager background auto-updates (`ExtensionUpdateWorker`).

### Translations (`translation/`)
- On-device GeckoView translations with startup engine/language warmup and metadata caching (`ModaFoxTranslations.warmup`), Auto-Detect → Target flow, `Translate Into` picker, auto-translate toggle, `preferredLanguages` filtering, quiet address-bar indicator by default (with optional automatic popup), bottom-aware `TranslateBar` with one-tap swap, mobile-data model download prompt, storage management, and suspended-tab recovery.

### Download Manager (`downloads/`)
- Unified Queue + Library list (`DownloadsScreen`), category filter tabs, Material 3 add-download bottom sheet (`DownloadRequestDialog`) with auto-detected external downloader handoff (excluding browsers/ModaFox), Material 3 manual add-download sheet, and direct system APK installer launch.
- Multi-part `ParallelDownloader` with automatic splitting/threading (`DownloadAutoTuner`), background disk writing (`DownloadFileWriter`), range probing, non-resumable stall recovery, pause/resume/cancel notifications, stall monitor, speed & per-host limiters, scheduler, custom SAF folders, Android 14+ transfer progress reporting, and MEGA link downloads.

### Media Capture & Playback (`mediacapture/`, `media/`, `browser/video/`)
- Detects webpage video, audio, subtitle, HLS/M3U8, and DASH streams; probes resolution/codecs; previews media; and downloads/muxes streams with Media3 via the borderless floating video player bar (auto-fades when idle and reappears when tapping the video or opening player controls), custom fullscreen overlay (frosted play/pause, previous/next video switching across MediaSession, YouTube/site navigation, and multi-video pages), and browser menu fallback (with toggle in General Settings).
- Background audio/video playback (`MediaPlaybackService`) with media notification controls and built-in Picture-in-Picture player.

### Privacy, Profiles, Theming & Updates
- **Privacy & Profiles:** Enhanced Tracking Protection, Total Cookie Protection, tracking parameter stripping, fingerprinting protection, Global Privacy Control, WebRTC protection, DNS-over-HTTPS, biometric/device-credential App Lock, screenshot blocking, incognito keyboard, and isolated multi-profile support.
- **Theming & Customization:** Dynamic Material You colors, curated accent presets, surface intensity options, pure Compose HSV custom color picker, customizable toolbar/menu/shortcuts, and onboarding flow.
- **Updates (`github` flavor):** Checks `Update/Stable.json` via `BrandConfig.kt` on start (3h silent cooldown) and directly via the `Updates` button in About, with force-network fetch, HTTP status validation, SHA-256 APK verification, and install-permission handling.

---

## Intentionally Removed Upstream Features

Do not reintroduce these removed Clint Gecko features unless explicitly requested:

- C++ Website Blocker (`native/websiteblocker-cpp`), NDK/CMake build pipeline, and CI native cache
- `SupportClint` donation screen and upstream community/app promo links
- Split address bar mode (only Top and Bottom are supported, with automatic migration)
- Popup browser menu style (Material 3 bottom sheet only)
- Backup & Restore and BouncyCastle dependency (biometric `DeviceAuthGate` is retained)
- Parental Controls
- Custom Theme Builder and `colorpicker-compose` (replaced by pure Compose HSV picker)
- LongShot full-page screenshot tool
- Data Saver and Performance Boost toggles
- Debug/Download Log Viewer, Download Appearance screen, compact download dialogs, manual thread/segment sliders, measurement system toggle, external download manager setting, and download speed/segment graphs
- Separate Queue/Library split tabs in Downloads
- Do Not Track toggle (superseded by Global Privacy Control), strip URL scheme toggle (always on), popup alert dialog style & extension popup toggle, and niche search suggestion micro-settings
- Misc settings category (Default Browser moved to Browser Settings)
- Legacy `RecyclerView`/`ViewPager2` dependencies and Google warning dialogs
