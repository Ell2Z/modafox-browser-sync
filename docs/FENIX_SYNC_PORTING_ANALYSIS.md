# Fenix / Android Components Sync Porting Notes

Branch: feature/mozilla-firefox-sync

This document records a source-level feasibility review. It is not a claim that Firefox Sync has been integrated or that the current branch builds with the Mozilla components.

## Executive decision

Use Mozilla Android Components / Application Services as the sync implementation. Do not port the whole Fenix browser application and do not implement the Sync protocol ourselves.

The most useful upstream reference is the official Android Components sample at android-components/samples/sync. Its README explicitly describes FxaAccountManager, BackgroundSyncManager, browser-storage-sync, and background synchronization of Firefox Account data. Its MainActivity demonstrates the high-level wiring:

- Configure FxaAccountManager with a server configuration, OAuth client ID and redirect URL, device identity, and a SyncConfig.
- Create PlacesBookmarksStorage and PlacesHistoryStorage.
- Create SyncableLoginsStorage and autofill storage with SecureAbove22Preferences and their crypto/key providers.
- Register stores through GlobalSyncableStoreProvider.
- Register account, sync-status and account-event observers.
- Call accountManager.start(), syncNow(), and close the manager with the owning application lifecycle.
- Use the account's device constellation APIs for device discovery and sending tabs.

Fenix's BackgroundServices.kt follows the same pattern, but adds product-specific services: RemoteTabsStorage, push support, Send Tab notifications, synced-tabs UI integration, sync settings, account-abnormality handling, and telemetry. These Fenix-specific layers are references, not drop-in dependencies for ModaFox.

## What is reusable

| Upstream part | ModaFox approach |
| --- | --- |
| FxaAccountManager | Reuse the Mozilla component API for login, token/key management, account state and device registration. |
| SyncConfig / SyncEngine / GlobalSyncableStoreProvider | Reuse for engine configuration and background worker access to stores. |
| PlacesBookmarksStorage | Reuse as the Mozilla Places-backed bookmark store. Requires migration/bridging from ModaFox's existing SQLite bookmark tables. |
| PlacesHistoryStorage | Reuse only after ModaFox records real visited-page history. Search-query history is not browsing history. |
| SyncableLoginsStorage | Reuse for Firefox password sync, with its crypto provider and secure local storage. ModaFox's current Android Credential Manager integration is not itself a local password database. |
| RemoteTabsStorage / device constellation | Reuse for remote tabs and send-tab. Keep ModaFox's local tab/session model separate; never sync private tabs or private browsing state. |
| Fenix settings screens/controllers | Rebuild a small ModaFox-native settings UI. Do not pull in Fenix's navigation, app-state, analytics or dependency graph. |

## ModaFox-specific blockers discovered

1. **Bookmarks:** ModaFox currently stores bookmarks and folders in its own SQLite database. IDs are local numeric IDs and must not be treated as Firefox Sync GUIDs. Preserve existing rows and hierarchy during initial migration. The long-term design should make Places the canonical store or provide a carefully tested two-way bridge; a one-time import alone would not sync later local edits.
2. **History:** SearchHistoryDatabase stores search queries. HistoryItem is a search-query model, not a visited-page record. Add genuine browsing-history capture/storage before enabling the History engine.
3. **Passwords:** Current Autofill/Credential Manager integration is not equivalent to a browser-owned credential store. Add the Mozilla login storage/key-provider path and connect it to ModaFox's save/fill flows. Never log plaintext credentials or include them in ordinary backups.
4. **Profiles and privacy:** ModaFox has multiple web profiles and private tabs. Choose an explicit sync profile/account boundary. Do not merge profile data accidentally; exclude private tabs, private URLs and transient form state.
5. **Lifecycle:** The account manager must be application-scoped, not Activity-scoped, because WorkManager workers may execute when no browser Activity is alive. Configure global syncable stores before starting the account manager.

