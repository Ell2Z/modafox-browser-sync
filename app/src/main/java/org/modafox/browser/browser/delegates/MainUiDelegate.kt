package org.modafox.browser.browser.delegates
import androidx.compose.ui.graphics.toArgb
import org.modafox.browser.browser.find.findSuggestionFor
import org.modafox.browser.browser.webview.ModaFoxWebView
import org.modafox.browser.browser.webview.ModaFoxGecko
import org.modafox.browser.browser.home.isModaFoxHomeUrl
import org.modafox.browser.ui.theme.ThemeMode
import org.modafox.browser.browser.*
import org.modafox.browser.browser.suggestions.PREF_SUGGESTIONS_SHOW_BOOKMARKS
import org.modafox.browser.browser.suggestions.PREF_SUGGESTIONS_SHOW_HISTORY
import org.modafox.browser.browser.suggestions.PREF_SUGGESTIONS_SHOW_TABS
import org.modafox.browser.browser.suggestions.SUGGESTIONS_HISTORY_LIMIT_DEFAULT
import org.modafox.browser.browser.suggestions.SUGGESTIONS_BOOKMARK_LIMIT_DEFAULT
import org.modafox.browser.browser.suggestions.SuggestionFetcher
import org.modafox.browser.browser.webview.loadJsAsset
import android.content.Context
import android.util.TypedValue
import android.widget.Toast
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.DataInputStream
import java.net.IDN
import org.modafox.browser.R
import org.modafox.browser.bookmarks.Bookmark
import org.modafox.browser.bookmarks.BookmarkManager
import org.modafox.browser.history.HistoryItem
import org.modafox.browser.history.SearchHistoryManager

private const val SUGGESTION_TAB_LIMIT = 3
private val IPV4_HOST_REGEX = Regex("""^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$""")

internal fun MainActivity.applyAddressBarPosition() {
    val raw = prefs.getString("address_bar_position", "top") ?: "top"
    val position = if (raw == "bottom") "bottom" else "top"
    if (raw != position) {
        prefs.edit().putString("address_bar_position", position).apply()
    }
    uiState.addressBarPosition = if (position == "bottom") AddressBarPosition.BOTTOM else AddressBarPosition.TOP
    uiState.topBarFraction = 0f
    uiState.bottomBarFraction = 0f
    uiState.topBarFullHeightPx = 0
    uiState.bottomBarFullHeightPx = 0
    updateMainContentInsets()
}

private fun MainActivity.ensureSuggestionsWorker(): android.os.Handler {
    suggestionsBgHandler?.let { return it }
    if (suggestionFetcher == null) suggestionFetcher = SuggestionFetcher()
    val bgThread = suggestionsBgThread ?: android.os.HandlerThread("ModaFoxSuggestions").also {
        it.start()
        suggestionsBgThread = it
    }
    return android.os.Handler(bgThread.looper).also { suggestionsBgHandler = it }
}

private fun suggestionHost(url: String): String =
    runCatching { android.net.Uri.parse(url).host.orEmpty().removePrefix("www.") }.getOrDefault("")

private fun isWebAddress(text: String): Boolean = text.startsWith("http://") || text.startsWith("https://")

private fun cleanHistory(history: List<HistoryItem>, query: String, limit: Int): List<HistoryItem> {
    val typed = query.trim()
    val seen = mutableSetOf<String>()
    return history.filter {
        val web = isWebAddress(it.query)
        if (!web && typed.isNotEmpty() && it.query.trim().equals(typed, ignoreCase = true)) return@filter false
        val key = if (web && it.title.isNotBlank()) "${it.title.trim().lowercase()}|${suggestionHost(it.query)}" else it.query.lowercase()
        seen.add(key)
    }.take(limit)
}

private fun matchingTabs(tabs: List<SuggestionItem>, query: String): List<SuggestionItem> {
    val typed = query.trim()
    if (typed.isEmpty()) return emptyList()
    return tabs.filter {
        it.displayText.contains(typed, ignoreCase = true) || it.query.removePrefix("https://").removePrefix("http://").contains(typed, ignoreCase = true)
    }.take(SUGGESTION_TAB_LIMIT)
}

