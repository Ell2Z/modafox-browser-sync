package org.modafox.browser.settings.main

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Accessibility
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Tab
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WebAsset
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.modafox.browser.R
import org.modafox.browser.settings.common.RowDivider
import org.modafox.browser.settings.common.SettingsRow
import org.modafox.browser.settings.common.SettingsScreenScaffold
import org.modafox.browser.settings.common.SettingsSection
import org.modafox.browser.settings.common.SettingsSectionLabel
import org.modafox.browser.ui.theme.LocalModaFoxColors

enum class MainSettingsEntry {
    GENERAL, SEARCH, TABS_NAV, APPEARANCE, ACCESSIBILITY, PRIVACY, SITE_SETTINGS, DOWNLOADS, EXTENSIONS, BACKUP, SYNC, ABOUT
}

private class MainSettingsItem(
    val entry: MainSettingsEntry,
    val icon: ImageVector,
    val title: String,
    val summary: String,
    val onClick: () -> Unit
)

@Composable
fun MainSettingsScreen(
    versionName: String,
    selectedEntry: MainSettingsEntry? = null,
    onSearchClick: () -> Unit,
    onGeneralClick: () -> Unit,
    onSearchSettingsClick: () -> Unit,
    onTabsNavClick: () -> Unit,
    onAppearanceClick: () -> Unit,
    onAccessibilityClick: () -> Unit,
    onPrivacyClick: () -> Unit,
    onSiteSettingsClick: () -> Unit,
    onDownloadsClick: () -> Unit,
    onExtensionsClick: () -> Unit,
    onBackupClick: () -> Unit,
    onSyncClick: () -> Unit,
    onAboutClick: () -> Unit
) {
    val groups = listOf(
        stringResource(R.string.settings_group_browse) to listOf(
            MainSettingsItem(
                MainSettingsEntry.GENERAL, Icons.Filled.Tune,
                stringResource(R.string.settings_general_title), stringResource(R.string.settings_general_summary), onGeneralClick
            ),
            MainSettingsItem(
                MainSettingsEntry.SEARCH, Icons.Filled.Search,
                stringResource(R.string.pref_category_search), stringResource(R.string.settings_search_summary), onSearchSettingsClick
            ),
            MainSettingsItem(
                MainSettingsEntry.TABS_NAV, Icons.Filled.Tab,
                stringResource(R.string.settings_tabs_nav_title), stringResource(R.string.settings_tabs_nav_summary), onTabsNavClick
            )
        ),
        stringResource(R.string.settings_group_personalize) to listOf(
            MainSettingsItem(
                MainSettingsEntry.APPEARANCE, Icons.Filled.Palette,
                stringResource(R.string.pref_category_appearance), stringResource(R.string.settings_appearance_summary), onAppearanceClick
            ),
            MainSettingsItem(
                MainSettingsEntry.ACCESSIBILITY, Icons.Filled.Accessibility,
                stringResource(R.string.accessibility_title), stringResource(R.string.accessibility_summary), onAccessibilityClick
            )
        ),
        stringResource(R.string.settings_group_privacy_data) to listOf(
            MainSettingsItem(
                MainSettingsEntry.PRIVACY, Icons.Filled.Lock,
                stringResource(R.string.privacy_settings), stringResource(R.string.privacy_settings_summary), onPrivacyClick
            ),
            MainSettingsItem(
                MainSettingsEntry.SITE_SETTINGS, Icons.Filled.WebAsset,
                stringResource(R.string.site_settings), stringResource(R.string.site_settings_summary), onSiteSettingsClick
            ),
            MainSettingsItem(
                MainSettingsEntry.DOWNLOADS, Icons.Filled.Download,
                stringResource(R.string.download_settings_title), stringResource(R.string.download_settings_summary), onDownloadsClick
            ),
            MainSettingsItem(
                MainSettingsEntry.EXTENSIONS, Icons.Filled.Extension,
                stringResource(R.string.ext_title), stringResource(R.string.ext_settings_summary), onExtensionsClick
            ),
            MainSettingsItem(
                MainSettingsEntry.BACKUP, Icons.Filled.Backup,
                stringResource(R.string.backup_title), stringResource(R.string.backup_summary), onBackupClick
            ),
            MainSettingsItem(
                MainSettingsEntry.SYNC, Icons.Filled.Sync,
                stringResource(R.string.sync_settings_title), stringResource(R.string.sync_settings_summary), onSyncClick
            )
        ),
        stringResource(R.string.settings_group_app) to listOf(
            MainSettingsItem(
                MainSettingsEntry.ABOUT, Icons.Filled.Info,
                stringResource(R.string.about), stringResource(R.string.about_summary, versionName), onAboutClick
            )
        )
    )

    SettingsScreenScaffold {
        SettingsSearchPill(onClick = onSearchClick)
        groups.forEach { (label, items) ->
            SettingsSectionLabel(label)
            MainSettingsGroup(items, selectedEntry)
        }
    }
}

@Composable
private fun MainSettingsGroup(items: List<MainSettingsItem>, selectedEntry: MainSettingsEntry?) {
    val colors = LocalModaFoxColors.current
    SettingsSection(colors.cardBackground) {
        items.forEachIndexed { index, item ->
            if (index > 0) RowDivider(colors.divider)
            SettingsRow(
                icon = item.icon,
                title = item.title,
                summary = item.summary,
                colors = colors,
                selected = item.entry == selectedEntry,
                showChevron = true,
                onClick = item.onClick
            )
        }
    }
}

@Composable
private fun SettingsSearchPill(onClick: () -> Unit) {
    val colors = LocalModaFoxColors.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.cardBackground,
        border = if (colors.cardBackground == colors.background) BorderStroke(1.dp, colors.divider.copy(alpha = 0.45f)) else null,
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 18.dp)
            .height(52.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp)
        ) {
            Icon(
                Icons.Filled.Search,
                contentDescription = null,
                tint = colors.secondaryText,
                modifier = Modifier.size(20.dp)
            )
            Text(
                stringResource(R.string.settings_search),
                color = colors.secondaryText,
                fontSize = 15.sp,
                modifier = Modifier.padding(start = 12.dp)
            )
        }
    }
}
