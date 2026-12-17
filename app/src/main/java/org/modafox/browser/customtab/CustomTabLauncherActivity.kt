package org.modafox.browser.customtab

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import org.modafox.browser.browser.MainActivity
import org.modafox.browser.util.runQuietly

class CustomTabLauncherActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val source = intent
        val data = source.data
        val scheme = data?.scheme?.lowercase()
        if (source.action == Intent.ACTION_VIEW && (scheme == "http" || scheme == "https")) {
            val isCustomTab = source.hasExtra(EXTRA_CUSTOM_TAB_SESSION)
            val target = if (isCustomTab) {
                Intent(Intent.ACTION_VIEW, data).setClass(this, CustomTabActivity::class.java)
            } else {
                Intent(Intent.ACTION_VIEW, data)
                    .setClass(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runQuietly { startActivity(target) }
        }
        finish()
    }

    private companion object {
        const val EXTRA_CUSTOM_TAB_SESSION = "android.support.customtabs.extra.SESSION"
    }
}
