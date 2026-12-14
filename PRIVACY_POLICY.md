# Privacy Policy

*Last updated: December 14, 2026*

ModaFox (`org.modafox.browser`) is an open-source Android browser. It does not collect, store, sell, or transmit your personal data to the developer. There are no analytics SDKs, ad libraries, crash-reporting servers, or developer backend services.

## 1. Browser Engine & Telemetry

ModaFox renders pages with Mozilla **GeckoView** (MPL 2.0). ModaFox is an independent project and is not affiliated with or endorsed by Mozilla.

- **Disabled by ModaFox:** Engine telemetry, health reports, usage pings, Mozilla crash auto-submission, Normandy/Shield studies, captive portal probes, and remote debugging.
- **Engine defaults:** Features managed internally by GeckoView (such as Enhanced Tracking Protection list updates or Safe Browsing when enabled) may contact Mozilla's servers directly. Your IP address is visible to Mozilla for those requests; ModaFox adds no account or tracking identifiers.
- **`about:config`:** Disabled by default. Enabling it in Settings allows modifying raw engine preferences, including privacy defaults.

## 2. Local Data

All browsing data stays on your device:

- **Stored locally:** History, bookmarks, cookies, site storage, cache, tabs, tab groups, pinned tabs, recently closed tabs, profiles, search history, Find-in-Page history, preferences, and local crash logs.
- **Incognito mode:** Uses GeckoView private sessions. Cookies, cache, history, recently closed tabs, and Find-in-Page entries from incognito tabs are not saved to disk. Files you download in incognito still save to device storage unless disabled in settings.
- **Deletion:** Clear selected data by time range in **Delete Browsing Data**, enable **Clear data on exit**, or clear app storage in Android Settings.

## 3. On-Device Privacy Controls

Built-in protections run locally on your device:

- **Tracking & Cookies:** Enhanced Tracking Protection (Standard, Strict, or Off), per-site exceptions, Total Cookie Protection / third-party cookie blocking, tracking parameter stripping (`utm_*`, `fbclid`, etc.), fingerprinting protection, Global Privacy Control, and WebRTC leak protection.
- **Device Protections:** Biometric/device-credential **App Lock** (verified by Android; ModaFox never sees your biometrics or PIN), screenshot blocking, incognito keyboard hint, optional clipboard auto-clear, and strict certificate checks.
- **Autofill & Passkeys:** WebAuthn passkeys and autofill delegate directly to Android Credential Manager and your system autofill provider.
- **Clipboard:** ModaFox checks clipboard metadata (ignoring sensitive clips on Android 13+) to offer clipboard actions, and reads clipboard text only when you explicitly tap Paste or reveal/use the clipboard suggestion card.

## 4. Network Requests to Third Parties

ModaFox only makes network requests required by features you use:

- **Websites you visit:** Receive standard requests, site permissions you grant (camera, mic, location, notifications, local network, storage), and data you submit.
- **Search & Suggestions:** Queries and suggestion lookups go to your chosen search engine (Brave Search by default). Suggestions can be disabled in Settings.
- **Favicons:** Fallback favicons may be fetched from DuckDuckGo or Google's public favicon services when a site provides none locally.
- **Secure DNS (DoH):** Disabled by default. When enabled, DNS queries go to your selected provider (Cloudflare, Google, Quad9, or a custom DoH URL). App-level requests (such as update checks) may still use the system resolver.
- **On-Device Translations:** Language models download from Mozilla when needed; page translation itself runs locally.
- **Firefox Extensions:** Installing add-ons from Mozilla Add-ons (AMO), checking for add-on updates, or running extensions contacts AMO or third-party servers controlled by extension authors. Extensions are governed by their own privacy policies.
- **Downloads & Media:**
  - **MEGA downloads** connect directly to MEGA's servers.
  - **External download managers** receive the URL and request headers (cookies, User-Agent, Referer) when you hand off a download.
  - **Media Capture** inspects webpage streams locally; on YouTube pages it can optionally hand off the page URL to YTDLnis if installed.
- **Update Checks (`github` flavor only):** Fetches `Update/Stable.json` from GitHub to check for new releases and downloads signed APKs from GitHub Releases only when you choose to update.
- **Custom Tabs:** Apps opening links in ModaFox via Android Custom Tabs know the URL they passed.

## 5. Android Permissions

Permissions are requested only when needed by a feature: network access (browsing/downloads), notifications (downloads, media controls, incognito close, and approved site notifications), storage/SAF access (saving/opening downloads), camera/microphone/location (only when you approve a website), biometrics (only if App Lock is enabled), and install-packages (only when installing downloaded APKs or updates).

## 6. Children's Privacy

ModaFox has no accounts or server-side data collection and does not knowingly collect personal information from anyone, including children under 13.

## 7. Updates & Contact

Changes to this policy are published in [abidhasansojib/modafox-browser](https://github.com/abidhasansojib/modafox-browser).

- **Email:** `abidhasansojib.xz@gmail.com`
- **Issues:** https://github.com/abidhasansojib/modafox-browser/issues
