package org.modafox.browser.downloads

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Bundle

data class ExternalDownloaderOption(
    val packageName: String,
    val label: String,
    val icon: Drawable?
)

private const val PKG_1DM = "idm.internet.download.manager"
private const val PKG_1DM_PLUS = "idm.internet.download.manager.plus"
private const val PKG_1DM_LITE = "idm.internet.download.manager.adm.lite"
private const val PKG_1DM_LITE_ALT = "idm.internet.download.manager.lite"
private const val PKG_ADM = "com.dv.adm"
private const val PKG_ADM_PRO = "com.dv.adm.pay"
private const val PKG_FDM = "org.freedownloadmanager.fdm"
private const val PKG_DOWNLOAD_NAVI = "com.tachibana.downloader"
private const val PKG_ARIA2 = "com.gianlu.aria2app"

private val KNOWN_EXTERNAL_DOWNLOADERS = listOf(
    PKG_1DM_PLUS,
    PKG_1DM,
    PKG_1DM_LITE,
    PKG_1DM_LITE_ALT,
    PKG_ADM_PRO,
    PKG_ADM,
    PKG_FDM,
    PKG_DOWNLOAD_NAVI,
    PKG_ARIA2
)

private val KNOWN_BROWSER_PACKAGES = setOf(
    "org.modafox.browser",
    "org.modafox.browser.debug",
    "com.android.browser",
    "com.android.chrome",
    "com.chrome.beta",
    "com.chrome.dev",
    "com.chrome.canary",
    "org.mozilla.firefox",
    "org.mozilla.firefox_beta",
    "org.mozilla.fenix",
    "org.mozilla.focus",
    "com.microsoft.emmx",
    "com.opera.browser",
    "com.opera.mini.native",
    "com.sec.android.app.sbrowser",
    "com.brave.browser",
    "com.duckduckgo.mobile.android",
    "com.kiwibrowser.browser",
    "com.vivaldi.browser",
    "com.mi.globalbrowser",
    "com.heytap.browser",
    "com.coloros.browser",
    "com.vivo.browser",
    "com.yandex.browser"
)

private fun queryIntentActivitiesCompat(pm: PackageManager, intent: Intent) = runCatching {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong()))
    } else {
        @Suppress("DEPRECATION")
        pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
    }
}.getOrDefault(emptyList())

private fun installedBrowserPackages(context: Context, pm: PackageManager): Set<String> {
    val browsers = HashSet<String>(KNOWN_BROWSER_PACKAGES)
    browsers.add(context.packageName)
    val webBrowseIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).apply {
        addCategory(Intent.CATEGORY_BROWSABLE)
    }
    queryIntentActivitiesCompat(pm, webBrowseIntent).forEach { info ->
        info.activityInfo?.packageName?.let { browsers.add(it) }
    }
    return browsers
}

fun findInstalledExternalDownloaders(
    context: Context,
    url: String,
    mimeType: String = ""
): List<ExternalDownloaderOption> {
    val pm = context.packageManager
    val seen = LinkedHashMap<String, ExternalDownloaderOption>()
    val browserPackages = installedBrowserPackages(context, pm)

    KNOWN_EXTERNAL_DOWNLOADERS.forEach { packageName ->
        if (seen.containsKey(packageName)) return@forEach
        val appInfo = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getApplicationInfo(packageName, 0)
            }
        }.getOrNull() ?: return@forEach
        seen[packageName] = ExternalDownloaderOption(
            packageName = packageName,
            label = pm.getApplicationLabel(appInfo).toString().ifBlank { packageName },
            icon = runCatching { pm.getApplicationIcon(appInfo) }.getOrNull()
        )
    }

    if (url.isNotBlank() && !url.startsWith("blob:", ignoreCase = true) && !url.startsWith("data:", ignoreCase = true)) {
        val probe = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(url), mimeType.ifBlank { "*/*" })
        }
        queryIntentActivitiesCompat(pm, probe).forEach { info ->
            val packageName = info.activityInfo?.packageName ?: return@forEach
            if (packageName in browserPackages || seen.containsKey(packageName)) return@forEach
            seen[packageName] = ExternalDownloaderOption(
                packageName = packageName,
                label = info.loadLabel(pm).toString().ifBlank { packageName },
                icon = runCatching { info.loadIcon(pm) }.getOrNull()
            )
        }
    }

    return seen.values.toList()
}

fun launchExternalDownloader(
    context: Context,
    option: ExternalDownloaderOption,
    url: String,
    filename: String,
    mimeType: String,
    userAgent: String,
    referer: String,
    cookies: String
): Boolean {
    val uri = Uri.parse(url)
    val resolvedMime = mimeType.ifBlank { "*/*" }
    val headersBundle = Bundle().apply {
        if (cookies.isNotBlank()) {
            putString("Cookie", cookies)
            putString("cookie", cookies)
        }
        if (userAgent.isNotBlank()) {
            putString("User-Agent", userAgent)
            putString("user-agent", userAgent)
        }
        if (referer.isNotBlank()) {
            putString("Referer", referer)
            putString("referer", referer)
        }
    }

    fun Intent.withDownloadExtras(): Intent = apply {
        setPackage(option.packageName)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!headersBundle.isEmpty) {
            putExtra("android.provider.Browser.EXTRA_HEADERS", headersBundle)
            putExtra("headers", headersBundle)
        }
        if (filename.isNotBlank()) {
            putExtra(Intent.EXTRA_TITLE, filename)
            putExtra("title", filename)
            putExtra("filename", filename)
            putExtra("extra_filename", filename)
            putExtra("com.android.extra.filename", filename)
            putExtra("com.dv.adm.extra.EXTRA_FILENAME", filename)
            putExtra("com.dv.adm.extra.EXTRA_NAME", filename)
        }
        putExtra("mimetype", resolvedMime)
        putExtra("extra_mimetype", resolvedMime)
        putExtra("com.dv.adm.extra.EXTRA_MIME_TYPE", resolvedMime)
        putExtra(Intent.EXTRA_MIME_TYPES, arrayOf(resolvedMime))
        if (cookies.isNotBlank()) {
            putExtra("Cookie", cookies)
            putExtra("cookies", cookies)
            putExtra("extra_cookie", cookies)
            putExtra("extra_cookies", cookies)
            putExtra("com.dv.adm.extra.EXTRA_COOKIES", cookies)
        }
        if (userAgent.isNotBlank()) {
            putExtra("User-Agent", userAgent)
            putExtra("user_agent", userAgent)
            putExtra("extra_useragent", userAgent)
            putExtra("extra_user_agent", userAgent)
            putExtra("com.dv.adm.extra.EXTRA_USER_AGENT", userAgent)
        }
        if (referer.isNotBlank()) {
            putExtra("Referer", referer)
            putExtra("referer", referer)
            putExtra("extra_referer", referer)
            putExtra("com.dv.adm.extra.EXTRA_REFERER", referer)
        }
    }

    val viewIntent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, resolvedMime)
    }.withDownloadExtras()
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, url)
    }.withDownloadExtras()

    return listOf(viewIntent, sendIntent).any { intent ->
        runCatching { context.startActivity(intent) }.isSuccess
    }
}
