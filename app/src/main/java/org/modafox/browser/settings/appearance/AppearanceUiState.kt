package org.modafox.browser.settings.appearance

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class AppearanceDialog {
    THEME, ACCENT, SURFACE_INTENSITY, WEBSITE_APPEARANCE, ADDRESS_BAR_POSITION, SCROLL_HIDE_MODE
}

class AppearanceUiState(
    initialTheme: String,
    initialAccent: String,
    initialIntensity: String,
    initialWebsiteAppearance: String,
    initialScrollHideMode: String,
    initialAddressBarPosition: String,
    initialHideStatusBar: Boolean,
    initialHideSystemNavigation: Boolean,
    initialShowHomeButton: Boolean
) {
    var theme by mutableStateOf(initialTheme)
    var accent by mutableStateOf(initialAccent)
    var intensity by mutableStateOf(initialIntensity)
    var websiteAppearance by mutableStateOf(initialWebsiteAppearance)

    var scrollHideMode by mutableStateOf(initialScrollHideMode)
    var addressBarPosition by mutableStateOf(initialAddressBarPosition)
    var hideStatusBar by mutableStateOf(initialHideStatusBar)
    var hideSystemNavigation by mutableStateOf(initialHideSystemNavigation)
    var showHomeButton by mutableStateOf(initialShowHomeButton)

    var openDialog by mutableStateOf<AppearanceDialog?>(null)
}