## OAuth configuration

For the first integration pass, ModaFox uses the same public OAuth client ID and redirect URI currently configured by Firefox for Android (Fenix):

- Client ID: `a2270f727f45f648`
- Redirect URI: `urn:ietf:wg:oauth:2.0:oob:oauth-redirect-webchannel`

This is an experimental compatibility choice, not an endorsement or guarantee from Mozilla that third-party browsers may reuse Fenix's OAuth client. ModaFox does not impersonate the Fenix package name or signing identity. The values remain overridable through Gradle properties `fxaClientId` / `fxaRedirectUri` or local.properties keys `fxa.clientId` / `fxa.redirectUri`, so a dedicated client can replace them without changing source code.

The OAuth redirect is a WebChannel-style URI, not an ordinary HTTPS App Link. Follow the Android Components authentication feature's actual callback flow rather than inventing a deep-link intent filter. Login is not considered functional until authorization, callback/state validation, scoped-key retrieval, Sync token acquisition and a real sync have all been tested. Never place a confidential secret in source control.

## Dependency/version gate

The current ModaFox app uses GeckoView 162.0.20261214154921, Kotlin Compose plugin 2.5.0, AGP 9.5.3, minSdk 26, and already has the Mozilla Maven repository configured.

The first GitHub repository (mozilla-mobile/firefox-android) is archived. That was an incomplete source choice for a current implementation review. Mozilla moved Fenix, Focus and Android Components into mozilla-central in March 2024; Firefox 128 onward is maintained there. The current source mirror is https://github.com/mozilla-firefox/firefox, under mobile/android/{fenix,android-components}. The current Firefox Source Docs explicitly describe the three layers: GeckoView, Android Components and Fenix frontend.

I subsequently inspected the migrated source in mozilla-firefox/firefox (main), including:
- mobile/android/fenix/app/src/main/java/org/mozilla/fenix/components/BackgroundServices.kt
- mobile/android/fenix/app/src/main/java/org/mozilla/fenix/components/FxaServer.kt
- mobile/android/fenix/app/src/main/java/org/mozilla/fenix/settings/account/TurnOnSyncFragment.kt
- mobile/android/android-components/samples/sync/README.md and MainActivity.kt
- mobile/android/android-components/components/service/firefox-accounts/README.md
- mobile/android/android-components/components/browser/storage-sync/README.md
- mobile/android/android-components/components/service/sync-logins/README.md

The current Fenix BackgroundServices implementation confirms that sync is wired around PlacesHistoryStorage, PlacesBookmarksStorage, RemoteTabsStorage, SyncableLoginsStorage and AutofillCreditCardsAddressesStorage. It configures GlobalSyncableStoreProvider before creating/starting FxaAccountManager, selects supported SyncEngine values, registers observers, and enables device capabilities such as SEND_TAB and CLOSE_TABS. It also supports per-device sync and decoupled sync configuration. This is the current implementation pattern to follow, not the archived 2024 source snapshot.

The current Fenix FxA server configuration uses client ID `a2270f727f45f648` and redirect URI `urn:ietf:wg:oauth:2.0:oob:oauth-redirect-webchannel`. The first ModaFox integration pass deliberately reuses these public configuration values as an experimental compatibility path. Mozilla does not document third-party reuse as supported, so server-side acceptance and long-term stability are not guaranteed. The official sync sample's separate sample client ID must not be used.

ModaFox currently uses GeckoView 162.0.20261214154921, Kotlin Compose plugin 2.5.0, AGP 9.5.3 and minSdk 26, with the Mozilla Maven repository already configured. I have not yet verified the exact published Android Components version and transitive dependency compatibility against this app. Do not infer compatibility merely from a matching GeckoView version or a Maven version number. The next technical gate is to inspect current artifact metadata/POMs and compile a minimal dependency smoke test against ModaFox's Gradle setup.

Relevant upstream module artifacts documented by Mozilla include:

