package org.modafox.browser.browser.delegates

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import androidx.preference.PreferenceManager
import org.modafox.browser.R
import org.modafox.browser.browser.MainActivity
import org.modafox.browser.downloads.ModaFoxDownloadManager
import org.modafox.browser.downloads.DownloadFileHelper
import org.modafox.browser.settings.downloads.DownloadSettingsKeys
import org.modafox.browser.setup.SetupActivity
import org.modafox.browser.ui.showModaFoxSnackbar
import java.io.File

private fun MainActivity.maybeRequestDownloadNotificationPermission() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val prefs = PreferenceManager.getDefaultSharedPreferences(this)
    if (prefs.getBoolean(SetupActivity.PREF_NOTIFICATIONS_ASKED, false)) return
    if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
        prefs.edit().putBoolean(SetupActivity.PREF_NOTIFICATIONS_ASKED, true).apply()
        return
    }
    prefs.edit().putBoolean(SetupActivity.PREF_NOTIFICATIONS_ASKED, true).apply()
    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
}

internal fun MainActivity.initiateDownload(
    url: String,
    filename: String,
    userAgent: String,
    referer: String,
    cookies: String,
    retryEnabled: Boolean,
    unmeteredOnly: Boolean,
    splitParts: Int,
    multithreadingParts: Int,
    speedLimitBytesPerSec: Long,
    locationMode: String,
    customLocationUri: String?,
    categorizeEnabled: Boolean,
    scheduledStartAtMillis: Long = 0L,
    onDismiss: () -> Unit = {},
    onRename: () -> Unit = {},
    onStarted: () -> Unit = {},
    pageUrl: String = "",
    startPaused: Boolean = false,
    skipMeteredPrompt: Boolean = false
) {
    if (startPaused) {
        doEnqueueDownload(url, filename, userAgent, referer, cookies, retryEnabled, unmeteredOnly, splitParts, multithreadingParts, speedLimitBytesPerSec, locationMode, customLocationUri, categorizeEnabled, 0L, onDismiss, onRename, onStarted, pageUrl, startPaused)
        return
    }
    if (unmeteredOnly && !skipMeteredPrompt && isNetworkMetered()) {
        uiState.confirmDialogConfig = org.modafox.browser.ui.listscreen.ConfirmDialogConfig(
            title = getString(R.string.download_metered_warning_title),
            message = getString(R.string.download_metered_warning_message),
            positiveLabel = getString(R.string.action_yes),
            onPositive = {
                doEnqueueDownload(url, filename, userAgent, referer, cookies, retryEnabled, false, splitParts, multithreadingParts, speedLimitBytesPerSec, locationMode, customLocationUri, categorizeEnabled, scheduledStartAtMillis, onDismiss, onRename, onStarted, pageUrl, startPaused)
            },
            negativeLabel = getString(R.string.action_no),
            onNegative = {
                doEnqueueDownload(url, filename, userAgent, referer, cookies, retryEnabled, true, splitParts, multithreadingParts, speedLimitBytesPerSec, locationMode, customLocationUri, categorizeEnabled, scheduledStartAtMillis, onDismiss, onRename, onStarted, pageUrl, startPaused)
            },
            neutralLabel = getString(R.string.action_cancel)
        )
        return
    }
    doEnqueueDownload(url, filename, userAgent, referer, cookies, retryEnabled, unmeteredOnly, splitParts, multithreadingParts, speedLimitBytesPerSec, locationMode, customLocationUri, categorizeEnabled, scheduledStartAtMillis, onDismiss, onRename, onStarted, pageUrl, startPaused)
}

