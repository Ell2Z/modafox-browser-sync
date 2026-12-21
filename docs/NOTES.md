# Notes, Tweaks & Limitations

Practical tweaks, device-specific fixes, and known platform limitations in ModaFox.

## WayDroid (Linux)

### Video Playback Fix
- **Symptom:** Videos (YouTube, HLS, MP4) spin indefinitely or fail to decode in WayDroid while the rest of the UI works fine.
- **Cause:** Stock WayDroid sets `debug.stagefright.ccodec=0`, disabling Android 13's `c2.android.*` Codec2 software decoders (`media.swcodec`) and falling back to legacy OMX, which deadlocks in GeckoView's `:media` process.
- **Permanent fix (recommended — fixes ModaFox and all other WayDroid apps):**

```bash
sudo sed -i '/^debug\.stagefright\.ccodec/d' /var/lib/waydroid/waydroid.cfg \
  && echo 'debug.stagefright.ccodec = 4' | sudo tee -a /var/lib/waydroid/waydroid.cfg \
  && sudo waydroid upgrade -o \
  && sudo systemctl restart waydroid-container
```

- **App-only fallback (without changing WayDroid config):** Enable `about:config` in **Settings → General → Advanced**, open `about:config`, set `media.android-media-codec.preferred` = `false` and `media.hardware-video-decoding.enabled` = `false`, then restart ModaFox. This switches VP8/VP9/AV1 to Gecko's built-in software decoders (H.264/MP4 still requires the WayDroid `ccodec` fix above).

---

## Passkeys & Password Managers

### What Works
- **Native Android Password Managers (Recommended):** Use the native Android app (Bitwarden, KeePassDX, Proton Pass, 1Password, Google Password Manager) via Android's System Autofill (**Settings → Privacy & Security → Autofill**).
- **Android 14+ Passkeys (`ModaFoxAutofill`):** Native WebAuthn passkey registration and sign-in work via Android's open Credential Manager API with any system passkey provider.

### Limitations
- **Android 13 and older / WayDroid Passkeys:** Android 13 falls back to Google Play Services' legacy `FIDO2_PRIVILEGED_API`, which restricts browser passkeys to a Google-maintained certificate allowlist and rejects third-party browsers. Use an Android 14+ device for system passkeys.
- **Password Manager Browser Extensions (e.g., Bitwarden Extension):**
  - **Works:** Vault access, toolbar match count badges, tapping the toolbar icon to fill logins, and standard username/password login forms.
  - **Does not work / Quirks:** Extension-driven **Passkeys** fail on GeckoView Android because Mozilla's Android `tabs.update` schema rejects the desktop-only `highlighted` property and `chrome.scripting.ExecutionWorld` is unavailable. Complex multi-step SPA forms (such as Google's 2-step sign-in) can also hit upstream Bitwarden inline-overlay bugs.
  - **Recommended tweak:** If you keep the Bitwarden extension installed on Android 14+, turn **off** *"Ask to save and use passkeys"* in the extension's settings so it doesn't intercept native Android Credential Manager passkeys.

---

## Firefox Extensions (`extensions/`)

### What Works
- **Installation & Updates:** Signed add-ons from AMO and local `.xpi` files (including sideloaded unsigned `.xpi` with explicit warning and restart persistence), isolated extension process with crash recovery, and background auto-updates.
- **Supported WebExtension APIs:** MV2 & MV3 extensions, `browserAction` / `pageAction` (per-tab dynamic icons and badges), popups and options pages (OAuth/embedded flows, `<select>`/`color`/`date` pickers, file/folder upload, HTTP auth, clipboard, Web Share, permissions), `browser.tabs` (`create`/`update`/`remove`, `pinned`, `index`, `discarded`, `openInReaderMode`), `browser.downloads` (active-profile cookies + live progress), `browser.browsingData`, optional host & data-collection permissions, `moz-extension://` `window.close()`, and per-profile / Incognito controls.

### Limitations (GeckoView Android Platform Boundaries)
- **Desktop-only APIs unavailable:** `sidebar_action`, multi-window `browser.windows` management, `tabs.update({ highlighted })`, `chrome.scripting.ExecutionWorld`, desktop `nativeMessaging` host binaries, and full `browser.contextMenus` integration are not supported by GeckoView on Android (same as official Firefox for Android).
- **Restricted Mozilla domains:** Content scripts cannot inject into `addons.mozilla.org` or privileged `about:` pages.
- **Manifest Incognito restriction:** Extensions declaring `"incognito": "not_allowed"` cannot be enabled in Incognito tabs.
- **Unsigned `.xpi` security guard:** Sideloaded add-ons requesting privileged internal keys (`experiment_apis`, `geckoViewAddons`, `mozillaAddons`, `nativeMessagingFromContent`) or spoofing `modafox@modafox.org` are always rejected.

---

## Large Screens, Tablets & Desktop Mode

- **Auto Desktop Mode (`DesktopModeActivity`):** Automatically enabled on displays with `smallestScreenWidthDp >= 600` (tablets, Chromebooks, WayDroid). Toggle it anytime in **Site Settings → Desktop Mode**; returning to the browser refreshes the active tab automatically if the mode changed.
- **Per-Site Overrides:** When *Save State* is active, toggling Desktop Mode off on a large screen saves a per-site *Desktop Mode Off* override so mobile-only sites stay in Mobile Mode.
- **Tab Strip & Wide Toolbar (`TabStrip`, `AddressBarRow`):** Screens `>= 600dp` show a desktop-style toolbar (`Back`, `Forward`, `Reload`, inline `Bookmark` star) and deduplicate the `+` New Tab button into the Tab Strip. Pointer devices support **middle-click** to close tabs, **right-click** for the tab menu, and hover highlights without affecting touch gestures.

---

## Bookmarklets (`javascript:`)

- **How they run:** Save or edit any bookmark with a `javascript:...` URL (or import them from Firefox/Chrome), then run it on an open webpage either from **Bookmarks** or by searching its title in the **Search Bar** and tapping the `</>` bookmark suggestion.
- **Security boundary:** Matching Firefox for Android / Iceraven (`ALLOW_JAVASCRIPT_URL`), `javascript:` only runs from user-saved bookmarks. Typing or pasting raw `javascript:` into the address bar, scanning it via QR, or receiving it from external apps is intentionally blocked (anti-Self-XSS).
- **Site CSP:** Bookmarklets run via GeckoView's native `nsJSProtocolHandler` inside the current page's sandbox, so sites with a strict Content Security Policy (CSP) may still block `eval()` or third-party `fetch()` calls inside a bookmarklet (same as desktop Firefox).
