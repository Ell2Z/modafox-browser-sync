package org.modafox.browser.customtab

import android.webkit.JavascriptInterface
import android.widget.Toast
import org.modafox.browser.R
import org.modafox.browser.browser.delegates.blobDownloadScript
import org.modafox.browser.browser.delegates.mountLinkDownloadDialog
import org.modafox.browser.browser.delegates.showDownloadAddedSnackbar
import org.modafox.browser.browser.delegates.showDownloadDialogForBlob
import org.modafox.browser.browser.delegates.showDownloadStartedSnackbar
import org.modafox.browser.browser.webview.ModaFoxDownloadListener
import org.modafox.browser.browser.webview.ModaFoxGecko
import org.modafox.browser.browser.webview.ModaFoxWebView
import org.modafox.browser.downloads.DownloadAutoTuner
import org.modafox.browser.downloads.DownloadBlobStore
import org.modafox.browser.downloads.DownloadFilenameResolver
import org.modafox.browser.downloads.DownloadRequestSubmission
import org.modafox.browser.downloads.ModaFoxDownloadManager
import org.modafox.browser.downloads.mega.MegaLink
import org.modafox.browser.profiles.WebProfiles

private class CustomTabBlobBridge(private val activity: CustomTabActivity) {

    @JavascriptInterface
    fun receiveBlob(token: String, base64: String, filename: String, mimeType: String) {
        if (!DownloadBlobStore.consumeToken(token)) return
        ModaFoxGecko.io.execute {
            val blob = DownloadBlobStore.fromBase64(activity.applicationContext, base64)
            activity.runOnUiThread {
                when {
                    blob == null -> Toast.makeText(activity, R.string.download_response_failed, Toast.LENGTH_SHORT).show()
                    activity.isFinishing || activity.isDestroyed -> blob.delete()
                    else -> activity.showDownloadDialogForBlob(blob, filename, mimeType)
                }
            }
        }
    }

    @JavascriptInterface
    fun onError(token: String, @Suppress("UNUSED_PARAMETER") error: String) {
        if (!DownloadBlobStore.consumeToken(token)) return
        activity.runOnUiThread {
            Toast.makeText(activity, R.string.download_response_failed, Toast.LENGTH_SHORT).show()
        }
    }
}

internal fun CustomTabActivity.bindDownloads(view: ModaFoxWebView) {
    view.addJavascriptInterface(CustomTabBlobBridge(this), "BlobDownloadBridge")
    view.downloadListener = ModaFoxDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
        val mime = mimeType.orEmpty()
        val filename = DownloadFilenameResolver.resolve(url, contentDisposition, mime)
        if (url.startsWith("blob:")) {
            view.evaluateJavascript(blobDownloadScript(url, filename, mime), null)
            return@ModaFoxDownloadListener
        }
        val referer = view.url.orEmpty()
        WebProfiles.cookieForAsync(view, url) { cookies ->
            requestDownload(url, filename, userAgent, referer, cookies)
        }
    }
}

private fun CustomTabActivity.requestDownload(
    url: String,
    filename: String,
    userAgent: String,
    referer: String,
    cookies: String
) {
    if (isFinishing || isDestroyed) return
    if (MegaLink.parse(url) != null) {
        openInModaFoxUrl(url)
        return
    }
    mountLinkDownloadDialog(url, filename, userAgent, referer, cookies) { submission, dismiss, _ ->
        dismiss()
        enqueueDownload(url, userAgent, referer, cookies, submission)
    }
}

private fun CustomTabActivity.enqueueDownload(
    url: String,
    userAgent: String,
    referer: String,
    cookies: String,
    submission: DownloadRequestSubmission
) {
    ModaFoxDownloadManager.enqueue(
        context = this,
        url = url,
        filename = submission.filename,
        userAgent = userAgent,
        referer = referer,
        cookies = cookies,
        retryEnabled = submission.retryEnabled,
        unmeteredOnly = submission.unmeteredOnly,
        splitParts = DownloadAutoTuner.AUTO,
        multithreadingParts = DownloadAutoTuner.AUTO,
        speedLimitBytesPerSec = submission.speedLimitBytesPerSec,
        locationMode = submission.locationMode,
        customLocationUri = submission.customLocationUri,
        scheduledStartAtMillis = if (submission.startPaused) 0L else submission.scheduledStartAtMillis,
        categorizeEnabled = submission.categorizeEnabled,
        pageUrl = referer,
        startPaused = submission.startPaused
    )
    if (submission.startPaused) showDownloadAddedSnackbar(submission.filename)
    else showDownloadStartedSnackbar(submission.filename, submission.locationMode, submission.customLocationUri)
}
