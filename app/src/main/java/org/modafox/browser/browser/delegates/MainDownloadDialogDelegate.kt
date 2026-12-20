package org.modafox.browser.browser.delegates

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.preference.PreferenceManager
import org.modafox.browser.R
import org.modafox.browser.base.ModaFoxActivity
import org.modafox.browser.browser.MainActivity
import org.modafox.browser.downloads.DEFAULT_SPEED_LIMIT_UNIT
import org.modafox.browser.downloads.DownloadAutoTuner
import org.modafox.browser.downloads.DownloadRequestDialog
import org.modafox.browser.downloads.DownloadCategories
import org.modafox.browser.downloads.DownloadRequestSubmission
import org.modafox.browser.downloads.checkFat32FileSizeLimit
import org.modafox.browser.downloads.checkStorageAvailable
import org.modafox.browser.downloads.resolveSpeedLimitBytesPerSec
import org.modafox.browser.downloads.ModaFoxDownloadManager
import org.modafox.browser.downloads.DownloadsActivity
import org.modafox.browser.mediacapture.VideoPreviewActivity
import org.modafox.browser.settings.downloads.DownloadSettingsKeys
import org.modafox.browser.ui.OverlayHostActivity
import org.modafox.browser.ui.SnackbarHostActivity
import org.modafox.browser.ui.showModaFoxSnackbar
import org.modafox.browser.ui.theme.ModaFoxComposeTheme

internal interface DownloadFolderPickerHost : OverlayHostActivity {
    fun pickDownloadFolder(onPicked: (Uri) -> Unit)
}

internal fun downloadFolderPickerIntent(): Intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
    addFlags(
        Intent.FLAG_GRANT_READ_URI_PERMISSION or
            Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
    )
}

internal fun blobDownloadScript(url: String, filename: String, mimeType: String): String {
    val token = org.modafox.browser.downloads.DownloadBlobStore.issueToken()
    val safeToken = org.json.JSONObject.quote(token)
    val safeUrl = org.json.JSONObject.quote(url)
    val safeFilename = org.json.JSONObject.quote(filename)
    val safeMime = org.json.JSONObject.quote(mimeType)
    return """
        (function(){
            fetch($safeUrl)
                .then(function(r){return r.blob();})
                .then(function(blob){
                    var reader=new FileReader();
                    reader.onloadend=function(){
                        var b64=(reader.result||'').split(',')[1]||'';
                        BlobDownloadBridge.receiveBlob($safeToken,b64,$safeFilename,blob.type||$safeMime);
                    };
                    reader.readAsDataURL(blob);
                })
                .catch(function(e){BlobDownloadBridge.onError($safeToken,String(e));});
        })();
    """.trimIndent()
}

internal fun MainActivity.showDownloadDialog(
    url: String,
    filename: String,
    userAgent: String,
    referer: String,
    cookies: String,
    forceQuick: Boolean = false,
    pageUrl: String = referer
) {
    org.modafox.browser.downloads.mega.MegaLink.parse(url)?.let { link ->
        showMegaDownload(link, userAgent)
        return
    }
    mountLinkDownloadDialog(url, filename, userAgent, referer, cookies, forceQuick) { submission, dismiss, onRename ->
        initiateDownload(
            url, submission.filename, userAgent, referer, cookies,
            submission.retryEnabled, submission.unmeteredOnly, DownloadAutoTuner.AUTO, DownloadAutoTuner.AUTO, submission.speedLimitBytesPerSec,
            submission.locationMode, submission.customLocationUri, submission.categorizeEnabled, submission.scheduledStartAtMillis,
            onDismiss = dismiss,
            onRename = onRename,
            onStarted = {
                if (submission.startPaused) showDownloadAddedSnackbar(submission.filename)
                else showDownloadStartedSnackbar(submission.filename, submission.locationMode, submission.customLocationUri)
            },
            pageUrl = pageUrl,
            startPaused = submission.startPaused
        )
    }
}

