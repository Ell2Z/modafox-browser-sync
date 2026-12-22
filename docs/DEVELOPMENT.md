# Development Guide

Local setup, Wireless ADB workflow, CI/CD, and GeckoView update rules.

## 1. Local Setup (Linux / Arch / CachyOS)

Check what is already installed first: `java -version`, `adb version`, `echo $ANDROID_HOME`, `gh auth status`.

### System Packages

```bash
sudo pacman -S --needed jdk17-openjdk android-tools github-cli git unzip curl
sudo archlinux-java set java-17-openjdk
```

### Lean Android SDK (No Emulators or NDK)

ModaFox has no C++/NDK code and is tested on physical devices over ADB. Only `platform-tools`, Android 37 platform, and build-tools are required:

```bash
# Extract Android command-line tools into $HOME/Android/Sdk/cmdline-tools/latest
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk
export ANDROID_HOME="$HOME/Android/Sdk"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$PATH"

yes | sdkmanager --licenses
sdkmanager "platform-tools" "platforms;android-37" "build-tools;37.0.0"
```

Create a gitignored `local.properties` in the repo root:

```properties
sdk.dir=/home/<user>/Android/Sdk
```

Optional block for local signed release builds:

```properties
signingConfig.storeFile=app/release_keystore.jks
signingConfig.storePassword=<password>
signingConfig.keyAlias=<alias>
signingConfig.keyPassword=<password>
```

## 2. Build & Wireless ADB Loop

Enable **Developer Options → Wireless debugging** on your device:

```bash
# Pair once, then connect
adb pair <PHONE_IP>:<PAIR_PORT>
adb connect <PHONE_IP>:<CONNECT_PORT>

# Fast Kotlin compile check
./gradlew compileGithubDebugKotlin

# Build, install, and launch single-ABI debug APK
./gradlew installGithubDebug -PonlyAbi=arm64-v8a
adb shell monkey -p org.modafox.browser.debug -c android.intent.category.LAUNCHER 1

# Stream app logs
adb logcat --pid=$(adb shell pidof -s org.modafox.browser.debug)
```

Useful extras:
- Dev prerelease build check: `./gradlew assembleGithubDev` (add `-PskipMinify` to skip R8 while debugging).
- Release build check: `./gradlew assembleGithubRelease` (add `-PskipMinify` to skip R8 while debugging).
- Reclaim build disk space: `./gradlew clean`.

## 3. CI/CD Workflows

All workflows run on `ubuntu-latest` (JDK 17 for Android builds):

| Workflow | Trigger | Purpose |
| --- | --- | --- |
| `.github/workflows/pr-check.yml` | PRs to `dev` and `main` (ignores `**.md`, `Update/**`) & `workflow_dispatch` | Checks locale parity, runs unit tests, and builds/uploads the `arm64-v8a` debug APK. |
| `.github/workflows/release.yml` | Push of `v*` tags or `workflow_dispatch` (`patch`/`minor`/`major` or explicit version) | Applies the bump to the latest `v*` tag (e.g. `v1.5.0` + `patch` = `1.5.1`, shown in the run summary), computes SemVer `versionCode`, builds signed APKs, syncs `app/build.gradle.kts`, updates `Update/Stable.json` and `CHANGELOG.md`, and publishes a GitHub Release. |
| `.github/workflows/dev-release.yml` | `workflow_dispatch` (`branch` defaulting to `dev`, `beta`/`minor`/`major` or explicit `X.Y.Z-betaN`) | Checks out the target branch (default `dev`), runs unit tests, builds and verifies signed 4-ABI `org.modafox.browser.dev` APKs (`assembleGithubDev`), updates only `Update/Beta.json` on `main` (leaving `dev`, `app/build.gradle.kts`, `CHANGELOG.md`, and `Update/Stable.json` untouched), tags the built commit with `dev-v*`, and publishes a GitHub Pre-release (`ModaFox Dev`). |
| `.github/workflows/pages.yml` | Pushes to `main` touching `docs/**` or `pages.yml`, plus `workflow_dispatch` | Deploys `docs/` to GitHub Pages. |

**Release details:**
- **Secrets:** `BASE_64_SIGNING_KEY`, `LOCAL_PROPERTIES`, `GIT_USERNAME`, `GIT_EMAIL` (and optional `PERSONAL_GITHUB_TOKEN` to push commits/tags; falls back to `GITHUB_TOKEN`). `PERSONAL_GITHUB_TOKEN` also needs the `workflow` scope for the release run to refresh the bump labels (e.g. `patch (1.5.1)`) in the Run workflow dropdown; without it the labels go stale.
- **`versionCode` formula:** `MAJOR * 1_000_000 + MINOR * 10_000 + PATCH * 100 + offset` (`99` for stable, `1..98` for `-betaN`).
- **Changelog:** Uses an existing `# vX.Y.Z` section in `CHANGELOG.md` verbatim; otherwise auto-generates one from `feat:`, `fix:`, and `perf:` commits since the previous tag.

## 4. Updating GeckoView

- Always pin the **stable** artifact (`org.mozilla.geckoview:geckoview` from `https://maven.mozilla.org/maven2/`) — never `geckoview-beta` or `geckoview-nightly`.
- Before bumping, check the [GeckoView API Changelog](https://mozilla.github.io/geckoview/javadoc/mozilla-central/org/mozilla/geckoview/doc-files/CHANGELOG) for breaking changes, deprecations, and new APIs, and update ModaFox delegates accordingly.
