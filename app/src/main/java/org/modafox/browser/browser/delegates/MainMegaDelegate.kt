package org.modafox.browser.browser.delegates

import android.content.Intent
import android.net.Uri
import androidx.preference.PreferenceManager
import org.modafox.browser.R
import org.modafox.browser.browser.MainActivity
import org.modafox.browser.browser.webview.ModaFoxWebView
import org.modafox.browser.downloads.ModaFoxDownloadManager
import org.modafox.browser.downloads.DEFAULT_SPEED_LIMIT_UNIT
import org.modafox.browser.downloads.DownloadAutoTuner
import org.modafox.browser.downloads.DownloadCategories
import org.modafox.browser.downloads.DownloadFileHelper
import org.modafox.browser.downloads.DownloadsActivity
import org.modafox.browser.downloads.MegaDownloadEntry
import org.modafox.browser.downloads.mega.MegaDownloadDialog
import org.modafox.browser.downloads.mega.MegaFileInfo
import org.modafox.browser.downloads.mega.MegaFolderSubmission
import org.modafox.browser.downloads.mega.MegaLink
import org.modafox.browser.downloads.mega.MegaSource
import org.modafox.browser.downloads.resolveSpeedLimitBytesPerSec
import org.modafox.browser.settings.downloads.DownloadSettingsKeys
import org.modafox.browser.ui.showModaFoxSnackbar
import org.modafox.browser.ui.theme.ModaFoxComposeTheme
import org.modafox.browser.browser.MegaOffer

internal fun MainActivity.maybeOfferMegaDownload(webView: ModaFoxWebView, url: String) {
    val tabId = tabManager.tabs.firstOrNull { it.webView === webView }?.id ?: return
    val link = MegaLink.parse(url)
    val prefs = PreferenceManager.getDefaultSharedPreferences(this)
    if (link == null ||
        !prefs.getBoolean(DownloadSettingsKeys.PREF_DETECT_MEGA_LINKS, DownloadSettingsKeys.DEFAULT_DETECT_MEGA_LINKS)
    ) {
        uiState.megaOffers.remove(tabId)
        return
    }
    val offer = MegaOffer(link, webView.settings.userAgentString)
    if (uiState.megaOffers[tabId] != offer) uiState.megaOffers[tabId] = offer
}

internal fun MainActivity.openMegaOffer(offer: MegaOffer) {
    if (overlayContent != null) return
    showMegaDownload(offer.link, offer.userAgent, allowQuick = false)
}

internal fun MainActivity.showMegaDownload(link: MegaLink, userAgent: String, allowQuick: Boolean = true) {
    val prefs = PreferenceManager.getDefaultSharedPreferences(this)
    val theme = prefs.getString("app_theme", "system") ?: "system"
    val hideStatusBar = prefs.getBoolean("hide_status_bar", false)
    val hideSystemNavigation = prefs.getBoolean("hide_system_navigation", false)
    val locationMode = prefs.getString(DownloadSettingsKeys.PREF_DOWNLOAD_LOCATION_MODE, DownloadSettingsKeys.MODE_DEFAULT) ?: DownloadSettingsKeys.MODE_DEFAULT
    val customUri = prefs.getString(DownloadSettingsKeys.PREF_DOWNLOAD_CUSTOM_URI, null)?.let { Uri.parse(it) }
    val unmeteredOnly = prefs.getBoolean(DownloadSettingsKeys.PREF_UNMETERED_ONLY, DownloadSettingsKeys.DEFAULT_UNMETERED_ONLY)

    overlayContent = {
        ModaFoxComposeTheme(theme = theme) {
            MegaDownloadDialog(
                hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
                link = link,
                userAgent = userAgent,
                initialLocationMode = locationMode,
                initialCustomUri = customUri,
                initialUnmeteredOnly = unmeteredOnly,
                onLaunchFolderPicker = { onPicked ->
                    downloadDialogFolderPickerCallback = { uri ->
                        contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        )
                        onPicked(uri)
                    }
                    launchDownloadDialogFolderPicker()
                },
                onFileResolved = { info ->
                    if (link is MegaLink.File) showMegaFileDialog(link, info, userAgent, allowQuick)
                },
                onDownloadFolder = { submission ->
                    overlayContent = null
                    startMegaFolderDownload(submission, userAgent)
                },
                onDismiss = { overlayContent = null }
            )
        }
    }
}

