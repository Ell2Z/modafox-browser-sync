package org.modafox.browser.backup

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.preference.PreferenceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.modafox.browser.bookmarks.BookmarkDatabase
import org.modafox.browser.browser.home.HomeTileStore
import org.modafox.browser.browser.home.homepageImageDir
import org.modafox.browser.browser.webview.ModaFoxGecko
import org.modafox.browser.downloads.ModaFoxDownloadManager
import org.modafox.browser.extensions.ModaFoxExtensions
import org.modafox.browser.history.SearchHistoryDatabase
import org.modafox.browser.privacy.PrivacyPrefs
import org.modafox.browser.profiles.ProfileDatabase
import org.modafox.browser.profiles.WebProfiles
import org.modafox.browser.settings.sitepermissions.SitePermissionDatabase
import org.modafox.browser.shortcuts.ShortcutDatabase
import org.modafox.browser.tabs.TabDatabase
import org.modafox.browser.util.runQuietly
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URLEncoder
import java.util.UUID
import java.util.zip.ZipInputStream
import javax.crypto.AEADBadTagException

internal object BackupImporter {

    private const val MAX_ARCHIVE_BYTES = 32L * 1024L * 1024L
    private const val MAX_ENTRIES = 2048
    private const val MAX_ENTRY_BYTES = 16L * 1024L * 1024L
    private const val MAX_TOTAL_UNCOMPRESSED_BYTES = 64L * 1024L * 1024L
    private const val MAX_ICON_BYTES = 2 * 1024 * 1024