private fun combineSuggestions(
    tabs: List<SuggestionItem>,
    bookmarks: List<Bookmark>,
    history: List<HistoryItem>,
    suggestions: List<String>
): List<SuggestionItem> {
    val seenUrls = mutableSetOf<String>()
    val items = mutableListOf<SuggestionItem>()
    tabs.forEach {
        if (seenUrls.add(it.query)) items.add(it)
    }
    bookmarks.forEach {
        if (seenUrls.add(it.url)) items.add(SuggestionItem(it.url, it.title.ifBlank { it.url }, SuggestionType.BOOKMARK))
    }
    history.forEach {
        if (seenUrls.add(it.query)) {
            items.add(SuggestionItem(it.query, it.title.ifBlank { it.query }, SuggestionType.HISTORY))
        }
    }
    val seenQueries = items.filter { !isWebAddress(it.query) }.mapTo(mutableSetOf()) { it.query.trim().lowercase() }
    suggestions.forEach {
        if (seenUrls.add(it) && seenQueries.add(it.trim().lowercase())) {
            items.add(SuggestionItem(it, it, SuggestionType.SUGGESTION))
        }
    }
    return items
}

internal fun MainActivity.openSearchOverlay(isBottom: Boolean, initialText: String = "") {
    uiState.find.voicePending = false
    uiState.searchOverlayOpenInNewTab = false
    uiState.searchOverlayIsBottom = isBottom
    uiState.searchOverlayOpen = true
    onSearchQueryChanged(initialText)
}

internal fun MainActivity.openSearchOverlayForNewTab(isBottom: Boolean, isIncognito: Boolean) {
    uiState.find.voicePending = false
    uiState.searchOverlayOpenInNewTab = true
    uiState.searchOverlayNewTabIncognito = isIncognito
    uiState.searchOverlayIsBottom = isBottom
    uiState.searchOverlayOpen = true
    onSearchQueryChanged("")
}

private fun android.content.ClipDescription.hasClipboardTextMime(): Boolean =
    hasMimeType(android.content.ClipDescription.MIMETYPE_TEXT_PLAIN) ||
        hasMimeType(android.content.ClipDescription.MIMETYPE_TEXT_HTML) ||
        hasMimeType(android.content.ClipDescription.MIMETYPE_TEXT_URILIST)

internal fun MainActivity.clipboardHasText(): Boolean {
    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
    if (!clipboard.hasPrimaryClip()) return false
    val description = clipboard.primaryClipDescription ?: return false
    return description.hasClipboardTextMime()
}

internal fun MainActivity.clipboardSuggestionState(): ClipboardSuggestionState {
    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
    if (!clipboard.hasPrimaryClip()) return ClipboardSuggestionState()
    val description = clipboard.primaryClipDescription ?: return ClipboardSuggestionState()
    if (!description.hasClipboardTextMime()) return ClipboardSuggestionState()
    // Suppress password-manager / OTP clips flagged sensitive by Android 13+.
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
        description.extras?.getBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, false) == true
    ) {
        return ClipboardSuggestionState()
    }
    var pending = false
    val kind = when {
        description.hasMimeType(android.content.ClipDescription.MIMETYPE_TEXT_URILIST) -> ClipboardKind.LINK
        android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S -> when (description.classificationStatus) {
            android.content.ClipDescription.CLASSIFICATION_COMPLETE ->
                if (description.getConfidenceScore(android.view.textclassifier.TextClassifier.TYPE_URL) >= 0.5f) {
                    ClipboardKind.LINK
                } else {
                    ClipboardKind.TEXT
                }
            android.content.ClipDescription.CLASSIFICATION_NOT_COMPLETE -> {
                pending = true
                ClipboardKind.UNKNOWN
            }
            else -> ClipboardKind.UNKNOWN
        }
        else -> ClipboardKind.UNKNOWN
    }
    return ClipboardSuggestionState(
        available = true,
        kind = kind,
        timestamp = description.timestamp,
        pendingClassification = pending
    )
}

internal fun MainActivity.isClipboardTextUrl(text: String): Boolean {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return false
    return formatUrl(trimmed) != getSearchQueryUrl(trimmed)
}

internal fun MainActivity.clipboardText(): String? {
    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
    val clip = clipboard.primaryClip ?: return null
    if (clip.itemCount == 0) return null
    return clip.getItemAt(0).coerceToText(this)?.toString()
        ?.replace(Regex("\\s*[\\r\\n]+\\s*"), " ")
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
}

internal fun MainActivity.pasteIntoSearch(isBottom: Boolean) {
    val text = clipboardText() ?: return
    uiState.searchOverlayOpenInNewTab = false
    uiState.searchOverlayIsBottom = isBottom
    uiState.searchOverlayOpen = true
    onSearchQueryChanged(text)
}

