# Changelog

All notable changes to ModaFox are documented here.

# v1.5.1

### Features

- **about:** Add Star on GitHub row in About screen
- **qr:** Add local gallery image QR decoding
- **settings:** Adopt Material 3 NavigableListDetailPaneScaffold for adaptive & foldable panes
- **downloads:** Unify active download queue rows with library cards
- **tabs:** Redesign tab menu overflow popups with expressive dynamic theming
- **downloads:** Redesign library cards, file formatting, and view modes

### Bug Fixes

- **ui:** Remove borders from popup menus and find bar
- **customtab:** Remove border around overflow menu
- **i18n:** Add missing QR gallery and About star strings to all locales
- **downloads:** Polish progress notifications, duplicate naming, and concurrency
- **downloads:** Consolidate active notifications and add cancel/retry actions
- **browser:** Prevent webpage progress bar from flashing on new home tabs

### Performance

- **startup:** Optimize cold start, external links, CustomTabsService warmup, and baseline profile

# v1.5.0

### Features

- **localfile:** Fix nested image-link placeholders and upgrade safe Markdown renderer
- **devtools:** Add built-in Web Inspector and remote USB debugging
- **widget:** Add second rounded-square search bar widget variant
- **widget:** Support vertical resize with semi-rounded corners at fixed height
- **widget:** Add Material You resizable home screen search widget
- **search:** Show and fetch website icons in keyword shortcuts settings
- Include Brave and Ecosia in default keyword shortcuts
- Add search engine keyword shortcuts with inline chip and settings manager
- Add full hardware keyboard shortcuts for tabs, address bar, and navigation
- Add Scan QR launcher icon shortcut
- Add QR code generator, CameraX QR scanner, and Android 14+ share sheet actions
- Add Lock Incognito Tabs Only biometric lock mode
- Add optional Open in Incognito system share target
- Add static launcher shortcuts for Search and New Incognito Tab
- Add OS text-selection search, web search, and assistant intents

### Bug Fixes

- **privacy:** Enable STP in standard ETP, init cookie policy, and show HTTPS-Only dialog in Custom Tabs
- **security:** Clear DevTools incognito sessions on lock/close and gate incognito intents
- **privacy:** Make incognito unlock button reliable and defer auto-prompt to resume
- **widget:** Keep inner elements pill/circle on rounded widget and add launcher previewImages
- **shortcuts:** Generate shortcuts.xml per variant so targetPackage is concrete
- Give light transparent shortcut favicons a dark backdrop

# v1.4.3

### Features

- **localfile:** Support opening local HTML, PDF, Markdown, SVG, XML, and JSON files with hardened GFM renderer

### Bug Fixes

- **webview:** Align app-link, redirect, popup, and FPP handling with browser standards
- **security:** Resolve CodeQL JS scheme and double-escaping alerts
- **favicon:** Support sub-path sites, two-tier caching, live-DOM icons, and incognito isolation

### Performance

- **localfile:** Eliminate cold-start stalls when opening local files

# v1.4.0

### Features

- **translation:** Make address-bar translate button flat and appear faster
- **tabs:** Render New Tab homepage previews and add tab open micro-animations
- **video:** Auto-fade floating toolbar and sync wake on video tap
- **video:** Polish player overlay, borderless bar, and Prev/Next switching
- **core:** Adapt downloader, Gecko recovery, and Custom Tab upgrades
- **tabs:** Drop close-toast border, separate tab counts, and open search overlay

### Bug Fixes

- **search:** Validate URLs with HttpUrl and known public suffixes
- **security:** Harden external intents, NotificationBridge, backups, thumbnails, and updates
- **update:** Check on start with cache bypass and replace Updates page with dialog

### Performance

- **core:** Optimize memory pressure trimming, caches, WAL databases, and cold startup

# v1.3.2

### Features

