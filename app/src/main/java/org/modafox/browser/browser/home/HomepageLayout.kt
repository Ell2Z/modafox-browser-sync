package org.modafox.browser.browser.home

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.modafox.browser.R
import org.modafox.browser.profiles.WebProfiles
import java.io.File

const val PREF_HOMEPAGE_COLUMNS = "homepage_columns"
const val PREF_HOMEPAGE_SEPARATE_TILES = "homepage_separate_tiles"

const val HOMEPAGE_DESIGN_SIMPLE = "simple"
const val HOMEPAGE_DESIGN_EXTENDED = "extended"

const val HOMEPAGE_ACTION_BOOKMARKS = "bookmarks"
const val HOMEPAGE_ACTION_HISTORY = "history"
const val HOMEPAGE_ACTION_DOWNLOADS = "downloads"
const val HOMEPAGE_ACTION_MODE = "mode"
const val HOMEPAGE_ACTION_SETTINGS = "settings"
const val HOMEPAGE_ACTION_EXTENSIONS = "extensions"
const val HOMEPAGE_ACTION_PROFILES = "profiles"

val HOMEPAGE_ALL_ACTIONS = listOf(
    HOMEPAGE_ACTION_BOOKMARKS,
    HOMEPAGE_ACTION_HISTORY,
    HOMEPAGE_ACTION_DOWNLOADS,
    HOMEPAGE_ACTION_MODE,
    HOMEPAGE_ACTION_SETTINGS,
    HOMEPAGE_ACTION_EXTENSIONS,
    HOMEPAGE_ACTION_PROFILES
)

val HOMEPAGE_DEFAULT_ACTIONS = listOf(
    HOMEPAGE_ACTION_BOOKMARKS,
    HOMEPAGE_ACTION_HISTORY,
    HOMEPAGE_ACTION_DOWNLOADS,
    HOMEPAGE_ACTION_EXTENSIONS
)

val HOMEPAGE_COLUMN_CHOICES = listOf(0, 3, 4, 5, 6)

private const val HOMEPAGE_IMAGE_DIR_NAME = "homepage"

fun homepageImageDir(context: Context): File = File(context.filesDir, HOMEPAGE_IMAGE_DIR_NAME)

fun isTabletDisplay(context: Context): Boolean =
    context.resources.configuration.smallestScreenWidthDp >= 600

fun defaultHomepageDesign(context: Context): String =
    if (isTabletDisplay(context)) HOMEPAGE_DESIGN_EXTENDED else HOMEPAGE_DESIGN_SIMPLE

fun readHomepageDesign(context: Context, prefs: SharedPreferences, profileId: String? = null): String {
    val raw = prefs.getString(homepageResolvedKey(prefs, PREF_HOMEPAGE_DESIGN, profileId), null)
    return when (raw) {
        HOMEPAGE_DESIGN_SIMPLE, HOMEPAGE_DESIGN_EXTENDED -> raw
        else -> defaultHomepageDesign(context)
    }
}

/** Places centered homepage content at an optical vertical bias (~34% slack above) so it sits comfortably around the screen's visual center without sinking too low under a top toolbar. */
internal val HomepageOpticalCenterArrangement = object : Arrangement.Vertical {
    override fun Density.arrange(totalSize: Int, sizes: IntArray, outPositions: IntArray) {
        val contentHeight = sizes.sum()
        var y = ((totalSize - contentHeight) * 0.34f).toInt().coerceAtLeast(0)
        for (i in sizes.indices) {
            outPositions[i] = y
            y += sizes[i]
        }
    }
}

data class HomepageLayout(
    val design: String = HOMEPAGE_DESIGN_SIMPLE,
    val showFavorites: Boolean = true,
    val showRecent: Boolean = false,
    val columns: Int = 0,
    val separateTiles: Boolean = false
)

fun isDefaultHomepageProfile(profileId: String?): Boolean =
    profileId.isNullOrEmpty() || profileId == WebProfiles.DEFAULT_ID

fun homepageKey(base: String, profileId: String?): String =
    if (isDefaultHomepageProfile(profileId)) base else "$base@$profileId"

fun homepageResolvedKey(prefs: SharedPreferences, base: String, profileId: String?): String {
    val scoped = homepageKey(base, profileId)
    return if (scoped != base && prefs.contains(scoped)) scoped else base
}

private class HomeScope(val prefs: SharedPreferences, val profileId: String?) {
    fun string(base: String, default: String): String =
        prefs.getString(homepageResolvedKey(prefs, base, profileId), default) ?: default

    fun bool(base: String, default: Boolean): Boolean =
        prefs.getBoolean(homepageResolvedKey(prefs, base, profileId), default)

    fun int(base: String, default: Int): Int =
        prefs.getInt(homepageResolvedKey(prefs, base, profileId), default)
}

fun readHomepageLayout(context: Context, prefs: SharedPreferences, profileId: String? = null): HomepageLayout {
    val scope = HomeScope(prefs, profileId)
    return HomepageLayout(
        design = readHomepageDesign(context, prefs, profileId),
        showFavorites = scope.bool(PREF_HOMEPAGE_SHOW_FAVORITES, true),
        showRecent = scope.bool(PREF_HOMEPAGE_SHOW_RECENT, false),
        columns = scope.int(PREF_HOMEPAGE_COLUMNS, 4).coerceIn(0, 6),
        separateTiles = !isDefaultHomepageProfile(profileId) && prefs.getBoolean(homepageKey(PREF_HOMEPAGE_SEPARATE_TILES, profileId), false)
    )
}

internal fun resetHomepageProfile(context: Context, prefs: SharedPreferences, profileId: String) {
    val suffix = "@$profileId"
    val editor = prefs.edit()
    prefs.all.keys.filter { it.startsWith("homepage_") && it.endsWith(suffix) }.forEach { editor.remove(it) }
    editor.apply()
    homepageImageDir(context).listFiles()?.forEach { if (it.name.contains(suffix)) it.delete() }
    HomeTileStore.forget(profileId)
}

fun homepageActionIcon(key: String): ImageVector = when (key) {
    HOMEPAGE_ACTION_BOOKMARKS -> Icons.Outlined.BookmarkBorder
    HOMEPAGE_ACTION_HISTORY -> Icons.Outlined.History
    HOMEPAGE_ACTION_DOWNLOADS -> Icons.Outlined.Download
    HOMEPAGE_ACTION_SETTINGS -> Icons.Outlined.Settings
    HOMEPAGE_ACTION_EXTENSIONS -> Icons.Outlined.Extension
    HOMEPAGE_ACTION_PROFILES -> Icons.Outlined.AccountCircle
    else -> org.modafox.browser.ui.IncognitoIcon
}

fun homepageActionLabel(key: String): Int = when (key) {
    HOMEPAGE_ACTION_BOOKMARKS -> R.string.menu_bookmarks
    HOMEPAGE_ACTION_HISTORY -> R.string.menu_history
    HOMEPAGE_ACTION_DOWNLOADS -> R.string.menu_downloads
    HOMEPAGE_ACTION_SETTINGS -> R.string.settings
    HOMEPAGE_ACTION_EXTENSIONS -> R.string.ext_title
    HOMEPAGE_ACTION_PROFILES -> R.string.profiles_title
    else -> R.string.homepage_action_mode
}
