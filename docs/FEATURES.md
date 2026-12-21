# Features

Implemented capabilities in ModaFox and upstream features intentionally removed.

## Implemented Features

### Browsing & Navigation
- **Engine:** Mozilla GeckoView `162.x` with telemetry, studies, and captive portal checks disabled.
- **Address Bar:** Top or bottom placement, quick New Tab (`+`) button, horizontal tab-swipe with haptics and adjacent-tab preview, and strict URL validation (`HttpUrl` + public suffixes).
- **Search Overlay:** Brave Search default with custom engines, keyword shortcuts (`@b`, `@g`, `@ddg`, `@e`, `@w`, `@gh`, `@yt`, plus custom prefixes and fetched website icons in Search Settings), engine-matched suggestions, clickable current-page card (`QR`/`Share`/`Copy`/`Edit URL`), built-in CameraX QR scanner with torch toggle and local gallery image decoding, quick Home button, cached IME position, and a privacy-safe clipboard card (metadata-only detection with optional preview and fill).
- **OS Search & Share Integrations:** System text-selection "Search with ModaFox" (`ACTION_PROCESS_TEXT`), external web search intents (`ACTION_WEB_SEARCH` / `ACTION_SEARCH`), Digital Assistant launch (`ACTION_ASSIST`), static launcher icon shortcuts (`Search`, `New Incognito Tab`, `Scan QR`), Material You resizable home screen search widgets (Pill and Rounded Square variants with Search, Incognito, Voice Search, and QR Scanner), optional "Open in ModaFox Incognito" system share target (`Privacy & Security` toggle), shareable/saveable QR code generator, and Android 14+ Share Sheet custom actions (`Copy link`, `QR code`).
- **Homepage:** Responsive layout with Fox-M branding, customizable shortcut grid (folders, drag-reorder, live preview fetch on add/edit), and optional Recently Visited card synced with history.
- **Error Pages:** Material-themed error illustrations, automatic retry when connectivity returns, crash-loop detection with `SessionState` recovery, and web-search fallback on DNS/connection errors.
- **Reader Mode (`browser/reader/`):** Mozilla Readability extraction in a full-screen adaptive viewer (`ContentPreviewSheet`, edge-to-edge across phones, foldables, tablets, and landscape windows) with article header and live typography/theme controls.
- **Bookmarks (`bookmarks/`):** Nested folders, recursive folder search, create/edit/move dialogs, context menus, multi-select batch actions, sorting, and HTML/JSON import/export.

### Web Platform & Custom Tabs
- **Auth & Autofill:** Android 14+ Credential Manager WebAuthn passkeys and system Autofill (`ModaFoxAutofill`).
- **Permissions & Notifications:** Queued Material 3 web permission bottom sheet (camera, mic, location, notifications, clipboard, local network, storage access) and native Gecko Web Notifications.
- **Web APIs & Tools:** Web Share API, form resubmission prompt, folder upload picker, Desktop Mode, Find in Page, Link "Preview Page" peek sheet (`ContentPreviewSheet`, promotable to full tab), grouped-card link/image/preview long-press sheets (`browser/sheets/` — `Link | Image` switcher on linked images, `preventDefault`-safe Gecko hit-test gating), full hardware keyboard shortcuts (`Ctrl+T`, `Ctrl+Shift+N`, `Ctrl+W`, `Ctrl+Shift+T`, `Ctrl+L`/`Alt+D`/`F6`, `Ctrl+R`/`F5`, `Ctrl+Tab`/`PageUp`/`PageDown`, `Alt+Left`/`Right`, `F12`/`Ctrl+Shift+I`/`J`/`C`), Site Info, per-site Cookies Control, Built-in DevTools (`browser/devtools/` — lazy-loaded `devtools_agent.js`, docked Console + REPL with autocomplete, Info/Logs/Timestamps chips, `console.table`/`group`, CSP & network error forwarding, and `.log` export; Elements/DOM tree (shared-scroll syntax-colored viewer, indent guides, closing tags, breadcrumb bar, Edit HTML, Copy XPath, Undo, pseudo-state forcing, inline style toggles, CSS color swatches, tap-to-edit Box Model & element picker); Network waterfall with sort, timing breakdown, safe raster image preview, capped body capture, Replay confirmation, HAR export & secret-redacted cURL/fetch export; Sources tab with syntax highlighting, pretty-print & in-file search; Storage & `HttpOnly`/`SameSite`/expiry cookie editor plus App sub-tab (Service Workers, Cache Storage, IndexedDB, Manifest & Clear site data); Audit tab (Web Vitals & SEO/a11y/mixed-content checks, Security Headers & Meta/OpenGraph/JSON-LD, viewport/color-scheme/reduced-motion/print media emulation); gated via General Settings → Advanced), Remote USB Debugging (`about:debugging`), and local file viewing from file managers (`.html`, `.htm`, `.xhtml`, `.pdf`, `.md`/`.markdown` with themed rendering, `.svg`, `.xml`, `.json`).
- **Custom Tabs (`customtab/`):** Background `CustomTabsService` warmup & DNS prefetch, downloads, file uploads, JS dialogs, HTTPS-Only prompt, cross-origin popup guard, fullscreen video, per-site Desktop Mode, and active-session extension binding.