internal fun MainActivity.pasteAndGo(isBottom: Boolean) {
    val text = clipboardText() ?: return
    uiState.searchOverlayIsBottom = isBottom
    onSearchSubmitted(text)
}

internal fun MainActivity.closeSearchOverlay() {
    val wasNewTab = uiState.searchOverlayOpenInNewTab
    val newTabIncognito = uiState.searchOverlayNewTabIncognito
    uiState.searchOverlayOpen = false
    uiState.searchOverlayOpenInNewTab = false
    suggestionFetcher?.cancel()
    lastOnlineSuggestions = emptyList()
    uiState.suggestions = emptyList()
    if (wasNewTab && tabManager.previews().isEmpty()) {
        if (newTabIncognito) onNewIncognitoTab() else onNewTab()
    } else {
        updateAddressBar(tabManager.activeTab?.url ?: "")
    }
}

internal fun MainActivity.onSearchQueryChanged(query: String, suppressOnlineSuggestions: Boolean = false) {
    uiState.searchQuery = query
    val bgHandler = ensureSuggestionsWorker()
    val activeTab = tabManager.activeTab
    val effectiveIncognito = if (uiState.searchOverlayOpenInNewTab) uiState.searchOverlayNewTabIncognito else activeTab?.isIncognito == true
    val openTabs = if (prefs.getBoolean(PREF_SUGGESTIONS_SHOW_TABS, true)) {
        tabManager.tabs
            .filter {
                (uiState.searchOverlayOpenInNewTab || it !== activeTab) &&
                    it.isIncognito == effectiveIncognito &&
                    !tabManager.isGhostTab(it) &&
                    isWebAddress(it.url)
            }
            .map { SuggestionItem(it.url, it.title.ifBlank { it.url }, SuggestionType.TAB, it.id) }
    } else emptyList()
    val findItems = if (uiState.searchOverlayOpenInNewTab) emptyList() else findSuggestionFor(query)
    bgHandler.removeCallbacksAndMessages(null)
    bgHandler.post {
        val isIncognito = effectiveIncognito
        val incognitoHistoryAllowed = prefs.getBoolean("incognito_search_history_enabled", false)
        val historyAllowed = prefs.getBoolean(PREF_SUGGESTIONS_SHOW_HISTORY, true) && (!isIncognito || incognitoHistoryAllowed)
        val bookmarksAllowed = prefs.getBoolean(PREF_SUGGESTIONS_SHOW_BOOKMARKS, true)
        val historyLimit = SUGGESTIONS_HISTORY_LIMIT_DEFAULT
        val bookmarkLimit = SUGGESTIONS_BOOKMARK_LIMIT_DEFAULT
        if (query.isBlank()) {
            suggestionFetcher?.cancel()
            lastOnlineSuggestions = emptyList()
            val history = if (historyAllowed) cleanHistory(SearchHistoryManager.getRecent(this), query, historyLimit) else emptyList()
            val bookmarks = if (bookmarksAllowed) BookmarkManager.getAll(this).take(bookmarkLimit) else emptyList()
            runOnUiThread { uiState.suggestions = combineSuggestions(emptyList(), bookmarks, history, emptyList()) }
            return@post
        }
        val suggestionsApi = org.modafox.browser.browser.searchSuggestionsApiFor(prefs, isIncognito)
        val onlineBlocked = suppressOnlineSuggestions || suggestionsApi == "off"
        if (onlineBlocked) {
            suggestionFetcher?.cancel()
            lastOnlineSuggestions = emptyList()
        }
        val history = if (historyAllowed) cleanHistory(SearchHistoryManager.search(this, query), query, historyLimit) else emptyList()
        val bookmarks = if (bookmarksAllowed) BookmarkManager.search(this, query).take(bookmarkLimit) else emptyList()
        val tabs = matchingTabs(openTabs, query)
        runOnUiThread { uiState.suggestions = findItems + combineSuggestions(tabs, bookmarks, history, lastOnlineSuggestions) }
        if (onlineBlocked) return@post
        val customSuggestionsUrl = if (isCustomEngineKey(suggestionsApi)) {
            suggestionsQueryUrlFor(prefs, suggestionsApi, android.net.Uri.encode(query))
        } else null
        if (isCustomEngineKey(suggestionsApi) && customSuggestionsUrl == null) {
            suggestionFetcher?.cancel()
            if (lastOnlineSuggestions.isNotEmpty()) {
                lastOnlineSuggestions = emptyList()
                runOnUiThread { uiState.suggestions = findItems + combineSuggestions(tabs, bookmarks, history, emptyList()) }
            }
            return@post
        }
        suggestionFetcher?.fetch(query, suggestionsApi, customSuggestionsUrl) { suggestions ->
            lastOnlineSuggestions = suggestions
            runOnUiThread { uiState.suggestions = findItems + combineSuggestions(tabs, bookmarks, history, suggestions) }
        }
    }
}

