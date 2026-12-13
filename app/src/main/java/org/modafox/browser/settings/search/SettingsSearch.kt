package org.modafox.browser.settings.search

import android.content.Context
import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ManageSearch
import androidx.compose.material.icons.automirrored.filled.AddToHomeScreen
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Accessibility
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Tab
import androidx.compose.material.icons.filled.Workspaces
import androidx.compose.material.icons.filled.BatterySaver
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material.icons.filled.ColorLens
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Brightness6
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.RoundedCorner
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.Opacity
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.filled.Title
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Cookie
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.GppGood
import androidx.compose.material.icons.filled.PhonelinkLock
import androidx.compose.material.icons.filled.ContentPasteOff
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.FilterBAndW
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.FindInPage
import androidx.compose.material.icons.filled.LinearScale
import androidx.compose.material.icons.filled.VerticalAlignTop
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadForOffline
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.FileCopy
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.HideImage
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.HourglassBottom
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardDoubleArrowDown
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.ManageAccounts
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Numbers
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Password
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Reorder
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Splitscreen
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Update
import androidx.compose.material.icons.filled.VerticalAlignCenter
import androidx.compose.material.icons.filled.VideoSettings
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.ViewCompact
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WebAsset
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.modafox.browser.BuildConfig
import org.modafox.browser.R
import org.modafox.browser.browser.webview.ModaFoxAutofill
import org.modafox.browser.settings.DEST_ABOUT
import org.modafox.browser.settings.DEST_ACCESSIBILITY
import org.modafox.browser.settings.DEST_BROWSER
import org.modafox.browser.settings.DEST_DOWNLOADS
import org.modafox.browser.settings.DEST_DOWNLOAD_ENGINE
import org.modafox.browser.settings.DEST_EXTENSIONS
import org.modafox.browser.settings.DEST_FIND_IN_PAGE
import org.modafox.browser.settings.DEST_HOMEPAGE
import org.modafox.browser.settings.DEST_SEARCH
import org.modafox.browser.settings.DEST_SUGGESTIONS
import org.modafox.browser.settings.DEST_TABS_NAV
import org.modafox.browser.settings.DEST_APPEARANCE
import org.modafox.browser.settings.DEST_PRIVACY
import org.modafox.browser.settings.DEST_SITE_SETTINGS
import org.modafox.browser.settings.DEST_TRANSLATIONS
import org.modafox.browser.settings.DEST_UPDATES
import org.modafox.browser.ui.listscreen.ModaFoxSearchField
import org.modafox.browser.ui.rememberMaxContentWidth
import org.modafox.browser.ui.theme.LocalModaFoxColors
import java.text.Normalizer

class SettingsSearchEntry internal constructor(
    val destination: String,
    @StringRes val title: Int,
    @StringRes val summary: Int?,
    @StringRes val section: Int?,
    @StringRes val category: Int,
    val icon: ImageVector,
    val extras: List<Int>,
    val highlight: Boolean
)

class SettingsSearchResult internal constructor(
    val destination: String,
    val highlightTitle: String?
)

private class ResolvedEntry(
    val entry: SettingsSearchEntry,
    val title: String,
    val summary: String?,
    val category: String,
    val normalizedTitle: String,
    val normalizedRest: String
)

private class PageScope(
    private val out: MutableList<SettingsSearchEntry>,
    private val destination: String,
    private val category: Int,
    private val icon: ImageVector
) {
    fun item(
        @StringRes title: Int,
        @StringRes summary: Int? = null,
        @StringRes section: Int? = null,
        extras: List<Int> = emptyList(),
        icon: ImageVector = this.icon
    ) {
        out.add(SettingsSearchEntry(destination, title, summary, section, category, icon, extras, true))
    }
}

private fun MutableList<SettingsSearchEntry>.page(
    destination: String,
    @StringRes category: Int,
    icon: ImageVector,
    block: PageScope.() -> Unit
) {
    PageScope(this, destination, category, icon).block()
}

private fun MutableList<SettingsSearchEntry>.category(
    destination: String,
    @StringRes title: Int,
    @StringRes summary: Int?,
    icon: ImageVector
) {
    add(SettingsSearchEntry(destination, title, summary, null, title, icon, emptyList(), false))
}

private val AccentNames = listOf(
        R.string.accent_default,
        R.string.accent_material_you,
        R.string.accent_blue,
        R.string.accent_indigo,
        R.string.accent_purple,
        R.string.accent_pink,
        R.string.accent_crimson,
        R.string.accent_orange,
        R.string.accent_amber,
        R.string.accent_emerald,
        R.string.accent_teal,
        R.string.accent_slate
)