- org.mozilla.components:service-firefox-accounts
- org.mozilla.components:browser-storage-sync
- org.mozilla.components:service-sync-logins
- org.mozilla.components:service-sync-autofill
- org.mozilla.components:support-appservices
- org.mozilla.components:lib-fetch-httpurlconnection

Use a single coherent Android Components release for all of them. Initial dependency pin selected for the GeckoView 162 app line: 162.0.1. The source tree's module names were checked against the migrated repository (not the archived repository). A Gradle dependency-resolution/build smoke test is still required before treating this pin as validated.

## Recommended implementation sequence

1. Resolve and compile a minimal dependency smoke test for the four modules above. No OAuth ID is required merely to compile.
2. Add an application-scoped ModaFoxSyncService wrapper around FxaAccountManager; inject OAuth client ID/redirect URI via Gradle properties and fail closed if absent.
3. Add a native account/settings screen and a verified OAuth callback handler. Do not embed the sample client ID.
4. Implement Places bookmark migration with backup, stable GUID mapping, folder hierarchy preservation and a reversible validation report. Do not switch the UI's source of truth until two-way CRUD is tested.
5. Add real visited-page history capture and map it to Places history.
6. Integrate encrypted logins and the existing save/fill UI.
7. Add remote tabs/send-tab, excluding private browsing state.
8. Test merge behavior, repeated sync, offline retry, sign-out, app restart, profile isolation and data preservation.

## Upstream references reviewed

- android-components/samples/sync/README.md
- android-components/samples/sync/src/main/java/org/mozilla/samples/sync/MainActivity.kt
- android-components/components/service/firefox-accounts/src/main/java/mozilla/components/service/fxa/manager/FxaAccountManager.kt
- android-components/components/service/firefox-accounts/src/main/java/mozilla/components/service/fxa/sync/SyncManager.kt
- android-components/components/browser/storage-sync/src/main/java/mozilla/components/browser/storage/sync/PlacesBookmarksStorage.kt
- fenix/app/src/main/java/org/mozilla/fenix/components/BackgroundServices.kt
- fenix/app/src/main/java/org/mozilla/fenix/settings/account/TurnOnSyncFragment.kt

The upstream sample is MPL-2.0. If any upstream source code is copied rather than consumed as a dependency, preserve its applicable license and notices.


## Implementation checkpoint (2026-12-25)

The first implementation commit adds a pinned, coherent Android Components dependency set to `app/build.gradle.kts`:

- `service-firefox-accounts`
- `browser-storage-sync`
- `service-sync-logins`
- `service-sync-autofill`
- `support-appservices`
- `lib-fetch-httpurlconnection`

It exposes Gradle properties `fxaClientId` and `fxaRedirectUri` as BuildConfig fields. They default to the current Fenix public OAuth client ID and WebChannel redirect URI, and can be overridden through Gradle properties or local.properties keys `fxa.clientId` and `fxa.redirectUri`.

This is not a completed Sync feature. The initial sign-in implementation now initializes Application Services, creates an application-scoped `FxaAccountManager`, requests the profile and Sync scopes, and presents the FxA authorization URL in a dedicated WebView activity. The redirect handler extracts `code`, `state` and `action`, then calls `finishAuthentication`. Sync engines are deliberately disabled (`SyncConfig = null`) in this first stage: no browser data is uploaded until the corresponding local stores and migration paths are ready. Build/CI validation is still outstanding.


## OAuth inheritance checkpoint (2026-12-25)

ModaFox now defaults to the current Fenix OAuth client ID and its WebChannel redirect URI, while retaining Gradle/local.properties overrides. This removes the need to register a ModaFox OAuth client before attempting the first end-to-end login test. It does not establish Mozilla approval or guarantee that FxA accepts a third-party app using the Fenix client. No Fenix package/signature identity is spoofed. The next implementation task is to wire the official Android Components authentication entry point and its callback/state handling, then verify actual server acceptance.