internal fun MainActivity.onSuggestionHistoryDelete(query: String) {
    deleteSuggestionHistory(query)
}

private fun MainActivity.deleteSuggestionHistory(query: String) {
    val bgHandler = ensureSuggestionsWorker()
    val profileId = activeProfileId()
    bgHandler.post {
        SearchHistoryManager.delete(this, query)
        org.modafox.browser.tabs.TabSessionManager.deleteClosedMatching(this, setOf(query), profileId)
        runOnUiThread { if (uiState.searchOverlayOpen) onSearchQueryChanged(uiState.searchQuery) }
    }
}

internal fun MainActivity.onSuggestionTabChosen(tabId: String) {
    closeSearchOverlay()
    focusTabById(tabId)
}

internal fun MainActivity.onBookmarkletSuggestionChosen(scriptUrl: String) {
    closeSearchOverlay()
    runBookmarkletOnActiveTab(scriptUrl)
}

internal fun MainActivity.onSearchSubmitted(
    input: String,
    engine: String? = null,
    shortcut: SearchShortcut? = null
) {
    val trimmed = input.trim()
    if (trimmed.isEmpty()) return
    val matchedShortcut = shortcut ?: if (engine == null) matchShortcutOnSubmit(prefs, trimmed)?.first else null
    val resolvedQuery = if (shortcut == null && matchedShortcut != null) {
        matchShortcutOnSubmit(prefs, trimmed)?.second ?: trimmed
    } else trimmed
    val target = when {
        matchedShortcut != null -> matchedShortcut.buildUrl(android.net.Uri.encode(resolvedQuery))
        engine != null && formatUrl(trimmed) == getSearchQueryUrl(trimmed) -> getSearchQueryUrl(trimmed, engine = engine)
        else -> trimmed
    }
    val formatted = formatUrl(target)
    val openInNewTab = uiState.searchOverlayOpenInNewTab
    val newTabIncognito = uiState.searchOverlayNewTabIncognito
    uiState.searchOverlayOpen = false
    uiState.searchOverlayOpenInNewTab = false
    suggestionFetcher?.cancel()
    lastOnlineSuggestions = emptyList()
    uiState.suggestions = emptyList()
    val isIncognito = if (openInNewTab) newTabIncognito else tabManager.activeTab?.isIncognito == true
    if (!isIncognito) {
        val appContext = applicationContext
        ModaFoxGecko.io.execute { SearchHistoryManager.add(appContext, resolvedQuery) }
    }
    if (openInNewTab) {
        openNewTab(isIncognito = newTabIncognito, url = formatted)
        hideKeyboardOnly()
    } else {
        setAddressBarText(formatted, isBottom = uiState.searchOverlayIsBottom)
        loadUrl(target)
    }
}

internal fun MainActivity.onSuggestionChosen(query: String) {
    val formatted = formatUrl(query)
    val openInNewTab = uiState.searchOverlayOpenInNewTab
    val newTabIncognito = uiState.searchOverlayNewTabIncognito
    uiState.searchOverlayOpen = false
    uiState.searchOverlayOpenInNewTab = false
    suggestionFetcher?.cancel()
    lastOnlineSuggestions = emptyList()
    uiState.suggestions = emptyList()
    val isIncognito = if (openInNewTab) newTabIncognito else tabManager.activeTab?.isIncognito == true
    if (!isIncognito) {
        val appContext = applicationContext
        ModaFoxGecko.io.execute { SearchHistoryManager.add(appContext, query) }
    }
    if (openInNewTab) {
        openNewTab(isIncognito = newTabIncognito, url = formatted)
        hideKeyboardOnly()
    } else {
        setAddressBarText(formatted, isBottom = uiState.searchOverlayIsBottom)
        loadUrl(query)
    }
}

private fun isSecureAddress(url: String): Boolean = url.startsWith("https://")

