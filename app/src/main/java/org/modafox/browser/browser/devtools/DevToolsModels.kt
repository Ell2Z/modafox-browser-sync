package org.modafox.browser.browser.devtools

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

enum class DevToolsTab { CONSOLE, ELEMENTS, NETWORK, SOURCES, STORAGE, AUDIT }

enum class DevToolsDockMode { DOCKED, EXPANDED, MINIMIZED }

enum class ConsoleLevel { LOG, INFO, WARN, ERROR, EVAL_IN, EVAL_OUT, EVAL_ERR }

enum class NetworkFilterType { ALL, XHR, JS, CSS, IMG, DOC, OTHER }

enum class NetworkSortMode { ORDER, TIME, SIZE, STATUS, NAME }

enum class SourceFilterType { ALL, DOC, JS, CSS, OTHER }

enum class StorageSubTab { COOKIES, LOCAL_STORAGE, SESSION_STORAGE, APP, PAGE_INFO }

enum class AuditSubTab { VITALS, SECURITY, EMULATE }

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

data class ConsoleTableData(
    val columns: List<String>,
    val rows: List<List<String>>
)

data class ConsoleEntry(
    val id: Long,
    val level: ConsoleLevel,
    val timestampMs: Long,
    val source: String,
    val stack: String,
    val args: List<InspectableValue>,
    val cmdId: String = "",
    val groupDepth: Int = 0,
    val isGroupHeader: Boolean = false,
    val tableData: ConsoleTableData? = null
)

