package org.modafox.browser.browser

import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import org.modafox.browser.R

class ShareActionReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_COPY_LINK = "org.modafox.browser.SHARE_ACTION_COPY"
        const val EXTRA_URL = "extra_url"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_COPY_LINK) return
        val url = intent.getStringExtra(EXTRA_URL)?.takeIf { it.isNotBlank() } ?: return
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(context.getString(R.string.address_bar_copy_link), url))
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Toast.makeText(context, R.string.address_bar_link_copied, Toast.LENGTH_SHORT).show()
        }
    }
}
