package org.modafox.browser.browser.home

import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.preference.PreferenceManager
import com.caverock.androidsvg.SVG
import org.modafox.browser.bookmarks.BookmarkManager
import org.modafox.browser.ui.rememberModaFoxFavicon
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Collections
import java.util.UUID
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.modafox.browser.util.runQuietly

internal sealed class HomeTile {
    abstract val id: String
}

internal data class HomeSiteTile(
    override val id: String,
    val url: String,
    val title: String,
    val customIcon: Boolean = false
) : HomeTile()

internal data class HomeFolderTile(
    override val id: String,
    val name: String,
    val sites: List<HomeSiteTile>
) : HomeTile()

internal data class HomeActionTile(
    override val id: String,
    val actionKey: String
) : HomeTile()

internal fun newHomeTileId(): String = UUID.randomUUID().toString().replace("-", "")

internal fun homeTileHost(url: String): String =
    runCatching { Uri.parse(url).host.orEmpty().removePrefix("www.") }.getOrDefault("")

internal fun HomeSiteTile.label(): String = title.ifBlank { homeTileHost(url) }.ifBlank { url }

internal fun List<HomeTile>.allSites(): List<HomeSiteTile> = flatMap {
    when (it) {
        is HomeSiteTile -> listOf(it)
        is HomeFolderTile -> it.sites
        is HomeActionTile -> emptyList()
    }
}

internal fun List<HomeTile>.actionKeys(): Set<String> =
    filterIsInstance<HomeActionTile>().map { it.actionKey }.toSet()

internal fun List<HomeTile>.findSite(id: String): HomeSiteTile? = allSites().firstOrNull { it.id == id }

internal fun List<HomeTile>.folderOf(siteId: String): HomeFolderTile? =
    filterIsInstance<HomeFolderTile>().firstOrNull { folder -> folder.sites.any { it.id == siteId } }

private fun List<HomeTile>.dropEmptyFolders(): List<HomeTile> = filter { it !is HomeFolderTile || it.sites.isNotEmpty() }

internal fun List<HomeTile>.removeSite(id: String): List<HomeTile> = mapNotNull { tile ->
    when (tile) {
        is HomeSiteTile -> tile.takeIf { it.id != id }
        is HomeActionTile -> tile.takeIf { it.id != id }
        is HomeFolderTile -> tile.copy(sites = tile.sites.filter { it.id != id })
    }
}.dropEmptyFolders()

internal fun List<HomeTile>.replaceSite(site: HomeSiteTile): List<HomeTile> = map { tile ->
    when (tile) {
        is HomeSiteTile -> if (tile.id == site.id) site else tile
        is HomeActionTile -> tile
        is HomeFolderTile -> tile.copy(sites = tile.sites.map { if (it.id == site.id) site else it })
    }
}

internal fun List<HomeTile>.replaceFolder(folder: HomeFolderTile): List<HomeTile> =
    map { if (it.id == folder.id) folder else it }.dropEmptyFolders()

internal fun List<HomeTile>.ungroup(folderId: String): List<HomeTile> = flatMap { tile ->
    if (tile is HomeFolderTile && tile.id == folderId) tile.sites else listOf(tile)
}

internal fun List<HomeTile>.moveSiteToFolder(siteId: String, folderId: String, newFolderName: String): List<HomeTile> {
    val site = findSite(siteId) ?: return this
    val anchor = indexOfFirst { it.id == siteId || (it is HomeFolderTile && it.sites.any { s -> s.id == siteId }) }
    val without = removeSite(siteId)
    if (without.none { it.id == folderId }) {
        val folder = HomeFolderTile(folderId, newFolderName, listOf(site))
        return without.toMutableList().apply { add(anchor.coerceIn(0, size), folder) }
    }
    return without.map { if (it is HomeFolderTile && it.id == folderId) it.copy(sites = it.sites + site) else it }
}

internal fun List<HomeTile>.moveSiteOutOfFolder(siteId: String): List<HomeTile> {
    val folder = folderOf(siteId) ?: return this
    val site = folder.sites.first { it.id == siteId }
    val updated = removeSite(siteId).toMutableList()
    val folderIndex = updated.indexOfFirst { it.id == folder.id }
    updated.add(if (folderIndex >= 0) folderIndex + 1 else updated.size, site)
    return updated
}

internal fun List<HomeTile>.mergeTiles(draggedId: String, targetId: String, newFolderName: String): List<HomeTile> {
    val dragged = firstOrNull { it.id == draggedId } as? HomeSiteTile ?: return this
    val target = firstOrNull { it.id == targetId } ?: return this
    val merged: HomeTile = when (target) {
        is HomeSiteTile -> HomeFolderTile(newHomeTileId(), newFolderName, listOf(target, dragged))
        is HomeFolderTile -> target.copy(sites = target.sites + dragged)
        is HomeActionTile -> return this
    }
    return mapNotNull {
        when (it.id) {
            draggedId -> null
            targetId -> merged
            else -> it
        }
    }
}

internal object HomeTileStore {
    private const val FILE_NAME = "home_tiles.json"
    private const val ICON_PREFIX = "tile_icon_"
    private const val ICON_MAX_SIDE = 256
    private const val SEED_LIMIT = 8
    private const val DEFAULT_KEY = ""

    private val writer = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val caches = HashMap<String, List<HomeTile>>()
    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    private fun cacheKey(profileId: String?): String = if (isDefaultHomepageProfile(profileId)) DEFAULT_KEY else profileId.orEmpty()

    private fun dataFile(context: Context, profileId: String?): File {
        val name = if (isDefaultHomepageProfile(profileId)) FILE_NAME else "home_tiles@$profileId.json"
        return File(homepageImageDir(context), name)
    }

