package org.modafox.browser.settings.appearance

import androidx.compose.ui.text.style.TextOverflow
import org.modafox.browser.ui.theme.rememberIsLightTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import org.modafox.browser.ui.ModaFoxRadioButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.modafox.browser.R
import org.modafox.browser.ui.ModaFoxDialog
import org.modafox.browser.ui.scrollToSelection
import org.modafox.browser.settings.common.SettingsPickerOptionBottomSpacing
import org.modafox.browser.settings.common.SettingsPickerOptionContentPadding
import org.modafox.browser.setup.AccentSwatch
import org.modafox.browser.setup.AddressBarPreview
import org.modafox.browser.setup.CheckSlot
import org.modafox.browser.setup.DefaultChip
import org.modafox.browser.setup.DrawableImage
import org.modafox.browser.setup.ScrollHidePreview
import org.modafox.browser.setup.SelectableCard
import org.modafox.browser.setup.rememberIntensitySwatchColors
import org.modafox.browser.setup.scrollCardVisible
import org.modafox.browser.ui.ThemeSwatchUtils
import org.modafox.browser.ui.theme.LocalModaFoxColors
import org.modafox.browser.util.LocaleHelper

private val OptionContentPadding = SettingsPickerOptionContentPadding
private val OptionBottomSpacing = SettingsPickerOptionBottomSpacing

@Composable
private fun rememberBgSurface(theme: String, accent: String): Pair<Color, Color> {
    val context = LocalContext.current
    val isLight = rememberIsLightTheme(theme)
    return remember(theme, accent, isLight) {
        val swatch = ThemeSwatchUtils.resolveSwatchColors(context, theme, accent)
        Color(swatch.bg) to Color(swatch.surface)
    }
}