internal fun <T> T.mountLinkDownloadDialog(
    url: String,
    filename: String,
    userAgent: String,
    referer: String,
    cookies: String,
    forceQuick: Boolean = false,
    onSubmit: (DownloadRequestSubmission, dismiss: () -> Unit, onRename: () -> Unit) -> Unit
) where T : ModaFoxActivity, T : DownloadFolderPickerHost, T : SnackbarHostActivity {
    val prefs = PreferenceManager.getDefaultSharedPreferences(this)
    mountDownloadRequestDialog(
        forceQuick = forceQuick,
        url = url,
        onCopyLink = { copyDownloadRequestLink(url) },
        initialFilename = filename,
        contentLengthBytes = -1L,
        fetchUrl = url,
        fetchUserAgent = userAgent,
        checkStorage = true,
        showOptions = true,
        initialLocationMode = prefs.getString(DownloadSettingsKeys.PREF_DOWNLOAD_LOCATION_MODE, DownloadSettingsKeys.MODE_DEFAULT) ?: DownloadSettingsKeys.MODE_DEFAULT,
        initialCustomUri = prefs.getString(DownloadSettingsKeys.PREF_DOWNLOAD_CUSTOM_URI, null)?.let { Uri.parse(it) },
        initialRetryEnabled = prefs.getBoolean(DownloadSettingsKeys.PREF_RETRY_ENABLED, DownloadSettingsKeys.DEFAULT_RETRY_ENABLED),
        initialUnmeteredOnly = prefs.getBoolean(DownloadSettingsKeys.PREF_UNMETERED_ONLY, DownloadSettingsKeys.DEFAULT_UNMETERED_ONLY),
        initialSpeedLimitAmount = prefs.getInt(DownloadSettingsKeys.PREF_SPEED_LIMIT_AMOUNT, DownloadSettingsKeys.DEFAULT_SPEED_LIMIT_AMOUNT),
        initialSpeedLimitUnit = prefs.getString(DownloadSettingsKeys.PREF_SPEED_LIMIT_UNIT, DEFAULT_SPEED_LIMIT_UNIT) ?: DEFAULT_SPEED_LIMIT_UNIT,
        allowExternalDownloader = true,
        externalUserAgent = userAgent,
        externalReferer = referer,
        externalCookies = cookies,
        onPlay = { name -> VideoPreviewActivity.startDirect(this, url, name, userAgent, referer, cookies) },
        onSubmit = onSubmit
    )
}

internal fun <T> T.showDownloadDialogForBlob(
    blob: java.io.File,
    filename: String,
    mimeType: String,
    forceQuick: Boolean = false
) where T : ModaFoxActivity, T : DownloadFolderPickerHost, T : SnackbarHostActivity {
    val blobLabel = getString(R.string.download_dialog_blob_label)
    mountDownloadRequestDialog(
        forceQuick = forceQuick,
        url = blobLabel,
        onCopyLink = { copyDownloadRequestLink(blobLabel) },
        initialFilename = filename,
        contentLengthBytes = blob.length(),
        checkStorage = false,
        showOptions = false,
        showStorageInfo = true,
        initialLocationMode = PreferenceManager.getDefaultSharedPreferences(this)
            .getString(DownloadSettingsKeys.PREF_DOWNLOAD_LOCATION_MODE, DownloadSettingsKeys.MODE_DEFAULT) ?: DownloadSettingsKeys.MODE_DEFAULT,
        initialCustomUri = PreferenceManager.getDefaultSharedPreferences(this)
            .getString(DownloadSettingsKeys.PREF_DOWNLOAD_CUSTOM_URI, null)?.let { Uri.parse(it) },
        onSubmit = { submission, dismiss, _ ->
            if (org.modafox.browser.downloads.DownloadFileHelper.isCustomLocationAccessible(this, submission.locationMode, submission.customLocationUri)) {
                if (submission.startPaused) {
                    showDownloadAddedSnackbar(submission.filename)
                } else {
                    showModaFoxSnackbar(
                        message = getString(R.string.toast_downloading, submission.filename),
                        actionLabel = getString(R.string.download_started_view_action),
                        onAction = { DownloadsActivity.open(this) }
                    )
                }
            }
            dismiss()
            ModaFoxDownloadManager.enqueueBlob(
                context = this,
                blob = blob,
                filename = submission.filename,
                mimeType = mimeType,
                startPaused = submission.startPaused,
                locationMode = submission.locationMode,
                customLocationUri = submission.customLocationUri,
                categorizeEnabled = submission.categorizeEnabled
            )
        }
    )
}

internal fun <T> T.showDownloadAddedSnackbar(filename: String) where T : SnackbarHostActivity, T : androidx.lifecycle.LifecycleOwner, T : android.content.Context {
    showModaFoxSnackbar(
        message = getString(R.string.download_added_paused, filename),
        actionLabel = getString(R.string.download_started_view_action),
        onAction = { DownloadsActivity.open(this) }
    )
}

internal fun <T> T.showDownloadStartedSnackbar(
    filename: String,
    locationMode: String,
    customLocationUri: String?
) where T : SnackbarHostActivity, T : androidx.lifecycle.LifecycleOwner, T : android.content.Context {
    if (org.modafox.browser.downloads.DownloadFileHelper.isCustomLocationAccessible(this, locationMode, customLocationUri)) {
        showModaFoxSnackbar(
            message = getString(R.string.toast_downloading, filename),
            actionLabel = getString(R.string.download_started_view_action),
            onAction = { DownloadsActivity.open(this) }
        )
    }
}

internal fun android.content.Context.copyDownloadRequestLink(text: String) {
    val clipboard = getSystemService(ClipboardManager::class.java)
    clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.download_dialog_link_clip_label), text))
    if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) {
        Toast.makeText(this, getString(R.string.download_dialog_link_copied), Toast.LENGTH_SHORT).show()
    }
}

