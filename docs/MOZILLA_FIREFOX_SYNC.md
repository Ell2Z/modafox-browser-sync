# Mozilla Firefox Sync integration plan

This document records the implementation contract for the ModaFox fork. The goal is interoperability with Firefox Sync using Mozilla's maintained Android Components and Application Services libraries. It is not a custom cloud-sync protocol.

## User decisions

- Sync scope: Firefox Sync-compatible bookmarks, browsing history, open tabs / Send Tab, and saved passwords.
- First sign-in: preserve local data and merge it with the account's remote data.
- Keep normal and private browsing data isolated. Never sync private tabs or private browsing history.
- Do not require a ModaFox-hosted account or server.

## Existing application constraints discovered

- GeckoView is embedded directly; the app does not use the Fenix browser-state / storage architecture.
- `BookmarkManager` and `BookmarkDatabase` own the current local bookmark model. Bookmarks have app-local numeric IDs, profile IDs, nested folders, and URL uniqueness per profile. These IDs cannot be treated as Firefox Sync GUIDs.
- `SearchHistoryManager` / `SearchHistoryDatabase` store search queries, not a complete visited-page history. They must not be uploaded as the Firefox browsing-history engine.
- `TabSessionManager` stores local open-tab session state. Only eligible normal tabs should be offered for remote tab sharing; private tabs, private URLs, and session form state must never be uploaded.
- Current autofill support is Android Credential Manager / system Autofill integration, not a complete first-party password vault. Password Sync therefore needs a real secure local credential store and autofill integration, not a superficial toggle.
- Multiple web profiles exist. The initial integration must explicitly define which profile is the account's sync profile and must not silently mix data from separate profiles.

## Mozilla-supported building blocks

Use Mozilla Android Components / Application Services, rather than implementing FxA, Sync 1.5, key derivation, encryption, or record conflict handling independently:

- `service-firefox-accounts` / `FxaAccountManager` for Firefox Accounts OAuth, token/key management, device registration, and sync orchestration.
- `browser-storage-sync` Places-backed bookmark and history stores.
- `service-sync-logins` for encrypted login storage and password sync.
- Mozilla's syncable-store interfaces and sync manager for engine scheduling and status.
- Mozilla's supported tab/device constellation APIs for device discovery and Send Tab.

The versions of all Android Components artifacts must be selected as a compatible set and checked against the app's Kotlin, Android Gradle Plugin, minSdk, and GeckoView versions. Do not independently select arbitrary versions of individual artifacts.

## Required OAuth configuration

A production FxA OAuth client must be registered for ModaFox. Do not reuse the Android Components sample's client ID or impersonate Firefox's production client.

Supply the OAuth client ID and register the exact redirect URI supported by the chosen FxA integration. Inject the client ID at build time (Gradle property / CI secret or public build configuration); never commit OAuth client secrets. The app must handle the FxA redirect through a verified intent/deep-link handler and validate the returned state before completing authentication.

## Data migration and merge contract

1. Take a recoverable local backup before first account sync.
2. Import existing local bookmarks into the Mozilla Places-backed sync store without deleting the original rows.
3. Preserve folder hierarchy and ordering where the destination model supports them. Map app numeric IDs to stable sync GUIDs; never reuse local IDs as remote identifiers.
4. Deduplicate conservatively. Exact normalized URL matches may be merged; preserve the more useful title, favicon, timestamps, and folder placement without silently dropping distinct entries.
5. Merge remote bookmarks into the local UI's data source and verify that subsequent local edits are reflected in the sync store. A one-time import alone is insufficient.
6. Add real visited-page history capture/storage. Existing search-query history is a separate data type and must not be mislabeled as browsing history.
7. Passwords must be stored with platform-backed encryption / Mozilla's supported key provider, protected by Android Keystore, excluded from backups, and never logged or exported in plaintext.
8. All engines need deletion/tombstone propagation, retry handling, account reset handling, and explicit sync status.
9. Sign-out must stop scheduled work and remove account tokens/keys. It must not silently delete local bookmarks, history, or passwords.

## Privacy and safety requirements

- Private browsing data is never synced.
- Do not sync cookies, active form contents, or session restore state.
- Never log OAuth codes, access tokens, refresh tokens, Sync keys, passwords, or decrypted login records.
- Keep sync opt-in and expose per-engine switches.
- Use Mozilla's end-to-end encrypted Sync stores; do not proxy user data through a ModaFox server.
- Review the Mozilla data-collection / Glean requirements before enabling telemetry-bearing components in a distributed build.

## Implementation milestones

### M0 — Integration contract (this change)
Document the data model, OAuth prerequisite, security boundaries, and migration requirements.

### M1 — Build and authentication foundation
Pin a compatible Android Components release set, configure Rust HTTP/logging and secure persistence as required by Mozilla, register the OAuth redirect, implement sign-in / sign-out / account-state UI, and verify device registration.

### M2 — Bookmark bridge
Implement bidirectional bridging between the existing bookmark UI/database and the Mozilla Places Sync store. Test first-login merge, folder mapping, edits, deletions, duplicate URLs, and recovery.

### M3 — Browsing history
Add a dedicated visited-page history store and capture pipeline. Do not reuse search history as browsing history.

### M4 — Passwords
Integrate Mozilla's login store and key provider with Android Autofill / Credential Manager. Test migration, unlock, fill, update, delete, and re-authentication.

### M5 — Tabs and reliability
Add remote-device listing / Send Tab and eligible remote tabs UI. Add periodic/manual sync, per-engine controls, status/error UI, and offline/retry tests.

## Acceptance criteria

The feature is not complete until a clean build succeeds and real two-way tests pass against a separate Firefox installation: first-login merge, edits from either side, deletions from either side, password round-trip, remote device/tab operations, restart persistence, re-authentication, offline recovery, and private-data exclusion.