private fun MainActivity.showMegaFileDialog(link: MegaLink.File, info: MegaFileInfo, userAgent: String, allowQuick: Boolean) {
    val prefs = PreferenceManager.getDefaultSharedPreferences(this)
    mountDownloadRequestDialog(
        allowQuick = allowQuick,
        url = link.url,
        onCopyLink = { copyDownloadRequestLink(link.url) },
        initialFilename = info.name,
        contentLengthBytes = info.size,
        checkStorage = true,
        showOptions = true,
        initialLocationMode = prefs.getString(DownloadSettingsKeys.PREF_DOWNLOAD_LOCATION_MODE, DownloadSettingsKeys.MODE_DEFAULT) ?: DownloadSettingsKeys.MODE_DEFAULT,
        initialCustomUri = prefs.getString(DownloadSettingsKeys.PREF_DOWNLOAD_CUSTOM_URI, null)?.let { Uri.parse(it) },
        initialRetryEnabled = prefs.getBoolean(DownloadSettingsKeys.PREF_RETRY_ENABLED, DownloadSettingsKeys.DEFAULT_RETRY_ENABLED),
        initialUnmeteredOnly = prefs.getBoolean(DownloadSettingsKeys.PREF_UNMETERED_ONLY, DownloadSettingsKeys.DEFAULT_UNMETERED_ONLY),
        initialSpeedLimitAmount = prefs.getInt(DownloadSettingsKeys.PREF_SPEED_LIMIT_AMOUNT, DownloadSettingsKeys.DEFAULT_SPEED_LIMIT_AMOUNT),
        initialSpeedLimitUnit = prefs.getString(DownloadSettingsKeys.PREF_SPEED_LIMIT_UNIT, DEFAULT_SPEED_LIMIT_UNIT) ?: DEFAULT_SPEED_LIMIT_UNIT,
        onSubmit = { submission, dismiss, _ ->
            dismiss()
            ModaFoxDownloadManager.enqueueMega(
                this,
                listOf(MegaDownloadEntry(MegaSource(link.url, link.handle, link.key), submission.filename, info.size, info.downloadUrl)),
                userAgent,
                submission.retryEnabled, submission.unmeteredOnly, DownloadAutoTuner.AUTO, DownloadAutoTuner.AUTO,
                submission.speedLimitBytesPerSec, submission.locationMode, submission.customLocationUri,
                submission.scheduledStartAtMillis, submission.categorizeEnabled,
                startPaused = submission.startPaused
            )
            if (submission.startPaused) showDownloadAddedSnackbar(submission.filename)
            else showDownloadStartedSnackbar(submission.filename, submission.locationMode, submission.customLocationUri)
        }
    )
}

private fun MainActivity.startMegaFolderDownload(submission: MegaFolderSubmission, userAgent: String) {
    if (submission.entries.isEmpty()) {
        if (submission.skipped > 0) showModaFoxSnackbar(message = getString(R.string.mega_all_skipped))
        return
    }
    val prefs = PreferenceManager.getDefaultSharedPreferences(this)
    ModaFoxDownloadManager.enqueueMega(
        this, submission.entries, userAgent,
        retryEnabled = prefs.getBoolean(DownloadSettingsKeys.PREF_RETRY_ENABLED, DownloadSettingsKeys.DEFAULT_RETRY_ENABLED),
        unmeteredOnly = submission.unmeteredOnly,
        splitParts = DownloadAutoTuner.AUTO,
        multithreadingParts = DownloadAutoTuner.AUTO,
        speedLimitBytesPerSec = resolveSpeedLimitBytesPerSec(
            this,
            prefs.getInt(DownloadSettingsKeys.PREF_SPEED_LIMIT_AMOUNT, DownloadSettingsKeys.DEFAULT_SPEED_LIMIT_AMOUNT),
            prefs.getString(DownloadSettingsKeys.PREF_SPEED_LIMIT_UNIT, DEFAULT_SPEED_LIMIT_UNIT) ?: DEFAULT_SPEED_LIMIT_UNIT
        ),
        locationMode = submission.locationMode,
        customLocationUri = submission.customLocationUri,
        categorizeEnabled = DownloadCategories.isEnabled(this),
        startPaused = submission.startPaused
    )
    if (DownloadFileHelper.isCustomLocationAccessible(this, submission.locationMode, submission.customLocationUri)) {
        val count = submission.entries.size
        showModaFoxSnackbar(
            message = resources.getQuantityString(
                if (submission.startPaused) R.plurals.mega_folder_added_paused else R.plurals.mega_folder_started, count, count
            ),
            actionLabel = getString(R.string.download_started_view_action),
            onAction = { DownloadsActivity.open(this) }
        )
    }
}