private fun MainActivity.setAddressBarText(formatted: String, isBottom: Boolean) {
    val secure = isSecureAddress(formatted)
    if (isBottom) {
        uiState.addressBarTextBottom = formatted
        uiState.addressBarSecureBottom = secure
    } else {
        uiState.addressBarTextTop = formatted
        uiState.addressBarSecureTop = secure
    }
}

internal fun MainActivity.navGoBack() { tabManager.activeTab?.webView?.let { if (it.canGoBack()) it.goBack() } }
internal fun MainActivity.navGoForward() { tabManager.activeTab?.webView?.let { if (it.canGoForward()) it.goForward() } }
internal fun MainActivity.navGoToHistoryIndex(index: Int) { tabManager.activeTab?.webView?.goToHistoryIndex(index) }
internal fun MainActivity.navGoHome() { loadUrl(getHomepageUrl()) }
internal fun MainActivity.navRefreshOrStop() {
    tabManager.activeTab?.let { tab ->
        if (uiState.isPageLoading) {
            tab.webView.stopLoading()
            onPageFinished(tab.webView.url ?: "")
        } else {
            reloadTabWithDesktopSync(tab, bypassCache = true)
        }
    }
}
internal fun MainActivity.navToggleBookmark() {
    val url = tabManager.activeTab?.webView?.url?.takeUnless { isModaFoxHomeUrl(it) } ?: return
    val title = tabManager.activeTab?.title ?: url
    if (BookmarkManager.isBookmarked(this, url)) {
        BookmarkManager.remove(this, url)
        updateBookmarkIcon()
    } else {
        uiState.pendingBookmarkUrl = url
        uiState.pendingBookmarkTitle = title
        Thread {
            val tree = org.modafox.browser.bookmarks.buildFolderTree(BookmarkManager.getAllFoldersFlat(this))
            runOnUiThread {
                uiState.bookmarkFolderTree = tree
                uiState.bookmarkFolderDialogOpen = true
            }
        }.start()
    }
}

internal fun MainActivity.confirmPendingBookmark(folderId: Long?) {
    val url = uiState.pendingBookmarkUrl
    val title = uiState.pendingBookmarkTitle
    uiState.bookmarkFolderDialogOpen = false
    if (url.isEmpty()) return
    Thread {
        BookmarkManager.add(this, Bookmark(url = url, title = title, folderId = folderId))
        runOnUiThread { updateBookmarkIcon() }
    }.start()
}

internal fun MainActivity.dismissBookmarkFolderDialog() {
    uiState.bookmarkFolderDialogOpen = false
}

internal fun MainActivity.loadUrl(input: String) {
    val tab = tabManager.activeTab ?: return
    val url = prepareTabUrlForDesktopMode(tab, formatUrl(input))
    val wv = tab.webView
    if (isModaFoxHomeUrl(url)) {
        tab.url = url
        uiState.isHomePage = true
    } else if (!uiState.isHomePage) {
        tab.url = url
    }
    val headers = buildRequestHeaders(url)
    if (headers != null) wv.loadUrl(url, headers) else wv.loadUrl(url)
    hideKeyboardOnly()
}

internal fun MainActivity.formatUrl(input: String): String {
    val t = input.trim()
    if (t.equals("about:config", ignoreCase = true) && prefs.getBoolean("about_config_enabled", false)) {
        return "about:config"
    }
    return classifyNavigableAddress(t) ?: getSearchQueryUrl(t)
}

/** Resolves explicit URLs, hosts/ports, and known public domains; returns null for search queries. */
internal fun classifyNavigableAddress(t: String): String? {
    if (t.isEmpty() || t.any { it.isWhitespace() }) return null
    val lower = t.lowercase()
    if (lower.startsWith("moz-extension://")) {
        return if (t.length > "moz-extension://".length) {
            "moz-extension://" + t.substring("moz-extension://".length)
        } else {
            null
        }
    }
    if (lower.startsWith("http://") || lower.startsWith("https://")) {
        val parsed = t.toHttpUrlOrNull() ?: return null
        if (parsed.host.isBlank() || parsed.port !in 1..65535) return null
        val schemeEnd = t.indexOf("://")
        return lower.substring(0, schemeEnd) + t.substring(schemeEnd)
    }
    val authority = t.substringBefore('/').substringBefore('?').substringBefore('#')
    if (authority.isEmpty() || '@' in authority) return null

    val parsed = "https://$t".toHttpUrlOrNull() ?: return null
    if (parsed.port !in 1..65535) return null

    val rawHost = rawAuthorityHost(authority) ?: return null
    val isLocalOrIp = rawHost.equals("localhost", ignoreCase = true) ||
        isValidIpv4Host(rawHost) ||
        (rawHost.startsWith("[") && rawHost.endsWith("]") && ':' in parsed.host)
    if (isLocalOrIp) return "http://$t"

    return if (isKnownPublicDomain(parsed, t)) "https://$t" else null
}