private fun MainActivity.doEnqueueDownload(
    url: String,
    filename: String,
    userAgent: String,
    referer: String,
    cookies: String,
    retryEnabled: Boolean,
    unmeteredOnly: Boolean,
    splitParts: Int,
    multithreadingParts: Int,
    speedLimitBytesPerSec: Long,
    locationMode: String,
    customLocationUri: String?,
    categorizeEnabled: Boolean,
    scheduledStartAtMillis: Long,
    onDismiss: () -> Unit,
    onRename: () -> Unit,
    onStarted: () -> Unit,
    pageUrl: String,
    startPaused: Boolean
) {
    if (Build.VERSION.SDK_INT > Build.VERSION_CODES.P) {
        checkConflictAndEnqueue(url, filename, userAgent, referer, cookies, retryEnabled, unmeteredOnly, splitParts, multithreadingParts, speedLimitBytesPerSec, locationMode, customLocationUri, categorizeEnabled, scheduledStartAtMillis, onDismiss, onRename, onStarted, pageUrl, startPaused)
        return
    }

    if (ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE)
        == PackageManager.PERMISSION_GRANTED
    ) {
        checkConflictAndEnqueue(url, filename, userAgent, referer, cookies, retryEnabled, unmeteredOnly, splitParts, multithreadingParts, speedLimitBytesPerSec, locationMode, customLocationUri, categorizeEnabled, scheduledStartAtMillis, onDismiss, onRename, onStarted, pageUrl, startPaused)
        return
    }

    pendingDownload = MainActivity.PendingDownload(url, filename, userAgent, referer, cookies, pageUrl, startPaused)

    if (shouldShowRequestPermissionRationale(Manifest.permission.WRITE_EXTERNAL_STORAGE)) {
        uiState.confirmDialogConfig = org.modafox.browser.ui.listscreen.ConfirmDialogConfig(
            title = getString(R.string.download_storage_permission_title),
            message = getString(R.string.download_storage_permission_message),
            positiveLabel = getString(R.string.action_allow),
            onPositive = {
                onDismiss()
                storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            },
            negativeLabel = getString(R.string.action_cancel),
            onNegative = {
                pendingDownload = null
                onDismiss()
            }
        )
    } else {
        onDismiss()
        storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }
}

private fun MainActivity.checkConflictAndEnqueue(
    url: String,
    filename: String,
    userAgent: String,
    referer: String,
    cookies: String,
    retryEnabled: Boolean,
    unmeteredOnly: Boolean,
    splitParts: Int,
    multithreadingParts: Int,
    speedLimitBytesPerSec: Long,
    locationMode: String,
    customLocationUri: String?,
    categorizeEnabled: Boolean,
    scheduledStartAtMillis: Long,
    onDismiss: () -> Unit,
    onRename: () -> Unit,
    onStarted: () -> Unit,
    pageUrl: String,
    startPaused: Boolean
) {
    val existing = ModaFoxDownloadManager.findActiveDownloadForUrl(url)
    if (existing != null) {
        uiState.confirmDialogConfig = org.modafox.browser.ui.listscreen.ConfirmDialogConfig(
            title = getString(R.string.download_already_active_title),
            message = getString(R.string.download_already_active_message, existing.filename),
            positiveLabel = getString(R.string.action_download_anyway),
            onPositive = {
                checkFilenameConflictAndEnqueue(url, filename, userAgent, referer, cookies, retryEnabled, unmeteredOnly, splitParts, multithreadingParts, speedLimitBytesPerSec, locationMode, customLocationUri, categorizeEnabled, scheduledStartAtMillis, onDismiss, onRename, onStarted, pageUrl, startPaused)
            },
            negativeLabel = getString(R.string.action_cancel)
        )
        return
    }
    checkFilenameConflictAndEnqueue(url, filename, userAgent, referer, cookies, retryEnabled, unmeteredOnly, splitParts, multithreadingParts, speedLimitBytesPerSec, locationMode, customLocationUri, categorizeEnabled, scheduledStartAtMillis, onDismiss, onRename, onStarted, pageUrl, startPaused)
}