internal fun <T> T.mountDownloadRequestDialog(
    forceQuick: Boolean = false,
    allowQuick: Boolean = true,
    url: String,
    onCopyLink: () -> Unit,
    initialFilename: String,
    contentLengthBytes: Long,
    fileSizeDisplayOverride: String? = null,
    fetchUrl: String? = null,
    fetchUserAgent: String = "",
    checkStorage: Boolean,
    showOptions: Boolean,
    showStorageInfo: Boolean = showOptions,
    initialLocationMode: String,
    initialCustomUri: Uri?,
    initialRetryEnabled: Boolean = false,
    initialUnmeteredOnly: Boolean = false,
    initialSpeedLimitAmount: Int = 0,
    initialSpeedLimitUnit: String = DEFAULT_SPEED_LIMIT_UNIT,
    showAddButton: Boolean = true,
    batchCount: Int = 0,
    largestFileBytes: Long = -1L,
    allowExternalDownloader: Boolean = false,
    externalUserAgent: String = fetchUserAgent,
    externalReferer: String = "",
    externalCookies: String = "",
    onPlay: ((filename: String) -> Unit)? = null,
    onSubmit: (DownloadRequestSubmission, dismiss: () -> Unit, onRename: () -> Unit) -> Unit
) where T : ModaFoxActivity, T : DownloadFolderPickerHost {
    val prefs = PreferenceManager.getDefaultSharedPreferences(this)
    val theme = prefs.getString("app_theme", "system") ?: "system"
    val hideStatusBar = prefs.getBoolean("hide_status_bar", false)
    val hideSystemNavigation = prefs.getBoolean("hide_system_navigation", false)

    val dismiss: () -> Unit = { overlayContent = null }

    fun mountFull() { overlayContent = {
        ModaFoxComposeTheme(theme = theme) {
            androidx.compose.runtime.key(url, initialFilename) { DownloadRequestDialog(
                hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
                url = url,
                onCopyLink = onCopyLink,
                initialFilename = initialFilename,
                contentLengthBytes = contentLengthBytes,
                fileSizeDisplayOverride = fileSizeDisplayOverride,
                fetchUrl = fetchUrl,
                fetchUserAgent = fetchUserAgent,
                checkStorage = checkStorage,
                showOptions = showOptions,
                showStorageInfo = showStorageInfo,
                initialLocationMode = initialLocationMode,
                initialCustomUri = initialCustomUri,
                initialRetryEnabled = initialRetryEnabled,
                initialUnmeteredOnly = initialUnmeteredOnly,
                initialSpeedLimitAmount = initialSpeedLimitAmount,
                initialSpeedLimitUnit = initialSpeedLimitUnit,
                showAddButton = showAddButton,
                batchCount = batchCount,
                largestFileBytes = largestFileBytes,
                allowExternalDownloader = allowExternalDownloader,
                externalUserAgent = externalUserAgent,
                externalReferer = externalReferer,
                externalCookies = externalCookies,
                onPlay = onPlay,
                fragmentManager = supportFragmentManager,
                onLaunchFolderPicker = { onPicked ->
                    pickDownloadFolder { uri ->
                        contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        )
                        onPicked(uri)
                    }
                },
                onDismiss = dismiss,
                onSubmit = { submission, onDismissFromSubmit, onRename -> onSubmit(submission, onDismissFromSubmit, onRename) }
            ) }
        }
    } }

    if (forceQuick || (allowQuick && prefs.getBoolean(DownloadSettingsKeys.PREF_QUICK_DOWNLOAD, DownloadSettingsKeys.DEFAULT_QUICK_DOWNLOAD))) {
        val storageError = checkStorageAvailable(this, contentLengthBytes, initialLocationMode, initialCustomUri)
        val fat32Error = checkFat32FileSizeLimit(this, largestFileBytes.takeIf { it > 0L } ?: contentLengthBytes, initialLocationMode, initialCustomUri)
        if (storageError == null && fat32Error == null) {
            val submission = DownloadRequestSubmission(
                filename = initialFilename,
                retryEnabled = initialRetryEnabled,
                unmeteredOnly = initialUnmeteredOnly,
                speedLimitBytesPerSec = resolveSpeedLimitBytesPerSec(this, initialSpeedLimitAmount, initialSpeedLimitUnit),
                locationMode = initialLocationMode,
                customLocationUri = initialCustomUri?.toString(),
                categorizeEnabled = DownloadCategories.isEnabled(this),
                scheduledStartAtMillis = 0L
            )
            onSubmit(submission, dismiss) { mountFull() }
            return
        }
    }
    mountFull()
}

internal fun MainActivity.launchDownloadDialogFolderPicker() {
    downloadDialogFolderPickerLauncher.launch(downloadFolderPickerIntent())
}
