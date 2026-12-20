package org.modafox.browser.browser.delegates
import org.modafox.browser.browser.webview.*
import org.modafox.browser.browser.sheets.*
import org.modafox.browser.browser.MainActivity

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import org.modafox.browser.R

private class LongPressHit {
    var gecko: ContextMenuInfo? = null
    var geckoSeen = false
    var scriptSeen = false
    var scriptAt = 0L
    var image = ""
    var alt = ""
    var link = ""
}

private val longPressHits = java.util.WeakHashMap<ModaFoxWebView, LongPressHit>()
private var lastLongPressResolvedAt = 0L

class ImageHitBridge(activity: MainActivity, webView: ModaFoxWebView) {
    private val activityRef = java.lang.ref.WeakReference(activity)
    private val webViewRef = java.lang.ref.WeakReference(webView)

    @android.webkit.JavascriptInterface
    fun report(image: String?, alt: String?, link: String?) {
        ModaFoxGecko.main.post {
            val activity = activityRef.get() ?: return@post
            val webView = webViewRef.get() ?: return@post
            activity.collectLongPress(webView) {
                it.scriptSeen = true
                it.scriptAt = System.currentTimeMillis()
                it.image = image.orEmpty()
                it.alt = alt.orEmpty()
                it.link = link.orEmpty()
            }
        }
    }
}

internal fun MainActivity.setupLinkLongPress(webView: ModaFoxWebView) {
    webView.addJavascriptInterface(ImageHitBridge(this, webView), "ModaFoxImageHit")
    webView.contextMenuListener = { info ->
        collectLongPress(webView) {
            it.gecko = info
            it.geckoSeen = true
        }
    }
}

private fun MainActivity.collectLongPress(webView: ModaFoxWebView, update: (LongPressHit) -> Unit) {
    val now = System.currentTimeMillis()
    var hit = longPressHits[webView]
    if (hit != null && !hit.geckoSeen && hit.scriptSeen && now - hit.scriptAt > 200L) {
        longPressHits.remove(webView)
        hit = null
    }
    if (hit == null) {
        if (now - lastLongPressResolvedAt < 600) return
        hit = LongPressHit()
        longPressHits[webView] = hit
    }
    val prevGeckoSeen = hit.geckoSeen
    update(hit)
    if (hit.geckoSeen && !prevGeckoSeen) {
        val pending = hit
        ModaFoxGecko.main.postDelayed({
            if (longPressHits[webView] === pending) {
                longPressHits.remove(webView)
                resolveLongPress(webView, pending)
            }
        }, 140)
    } else if (!hit.geckoSeen && hit.scriptSeen) {
        val stale = hit
        ModaFoxGecko.main.postDelayed({
            if (longPressHits[webView] === stale && !stale.geckoSeen) {
                longPressHits.remove(webView)
            }
        }, 200)
    }
    if (hit.geckoSeen && hit.scriptSeen) {
        longPressHits.remove(webView)
        resolveLongPress(webView, hit)
    }
}

private fun sanitizeBridgeImageUrl(raw: String): String {
    val s = raw.trim()
    val lower = s.lowercase()
    return if (lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("data:image/")) s else ""
}

private fun sanitizeBridgeLinkUrl(raw: String): String {
    val s = raw.trim()
    val lower = s.lowercase()
    return if (lower.startsWith("http://") || lower.startsWith("https://")) s else ""
}

private fun MainActivity.resolveLongPress(webView: ModaFoxWebView, hit: LongPressHit) {
    // Match Firefox/Iceraven: GeckoView's onContextMenu is the single gatekeeper.
    // Never open a menu when the page prevented default (e.g. HTML5 games/custom menus).
    val info = hit.gecko ?: return
    if (tabManager.activeTab?.webView !== webView) return
    if (uiState.linkLongPressRequest != null || uiState.imageLongPressRequest != null) return
    val geckoImage = if (info.type == ContextMenuInfo.TYPE_IMAGE) info.srcUrl.orEmpty() else ""
    val image = geckoImage.ifEmpty { sanitizeBridgeImageUrl(hit.image) }
    val link = info.linkUrl.orEmpty().ifEmpty { if (image.isNotEmpty()) sanitizeBridgeLinkUrl(hit.link) else "" }
    val alt = (info.altText ?: info.title).orEmpty().trim().ifEmpty { hit.alt.trim() }
    when {
        link.isNotEmpty() -> {
            lastLongPressResolvedAt = System.currentTimeMillis()
            showTrackedLinkLongPressSheet(webView, link, image, alt)
        }
        image.isNotEmpty() -> {
            lastLongPressResolvedAt = System.currentTimeMillis()
            showImageLongPressFor(webView, image, alt)
        }
    }
}

