package org.modafox.browser.browser.devtools

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

enum class DevToolsTab { CONSOLE, ELEMENTS, NETWORK, STORAGE }

enum class DevToolsDockMode { DOCKED, EXPANDED, MINIMIZED }

enum class ConsoleLevel { LOG, INFO, WARN, ERROR, EVAL_IN, EVAL_OUT, EVAL_ERR }

enum class NetworkFilterType { ALL, XHR, JS, CSS, IMG, DOC, OTHER }

enum class StorageSubTab { COOKIES, LOCAL_STORAGE, SESSION_STORAGE, PAGE_INFO }

enum class ElementsSubTab { TREE, STYLES, BOX_MODEL }

data class InspectableProperty(
    val key: String,
    val value: InspectableValue
)

data class InspectableValue(
    val type: String,
    val preview: String,
    val objectId: Int = 0,
    val nodeId: Int = 0,
    val stack: String = "",
    val children: List<InspectableProperty>? = null,
    val isExpanded: Boolean = false
)

data class ConsoleEntry(
    val id: Long,
    val level: ConsoleLevel,
    val timestampMs: Long,
    val source: String,
    val stack: String,
    val args: List<InspectableValue>,
    val cmdId: String = ""
)

data class DomAttr(
    val name: String,
    val value: String
)

data class DomNodeItem(
    val nodeId: Int,
    val nodeType: Int,
    val tag: String,
    val idAttr: String = "",
    val classAttr: String = "",
    val attrs: List<DomAttr> = emptyList(),
    val childCount: Int = 0,
    val inlineText: String = "",
    val children: List<DomNodeItem>? = null
)

data class DomSearchHit(
    val nodeId: Int,
    val label: String,
    val path: List<Int>
)

data class CssDecl(
    val name: String,
    val value: String,
    val important: Boolean = false
)

data class CssRuleBlock(
    val selector: String,
    val source: String,
    val declarations: List<CssDecl>
)

data class BoxModelMetrics(
    val width: Float,
    val height: Float,
    val x: Float,
    val y: Float,
    val marginTop: String,
    val marginRight: String,
    val marginBottom: String,
    val marginLeft: String,
    val borderTop: String,
    val borderRight: String,
    val borderBottom: String,
    val borderLeft: String,
    val paddingTop: String,
    val paddingRight: String,
    val paddingBottom: String,
    val paddingLeft: String
)

data class ElementStylesSnapshot(
    val nodeId: Int,
    val selector: String,
    val box: BoxModelMetrics,
    val inline: List<CssDecl>,
    val rules: List<CssRuleBlock>,
    val blockedSheets: Int,
    val computed: List<CssDecl>
)

data class HttpHeader(
    val name: String,
    val value: String
)