private fun MainActivity.checkFilenameConflictAndEnqueue(
    url: String,
    filename: String,
    userAgent: String,
    referer: String,
    cookies: String,
    retryEnabled: Boolean,
    unmeteredOnly: Boolean,
    splitParts: Int,
    multithreadingParts: Int,
    speedLimitBytesPerSec: Long,
    locationMode: String,
    customLocationUri: String?,
    categorizeEnabled: Boolean,
    scheduledStartAtMillis: Long,
    onDismiss: () -> Unit,
    onRename: () -> Unit,
    onStarted: () -> Unit,
    pageUrl: String,
    startPaused: Boolean
) {
    val pendingMatch = ModaFoxDownloadManager.downloadsFlow.value.firstOrNull {
        it.status in org.modafox.browser.downloads.DownloadStatus.NOT_FINISHED && it.url == url
    }

    val isSaf = locationMode == DownloadSettingsKeys.MODE_CUSTOM
    val fileExists = if (isSaf) {
        val treeUri = customLocationUri?.let { Uri.parse(it) }
            ?: DownloadFileHelper.getSafTreeUri(this)
        treeUri?.let { DocumentFile.fromTreeUri(this, it)?.findFile(filename) } != null
    } else {
        File(DownloadFileHelper.resolveDownloadDir(), filename).exists()
    }

    if (!fileExists && pendingMatch == null) {
        onDismiss()
        maybeRequestDownloadNotificationPermission()
        ModaFoxDownloadManager.enqueue(this, url, filename, userAgent, referer, cookies, retryEnabled, unmeteredOnly, splitParts, multithreadingParts, speedLimitBytesPerSec, locationMode, customLocationUri, scheduledStartAtMillis, categorizeEnabled, pageUrl, startPaused = startPaused)
        onStarted()
        return
    }

    val existingFinished = pendingMatch == null && !org.modafox.browser.downloads.hasUnfinishedDownloadNamed(filename)
    uiState.conflictDialogRequest = org.modafox.browser.downloads.resolveDownloadConflict(this, existingFinished, org.modafox.browser.downloads.DownloadConflictDialogRequest(
        onAddDuplicate = {
            onDismiss()
            maybeRequestDownloadNotificationPermission()
            ModaFoxDownloadManager.enqueue(this, url, filename, userAgent, referer, cookies, retryEnabled, unmeteredOnly, splitParts, multithreadingParts, speedLimitBytesPerSec, locationMode, customLocationUri, scheduledStartAtMillis, categorizeEnabled, pageUrl, startPaused = startPaused)
            onStarted()
        },
        onOverride = {
            if (pendingMatch != null) ModaFoxDownloadManager.remove(this, pendingMatch.id, deleteFile = true)
            else deleteExistingDownload(filename, locationMode, customLocationUri)
            onDismiss()
            maybeRequestDownloadNotificationPermission()
            ModaFoxDownloadManager.enqueue(this, url, filename, userAgent, referer, cookies, retryEnabled, unmeteredOnly, splitParts, multithreadingParts, speedLimitBytesPerSec, locationMode, customLocationUri, scheduledStartAtMillis, categorizeEnabled, pageUrl, startPaused = startPaused)
            onStarted()
        },
        onRename = onRename,
        onUpdateLink = pendingMatch?.let { match ->
            {
                ModaFoxDownloadManager.updateDownloadUrl(match.id, url, referer, cookies)
                onDismiss()
                showModaFoxSnackbar(message = getString(R.string.media_capture_duplicate_link_updated))
            }
        }
    ))
}

private fun MainActivity.deleteExistingDownload(
    filename: String,
    locationMode: String,
    customLocationUri: String?
) {
    val matchingIds = ModaFoxDownloadManager.downloadsFlow.value.filter { it.filename == filename }.map { it.id }
    matchingIds.forEach { ModaFoxDownloadManager.remove(this, it, deleteFile = true) }

    val isSaf = locationMode == DownloadSettingsKeys.MODE_CUSTOM
    if (isSaf) {
        val treeUri = customLocationUri?.let { Uri.parse(it) }
            ?: DownloadFileHelper.getSafTreeUri(this)
        treeUri?.let { DocumentFile.fromTreeUri(this, it)?.findFile(filename)?.delete() }
    } else {
        File(DownloadFileHelper.resolveDownloadDir(), filename).delete()
    }
}