private fun isKnownPublicDomain(parsed: HttpUrl, rawInput: String): Boolean {
    if (parsed.topPrivateDomain() == null) return false
    val rawTld = parsed.host.substringAfterLast('.', missingDelimiterValue = "").lowercase()
    if (rawTld.length < 2 || rawTld.all { it.isDigit() }) return false
    val unicodeTld = IDN.toUnicode(rawTld).lowercase()
    val tlds = KnownPublicTlds.current() ?: return true
    return unicodeTld in tlds || rawTld in tlds || '/' in rawInput
}

internal object KnownPublicTlds {
    @Volatile
    private var tlds: Set<String>? = null
    @Volatile
    private var prewarmed = false

    fun current(): Set<String>? = tlds

    fun prewarm(context: Context) {
        if (tlds != null || prewarmed) return
        prewarmed = true
        val appContext = context.applicationContext
        ModaFoxGecko.io.execute {
            if (tlds != null) return@execute
            try {
                appContext.assets.open("PublicSuffixDatabase.list").use { stream ->
                    DataInputStream(stream).use { input ->
                        val sectionLen = input.readInt()
                        if (sectionLen !in 1..(2 * 1024 * 1024)) return@execute
                        val bytes = ByteArray(sectionLen)
                        input.readFully(bytes)
                        val parsedSet = HashSet<String>(2048)
                        String(bytes, Charsets.UTF_8).lineSequence().forEach { rule ->
                            if (rule.isEmpty() || rule == "*") return@forEach
                            val dot = rule.lastIndexOf('.')
                            val root = if (dot >= 0) rule.substring(dot + 1) else rule
                            if (root.isNotEmpty() && root != "*") {
                                parsedSet.add(root.lowercase())
                            }
                        }
                        tlds = parsedSet
                    }
                }
            } catch (_: Exception) {
            }
        }
    }
}

private fun rawAuthorityHost(authority: String): String? {
    if (!authority.startsWith("[")) return authority.substringBefore(':')
    val close = authority.indexOf(']')
    return if (close > 1) authority.substring(0, close + 1) else null
}

private fun isValidIpv4Host(host: String): Boolean {
    val match = IPV4_HOST_REGEX.matchEntire(host) ?: return false
    return match.groupValues.drop(1).all { octet -> (octet.toIntOrNull() ?: 256) <= 255 }
}

internal fun MainActivity.updateAddressBar(url: String) {
    val isHome = isModaFoxHomeUrl(url)
    uiState.isHomePage = isHome
    if (uiState.searchOverlayOpen) return
    val shown = if (isHome) "" else url
    val secure = isSecureAddress(shown)
    uiState.addressBarTextTop = shown
    uiState.addressBarSecureTop = secure
    uiState.addressBarTextBottom = shown
    uiState.addressBarSecureBottom = secure
}

internal fun MainActivity.onTabUrlUpdated(webView: ModaFoxWebView, url: String) {
    val tab = tabManager.tabs.find { it.webView === webView }
    tab?.url = url
    if (tab != null) {
        org.modafox.browser.browser.devtools.DevToolsController.onLocationChanged(tab.id, url)
    }
    if (tabManager.activeTab?.webView === webView) {
        if (!uiState.searchOverlayOpen) updateAddressBar(url)
        updateBookmarkIcon()
    }
    if (uiState.tabStrip != null) refreshTabStrip()
    maybeOfferMegaDownload(webView, url)
}

