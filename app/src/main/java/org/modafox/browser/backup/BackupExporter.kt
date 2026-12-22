package org.modafox.browser.backup

import android.content.Context
import android.net.Uri
import androidx.preference.PreferenceManager
import org.json.JSONArray
import org.json.JSONObject
import org.modafox.browser.bookmarks.BookmarkDatabase
import org.modafox.browser.browser.home.homepageImageDir
import org.modafox.browser.extensions.ModaFoxExtensions
import org.modafox.browser.history.SearchHistoryDatabase
import org.modafox.browser.privacy.PrivacyPrefs
import org.modafox.browser.profiles.ActiveProfile
import org.modafox.browser.profiles.ProfileDatabase
import org.modafox.browser.settings.downloads.DownloadSettingsKeys
import org.modafox.browser.settings.sitepermissions.SitePermissionDatabase
import org.modafox.browser.shortcuts.ShortcutDatabase
import org.modafox.browser.tabs.TabDatabase
import org.modafox.browser.util.runQuietly
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal object BackupExporter {

    private const val TILE_ICON_PREFIX = "tile_icon_"
    private const val HOME_TILES_DEFAULT = "home_tiles.json"
    private const val HOME_TILES_PREFIX = "home_tiles@"

    internal val EXCLUDED_PREF_KEYS = setOf(
        PrivacyPrefs.APP_LOCK,
        PrivacyPrefs.APP_LOCK_MODE,
        PrivacyPrefs.APP_LOCK_TIMEOUT,
        PrivacyPrefs.EXIT_CLEAR_PENDING,
        DownloadSettingsKeys.PREF_DOWNLOAD_LOCATION_MODE,
        DownloadSettingsKeys.PREF_DOWNLOAD_CUSTOM_URI,
        ActiveProfile.PREF_KEY,
        "setup_complete",
        "homepage_action_tiles_migrated_v1"
    )

    internal fun isExcludedPrefKey(key: String): Boolean {
        if (key in EXCLUDED_PREF_KEYS) return true
        if (key.startsWith("homepage_wallpaper")) return true
        if (key.startsWith("last_update_")) return true
        return false
    }

    fun suggestedFileName(nowMillis: Long = System.currentTimeMillis()): String {
        val stamp = SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.US).format(Date(nowMillis))
        return "modafox-backup-$stamp.$BACKUP_FILE_EXTENSION"
    }

    fun inspectCurrentData(context: Context): BackupCounts {
        val appContext = context.applicationContext
        val bookmarks = countRows(appContext, BookmarkDatabase.DB_NAME) {
            BookmarkDatabase(appContext).readableDatabase.use { db ->
                queryCount(db, BookmarkDatabase.TABLE) to queryCount(db, BookmarkDatabase.FOLDER_TABLE)
            }
        } ?: (0 to 0)
        val favorites = countFavorites(appContext)
        val history = countRows(appContext, SearchHistoryDatabase.DB_NAME) {
            SearchHistoryDatabase(appContext).readableDatabase.use { db ->
                queryCount(db, SearchHistoryDatabase.TABLE)
            }
        } ?: 0
        val tabs = countRows(appContext, TabDatabase.DB_NAME) {
            TabDatabase(appContext).readableDatabase.use { db ->
                queryCount(db, TabDatabase.TABLE) to queryCount(db, TabDatabase.GROUPS_TABLE)
            }
        } ?: (0 to 0)
        val profiles = countRows(appContext, ProfileDatabase.DB_NAME) {
            ProfileDatabase(appContext).readableDatabase.use { db ->
                queryCount(db, ProfileDatabase.TABLE, "${ProfileDatabase.COL_TEMPORARY} = 0")
            }
        } ?: 0
        val permissions = countRows(appContext, SitePermissionDatabase.DB_NAME) {
            SitePermissionDatabase(appContext).readableDatabase.use { db ->
                queryCount(db, SitePermissionDatabase.TABLE)
            }
        } ?: 0
        val shortcuts = countRows(appContext, ShortcutDatabase.DB_NAME) {
            ShortcutDatabase(appContext).readableDatabase.use { db ->
                queryCount(db, ShortcutDatabase.TABLE)
            }
        } ?: 0
        val extensions = ModaFoxExtensions.extensions.count { !it.temporary }
        return BackupCounts(
            bookmarks = bookmarks.first,
            bookmarkFolders = bookmarks.second,
            favorites = favorites,
            history = history,
            tabs = tabs.first,
            tabGroups = tabs.second,
            profiles = profiles,
            sitePermissions = permissions,
            shortcuts = shortcuts,
            extensions = extensions,
            hasSettings = true
        )
    }

    fun exportToUri(
        context: Context,
        uri: Uri,
        selection: BackupSelection,
        password: CharArray? = null
    ): BackupCounts {
        val (zipBytes, counts) = exportToZipBytes(context, selection)
        val payload = if (password != null && password.isNotEmpty()) {
            BackupCrypto.encrypt(zipBytes, password)
        } else {
            zipBytes
        }
        context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
            out.write(payload)
            out.flush()
        } ?: error("Could not open backup destination")
        return counts
    }

    fun exportToZipBytes(context: Context, selection: BackupSelection): Pair<ByteArray, BackupCounts> {
        val appContext = context.applicationContext
        val appVersion = runCatching {
            appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName.orEmpty()
        }.getOrDefault("")

        var bookmarkCount = 0
        var folderCount = 0
        var favoritesCount = 0
        var historyCount = 0
        var tabCount = 0
        var groupCount = 0
        var profileCount = 0
        var permCount = 0
        var shortcutCount = 0
        var extCount = 0
        val sections = JSONArray()

        val baos = ByteArrayOutputStream(32 * 1024)
        ZipOutputStream(baos).use { zip ->
            if (selection.bookmarks) {
                val (json, bCount, fCount) = exportBookmarksJson(appContext)
                bookmarkCount = bCount
                folderCount = fCount
                sections.put("bookmarks")
                writeUtf8Entry(zip, "bookmarks.json", json.toString())
            }
            if (selection.favorites) {
                favoritesCount = writeFavoritesEntries(appContext, zip)
                sections.put("favorites")
            }
            if (selection.settings) {
                val settingsJson = exportSettingsJson(appContext)
                sections.put("settings")
                writeUtf8Entry(zip, "settings.json", settingsJson.toString())
            }
            if (selection.profilesAndPermissions) {
                val (pJson, pCount) = exportProfilesJson(appContext)
                val (spJson, spCount) = exportSitePermissionsJson(appContext)
                val (scJson, scCount) = exportShortcutsJson(appContext)
                profileCount = pCount
                permCount = spCount
                shortcutCount = scCount
                sections.put("profiles_permissions")
                writeUtf8Entry(zip, "profiles.json", pJson.toString())
                writeUtf8Entry(zip, "site_permissions.json", spJson.toString())
                writeUtf8Entry(zip, "shortcuts.json", scJson.toString())
            }
            if (selection.tabs) {
                val (tJson, tCount, gCount) = exportTabsJson(appContext)
                tabCount = tCount
                groupCount = gCount
                sections.put("tabs")
                writeUtf8Entry(zip, "tabs.json", tJson.toString())
            }
            if (selection.history) {
                val (hJson, hCount) = exportHistoryJson(appContext)
                historyCount = hCount
                sections.put("history")
                writeUtf8Entry(zip, "history.json", hJson.toString())
            }
            if (selection.extensions) {
                val (eJson, eCount) = exportExtensionsJson()
                extCount = eCount
                sections.put("extensions")
                writeUtf8Entry(zip, "extensions.json", eJson.toString())
            }

            val counts = BackupCounts(
                bookmarks = bookmarkCount,
                bookmarkFolders = folderCount,
                favorites = favoritesCount,
                history = historyCount,
                tabs = tabCount,
                tabGroups = groupCount,
                profiles = profileCount,
                sitePermissions = permCount,
                shortcuts = shortcutCount,
                extensions = extCount,
                hasSettings = selection.settings
            )
            val manifest = JSONObject()
                .put("formatVersion", BACKUP_FORMAT_VERSION)
                .put("appVersion", appVersion)
                .put("createdAt", System.currentTimeMillis())
                .put("sections", sections)
                .put(
                    "counts",
                    JSONObject()
                        .put("bookmarks", counts.bookmarks)
                        .put("bookmarkFolders", counts.bookmarkFolders)
                        .put("favorites", counts.favorites)
                        .put("history", counts.history)
                        .put("tabs", counts.tabs)
                        .put("tabGroups", counts.tabGroups)
                        .put("profiles", counts.profiles)
                        .put("sitePermissions", counts.sitePermissions)
                        .put("shortcuts", counts.shortcuts)
                        .put("extensions", counts.extensions)
                        .put("hasSettings", counts.hasSettings)
                )
            writeUtf8Entry(zip, "manifest.json", manifest.toString())
            zip.finish()
            return baos.toByteArray() to counts
        }
    }

    private fun exportBookmarksJson(context: Context): Triple<JSONObject, Int, Int> {
        val folders = JSONArray()
        val bookmarks = JSONArray()
        if (context.getDatabasePath(BookmarkDatabase.DB_NAME).exists()) {
            BookmarkDatabase(context).readableDatabase.use { db ->
                db.query(
                    BookmarkDatabase.FOLDER_TABLE,
                    null, null, null, null, null,
                    "${BookmarkDatabase.COL_FOLDER_ID} ASC"
                ).use { c ->
                    val idIdx = c.getColumnIndexOrThrow(BookmarkDatabase.COL_FOLDER_ID)
                    val nameIdx = c.getColumnIndexOrThrow(BookmarkDatabase.COL_FOLDER_NAME)
                    val parentIdx = c.getColumnIndexOrThrow(BookmarkDatabase.COL_FOLDER_PARENT_ID)
                    val createdIdx = c.getColumnIndexOrThrow(BookmarkDatabase.COL_FOLDER_CREATED_AT)
                    val profIdx = c.getColumnIndexOrThrow(BookmarkDatabase.COL_FOLDER_PROFILE_ID)
                    while (c.moveToNext()) {
                        val obj = JSONObject()
                            .put("id", c.getLong(idIdx))
                            .put("name", c.getString(nameIdx))
                            .put("createdAt", c.getLong(createdIdx))
                            .put("profileId", c.getString(profIdx))
                        if (!c.isNull(parentIdx)) obj.put("parentId", c.getLong(parentIdx))
                        folders.put(obj)
                    }
                }
                db.query(
                    BookmarkDatabase.TABLE,
                    null, null, null, null, null,
                    "${BookmarkDatabase.COL_ID} ASC"
                ).use { c ->
                    val urlIdx = c.getColumnIndexOrThrow(BookmarkDatabase.COL_URL)
                    val titleIdx = c.getColumnIndexOrThrow(BookmarkDatabase.COL_TITLE)
                    val favIdx = c.getColumnIndexOrThrow(BookmarkDatabase.COL_FAVICON_URL)
                    val addedIdx = c.getColumnIndexOrThrow(BookmarkDatabase.COL_ADDED_AT)
                    val visitIdx = c.getColumnIndexOrThrow(BookmarkDatabase.COL_LAST_VISIT)
                    val folderIdx = c.getColumnIndexOrThrow(BookmarkDatabase.COL_BOOKMARK_FOLDER_ID)
                    val profIdx = c.getColumnIndexOrThrow(BookmarkDatabase.COL_PROFILE_ID)
                    while (c.moveToNext()) {
                        val obj = JSONObject()
                            .put("url", c.getString(urlIdx))
                            .put("title", c.getString(titleIdx))
                            .put("faviconUrl", c.getString(favIdx))
                            .put("addedAt", c.getLong(addedIdx))
                            .put("lastVisit", c.getLong(visitIdx))
                            .put("profileId", c.getString(profIdx))
                        if (!c.isNull(folderIdx)) obj.put("folderId", c.getLong(folderIdx))
                        bookmarks.put(obj)
                    }
                }
            }
        }
        val root = JSONObject()
            .put("folders", folders)
            .put("bookmarks", bookmarks)
        return Triple(root, bookmarks.length(), folders.length())
    }

    private fun countFavorites(context: Context): Int {
        val dir = homepageImageDir(context)
        if (!dir.isDirectory) return 0
        var total = 0
        dir.listFiles()?.forEach { file ->
            if (isHomeTilesFile(file)) {
                total += countTilesInFile(file)
            }
        }
        return total
    }

    private fun isHomeTilesFile(file: File): Boolean =
        file.isFile && (file.name == HOME_TILES_DEFAULT || (file.name.startsWith(HOME_TILES_PREFIX) && file.name.endsWith(".json")))

    private fun countTilesInFile(file: File): Int = runCatching {
        val arr = JSONArray(file.readText())
        var count = 0
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            when (obj.optString("t")) {
                "site" -> count++
                "folder" -> {
                    val items = obj.optJSONArray("items")
                    count += items?.length() ?: 0
                }
            }
        }
        count
    }.getOrDefault(0)

    private fun writeFavoritesEntries(context: Context, zip: ZipOutputStream): Int {
        val dir = homepageImageDir(context)
        if (!dir.isDirectory) return 0
        var total = 0
        val referencedIcons = HashSet<String>()
        dir.listFiles()?.sortedBy { it.name }?.forEach { file ->
            if (isHomeTilesFile(file)) {
                val raw = runCatching { file.readText() }.getOrNull() ?: return@forEach
                writeUtf8Entry(zip, "favorites/${file.name}", raw)
                runQuietly {
                    val arr = JSONArray(raw)
                    fun collectIcons(items: JSONArray) {
                        for (i in 0 until items.length()) {
                            val obj = items.optJSONObject(i) ?: continue
                            when (obj.optString("t")) {
                                "site" -> {
                                    total++
                                    if (obj.optBoolean("ci", false)) {
                                        val id = obj.optString("id")
                                        if (id.isNotBlank()) referencedIcons += "$TILE_ICON_PREFIX$id.png"
                                    }
                                }
                                "folder" -> obj.optJSONArray("items")?.let(::collectIcons)
                            }
                        }
                    }
                    collectIcons(arr)
                }
            }
        }
        for (iconName in referencedIcons.sorted()) {
            val iconFile = File(dir, iconName)
            if (iconFile.isFile && iconFile.length() in 1L..(2L * 1024L * 1024L)) {
                val bytes = runCatching { iconFile.readBytes() }.getOrNull() ?: continue
                writeBytesEntry(zip, "favorites/icons/$iconName", bytes)
            }
        }
        return total
    }

    private fun exportSettingsJson(context: Context): JSONObject {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        val entries = JSONArray()
        for ((key, value) in prefs.all.toSortedMap()) {
            if (isExcludedPrefKey(key) || value == null) continue
            val item = JSONObject().put("k", key)
            when (value) {
                is Boolean -> item.put("t", "b").put("v", value)
                is Int -> item.put("t", "i").put("v", value)
                is Long -> item.put("t", "l").put("v", value)
                is Float -> item.put("t", "f").put("v", value.toDouble())
                is String -> {
                    if (BackupImporter.isUnsafeSettingString(value)) continue
                    item.put("t", "s").put("v", value)
                }
                is Set<*> -> {
                    val arr = JSONArray()
                    value.filterIsInstance<String>().sorted().forEach { arr.put(it) }
                    item.put("t", "ss").put("v", arr)
                }
                else -> continue
            }
            entries.put(item)
        }
        return JSONObject().put("entries", entries)
    }

    private fun exportProfilesJson(context: Context): Pair<JSONObject, Int> {
        val items = JSONArray()
        if (context.getDatabasePath(ProfileDatabase.DB_NAME).exists()) {
            ProfileDatabase(context).readableDatabase.use { db ->
                db.query(
                    ProfileDatabase.TABLE,
                    null,
                    "${ProfileDatabase.COL_TEMPORARY} = 0",
                    null, null, null,
                    "${ProfileDatabase.COL_POSITION} ASC"
                ).use { c ->
                    val idIdx = c.getColumnIndexOrThrow(ProfileDatabase.COL_ID)
                    val nameIdx = c.getColumnIndexOrThrow(ProfileDatabase.COL_NAME)
                    val colorIdx = c.getColumnIndexOrThrow(ProfileDatabase.COL_COLOR)
                    while (c.moveToNext()) {
                        items.put(
                            JSONObject()
                                .put("id", c.getString(idIdx))
                                .put("name", c.getString(nameIdx))
                                .put("color", c.getInt(colorIdx))
                        )
                    }
                }
            }
        }
        return JSONObject().put("profiles", items) to items.length()
    }

    private fun exportSitePermissionsJson(context: Context): Pair<JSONObject, Int> {
        val items = JSONArray()
        if (context.getDatabasePath(SitePermissionDatabase.DB_NAME).exists()) {
            SitePermissionDatabase(context).readableDatabase.use { db ->
                db.query(
                    SitePermissionDatabase.TABLE,
                    null, null, null, null, null,
                    "${SitePermissionDatabase.COL_ID} ASC"
                ).use { c ->
                    val originIdx = c.getColumnIndexOrThrow(SitePermissionDatabase.COL_ORIGIN)
                    val typeIdx = c.getColumnIndexOrThrow(SitePermissionDatabase.COL_TYPE)
                    val stateIdx = c.getColumnIndexOrThrow(SitePermissionDatabase.COL_STATE)
                    val updatedIdx = c.getColumnIndexOrThrow(SitePermissionDatabase.COL_UPDATED)
                    val profIdx = c.getColumnIndexOrThrow(SitePermissionDatabase.COL_PROFILE_ID)
                    while (c.moveToNext()) {
                        items.put(
                            JSONObject()
                                .put("origin", c.getString(originIdx))
                                .put("type", c.getString(typeIdx))
                                .put("state", c.getString(stateIdx))
                                .put("updatedAt", c.getLong(updatedIdx))
                                .put("profileId", c.getString(profIdx))
                        )
                    }
                }
            }
        }
        return JSONObject().put("permissions", items) to items.length()
    }

    private fun exportShortcutsJson(context: Context): Pair<JSONObject, Int> {
        val items = JSONArray()
        if (context.getDatabasePath(ShortcutDatabase.DB_NAME).exists()) {
            ShortcutDatabase(context).readableDatabase.use { db ->
                db.query(
                    ShortcutDatabase.TABLE,
                    null, null, null, null, null,
                    "${ShortcutDatabase.COL_CREATED_AT} ASC"
                ).use { c ->
                    val idIdx = c.getColumnIndexOrThrow(ShortcutDatabase.COL_ID)
                    val urlIdx = c.getColumnIndexOrThrow(ShortcutDatabase.COL_URL)
                    val nameIdx = c.getColumnIndexOrThrow(ShortcutDatabase.COL_NAME)
                    val createdIdx = c.getColumnIndexOrThrow(ShortcutDatabase.COL_CREATED_AT)
                    val framelessIdx = c.getColumnIndexOrThrow(ShortcutDatabase.COL_FRAMELESS)
                    val profIdx = c.getColumnIndexOrThrow(ShortcutDatabase.COL_PROFILE_ID)
                    while (c.moveToNext()) {
                        items.put(
                            JSONObject()
                                .put("id", c.getString(idIdx))
                                .put("url", c.getString(urlIdx))
                                .put("name", c.getString(nameIdx))
                                .put("createdAt", c.getLong(createdIdx))
                                .put("frameless", c.getInt(framelessIdx) != 0)
                                .put("profileId", c.getString(profIdx))
                        )
                    }
                }
            }
        }
        return JSONObject().put("shortcuts", items) to items.length()
    }

    private fun exportTabsJson(context: Context): Triple<JSONObject, Int, Int> {
        val groups = JSONArray()
        val tabs = JSONArray()
        if (context.getDatabasePath(TabDatabase.DB_NAME).exists()) {
            TabDatabase(context).readableDatabase.use { db ->
                db.query(
                    TabDatabase.GROUPS_TABLE,
                    null, null, null, null, null,
                    "${TabDatabase.COL_GROUP_POSITION} ASC"
                ).use { c ->
                    val idIdx = c.getColumnIndexOrThrow(TabDatabase.COL_GROUP_ID)
                    val posIdx = c.getColumnIndexOrThrow(TabDatabase.COL_GROUP_POSITION)
                    val nameIdx = c.getColumnIndexOrThrow(TabDatabase.COL_GROUP_NAME)
                    val colorIdx = c.getColumnIndexOrThrow(TabDatabase.COL_GROUP_COLOR)
                    val collapsedIdx = c.getColumnIndexOrThrow(TabDatabase.COL_GROUP_COLLAPSED)
                    while (c.moveToNext()) {
                        groups.put(
                            JSONObject()
                                .put("id", c.getString(idIdx))
                                .put("position", c.getInt(posIdx))
                                .put("name", c.getString(nameIdx))
                                .put("color", c.getInt(colorIdx))
                                .put("collapsed", c.getInt(collapsedIdx) != 0)
                        )
                    }
                }
                db.query(
                    TabDatabase.TABLE,
                    null, null, null, null, null,
                    "${TabDatabase.COL_POSITION} ASC"
                ).use { c ->
                    val posIdx = c.getColumnIndexOrThrow(TabDatabase.COL_POSITION)
                    val urlIdx = c.getColumnIndexOrThrow(TabDatabase.COL_URL)
                    val titleIdx = c.getColumnIndexOrThrow(TabDatabase.COL_TITLE)
                    val activeIdx = c.getColumnIndexOrThrow(TabDatabase.COL_ACTIVE)
                    val lastActiveIdx = c.getColumnIndexOrThrow(TabDatabase.COL_LAST_ACTIVE)
                    val profIdx = c.getColumnIndexOrThrow(TabDatabase.COL_PROFILE_ID)
                    val groupIdx = c.getColumnIndexOrThrow(TabDatabase.COL_GROUP_ID)
                    val pinnedIdx = c.getColumnIndexOrThrow(TabDatabase.COL_PINNED)
                    while (c.moveToNext()) {
                        val obj = JSONObject()
                            .put("position", c.getInt(posIdx))
                            .put("url", c.getString(urlIdx))
                            .put("title", c.getString(titleIdx))
                            .put("active", c.getInt(activeIdx) != 0)
                            .put("lastActive", c.getLong(lastActiveIdx))
                            .put("profileId", c.getString(profIdx))
                            .put("pinned", c.getInt(pinnedIdx) != 0)
                        if (!c.isNull(groupIdx)) obj.put("groupId", c.getString(groupIdx))
                        tabs.put(obj)
                    }
                }
            }
        }
        val root = JSONObject()
            .put("groups", groups)
            .put("tabs", tabs)
        return Triple(root, tabs.length(), groups.length())
    }

    private fun exportHistoryJson(context: Context): Pair<JSONObject, Int> {
        val items = JSONArray()
        if (context.getDatabasePath(SearchHistoryDatabase.DB_NAME).exists()) {
            SearchHistoryDatabase(context).readableDatabase.use { db ->
                db.query(
                    SearchHistoryDatabase.TABLE,
                    null, null, null, null, null,
                    "${SearchHistoryDatabase.COL_TIMESTAMP} DESC"
                ).use { c ->
                    val queryIdx = c.getColumnIndexOrThrow(SearchHistoryDatabase.COL_QUERY)
                    val titleIdx = c.getColumnIndexOrThrow(SearchHistoryDatabase.COL_TITLE)
                    val tsIdx = c.getColumnIndexOrThrow(SearchHistoryDatabase.COL_TIMESTAMP)
                    val profIdx = c.getColumnIndexOrThrow(SearchHistoryDatabase.COL_PROFILE_ID)
                    while (c.moveToNext()) {
                        items.put(
                            JSONObject()
                                .put("query", c.getString(queryIdx))
                                .put("title", c.getString(titleIdx))
                                .put("timestamp", c.getLong(tsIdx))
                                .put("profileId", c.getString(profIdx))
                        )
                    }
                }
            }
        }
        return JSONObject().put("history", items) to items.length()
    }

    private fun exportExtensionsJson(): Pair<JSONObject, Int> {
        val items = JSONArray()
        ModaFoxExtensions.extensions.filter { !it.temporary }.forEach { ext ->
            val obj = JSONObject()
                .put("id", ext.id)
                .put("name", ext.name)
                .put("enabled", ext.enabled)
                .put("allowedInPrivate", ext.allowedInPrivate)
            ext.amoUrl?.let { obj.put("amoUrl", it) }
            items.put(obj)
        }
        return JSONObject().put("extensions", items) to items.length()
    }

    private fun writeUtf8Entry(zip: ZipOutputStream, name: String, content: String) {
        writeBytesEntry(zip, name, content.toByteArray(Charsets.UTF_8))
    }

    private fun writeBytesEntry(zip: ZipOutputStream, name: String, bytes: ByteArray) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(bytes)
        zip.closeEntry()
    }

    private fun <T> countRows(context: Context, dbName: String, block: () -> T): T? {
        if (!context.getDatabasePath(dbName).exists()) return null
        return runCatching(block).getOrNull()
    }

    private fun queryCount(db: android.database.sqlite.SQLiteDatabase, table: String, where: String? = null): Int {
        val sql = if (where == null) "SELECT COUNT(*) FROM $table" else "SELECT COUNT(*) FROM $table WHERE $where"
        return db.rawQuery(sql, null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
    }
}
