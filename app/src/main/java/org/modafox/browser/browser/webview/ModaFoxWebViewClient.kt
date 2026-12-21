package org.modafox.browser.browser.webview

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.net.Uri
import android.os.Build
import org.modafox.browser.R
import org.modafox.browser.browser.dialogs.HttpAuthRequest
import org.modafox.browser.browser.dialogs.HttpsOnlyRequest
import org.modafox.browser.browser.dialogs.SslWarningRequest
import org.modafox.browser.extensions.ModaFoxExtensions
import org.modafox.browser.mediacapture.MediaCaptureDetector
import org.modafox.browser.mediacapture.MediaCaptureStore
import org.modafox.browser.settings.sitepermissions.SitePermissionActivity
import org.modafox.browser.settings.sitepermissions.SitePermissionDatabase
import org.modafox.browser.settings.sitepermissions.SitePermissionManager
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

class ModaFoxWebViewClient(
    private val prefs: SharedPreferences,
    private val isActive: () -> Boolean = { true },
    private val onPageStartedCallback: (String) -> Unit = {},
    private val onPageFinishedCallback: (String) -> Unit = {},
    private val onTabUrlUpdatedCallback: (ModaFoxWebView, String) -> Unit = { _, _ -> },
    private val onNavigationStateChangedCallback: () -> Unit = {},
    private val getDesktopHeaders: () -> Map<String, String>? = { null },
    private val getTabId: () -> String = { "" },
    private val onHttpAuthRequest: (HttpAuthRequest) -> Unit = {},
    private val onSslWarning: (SslWarningRequest) -> Unit = {},
    private val isIncognito: () -> Boolean = { false },
    private val onHttpsOnlyBlocked: (HttpsOnlyRequest) -> Unit = {},
    private val onOverrideHttpUrl: ((String) -> Boolean)? = null
) {

    @Volatile private var cachedPageUrl: String? = null

    private val cooldownDomains = mutableMapOf<String, Long>()
    private val allowedHttpHosts: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    private val upgradedHostOrigins = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val ipv4Regex = Regex("""^(\d{1,3}\.){3}\d{1,3}$""")

    @Volatile private var exceptionCacheHost: String? = null
    @Volatile private var exceptionCacheValid: Boolean = false
    @Volatile private var exceptionCacheState: Boolean = false
    private val exceptionCacheLock = Any()

    companion object {
        private const val COOLDOWN_MS = 4000L
        private const val BROWSER_PACKAGES_TTL_MS = 60_000L
        private val internalSchemes = setOf("about", "data", "blob", "javascript", "file", "view-source", "moz-extension", "resource")
        @Volatile private var browserPackagesCache: Set<String>? = null
        @Volatile private var browserPackagesCachedAt = 0L
    }

    fun upgradeForHttpsOnly(url: String): String {
        val uri = Uri.parse(url)
        if (!uri.scheme.equals("http", ignoreCase = true)) return url
        if (!prefs.getBoolean("https_only", true)) return url
        val hostKey = uri.host?.lowercase() ?: return url
        if (hostKey in allowedHttpHosts || hostKey == "localhost" || hostKey.contains(':') || ipv4Regex.matches(hostKey)) return url
        val builder = uri.buildUpon().scheme("https")
        if (uri.port == 80) builder.encodedAuthority(uri.encodedAuthority?.removeSuffix(":80"))
        upgradedHostOrigins[hostKey] = url
        return builder.build().toString()
    }

    private fun registeredDomain(host: String): String =
        "https://$host".toHttpUrlOrNull()?.topPrivateDomain() ?: host

    private fun isInCooldown(host: String): Boolean {
        val domain = registeredDomain(host)
        val timestamp = cooldownDomains[domain] ?: return false
        if (System.currentTimeMillis() - timestamp >= COOLDOWN_MS) {
            cooldownDomains.remove(domain)
            return false
        }
        return true
    }

    private fun startCooldown(host: String) {
        cooldownDomains[registeredDomain(host)] = System.currentTimeMillis()
    }

    fun onPageStarted(view: ModaFoxWebView, url: String) {
        cachedPageUrl = url
        MediaCaptureStore.updatePageUrl(getTabId(), url)
        exceptionCacheValid = false
        MediaCaptureStore.clearForTab(getTabId())
        if (isActive()) onPageStartedCallback(url)
    }

    fun onPageFinished(view: ModaFoxWebView, url: String) {
        if (url.startsWith("https://", ignoreCase = true)) Uri.parse(url).host?.lowercase()?.let { upgradedHostOrigins.remove(it) }
        cachedPageUrl = url
        MediaCaptureStore.updatePageUrl(getTabId(), url)
        if (url.isNotEmpty()) onTabUrlUpdatedCallback(view, url)
        if (isActive()) onPageFinishedCallback(url) else if (!view.isMediaPlaying) view.evaluateJavascript(TabMediaControl.PAUSE_SCRIPT, null)
    }

    fun doUpdateVisitedHistory(view: ModaFoxWebView, url: String) {
        val changed = cachedPageUrl?.substringBefore('#') != url.substringBefore('#')
        cachedPageUrl = url
        MediaCaptureStore.updatePageUrl(getTabId(), url)
        if (changed) MediaCaptureStore.clearForTab(getTabId())
        onTabUrlUpdatedCallback(view, url)
    }

    fun onNavigationStateChanged(view: ModaFoxWebView) {
        if (isActive()) onNavigationStateChangedCallback()
    }

    fun suppressInitialOpenInApp(url: String) {
        val host = runCatching { Uri.parse(url).host }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return
        startCooldown(host)
    }

    fun shouldOverrideUrlLoading(
        view: ModaFoxWebView,
        uri: Uri,
        isRedirect: Boolean,
        hasUserGesture: Boolean = true,
        isDirectNavigation: Boolean = false
    ): Boolean {
        val scheme = uri.scheme?.lowercase() ?: return true

        if (view.isLocalDocument) {
            if (view.isOwnLocalDocumentUri(uri.toString()) || uri.toString() == "about:blank") return false
            if (scheme != "http" && scheme != "https") return true
        }

        if (scheme == "content" && uri.toString() == view.allowedContentUri) return false

        if (scheme in internalSchemes) return false

        if (scheme == "intent") {
            return handleIntentScheme(view, uri.toString(), hasUserGesture)
        }

        if (scheme != "http" && scheme != "https") {
            return handleCustomScheme(view, uri, hasUserGesture)
        }

        if (onOverrideHttpUrl?.invoke(uri.toString()) == true) {
            return true
        }

        if (scheme == "http") {
            val original = uri.toString()
            val upgraded = upgradeForHttpsOnly(original)
            if (upgraded != original) {
                view.loadUrlDeferred(upgraded)
                return true
            }
        }

        if (!isRedirect && prefs.getBoolean(org.modafox.browser.privacy.PrivacyPrefs.STRIP_TRACKING_PARAMS, org.modafox.browser.privacy.PrivacyPrefs.DEFAULT_STRIP_TRACKING_PARAMS)) {
            val original = uri.toString()
            val cleaned = org.modafox.browser.privacy.TrackingParams.strip(original)
            if (cleaned != original) {
                view.loadUrlDeferred(cleaned)
                return true
            }
        }

        if ((hasUserGesture || isDirectNavigation) && !view.isLocalDocument && tryOpenInApp(view, uri)) return true

        return false
    }

    private fun resolveOpenInAppMode(context: android.content.Context, host: String?): String {
        if (isIncognito()) return SitePermissionActivity.PREF_VALUE_ASK
        if (!host.isNullOrEmpty()) {
            val stored = SitePermissionManager.getState(context, host, SitePermissionDatabase.TYPE_OPEN_IN_APP)
            if (stored == SitePermissionDatabase.STATE_STAY || stored == SitePermissionDatabase.STATE_OPEN || stored == SitePermissionDatabase.STATE_ASK) return stored
        }
        return prefs.getString("site_perm_default_${SitePermissionDatabase.TYPE_OPEN_IN_APP}", SitePermissionActivity.PREF_VALUE_ASK)
            ?: SitePermissionActivity.PREF_VALUE_ASK
    }

    private fun rememberOpenInApp(context: android.content.Context, host: String?, state: String) {
        if (isIncognito() || host.isNullOrEmpty()) return
        SitePermissionManager.setStateAsync(context, host, SitePermissionDatabase.TYPE_OPEN_IN_APP, state)
    }

    private fun launchOrPromptExternalApp(
        view: ModaFoxWebView,
        activity: android.app.Activity,
        intent: Intent,
        resolveInfo: ResolveInfo,
        sourceHost: String,
        pageHost: String?,
        onStayHereFallback: (() -> Unit)? = null
    ) {
        val open: () -> Unit = { try { activity.startActivity(intent) } catch (_: ActivityNotFoundException) {} }
        when (resolveOpenInAppMode(activity, pageHost)) {
            SitePermissionDatabase.STATE_OPEN -> activity.runOnUiThread { open() }
            SitePermissionDatabase.STATE_STAY -> activity.runOnUiThread { onStayHereFallback?.invoke() }
            else -> {
                val pm = activity.packageManager
                val appName = resolveInfo.loadLabel(pm).toString()
                val appIcon = runCatching { resolveInfo.loadIcon(pm) }.getOrNull()
                activity.runOnUiThread {
                    view.pauseTimers()
                    val mainActivity = activity as? org.modafox.browser.browser.MainActivity
                    if (mainActivity != null) {
                        mainActivity.uiState.openInAppRequest?.onReplaced?.invoke()
                        mainActivity.uiState.openInAppRequest = org.modafox.browser.browser.webview.OpenInAppRequest(
                            host = sourceHost,
                            matches = listOf(org.modafox.browser.browser.webview.OpenInAppMatch(appName, appIcon, resolveInfo.activityInfo.packageName)),
                            showRemember = !isIncognito() && !pageHost.isNullOrEmpty(),
                            onStayHere = { remember ->
                                view.resumeTimers()
                                if (remember) rememberOpenInApp(activity, pageHost, SitePermissionDatabase.STATE_STAY)
                                onStayHereFallback?.invoke()
                            },
                            onOpenApp = { _, remember ->
                                view.resumeTimers()
                                if (remember) rememberOpenInApp(activity, pageHost, SitePermissionDatabase.STATE_OPEN)
                                open()
                            },
                            onReplaced = { view.resumeTimers() }
                        )
                    } else if (activity is org.modafox.browser.ui.ConfirmDialogHostActivity) {
                        activity.confirmDialogConfig = org.modafox.browser.ui.listscreen.ConfirmDialogConfig(
                            title = activity.getString(R.string.open_in_app_dialog_title),
                            message = activity.getString(R.string.open_in_app_dialog_message, sourceHost, appName),
                            positiveLabel = activity.getString(R.string.open_in_app_dialog_confirm),
                            negativeLabel = activity.getString(R.string.open_in_app_dialog_stay_here),
                            onPositive = {
                                view.resumeTimers()
                                open()
                            },
                            onNegative = {
                                view.resumeTimers()
                                onStayHereFallback?.invoke()
                            },
                            cancelable = false
                        )
                    } else {
                        view.resumeTimers()
                        onStayHereFallback?.invoke()
                    }
                }
            }
        }
    }

    private fun extractHttpFallbackUrl(intent: Intent): String? {
        val raw = intent.getStringExtra("browser_fallback_url")?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val scheme = runCatching { Uri.parse(raw).scheme?.lowercase() }.getOrNull()
        return if (scheme == "http" || scheme == "https") raw else null
    }

    private fun sanitizeExternalIntent(intent: Intent, ownPackage: String): Boolean {
        val action = intent.action
        if (action != null && action != Intent.ACTION_VIEW) return false
        intent.action = Intent.ACTION_VIEW
        intent.component = null
        intent.selector = null
        intent.clipData = null
        intent.addCategory(Intent.CATEGORY_BROWSABLE)
        val grantFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
            Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
            Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
        intent.flags = (intent.flags and grantFlags.inv()) or Intent.FLAG_ACTIVITY_NEW_TASK
        if (intent.`package`?.equals(ownPackage, ignoreCase = true) == true) return false
        return true
    }

    private fun isSafeExternalResolve(resolveInfo: ResolveInfo?, ownPackage: String): Boolean {
        val info = resolveInfo?.activityInfo ?: return false
        if (!info.exported) return false
        if (info.packageName.equals(ownPackage, ignoreCase = true)) return false
        return true
    }

    private fun handleIntentScheme(view: ModaFoxWebView, uriString: String, hasUserGesture: Boolean): Boolean {
        return try {
            val intent = Intent.parseUri(uriString, Intent.URI_INTENT_SCHEME)
            val fallbackUrl = extractHttpFallbackUrl(intent)
            if (!hasUserGesture) {
                if (fallbackUrl != null) {
                    suppressInitialOpenInApp(fallbackUrl)
                    view.loadUrlDeferred(fallbackUrl)
                }
                return true
            }
            val ownPackage = view.context.packageName
            if (!sanitizeExternalIntent(intent, ownPackage)) {
                if (fallbackUrl != null) {
                    suppressInitialOpenInApp(fallbackUrl)
                    view.loadUrlDeferred(fallbackUrl)
                }
                return true
            }
            val pm = view.context.packageManager
            val resolveInfo = resolveActivityCompat(pm, intent)
            val activity = view.context as? android.app.Activity

            if (isSafeExternalResolve(resolveInfo, ownPackage) && resolveInfo != null && activity != null) {
                val pageHost = view.url?.let { runCatching { Uri.parse(it).host }.getOrNull() }
                val sourceHost = pageHost ?: activity.getString(R.string.open_in_app_dialog_source_fallback)
                val onStayHereFallback: (() -> Unit)? = fallbackUrl?.let { fb ->
                    {
                        suppressInitialOpenInApp(fb)
                        view.loadUrlDeferred(fb)
                    }
                }
                launchOrPromptExternalApp(view, activity, intent, resolveInfo, sourceHost, pageHost, onStayHereFallback)
            } else if (fallbackUrl != null) {
                suppressInitialOpenInApp(fallbackUrl)
                view.loadUrlDeferred(fallbackUrl)
            }
            true
        } catch (_: Exception) {
            true
        }
    }

    private fun handleCustomScheme(view: ModaFoxWebView, uri: Uri, hasUserGesture: Boolean): Boolean {
        if (!hasUserGesture) return true
        val context = view.context
        val ownPackage = context.packageName
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val resolveInfo = resolveActivityCompat(pm, intent)
        val activity = context as? android.app.Activity

        if (isSafeExternalResolve(resolveInfo, ownPackage) && resolveInfo != null && activity != null) {
            val pageHost = view.url?.let { runCatching { Uri.parse(it).host }.getOrNull() }
            val sourceHost = pageHost
                ?: uri.scheme
                ?: activity.getString(R.string.open_in_app_dialog_source_fallback)
            launchOrPromptExternalApp(view, activity, intent, resolveInfo, sourceHost, pageHost)
            return true
        }
        return true
    }

    @Suppress("DEPRECATION")
    private fun resolveActivityCompat(pm: PackageManager, intent: Intent): ResolveInfo? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.resolveActivity(intent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            pm.resolveActivity(intent, 0)
        }
    }

    @Suppress("DEPRECATION")
    private fun queryActivities(pm: PackageManager, intent: Intent): List<ResolveInfo> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            pm.queryIntentActivities(intent, 0)
        }
    }

    private fun cachedBrowserPackages(pm: PackageManager): Set<String> {
        val now = android.os.SystemClock.elapsedRealtime()
        val cached = browserPackagesCache
        if (cached != null && now - browserPackagesCachedAt < BROWSER_PACKAGES_TTL_MS) return cached
        val packages = (
            queryActivities(pm, Intent(Intent.ACTION_VIEW).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
                data = Uri.parse("http://example.com/")
            }) +
            queryActivities(pm, Intent(Intent.ACTION_VIEW).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
                data = Uri.parse("https://example.com/")
            })
        ).map { it.activityInfo.packageName }.toSet()
        browserPackagesCache = packages
        browserPackagesCachedAt = now
        return packages
    }

    fun resolveAppMatches(uri: Uri, context: android.content.Context): List<ResolveInfo> {
        val pm = context.packageManager
        val browserPackages = cachedBrowserPackages(pm)

        return queryActivities(pm, Intent(Intent.ACTION_VIEW, uri).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            addCategory(Intent.CATEGORY_DEFAULT)
        }).filter { ri ->
            val pkg = ri.activityInfo.packageName
            pkg != context.packageName && pkg !in browserPackages
        }
    }

    fun tryOpenInApp(view: ModaFoxWebView, uri: Uri, force: Boolean = false): Boolean {
        val uriStr = uri.toString()
        val host = uri.host ?: uriStr

        if (!force && (!isActive() || isInCooldown(host))) return false

        val context = view.context
        val mode = if (force) SitePermissionActivity.PREF_VALUE_ASK else resolveOpenInAppMode(context, uri.host)
        if (mode == SitePermissionDatabase.STATE_STAY) return false

        val pm = context.packageManager

        val browserPackages = cachedBrowserPackages(pm)

        val appMatches = queryActivities(pm, Intent(Intent.ACTION_VIEW, uri).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            addCategory(Intent.CATEGORY_DEFAULT)
        }).filter { ri ->
            val pkg = ri.activityInfo.packageName
            pkg != context.packageName && pkg !in browserPackages
        }

        if (appMatches.isEmpty()) return false

        val activity = context as? org.modafox.browser.browser.MainActivity ?: return false

        if (mode == SitePermissionDatabase.STATE_OPEN && appMatches.size == 1) {
            val directIntent = Intent(Intent.ACTION_VIEW, uri)
                .setPackage(appMatches[0].activityInfo.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            activity.runOnUiThread {
                try { context.startActivity(directIntent) } catch (_: ActivityNotFoundException) {}
            }
            return true
        }

        val canRemember = !force && !isIncognito() && mode == SitePermissionDatabase.STATE_ASK && !uri.host.isNullOrEmpty()

        activity.runOnUiThread {
            val matches = appMatches.map { ri ->
                org.modafox.browser.browser.webview.OpenInAppMatch(
                    label = ri.loadLabel(pm).toString(),
                    icon = runCatching { ri.loadIcon(pm) }.getOrNull(),
                    packageName = ri.activityInfo.packageName
                )
            }
            activity.uiState.openInAppRequest?.onReplaced?.invoke()
            activity.uiState.openInAppRequest = org.modafox.browser.browser.webview.OpenInAppRequest(
                host = host,
                matches = matches,
                showRemember = canRemember,
                onStayHere = { remember ->
                    if (remember) rememberOpenInApp(context, uri.host, SitePermissionDatabase.STATE_STAY)
                    startCooldown(host)
                    view.loadUrlDeferred(uriStr)
                },
                onOpenApp = { packageName, remember ->
                    if (remember) rememberOpenInApp(context, uri.host, SitePermissionDatabase.STATE_OPEN)
                    val specificIntent = Intent(Intent.ACTION_VIEW, uri)
                        .setPackage(packageName)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    try { context.startActivity(specificIntent) } catch (_: ActivityNotFoundException) {}
                }
            )
        }
        return true
    }

    fun isMediaCaptureEnabled(): Boolean =
        prefs.getBoolean(org.modafox.browser.mediacapture.MEDIA_CAPTURE_ENABLED_PREF, true)

    fun onMediaObserved(request: ModaFoxRequest, pageUrl: String?) {
        if (isMediaCaptureEnabled()) {
            MediaCaptureDetector.onRequestObserved(getTabId(), pageUrl ?: cachedPageUrl, request)
        }
    }

    fun onPageMediaFound(message: org.json.JSONObject) {
        if (!isMediaCaptureEnabled()) return
        val items = message.optJSONArray("items") ?: return
        val candidates = (0 until minOf(items.length(), 200)).mapNotNull { index ->
            val item = items.optJSONObject(index) ?: return@mapNotNull null
            val url = item.optString("u").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            org.modafox.browser.mediacapture.PageMediaCandidate(
                url = url,
                label = item.optString("l").takeIf { it.isNotBlank() },
                language = item.optString("g").takeIf { it.isNotBlank() }
            )
        }
        if (candidates.isEmpty()) return
        MediaCaptureDetector.onPageMediaFound(
            getTabId(),
            MediaCaptureStore.pageUrlFor(getTabId()) ?: cachedPageUrl,
            message.optString("f").takeIf { it.isNotBlank() },
            message.optString("ua").takeIf { it.isNotBlank() },
            candidates
        )
    }

    fun onAuthRequest(
        view: ModaFoxWebView,
        host: String,
        realm: String?,
        onSignIn: (String, String) -> Unit,
        onCancel: () -> Unit
    ) {
        if (!isActive()) {
            onCancel()
            return
        }
        val isSecure = view.url?.startsWith("http://", ignoreCase = true) != true
        onHttpAuthRequest(
            HttpAuthRequest(
                host = host,
                realm = realm.orEmpty(),
                isSecure = isSecure,
                onSignIn = onSignIn,
                onCancel = onCancel
            )
        )
    }

    fun onReceivedError(view: ModaFoxWebView, uri: Uri, isHostLookup: Boolean): Boolean {
        val hostKey = uri.host?.lowercase() ?: return false
        val origin = upgradedHostOrigins.remove(hostKey) ?: return false
        if (isHostLookup) return false
        onHttpsOnlyBlocked(
            HttpsOnlyRequest(
                host = hostKey,
                onProceed = {
                    allowedHttpHosts.add(hostKey)
                    suppressInitialOpenInApp(origin)
                    view.loadUrlDeferred(origin)
                },
                onCancel = {}
            )
        )
        return true
    }
}