    private fun iconFile(context: Context, id: String): File = File(homepageImageDir(context), "$ICON_PREFIX$id.png")

    internal const val PREF_ACTIONS_MIGRATED = "homepage_action_tiles_migrated_v1"

    fun flushPendingWrites() {
        runQuietly { writer.submit {}.get() }
    }

    @Synchronized
    fun peekCached(profileId: String? = null): List<HomeTile>? = caches[cacheKey(profileId)]

    @Synchronized
    fun load(context: Context, profileId: String? = null): List<HomeTile> {
        val key = cacheKey(profileId)
        caches[key]?.let { return it }
        val file = dataFile(context, profileId)
        val prefs = PreferenceManager.getDefaultSharedPreferences(context.applicationContext)
        val loaded = if (!file.exists()) {
            val initial = if (key == DEFAULT_KEY) seed(context) else load(context, null)
            prefs.edit().putBoolean(PREF_ACTIONS_MIGRATED, true).apply()
            initial.also { save(context, it, profileId) }
        } else {
            val parsed = runCatching { parse(JSONArray(file.readText())) }.getOrElse { emptyList() }
            if (key == DEFAULT_KEY && !prefs.getBoolean(PREF_ACTIONS_MIGRATED, false)) {
                prefs.edit().putBoolean(PREF_ACTIONS_MIGRATED, true).apply()
                if (parsed.none { it is HomeActionTile }) {
                    val actionTiles = HOMEPAGE_DEFAULT_ACTIONS.map { HomeActionTile(newHomeTileId(), it) }
                    (actionTiles + parsed).also { save(context, it, profileId) }
                } else {
                    parsed
                }
            } else {
                parsed
            }
        }
        caches[key] = loaded
        return loaded
    }

    @Synchronized
    fun forget(profileId: String) {
        caches.remove(cacheKey(profileId))
    }

    @Synchronized
    fun invalidateAll() {
        caches.clear()
        _revision.value += 1
    }

    fun saveAsync(
        context: Context,
        tiles: List<HomeTile>,
        icon: Pair<String, Bitmap>? = null,
        profileId: String? = null,
        onDone: (() -> Unit)? = null
    ) {
        val appContext = context.applicationContext
        synchronized(this) { caches[cacheKey(profileId)] = tiles }
        writer.execute {
            icon?.let { saveIcon(appContext, it.first, it.second) }
            save(appContext, tiles, profileId)
            onDone?.let { mainHandler.post(it) }
        }
    }

    private fun customIconNames(tiles: List<HomeTile>): List<String> =
        tiles.allSites().filter { it.customIcon }.map { "$ICON_PREFIX${it.id}.png" }

    @Synchronized
    private fun save(context: Context, tiles: List<HomeTile>, profileId: String?) {
        runQuietly {
            val dir = homepageImageDir(context)
            dir.mkdirs()
            val target = dataFile(context, profileId)
            val temp = File(dir, "${target.name}.tmp")
            temp.writeText(serialize(tiles).toString())
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
            val keep = HashSet(customIconNames(tiles))
            dir.listFiles()?.forEach { other ->
                if (other.name.startsWith("home_tiles") && other.name.endsWith(".json") && other != target) {
                    runQuietly { keep.addAll(customIconNames(parse(JSONArray(other.readText())))) }
                }
            }
            dir.listFiles()?.forEach { if (it.name.startsWith(ICON_PREFIX) && it.name !in keep) it.delete() }
        }
    }

    private fun saveIcon(context: Context, id: String, bitmap: Bitmap): Boolean = runCatching {
        val dir = homepageImageDir(context)
        dir.mkdirs()
        val scale = ICON_MAX_SIDE.toFloat() / maxOf(bitmap.width, bitmap.height)
        val scaled = if (scale < 1f) {
            Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1), (bitmap.height * scale).toInt().coerceAtLeast(1), true)
        } else bitmap
        iconFile(context, id).outputStream().use { scaled.compress(Bitmap.CompressFormat.PNG, 100, it) }
        true
    }.getOrDefault(false)

    fun loadIcon(context: Context, id: String): Bitmap? {
        val file = iconFile(context, id)
        if (!file.exists()) return null
        return runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
    }

    private fun seed(context: Context): List<HomeTile> {
        val defaultActions = HOMEPAGE_DEFAULT_ACTIONS.map { HomeActionTile(newHomeTileId(), it) }
        val marks = runCatching { BookmarkManager.getAll(context) }.getOrElse { emptyList() }
        val fromBookmarks = marks
            .filter { it.url.startsWith("http") }
            .sortedByDescending { maxOf(it.lastVisit, it.addedAt) }
            .distinctBy { it.url }
            .take(SEED_LIMIT)
            .map { HomeSiteTile(newHomeTileId(), it.url, it.title) }
        if (fromBookmarks.isNotEmpty()) return defaultActions + fromBookmarks
        return defaultActions + listOf(
            HomeSiteTile(newHomeTileId(), "https://www.facebook.com", "Facebook"),
            HomeSiteTile(newHomeTileId(), "https://www.youtube.com", "YouTube"),
            HomeSiteTile(newHomeTileId(), "https://github.com", "GitHub")
        )
    }

    private fun siteJson(site: HomeSiteTile): JSONObject = JSONObject()
        .put("type", "site")
        .put("id", site.id)
        .put("url", site.url)
        .put("title", site.title)
        .put("icon", site.customIcon)

    private fun serialize(tiles: List<HomeTile>): JSONArray {
        val array = JSONArray()
        tiles.forEach { tile ->
            when (tile) {
                is HomeSiteTile -> array.put(siteJson(tile))
                is HomeActionTile -> array.put(
                    JSONObject()
                        .put("type", "action")
                        .put("id", tile.id)
                        .put("action", tile.actionKey)
                )
                is HomeFolderTile -> {
                    val sites = JSONArray()
                    tile.sites.forEach { sites.put(siteJson(it)) }
                    array.put(JSONObject().put("type", "folder").put("id", tile.id).put("name", tile.name).put("sites", sites))
                }
            }
        }
        return array
    }

    private fun parseSite(obj: JSONObject): HomeSiteTile? {
        val url = obj.optString("url")
        if (url.isBlank()) return null
        return HomeSiteTile(
            id = obj.optString("id").ifBlank { newHomeTileId() },
            url = url,
            title = obj.optString("title"),
            customIcon = obj.optBoolean("icon", false)
        )
    }

    private fun parse(array: JSONArray): List<HomeTile> {
        val result = ArrayList<HomeTile>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            when (obj.optString("type")) {
                "folder" -> {
                    val sitesArray = obj.optJSONArray("sites") ?: JSONArray()
                    val sites = (0 until sitesArray.length()).mapNotNull { j -> sitesArray.optJSONObject(j)?.let(::parseSite) }
                    if (sites.isNotEmpty()) {
                        result.add(HomeFolderTile(obj.optString("id").ifBlank { newHomeTileId() }, obj.optString("name"), sites))
                    }
                }
                "action" -> {
                    val key = obj.optString("action")
                    if (key in HOMEPAGE_ALL_ACTIONS) {
                        result.add(HomeActionTile(obj.optString("id").ifBlank { newHomeTileId() }, key))
                    }
                }
                else -> parseSite(obj)?.let(result::add)
            }
        }
        return result
    }
}