## Initial account-authentication implementation (2026-12-25)

The fork now contains:
- `ModaFoxSync`: initializes Mozilla Application Services and owns one application-scoped `FxaAccountManager`.
- `SyncLoginActivity`: starts the FxA Sync authorization flow and consumes the configured WebChannel redirect, forwarding the authorization code, state and action to the account manager.
- A Firefox Sync entry in ModaFox Settings, with localized labels.
- `SyncConfig = null` intentionally for this checkpoint. Authentication can be tested without accidentally syncing the Mozilla sample's empty Places databases or exposing ModaFox data before migration.

Important limitation: this is only the FxA sign-in foundation. It is not yet a functional Firefox Sync implementation. Next steps are to validate compilation and actual login acceptance, then integrate Places stores and a reversible two-way bookmark migration before enabling the Bookmarks engine. History and password engines must remain disabled until their own storage paths are ready.


## Native Firefox Sync integration checkpoint (2026-12-25)

The implementation now uses the Mozilla Android Components storage and account stack directly. The old ModaFox default-profile bookmark database and search-history database are not imported or merged into Places. The default profile uses the Firefox-compatible stores as its source of truth for new and downloaded data.

### Integrated stores and browser hooks

- **Bookmarks:** `BookmarkManager` routes the default profile to `PlacesBookmarksStorage`, including folders, moves, edits and deletes. Non-default ModaFox profiles retain their existing local bookmark database and are not included in Sync.
- **History:** successful HTTP(S) page loads in non-private default-profile tabs are recorded in `PlacesHistoryStorage`. The History screen reads Places visits as well as the existing local search-query history. Private sessions and non-default profiles are excluded.
- **Passwords:** `SyncableLoginsStorage` uses `SecureAbove22Preferences` for key material. GeckoView's `GeckoAutocompleteStorageDelegate` and `GeckoLoginStorageDelegate` connect login retrieval and saving to the encrypted store; save/select prompts are handled in ModaFox's GeckoSession prompt delegate. Non-default profiles and private sessions are denied by the prompt layer; autofill fetches are disabled while a non-default profile is active.
- **Credit cards and addresses:** the same Gecko autocomplete bridge uses `AutofillCreditCardsAddressesStorage`, with secure key material and save/select confirmation prompts.
- **Tabs:** normal HTTP(S) tabs from the default profile are written to `RemoteTabsStorage`; private tabs and non-default profiles are filtered out. The Sync settings screen can list and open remote tabs from other devices.
- **Account and sync lifecycle:** application startup initializes Application Services, configures History, Bookmarks, Passwords, Tabs, CreditCards and Addresses engines, starts `FxaAccountManager`, and enables periodic sync. The settings screen provides sign-in, manual sync, remote tabs and logout.

### OAuth and WebChannel

The account sign-in surface now uses a GeckoView session plus Mozilla's `FxaWebChannelFeature`, `GeckoEngine` and `BrowserStore`. This is important because the Fenix redirect is a WebChannel OAuth flow; a plain Android WebView cannot implement the full WebChannel protocol. ModaFox continues to use the Fenix public client ID and its registered WebChannel redirect URI as an experimental compatibility path, with no package-name or signing-identity spoofing.

### Deliberate scope boundaries

- Existing default-profile ModaFox bookmarks and search-history data are intentionally not imported. The old database files remain untouched, but the default-profile bookmark UI now reads Places, so old-only bookmark records are not shown unless the user exports them before switching or adds them again.
- Only the default ModaFox Web Profile participates in Sync. Separate Web Profiles keep their local data isolated; per-profile FxA accounts/stores are not implemented.
- Private browsing data is excluded from History and Tabs and is not accepted by the credential-save prompts.
- The implementation is not yet considered build-verified. A GitHub Actions build must resolve all pinned Android Components artifacts and compile the GeckoView/WebChannel integrations before this checkpoint can be called complete.
