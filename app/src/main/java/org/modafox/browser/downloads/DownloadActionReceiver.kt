package org.modafox.browser.downloads

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class DownloadActionReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_PAUSE  = "org.modafox.browser.DOWNLOAD_PAUSE"
        const val ACTION_RESUME = "org.modafox.browser.DOWNLOAD_RESUME"
        const val ACTION_CANCEL = "org.modafox.browser.DOWNLOAD_CANCEL"
        const val ACTION_RETRY  = "org.modafox.browser.DOWNLOAD_RETRY"
        const val EXTRA_ID = "download_id"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(EXTRA_ID, -1)
        if (id == -1) return
        val action = intent.action
        val appContext = context.applicationContext
        val pendingResult = goAsync()
        ModaFoxDownloadManager.init(appContext).invokeOnCompletion {
            try {
                when (action) {
                    ACTION_PAUSE  -> ModaFoxDownloadManager.pauseByUser(appContext, id)
                    ACTION_RESUME -> ModaFoxDownloadManager.resume(appContext, id)
                    ACTION_CANCEL -> ModaFoxDownloadManager.cancel(appContext, id)
                    ACTION_RETRY  -> ModaFoxDownloadManager.retryFailed(appContext, id)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
