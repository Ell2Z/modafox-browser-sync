package org.modafox.browser.browser

import android.content.SharedPreferences
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

const val SearchShortcutsEnabledKey = "search_shortcuts_enabled"
private const val SearchShortcutsJsonKey = "search_shortcuts_json"

data class SearchShortcut(
    val id: String,
    val keyword: String,
    val name: String,
    val searchUrlTemplate: String,
    val enabled: Boolean = true,
    val isBuiltIn: Boolean = false
) {
    fun buildUrl(encodedQuery: String): String =
        searchUrlTemplate
            .replace(CustomSearchEngineQueryPlaceholder, encodedQuery)
            .replace("%s", encodedQuery)
            .replace("{searchTerms}", encodedQuery)

    fun homeUrl(): String = shortcutHomeUrl(searchUrlTemplate)
}

internal fun shortcutHomeUrl(rawUrl: String, assumeHttps: Boolean = false): String {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty()) return ""
    val normalized = if (assumeHttps && !trimmed.contains("://")) "https://$trimmed" else trimmed
    val uri = Uri.parse(normalized)
    val scheme = uri.scheme?.lowercase()?.takeIf { it == "http" || it == "https" } ?: return ""
    val host = uri.host?.takeIf { it.isNotBlank() && (!assumeHttps || it.contains('.')) } ?: return ""
    return if (uri.port != -1) "$scheme://$host:${uri.port}" else "$scheme://$host"
}

private val shortcutLock = Any()
private val KEYWORD_REGEX = Regex("""^[@!a-zA-Z0-9][a-zA-Z0-9._-]{0,23}$""")
private val SPACE_TRIGGER_REGEX = Regex("""^([^\s]+)\s(.*)$""")
private val SUBMIT_PREFIX_REGEX = Regex("""^([^\s]+)\s+(.+)$""")

val DefaultSearchShortcuts: List<SearchShortcut> = listOf(
    SearchShortcut(
        id = "builtin_b",
        keyword = "@b",
        name = "Brave",
        searchUrlTemplate = "https://search.brave.com/search?q={query}",
        enabled = true,
        isBuiltIn = true
    ),
    SearchShortcut(
        id = "builtin_g",
        keyword = "@g",
        name = "Google",
        searchUrlTemplate = "https://www.google.com/search?q={query}",
        enabled = true,
        isBuiltIn = true
    ),
    SearchShortcut(
        id = "builtin_ddg",
        keyword = "@ddg",
        name = "DuckDuckGo",
        searchUrlTemplate = "https://duckduckgo.com/?q={query}",
        enabled = true,
        isBuiltIn = true
    ),
    SearchShortcut(
        id = "builtin_e",
        keyword = "@e",
        name = "Ecosia",
        searchUrlTemplate = "https://www.ecosia.org/search?q={query}",
        enabled = true,
        isBuiltIn = true
    ),
    SearchShortcut(
        id = "builtin_w",
        keyword = "@w",
        name = "Wikipedia",
        searchUrlTemplate = "https://en.wikipedia.org/wiki/Special:Search?search={query}",
        enabled = true,
        isBuiltIn = true
    ),
    SearchShortcut(
        id = "builtin_gh",
        keyword = "@gh",
        name = "GitHub",
        searchUrlTemplate = "https://github.com/search?q={query}",
        enabled = true,
        isBuiltIn = true
    ),
    SearchShortcut(
        id = "builtin_yt",
        keyword = "@yt",
        name = "YouTube",
        searchUrlTemplate = "https://www.youtube.com/results?search_query={query}",
        enabled = true,
        isBuiltIn = true
    )
)

fun normalizeShortcutKeyword(raw: String): String = raw.trim().lowercase()

fun isValidShortcutKeyword(raw: String): Boolean = KEYWORD_REGEX.matches(raw.trim())

