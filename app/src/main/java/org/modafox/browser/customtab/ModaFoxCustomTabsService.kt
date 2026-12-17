package org.modafox.browser.customtab

import android.net.Uri
import android.os.Bundle
import androidx.browser.customtabs.CustomTabsService
import androidx.browser.customtabs.CustomTabsSessionToken
import androidx.preference.PreferenceManager
import org.modafox.browser.browser.webview.ModaFoxGecko
import org.modafox.browser.privacy.PrivacyPrefs
import org.modafox.browser.tabs.TabSessionManager
import org.modafox.browser.util.runQuietly
import java.net.InetAddress

class ModaFoxCustomTabsService : CustomTabsService() {

    override fun warmup(flags: Long): Boolean {
        val ctx = applicationContext
        val prefs = PreferenceManager.getDefaultSharedPreferences(ctx)
        if (!prefs.getBoolean("setup_complete", false)) return true
        TabSessionManager.prewarmAsync(ctx)
        ModaFoxGecko.main.post {
            runQuietly {
                ModaFoxGecko.init(ctx)
                if (ModaFoxGecko.isRuntimeReady()) ModaFoxGecko.runtime.warmUp()
            }
        }
        return true
    }

    override fun newSession(sessionToken: CustomTabsSessionToken): Boolean = true

    override fun mayLaunchUrl(
        sessionToken: CustomTabsSessionToken,
        url: Uri?,
        extras: Bundle?,
        otherLikelyBundles: List<Bundle>?
    ): Boolean {
        warmup(0L)
        val ctx = applicationContext
        val prefs = PreferenceManager.getDefaultSharedPreferences(ctx)
        if (PrivacyPrefs.appLockMode(prefs) == PrivacyPrefs.APP_LOCK_MODE_APP) return true
        val hosts = ArrayList<String>(4)
        url?.let { collectHttpHost(it, hosts) }
        otherLikelyBundles?.take(MAX_PREFETCH_URLS)?.forEach { bundle ->
            @Suppress("DEPRECATION")
            val candidate = bundle.getParcelable<Uri>(KEY_URL)
            if (candidate != null) collectHttpHost(candidate, hosts)
        }
        if (hosts.isNotEmpty()) {
            ModaFoxGecko.io.execute {
                hosts.distinct().forEach { host ->
                    runQuietly { InetAddress.getByName(host) }
                }
            }
        }
        return true
    }

    private fun collectHttpHost(uri: Uri, out: MutableList<String>) {
        val scheme = uri.scheme?.lowercase() ?: return
        if (scheme != "http" && scheme != "https") return
        val host = uri.host?.takeIf { it.isNotBlank() } ?: return
        out.add(host)
    }

    private companion object {
        const val MAX_PREFETCH_URLS = 3
    }

    override fun extraCommand(commandName: String, args: Bundle?): Bundle? = null

    override fun updateVisuals(sessionToken: CustomTabsSessionToken, bundle: Bundle?): Boolean = false

    override fun requestPostMessageChannel(sessionToken: CustomTabsSessionToken, postMessageOrigin: Uri): Boolean = false

    override fun postMessage(sessionToken: CustomTabsSessionToken, message: String, extras: Bundle?): Int = RESULT_FAILURE_DISALLOWED

    override fun validateRelationship(
        sessionToken: CustomTabsSessionToken,
        relation: Int,
        origin: Uri,
        extras: Bundle?
    ): Boolean = false

    override fun receiveFile(sessionToken: CustomTabsSessionToken, uri: Uri, purpose: Int, extras: Bundle?): Boolean = false
}