### Tabs & Groups (`tabs/`)
- **Tab Switcher:** Normal/Incognito segmented switcher with separate tab counts, active-tab highlight, homepage previews for New Tabs, drag reorder, multi-select, recently closed tabs, empty state without auto-spawning, and floating Undo toast.
- **Tab Groups:** Chrome-style 2×2 preview folder cards with a floating inline-editable group modal and an optional `TabGroupBar` with an inline close button on the active tab tile and long-press actions (`Remove from Group`, `Close tab`).
- **Suspension & Session Restore:** Manual and automatic inactive tab suspension (`InactiveTabsPolicy`), Sleeping badges, and persisted GeckoView `SessionState` across restarts (back/forward history, scroll position, and form state).

### Extensions (`extensions/`)
- **Install & Updates:** Install from Mozilla Add-ons (AMO) or local `.xpi` files (including direct `ACTION_VIEW` intents) with install progress, `DebuggerDelegate` sync for `about:debugging`, preserved enabled/incognito/profile state across restarts for sideloaded unsigned `.xpi` add-ons, and parallel WorkManager auto-updates (`ExtensionUpdateWorker`).
- **Process Isolation:** Isolated extension process with auto-respawn and crash recovery dialog.
- **WebExtension API Delegates (`ExtensionDelegates`, `ModaFoxExtensions`):** `DownloadDelegate` (`browser.downloads` routed to `ModaFoxDownloadManager` / `GeckoWebExecutor` with live status updates), `BrowsingDataDelegate` (`browser.browsingData` history/downloads clearing), `SessionTabDelegate` (`onCloseTab`, `onUpdateTab`), `TabDelegate` (active/private/pinned/index/profile tab creation), `ActionDelegate` (`browserAction` + `pageAction` with per-tab dynamic icons and custom badge colors), Custom Tabs active-session binding, and MV3 optional host & data-collection permission prompts and quick-grant banners.
- **Popup & Options Parity (`ExtensionHost`):** `<select>` choice, color, date/time, HTTP auth, file/folder upload, Web Share, camera/mic/location/notification permissions, text selection/copy/paste (`BasicSelectionActionDelegate`), linked `window.open()` OAuth tabs, IME-aware layout, and back navigation.
- **Controls & Isolation:** Per-extension incognito toggle, pinned toolbar buttons, custom menu ordering, and per-profile state (`ProfileExtensions`).

### On-Device Translations (`translation/`)
- Startup engine warmup and metadata caching (`ModaFoxTranslations.warmup`).
- Flat, fast-appearing address-bar translate indicator (with optional automatic popup) and bottom-aware `TranslateBar` with one-tap language swap.
- Auto-Detect → Target flow, `Translate Into` picker, auto-translate toggle, `preferredLanguages` filtering, mobile-data download prompt, model storage management, and suspended-tab recovery.

### Download Manager (`downloads/`)
- Unified Queue + Library list (`DownloadsScreen`) with category filters, List/Compact/Grid view modes (dropdown switcher + pinch-to-step), grouped Material 3 cards, Material 3 add-download and manual-download sheets, auto-detected external downloader handoff, and direct APK installer launch.
- Multi-part `ParallelDownloader` with automatic splitting/threading (`DownloadAutoTuner`), background disk writes (`DownloadFileWriter`), range probing, and non-resumable stall recovery.
- Consolidated Pause/Resume/Cancel/Retry notifications with live `% · ETA` progress subtext, automatic duplicate filename numbering, non-destructive redownload for completed/failed items (keeps original and saves a numbered copy), speed and per-host limiters, scheduler, custom SAF folders, Android 14+ transfer progress, and MEGA link support.