    private val PNG_MAGIC = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    )
    private val SAFE_HOME_TILE_FILE = Regex("""^home_tiles(?:@[a-zA-Z0-9._-]{1,64})?\.json$""")
    private val SAFE_TILE_ICON_FILE = Regex("""^tile_icon_[a-zA-Z0-9._-]{1,80}\.png$""")
    private val SAFE_AMO_SLUG = Regex("""^[a-zA-Z0-9._-]{1,128}$""")
    private val SAFE_WEB_SCHEMES = setOf("http", "https", "about")
    private val SAFE_BOOKMARK_SCHEMES = setOf("http", "https", "about", "javascript")

    internal fun isSafePng(bytes: ByteArray): Boolean {
        if (bytes.size < PNG_MAGIC.size || bytes.size > MAX_ICON_BYTES) return false
        for (i in PNG_MAGIC.indices) {
            if (bytes[i] != PNG_MAGIC[i]) return false
        }
        return true
    }

    internal fun isAllowedUrl(url: String, allowBookmarklet: Boolean = false): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return false
        val colon = trimmed.indexOf(':')
        if (colon <= 0) return false
        val scheme = trimmed.substring(0, colon).lowercase()
        val allowed = if (allowBookmarklet) SAFE_BOOKMARK_SCHEMES else SAFE_WEB_SCHEMES
        return scheme in allowed
    }

    internal fun isUnsafeSettingString(value: String): Boolean {
        val trimmed = value.trim().lowercase()
        return trimmed.startsWith("content://") ||
            trimmed.startsWith("file://") ||
            trimmed.startsWith("javascript:")
    }

    internal fun extractSafeAmoSlug(amoUrl: String?): String? {
        val parsed = amoUrl?.trim()?.toHttpUrlOrNull() ?: return null
        if (!parsed.isHttps || !parsed.host.equals("addons.mozilla.org", ignoreCase = true)) return null
        val segments = parsed.pathSegments
        val addonIdx = segments.indexOfFirst { it.equals("addon", ignoreCase = true) }
        if (addonIdx < 0 || addonIdx + 1 >= segments.size) return null
        val slug = segments[addonIdx + 1].trim()
        return slug.takeIf { SAFE_AMO_SLUG.matches(it) && it != "." && it != ".." }
    }

    internal fun isTrustedAmoDownloadUrl(url: String?): Boolean {
        val parsed = url?.trim()?.toHttpUrlOrNull() ?: return false
        return parsed.isHttps && parsed.host.equals("addons.mozilla.org", ignoreCase = true)
    }

    fun inspectUri(context: Context, uri: Uri, password: CharArray? = null): BackupInspectResult {
        val raw = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var total = 0L
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_ARCHIVE_BYTES) return@use null
                    out.write(buf, 0, read)
                }
                out.toByteArray()
            }
        }.getOrNull() ?: return BackupInspectResult.Invalid("read_failed")
        return inspectBytes(raw, password)
    }

    fun inspectBytes(rawBytes: ByteArray, password: CharArray? = null): BackupInspectResult {
        if (rawBytes.isEmpty()) return BackupInspectResult.Invalid("empty")
        val encrypted = BackupCrypto.isEncrypted(rawBytes)
        val zipBytes = if (encrypted) {
            if (password == null || password.isEmpty()) return BackupInspectResult.NeedsPassword
            try {
                BackupCrypto.decrypt(rawBytes, password)
            } catch (_: AEADBadTagException) {
                return BackupInspectResult.WrongPassword
            } catch (e: Exception) {
                return BackupInspectResult.Invalid(e.message)
            }
        } else {
            rawBytes
        }

        val entries = readZipEntries(zipBytes) ?: return BackupInspectResult.Invalid("bad_zip")
        val manifestBytes = entries["manifest.json"] ?: return BackupInspectResult.Invalid("missing_manifest")
        val manifest = runCatching { JSONObject(String(manifestBytes, Charsets.UTF_8)) }.getOrNull()
            ?: return BackupInspectResult.Invalid("bad_manifest")

        val version = manifest.optInt("formatVersion", 0)
        if (version <= 0) return BackupInspectResult.Invalid("bad_version")
        if (version > BACKUP_FORMAT_VERSION) return BackupInspectResult.NewerVersion(version)

        val countsJson = manifest.optJSONObject("counts") ?: JSONObject()
        val manifestFavorites = countsJson.optInt("favorites", 0)
        // Older backups wrote favorites/home_tiles*.json with manifest favorites=0; recount directly as fallback.
        val favoritesCount = if (manifestFavorites > 0) {
            manifestFavorites
        } else {
            countFavoritesInEntries(entries)
        }
        val counts = BackupCounts(
            bookmarks = countsJson.optInt("bookmarks", 0),
            bookmarkFolders = countsJson.optInt("bookmarkFolders", 0),
            favorites = favoritesCount,
            history = countsJson.optInt("history", 0),
            tabs = countsJson.optInt("tabs", 0),
            tabGroups = countsJson.optInt("tabGroups", 0),
            profiles = countsJson.optInt("profiles", 0),
            sitePermissions = countsJson.optInt("sitePermissions", 0),
            shortcuts = countsJson.optInt("shortcuts", 0),
            extensions = countsJson.optInt("extensions", 0),
            hasSettings = countsJson.optBoolean("hasSettings", entries.containsKey("settings.json"))
        )
        val extensions = parseExtensions(entries["extensions.json"])
        return BackupInspectResult.Ready(
            BackupPreview(
                formatVersion = version,
                appVersion = manifest.optString("appVersion", ""),
                createdAtMillis = manifest.optLong("createdAt", 0L),
                encrypted = encrypted,
                counts = counts,
                extensions = extensions,
                zipBytes = zipBytes
            )
        )
    }

    fun restore(
        context: Context,
        preview: BackupPreview,
        selection: BackupSelection,
        mode: BackupRestoreMode
    ): BackupRestoreResult {
        val appContext = context.applicationContext
        val entries = readZipEntries(preview.zipBytes) ?: error("Invalid backup archive")
        val replace = mode == BackupRestoreMode.REPLACE

        var bookmarksRestored = 0
        var favoritesRestored = 0
        var historyRestored = 0
        var tabsRestored = 0
        var profilesRestored = 0
        var permissionsRestored = 0
        var settingsRestored = false

        // Restore profiles first so foreign profile references (bookmarks, tabs, permissions) exist cleanly.
        if (selection.profilesAndPermissions) {
            entries["profiles.json"]?.let { profilesRestored = restoreProfiles(appContext, it, replace) }
            entries["site_permissions.json"]?.let { permissionsRestored = restoreSitePermissions(appContext, it, replace) }
            entries["shortcuts.json"]?.let { restoreShortcuts(appContext, it, replace) }
        }
        if (selection.bookmarks) {
            entries["bookmarks.json"]?.let { bookmarksRestored = restoreBookmarks(appContext, it, replace) }
        }
        if (selection.favorites) {
            favoritesRestored = restoreFavorites(appContext, entries, replace)
        }
        if (selection.history) {
            entries["history.json"]?.let { historyRestored = restoreHistory(appContext, it, replace) }
        }
        if (selection.tabs) {
            entries["tabs.json"]?.let { tabsRestored = restoreTabs(appContext, it, replace) }
        }
        if (selection.settings) {
            entries["settings.json"]?.let {
                restoreSettings(appContext, it, replace)
                settingsRestored = true
            }
        }

        val missingExtensions = if (selection.extensions) {
            val installedById = ModaFoxExtensions.extensions.associateBy { it.id }
            val alreadyInstalled = preview.extensions.mapNotNull { entry ->
                installedById[entry.id]?.let { info -> info to entry }
            }
            if (alreadyInstalled.isNotEmpty()) {
                Handler(Looper.getMainLooper()).post {
                    alreadyInstalled.forEach { (info, entry) ->
                        ModaFoxExtensions.applyRestoredState(
                            ext = info.raw,
                            enabled = entry.enabled,
                            allowedInPrivate = entry.allowedInPrivate
                        )
                    }
                }
            }
            preview.extensions.filter { it.id !in installedById }
        } else {
            emptyList()
        }

        val needsRestart = settingsRestored || tabsRestored > 0 || profilesRestored > 0 || favoritesRestored > 0
        return BackupRestoreResult(
            bookmarksRestored = bookmarksRestored,
            favoritesRestored = favoritesRestored,
            historyRestored = historyRestored,
            tabsRestored = tabsRestored,
            profilesRestored = profilesRestored,
            permissionsRestored = permissionsRestored,
            settingsRestored = settingsRestored,
            missingExtensions = missingExtensions,
            needsRestart = needsRestart
        )
    }

    suspend fun reinstallMissingExtensions(context: Context, entries: List<BackupExtensionEntry>): Int = withContext(Dispatchers.IO) {
        withContext(Dispatchers.Main) {
            runQuietly { ModaFoxGecko.init(context.applicationContext) }
        }
        var started = 0
        for (entry in entries) {
            val url = resolveAmoXpiUrl(entry) ?: continue
            val initiated = withContext(Dispatchers.Main) {
                ModaFoxExtensions.install(
                    uri = url,
                    onInstalled = { installedExt ->
                        ModaFoxExtensions.applyRestoredState(
                            ext = installedExt,
                            enabled = entry.enabled,
                            allowedInPrivate = entry.allowedInPrivate
                        )
                    }
                )
            }
            if (initiated) started++
        }
        started
    }

    private fun resolveAmoXpiUrl(entry: BackupExtensionEntry): String? {
        extractSafeAmoSlug(entry.amoUrl)?.let { slug ->
            return "https://addons.mozilla.org/firefox/downloads/latest/$slug/latest.xpi"
        }
        return runCatching {
            val encodedId = URLEncoder.encode(entry.id, "UTF-8").replace("+", "%20")
            val request = Request.Builder()
                .url("https://addons.mozilla.org/api/v5/addons/addon/$encodedId/")
                .header("Accept", "application/json")
                .build()
            ModaFoxDownloadManager.httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val json = JSONObject(response.body.string())
                val fileUrl = json.optJSONObject("current_version")
                    ?.optJSONObject("file")
                    ?.optString("url")
                    .orEmpty()
                fileUrl.takeIf(::isTrustedAmoDownloadUrl)
            }
        }.getOrNull()
    }

    internal fun readZipEntries(zipBytes: ByteArray): Map<String, ByteArray>? = runCatching {
        val out = LinkedHashMap<String, ByteArray>()
        var totalUncompressed = 0L
        var count = 0
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val entry = zis.nextEntry ?: break
                count++
                if (count > MAX_ENTRIES) return null
                val name = entry.name
                if (name.isEmpty() || name.startsWith("/") || name.contains("..") || name.contains("\\")) {
                    return null
                }
                if (!entry.isDirectory) {
                    val baos = ByteArrayOutputStream()
                    var entrySize = 0L
                    while (true) {
                        val read = zis.read(buf)
                        if (read <= 0) break
                        entrySize += read
                        totalUncompressed += read
                        if (entrySize > MAX_ENTRY_BYTES || totalUncompressed > MAX_TOTAL_UNCOMPRESSED_BYTES) {
                            return null
                        }
                        baos.write(buf, 0, read)
                    }
                    out[name] = baos.toByteArray()
                }
                zis.closeEntry()
            }
        }
        out
    }.getOrNull()

    private fun parseExtensions(bytes: ByteArray?): List<BackupExtensionEntry> {
        if (bytes == null) return emptyList()
        return runCatching {
            val arr = JSONObject(String(bytes, Charsets.UTF_8)).optJSONArray("extensions") ?: return emptyList()
            (0 until arr.length()).mapNotNull { i ->
                val obj = arr.optJSONObject(i) ?: return@mapNotNull null
                val id = obj.optString("id").trim()
                if (id.isEmpty()) return@mapNotNull null
                BackupExtensionEntry(
                    id = id,
                    name = obj.optString("name").ifBlank { id },
                    amoUrl = obj.optString("amoUrl").takeIf { it.startsWith("https://", ignoreCase = true) },
                    enabled = obj.optBoolean("enabled", true),
                    allowedInPrivate = obj.optBoolean("allowedInPrivate", false)
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun restoreBookmarks(context: Context, bytes: ByteArray, replace: Boolean): Int {
        val root = JSONObject(String(bytes, Charsets.UTF_8))
        val foldersArr = root.optJSONArray("folders") ?: JSONArray()
        val bookmarksArr = root.optJSONArray("bookmarks") ?: JSONArray()

        data class FolderRow(val oldId: Long, val name: String, val oldParentId: Long?, val createdAt: Long, val profileId: String)
        val folderRows = (0 until foldersArr.length()).mapNotNull { i ->
            val o = foldersArr.optJSONObject(i) ?: return@mapNotNull null
            val name = o.optString("name").trim()
            if (name.isEmpty()) return@mapNotNull null
            FolderRow(
                oldId = o.optLong("id", -1L),
                name = name,
                oldParentId = if (o.has("parentId") && !o.isNull("parentId")) o.optLong("parentId") else null,
                createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                profileId = o.optString("profileId", BookmarkDatabase.DEFAULT_PROFILE).ifBlank { BookmarkDatabase.DEFAULT_PROFILE }
            )
        }

        var restored = 0
        BookmarkDatabase(context).writableDatabase.use { db ->
            db.beginTransaction()
            try {
                if (replace) {
                    db.delete(BookmarkDatabase.TABLE, null, null)
                    db.delete(BookmarkDatabase.FOLDER_TABLE, null, null)
                }

                // Resolve folders topologically so parent IDs are always inserted before children.
                val folderIdMap = HashMap<Long, Long>()
                val pending = ArrayDeque(folderRows)
                var guard = folderRows.size * folderRows.size + 16
                while (pending.isNotEmpty() && guard-- > 0) {
                    val f = pending.removeFirst()
                    val parentReady = f.oldParentId == null || folderIdMap.containsKey(f.oldParentId) ||
                        folderRows.none { it.oldId == f.oldParentId }
                    if (!parentReady) {
                        pending.addLast(f)
                        continue
                    }
                    val mappedParent = f.oldParentId?.let { folderIdMap[it] }
                    val existingId = if (!replace) findExistingFolderId(db, f.profileId, f.name, mappedParent) else null
                    val newId = existingId ?: db.insert(
                        BookmarkDatabase.FOLDER_TABLE,
                        null,
                        ContentValues().apply {
                            put(BookmarkDatabase.COL_FOLDER_NAME, f.name)
                            if (mappedParent != null) put(BookmarkDatabase.COL_FOLDER_PARENT_ID, mappedParent)
                            else putNull(BookmarkDatabase.COL_FOLDER_PARENT_ID)
                            put(BookmarkDatabase.COL_FOLDER_CREATED_AT, f.createdAt)
                            put(BookmarkDatabase.COL_FOLDER_PROFILE_ID, f.profileId)
                        }
                    )
                    if (newId > 0L && f.oldId > 0L) folderIdMap[f.oldId] = newId
                }

                for (i in 0 until bookmarksArr.length()) {
                    val o = bookmarksArr.optJSONObject(i) ?: continue
                    val url = o.optString("url").trim()
                    if (!isAllowedUrl(url, allowBookmarklet = true)) continue
                    val oldFolderId = if (o.has("folderId") && !o.isNull("folderId")) o.optLong("folderId") else null
                    val mappedFolderId = oldFolderId?.let { folderIdMap[it] }
                    val cv = ContentValues().apply {
                        put(BookmarkDatabase.COL_URL, url)
                        put(BookmarkDatabase.COL_TITLE, o.optString("title", ""))
                        put(BookmarkDatabase.COL_FAVICON_URL, o.optString("faviconUrl", ""))
                        put(BookmarkDatabase.COL_ADDED_AT, o.optLong("addedAt", System.currentTimeMillis()))
                        put(BookmarkDatabase.COL_LAST_VISIT, o.optLong("lastVisit", 0L))
                        if (mappedFolderId != null) put(BookmarkDatabase.COL_BOOKMARK_FOLDER_ID, mappedFolderId)
                        else putNull(BookmarkDatabase.COL_BOOKMARK_FOLDER_ID)
                        put(BookmarkDatabase.COL_PROFILE_ID, o.optString("profileId", BookmarkDatabase.DEFAULT_PROFILE).ifBlank { BookmarkDatabase.DEFAULT_PROFILE })
                    }
                    val inserted = db.insertWithOnConflict(BookmarkDatabase.TABLE, null, cv, SQLiteDatabase.CONFLICT_IGNORE)
                    if (inserted > 0L) restored++
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
        return restored
    }

    private fun findExistingFolderId(db: SQLiteDatabase, profileId: String, name: String, parentId: Long?): Long? {
        val where = if (parentId == null) {
            "${BookmarkDatabase.COL_FOLDER_PROFILE_ID} = ? AND ${BookmarkDatabase.COL_FOLDER_NAME} = ? AND ${BookmarkDatabase.COL_FOLDER_PARENT_ID} IS NULL"
        } else {
            "${BookmarkDatabase.COL_FOLDER_PROFILE_ID} = ? AND ${BookmarkDatabase.COL_FOLDER_NAME} = ? AND ${BookmarkDatabase.COL_FOLDER_PARENT_ID} = ?"
        }
        val args = if (parentId == null) arrayOf(profileId, name) else arrayOf(profileId, name, parentId.toString())
        return db.query(
            BookmarkDatabase.FOLDER_TABLE,
            arrayOf(BookmarkDatabase.COL_FOLDER_ID),
            where, args, null, null, null, "1"
        ).use { c -> if (c.moveToFirst()) c.getLong(0) else null }
    }

    internal fun countFavoritesInEntries(entries: Map<String, ByteArray>): Int {
        var total = 0
        entries.forEach { (key, bytes) ->
            if (key.startsWith("favorites/") && !key.startsWith("favorites/icons/") &&
                SAFE_HOME_TILE_FILE.matches(key.removePrefix("favorites/"))
            ) {
                runQuietly { total += countHomeTiles(JSONArray(String(bytes, Charsets.UTF_8))) }
            }
        }
        return total
    }

    internal fun countHomeTiles(arr: JSONArray): Int {
        var count = 0
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            when (obj.optString("type")) {
                "folder" -> {
                    val sites = obj.optJSONArray("sites") ?: continue
                    for (j in 0 until sites.length()) {
                        val s = sites.optJSONObject(j) ?: continue
                        if (s.optString("url").isNotBlank()) count++
                    }
                }
                "action" -> if (obj.optString("action").isNotBlank()) count++
                else -> if (obj.optString("url").isNotBlank()) count++
            }
        }
        return count
    }

    internal fun sanitizeHomeTiles(incoming: JSONArray): Pair<JSONArray, Int> {
        val out = JSONArray()
        var count = 0
        for (i in 0 until incoming.length()) {
            val obj = incoming.optJSONObject(i) ?: continue
            when (obj.optString("type")) {
                "action" -> {
                    val actionKey = obj.optString("action").trim()
                    if (actionKey.isEmpty()) continue
                    out.put(
                        JSONObject()
                            .put("type", "action")
                            .put("id", obj.optString("id").ifBlank { UUID.randomUUID().toString().replace("-", "") })
                            .put("action", actionKey)
                    )
                    count++
                }
                "folder" -> {
                    val sitesArr = obj.optJSONArray("sites") ?: continue
                    val cleanSites = JSONArray()
                    for (j in 0 until sitesArr.length()) {
                        val s = sitesArr.optJSONObject(j) ?: continue
                        val url = s.optString("url").trim()
                        if (!isAllowedUrl(url, allowBookmarklet = false)) continue
                        cleanSites.put(
                            JSONObject()
                                .put("type", "site")
                                .put("id", s.optString("id").ifBlank { UUID.randomUUID().toString().replace("-", "") })
                                .put("url", url)
                                .put("title", s.optString("title", ""))
                                .put("icon", s.optBoolean("icon", false))
                        )
                        count++
                    }
                    if (cleanSites.length() > 0) {
                        out.put(
                            JSONObject()
                                .put("type", "folder")
                                .put("id", obj.optString("id").ifBlank { UUID.randomUUID().toString().replace("-", "") })
                                .put("name", obj.optString("name", ""))
                                .put("sites", cleanSites)
                        )
                    }
                }
                else -> {
                    val url = obj.optString("url").trim()
                    if (!isAllowedUrl(url, allowBookmarklet = false)) continue
                    out.put(
                        JSONObject()
                            .put("type", "site")
                            .put("id", obj.optString("id").ifBlank { UUID.randomUUID().toString().replace("-", "") })
                            .put("url", url)
                            .put("title", obj.optString("title", ""))
                            .put("icon", obj.optBoolean("icon", false))
                    )
                    count++
                }
            }
        }
        return out to count
    }

    internal fun mergeHomeTiles(
        existing: JSONArray,
        incoming: JSONArray
    ): Triple<JSONArray, Int, Map<String, String>> {
        val merged = JSONArray()
        val usedIds = HashSet<String>()
        val existingUrls = HashSet<String>()
        val existingActions = HashSet<String>()
        val existingFoldersByName = HashMap<String, JSONObject>()
        val iconIdRemap = HashMap<String, String>()

        // Copy existing tiles in their exact original order and index deduplication keys.
        for (i in 0 until existing.length()) {
            val obj = existing.optJSONObject(i) ?: continue
            val copy = JSONObject(obj.toString())
            merged.put(copy)
            copy.optString("id").takeIf { it.isNotBlank() }?.let { usedIds += it }
            when (copy.optString("type")) {
                "action" -> copy.optString("action").trim().takeIf { it.isNotEmpty() }?.let { existingActions += it }
                "folder" -> {
                    val nameKey = copy.optString("name").trim().lowercase()
                    if (nameKey.isNotEmpty()) existingFoldersByName.putIfAbsent(nameKey, copy)
                    val sub = copy.optJSONArray("sites")
                    if (sub != null) {
                        for (j in 0 until sub.length()) {
                            val s = sub.optJSONObject(j) ?: continue
                            s.optString("id").takeIf { it.isNotBlank() }?.let { usedIds += it }
                            s.optString("url").trim().lowercase().takeIf { it.isNotEmpty() }?.let { existingUrls += it }
                        }
                    }
                }
                else -> copy.optString("url").trim().lowercase().takeIf { it.isNotEmpty() }?.let { existingUrls += it }
            }
        }

        fun allocateId(rawId: String, hasCustomIcon: Boolean): String {
            val trimmed = rawId.trim()
            if (trimmed.isNotEmpty() && usedIds.add(trimmed)) return trimmed
            var fresh: String
            do {
                fresh = UUID.randomUUID().toString().replace("-", "")
            } while (!usedIds.add(fresh))
            if (hasCustomIcon && trimmed.isNotEmpty()) iconIdRemap[trimmed] = fresh
            return fresh
        }

        var added = 0
        for (i in 0 until incoming.length()) {
            val obj = incoming.optJSONObject(i) ?: continue
            when (obj.optString("type")) {
                "action" -> {
                    val actionKey = obj.optString("action").trim()
                    if (actionKey.isEmpty() || !existingActions.add(actionKey)) continue
                    merged.put(
                        JSONObject()
                            .put("type", "action")
                            .put("id", allocateId(obj.optString("id"), hasCustomIcon = false))
                            .put("action", actionKey)
                    )
                    added++
                }
                "folder" -> {
                    val sub = obj.optJSONArray("sites") ?: continue
                    val newSites = ArrayList<JSONObject>()
                    for (j in 0 until sub.length()) {
                        val s = sub.optJSONObject(j) ?: continue
                        val url = s.optString("url").trim()
                        if (!isAllowedUrl(url, allowBookmarklet = false)) continue
                        if (!existingUrls.add(url.lowercase())) continue
                        val customIcon = s.optBoolean("icon", false)
                        newSites += JSONObject()
                            .put("type", "site")
                            .put("id", allocateId(s.optString("id"), hasCustomIcon = customIcon))
                            .put("url", url)
                            .put("title", s.optString("title", ""))
                            .put("icon", customIcon)
                    }
                    if (newSites.isEmpty()) continue
                    val folderName = obj.optString("name", "").trim()
                    val targetFolder = folderName.lowercase().takeIf { it.isNotEmpty() }?.let { existingFoldersByName[it] }
                    if (targetFolder != null) {
                        val sitesArr = targetFolder.optJSONArray("sites") ?: JSONArray().also { targetFolder.put("sites", it) }
                        newSites.forEach { sitesArr.put(it) }
                    } else {
                        val sitesArr = JSONArray()
                        newSites.forEach { sitesArr.put(it) }
                        val created = JSONObject()
                            .put("type", "folder")
                            .put("id", allocateId(obj.optString("id"), hasCustomIcon = false))
                            .put("name", folderName)
                            .put("sites", sitesArr)
                        merged.put(created)
                        if (folderName.isNotEmpty()) existingFoldersByName[folderName.lowercase()] = created
                    }
                    added += newSites.size
                }
                else -> {
                    val url = obj.optString("url").trim()
                    if (!isAllowedUrl(url, allowBookmarklet = false)) continue
                    if (!existingUrls.add(url.lowercase())) continue
                    val customIcon = obj.optBoolean("icon", false)
                    merged.put(
                        JSONObject()
                            .put("type", "site")
                            .put("id", allocateId(obj.optString("id"), hasCustomIcon = customIcon))
                            .put("url", url)
                            .put("title", obj.optString("title", ""))
                            .put("icon", customIcon)
                    )
                    added++
                }
            }
        }

        return Triple(merged, added, iconIdRemap)
    }

    private fun restoreFavorites(context: Context, entries: Map<String, ByteArray>, replace: Boolean): Int {
        val tileFiles = entries.filterKeys { key ->
            key.startsWith("favorites/") && !key.startsWith("favorites/icons/") &&
                SAFE_HOME_TILE_FILE.matches(key.removePrefix("favorites/"))
        }
        if (tileFiles.isEmpty()) return 0

        HomeTileStore.flushPendingWrites()
        val dir = homepageImageDir(context).apply { mkdirs() }
        if (replace) {
            dir.listFiles()?.forEach { f ->
                if (SAFE_HOME_TILE_FILE.matches(f.name) || SAFE_TILE_ICON_FILE.matches(f.name)) {
                    f.delete()
                }
            }
        }

        var restoredCount = 0
        val iconIdRemap = HashMap<String, String>()
        for ((entryName, bytes) in tileFiles) {
            val fileName = entryName.removePrefix("favorites/")
            val target = File(dir, fileName)
            val incoming = runCatching { JSONArray(String(bytes, Charsets.UTF_8)) }.getOrNull() ?: continue
            if (replace || !target.exists()) {
                val (sanitized, count) = sanitizeHomeTiles(incoming)
                writeAtomic(target, sanitized.toString())
                restoredCount += count
            } else {
                val existing = runCatching { JSONArray(target.readText()) }.getOrElse { JSONArray() }
                val (merged, added, remap) = mergeHomeTiles(existing, incoming)
                writeAtomic(target, merged.toString())
                restoredCount += added
                iconIdRemap.putAll(remap)
            }
        }

        entries.forEach { (key, iconBytes) ->
            if (!key.startsWith("favorites/icons/")) return@forEach
            val iconName = key.removePrefix("favorites/icons/")
            if (!SAFE_TILE_ICON_FILE.matches(iconName) || !isSafePng(iconBytes)) return@forEach
            val rawId = iconName.removePrefix("tile_icon_").removeSuffix(".png")
            val dest = File(dir, iconName)
            if (replace || !dest.exists()) {
                runQuietly { dest.writeBytes(iconBytes) }
            }
            iconIdRemap[rawId]?.let { remappedId ->
                val remappedName = "tile_icon_$remappedId.png"
                if (SAFE_TILE_ICON_FILE.matches(remappedName)) {
                    runQuietly { File(dir, remappedName).writeBytes(iconBytes) }
                }
            }
        }

        // Prevent HomeTileStore.load() from re-injecting deleted default action tiles over the restored layout.
        PreferenceManager.getDefaultSharedPreferences(context)
            .edit()
            .putBoolean(HomeTileStore.PREF_ACTIONS_MIGRATED, true)
            .commit()
        HomeTileStore.invalidateAll()
        return restoredCount
    }

    private fun restoreHistory(context: Context, bytes: ByteArray, replace: Boolean): Int {
        val arr = JSONObject(String(bytes, Charsets.UTF_8)).optJSONArray("history") ?: return 0
        var restored = 0
        SearchHistoryDatabase(context).writableDatabase.use { db ->
            db.beginTransaction()
            try {
                if (replace) db.delete(SearchHistoryDatabase.TABLE, null, null)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val query = o.optString("query").trim()
                    if (query.isEmpty()) continue
                    val cv = ContentValues().apply {
                        put(SearchHistoryDatabase.COL_QUERY, query)
                        put(SearchHistoryDatabase.COL_TITLE, o.optString("title", ""))
                        put(SearchHistoryDatabase.COL_TIMESTAMP, o.optLong("timestamp", System.currentTimeMillis()))
                        put(SearchHistoryDatabase.COL_PROFILE_ID, o.optString("profileId", SearchHistoryDatabase.DEFAULT_PROFILE).ifBlank { SearchHistoryDatabase.DEFAULT_PROFILE })
                    }
                    val id = db.insertWithOnConflict(SearchHistoryDatabase.TABLE, null, cv, SQLiteDatabase.CONFLICT_IGNORE)
                    if (id > 0L) restored++
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
        return restored
    }

    private fun restoreTabs(context: Context, bytes: ByteArray, replace: Boolean): Int {
        val root = JSONObject(String(bytes, Charsets.UTF_8))
        val groupsArr = root.optJSONArray("groups") ?: JSONArray()
        val tabsArr = root.optJSONArray("tabs") ?: JSONArray()
        var restored = 0

        TabDatabase(context).writableDatabase.use { db ->
            db.beginTransaction()
            try {
                if (replace) {
                    db.delete(TabDatabase.TABLE, null, null)
                    db.delete(TabDatabase.GROUPS_TABLE, null, null)
                }
                val existingUrls = HashSet<Pair<String, String>>()
                var nextPos = 0
                if (!replace) {
                    db.query(
                        TabDatabase.TABLE,
                        arrayOf(TabDatabase.COL_URL, TabDatabase.COL_PROFILE_ID, TabDatabase.COL_POSITION),
                        null, null, null, null, null
                    ).use { c ->
                        while (c.moveToNext()) {
                            existingUrls += c.getString(0) to c.getString(1)
                            val p = c.getInt(2)
                            if (p >= nextPos) nextPos = p + 1
                        }
                    }
                }
                for (i in 0 until groupsArr.length()) {
                    val g = groupsArr.optJSONObject(i) ?: continue
                    val id = g.optString("id").trim()
                    if (id.isEmpty()) continue
                    val cv = ContentValues().apply {
                        put(TabDatabase.COL_GROUP_ID, id)
                        put(TabDatabase.COL_GROUP_POSITION, g.optInt("position", i))
                        put(TabDatabase.COL_GROUP_NAME, g.optString("name", ""))
                        put(TabDatabase.COL_GROUP_COLOR, g.optInt("color", 0))
                        put(TabDatabase.COL_GROUP_COLLAPSED, if (g.optBoolean("collapsed", false)) 1 else 0)
                    }
                    db.insertWithOnConflict(TabDatabase.GROUPS_TABLE, null, cv, SQLiteDatabase.CONFLICT_IGNORE)
                }
                var firstInsertedId = -1L
                var hasActive = false
                for (i in 0 until tabsArr.length()) {
                    val t = tabsArr.optJSONObject(i) ?: continue
                    val url = t.optString("url").trim()
                    if (!isAllowedUrl(url, allowBookmarklet = false)) continue
                    val profileId = t.optString("profileId", WebProfiles.DEFAULT_ID).ifBlank { WebProfiles.DEFAULT_ID }
                    if (!replace && !existingUrls.add(url to profileId)) continue
                    val pos = if (replace) t.optInt("position", i) else nextPos++
                    val isActive = replace && t.optBoolean("active", false) && !hasActive
                    if (isActive) hasActive = true
                    val cv = ContentValues().apply {
                        put(TabDatabase.COL_POSITION, pos)
                        put(TabDatabase.COL_URL, url)
                        put(TabDatabase.COL_TITLE, t.optString("title", ""))
                        put(TabDatabase.COL_ACTIVE, if (isActive) 1 else 0)
                        put(TabDatabase.COL_TAB_ID, UUID.randomUUID().toString())
                        put(TabDatabase.COL_LAST_ACTIVE, t.optLong("lastActive", System.currentTimeMillis()))
                        put(TabDatabase.COL_PROFILE_ID, profileId)
                        val gid = if (t.has("groupId") && !t.isNull("groupId")) t.optString("groupId").trim() else ""
                        if (gid.isNotEmpty()) put(TabDatabase.COL_GROUP_ID, gid) else putNull(TabDatabase.COL_GROUP_ID)
                        put(TabDatabase.COL_PINNED, if (t.optBoolean("pinned", false)) 1 else 0)
                    }
                    val rowId = db.insert(TabDatabase.TABLE, null, cv)
                    if (rowId > 0L) {
                        if (firstInsertedId < 0L) firstInsertedId = rowId
                        restored++
                    }
                }
                if (replace && !hasActive && firstInsertedId > 0L) {
                    db.update(
                        TabDatabase.TABLE,
                        ContentValues().apply { put(TabDatabase.COL_ACTIVE, 1) },
                        "${TabDatabase.COL_ID} = ?",
                        arrayOf(firstInsertedId.toString())
                    )
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
        return restored
    }

    private fun restoreProfiles(context: Context, bytes: ByteArray, replace: Boolean): Int {
        val arr = JSONObject(String(bytes, Charsets.UTF_8)).optJSONArray("profiles") ?: return 0
        var restored = 0
        ProfileDatabase(context).writableDatabase.use { db ->
            db.beginTransaction()
            try {
                if (replace) {
                    db.delete(ProfileDatabase.TABLE, "${ProfileDatabase.COL_ID} != ?", arrayOf(WebProfiles.DEFAULT_ID))
                }
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id").trim()
                    val name = o.optString("name").trim()
                    if (id.isEmpty() || name.isEmpty()) continue
                    val cv = ContentValues().apply {
                        put(ProfileDatabase.COL_ID, id)
                        put(ProfileDatabase.COL_NAME, name)
                        put(ProfileDatabase.COL_COLOR, o.optInt("color", 0))
                        put(ProfileDatabase.COL_TEMPORARY, 0)
                    }
                    val row = db.insertWithOnConflict(ProfileDatabase.TABLE, null, cv, SQLiteDatabase.CONFLICT_IGNORE)
                    if (row > 0L) restored++
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
        return restored
    }

    private fun restoreSitePermissions(context: Context, bytes: ByteArray, replace: Boolean): Int {
        val arr = JSONObject(String(bytes, Charsets.UTF_8)).optJSONArray("permissions") ?: return 0
        var restored = 0
        SitePermissionDatabase(context).writableDatabase.use { db ->
            db.beginTransaction()
            try {
                if (replace) db.delete(SitePermissionDatabase.TABLE, null, null)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val origin = o.optString("origin").trim()
                    val type = o.optString("type").trim()
                    val state = o.optString("state").trim()
                    if (origin.isEmpty() || type.isEmpty() || state.isEmpty()) continue
                    val cv = ContentValues().apply {
                        put(SitePermissionDatabase.COL_ORIGIN, origin)
                        put(SitePermissionDatabase.COL_TYPE, type)
                        put(SitePermissionDatabase.COL_STATE, state)
                        put(SitePermissionDatabase.COL_UPDATED, o.optLong("updatedAt", System.currentTimeMillis()))
                        put(SitePermissionDatabase.COL_PROFILE_ID, o.optString("profileId", SitePermissionDatabase.DEFAULT_PROFILE).ifBlank { SitePermissionDatabase.DEFAULT_PROFILE })
                    }
                    if (db.insertWithOnConflict(SitePermissionDatabase.TABLE, null, cv, SQLiteDatabase.CONFLICT_REPLACE) > 0L) {
                        restored++
                    }
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
        return restored
    }

    private fun restoreShortcuts(context: Context, bytes: ByteArray, replace: Boolean) {
        val arr = JSONObject(String(bytes, Charsets.UTF_8)).optJSONArray("shortcuts") ?: return
        ShortcutDatabase(context).writableDatabase.use { db ->
            db.beginTransaction()
            try {
                if (replace) db.delete(ShortcutDatabase.TABLE, null, null)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id").trim()
                    val url = o.optString("url").trim()
                    val name = o.optString("name").trim()
                    if (id.isEmpty() || !isAllowedUrl(url, allowBookmarklet = false) || name.isEmpty()) continue
                    val cv = ContentValues().apply {
                        put(ShortcutDatabase.COL_ID, id)
                        put(ShortcutDatabase.COL_URL, url)
                        put(ShortcutDatabase.COL_NAME, name)
                        put(ShortcutDatabase.COL_CREATED_AT, o.optLong("createdAt", System.currentTimeMillis()))
                        put(ShortcutDatabase.COL_FRAMELESS, if (o.optBoolean("frameless", true)) 1 else 0)
                        put(ShortcutDatabase.COL_PROFILE_ID, o.optString("profileId", WebProfiles.DEFAULT_ID).ifBlank { WebProfiles.DEFAULT_ID })
                    }
                    db.insertWithOnConflict(ShortcutDatabase.TABLE, null, cv, SQLiteDatabase.CONFLICT_IGNORE)
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    private fun restoreSettings(context: Context, bytes: ByteArray, replace: Boolean) {
        val entries = JSONObject(String(bytes, Charsets.UTF_8)).optJSONArray("entries") ?: return
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        val editor = prefs.edit()
        if (replace) {
            for (existingKey in prefs.all.keys) {
                if (!BackupExporter.isExcludedPrefKey(existingKey)) {
                    editor.remove(existingKey)
                }
            }
        }
        for (i in 0 until entries.length()) {
            val item = entries.optJSONObject(i) ?: continue
            val key = item.optString("k")
            if (key.isEmpty() || BackupExporter.isExcludedPrefKey(key)) continue
            when (item.optString("t")) {
                "b" -> editor.putBoolean(key, item.optBoolean("v"))
                "i" -> editor.putInt(key, item.optInt("v"))
                "l" -> editor.putLong(key, item.optLong("v"))
                "f" -> editor.putFloat(key, item.optDouble("v").toFloat())
                "s" -> {
                    val v = item.optString("v")
                    if (!isUnsafeSettingString(v)) editor.putString(key, v)
                }
                "ss" -> {
                    val arr = item.optJSONArray("v") ?: continue
                    val set = LinkedHashSet<String>(arr.length())
                    for (j in 0 until arr.length()) set += arr.optString(j)
                    editor.putStringSet(key, set)
                }
            }
        }
        editor.putBoolean("setup_complete", true)
        editor.commit()
        PrivacyPrefs.applyGeckoPrefs(context)
    }

    private fun writeAtomic(target: File, content: String) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeText(content)
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
    }
}