internal fun MainActivity.onPageStarted(url: String) {
    swipeRefreshView.isRefreshing = false
    uiState.video.candidate = null
    updateAddressBar(url)
    if (isModaFoxHomeUrl(url)) {
        uiState.isPageLoading = false
        uiState.pageLoadProgress = 100
    } else {
        uiState.isPageLoading = true
        uiState.pageLoadProgress = 0
    }
    updateNavigationState()
    if (hasWebBottomNav) {
        hasWebBottomNav = false
        animateBottomBarTo(0f, animated = true)
    }


    if (url.startsWith("http") && !isModaFoxHomeUrl(url)) {
        if (url == autoDesktopPendingReload) {
            autoDesktopPendingReload = null
        } else {
            autoDesktopPendingReload = null
            val activeTab = tabManager.activeTab
            if (activeTab != null && syncDesktopModeForUrl(url, activeTab)) {
                val wv = activeTab.webView
                val targetUrl = if (activeTab.isDesktopMode) {
                    activeTab.preDesktopUrl = url
                    org.modafox.browser.util.stripMobileSubdomain(url)
                } else {
                    val savedPreDesktop = activeTab.preDesktopUrl
                    activeTab.preDesktopUrl = null
                    if (savedPreDesktop != null && org.modafox.browser.util.matchesPreDesktopUrl(savedPreDesktop, url)) {
                        savedPreDesktop
                    } else {
                        url
                    }
                }
                if (activeTab.isDesktopMode && targetUrl != url) {
                    val defaultDesktop = org.modafox.browser.settings.desktopmode.DesktopModeActivity.isAutoLargeScreenEnabled(this, prefs)
                    activeTab.desktopModeHost = if (activeTab.isDesktopMode != defaultDesktop) {
                        runCatching { android.net.Uri.parse(targetUrl).host }.getOrNull()?.takeIf { it.isNotEmpty() }
                    } else null
                }
                autoDesktopPendingReload = targetUrl
                wv.stopLoading()
                wv.webViewClient?.suppressInitialOpenInApp(targetUrl)
                wv.loadUrl(targetUrl, bypassCache = true)
            }
        }
    }
}

internal fun MainActivity.onPageFinished(url: String) {
    swipeRefreshView.isRefreshing = false
    updateAddressBar(url)
    uiState.isPageLoading = false
    updateNavigationState()
    tabManager.activeTab?.webView?.let { wv ->
        ensureVideoTakeover(wv)
    }
    nestedScrollActive = false
    canvasTouchActive = false
    updateBookmarkIcon()

    tabManager.activeTab?.let { tab ->
        if (isModaFoxHomeUrl(url)) {
            org.modafox.browser.tabs.TabThumbnailCache.evict(this, tab.id)
        } else {
            org.modafox.browser.tabs.TabThumbnailCache.capture(tab.id, tab.webView, tab.isIncognito)
            if (tab.pendingReaderMode && url.startsWith("http")) {
                tab.pendingReaderMode = false
                onMenuReaderMode()
            }
        }
    }

    val activeTab = tabManager.activeTab
    if (activeTab?.isIncognito != true && url.startsWith("http") && !isModaFoxHomeUrl(url) && !SearchHistoryManager.isSearchEngineUrl(applicationContext, url)) {
        val title = activeTab?.webView?.title ?: ""
        val appContext = applicationContext
        ModaFoxGecko.io.execute {
            SearchHistoryManager.add(appContext, url, title)
            if (BookmarkManager.isBookmarked(appContext, url)) {
                BookmarkManager.updateLastVisit(appContext, url)
            }
        }
    }
}

internal fun MainActivity.onProgressChanged(progress: Int) {
    uiState.pageLoadProgress = progress
    uiState.isPageLoading = progress < 100
}

internal fun MainActivity.resetProgressBar() {
    uiState.pageLoadProgress = 0
    uiState.isPageLoading = false
}

internal fun MainActivity.updateBookmarkIcon() {
    val url = tabManager.activeTab?.webView?.url
        ?.takeIf { !isModaFoxHomeUrl(it) && (it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)) }
        ?: ""
    uiState.hasActiveUrl = url.isNotEmpty()
    if (url.isEmpty()) {
        uiState.isBookmarked = false
        return
    }
    val cached = BookmarkManager.isBookmarkedCached(this, url)
    if (cached != null) {
        uiState.isBookmarked = cached
        return
    }
    val appContext = applicationContext
    ModaFoxGecko.io.execute {
        val bookmarked = BookmarkManager.isBookmarked(appContext, url)
        runOnUiThread {
            if (!isFinishing && !isDestroyed && tabManager.activeTab?.webView?.url == url) {
                uiState.isBookmarked = bookmarked
            }
        }
    }
}

internal fun MainActivity.updateNavigationState() {
    val wv = tabManager.activeTab?.webView
    uiState.canGoBack = wv?.canGoBack() == true
    uiState.canGoForward = wv?.canGoForward() == true
}

