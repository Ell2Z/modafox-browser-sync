package org.modafox.browser.browser.home

import android.content.Context
import android.net.Uri
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray

internal data class PopularShortcutSite(
    val rank: Int,
    val title: String,
    val url: String,
    val host: String,
    val accent: Color
)

/**
 * Provides ranked popular website suggestions from the embedded `popular_sites.json`
 * manifest (modeled after Fenix/Iceraven's ranked domain manifest provider), cached
 * lazily in memory and filtered against currently pinned homepage hosts.
 */
internal object PopularSitesProvider {
    private const val ASSET_PATH = "popular_sites.json"

    private val fallbackAccents = listOf(
        Color(0xFF4285F4),
        Color(0xFFEA4335),
        Color(0xFF34A853),
        Color(0xFFFBBC05),
        Color(0xFF8B5CF6),
        Color(0xFFEC4899),
        Color(0xFF06B6D4),
        Color(0xFFF97316),
        Color(0xFF6366F1),
        Color(0xFF10B981)
    )

    @Volatile
    private var cached: List<PopularShortcutSite>? = null
    private val lock = Any()

    internal fun normalizeHost(urlOrHost: String): String {
        val raw = if ("://" in urlOrHost) {
            runCatching { Uri.parse(urlOrHost).host.orEmpty() }.getOrDefault("")
        } else {
            urlOrHost
        }
        return raw.lowercase()
            .removePrefix("www.")
            .removePrefix("m.")
            .removePrefix("mobile.")
    }

    fun getCachedTopSites(
        limit: Int = 8,
        excludedHosts: Set<String> = emptySet()
    ): List<PopularShortcutSite> {
        val all = cached ?: return emptyList()
        val normalizedExcluded = excludedHosts.mapTo(HashSet(excludedHosts.size)) { normalizeHost(it) }
        return all.asSequence()
            .filterNot { it.host in normalizedExcluded }
            .take(limit)
            .toList()
    }

    suspend fun getTopSites(
        context: Context,
        limit: Int = 8,
        excludedHosts: Set<String> = emptySet()
    ): List<PopularShortcutSite> {
        val all = cached ?: withContext(Dispatchers.IO) { loadAll(context.applicationContext) }
        val normalizedExcluded = excludedHosts.mapTo(HashSet(excludedHosts.size)) { normalizeHost(it) }
        return all.asSequence()
            .filterNot { it.host in normalizedExcluded }
            .take(limit)
            .toList()
    }

    suspend fun findByUrl(context: Context, urlOrHost: String): PopularShortcutSite? {
        val targetHost = normalizeHost(urlOrHost)
        if (targetHost.isEmpty()) return null
        val all = cached ?: withContext(Dispatchers.IO) { loadAll(context.applicationContext) }
        return all.firstOrNull { it.host == targetHost }
    }

    suspend fun search(
        context: Context,
        query: String,
        limit: Int = 4
    ): List<PopularShortcutSite> {
        val clean = query.trim()
            .lowercase()
            .removePrefix("https://")
            .removePrefix("http://")
            .removePrefix("www.")
            .substringBefore('/')
            .trim()
        if (clean.length < 2) return emptyList()
        val all = cached ?: withContext(Dispatchers.IO) { loadAll(context.applicationContext) }
        val prefix = ArrayList<PopularShortcutSite>(limit)
        val contains = ArrayList<PopularShortcutSite>(limit)
        for (site in all) {
            if (site.host == clean) continue
            val hostMatch = site.host.startsWith(clean)
            val titleMatch = site.title.lowercase().startsWith(clean)
            if (hostMatch || titleMatch) {
                prefix.add(site)
                if (prefix.size >= limit) break
            } else if (contains.size < limit && (site.host.contains(clean) || site.title.lowercase().contains(clean))) {
                contains.add(site)
            }
        }
        if (prefix.size >= limit) return prefix
        return (prefix + contains).take(limit)
    }

    private fun loadAll(context: Context): List<PopularShortcutSite> {
        cached?.let { return it }
        synchronized(lock) {
            cached?.let { return it }
            val loaded = runCatching {
                val text = context.assets.open(ASSET_PATH).bufferedReader().use { it.readText() }
                val array = JSONArray(text)
                val seen = HashSet<String>(array.length())
                val out = ArrayList<PopularShortcutSite>(array.length())
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val url = obj.optString("u").trim()
                    val title = obj.optString("t").trim()
                    if (url.isEmpty() || title.isEmpty()) continue
                    val host = normalizeHost(url)
                    if (host.isEmpty() || !seen.add(host)) continue
                    val rank = obj.optInt("r", i + 1)
                    val accent = fallbackAccents[(host.hashCode() and Int.MAX_VALUE) % fallbackAccents.size]
                    out.add(PopularShortcutSite(rank = rank, title = title, url = url, host = host, accent = accent))
                }
                out.sortBy { it.rank }
                out
            }.getOrDefault(emptyList())
            cached = loaded
            return loaded
        }
    }
}