@Composable
fun ThemeSelectorDialog(current: String, hideStatusBar: Boolean, hideSystemNavigation: Boolean, onSelect: (String) -> Unit, onDismiss: () -> Unit) {
    val colors = LocalModaFoxColors.current
    val scrollState = rememberScrollState()
    ModaFoxDialog(title = stringResource(R.string.pref_app_theme_title), hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation, onDismiss = onDismiss, scrollState = scrollState) {
        data class ThemeOption(val key: String, val titleRes: Int, val descRes: Int, val drawableRes: Int)
        listOf(
            ThemeOption("system", R.string.theme_system, R.string.theme_system_desc, R.drawable.theme_swatch_system),
            ThemeOption("dark", R.string.theme_dark, R.string.theme_dark_desc, R.drawable.theme_swatch_dark),
            ThemeOption("light", R.string.theme_light, R.string.theme_light_desc, R.drawable.theme_swatch_light)
        ).forEach { option ->
            SelectableCard(
                selected = current == option.key, onClick = { onSelect(option.key) },
                cardBackground = colors.surfaceVariant, primary = colors.primary,
                contentPadding = OptionContentPadding, bottomSpacing = OptionBottomSpacing,
                modifier = Modifier.scrollToSelection(scrollState, current == option.key)
            ) {
                DrawableImage(option.drawableRes, modifier = Modifier.size(44.dp))
                Column(Modifier.weight(1f).padding(start = 16.dp, end = 8.dp)) {
                    Text(stringResource(option.titleRes), color = colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text(stringResource(option.descRes), color = colors.secondaryText, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
                }
                CheckSlot(current == option.key, colors.primary)
            }
        }
    }
}

@Composable
fun AccentColorDialog(current: String, theme: String, hideStatusBar: Boolean, hideSystemNavigation: Boolean, onSelect: (String) -> Unit, onDismiss: () -> Unit) {
    val colors = LocalModaFoxColors.current
    val context = LocalContext.current
    val scrollState = rememberScrollState()
    ModaFoxDialog(title = stringResource(R.string.pref_accent_color_title), hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation, onDismiss = onDismiss, scrollState = scrollState) {
        data class AccentOption(val key: String, val titleRes: Int, val descRes: Int)
        listOf(
            AccentOption("material_you", R.string.accent_material_you, R.string.accent_material_you_desc),
            AccentOption("default", R.string.accent_default, R.string.accent_default_desc),
            AccentOption("blue", R.string.accent_blue, R.string.accent_blue_desc),
            AccentOption("indigo", R.string.accent_indigo, R.string.accent_indigo_desc),
            AccentOption("purple", R.string.accent_purple, R.string.accent_purple_desc),
            AccentOption("pink", R.string.accent_pink, R.string.accent_pink_desc),
            AccentOption("crimson", R.string.accent_crimson, R.string.accent_crimson_desc),
            AccentOption("orange", R.string.accent_orange, R.string.accent_orange_desc),
            AccentOption("amber", R.string.accent_amber, R.string.accent_amber_desc),
            AccentOption("emerald", R.string.accent_emerald, R.string.accent_emerald_desc),
            AccentOption("teal", R.string.accent_teal, R.string.accent_teal_desc),
            AccentOption("slate", R.string.accent_slate, R.string.accent_slate_desc)
        ).forEach { option ->
            val swatch = remember(theme, option.key, colors.isLight) {
                ThemeSwatchUtils.resolveSwatchColors(context, theme, option.key)
            }
            SelectableCard(
                selected = current == option.key, onClick = { onSelect(option.key) },
                cardBackground = colors.surfaceVariant, primary = colors.primary,
                contentPadding = OptionContentPadding, bottomSpacing = OptionBottomSpacing,
                modifier = Modifier.scrollToSelection(scrollState, current == option.key)
            ) {
                AccentSwatch(Color(swatch.bg), Color(swatch.surface), Color(swatch.accent))
                Column(Modifier.weight(1f).padding(start = 16.dp, end = 8.dp)) {
                    Text(stringResource(option.titleRes), color = colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text(stringResource(option.descRes), color = colors.secondaryText, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
                }
                CheckSlot(current == option.key, colors.primary)
            }
        }
    }
}

@Composable
fun SurfaceIntensityDialog(
    current: String,
    theme: String,
    accent: String,
    hideStatusBar: Boolean, hideSystemNavigation: Boolean,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    val strongVisible = true
    val swatches = rememberIntensitySwatchColors(theme, accent)
    val scrollState = rememberScrollState()

    ModaFoxDialog(title = stringResource(R.string.pref_surface_intensity_title), hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation, onDismiss = onDismiss, scrollState = scrollState) {
        SelectableCard(
            selected = current == "no_tint", onClick = { onSelect("no_tint") },
            cardBackground = colors.surfaceVariant, primary = colors.primary,
            contentPadding = OptionContentPadding, bottomSpacing = OptionBottomSpacing,
            modifier = Modifier.scrollToSelection(scrollState, current == "no_tint")
        ) {
            AccentSwatch(swatches.noTintBg, swatches.noTintSurface, swatches.accent)
            Column(Modifier.weight(1f).padding(start = 16.dp, end = 8.dp)) {
                Text(stringResource(R.string.surface_intensity_no_tint), color = colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.surface_intensity_no_tint_desc), color = colors.secondaryText, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
            }
            CheckSlot(current == "no_tint", colors.primary)
        }
        SelectableCard(
            selected = current == "soft_tint", onClick = { onSelect("soft_tint") },
            cardBackground = colors.surfaceVariant, primary = colors.primary,
            contentPadding = OptionContentPadding, bottomSpacing = OptionBottomSpacing,
            modifier = Modifier.scrollToSelection(scrollState, current == "soft_tint")
        ) {
            AccentSwatch(swatches.softBg, swatches.softSurface, swatches.accent)
            Column(Modifier.weight(1f).padding(start = 16.dp, end = 8.dp)) {
                Text(stringResource(R.string.surface_intensity_soft), color = colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.surface_intensity_soft_desc), color = colors.secondaryText, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
            }
            CheckSlot(current == "soft_tint", colors.primary)
        }
        if (strongVisible) {
            SelectableCard(
                selected = current == "strong_tint", onClick = { onSelect("strong_tint") },
                cardBackground = colors.surfaceVariant, primary = colors.primary,
                contentPadding = OptionContentPadding, bottomSpacing = OptionBottomSpacing,
                modifier = Modifier.scrollToSelection(scrollState, current == "strong_tint")
            ) {
                AccentSwatch(swatches.strongBg, swatches.strongSurface, swatches.accent)
                Column(Modifier.weight(1f).padding(start = 16.dp, end = 8.dp)) {
                    Text(stringResource(R.string.surface_intensity_strong), color = colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text(stringResource(R.string.surface_intensity_strong_desc), color = colors.secondaryText, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
                }
                CheckSlot(current == "strong_tint", colors.primary)
            }
        }
        SelectableCard(
            selected = current == "pure_mode", onClick = { onSelect("pure_mode") },
            cardBackground = colors.surfaceVariant, primary = colors.primary,
            contentPadding = OptionContentPadding, bottomSpacing = OptionBottomSpacing,
            modifier = Modifier.scrollToSelection(scrollState, current == "pure_mode")
        ) {
            AccentSwatch(swatches.pureBg, swatches.pureSurface, swatches.accent)
            Column(Modifier.weight(1f).padding(start = 16.dp, end = 8.dp)) {
                Text(stringResource(R.string.surface_intensity_pure), color = colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text(
                    stringResource(if (colors.isLight) R.string.surface_intensity_pure_light_desc else R.string.surface_intensity_pure_dark_desc),
                    color = colors.secondaryText, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp)
                )
            }
            CheckSlot(current == "pure_mode", colors.primary)
        }
        SelectableCard(
            selected = current == "amoled_no_tint", onClick = { onSelect("amoled_no_tint") },
            cardBackground = colors.surfaceVariant, primary = colors.primary,
            contentPadding = OptionContentPadding, bottomSpacing = OptionBottomSpacing,
            modifier = Modifier.scrollToSelection(scrollState, current == "amoled_no_tint")
        ) {
            AccentSwatch(swatches.pureBg, swatches.pureSurface, swatches.accent)
            Column(Modifier.weight(1f).padding(start = 16.dp, end = 8.dp)) {
                Text(stringResource(R.string.surface_intensity_amoled_no_tint), color = colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text(
                    stringResource(if (colors.isLight) R.string.surface_intensity_amoled_no_tint_light_desc else R.string.surface_intensity_amoled_no_tint_dark_desc),
                    color = colors.secondaryText, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp)
                )
            }
            CheckSlot(current == "amoled_no_tint", colors.primary)
        }
    }
}

@Composable
fun AddressBarPositionDialog(
    current: String,
    theme: String,
    accent: String,
    hideStatusBar: Boolean, hideSystemNavigation: Boolean,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    val (bg, surface) = rememberBgSurface(theme, accent)
    val onSurface = colors.onSurface
    val scrollState = rememberScrollState()

    ModaFoxDialog(title = stringResource(R.string.pref_address_bar_position_title), hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation, onDismiss = onDismiss, scrollState = scrollState) {
        data class AddrOption(val key: String, val titleRes: Int, val descRes: Int)
        listOf(
            AddrOption("top", R.string.address_bar_position_top, R.string.address_bar_position_top_desc),
            AddrOption("bottom", R.string.address_bar_position_bottom, R.string.address_bar_position_bottom_desc)
        ).forEach { option ->
            SelectableCard(
                selected = current == option.key, onClick = { onSelect(option.key) },
                cardBackground = colors.surfaceVariant, primary = colors.primary,
                contentPadding = OptionContentPadding, bottomSpacing = OptionBottomSpacing,
                modifier = Modifier.scrollToSelection(scrollState, current == option.key)
            ) {
                AddressBarPreview(option.key, bg, surface, onSurface)
                Column(Modifier.weight(1f).padding(start = 12.dp, end = 8.dp)) {
                    Text(stringResource(option.titleRes), color = colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Text(stringResource(option.descRes), color = colors.secondaryText, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
                }
                CheckSlot(current == option.key, colors.primary)
            }
        }
    }
}

@Composable
fun TabBarPositionDialog(
    title: String,
    current: String,
    hideStatusBar: Boolean, hideSystemNavigation: Boolean,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    val scrollState = rememberScrollState()
    ModaFoxDialog(title = title, hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation, onDismiss = onDismiss, scrollState = scrollState) {
        listOf(
            Triple(org.modafox.browser.tabs.TabBarPlacement.FOLLOW, R.string.tab_bar_position_follow, R.string.tab_bar_position_follow_desc),
            Triple(org.modafox.browser.tabs.TabBarPlacement.TOP, R.string.address_bar_position_top, R.string.tab_bar_position_top_desc),
            Triple(org.modafox.browser.tabs.TabBarPlacement.BOTTOM, R.string.address_bar_position_bottom, R.string.tab_bar_position_bottom_desc)
        ).forEach { (key, titleRes, descRes) ->
            SelectableCard(
                selected = current == key, onClick = { onSelect(key) },
                cardBackground = colors.surfaceVariant, primary = colors.primary,
                contentPadding = OptionContentPadding, bottomSpacing = OptionBottomSpacing,
                modifier = Modifier.scrollToSelection(scrollState, current == key)
            ) {
                Column(Modifier.weight(1f).padding(start = 4.dp, end = 8.dp)) {
                    Text(stringResource(titleRes), color = colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Text(stringResource(descRes), color = colors.secondaryText, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
                }
                CheckSlot(current == key, colors.primary)
            }
        }
    }
}

@Composable
fun ScrollHideModeDialog(
    current: String,
    addressBarPosition: String,
    theme: String,
    accent: String,
    hideStatusBar: Boolean, hideSystemNavigation: Boolean,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    val (bg, surface) = rememberBgSurface(theme, accent)
    val onSurface = colors.onSurface
    val scrollState = rememberScrollState()

    ModaFoxDialog(title = stringResource(R.string.pref_nested_scroll_title), hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation, onDismiss = onDismiss, scrollState = scrollState) {
        listOf("off", "search_bar", "navigation_bar").forEach { kind ->
            if (scrollCardVisible(kind, addressBarPosition)) {
                val (titleRes, descRes) = when (kind) {
                    "off" -> R.string.nested_scroll_off to R.string.nested_scroll_off_desc
                    "search_bar" -> R.string.nested_scroll_search_bar to R.string.nested_scroll_search_bar_desc
                    else -> R.string.nested_scroll_search_bar to R.string.nested_scroll_search_bar_desc
                }
                val selected = when (kind) {
                    "search_bar" -> current == "search_bar" && addressBarPosition != "bottom"
                    "navigation_bar" -> current == "search_bar" && addressBarPosition == "bottom"
                    else -> current == kind
                }
                SelectableCard(
                    selected = selected, onClick = { onSelect(kind) },
                    cardBackground = colors.surfaceVariant, primary = colors.primary,
                    contentPadding = OptionContentPadding, bottomSpacing = OptionBottomSpacing,
                    modifier = Modifier.scrollToSelection(scrollState, selected)
                ) {
                    ScrollHidePreview(kind, addressBarPosition, bg, surface, onSurface, animate = kind != "off")
                    Column(Modifier.weight(1f).padding(start = 12.dp, end = 8.dp)) {
                        Text(stringResource(titleRes), color = colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        Text(stringResource(descRes), color = colors.secondaryText, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
                    }
                    CheckSlot(selected, colors.primary)
                }
            }
        }
    }
}

@Composable
fun ExitConfirmationDialog(
    current: String,
    hideStatusBar: Boolean, hideSystemNavigation: Boolean,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    var selected by remember(current) { mutableStateOf(current) }
    val scrollState = rememberScrollState()

    ModaFoxDialog(
        title = stringResource(R.string.exit_confirmation_title),
        hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
        onDismiss = onDismiss,
        scrollState = scrollState,
        footer = {
            Row(Modifier.fillMaxWidth().padding(end = 12.dp, bottom = 8.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(android.R.string.cancel), color = colors.primary, fontWeight = FontWeight.Medium)
                }
                TextButton(onClick = { onConfirm(selected) }) {
                    Text(stringResource(android.R.string.ok), color = colors.primary, fontWeight = FontWeight.Medium)
                }
            }
        }
    ) {
        data class ExitOption(val key: String, val titleRes: Int, val descRes: Int, val showDefault: Boolean)
        listOf(
            ExitOption("off", R.string.exit_confirmation_off, R.string.exit_confirmation_off_desc, false),
            ExitOption("toast", R.string.exit_confirmation_toast, R.string.exit_confirmation_toast_desc, true),
            ExitOption("dialog", R.string.exit_confirmation_dialog, R.string.exit_confirmation_dialog_desc, false)
        ).forEach { option ->
            val sel = selected == option.key
            SelectableCard(
                selected = sel, onClick = { selected = option.key },
                cardBackground = colors.surfaceVariant, primary = colors.primary,
                contentPadding = OptionContentPadding, bottomSpacing = OptionBottomSpacing,
                modifier = Modifier.scrollToSelection(scrollState, sel)
            ) {
                ModaFoxRadioButton(selected = sel)
                Column(Modifier.weight(1f).padding(start = 12.dp, end = 8.dp)) {
                    Text(stringResource(option.titleRes), color = colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Text(stringResource(option.descRes), color = colors.secondaryText, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
                }
                if (option.showDefault) DefaultChip(stringResource(R.string.default_label), colors.primary)
            }
        }
    }
}

@Composable
fun BackCloseTabDialog(
    current: String,
    hideStatusBar: Boolean, hideSystemNavigation: Boolean,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    val scrollState = rememberScrollState()

    ModaFoxDialog(
        title = stringResource(R.string.back_close_tab_title),
        hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
        onDismiss = onDismiss,
        scrollState = scrollState
    ) {
        data class BackOption(val key: String, val titleRes: Int, val descRes: Int, val showDefault: Boolean)
        listOf(
            BackOption("opener", R.string.back_close_tab_opener, R.string.back_close_tab_opener_desc, true),
            BackOption("any", R.string.back_close_tab_any, R.string.back_close_tab_any_desc, false),
            BackOption("never", R.string.back_close_tab_never, R.string.back_close_tab_never_desc, false)
        ).forEach { option ->
            val sel = current == option.key
            SelectableCard(
                selected = sel, onClick = { onSelect(option.key) },
                cardBackground = colors.surfaceVariant, primary = colors.primary,
                contentPadding = OptionContentPadding, bottomSpacing = OptionBottomSpacing,
                modifier = Modifier.scrollToSelection(scrollState, sel)
            ) {
                ModaFoxRadioButton(selected = sel)
                Column(Modifier.weight(1f).padding(start = 12.dp, end = 8.dp)) {
                    Text(stringResource(option.titleRes), color = colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Text(stringResource(option.descRes), color = colors.secondaryText, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
                }
                if (option.showDefault) DefaultChip(stringResource(R.string.default_label), colors.primary)
            }
        }
    }
}

@Composable
fun LanguageSelectorDialog(current: String, hideStatusBar: Boolean, hideSystemNavigation: Boolean, onSelect: (String) -> Unit, onDismiss: () -> Unit) {
    val colors = LocalModaFoxColors.current
    val scrollState = rememberScrollState()

    ModaFoxDialog(title = stringResource(R.string.pref_language_title), hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation, onDismiss = onDismiss, scrollState = scrollState) {
        val systemSelected = current == LocaleHelper.LANGUAGE_SYSTEM
        SelectableCard(
            selected = systemSelected, onClick = { onSelect(LocaleHelper.LANGUAGE_SYSTEM) },
            cardBackground = colors.surfaceVariant, primary = colors.primary,
            contentPadding = OptionContentPadding, bottomSpacing = OptionBottomSpacing,
            modifier = Modifier.scrollToSelection(scrollState, systemSelected)
        ) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(stringResource(R.string.language_system), color = colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Text(stringResource(R.string.language_system_desc), color = colors.secondaryText, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
            }
            CheckSlot(systemSelected, colors.primary)
        }
        languageOptions.forEach { option ->
            val selected = current == option.tag
            SelectableCard(
                selected = selected, onClick = { onSelect(option.tag) },
                cardBackground = colors.surfaceVariant, primary = colors.primary,
                contentPadding = OptionContentPadding, bottomSpacing = OptionBottomSpacing,
                modifier = Modifier.scrollToSelection(scrollState, selected)
            ) {
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(stringResource(option.nameRes), color = colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    if (option.tag == LocaleHelper.BASE_LANGUAGE_TAG) {
                        Text(
                            stringResource(R.string.language_base_desc),
                            color = colors.secondaryText, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                }
                CheckSlot(selected, colors.primary)
            }
        }
    }
}


@Composable
fun WebsiteAppearanceDialog(
    current: String,
    hideStatusBar: Boolean,
    hideSystemNavigation: Boolean,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    val scrollState = rememberScrollState()
    ModaFoxDialog(
        title = stringResource(R.string.pref_website_appearance_title),
        hideStatusBar = hideStatusBar,
        hideSystemNavigation = hideSystemNavigation,
        onDismiss = onDismiss,
        scrollState = scrollState
    ) {
        Text(
            stringResource(R.string.website_appearance_description),
            color = colors.secondaryText,
            fontSize = 13.sp,
            modifier = Modifier.padding(bottom = 12.dp)
        )
        listOf(
            "light" to R.string.website_appearance_light,
            "dark" to R.string.website_appearance_dark,
            "browser" to R.string.website_appearance_browser
        ).forEach { (key, label) ->
            SelectableCard(
                selected = current == key,
                onClick = { onSelect(key) },
                cardBackground = colors.surfaceVariant,
                primary = colors.primary,
                contentPadding = OptionContentPadding,
                bottomSpacing = OptionBottomSpacing
            ) {
                Column(Modifier.weight(1f).padding(start = 4.dp)) {
                    Text(stringResource(label), color = colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                }
                CheckSlot(current == key, colors.primary)
            }
        }
    }
}
