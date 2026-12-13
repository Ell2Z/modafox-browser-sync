package org.modafox.browser.settings.browser

import android.content.SharedPreferences
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Gradient
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.preference.PreferenceManager
import org.modafox.browser.R
import org.modafox.browser.browser.home.HOMEPAGE_MODAFOX
import org.modafox.browser.browser.home.HOMEPAGE_COLUMN_CHOICES
import org.modafox.browser.browser.home.HOMEPAGE_CUSTOM
import org.modafox.browser.browser.home.HOMEPAGE_DESIGN_EXTENDED
import org.modafox.browser.browser.home.HOMEPAGE_SEARCH_ENGINE
import org.modafox.browser.browser.home.PREF_HOMEPAGE
import org.modafox.browser.browser.home.PREF_HOMEPAGE_COLUMNS
import org.modafox.browser.browser.home.PREF_HOMEPAGE_CUSTOM_URL
import org.modafox.browser.browser.home.PREF_HOMEPAGE_DESIGN
import org.modafox.browser.browser.home.PREF_HOMEPAGE_SEPARATE_TILES
import org.modafox.browser.browser.home.PREF_HOMEPAGE_SHOW_FAVORITES
import org.modafox.browser.browser.home.PREF_HOMEPAGE_SHOW_RECENT
import org.modafox.browser.browser.home.HOMEPAGE_PREVIEW_RATIO
import org.modafox.browser.browser.home.HomepageLayout
import org.modafox.browser.browser.home.HomepagePreview
import org.modafox.browser.browser.home.homepageKey
import org.modafox.browser.browser.home.readHomepageLayout
import org.modafox.browser.browser.home.resetHomepageProfile
import org.modafox.browser.profiles.ProfileRepository
import org.modafox.browser.settings.SettingsActivity
import org.modafox.browser.settings.common.SettingsRow
import org.modafox.browser.settings.common.SettingsScreenScaffold
import org.modafox.browser.settings.common.SettingsSection
import org.modafox.browser.settings.common.SettingsSectionLabel
import org.modafox.browser.ui.ModaFoxSwitch
import org.modafox.browser.ui.theme.LocalModaFoxColors

@Composable
private fun HomepageSwitchRow(
    icon: ImageVector,
    title: String,
    summary: String,
    checked: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit
) {
    SettingsRow(
        icon = icon,
        title = title,
        summary = summary,
        colors = LocalModaFoxColors.current,
        enabled = enabled,
        onClick = { if (enabled) onToggle() },
        trailing = { ModaFoxSwitch(checked = checked && enabled) }
    )
}

@Composable
private fun HomepageValueRow(
    icon: ImageVector,
    title: String,
    summary: String,
    enabled: Boolean,
    swatch: Color? = null,
    onClick: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    SettingsRow(
        icon = icon,
        title = title,
        summary = summary,
        colors = colors,
        enabled = enabled,
        onClick = { if (enabled) onClick() },
        trailing = {
            if (swatch != null) {
                Box(
                    Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(swatch)
                        .border(1.dp, colors.divider, CircleShape)
                )
            }
        }
    )
}

@Composable
private fun HomepagePreviewCard(layout: HomepageLayout, profileId: String?, enabled: Boolean, onExpand: () -> Unit) {
    val colors = LocalModaFoxColors.current
    Surface(
        color = colors.cardBackground,
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.padding(12.dp)
        ) {
            HomepagePreview(layout, profileId, width = 72.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.homepage_preview_title),
                    color = colors.onSurface, fontSize = 16.sp, fontWeight = FontWeight.SemiBold
                )
                Text(
                    stringResource(if (enabled) R.string.homepage_preview_hint else R.string.homepage_preview_unavailable),
                    color = colors.secondaryText, fontSize = 13.sp,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
            IconButton(onClick = onExpand) {
                Icon(
                    imageVector = Icons.Filled.OpenInFull,
                    contentDescription = stringResource(R.string.homepage_preview_expand),
                    tint = colors.primary
                )
            }
        }
    }
}