data class SourceFileItem(
    val url: String,
    val resourceType: String,
    val sizeBytes: Long = 0L,
    val durationMs: Long = 0L
) {
    fun displayName(): String {
        val parsed = runCatching { URI(url) }.getOrNull() ?: return url
        val path = parsed.rawPath.orEmpty().ifEmpty { "/" }
        val seg = path.trimEnd('/').substringAfterLast('/', "")
        val rawQ = parsed.rawQuery
        val query = when {
            rawQ.isNullOrEmpty() -> ""
            rawQ.length > 20 -> "?" + rawQ.take(20) + "…"
            else -> "?$rawQ"
        }
        return if (seg.isNotEmpty()) seg + query else (parsed.host ?: url) + path + query
    }

    fun displayHost(): String = runCatching { URI(url).host }.getOrNull().orEmpty()

    fun matchesType(filter: SourceFilterType): Boolean = when (filter) {
        SourceFilterType.ALL -> true
        SourceFilterType.DOC -> resourceType == "document" || resourceType == "sub_frame"
        SourceFilterType.JS -> resourceType == "script"
        SourceFilterType.CSS -> resourceType == "stylesheet"
        SourceFilterType.OTHER -> resourceType !in setOf("document", "sub_frame", "script", "stylesheet")
    }
}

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
    val paddingLeft: String,
    val position: String = "static",
    val posTop: String = "auto",
    val posRight: String = "auto",
    val posBottom: String = "auto",
    val posLeft: String = "auto"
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
        val rawQ = parsed.rawQuery
        val query = when {
            rawQ.isNullOrEmpty() -> ""
            rawQ.length > 24 -> "?" + rawQ.take(24) + "…"
            else -> "?$rawQ"
        }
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

    fun isMutatingMethod(): Boolean =
        method.uppercase() in setOf("POST", "PUT", "PATCH", "DELETE")

    fun isRasterImage(): Boolean {
        val ct = responseHeaders.firstOrNull { it.name.equals("content-type", ignoreCase = true) }
            ?.value?.lowercase().orEmpty()
        if (ct.contains("svg")) return false
        if (ct.startsWith("image/")) return true
        return resourceType == "image" && !url.lowercase().substringBefore('?').endsWith(".svg")
    }

    fun toFetch(redactSecrets: Boolean = true): String {
        val targetUrl = if (redactSecrets) redactUrlSecrets(url) else url
        val headersObj = JSONObject()
        val forbidden = setOf("host", "content-length", "connection", "accept-encoding", "cookie", "origin", "referer")
        requestHeaders.forEach { h ->
            val ln = h.name.lowercase()
            if (ln in forbidden || ln.startsWith("sec-") || ln.startsWith("proxy-")) return@forEach
            val value = if (redactSecrets && isSensitiveHeader(h.name)) "<REDACTED>" else h.value
            headersObj.put(h.name, value)
        }
        val opts = JSONObject().put("method", method.uppercase())
        if (headersObj.length() > 0) opts.put("headers", headersObj)
        if (requestBody.isNotEmpty() && !method.equals("GET", ignoreCase = true) && !method.equals("HEAD", ignoreCase = true)) {
            opts.put("body", if (redactSecrets) redactBodySecrets(requestBody) else requestBody)
        }
        return "fetch(${JSONObject.quote(targetUrl)}, ${opts.toString(2)});"
    }

    fun hasSecrets(): Boolean {
        if (requestHeaders.any { isSensitiveHeader(it.name) && it.value.isNotBlank() }) return true
        if (responseHeaders.any { isSensitiveHeader(it.name) && it.value.isNotBlank() }) return true
        if ((url.contains('?') || url.contains('#')) && SENSITIVE_QUERY_REGEX.containsMatchIn(url)) return true
        if (requestBody.isNotEmpty() && SENSITIVE_BODY_REGEX.containsMatchIn(requestBody)) return true
        if (responseBody.isNotEmpty() && SENSITIVE_BODY_REGEX.containsMatchIn(responseBody)) return true
        return false
    }

    fun toCurl(redactSecrets: Boolean = true): String {
        fun sq(v: String) = "'" + v.replace("'", "'\\''") + "'"
        val targetUrl = if (redactSecrets) redactUrlSecrets(url) else url
        val sb = StringBuilder("curl ").append(sq(targetUrl))
        if (!method.equals("GET", ignoreCase = true)) {
            sb.append(" -X ").append(method.uppercase())
        }
        requestHeaders.forEach { h ->
            if (!h.name.equals("content-length", ignoreCase = true)) {
                val value = if (redactSecrets && isSensitiveHeader(h.name)) "<REDACTED>" else h.value
                sb.append(" -H ").append(sq("${h.name}: $value"))
            }
        }
        if (requestBody.isNotEmpty()) {
            val body = if (redactSecrets) redactBodySecrets(requestBody) else requestBody
            sb.append(" --data-raw ").append(sq(body))
        }
        return sb.toString()
    }

    companion object {
        private val SENSITIVE_HEADERS = setOf(
            "authorization",
            "proxy-authorization",
            "cookie",
            "set-cookie",
            "x-api-key",
            "api-key",
            "apikey",
            "x-auth-token",
            "x-access-token",
            "x-session-token",
            "x-csrf-token",
            "x-xsrf-token"
        )
        private const val SECRET_KEY_PATTERN =
            "(?:password|passwd|pwd|secret|token|api[_-]?key|access[_-]?token|refresh[_-]?token|client[_-]?secret|session[_-]?id|csrf)"
        private val SENSITIVE_QUERY_REGEX =
            Regex("([?&#]$SECRET_KEY_PATTERN=)([^&#]*)", RegexOption.IGNORE_CASE)
        private val SENSITIVE_JSON_REGEX =
            Regex("(\"$SECRET_KEY_PATTERN\"\\s*:\\s*\")((?:[^\"\\\\]|\\\\.)*)(\")", RegexOption.IGNORE_CASE)
        private val SENSITIVE_FORM_REGEX =
            Regex("((?:^|&)$SECRET_KEY_PATTERN=)([^&]*)", RegexOption.IGNORE_CASE)
        private val SENSITIVE_BODY_REGEX =
            Regex("(?:\"$SECRET_KEY_PATTERN\"\\s*:|(?:^|&)$SECRET_KEY_PATTERN=)", RegexOption.IGNORE_CASE)

        fun isSensitiveHeader(name: String): Boolean {
            val lower = name.lowercase()
            return lower in SENSITIVE_HEADERS ||
                lower.contains("token") ||
                lower.contains("secret") ||
                lower.contains("api-key")
        }

        fun redactUrlSecrets(rawUrl: String): String =
            SENSITIVE_QUERY_REGEX.replace(rawUrl) { "${it.groupValues[1]}<REDACTED>" }

        fun redactBodySecrets(rawBody: String): String {
            var out = SENSITIVE_JSON_REGEX.replace(rawBody) { "${it.groupValues[1]}<REDACTED>${it.groupValues[3]}" }
            out = SENSITIVE_FORM_REGEX.replace(out) { "${it.groupValues[1]}<REDACTED>" }
            return out
        }

        fun buildHarExport(entries: List<NetworkEntry>, pageUrl: String, redactSecrets: Boolean): String {
            val harEntries = JSONArray()
            entries.forEach { e ->
                val reqUrl = if (redactSecrets) redactUrlSecrets(e.url) else e.url
                val reqHeaders = JSONArray()
                e.requestHeaders.forEach { h ->
                    val v = if (redactSecrets && isSensitiveHeader(h.name)) "<REDACTED>" else h.value
                    reqHeaders.put(JSONObject().put("name", h.name).put("value", v))
                }
                val resHeaders = JSONArray()
                e.responseHeaders.forEach { h ->
                    val v = if (redactSecrets && isSensitiveHeader(h.name)) "<REDACTED>" else h.value
                    resHeaders.put(JSONObject().put("name", h.name).put("value", v))
                }
                val reqObj = JSONObject()
                    .put("method", e.method.uppercase())
                    .put("url", reqUrl)
                    .put("httpVersion", "HTTP/1.1")
                    .put("headers", reqHeaders)
                    .put("queryString", JSONArray())
                    .put("headersSize", -1)
                    .put("bodySize", e.requestBody.length)
                if (e.requestBody.isNotEmpty()) {
                    val body = if (redactSecrets) redactBodySecrets(e.requestBody) else e.requestBody
                    reqObj.put("postData", JSONObject().put("mimeType", "text/plain").put("text", body))
                }
                val ct = e.responseHeaders.firstOrNull { it.name.equals("content-type", ignoreCase = true) }?.value.orEmpty()
                val resBody = if (redactSecrets) redactBodySecrets(e.responseBody) else e.responseBody
                val resObj = JSONObject()
                    .put("status", e.statusCode)
                    .put("statusText", e.statusLine)
                    .put("httpVersion", "HTTP/1.1")
                    .put("headers", resHeaders)
                    .put("content", JSONObject().put("size", e.contentLengthBytes()).put("mimeType", ct).put("text", resBody))
                    .put("redirectURL", "")
                    .put("headersSize", -1)
                    .put("bodySize", e.contentLengthBytes())
                val wait = e.ttfbMs.coerceAtLeast(0L)
                val receive = (e.durationMs - wait).coerceAtLeast(0L)
                harEntries.put(
                    JSONObject()
                        .put("startedDateTime", java.time.Instant.ofEpochMilli(e.startTimeMs).toString())
                        .put("time", e.durationMs)
                        .put("request", reqObj)
                        .put("response", resObj)
                        .put("cache", JSONObject())
                        .put("timings", JSONObject().put("send", 0).put("wait", wait).put("receive", receive))
                )
            }
            val root = JSONObject().put(
                "log",
                JSONObject()
                    .put("version", "1.2")
                    .put("creator", JSONObject().put("name", "ModaFox DevTools").put("version", "1.0"))
                    .put(
                        "pages",
                        JSONArray().put(
                            JSONObject()
                                .put("id", "page_1")
                                .put("title", if (redactSecrets) redactUrlSecrets(pageUrl) else pageUrl)
                                .put("startedDateTime", java.time.Instant.now().toString())
                        )
                    )
                    .put("entries", harEntries)
            )
            return root.toString(2)
        }

        fun formatConsoleLogExport(entries: List<ConsoleEntry>, redactSecrets: Boolean): String {
            val fmt = java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.US)
            return buildString {
                entries.forEach { e ->
                    val ts = fmt.format(java.util.Date(e.timestampMs))
                    val indent = "  ".repeat(e.groupDepth.coerceIn(0, 6))
                    var msg = e.args.joinToString(" ") { it.preview }
                    if (redactSecrets) msg = redactBodySecrets(redactUrlSecrets(msg))
                    append("[$ts] [${e.level.name}] $indent$msg")
                    if (e.source.isNotEmpty()) append(" (${e.source})")
                    append('\n')
                    e.tableData?.let { tbl ->
                        append(indent).append(tbl.columns.joinToString("\t")).append('\n')
                        tbl.rows.forEach { row ->
                            val line = row.joinToString("\t")
                            append(indent).append(if (redactSecrets) redactBodySecrets(redactUrlSecrets(line)) else line).append('\n')
                        }
                    }
                    if (e.stack.isNotEmpty()) {
                        append(if (redactSecrets) redactUrlSecrets(e.stack) else e.stack)
                        append('\n')
                    }
                }
            }
        }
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
    val expirationDate: Double,
    val sameSite: String = "",
    val storeId: String = "",
    val firstPartyDomain: String = "",
    val partitionKeyJson: String = ""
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