internal object HomeTileIconFetcher {
    private const val MIN_SIDE = 96
    private const val MAX_SIDE = 256
    private const val MIN_USABLE_SIDE = 16
    private const val PAGE_LIMIT = 512 * 1024
    private const val TITLE_LIMIT = 48 * 1024
    private const val MANIFEST_LIMIT = 128 * 1024
    private const val IMAGE_LIMIT = 2 * 1024 * 1024
    private const val FALLBACK_MIN_SIDE = 48
    private const val MAX_ATTEMPTS = 8
    private const val MISS_RETRY_MS = 10 * 60 * 1000L

    private val MULTI_SITE_PATH_SUFFIXES = listOf(
        ".github.io",
        ".gitlab.io",
        ".codeberg.page",
        ".bitbucket.io",
        ".sourceforge.io"
    )

    internal data class DomIconItem(
        val url: String,
        val rel: String,
        val sizes: String? = null,
        val type: String? = null
    )

    private class Candidate(
        val url: String,
        val size: Int,
        val vector: Boolean = false,
        val guessed: Boolean = false
    )

    private class DomSnapshot(
        val candidates: List<Candidate>,
        val manifestUrl: String?
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Tier 1: page scope (sub-path scope or origin) -> resolved icon URL
    private val scopeToIconUrl = LruCache<String, String>(256)
    private val privateScopeToIconUrl = LruCache<String, String>(64)

    // Tier 2: icon URL -> decoded bitmap (deduplicated across pages sharing the same icon)
    private val iconBitmaps = LruCache<String, Bitmap>(96)
    private val privateIconBitmaps = LruCache<String, Bitmap>(32)

    // Live-DOM candidates reported by modafox_runtime.js for currently visited pages
    private val domSnapshots = LruCache<String, DomSnapshot>(128)
    private val privateDomSnapshots = LruCache<String, DomSnapshot>(32)

    private val titleCache = LruCache<String, String>(64)
    private val misses = Collections.synchronizedMap(HashMap<String, Long>())
    private val iconUrlMisses = Collections.synchronizedMap(HashMap<String, Long>())
    private val inFlight = HashMap<String, Deferred<Bitmap?>>()

    private val _iconUpdates = MutableSharedFlow<String>(extraBufferCapacity = 64)
    val iconUpdates: SharedFlow<String> = _iconUpdates.asSharedFlow()

    private val linkTag = Regex("<link\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val metaTag = Regex("<meta\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val titleTag = Regex("<title\\b[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val whitespace = Regex("\\s+")

    internal fun originOf(pageUrl: String): String? = runCatching {
        val url = URL(pageUrl)
        val proto = url.protocol.lowercase()
        if (proto != "http" && proto != "https") return@runCatching null
        val host = url.host.lowercase()
        if (host.isEmpty()) return@runCatching null
        if (url.port == -1) "$proto://$host" else "$proto://$host:${url.port}"
    }.getOrNull()

    internal fun subScopeOf(pageUrl: String): String? = runCatching {
        val origin = originOf(pageUrl) ?: return@runCatching null
        val path = URL(pageUrl).path.orEmpty()
        val firstSegment = path.trimStart('/').substringBefore('/')
        if (firstSegment.isEmpty()) null else "$origin/$firstSegment"
    }.getOrNull()

    internal fun isMultiSitePathHost(origin: String): Boolean {
        val host = runCatching { URL(origin).host.lowercase() }.getOrNull() ?: return false
        return MULTI_SITE_PATH_SUFFIXES.any { host.endsWith(it) || host == it.removePrefix(".") }
    }

    internal fun isMultiSiteSubPath(pageUrl: String): Boolean {
        val origin = originOf(pageUrl) ?: return false
        return subScopeOf(pageUrl) != null && isMultiSitePathHost(origin)
    }

    internal fun scopeKeyFor(pageUrl: String): String? {
        val origin = originOf(pageUrl) ?: return null
        return subScopeOf(pageUrl) ?: origin
    }

    internal fun lookupScopes(pageUrl: String): List<String> {
        val origin = originOf(pageUrl) ?: return emptyList()
        val subScope = subScopeOf(pageUrl)
        return when {
            subScope == null -> listOf(origin)
            isMultiSitePathHost(origin) -> listOf(subScope)
            else -> listOf(subScope, origin)
        }
    }

    internal fun matchesUpdatedScope(pageUrl: String, updatedScope: String): Boolean {
        if (updatedScope.isEmpty()) return false
        return updatedScope in lookupScopes(pageUrl)
    }

    private fun canShareOrigin(origin: String, subScope: String?, iconUrl: String): Boolean {
        if (subScope == null) return true
        if (isMultiSitePathHost(origin)) return false
        if (iconUrl.startsWith("data:", ignoreCase = true)) return false
        return !iconUrl.startsWith("$subScope/", ignoreCase = true) && !iconUrl.equals(subScope, ignoreCase = true)
    }

    private fun keyFor(value: String): String =
        MessageDigest.getInstance("MD5").digest(value.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun cacheDir(context: Context): File = File(context.cacheDir, "home_icons").apply { mkdirs() }

    private fun iconFile(context: Context, iconUrl: String): File = File(cacheDir(context), "${keyFor(iconUrl)}.png")

    private fun refFile(context: Context, scopeKey: String): File = File(cacheDir(context), "ref_${keyFor(scopeKey)}.txt")

    private fun legacyOriginFile(context: Context, origin: String): File = File(cacheDir(context), "${keyFor(origin)}.png")

    private fun memoryBitmapForScope(scopeKey: String, incognito: Boolean): Bitmap? {
        if (incognito) {
            privateScopeToIconUrl.get(scopeKey)?.let { url ->
                (privateIconBitmaps.get(url) ?: iconBitmaps.get(url))?.let { return it }
            }
        }
        val normalUrl = scopeToIconUrl.get(scopeKey) ?: return null
        return iconBitmaps.get(normalUrl)
    }

    internal fun resolvedIconKey(pageUrl: String, incognito: Boolean = false): String? {
        for (scopeKey in lookupScopes(pageUrl)) {
            if (incognito) {
                privateScopeToIconUrl.get(scopeKey)?.let { return it }
            }
            scopeToIconUrl.get(scopeKey)?.let { return it }
        }
        return null
    }

    fun cached(pageUrl: String, incognito: Boolean = false): Bitmap? {
        for (scopeKey in lookupScopes(pageUrl)) {
            memoryBitmapForScope(scopeKey, incognito)?.let { return it }
        }
        return null
    }

    fun clearPrivate() {
        privateScopeToIconUrl.evictAll()
        privateIconBitmaps.evictAll()
        privateDomSnapshots.evictAll()
    }

    @Suppress("DEPRECATION")
    fun trimMemory(level: Int) {
        when {
            level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE ||
                level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
                level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> {
                iconBitmaps.evictAll()
                scopeToIconUrl.evictAll()
                domSnapshots.evictAll()
                titleCache.evictAll()
                clearPrivate()
            }
            level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> {
                iconBitmaps.trimToSize(iconBitmaps.maxSize() / 2)
                scopeToIconUrl.trimToSize(scopeToIconUrl.maxSize() / 2)
                domSnapshots.trimToSize(domSnapshots.maxSize() / 2)
                titleCache.trimToSize(titleCache.maxSize() / 2)
                privateIconBitmaps.trimToSize(privateIconBitmaps.maxSize() / 2)
                privateScopeToIconUrl.trimToSize(privateScopeToIconUrl.maxSize() / 2)
            }
        }
    }

    fun registerDomIcons(
        context: Context,
        pageUrl: String,
        items: List<DomIconItem>,
        manifestUrl: String?,
        isPrivate: Boolean
    ) {
        val origin = originOf(pageUrl) ?: return
        val subScope = subScopeOf(pageUrl)
        val primaryScope = subScope ?: origin
        val candidates = ArrayList<Candidate>(items.size)
        for (item in items) {
            val resolved = resolve(pageUrl, item.url) ?: continue
            val rels = item.rel.lowercase().split(whitespace)
            val vector = isVector(resolved, item.type)
            val declared = largestSize(item.sizes)
            when {
                "apple-touch-icon" in rels || "apple-touch-icon-precomposed" in rels ->
                    candidates.add(Candidate(resolved, declared ?: 180, vector))
                "icon" in rels || "fluid-icon" in rels ->
                    candidates.add(Candidate(resolved, if (vector) 512 else declared ?: 32, vector))
                "msapplication-tileimage" in rels ->
                    candidates.add(Candidate(resolved, declared ?: 144, vector))
            }
        }
        val resolvedManifest = manifestUrl?.takeIf { it.isNotBlank() }?.let { resolve(pageUrl, it) }
        if (candidates.isEmpty() && resolvedManifest == null) return

        val snapshot = DomSnapshot(candidates, resolvedManifest)
        val snapCache = if (isPrivate) privateDomSnapshots else domSnapshots
        snapCache.put(primaryScope, snapshot)
        if (!isPrivate) {
            misses.remove(primaryScope)
            if (subScope == null) misses.remove(origin)
        }

        val appContext = context.applicationContext
        scope.launch {
            val loaded = fetchAndStore(appContext, pageUrl, origin, subScope, snapshot, isPrivate)
            if (loaded != null) {
                _iconUpdates.tryEmit(primaryScope)
                if (subScope != null && canShareOrigin(origin, subScope, loaded.first)) {
                    _iconUpdates.tryEmit(origin)
                }
            }
        }
    }

    suspend fun load(context: Context, pageUrl: String, incognito: Boolean = false): Bitmap? = withContext(Dispatchers.IO) {
        val origin = originOf(pageUrl) ?: return@withContext null
        val subScope = subScopeOf(pageUrl)
        val primaryScope = subScope ?: origin
        val scopes = lookupScopes(pageUrl)

        for (scopeKey in scopes) {
            memoryBitmapForScope(scopeKey, incognito)?.let { return@withContext it }
        }

        val appContext = context.applicationContext
        for (scopeKey in scopes) {
            readDiskForScope(appContext, scopeKey, origin, incognito)?.let { return@withContext it }
        }

        val flightKey = if (incognito) "p|$primaryScope" else primaryScope
        val job = synchronized(inFlight) {
            inFlight.getOrPut(flightKey) {
                scope.async {
                    try {
                        if (!incognito) {
                            val missedAt = misses[primaryScope]
                            if (missedAt != null && SystemClock.elapsedRealtime() - missedAt < MISS_RETRY_MS) {
                                return@async null
                            }
                        }
                        val snap = (if (incognito) privateDomSnapshots.get(primaryScope) else domSnapshots.get(primaryScope))
                            ?: domSnapshots.get(primaryScope).takeUnless { incognito }
                        val result = fetchAndStore(appContext, pageUrl, origin, subScope, snap, incognito)
                        if (result == null && !incognito) {
                            misses[primaryScope] = SystemClock.elapsedRealtime()
                        }
                        result?.second
                    } finally {
                        synchronized(inFlight) { inFlight.remove(flightKey) }
                    }
                }
            }
        }
        job.await()
    }

    private fun readDiskForScope(context: Context, scopeKey: String, origin: String, incognito: Boolean): Bitmap? {
        val ref = refFile(context, scopeKey)
        if (ref.exists()) {
            val iconUrl = runCatching { ref.readText().trim() }.getOrNull()?.takeIf { it.isNotEmpty() }
            if (iconUrl != null) {
                val cachedBmp = iconBitmaps.get(iconUrl) ?: runCatching {
                    val file = iconFile(context, iconUrl)
                    if (file.exists()) BitmapFactory.decodeFile(file.absolutePath) else null
                }.getOrNull()
                if (cachedBmp != null) {
                    if (!incognito) {
                        scopeToIconUrl.put(scopeKey, iconUrl)
                        iconBitmaps.put(iconUrl, cachedBmp)
                    } else {
                        privateScopeToIconUrl.put(scopeKey, iconUrl)
                        privateIconBitmaps.put(iconUrl, cachedBmp)
                    }
                    return cachedBmp
                }
            }
        }
        // Backwards compatibility with previously cached home_icons/<md5(origin)>.png files.
        if (scopeKey == origin && !isMultiSitePathHost(origin)) {
            val legacy = legacyOriginFile(context, origin)
            if (legacy.exists()) {
                val stored = runCatching { BitmapFactory.decodeFile(legacy.absolutePath) }.getOrNull()
                if (stored != null) {
                    if (!incognito) {
                        scopeToIconUrl.put(origin, origin)
                        iconBitmaps.put(origin, stored)
                    } else {
                        privateScopeToIconUrl.put(origin, origin)
                        privateIconBitmaps.put(origin, stored)
                    }
                    return stored
                }
            }
        }
        return null
    }

    private fun fetchAndStore(
        appContext: Context,
        pageUrl: String,
        origin: String,
        subScope: String?,
        domSnapshot: DomSnapshot?,
        incognito: Boolean
    ): Pair<String, Bitmap>? {
        val result = runCatching {
            fetchBest(appContext, pageUrl, origin, subScope, domSnapshot, incognito)
        }.getOrNull() ?: return null
        val (iconUrl, bitmap) = result
        val primaryScope = subScope ?: origin
        val shareOrigin = canShareOrigin(origin, subScope, iconUrl)

        if (incognito) {
            privateIconBitmaps.put(iconUrl, bitmap)
            privateScopeToIconUrl.put(primaryScope, iconUrl)
            if (shareOrigin) privateScopeToIconUrl.put(origin, iconUrl)
        } else {
            iconBitmaps.put(iconUrl, bitmap)
            scopeToIconUrl.put(primaryScope, iconUrl)
            misses.remove(primaryScope)
            if (shareOrigin) {
                scopeToIconUrl.put(origin, iconUrl)
                misses.remove(origin)
            }
            if (minOf(bitmap.width, bitmap.height) >= MIN_USABLE_SIDE) {
                try {
                    val imgFile = iconFile(appContext, iconUrl)
                    if (!imgFile.exists()) {
                        imgFile.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    }
                    refFile(appContext, primaryScope).writeText(iconUrl)
                    if (shareOrigin) refFile(appContext, origin).writeText(iconUrl)
                } catch (_: Throwable) {
                }
            }
        }
        return result
    }

    suspend fun loadPreview(
        context: Context,
        pageUrl: String,
        needTitle: Boolean
    ): Pair<Bitmap?, String?> = withContext(Dispatchers.IO) {
        val icon = load(context, pageUrl)
        if (!needTitle) return@withContext icon to null
        val origin = originOf(pageUrl)
        val subScope = subScopeOf(pageUrl)
        val cachedTitle = titleCache.get(pageUrl)
            ?: subScope?.let { titleCache.get(it) }
            ?: origin?.takeUnless { subScope != null && isMultiSitePathHost(it) }?.let { titleCache.get(it) }
        if (cachedTitle != null) return@withContext icon to cachedTitle
        val fetchedTitle = runCatching {
            val (html, _) = readText(pageUrl, TITLE_LIMIT) ?: return@runCatching null
            val headEnd = html.indexOf("</head>", ignoreCase = true)
            val head = if (headEnd > 0) html.substring(0, headEnd) else html
            extractSiteTitle(head)?.also { title ->
                titleCache.put(pageUrl, title)
                subScope?.let { titleCache.put(it, title) }
                if (origin != null && (subScope == null || !isMultiSitePathHost(origin))) {
                    titleCache.put(origin, title)
                }
            }
        }.getOrNull()
        icon to fetchedTitle
    }

    private fun extractSiteTitle(head: String): String? {
        var ogSiteName: String? = null
        var appName: String? = null
        metaTag.findAll(head).forEach { match ->
            val tag = match.value
            val prop = attr(tag, "property")?.lowercase()
            val name = attr(tag, "name")?.lowercase()
            val content = attr(tag, "content")?.takeIf { it.isNotBlank() } ?: return@forEach
            if (prop == "og:site_name" && ogSiteName == null) ogSiteName = decodeHtmlText(content)
            if (name == "application-name" && appName == null) appName = decodeHtmlText(content)
        }
        val preferred = (ogSiteName ?: appName)?.takeIf { it.length in 1..40 }
        if (preferred != null) return preferred

        val rawTitle = titleTag.find(head)?.groupValues?.getOrNull(1)?.let(::decodeHtmlText)
            ?.takeIf { it.isNotBlank() } ?: return null
        if (rawTitle.length <= 28) return rawTitle
        val separators = listOf(" | ", " - ", " — ", " – ", " · ", " : ")
        for (sep in separators) {
            val idx = rawTitle.indexOf(sep)
            if (idx in 2..28) return rawTitle.substring(0, idx).trim()
        }
        return rawTitle.take(40).trim()
    }

    private fun decodeHtmlText(raw: String): String =
        androidx.core.text.HtmlCompat.fromHtml(raw, androidx.core.text.HtmlCompat.FROM_HTML_MODE_LEGACY)
            .toString()
            .replace(whitespace, " ")
            .trim()

    private fun open(url: String): HttpURLConnection? = runCatching {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 6000
        conn.readTimeout = 6000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", org.modafox.browser.browser.webview.ModaFoxGecko.genericUserAgent())
        conn.setRequestProperty("Accept", "text/html,application/xhtml+xml,application/manifest+json,image/avif,image/webp,image/png,image/svg+xml,image/*;q=0.8,*/*;q=0.5")
        conn.setRequestProperty("Accept-Language", java.util.Locale.getDefault().toLanguageTag())
        if (conn.responseCode !in 200..299) {
            conn.disconnect()
            null
        } else conn
    }.getOrNull()

    private fun readLimited(stream: InputStream, limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (total < limit) {
            val read = stream.read(buffer, 0, minOf(buffer.size, limit - total))
            if (read <= 0) break
            out.write(buffer, 0, read)
            total += read
        }
        return out.toByteArray()
    }

    private fun readText(url: String, limit: Int): Pair<String, String>? {
        val conn = open(url) ?: return null
        val text = runCatching { conn.inputStream.use { String(readLimited(it, limit), Charsets.UTF_8) } }.getOrNull()
        val finalUrl = conn.url.toString()
        conn.disconnect()
        return text?.let { it to finalUrl }
    }

    private fun attr(tag: String, name: String): String? {
        val match = Regex("\\b$name\\s*=\\s*(\"([^\"]*)\"|'([^']*)'|([^\\s>]+))", RegexOption.IGNORE_CASE).find(tag) ?: return null
        return match.groupValues[2].ifEmpty { match.groupValues[3] }.ifEmpty { match.groupValues[4] }
            .replace("&amp;", "&")
            .trim()
    }

    private fun resolve(base: String, href: String): String? = runCatching {
        val trimmed = href.trim()
        if (trimmed.isEmpty()) return@runCatching null
        if (trimmed.startsWith("data:", ignoreCase = true)) return@runCatching trimmed
        val resolved = URL(URL(base), trimmed)
        val proto = resolved.protocol.lowercase()
        if (proto != "http" && proto != "https") null else resolved.toString()
    }.getOrNull()

    private fun directoryBaseOf(urlStr: String): String? = runCatching {
        val url = URL(urlStr)
        val proto = url.protocol.lowercase()
        if (proto != "http" && proto != "https") return@runCatching null
        val origin = if (url.port == -1) "$proto://${url.host}" else "$proto://${url.host}:${url.port}"
        val path = url.path.orEmpty()
        if (path.isEmpty() || path == "/") return@runCatching null
        val dir = if (path.endsWith('/')) path else path.substringBeforeLast('/', "") + "/"
        if (dir == "/") null else "$origin$dir"
    }.getOrNull()

    private fun largestSize(sizes: String?): Int? {
        if (sizes.isNullOrBlank()) return null
        if (sizes.contains("any", ignoreCase = true)) return 512
        return sizes.split(whitespace).mapNotNull { token ->
            token.lowercase().split('x').firstOrNull()?.toIntOrNull()
        }.maxOrNull()
    }

    private fun isVector(url: String, type: String?): Boolean =
        type?.contains("svg", ignoreCase = true) == true ||
            url.startsWith("data:image/svg+xml", ignoreCase = true) ||
            url.substringBefore('?').endsWith(".svg", ignoreCase = true)

    private fun collectHtmlCandidates(
        html: String,
        base: String,
        pageUrl: String,
        origin: String,
        subScope: String?,
        incognito: Boolean,
        out: MutableList<Candidate>
    ): String? {
        val headEnd = html.indexOf("</head>", ignoreCase = true)
        val head = if (headEnd > 0) html.substring(0, headEnd) else html
        if (!incognito) {
            extractSiteTitle(head)?.let { title ->
                titleCache.put(pageUrl, title)
                subScope?.let { titleCache.put(it, title) }
                if (subScope == null || !isMultiSitePathHost(origin)) titleCache.put(origin, title)
            }
        }
        var manifestUrl: String? = null
        linkTag.findAll(head).forEach { match ->
            val tag = match.value
            val rels = attr(tag, "rel")?.lowercase()?.split(whitespace) ?: return@forEach
            val href = attr(tag, "href")?.takeIf { it.isNotBlank() } ?: return@forEach
            val url = resolve(base, href) ?: return@forEach
            val vector = isVector(url, attr(tag, "type"))
            val declared = largestSize(attr(tag, "sizes"))
            when {
                "manifest" in rels -> manifestUrl = url
                "apple-touch-icon" in rels || "apple-touch-icon-precomposed" in rels ->
                    out.add(Candidate(url, declared ?: 180, vector))
                "icon" in rels || "fluid-icon" in rels ->
                    out.add(Candidate(url, if (vector) 512 else declared ?: 32, vector))
            }
        }
        metaTag.findAll(head).forEach { match ->
            val tag = match.value
            val name = (attr(tag, "property") ?: attr(tag, "name"))?.lowercase() ?: return@forEach
            if (name == "msapplication-tileimage") {
                attr(tag, "content")?.let { resolve(base, it) }?.let { out.add(Candidate(it, 144)) }
            }
        }
        return manifestUrl
    }

    private fun hasRecentIconMiss(url: String): Boolean {
        val at = iconUrlMisses[url] ?: return false
        if (SystemClock.elapsedRealtime() - at < MISS_RETRY_MS) return true
        iconUrlMisses.remove(url)
        return false
    }

    private fun loadOrFetchIconBitmap(appContext: Context, url: String, incognito: Boolean): Bitmap? {
        if (incognito) {
            (privateIconBitmaps.get(url) ?: iconBitmaps.get(url))?.let { return it }
        } else {
            iconBitmaps.get(url)?.let { return it }
            val cachedFile = iconFile(appContext, url)
            if (cachedFile.exists()) {
                val decoded = runCatching { BitmapFactory.decodeFile(cachedFile.absolutePath) }.getOrNull()
                if (decoded != null) return decoded
            }
        }
        if (hasRecentIconMiss(url)) return null
        val fetched = fetchImage(url)
        if (fetched == null && !incognito && !url.startsWith("data:", ignoreCase = true)) {
            iconUrlMisses[url] = SystemClock.elapsedRealtime()
        }
        return fetched
    }

    private fun fetchBest(
        appContext: Context,
        pageUrl: String,
        origin: String,
        subScope: String?,
        domSnapshot: DomSnapshot?,
        incognito: Boolean
    ): Pair<String, Bitmap>? {
        val candidates = ArrayList<Candidate>()
        val isMultiSite = subScope != null && isMultiSitePathHost(origin)
        var effectiveBase = pageUrl

        if (domSnapshot != null) {
            candidates.addAll(domSnapshot.candidates)
            if (domSnapshot.manifestUrl != null && candidates.none { it.size >= MIN_SIDE }) {
                candidates.addAll(manifestCandidates(domSnapshot.manifestUrl))
            }
        } else {
            val page = readText(pageUrl, PAGE_LIMIT)
            var manifestUrl: String? = null
            if (page != null) {
                val (html, base) = page
                effectiveBase = base
                manifestUrl = collectHtmlCandidates(html, base, pageUrl, origin, subScope, incognito, candidates)
                manifestUrl?.let { candidates.addAll(manifestCandidates(it)) }
            }
            // If pageUrl was a sub-path on a regular site and yielded no icon tags, fall back to origin HTML.
            if (candidates.isEmpty() && pageUrl != origin && !isMultiSite) {
                val rootPage = readText(origin, PAGE_LIMIT)
                if (rootPage != null) {
                    val (rootHtml, rootBase) = rootPage
                    val rootManifest = collectHtmlCandidates(rootHtml, rootBase, origin, origin, null, incognito, candidates)
                    if (rootManifest != null && rootManifest != manifestUrl) {
                        candidates.addAll(manifestCandidates(rootManifest))
                    }
                }
            }
        }

        // Sub-path relative probes (e.g., https://user.github.io/project/apple-touch-icon.png)
        val subDirs = LinkedHashSet<String>()
        directoryBaseOf(effectiveBase)?.let(subDirs::add)
        subScope?.let { subDirs.add("$it/") }
        for (dir in subDirs) {
            candidates.add(Candidate("${dir}apple-touch-icon.png", 180, guessed = true))
            candidates.add(Candidate("${dir}apple-touch-icon-precomposed.png", 179, guessed = true))
            candidates.add(Candidate("${dir}favicon.ico", 32, guessed = true))
        }

        // Origin root probes (skipped for sub-path projects on multi-site hosts like github.io)
        if (!isMultiSite) {
            candidates.add(Candidate("$origin/apple-touch-icon.png", 180, guessed = true))
            candidates.add(Candidate("$origin/apple-touch-icon-precomposed.png", 179, guessed = true))
            candidates.add(Candidate("$origin/favicon.ico", 32, guessed = true))
        }

        val ordered = candidates
            .distinctBy { it.url }
            .sortedWith(
                compareBy<Candidate> {
                    when {
                        it.size in MIN_SIDE..512 || it.vector -> 0
                        it.size > 512 -> 1
                        else -> 2
                    }
                }
                    .thenBy { if (it.guessed) 1 else 0 }
                    .thenBy { if (it.vector) 1 else 0 }
                    .thenByDescending { it.size }
            )
            .take(MAX_ATTEMPTS)

        var best: Pair<String, Bitmap>? = null
        fun consider(url: String, bitmap: Bitmap?): Boolean {
            if (bitmap == null) return false
            val side = minOf(bitmap.width, bitmap.height)
            if (side >= MIN_SIDE) {
                best = url to bitmap
                return true
            }
            if (side >= MIN_USABLE_SIDE) {
                val currentSide = best?.second?.let { minOf(it.width, it.height) } ?: 0
                if (side > currentSide) best = url to bitmap
            }
            return false
        }

        for (candidate in ordered) {
            if (consider(candidate.url, loadOrFetchIconBitmap(appContext, candidate.url, incognito))) {
                return best
            }
        }

        // Third-party fallback: never in incognito, and only when direct page/origin icons were missing or < 48px.
        val currentBestSide = best?.second?.let { minOf(it.width, it.height) } ?: 0
        if (!incognito && currentBestSide < FALLBACK_MIN_SIDE) {
            val host = runCatching { URL(origin).host }.getOrNull()
            if (host != null) {
                val targetUrl = if (subScope != null) pageUrl else origin
                val encoded = java.net.URLEncoder.encode(targetUrl, "UTF-8")
                val services = ArrayList<String>(2)
                services.add("https://t3.gstatic.com/faviconV2?client=SOCIAL&type=FAVICON&fallback_opts=TYPE,SIZE,URL&url=$encoded&size=256")
                if (!isMultiSite) {
                    services.add("https://icons.duckduckgo.com/ip3/$host.ico")
                }
                for (service in services) {
                    if (consider(service, loadOrFetchIconBitmap(appContext, service, incognito = false))) {
                        return best
                    }
                }
            }
        }
        return best
    }

    private fun manifestCandidates(manifestUrl: String): List<Candidate> {
        val (text, base) = readText(manifestUrl, MANIFEST_LIMIT) ?: return emptyList()
        val icons = runCatching { JSONObject(text).optJSONArray("icons") }.getOrNull() ?: return emptyList()
        val result = ArrayList<Candidate>()
        for (i in 0 until icons.length()) {
            val icon = icons.optJSONObject(i) ?: continue
            val purpose = icon.optString("purpose").lowercase()
            if (purpose.isNotBlank() && !purpose.split(whitespace).contains("any")) continue
            val src = icon.optString("src").takeIf { it.isNotBlank() } ?: continue
            val url = resolve(base, src) ?: continue
            val vector = isVector(url, icon.optString("type"))
            result.add(Candidate(url, if (vector) 512 else largestSize(icon.optString("sizes")) ?: 0, vector))
        }
        return result
    }

    private fun fetchImage(url: String): Bitmap? {
        if (url.startsWith("data:", ignoreCase = true)) {
            val bytes = decodeDataUriBytes(url) ?: return null
            return decodeRaster(bytes) ?: decodeVector(bytes)
        }
        val conn = open(url) ?: return null
        val bytes = runCatching { conn.inputStream.use { readLimited(it, IMAGE_LIMIT) } }.getOrNull()
        conn.disconnect()
        if (bytes == null || bytes.isEmpty()) return null
        return decodeRaster(bytes) ?: decodeVector(bytes)
    }

    private fun decodeDataUriBytes(uri: String): ByteArray? = runCatching {
        val comma = uri.indexOf(',')
        if (comma < 0) return@runCatching null
        val header = uri.substring(0, comma)
        val payload = uri.substring(comma + 1)
        if (header.contains(";base64", ignoreCase = true)) {
            android.util.Base64.decode(payload, android.util.Base64.DEFAULT)
        } else {
            java.net.URLDecoder.decode(payload, "UTF-8").toByteArray(Charsets.UTF_8)
        }
    }.getOrNull()

    private fun decodeRaster(bytes: ByteArray): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
        var sample = 1
        while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return@runCatching null
        val side = minOf(decoded.width, decoded.height)
        if (side > MAX_SIDE) {
            val scale = MAX_SIDE.toFloat() / side
            Bitmap.createScaledBitmap(decoded, (decoded.width * scale).toInt(), (decoded.height * scale).toInt(), true)
        } else decoded
    }.getOrNull()

    private fun decodeVector(bytes: ByteArray): Bitmap? = runCatching {
        val text = String(bytes, Charsets.UTF_8)
        if (!text.contains("<svg", ignoreCase = true)) return@runCatching null
        val svg = SVG.getFromString(text)
        val width = svg.documentWidth
        val height = svg.documentHeight
        if (svg.documentViewBox == null) {
            if (width <= 0f || height <= 0f) return@runCatching null
            svg.setDocumentViewBox(0f, 0f, width, height)
        }
        svg.setDocumentWidth(MAX_SIDE.toFloat())
        svg.setDocumentHeight(MAX_SIDE.toFloat())
        val bitmap = Bitmap.createBitmap(MAX_SIDE, MAX_SIDE, Bitmap.Config.ARGB_8888)
        svg.renderToCanvas(Canvas(bitmap))
        bitmap
    }.getOrNull()
}

internal class HomeTileIconImage(val bitmap: ImageBitmap, val fill: Boolean)

@Composable
internal fun rememberHomeTileIcon(site: HomeSiteTile, iconVersion: Int): HomeTileIconImage? {
    val context = LocalContext.current
    val hd by produceState(
        if (site.customIcon) null else HomeTileIconFetcher.cached(site.url),
        site.url, site.id, site.customIcon, iconVersion
    ) {
        value = if (site.customIcon) {
            withContext(Dispatchers.IO) { HomeTileStore.loadIcon(context, site.id) }
        } else {
            HomeTileIconFetcher.load(context, site.url)
        }
    }
    val favicon = rememberModaFoxFavicon(site.url)
    return remember(hd, favicon) {
        hd?.let { HomeTileIconImage(it.asImageBitmap(), site.customIcon || minOf(it.width, it.height) >= 96) }
            ?: favicon?.takeIf { hd == null }?.let { HomeTileIconImage(it.asImageBitmap(), minOf(it.width, it.height) >= 96) }
    }
}
