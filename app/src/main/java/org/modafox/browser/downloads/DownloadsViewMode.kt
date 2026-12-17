package org.modafox.browser.downloads

import android.content.SharedPreferences
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material3.DropdownMenu
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.modafox.browser.R
import org.modafox.browser.settings.downloads.DownloadSettingsKeys
import org.modafox.browser.ui.listscreen.ListMenuItem
import org.modafox.browser.ui.listscreen.PopupShape
import org.modafox.browser.ui.theme.LocalModaFoxColors

enum class LibraryViewMode(val key: String, @StringRes val label: Int) {
    LIST("list", R.string.downloads_view_mode_list),
    COMPACT("list_compact", R.string.downloads_view_mode_list_compact),
    GRID("grid", R.string.downloads_view_mode_grid);

    val isGrid: Boolean get() = this == GRID

    companion object {
        val Default = LIST

        fun fromKey(key: String?): LibraryViewMode = when (key) {
            "grid", "grid_small", "grid_extra_small" -> GRID
            "list_compact", "list_no_image" -> COMPACT
            "list_big", "list_large", "list", "list_small", "list_extra_small" -> LIST
            else -> Default
        }
    }
}

internal fun viewModeIcon(mode: LibraryViewMode): ImageVector = when (mode) {
    LibraryViewMode.LIST -> Icons.AutoMirrored.Filled.ViewList
    LibraryViewMode.COMPACT -> Icons.AutoMirrored.Filled.FormatListBulleted
    LibraryViewMode.GRID -> Icons.Filled.GridView
}

internal object LibraryViewModeStore {
    fun load(prefs: SharedPreferences): LibraryViewMode {
        prefs.getString(DownloadSettingsKeys.PREF_LIBRARY_VIEW_MODE, null)?.let { return LibraryViewMode.fromKey(it) }
        if (prefs.contains(DownloadSettingsKeys.PREF_LIBRARY_GRID)) {
            return if (prefs.getBoolean(DownloadSettingsKeys.PREF_LIBRARY_GRID, false)) LibraryViewMode.GRID else LibraryViewMode.LIST
        }
        return LibraryViewMode.Default
    }

    fun save(prefs: SharedPreferences, mode: LibraryViewMode) {
        prefs.edit().putString(DownloadSettingsKeys.PREF_LIBRARY_VIEW_MODE, mode.key).apply()
    }
}

@Composable
internal fun LibraryViewModeMenu(
    expanded: Boolean,
    current: LibraryViewMode,
    onDismiss: () -> Unit,
    onSelect: (LibraryViewMode) -> Unit
) {
    val colors = LocalModaFoxColors.current
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        shape = PopupShape,
        containerColor = colors.popupBackground,
        border = BorderStroke(1.dp, colors.popupStroke)
    ) {
        LibraryViewMode.entries.forEach { mode ->
            ListMenuItem(
                icon = viewModeIcon(mode),
                label = stringResource(mode.label),
                checked = mode == current
            ) {
                onDismiss()
                onSelect(mode)
            }
        }
    }
}