private fun MainActivity.showImageLongPressFor(webView: ModaFoxWebView, imageUrl: String, knownAlt: String) {
    val currentPageUrl = webView.url ?: ""
    val isStandalone = isStandaloneImagePage(currentPageUrl)
    if (knownAlt.isNotEmpty() || imageUrl.startsWith("data:")) {
        showImageLongPressSheet(imageUrl, knownAlt, isStandalone, currentPageUrl)
        return
    }
    val js = loadJsAsset("image_alt_text.js").replace("'%URL%'", org.json.JSONObject.quote(imageUrl))
    webView.evaluateJavascript(js) { raw ->
        val altText = raw?.removeSurrounding("\"")?.trim() ?: ""
        showImageLongPressSheet(imageUrl, altText, isStandalone, currentPageUrl)
    }
}

private fun MainActivity.showTrackedLinkLongPressSheet(webView: ModaFoxWebView, linkUrl: String, imageUrl: String = "", imageAlt: String = "") {
    val referer = webView.url.orEmpty()
    webView.queryLinkText { raw ->
        val result = raw?.let { runCatching { org.json.JSONObject(it) }.getOrNull() }
        val current = result?.optString("c").orEmpty()
        val original = result?.optString("h").orEmpty()
        val sameLink = current.isNotEmpty() && (current == linkUrl || original == linkUrl)
        val linkText = if (sameLink) result?.optString("t").orEmpty().trim().replace(Regex("\\s+"), " ") else ""
        val resolvedUrl = if (sameLink && original != linkUrl && (original.startsWith("https://") || original.startsWith("http://"))) original else linkUrl
        showLinkLongPressSheet(resolvedUrl, linkText, imageUrl, imageAlt.ifEmpty { linkText }, referer)
    }
}

internal fun MainActivity.showLinkLongPressSheet(
    url: String,
    linkText: String,
    imageUrl: String = "",
    imageAlt: String = "",
    referer: String = ""
) {
    if (uiState.linkLongPressRequest != null) return
    uiState.linkLongPressRequest = LinkLongPressRequest(url, linkText, imageUrl, imageAlt, referer)
}

internal fun MainActivity.handleLinkOpenInNewTab(url: String) {
    val sourceTab = tabManager.activeTab
    if (sourceTab?.isIncognito == true) {
        openNewTab(isIncognito = true, url = url, groupId = sourceTab.groupId)
        return
    }
    openNewTab(isIncognito = false, url = url, profileId = activeProfileId(), groupId = sourceTab?.groupId)
}

internal fun MainActivity.handleLinkOpenIncognito(url: String) {
    openNewTab(isIncognito = true, url = url)
}

internal fun MainActivity.handleLinkOpenInNormalTab(url: String) {
    openNewTab(isIncognito = false, url = url, profileId = activeProfileId())
}

internal fun MainActivity.handleLinkOpenNewTabBackground(url: String) {
    openNewTabInBackground(url)
}

internal fun MainActivity.handleLinkOpenInNewTabInGroup(url: String) {
    val sourceTab = tabManager.activeTab
    val tab = openNewTabInBackground(url)
    if (sourceTab != null && tab.groupId == null) {
        val members = if (sourceTab.isPinned) listOf(tab.id) else listOf(sourceTab.id, tab.id)
        tabManager.createGroup(
            org.modafox.browser.tabs.suggestGroupName(listOf(sourceTab.url, url)),
            org.modafox.browser.tabs.TabGroupColor.next(tabManager.groups.map { it.color }),
            members
        )
    }
    onTabGroupsChanged()
}

internal fun MainActivity.handleLinkPreviewPage(url: String) {
    if (uiState.contentPreviewRequest != null) return
    uiState.contentPreviewRequest = ContentPreviewRequest.forPage(url, isDesktopMode)
}

internal fun MainActivity.markSensitiveIfIncognito(clip: ClipData): ClipData {
    if (isIncognitoActive() && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
        clip.description.extras = android.os.PersistableBundle().apply {
            putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true)
        }
    }
    return clip
}

internal fun MainActivity.handleLinkCopyAddress(url: String) {
    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(markSensitiveIfIncognito(ClipData.newPlainText(getString(R.string.link_copy_address), url)))
    if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) {
        Toast.makeText(this, getString(R.string.link_address_copied), Toast.LENGTH_SHORT).show()
    }
}

internal fun MainActivity.copyCurrentPageLink(fallback: String) {
    val url = tabManager.activeTab?.webView?.url
        ?.takeUnless { it.isBlank() || org.modafox.browser.browser.home.isModaFoxHomeUrl(it) }
        ?: fallback.takeIf { it.isNotBlank() }
        ?: return
    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(markSensitiveIfIncognito(ClipData.newPlainText(getString(R.string.address_bar_copy_link), url)))
    if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) {
        Toast.makeText(this, getString(R.string.address_bar_link_copied), Toast.LENGTH_SHORT).show()
    }
}

internal fun MainActivity.handleLinkCopyText(text: String) {
    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(markSensitiveIfIncognito(ClipData.newPlainText(getString(R.string.link_copy_text), text)))
    if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) {
        Toast.makeText(this, getString(R.string.link_text_copied), Toast.LENGTH_SHORT).show()
    }
}

internal fun MainActivity.handleLinkShare(url: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, url)
    }
    startActivity(Intent.createChooser(intent, getString(R.string.link_share)))
}
