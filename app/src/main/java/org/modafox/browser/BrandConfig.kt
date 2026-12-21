package org.modafox.browser

object BrandConfig {
    const val APP_NAME = "ModaFox"
    const val REPO_OWNER = "abidhasansojib"
    const val REPO_NAME = "modafox-browser"

    const val GITHUB_URL = "https://github.com/$REPO_OWNER/$REPO_NAME"
    const val GITHUB_RELEASES_URL = "$GITHUB_URL/releases"
    const val GITHUB_ISSUES_URL = "$GITHUB_URL/issues"

    const val LICENSE_URL = "$GITHUB_URL/blob/main/LICENSE"
    const val PRIVACY_POLICY_WEB_URL = "$GITHUB_URL/blob/main/PRIVACY_POLICY.md"
    const val TERMS_WEB_URL = "$GITHUB_URL/blob/main/TERMS_OF_SERVICE.md"

    private const val RAW_BASE_URL = "https://raw.githubusercontent.com/$REPO_OWNER/$REPO_NAME/main"
    const val LICENSE_RAW_URL = "$RAW_BASE_URL/LICENSE"
    const val PRIVACY_POLICY_RAW_URL = "$RAW_BASE_URL/PRIVACY_POLICY.md"
    const val TERMS_RAW_URL = "$RAW_BASE_URL/TERMS_OF_SERVICE.md"
    const val CHANGELOG_RAW_URL = "$RAW_BASE_URL/CHANGELOG.md"

    const val UPDATE_STABLE_URL = "$RAW_BASE_URL/Update/Stable.json"
    const val UPDATE_BETA_URL = "$RAW_BASE_URL/Update/Beta.json"
}