### Media Capture & Playback (`mediacapture/`, `media/`, `browser/video/`)
- Detects video, audio, subtitle, HLS/M3U8 (including muxed `#EXT-X-MEDIA` audio and forced/CC tracks), and DASH (including `wvtt`/`stpp` fragmented subtitles, `<Label>`, and `<Role>`) streams; enriches network-captured subtitles; probes resolution/codecs; previews media; and downloads/muxes streams with Media3.
- CSP-immune content-script video takeover (`video_takeover.js` bundled in `modafox_runtime.js` with `openOrClosedShadowRoot` support), borderless floating video toolbar (auto-fades when idle, wakes on video tap, double-tap handle resets position, persists dragged screen-space position across videos/rotations), and custom fullscreen overlay (`VideoPlayerOverlay`) with edge-safe gestures, accumulating double-tap skip, duration-scaled scrub, mute/unmute, site-agnostic Prev/Next & Episode/Playlist picker (URL-number siblings, active list items, player playlists, end-card Next pill, and seamless fullscreen re-entry), and Back-aware Lock/panel handling.
- Site-agnostic in-browser track switching (W3C `audioTracks`/`textTracks` + open-source engine adapters for `hls.js`, `dash.js`, Shaka, Video.js, JW, Plyr, and ArtPlayer), unified Compose subtitle renderer (`VideoSubtitleOverlay` + `SubtitleCueEngine` supporting UTF-8/UTF-16/Windows-1252 `.vtt`/`.srt`/`.ass`/`.ttml`, zero-reload external & local file loading, S/M/L/XL sizing, Box/Outline/Yellow styling, and DOM caption preservation in both in-browser fullscreen and `VideoPreviewActivity`), and Media3 Audio Focus + becoming-noisy handling.
- Background audio/video playback (`MediaPlaybackService`) with media notification controls and Android 12+ seamless auto-enter Picture-in-Picture.

### Privacy, Profiles, Theming & Updates
- **Privacy & Profiles:** Enhanced Tracking Protection, Total Cookie Protection, tracking parameter stripping, fingerprinting protection, Global Privacy Control, WebRTC protection, DNS-over-HTTPS, biometric/device-credential App Lock (`Off`, `Lock entire app`, or `Lock Incognito tabs only`), screenshot blocking, incognito keyboard, and isolated multi-profile support.
- **Theming & UI:** Material You dynamic color, curated accents, surface intensity options, pure Compose HSV custom color picker, customizable toolbar/menu/shortcuts (bottom-sheet menu defaults nav row off with Media capture under `More`), adaptive list-detail Settings (`NavigableListDetailPaneScaffold` for tablets and foldables), a "Star on GitHub" row in About, and onboarding flow.
- **Updates (`github` flavor):** Stable (`org.modafox.browser`) checks `Update/Stable.json` and the side-by-side Dev prerelease (`org.modafox.browser.dev`, `ModaFox Dev`, `dev` buildType) checks `Update/Beta.json` via `BrandConfig.kt` on startup (3h cooldown; silent checks skipped in `debug`) and from About via a modal update dialog, with cache bypass, HTTP validation, SHA-256 APK verification, and install-permission handling.

---

## Intentionally Removed Upstream Features

Do not reintroduce these removed Clint Gecko features unless explicitly requested:

- **Native & Bloat:** C++ Website Blocker (`native/websiteblocker-cpp`), NDK/CMake pipeline, CI native cache, `SupportClint` donation/promo links, `RecyclerView`/`ViewPager2`, BouncyCastle, and Google warning dialogs.
- **Replaced UI Modes:** Split address bar mode (Top/Bottom only), popup browser menu style (Material 3 bottom sheet only), Custom Theme Builder / `colorpicker-compose` (replaced by pure Compose HSV picker), and separate Queue/Library split tabs in Downloads.
- **Removed Tools & Settings:** Backup & Restore (biometric `DeviceAuthGate` kept), Parental Controls, LongShot full-page screenshot, Data Saver, Performance Boost, in-app Beta update channel toggle (replaced by the standalone `org.modafox.browser.dev` prerelease build), and the Misc settings category (Default Browser moved to Browser Settings).
- **Removed Download & Privacy Micro-Settings:** Debug/Download Log Viewer, Download Appearance screen, compact download dialogs, manual thread/segment sliders, measurement system toggle, external download manager setting, speed/segment graphs, Do Not Track toggle (superseded by Global Privacy Control), strip URL scheme toggle (always on), popup alert dialog style, extension popup toggle, and niche search suggestion micro-settings.