@Composable
private fun HomepagePreviewOverlay(layout: HomepageLayout, profileId: String?, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .clickable(onClick = onClose),
        contentAlignment = Alignment.Center
    ) {
        val byWidth = maxWidth - 48.dp
        val byHeight = (maxHeight - 64.dp) / HOMEPAGE_PREVIEW_RATIO
        HomepagePreview(layout, profileId, width = if (byWidth < byHeight) byWidth else byHeight)
    }
}

@Composable
fun HomepageSettingsPane(activity: SettingsActivity) {
    val colors = LocalModaFoxColors.current
    val prefs = remember { PreferenceManager.getDefaultSharedPreferences(activity) }
    val hideStatusBar = remember { prefs.getBoolean("hide_status_bar", false) }
    val hideSystemNavigation = remember { prefs.getBoolean("hide_system_navigation", false) }
    var homepage by remember { mutableStateOf(prefs.getString(PREF_HOMEPAGE, HOMEPAGE_MODAFOX) ?: HOMEPAGE_MODAFOX) }
    var customUrl by remember { mutableStateOf(prefs.getString(PREF_HOMEPAGE_CUSTOM_URL, "") ?: "") }
    var homepageDialogOpen by remember { mutableStateOf(false) }
    var designDialogOpen by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<String?>(null) }
    var previewExpanded by remember { mutableStateOf(false) }
    var version by remember { mutableIntStateOf(0) }
    var scopeId by remember { mutableStateOf<String?>(null) }
    val profiles = remember { runCatching { ProfileRepository.all(activity) }.getOrElse { emptyList() } }
    val layout = remember(scopeId, version) { readHomepageLayout(activity, prefs, scopeId) }
    val optionsEnabled = homepage != HOMEPAGE_SEARCH_ENGINE && homepage != HOMEPAGE_CUSTOM
    val defaultProfileName = stringResource(R.string.profiles_default_name)
    val scopeName = profiles.firstOrNull { it.id == scopeId }?.name ?: defaultProfileName

    fun key(base: String): String = homepageKey(base, scopeId)

    fun save(block: SharedPreferences.Editor.() -> Unit) {
        prefs.edit().apply(block).apply()
        version++
        dialog = null
    }

    fun flip(base: String, current: Boolean) = save { putBoolean(key(base), !current) }

    val columnOptions = HOMEPAGE_COLUMN_CHOICES.map {
        it.toString() to if (it == 0) stringResource(R.string.homepage_columns_auto) else it.toString()
    }
    val scopeOptions = listOf("" to defaultProfileName) + profiles.map { it.id to it.name }

    fun optionLabel(options: List<Pair<String, String>>, key: String): String =
        options.firstOrNull { it.first == key }?.second.orEmpty()

    SettingsScreenScaffold(
        header = {
            HomepagePreviewCard(layout, scopeId, enabled = optionsEnabled) { previewExpanded = true }
        },
        overlay = {
            if (previewExpanded) {
                HomepagePreviewOverlay(layout, scopeId) { previewExpanded = false }
            }
            if (homepageDialogOpen) {
                HomepageDialog(
                    current = homepage,
                    currentCustomUrl = customUrl,
                    hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
                    onConfirm = { selected, url ->
                        prefs.edit().putString(PREF_HOMEPAGE, selected).putString(PREF_HOMEPAGE_CUSTOM_URL, url).apply()
                        homepage = selected
                        customUrl = url
                        homepageDialogOpen = false
                    },
                    onDismiss = { homepageDialogOpen = false }
                )
            }
            if (designDialogOpen) {
                HomepageDesignDialog(
                    current = layout.design,
                    hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
                    onConfirm = { selected ->
                        designDialogOpen = false
                        save { putString(key(PREF_HOMEPAGE_DESIGN), selected) }
                    },
                    onDismiss = { designDialogOpen = false }
                )
            }
            val dismiss = { dialog = null }
            when (dialog) {
                "scope" -> HomepageChoiceDialog(
                    title = stringResource(R.string.homepage_scope_title), options = scopeOptions, current = scopeId.orEmpty(),
                    hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
                    onConfirm = { picked -> scopeId = picked.ifEmpty { null }; dialog = null },
                    onDismiss = dismiss
                )
                "columns" -> HomepageChoiceDialog(
                    title = stringResource(R.string.homepage_columns_title), options = columnOptions, current = layout.columns.toString(),
                    hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
                    onConfirm = { picked -> save { putInt(key(PREF_HOMEPAGE_COLUMNS), picked.toInt()) } },
                    onDismiss = dismiss
                )
                "reset" -> HomepageConfirmDialog(
                    title = stringResource(R.string.homepage_profile_reset_title),
                    message = stringResource(R.string.homepage_profile_reset_message),
                    hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
                    onConfirm = {
                        scopeId?.let { resetHomepageProfile(activity, prefs, it) }
                        version++
                        dialog = null
                    },
                    onDismiss = dismiss
                )
            }
        }
    ) {
        if (profiles.isNotEmpty()) {
            SettingsSectionLabel(stringResource(R.string.homepage_section_profile))
            SettingsSection(colors.cardBackground) {
                HomepageValueRow(Icons.Filled.AccountCircle, stringResource(R.string.homepage_scope_title), scopeName, true) { dialog = "scope" }
                if (scopeId != null) {
                    HomepageSwitchRow(
                        Icons.Filled.Bookmarks, stringResource(R.string.homepage_separate_tiles_title),
                        stringResource(R.string.homepage_separate_tiles_summary), layout.separateTiles, true
                    ) { flip(PREF_HOMEPAGE_SEPARATE_TILES, layout.separateTiles) }
                    HomepageValueRow(
                        Icons.Filled.RestartAlt, stringResource(R.string.homepage_profile_reset_title),
                        stringResource(R.string.homepage_profile_reset_summary), true
                    ) { dialog = "reset" }
                }
            }
        }

        SettingsSectionLabel(stringResource(R.string.pref_category_homepage))
        SettingsSection(colors.cardBackground) {
            if (scopeId == null) {
                SettingsRow(
                    icon = Icons.Filled.Home,
                    title = stringResource(R.string.homepage_title),
                    summary = homepageSummaryText(homepage, customUrl),
                    colors = colors,
                    onClick = { homepageDialogOpen = true }
                )
            }
            HomepageValueRow(
                Icons.Filled.Gradient, stringResource(R.string.homepage_design_title),
                homepageDesignSummaryText(layout.design), optionsEnabled
            ) { designDialogOpen = true }
        }

        SettingsSectionLabel(stringResource(R.string.homepage_section_content))
        SettingsSection(colors.cardBackground) {
            HomepageSwitchRow(
                Icons.Filled.Bookmark, stringResource(R.string.homepage_show_favorites_title),
                stringResource(R.string.homepage_show_favorites_summary), layout.showFavorites, optionsEnabled
            ) { flip(PREF_HOMEPAGE_SHOW_FAVORITES, layout.showFavorites) }
            HomepageSwitchRow(
                Icons.Filled.History, stringResource(R.string.homepage_show_recent_title),
                stringResource(R.string.homepage_show_recent_summary), layout.showRecent, optionsEnabled
            ) { flip(PREF_HOMEPAGE_SHOW_RECENT, layout.showRecent) }
            HomepageValueRow(
                Icons.Filled.GridView, stringResource(R.string.homepage_columns_title),
                optionLabel(columnOptions, layout.columns.toString()), optionsEnabled
            ) { dialog = "columns" }
        }
    }
}

@Composable
private fun homepageSummaryText(homepage: String, customUrl: String): String = when (homepage) {
    HOMEPAGE_SEARCH_ENGINE -> stringResource(R.string.homepage_search_engine)
    HOMEPAGE_CUSTOM -> customUrl.ifBlank { stringResource(R.string.homepage_custom) }
    else -> stringResource(R.string.homepage_modafox)
}

@Composable
private fun homepageDesignSummaryText(design: String): String = when (design) {
    HOMEPAGE_DESIGN_EXTENDED -> stringResource(R.string.homepage_design_extended)
    else -> stringResource(R.string.homepage_design_simple)
}
