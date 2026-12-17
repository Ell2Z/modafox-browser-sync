package org.modafox.browser.settings.browser

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

class BrowserSettingsUiState(
    initialDefaultBrowserSummary: String,
    initialLanguage: String,
    initialJavascriptEnabled: Boolean,
    initialHideStatusBar: Boolean,
    initialHideSystemNavigation: Boolean,
    initialBackgroundPlayback: Boolean,
    initialVideoPlayerEnabled: Boolean,
    initialMediaCaptureEnabled: Boolean,
    initialAboutConfigEnabled: Boolean,
    initialWebInspectorEnabled: Boolean,
    initialRemoteDebuggingEnabled: Boolean
) {
    var defaultBrowserSummary by mutableStateOf(initialDefaultBrowserSummary)
    var language by mutableStateOf(initialLanguage)
    var javascriptEnabled by mutableStateOf(initialJavascriptEnabled)
    var hideStatusBar by mutableStateOf(initialHideStatusBar)
    var hideSystemNavigation by mutableStateOf(initialHideSystemNavigation)
    var backgroundPlayback by mutableStateOf(initialBackgroundPlayback)
    var videoPlayerEnabled by mutableStateOf(initialVideoPlayerEnabled)
    var mediaCaptureEnabled by mutableStateOf(initialMediaCaptureEnabled)
    var aboutConfigEnabled by mutableStateOf(initialAboutConfigEnabled)
    var webInspectorEnabled by mutableStateOf(initialWebInspectorEnabled)
    var remoteDebuggingEnabled by mutableStateOf(initialRemoteDebuggingEnabled)
    var languageDialogOpen by mutableStateOf(false)
}