internal fun MainActivity.updateTabCount() {
    val activeIncognito = tabManager.activeTab?.isIncognito ?: uiState.isIncognito
    val pendingNormalCount = if (!activeIncognito) {
        val pending = deferredTabRestore
        pending?.allSavedTabs?.count { saved ->
            saved.tabId != pending.skipTabId && tabManager.tabs.none { it.id == saved.tabId }
        } ?: 0
    } else 0
    val count = tabManager.previews().count { it.isIncognito == activeIncognito } + pendingNormalCount
    uiState.tabCountText = if (count > 99) ":D" else count.toString()
    val activeTabId = tabManager.activeTab?.id
    org.modafox.browser.privacy.BrowsingDataCleaner.openTabs = tabManager.tabs
        .filter { !tabManager.isGhostTab(it) }
        .map { org.modafox.browser.privacy.OpenTabSnapshot(it.url, it.lastActiveAt, it.id == activeTabId) }
    val anyIncognito = tabManager.tabs.any { it.isIncognito }
    if (!anyIncognito) desktopModeIncognitoOverrides.clear()
    uiState.hasIncognitoTabs = anyIncognito
    org.modafox.browser.privacy.IncognitoNotification.sync(this, anyIncognito)
    refreshTabGroupBar()
    refreshTabStrip()
}

internal fun MainActivity.updateIncognitoState(isIncognito: Boolean) {
    uiState.isIncognito = isIncognito
    org.modafox.browser.privacy.PrivacyGuard.refreshScreenGuard(this)
}

internal fun MainActivity.updateMediaCaptureEnabledState() {
    uiState.isMediaCaptureEnabled = prefs.getBoolean(
        org.modafox.browser.mediacapture.MEDIA_CAPTURE_ENABLED_PREF, true
    )
}

internal fun MainActivity.updateToolbarLayout() {
    uiState.toolbarLayout = org.modafox.browser.browser.toolbar.ToolbarCustomizationStore.read(prefs)
}

internal fun MainActivity.updateHomeButtonState() {
    uiState.showHomeButton = prefs.getBoolean("show_home_button", true)
}

internal fun MainActivity.updateSwipeRefreshColors(isIncognito: Boolean) {
    val chrome = org.modafox.browser.ui.theme.resolveThemeChrome(
        this,
        if (org.modafox.browser.ui.theme.ThemeMode.isLight(prefs.getString("app_theme", "system") ?: "system")) "light" else "dark",
        prefs.getString("accent_color", "material_you") ?: "material_you",
        prefs.getString("surface_intensity", "soft_tint") ?: "soft_tint"
    )
    swipeRefreshView.setProgressBackgroundColorSchemeColor(chrome.cardBackground)
    swipeRefreshView.setColorSchemeColors(chrome.primary)
}

private fun MainActivity.hideKeyboardOnly() {
    if (uiState.searchOverlayOpen) closeSearchOverlay()
    val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
    imm.hideSoftInputFromWindow(window.decorView.windowToken, 0)
}

internal fun MainActivity.handleVoiceSearchTap() {
    val intent = android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL,
            android.speech.RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH)
    }
    runCatching { voiceSearchLauncher.launch(intent) }.onFailure {
        Toast.makeText(this, getString(R.string.voice_search_not_available), Toast.LENGTH_SHORT).show()
    }
}

internal fun MainActivity.handleQrScanTap() {
    if (!packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_CAMERA_ANY)) {
        Toast.makeText(this, R.string.qr_scanner_unavailable, Toast.LENGTH_SHORT).show()
        return
    }
    requestGeckoAndroidPermissions(arrayOf(android.Manifest.permission.CAMERA)) { granted ->
        if (granted) {
            uiState.qrScannerOpen = true
        } else {
            Toast.makeText(this, R.string.qr_scanner_camera_permission_denied, Toast.LENGTH_SHORT).show()
        }
    }
}

internal fun MainActivity.handleQrScanResult(decoded: String) {
    val cleaned = decoded.replace(Regex("\\s*[\\r\\n]+\\s*"), " ").trim()
    if (cleaned.isEmpty()) return
    if (!hasBlockedExternalScheme(cleaned) && classifyNavigableAddress(cleaned) != null) {
        onSearchSubmitted(cleaned)
    } else {
        if (!uiState.searchOverlayOpen) {
            openSearchOverlay(isBottom = uiState.addressBarPosition == AddressBarPosition.BOTTOM)
        }
        uiState.pendingQrSearchText = cleaned
        onSearchQueryChanged(cleaned)
    }
}