data class NetworkEntry(
    val requestId: String,
    val url: String,
    val method: String,
    val resourceType: String,
    val startTimeMs: Long,
    val statusCode: Int = 0,
    val statusLine: String = "",
    val fromCache: Boolean = false,
    val ip: String = "",
    val durationMs: Long = 0L,
    val ttfbMs: Long = 0L,
    val errorText: String = "",
    val requestHeaders: List<HttpHeader> = emptyList(),
    val responseHeaders: List<HttpHeader> = emptyList(),
    val requestBody: String = "",
    val responseBody: String = "",
    val completed: Boolean = false
) {
    fun displayName(): String {
        val parsed = runCatching { URI(url) }.getOrNull() ?: return url
        val path = parsed.rawPath.orEmpty().ifEmpty { "/" }
        val seg = path.trimEnd('/').substringAfterLast('/', "")
        val query = parsed.rawQuery?.let { "?$it" }.orEmpty()
        return if (seg.isNotEmpty()) seg + query else (parsed.host ?: url) + path + query
    }

    fun displayHost(): String = runCatching { URI(url).host }.getOrNull().orEmpty()

    fun matchesType(filter: NetworkFilterType): Boolean = when (filter) {
        NetworkFilterType.ALL -> true
        NetworkFilterType.XHR -> resourceType == "xhr" || resourceType == "fetch"
        NetworkFilterType.JS -> resourceType == "script"
        NetworkFilterType.CSS -> resourceType == "stylesheet"
        NetworkFilterType.IMG -> resourceType == "image"
        NetworkFilterType.DOC -> resourceType == "document" || resourceType == "sub_frame"
        NetworkFilterType.OTHER -> resourceType !in setOf("xhr", "fetch", "script", "stylesheet", "image", "document", "sub_frame")
    }

    fun contentLengthBytes(): Long {
        val hdr = responseHeaders.firstOrNull { it.name.equals("content-length", ignoreCase = true) }
            ?.value?.trim()?.toLongOrNull()
        if (hdr != null && hdr >= 0) return hdr
        return responseBody.length.toLong()
    }

    fun prettyResponseBody(): String {
        val raw = responseBody.trim()
        if (raw.isEmpty()) return ""
        return when {
            raw.startsWith("{") -> runCatching { JSONObject(raw).toString(2) }.getOrDefault(responseBody)
            raw.startsWith("[") -> runCatching { JSONArray(raw).toString(2) }.getOrDefault(responseBody)
            else -> responseBody
        }
    }

    fun toCurl(): String {
        fun sq(v: String) = "'" + v.replace("'", "'\\''") + "'"
        val sb = StringBuilder("curl ").append(sq(url))
        if (!method.equals("GET", ignoreCase = true)) {
            sb.append(" -X ").append(method.uppercase())
        }
        requestHeaders.forEach { h ->
            if (!h.name.equals("content-length", ignoreCase = true)) {
                sb.append(" -H ").append(sq("${h.name}: ${h.value}"))
            }
        }
        if (requestBody.isNotEmpty()) {
            sb.append(" --data-raw ").append(sq(requestBody))
        }
        return sb.toString()
    }
}

data class StorageItem(
    val key: String,
    val value: String
)

data class CookieItem(
    val name: String,
    val value: String,
    val domain: String,
    val hostOnly: Boolean,
    val path: String,
    val secure: Boolean,
    val httpOnly: Boolean,
    val expirationDate: Double
)

data class NavTimingInfo(
    val type: String,
    val dnsMs: Int,
    val tcpMs: Int,
    val ttfbMs: Int,
    val dclMs: Int,
    val loadMs: Int
)

data class PageInfoSnapshot(
    val url: String,
    val origin: String,
    val title: String,
    val charset: String,
    val compatMode: String,
    val viewportWidth: Int,
    val viewportHeight: Int,
    val dpr: Float,
    val userAgent: String,
    val swCount: Int,
    val timing: NavTimingInfo?
)

data class DevToolsUiState(
    val isOpen: Boolean = false,
    val tabId: String? = null,
    val pageUrl: String = "",
    val isInspectablePage: Boolean = true,
    val activeTab: DevToolsTab = DevToolsTab.CONSOLE,
    val dockMode: DevToolsDockMode = DevToolsDockMode.DOCKED,
    val pickerActive: Boolean = false,
    val preserveLog: Boolean = false,
    val disableCache: Boolean = false,
    val consoleEntries: List<ConsoleEntry> = emptyList(),
    val consoleFilterText: String = "",
    val consoleLevelFilter: ConsoleLevel? = null,
    val replHistory: List<String> = emptyList(),
    val domRoot: DomNodeItem? = null,
    val expandedDomIds: Set<Int> = emptySet(),
    val selectedNodeId: Int = 0,
    val selectedStyles: ElementStylesSnapshot? = null,
    val elementsSubTab: ElementsSubTab = ElementsSubTab.TREE,
    val domSearchQuery: String = "",
    val domSearchHits: List<DomSearchHit> = emptyList(),
    val showingAllComputed: Boolean = false,
    val networkEntries: List<NetworkEntry> = emptyList(),
    val networkFilterType: NetworkFilterType = NetworkFilterType.ALL,
    val networkFilterText: String = "",
    val selectedNetworkId: String? = null,
    val storageSubTab: StorageSubTab = StorageSubTab.COOKIES,
    val cookies: List<CookieItem> = emptyList(),
    val localStorage: List<StorageItem> = emptyList(),
    val sessionStorage: List<StorageItem> = emptyList(),
    val pageInfo: PageInfoSnapshot? = null
)