- **home:** Polish add/edit site dialog with live preview fetch and suggestions
- **tabs:** Persist and restore GeckoView SessionState across app restarts
- **permissions:** Redesign web permission bottom sheet, add queue, and streamline runtime prompts
- **downloads:** Redesign add-download bottom sheet and simplify download settings
- **toolbar:** Add New Tab (+) button before tab counter

### Bug Fixes

- **downloads:** Harden download sheet probing, validation, IO work, and UI polish

### Performance

- **browser:** Optimize startup profile wipes, trimMemory caching, and layout updates
- **extensions:** Avoid XPI double-download, parallelize updates, and show install progress

# v1.2.0

### Features

- **bookmarks:** Redesign UI, add item menus, edit dialog, and folder search

### Bug Fixes

- **update:** Invoke onFinished on busy check, respect inline mode, and remove beta strings

### Performance

- **translation:** Cache metadata, warm up engine, and parallelize UI checks

# v1.1.1

### Changes

- **settings,update:** Redesign About, Updates, and DocumentViewer; remove Beta channel
- **browser:** Polish current-page actions, homepage search hint, and error page

# v1.1.0

### Features

- **browser:** Add search current-page card, engine chips, swipe haptics, and error auto-retry
- **translation:** Replace auto translate popup with quiet address bar indicator

### Bug Fixes

- **downloads:** Default to 3 concurrent downloads and keep paused items in place

# v1.0.1

### Features

- **downloads:** Set Compact list as default and simplify library view modes
- **home:** Update default homepage shortcuts to Facebook, YouTube, and GitHub
- **search:** Replace Paste & Go chip with privacy-safe clipboard card
- **video,media:** Move Media Capture to floating video pill, fullscreen player, and menu sheet
- **tabs:** Redesign Tab Menu cards, empty state, and floating Undo toast
- **ui,video:** Fix add-on store navigation, first-load video detection, draggable player bar, and simplify settings
- **notifications:** Wire native Gecko WebNotificationDelegate and desktop notification permissions
- **web:** Implement Web Share API, form resubmission, and folder upload prompts
- **permissions:** Handle GeckoView Android runtime, local network, storage access, and vibrate permissions
- **search:** Add home button beside engine switcher and cache overlay IME position
- **reader:** Add live appearance controls, article header, and improved extraction
- **ui:** Complete ModaFox rebrand, UI redesigns, bloat removal, and extension/tab/translation upgrades
- Rebrand to ModaFox, add BrandConfig, replace icons, remove donations, update docs (Phase 2)

### Bug Fixes

- **home,history:** Sync homepage recent sites immediately on history changes
- **auth:** Enable WebAuthn passkeys and Android autofill integration

# v1.0.0

Initial release of ModaFox (`org.modafox.browser`), forked from [Clint Gecko](https://github.com/jhaiian/ClintGecko) (`v1.0.6-r2`, commit `143d24c`).

## Highlights

- **Independent Fork & Rebrand:** Migrated package ID, namespace, ProGuard rules, broadcast/intent actions, built-in WebExtension (`modafox@modafox.org`), launcher icons, and localized strings across 12 languages to ModaFox.
- **UI Redesign:** Redesigned onboarding, home shortcuts, browser menu sheet, tab switcher, Chrome-style 2×2 tab group folders, and unified Downloads screen with Material 3 add-download sheet and direct APK installer launch.
- **Extensions & Translations:** Isolated extension process with crash recovery, full `SessionTabDelegate` and `onPageAction` support, direct `.xpi` opening, WorkManager auto-updates, and upgraded on-device GeckoView translations.
- **Browsing & Web Platform:** Tab suspension for inactive tabs, Reader Mode live appearance controls, WebAuthn passkeys (Android 14+ Credential Manager) and Autofill integration, native Gecko Web Notifications, Web Share API, and updated runtime permissions.
- **Leaner Codebase:** Removed unused upstream modules and native NDK/C++ dependencies, set Brave as default search engine with matched search suggestions, and added SHA-256 verification to the update checker.
