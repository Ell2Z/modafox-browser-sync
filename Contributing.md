# Contributing to ModaFox

Bug reports, pull requests, and translations are welcome.

## Reporting Bugs & Suggesting Features

1. Search existing [issues](https://github.com/abidhasansojib/modafox-browser/issues) first.
2. Include your Android version, device model, ModaFox version, and clear reproduction steps.

## Pull Requests

All pull requests should target the **`dev`** branch (`main` is reserved for stable releases promoted from `dev`).

1. Fork [abidhasansojib/modafox-browser](https://github.com/abidhasansojib/modafox-browser) and branch off `dev` (`feat/*` or `fix/*`).
2. Follow the standards in [AGENTS.md](AGENTS.md) (100% Jetpack Compose + Material 3, no XML layouts or legacy views) and check [docs/FEATURES.md](docs/FEATURES.md) so removed upstream features are not reintroduced.
3. Use Conventional Commits (`feat:`, `fix:`, `perf:`) where possible — release changelogs are generated from commit history.
4. Verify with `./gradlew compileGithubDebugKotlin` and `./gradlew testGithubDebugUnitTest` (and test on a physical device for UI or engine changes).
5. Open a pull request against **`dev`** with a brief summary of what changed and why.

See [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md) for local SDK setup and Wireless ADB instructions.

## Translations

1. Copy `app/src/main/res/values/strings.xml`.
2. Translate only the text inside `<string>` tags — keep string names, XML structure, placeholders (`%s`, `%1$d`), and Unicode escapes (`\uXXXX`) intact.
3. Save as `app/src/main/res/values-<lang>/strings.xml` (e.g. `values-es/strings.xml` or `values-pt-rBR/strings.xml`).
4. Open a pull request against **`dev`** with your translated file.