internal fun buildSettingsSearchEntries(context: Context): List<SettingsSearchEntry> = buildList {
    category(DEST_BROWSER, R.string.settings_general_title, R.string.settings_general_summary, Icons.Filled.Tune)
    category(DEST_SEARCH, R.string.pref_category_search, R.string.settings_search_summary, Icons.Filled.Search)
    category(DEST_TABS_NAV, R.string.settings_tabs_nav_title, R.string.settings_tabs_nav_summary, Icons.Filled.Tab)
    category(DEST_APPEARANCE, R.string.pref_category_appearance, R.string.settings_appearance_summary, Icons.Filled.Palette)
    category(DEST_ACCESSIBILITY, R.string.accessibility_title, R.string.accessibility_summary, Icons.Filled.Accessibility)
    category(DEST_PRIVACY, R.string.privacy_settings, R.string.privacy_settings_summary, Icons.Filled.Lock)
    category(DEST_SITE_SETTINGS, R.string.site_settings, R.string.site_settings_summary, Icons.Filled.WebAsset)
    category(DEST_DOWNLOADS, R.string.download_settings_title, R.string.download_settings_summary, Icons.Filled.Download)
    category(DEST_DOWNLOAD_ENGINE, R.string.download_engine_title, R.string.download_engine_summary, Icons.Filled.Tune)
    category(DEST_EXTENSIONS, R.string.ext_title, R.string.ext_settings_summary, Icons.Filled.Extension)
    if (BuildConfig.IS_FOSS) {
        category(DEST_UPDATES, R.string.view_changelog_title, R.string.view_changelog_summary, Icons.Filled.Update)
    } else {
        category(DEST_UPDATES, R.string.pref_updates_title, R.string.pref_updates_summary, Icons.Filled.Update)
    }
    category(DEST_ABOUT, R.string.about, null, Icons.Filled.Info)

    page(DEST_APPEARANCE, R.string.pref_category_appearance, Icons.Filled.Palette) {
        item(
            R.string.pref_app_theme_title, R.string.pref_app_theme_summary, R.string.pref_category_appearance,
            listOf(R.string.theme_system, R.string.theme_light, R.string.theme_dark)
        )
        item(R.string.pref_accent_color_title, section = R.string.pref_category_appearance, extras = AccentNames, icon = Icons.Filled.Brush)
        item(
            R.string.pref_surface_intensity_title, section = R.string.pref_category_appearance,
            extras = listOf(
                R.string.surface_intensity_pure, R.string.surface_intensity_soft, R.string.surface_intensity_strong,
                R.string.surface_intensity_no_tint, R.string.surface_intensity_amoled_no_tint
            )
        )
        item(
            R.string.pref_nested_scroll_title, section = R.string.pref_category_address_bar,
            extras = listOf(R.string.nested_scroll_off, R.string.nested_scroll_search_bar)
        )
        item(
            R.string.pref_address_bar_position_title, section = R.string.pref_category_address_bar,
            extras = listOf(R.string.address_bar_position_top, R.string.address_bar_position_bottom)
        )
        item(R.string.pref_show_home_button_title, R.string.pref_show_home_button_summary, R.string.pref_category_address_bar, icon = Icons.Filled.Home)
        item(R.string.pref_strip_url_scheme_title, R.string.pref_strip_url_scheme_summary, R.string.pref_category_address_bar, icon = Icons.Filled.Link)
        item(
            R.string.menu_customization_title, R.string.menu_customization_settings_summary, R.string.menu,
            extras = listOf(
                R.string.menu_customization_show_nav_bar,
                R.string.menu_customization_nav_bar, R.string.menu_section_grid, R.string.menu_section_toggles,
                R.string.menu_section_hidden
            ),
            icon = Icons.Filled.Reorder
        )
        item(
            R.string.toolbar_customization_title, R.string.toolbar_customization_settings_summary, R.string.pref_category_address_bar,
            extras = listOf(
                R.string.toolbar_customization_top_section,
                R.string.toolbar_customization_tab_counter, R.string.profiles_toolbar_button
            ),
            icon = Icons.Filled.Reorder
        )
        item(R.string.hide_status_bar, R.string.hide_status_bar_summary, R.string.pref_category_fullscreen, icon = Icons.Filled.Fullscreen)
        item(R.string.hide_system_navigation, R.string.hide_system_navigation_summary, R.string.pref_category_fullscreen, icon = Icons.Filled.Fullscreen)
    }

    page(DEST_BROWSER, R.string.settings_general_title, Icons.Filled.Tune) {
        item(R.string.default_browser_title, section = R.string.misc_section_app, icon = Icons.Filled.Language)
        item(R.string.pref_language_title, section = R.string.misc_section_app, extras = listOf(R.string.language_system), icon = Icons.Filled.Translate)
        item(R.string.javascript_enabled, R.string.javascript_enabled_summary, R.string.pref_category_web_content, icon = Icons.Filled.DesktopWindows)
        item(R.string.background_playback_title, R.string.background_playback_summary, R.string.pref_category_web_content, icon = androidx.compose.material.icons.Icons.Filled.Headphones)
        item(R.string.video_player_title, R.string.video_player_summary, R.string.pref_category_web_content, icon = Icons.Filled.SmartDisplay)
        item(R.string.media_capture_settings_title, R.string.media_capture_settings_summary, R.string.pref_category_web_content, icon = Icons.Filled.DownloadForOffline)
        item(R.string.profiles_title, R.string.profiles_settings_summary, R.string.pref_category_tools, icon = androidx.compose.material.icons.Icons.Filled.AccountCircle)
        item(R.string.translation_settings_title, R.string.translation_settings_summary, R.string.pref_category_tools, icon = Icons.Filled.Translate)
        item(R.string.shortcut_manager_title, R.string.shortcut_manager_summary, R.string.pref_category_tools, icon = Icons.AutoMirrored.Filled.AddToHomeScreen)
        item(R.string.find_settings_title, R.string.find_settings_summary, R.string.pref_category_tools, icon = Icons.Filled.FindInPage)
        item(R.string.about_config_title, R.string.about_config_summary, R.string.settings_group_advanced, icon = Icons.Filled.Tune)
    }

    page(DEST_SEARCH, R.string.pref_category_search, Icons.Filled.Search) {
        item(
            R.string.search_engine, section = R.string.pref_category_search,
            extras = listOf(R.string.engine_brave, R.string.engine_google, R.string.engine_duckduckgo, R.string.engine_ecosia, R.string.engine_custom)
        )
        item(R.string.search_suggestions_toggle_title, section = R.string.pref_category_search, icon = Icons.AutoMirrored.Filled.ManageSearch)
        item(R.string.incognito_search_engine_title, section = R.string.pref_category_incognito, icon = Icons.Filled.Search)
        item(R.string.incognito_search_suggestions_toggle_title, section = R.string.pref_category_incognito, icon = Icons.AutoMirrored.Filled.ManageSearch)
        item(R.string.incognito_search_history_title, R.string.incognito_search_history_summary, R.string.pref_category_incognito, icon = org.modafox.browser.ui.IncognitoIcon)
    }

    page(DEST_TABS_NAV, R.string.settings_tabs_nav_title, Icons.Filled.Tab) {
        item(R.string.pref_tab_strip_title, R.string.pref_tab_strip_summary, R.string.pref_category_tabs, icon = Icons.Filled.Tab)
        item(
            R.string.pref_tab_strip_position_title, section = R.string.pref_category_tabs,
            extras = listOf(R.string.tab_bar_position_follow, R.string.address_bar_position_top, R.string.address_bar_position_bottom)
        )
        item(R.string.pref_tab_groups_title, R.string.pref_tab_groups_summary, R.string.pref_category_tabs, icon = Icons.Filled.Workspaces)
        item(
            R.string.pref_tab_group_bar_position_title, section = R.string.pref_category_tabs,
            extras = listOf(R.string.tab_bar_position_follow, R.string.address_bar_position_top, R.string.address_bar_position_bottom)
        )
        item(
            R.string.delete_inactive_tabs_title, section = R.string.pref_category_tabs,
            extras = listOf(
                R.string.delete_inactive_tabs_summary_never, R.string.delete_inactive_tabs_summary_1_day,
                R.string.delete_inactive_tabs_summary_1_week, R.string.delete_inactive_tabs_summary_1_month
            )
        )
        item(
            R.string.suspend_inactive_tabs_title, section = R.string.pref_category_tabs,
            extras = listOf(
                R.string.suspend_inactive_tabs_never, R.string.suspend_inactive_tabs_15_min,
                R.string.suspend_inactive_tabs_1_hour, R.string.suspend_inactive_tabs_6_hours,
                R.string.suspend_inactive_tabs_1_day
            )
        )
        item(
            R.string.back_close_tab_title, section = R.string.pref_category_navigation,
            extras = listOf(R.string.back_close_tab_opener, R.string.back_close_tab_any, R.string.back_close_tab_never)
        )
        item(
            R.string.exit_confirmation_title, section = R.string.pref_category_navigation,
            extras = listOf(R.string.exit_confirmation_off, R.string.exit_confirmation_toast, R.string.exit_confirmation_dialog)
        )
        item(R.string.remember_browsing_mode_title, R.string.remember_browsing_mode_summary, R.string.pref_category_navigation, icon = Icons.Filled.Restore)
        item(
            R.string.pref_popup_alert_style_title, section = R.string.pref_category_navigation,
            extras = listOf(R.string.popup_alert_style_dialog, R.string.popup_alert_style_snackbar)
        )
        item(R.string.pref_popup_extensions_first_title, R.string.pref_popup_extensions_first_summary, R.string.pref_category_navigation, icon = Icons.Filled.Extension)
    }

    page(DEST_HOMEPAGE, R.string.homepage_title, Icons.Filled.Home) {
        item(
            R.string.homepage_title, section = R.string.pref_category_homepage,
            extras = listOf(R.string.homepage_modafox, R.string.homepage_search_engine)
        )
        item(
            R.string.homepage_design_title, section = R.string.pref_category_homepage,
            extras = listOf(R.string.homepage_design_simple, R.string.homepage_design_extended)
        )
        item(R.string.homepage_show_favorites_title, R.string.homepage_show_favorites_summary, R.string.homepage_section_content, icon = Icons.Filled.Bookmark)
        item(R.string.homepage_show_recent_title, R.string.homepage_show_recent_summary, R.string.homepage_section_content, icon = Icons.Filled.History)
        item(R.string.homepage_columns_title, section = R.string.homepage_section_content, icon = androidx.compose.material.icons.Icons.Filled.GridView)
        item(R.string.homepage_scope_title, section = R.string.homepage_section_profile, icon = Icons.Filled.AccountCircle)
        item(R.string.homepage_separate_tiles_title, R.string.homepage_separate_tiles_summary, R.string.homepage_section_profile, icon = Icons.Filled.Bookmarks)
        item(R.string.homepage_profile_reset_title, R.string.homepage_profile_reset_summary, R.string.homepage_section_profile, icon = Icons.Filled.RestartAlt)
    }

    page(DEST_SUGGESTIONS, R.string.pref_category_suggestions, Icons.Filled.ViewAgenda) {
        item(R.string.suggestions_style_title, section = R.string.pref_category_suggestions, icon = Icons.Filled.ViewAgenda)
        item(R.string.suggestions_order_title, section = R.string.pref_category_suggestions, icon = Icons.AutoMirrored.Filled.Sort)
        item(R.string.suggestions_text_size_title, section = R.string.pref_category_suggestions, icon = Icons.Filled.FormatSize)
        item(R.string.suggestions_url_mode_title, section = R.string.pref_category_suggestions, icon = Icons.Filled.Link)
        item(R.string.suggestions_show_headers_title, R.string.suggestions_show_headers_summary, R.string.pref_category_suggestions, icon = Icons.Filled.Title)
        item(R.string.suggestions_show_fill_title, R.string.suggestions_show_fill_summary, R.string.pref_category_suggestions, icon = Icons.AutoMirrored.Filled.CallMade)
        item(R.string.suggestions_show_bookmarks_title, R.string.suggestions_show_bookmarks_summary, R.string.pref_category_suggestions, icon = Icons.Filled.Bookmark)
        item(R.string.suggestions_bookmark_limit_title, section = R.string.pref_category_suggestions, icon = Icons.Filled.FormatListNumbered)
        item(R.string.suggestions_show_history_title, R.string.suggestions_show_history_summary, R.string.pref_category_suggestions, icon = Icons.Filled.History)
        item(R.string.suggestions_history_limit_title, section = R.string.pref_category_suggestions, icon = Icons.Filled.FormatListNumbered)
        item(R.string.suggestions_show_tabs_title, R.string.suggestions_show_tabs_summary, R.string.pref_category_suggestions, icon = Icons.Filled.Tab)
        item(R.string.suggestions_show_favorites_title, R.string.suggestions_show_favorites_summary, R.string.pref_category_suggestions, icon = Icons.Filled.Star)
        item(R.string.suggestions_show_paste_title, R.string.suggestions_show_paste_summary, R.string.pref_category_suggestions, icon = Icons.Filled.ContentPaste)
        item(R.string.suggestions_show_engines_title, R.string.suggestions_show_engines_summary, R.string.pref_category_suggestions, icon = Icons.Filled.TravelExplore)
    }

    page(DEST_PRIVACY, R.string.privacy_settings, Icons.Filled.Lock) {
        item(R.string.custom_user_agent, R.string.custom_user_agent_summary, R.string.privacy_section_privacy, icon = Icons.Filled.Language)
        item(R.string.https_only, R.string.https_only_summary, R.string.privacy_section_privacy, icon = Icons.Filled.Lock)
        item(R.string.do_not_track_title, R.string.do_not_track_summary, R.string.privacy_section_privacy, icon = Icons.Filled.VisibilityOff)
        item(R.string.secure_dns_title, section = R.string.privacy_section_privacy, icon = Icons.Filled.Dns)
        item(R.string.secure_dns_provider_title, section = R.string.privacy_section_privacy, icon = Icons.Filled.Dns)
        item(R.string.strict_certificates_title, R.string.strict_certificates_summary, R.string.privacy_section_privacy, icon = Icons.Filled.VerifiedUser)
        item(R.string.website_isolation_title, R.string.website_isolation_summary, R.string.privacy_section_privacy, icon = Icons.Filled.Security)
        item(
            R.string.etp_title, section = R.string.privacy_section_tracking, icon = Icons.Filled.Shield,
            extras = listOf(R.string.etp_level_standard, R.string.etp_level_strict)
        )
        item(
            R.string.cookie_policy_title, section = R.string.privacy_section_tracking, icon = Icons.Filled.Cookie,
            extras = listOf(R.string.cookie_policy_allow_all, R.string.cookie_policy_isolate, R.string.block_third_party_cookies)
        )
        item(R.string.strip_tracking_params_title, R.string.strip_tracking_params_summary, R.string.privacy_section_tracking, icon = Icons.Filled.LinkOff)
        item(R.string.fingerprinting_protection_title, R.string.fingerprinting_protection_summary, R.string.privacy_section_tracking, icon = Icons.Filled.Fingerprint)
        item(R.string.global_privacy_control_title, R.string.global_privacy_control_summary, R.string.privacy_section_tracking, icon = Icons.Filled.GppGood)
        item(R.string.webrtc_protection_title, R.string.webrtc_protection_summary, R.string.privacy_section_tracking, icon = Icons.Filled.Videocam)
        item(R.string.app_lock_title, R.string.app_lock_summary, R.string.privacy_section_device, icon = Icons.Filled.PhonelinkLock)
        item(R.string.screenshot_blocking_title, R.string.screenshot_blocking_summary, R.string.privacy_section_device, icon = Icons.Filled.HideImage)
        item(R.string.incognito_keyboard_title, R.string.incognito_keyboard_summary, R.string.privacy_section_device, icon = Icons.Filled.Keyboard)
        item(R.string.clipboard_clear_title, section = R.string.privacy_section_device, icon = Icons.Filled.ContentPasteOff)
        item(R.string.clear_on_exit_title, R.string.clear_on_exit_summary, R.string.privacy_section_device, icon = Icons.Filled.DeleteSweep)
        if (ModaFoxAutofill.isSupported(context)) {
            item(R.string.autofill_title, R.string.autofill_summary, R.string.privacy_section_autofill, icon = Icons.Filled.Password)
            item(R.string.autofill_service_title, section = R.string.privacy_section_autofill, icon = Icons.Filled.ManageAccounts)
        }
        item(R.string.history_title, R.string.history_summary, R.string.privacy_section_history, icon = Icons.Filled.History)
        item(R.string.delete_data_title, R.string.delete_data_settings_summary, R.string.privacy_section_history, icon = Icons.Filled.DeleteSweep)
    }

    page(DEST_SITE_SETTINGS, R.string.site_settings, Icons.Filled.WebAsset) {
        item(R.string.site_settings_camera, section = R.string.site_section_permissions, icon = Icons.Filled.Videocam)
        item(R.string.site_settings_mic, section = R.string.site_section_permissions, icon = Icons.Filled.Mic)
        item(R.string.site_settings_location, section = R.string.site_section_permissions, icon = Icons.Filled.LocationOn)
        item(R.string.site_settings_notifications, section = R.string.site_section_permissions, icon = Icons.Filled.Notifications)
        item(R.string.site_settings_clipboard, section = R.string.site_section_permissions, icon = Icons.Filled.ContentPaste)
        item(R.string.site_settings_open_in_app, section = R.string.site_section_open_in_app, icon = Icons.AutoMirrored.Filled.OpenInNew)
        item(R.string.site_settings_desktop_mode, section = R.string.site_section_desktop_mode, icon = Icons.Filled.DesktopWindows)
    }

    page(DEST_ACCESSIBILITY, R.string.accessibility_title, Icons.Filled.Accessibility) {
        item(R.string.accessibility_auto_font_size_title, R.string.accessibility_auto_font_size_summary, R.string.accessibility_section_text, icon = Icons.Filled.TextFields)
        item(R.string.accessibility_font_size_title, R.string.accessibility_font_size_summary, R.string.accessibility_section_text, icon = Icons.Filled.FormatSize)
        item(R.string.accessibility_force_zoom_title, R.string.accessibility_force_zoom_summary, R.string.accessibility_section_zoom, icon = Icons.Filled.ZoomIn)
        item(R.string.accessibility_color_filter_title, R.string.accessibility_color_filter_summary, R.string.accessibility_section_colors, icon = Icons.Filled.FilterBAndW)
    }

    page(DEST_DOWNLOADS, R.string.download_settings_title, Icons.Filled.Download) {
        item(
            R.string.download_location_label, R.string.download_saved_locations_summary, R.string.download_section_location,
            extras = listOf(R.string.download_saved_locations_title, R.string.download_location_option_default),
            icon = Icons.Filled.Folder
        )
        item(R.string.download_categorize_title, R.string.download_categorize_summary, R.string.download_section_location, icon = Icons.Filled.Category)
        item(R.string.download_quick_download_title, R.string.download_quick_download_summary, R.string.download_section_general, icon = Icons.Filled.FlashOn)
        item(R.string.download_quick_download_images_title, R.string.download_quick_download_images_summary, R.string.download_section_general, icon = Icons.Filled.Image)
        item(R.string.download_push_notifications_title, R.string.download_push_notifications_summary, R.string.download_section_general, icon = Icons.Filled.Notifications)
        item(R.string.download_manager_title, section = R.string.download_section_general, icon = Icons.Filled.Apps)
        item(R.string.download_history_normal_title, R.string.download_history_normal_summary, R.string.download_section_history, icon = Icons.Filled.History)
        item(R.string.download_history_incognito_title, R.string.download_history_incognito_summary, R.string.download_section_history, icon = org.modafox.browser.ui.IncognitoIcon)
    }

    page(DEST_DOWNLOAD_ENGINE, R.string.download_engine_title, Icons.Filled.Tune) {
        item(R.string.download_unmetered_only_title, R.string.download_unmetered_only_summary, R.string.download_section_network, icon = Icons.Filled.Wifi)
        item(R.string.download_schedule_enabled_title, section = R.string.download_section_scheduling, icon = Icons.Filled.DateRange)
        item(R.string.download_schedule_start_title, section = R.string.download_section_scheduling, icon = Icons.Filled.HourglassEmpty)
        item(R.string.download_schedule_end_title, section = R.string.download_section_scheduling, icon = Icons.Filled.HourglassEmpty)
        item(R.string.download_concurrent_title, R.string.download_concurrent_desc, R.string.download_section_concurrent, icon = Icons.Filled.HourglassBottom)
        item(R.string.download_split_parts_title, R.string.download_split_parts_desc, R.string.download_section_concurrent, icon = Icons.Filled.Splitscreen)
        item(R.string.download_multithreading_title, R.string.download_multithreading_desc, R.string.download_section_concurrent, icon = Icons.Filled.KeyboardDoubleArrowDown)
        item(R.string.download_concurrent_segments_title, R.string.download_concurrent_segments_desc, R.string.download_section_concurrent, icon = Icons.Filled.VideoSettings)
        item(R.string.download_speed_limit_title, section = R.string.download_section_speed_limit, icon = Icons.Filled.Speed)
        item(R.string.download_retry_enabled_title, R.string.download_retry_enabled_summary, R.string.download_section_retry, icon = Icons.Filled.RestartAlt)
        item(R.string.download_retry_unrecoverable_title, R.string.download_retry_unrecoverable_summary, R.string.download_section_retry, icon = Icons.Filled.Storage)
        item(R.string.download_retry_count_title, section = R.string.download_section_retry, icon = Icons.Filled.Numbers)
        item(R.string.download_retry_interval_title, section = R.string.download_section_retry, icon = Icons.Filled.HourglassEmpty)
        item(R.string.download_duplicate_handling_title, section = R.string.download_section_general, icon = Icons.Filled.FileCopy)
        item(R.string.download_dialog_ui_title, section = R.string.download_section_general, icon = Icons.Filled.ViewCompact)
        item(R.string.download_detect_mega_title, R.string.download_detect_mega_summary, R.string.download_section_general, icon = Icons.Filled.CloudDownload)
        item(R.string.download_keep_screen_on_title, R.string.download_keep_screen_on_summary, R.string.download_section_general, icon = Icons.Filled.Visibility)
        item(R.string.measurement_system_title, section = R.string.download_section_general, icon = Icons.Filled.FormatSize)
        item(R.string.download_ignore_battery_opt_title, R.string.download_ignore_battery_opt_summary, R.string.download_section_permissions, icon = Icons.Filled.BatterySaver)
        if (!BuildConfig.IS_FOSS && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            item(R.string.download_grant_all_files_access_title, R.string.download_grant_all_files_access_summary, R.string.download_section_permissions, icon = Icons.Filled.Folder)
        }
    }

    if (!BuildConfig.IS_FOSS) {
        page(DEST_UPDATES, R.string.pref_updates_title, Icons.Filled.Update) {
            item(R.string.check_update_on_launch_title, R.string.check_update_on_launch_summary, R.string.update_section_updates, icon = Icons.Filled.Refresh)
            item(R.string.skip_update_on_metered_title, R.string.skip_update_on_metered_summary, R.string.update_section_updates, icon = Icons.Filled.Wifi)
            item(R.string.check_for_updates_title, R.string.check_for_updates_summary, R.string.update_section_updates, icon = Icons.Filled.Update)
            item(R.string.view_changelog_title, R.string.view_changelog_summary, R.string.update_section_updates, icon = Icons.Filled.History)
        }
    }

    page(DEST_TRANSLATIONS, R.string.translation_settings_title, Icons.Filled.Translate) {
        item(R.string.translation_offer_title, R.string.translation_offer_summary, R.string.translation_section_general)
        item(R.string.translation_button_title, R.string.translation_button_summary, R.string.translation_section_general)
        item(R.string.translation_target_language_title, section = R.string.translation_section_automatic, icon = Icons.Filled.Translate)
        item(R.string.translation_auto_translate_title, section = R.string.translation_section_automatic, icon = Icons.Filled.Translate)
        item(R.string.translation_language_preferences_title, R.string.translation_language_preferences_summary, R.string.translation_section_automatic)
        item(R.string.translation_never_sites_title, section = R.string.translation_section_automatic, icon = Icons.Filled.Block)
        item(R.string.translation_clear_cache_title, R.string.translation_clear_cache_summary, R.string.translation_section_languages, icon = Icons.Filled.Delete)
        item(R.string.translation_delete_all_title, R.string.translation_delete_all_summary, R.string.translation_section_languages, icon = Icons.Filled.Delete)
    }

    page(DEST_FIND_IN_PAGE, R.string.find_settings_title, Icons.Filled.FindInPage) {
        item(R.string.find_bar_top_title, R.string.find_bar_top_summary, R.string.find_section_bar, icon = Icons.Filled.VerticalAlignTop)
        item(R.string.find_dim_page_title, R.string.find_dim_page_summary, R.string.find_section_bar, icon = Icons.Filled.Contrast)
        item(R.string.find_scroll_markers_title, R.string.find_scroll_markers_summary, R.string.find_section_bar, icon = Icons.Filled.LinearScale)
        item(R.string.find_remember_options_title, R.string.find_remember_options_summary, R.string.find_section_search, icon = Icons.Filled.Restore)
        item(R.string.find_address_bar_title, R.string.find_address_bar_summary, R.string.find_section_search, icon = Icons.Filled.Search)
        item(R.string.find_save_recent_title, R.string.find_save_recent_summary, R.string.find_section_history, icon = Icons.Filled.History)
        item(R.string.find_clear_recent_title, R.string.find_clear_recent_summary, R.string.find_section_history, icon = Icons.Filled.DeleteSweep)
    }

    page(DEST_ABOUT, R.string.about, Icons.Filled.Info) {
        item(R.string.about_section_version)
        item(R.string.about_section_repository, section = R.string.about_section_project)
        item(R.string.about_report_issue_title, R.string.about_report_issue_summary, section = R.string.about_section_project)
        item(R.string.about_section_license, section = R.string.about_section_legal)
        item(R.string.document_viewer_privacy_policy_title, section = R.string.about_section_legal)
        item(R.string.document_viewer_terms_title, section = R.string.about_section_legal)
    }
}

