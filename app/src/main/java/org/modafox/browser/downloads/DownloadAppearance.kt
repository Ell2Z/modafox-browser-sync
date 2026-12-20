package org.modafox.browser.downloads

import android.content.SharedPreferences
import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VerticalAlignTop
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.modafox.browser.R
import org.modafox.browser.ui.listscreen.ListSortOrder

enum class DownloadProgressStyle { RING, BAR }

enum class DownloadDensity(val cardPadding: Dp, val gap: Dp, val outer: Dp) {
    COMPACT(10.dp, 6.dp, 3.dp),
    COMFORTABLE(14.dp, 10.dp, 5.dp),
    SPACIOUS(18.dp, 14.dp, 8.dp)
}

enum class DownloadTapAction { OPEN, SHEET, SHARE }

enum class SheetActionId(@StringRes val label: Int, val icon: ImageVector) {
    FOLDER(R.string.downloads_sheet_folder, Icons.Filled.FolderOpen),
    RENAME(R.string.downloads_sheet_rename, Icons.Filled.Edit),
    DOWNLOAD_NEXT(R.string.downloads_sheet_download_next, Icons.Filled.VerticalAlignTop),
    SETTINGS(R.string.downloads_sheet_settings, Icons.Filled.Tune),
    UPDATE_LINK(R.string.downloads_sheet_update_link, Icons.Filled.Link),
    UPDATE_LINK_BROWSER(R.string.downloads_sheet_update_link_browser, Icons.Filled.Language),
    REDOWNLOAD(R.string.downloads_sheet_redownload, Icons.Filled.Refresh),
    COPY_LINK(R.string.downloads_sheet_copy_link, Icons.Filled.Link),
    COPY_NAME(R.string.downloads_sheet_copy_name, Icons.Filled.ContentCopy),
    COPY_PATH(R.string.downloads_sheet_copy_path, Icons.Filled.ContentCopy),
    PROPERTIES(R.string.download_menu_properties, Icons.Filled.Info)
}

object DownloadAppearanceKeys {
    const val SORT_KEY = "download_appearance_sort_key"
    const val SORT_ORDER = "download_appearance_sort_order"
}

data class DownloadAppearance(
    val progressStyle: DownloadProgressStyle = DownloadProgressStyle.RING,
    val density: DownloadDensity = DownloadDensity.COMFORTABLE,
    val showThumbnail: Boolean = true,
    val showSpeed: Boolean = true,
    val showEta: Boolean = true,
    val showSource: Boolean = false,
    val showParts: Boolean = true,
    val showLiveStats: Boolean = true,
    val showItemGraph: Boolean = true,
    val showTotalGraph: Boolean = true,
    val tapAction: DownloadTapAction = DownloadTapAction.OPEN,
    val sheetActions: List<SheetActionId> = SheetActionId.entries,
    val sortKey: DownloadSortKey = DownloadSortKey.DATE,
    val sortOrder: ListSortOrder = defaultSortOrder(DownloadSortKey.DATE),
    val notifActions: Boolean = true,
    val notifSpeed: Boolean = true,
    val notifProgress: Boolean = true,
    val notifQuietComplete: Boolean = false,
    val notifLiveUpdate: Boolean = true
) {
    companion object {
        fun read(prefs: SharedPreferences): DownloadAppearance {
            val key = enumOf(prefs.getString(DownloadAppearanceKeys.SORT_KEY, null), DownloadSortKey.DATE)
            return DownloadAppearance(
                sortKey = key,
                sortOrder = enumOf(prefs.getString(DownloadAppearanceKeys.SORT_ORDER, null), defaultSortOrder(key))
            )
        }

        fun saveSort(prefs: SharedPreferences, key: DownloadSortKey, order: ListSortOrder) {
            prefs.edit()
                .putString(DownloadAppearanceKeys.SORT_KEY, key.name)
                .putString(DownloadAppearanceKeys.SORT_ORDER, order.name)
                .apply()
        }
    }
}

fun defaultSortOrder(key: DownloadSortKey): ListSortOrder = when (key) {
    DownloadSortKey.NAME, DownloadSortKey.STATUS -> ListSortOrder.ASCENDING
    DownloadSortKey.DATE, DownloadSortKey.SIZE -> ListSortOrder.DESCENDING
}

private inline fun <reified T : Enum<T>> enumOf(name: String?, default: T): T =
    enumValues<T>().firstOrNull { it.name == name } ?: default

val LocalDownloadAppearance = staticCompositionLocalOf { DownloadAppearance() }