data class SwItem(
    val scope: String,
    val scriptUrl: String,
    val state: String
)

data class CacheItem(
    val name: String,
    val count: Int
)

data class IdbItem(
    val name: String,
    val version: Long
)

data class AppSnapshot(
    val serviceWorkers: List<SwItem> = emptyList(),
    val caches: List<CacheItem> = emptyList(),
    val indexedDbs: List<IdbItem> = emptyList(),
    val manifestUrl: String = "",
    val manifestJson: String = ""
)

data class MetaTagItem(
    val key: String,
    val value: String
)

data class AuditSnapshot(
    val fcpMs: Int = -1,
    val lcpMs: Int = -1,
    val cls: Float = 0f,
    val longTasks: Int = 0,
    val domNodes: Int = 0,
    val brokenImgs: Int = 0,
    val missingAlt: Int = 0,
    val unlabeledInputs: Int = 0,
    val h1Count: Int = 0,
    val mixedContent: Int = 0,
    val hasTitle: Boolean = false,
    val hasDesc: Boolean = false,
    val hasViewport: Boolean = false,
    val hasLang: Boolean = false,
    val isHttps: Boolean = false,
    val metas: List<MetaTagItem> = emptyList(),
    val jsonLd: List<String> = emptyList()
)

data class EmulationState(
    val colorScheme: String = "", // "", "light", "dark"
    val reducedMotion: Boolean = false,
    val printMedia: Boolean = false,
    val maxWidthPx: Int = 0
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
    val redactSecrets: Boolean = true,
    val consoleEntries: List<ConsoleEntry> = emptyList(),
    val consoleFilterText: String = "",
    val consoleLevelFilter: ConsoleLevel? = null,
    val consoleShowTimestamps: Boolean = false,
    val replHistory: List<String> = emptyList(),
    val domRoot: DomNodeItem? = null,
    val expandedDomIds: Set<Int> = emptySet(),
    val selectedNodeId: Int = 0,
    val selectedStyles: ElementStylesSnapshot? = null,
    val elementsSubTab: ElementsSubTab = ElementsSubTab.TREE,
    val domSearchQuery: String = "",
    val domSearchHits: List<DomSearchHit> = emptyList(),
    val showingAllComputed: Boolean = false,
    val canUndoDom: Boolean = false,
    val forcedPseudoStates: Map<Int, Set<String>> = emptyMap(),
    val disabledInlineStyles: Map<Int, List<CssDecl>> = emptyMap(),
    val networkEntries: List<NetworkEntry> = emptyList(),
    val networkFilterType: NetworkFilterType = NetworkFilterType.ALL,
    val networkFilterText: String = "",
    val networkSortMode: NetworkSortMode = NetworkSortMode.ORDER,
    val selectedNetworkId: String? = null,
    val sources: List<SourceFileItem> = emptyList(),
    val sourcesFilterType: SourceFilterType = SourceFilterType.ALL,
    val sourcesFilterText: String = "",
    val selectedSourceUrl: String? = null,
    val sourceContent: String = "",
    val sourceContentType: String = "",
    val sourceLoading: Boolean = false,
    val sourceTruncated: Boolean = false,
    val sourcePretty: Boolean = false,
    val sourceSearchQuery: String = "",
    val storageSubTab: StorageSubTab = StorageSubTab.COOKIES,
    val cookies: List<CookieItem> = emptyList(),
    val localStorage: List<StorageItem> = emptyList(),
    val sessionStorage: List<StorageItem> = emptyList(),
    val appSnapshot: AppSnapshot? = null,
    val pageInfo: PageInfoSnapshot? = null,
    val auditSubTab: AuditSubTab = AuditSubTab.VITALS,
    val auditSnapshot: AuditSnapshot? = null,
    val emulation: EmulationState = EmulationState()
)