private val CombiningMarks = Regex("\\p{Mn}+")

private fun normalizeForSearch(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFD).replace(CombiningMarks, "").lowercase()

private fun resolveEntries(context: Context): List<ResolvedEntry> =
    buildSettingsSearchEntries(context).map { entry ->
        val title = context.getString(entry.title)
        val summary = entry.summary?.let { context.getString(it) }
        val category = context.getString(entry.category)
        val rest = buildString {
            append(category)
            entry.section?.let { append(' ').append(context.getString(it)) }
            summary?.let { append(' ').append(it) }
            entry.extras.forEach { append(' ').append(context.getString(it)) }
        }
        ResolvedEntry(entry, title, summary, category, normalizeForSearch(title), normalizeForSearch(rest))
    }

private fun searchEntries(entries: List<ResolvedEntry>, query: String): List<ResolvedEntry> {
    val tokens = normalizeForSearch(query).split(' ', '\t').filter { it.isNotEmpty() }
    if (tokens.isEmpty()) return emptyList()
    return entries
        .mapNotNull { resolved ->
            var total = 0
            for (token in tokens) {
                val inTitle = resolved.normalizedTitle.indexOf(token)
                val score = when {
                    inTitle == 0 || (inTitle > 0 && resolved.normalizedTitle[inTitle - 1] == ' ') -> 4
                    inTitle > 0 -> 3
                    resolved.normalizedRest.contains(token) -> 1
                    else -> return@mapNotNull null
                }
                total += score
            }
            resolved to total
        }
        .sortedByDescending { it.second }
        .map { it.first }
}