fun isValidSearchShortcutUrl(raw: String): Boolean {
    val trimmed = raw.trim()
    val hasPlaceholder = trimmed.contains(CustomSearchEngineQueryPlaceholder) ||
        trimmed.contains("%s") ||
        trimmed.contains("{searchTerms}")
    if (!hasPlaceholder) return false
    val uri = Uri.parse(trimmed)
    val scheme = uri.scheme?.lowercase()
    return (scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()
}

fun newSearchShortcutId(): String = "sc_" + UUID.randomUUID().toString().replace("-", "").take(12)

fun isSearchShortcutsEnabled(prefs: SharedPreferences): Boolean =
    prefs.getBoolean(SearchShortcutsEnabledKey, true)

fun setSearchShortcutsEnabled(prefs: SharedPreferences, enabled: Boolean) {
    prefs.edit().putBoolean(SearchShortcutsEnabledKey, enabled).apply()
}

private fun parseSearchShortcuts(json: String?): List<SearchShortcut>? {
    if (json == null) return null
    if (json.isBlank()) return emptyList()
    return runCatching {
        val array = JSONArray(json)
        (0 until array.length()).mapNotNull { i ->
            val obj = array.optJSONObject(i) ?: return@mapNotNull null
            val id = obj.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val keyword = normalizeShortcutKeyword(obj.optString("keyword"))
            val name = obj.optString("name").trim()
            val url = obj.optString("url").trim()
            if (keyword.isEmpty() || name.isEmpty() || !isValidSearchShortcutUrl(url)) {
                null
            } else {
                SearchShortcut(
                    id = id,
                    keyword = keyword,
                    name = name,
                    searchUrlTemplate = url,
                    enabled = obj.optBoolean("enabled", true),
                    isBuiltIn = obj.optBoolean("builtIn", false)
                )
            }
        }
    }.getOrNull()
}

private fun serializeSearchShortcuts(shortcuts: List<SearchShortcut>): String =
    JSONArray(shortcuts.map {
        JSONObject()
            .put("id", it.id)
            .put("keyword", normalizeShortcutKeyword(it.keyword))
            .put("name", it.name.trim())
            .put("url", it.searchUrlTemplate.trim())
            .put("enabled", it.enabled)
            .put("builtIn", it.isBuiltIn)
    }).toString()

fun searchShortcuts(prefs: SharedPreferences): List<SearchShortcut> =
    parseSearchShortcuts(prefs.getString(SearchShortcutsJsonKey, null)) ?: DefaultSearchShortcuts

fun enabledSearchShortcuts(prefs: SharedPreferences): List<SearchShortcut> =
    if (!isSearchShortcutsEnabled(prefs)) emptyList() else searchShortcuts(prefs).filter { it.enabled }

fun saveSearchShortcuts(prefs: SharedPreferences, shortcuts: List<SearchShortcut>) {
    synchronized(shortcutLock) {
        prefs.edit().putString(SearchShortcutsJsonKey, serializeSearchShortcuts(shortcuts)).apply()
    }
}

fun upsertSearchShortcut(prefs: SharedPreferences, shortcut: SearchShortcut): List<SearchShortcut> {
    synchronized(shortcutLock) {
        val current = searchShortcuts(prefs).toMutableList()
        val normalized = shortcut.copy(
            keyword = normalizeShortcutKeyword(shortcut.keyword),
            name = shortcut.name.trim(),
            searchUrlTemplate = shortcut.searchUrlTemplate.trim()
        )
        val idx = current.indexOfFirst { it.id == normalized.id }
        if (idx >= 0) current[idx] = normalized else current.add(normalized)
        prefs.edit().putString(SearchShortcutsJsonKey, serializeSearchShortcuts(current)).apply()
        return current
    }
}

fun deleteSearchShortcut(prefs: SharedPreferences, id: String): List<SearchShortcut> {
    synchronized(shortcutLock) {
        val updated = searchShortcuts(prefs).filterNot { it.id == id }
        prefs.edit().putString(SearchShortcutsJsonKey, serializeSearchShortcuts(updated)).apply()
        return updated
    }
}

fun resetDefaultSearchShortcuts(prefs: SharedPreferences): List<SearchShortcut> {
    synchronized(shortcutLock) {
        val defaultKeywords = DefaultSearchShortcuts.map { it.keyword }.toSet()
        val custom = searchShortcuts(prefs).filter { !it.isBuiltIn && it.keyword !in defaultKeywords }
        val merged = DefaultSearchShortcuts + custom
        prefs.edit().putString(SearchShortcutsJsonKey, serializeSearchShortcuts(merged)).apply()
        return merged
    }
}

fun matchShortcutOnSpace(shortcuts: List<SearchShortcut>, input: String): Pair<SearchShortcut, String>? {
    if (shortcuts.isEmpty() || input.isEmpty()) return null
    val match = SPACE_TRIGGER_REGEX.matchEntire(input) ?: return null
    val prefix = normalizeShortcutKeyword(match.groupValues[1])
    if (prefix.contains("://")) return null
    val shortcut = shortcuts.firstOrNull { it.enabled && it.keyword == prefix } ?: return null
    return shortcut to match.groupValues[2]
}

fun matchShortcutOnSubmit(prefs: SharedPreferences, input: String): Pair<SearchShortcut, String>? {
    val shortcuts = enabledSearchShortcuts(prefs)
    if (shortcuts.isEmpty()) return null
    val match = SUBMIT_PREFIX_REGEX.matchEntire(input.trim()) ?: return null
    val prefix = normalizeShortcutKeyword(match.groupValues[1])
    if (prefix.contains("://")) return null
    val query = match.groupValues[2].trim()
    if (query.isEmpty()) return null
    val shortcut = shortcuts.firstOrNull { it.keyword == prefix } ?: return null
    return shortcut to query
}

fun matchingShortcutSuggestions(shortcuts: List<SearchShortcut>, rawQuery: String): List<SearchShortcut> {
    val trimmed = rawQuery.trim()
    if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() } || trimmed.contains("://")) return emptyList()
    val needle = trimmed.lowercase()
    return shortcuts.filter {
        it.enabled && (it.keyword.startsWith(needle) || (needle.startsWith("@") && it.name.lowercase().startsWith(needle.removePrefix("@"))))
    }
}