@Composable
fun SettingsSearchToolbar(
    query: String,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    Surface(color = colors.background, modifier = Modifier.statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back), tint = colors.onSurface)
            }
            ModaFoxSearchField(
                query = query,
                onQueryChange = onQueryChange,
                hint = stringResource(R.string.settings_search_hint),
                onClose = onClose,
                autoFocus = query.isEmpty()
            )
        }
    }
}

@Composable
fun SettingsSearchResults(query: String, onResultClick: (SettingsSearchResult) -> Unit) {
    val colors = LocalModaFoxColors.current
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val entries = remember(context, configuration) { resolveEntries(context) }
    val results = remember(entries, query) { searchEntries(entries, query) }
    val maxContentWidth = rememberMaxContentWidth(context)

    Surface(color = colors.background, modifier = Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            when {
                query.isBlank() -> SearchMessage(stringResource(R.string.settings_search_prompt), showIcon = true)
                results.isEmpty() -> SearchMessage(stringResource(R.string.settings_search_no_results, query.trim()), showIcon = true)
                else -> LazyColumn(
                    modifier = Modifier
                        .then(if (maxContentWidth != null) Modifier.widthIn(max = maxContentWidth) else Modifier.fillMaxWidth())
                        .fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(results) { resolved ->
                        SearchResultCard(resolved) {
                            keyboardController?.hide()
                            onResultClick(
                                SettingsSearchResult(
                                    destination = resolved.entry.destination,
                                    highlightTitle = if (resolved.entry.highlight) resolved.title else null
                                )
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchMessage(text: String, showIcon: Boolean) {
    val colors = LocalModaFoxColors.current
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (showIcon) {
                Icon(Icons.Filled.Search, contentDescription = null, tint = colors.secondaryText, modifier = Modifier.size(48.dp))
            }
            Text(
                text,
                color = colors.secondaryText,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.padding(top = 12.dp)
            )
        }
    }
}

@Composable
private fun SearchResultCard(resolved: ResolvedEntry, onClick: () -> Unit) {
    val colors = LocalModaFoxColors.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = colors.cardBackground)
    ) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(resolved.entry.icon, contentDescription = null, tint = colors.iconTint, modifier = Modifier.size(22.dp))
            Column(Modifier.weight(1f).padding(start = 16.dp)) {
                Text(resolved.title, color = colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                resolved.summary?.let {
                    Text(
                        it,
                        color = colors.secondaryText,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
                if (resolved.entry.highlight) {
                    Text(
                        resolved.category,
                        color = colors.primary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
            }
        }
    }
}
