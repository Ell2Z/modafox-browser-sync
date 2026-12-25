package org.modafox.browser.bookmarks

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import org.modafox.browser.profiles.ActiveProfile
import org.modafox.browser.profiles.WebProfiles
import mozilla.appservices.places.BookmarkRoot
import mozilla.components.concept.storage.BookmarkInfo
import mozilla.components.concept.storage.BookmarkNode
import mozilla.components.concept.storage.BookmarkNodeType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import org.modafox.browser.util.runQuietly

object BookmarkManager {

    private const val LEGACY_PREFS_NAME = "modafox_bookmarks"
    private const val LEGACY_KEY = "bookmarks"

    private val BOOKMARK_COLUMNS = arrayOf(
        BookmarkDatabase.COL_ID, BookmarkDatabase.COL_URL, BookmarkDatabase.COL_TITLE,
        BookmarkDatabase.COL_FAVICON_URL, BookmarkDatabase.COL_LAST_VISIT,
        BookmarkDatabase.COL_ADDED_AT, BookmarkDatabase.COL_BOOKMARK_FOLDER_ID
    )

    private val FOLDER_COLUMNS = arrayOf(
        BookmarkDatabase.COL_FOLDER_ID, BookmarkDatabase.COL_FOLDER_NAME,
        BookmarkDatabase.COL_FOLDER_PARENT_ID, BookmarkDatabase.COL_FOLDER_CREATED_AT
    )

    @Volatile private var db: BookmarkDatabase? = null
    private val urlSetCache = ConcurrentHashMap<String, Set<String>>()

    private fun pid(context: Context): String = ActiveProfile.id(context)

    private val syncGuidById = ConcurrentHashMap<Long, String>()
    private val syncFolderGuidById = ConcurrentHashMap<Long, String>()

    private fun isSyncProfile(context: Context): Boolean = pid(context) == WebProfiles.DEFAULT_ID

    private fun syncCall(block: suspend () -> Unit) = runBlocking(Dispatchers.IO) { block() }

    private fun <T> syncCallResult(block: suspend () -> T): T = runBlocking(Dispatchers.IO) { block() }

    private fun stableId(guid: String): Long =
        java.util.UUID.nameUUIDFromBytes(guid.toByteArray(Charsets.UTF_8)).let { it.mostSignificantBits xor it.leastSignificantBits }

    private data class SyncedBookmarkData(val bookmarks: MutableList<Bookmark>, val folders: List<BookmarkFolder>)

    private fun syncedData(context: Context): SyncedBookmarkData {
        val root = runCatching {
            syncCallResult { org.modafox.browser.sync.ModaFoxSync.bookmarksStorage().getTree(BookmarkRoot.Mobile.id, true).getOrNull() }
        }.getOrNull()
        if (root == null) return SyncedBookmarkData(mutableListOf(), emptyList())
        val bookmarks = mutableListOf<Bookmark>()
        val folders = mutableListOf<BookmarkFolder>()
        syncGuidById.clear()
        syncFolderGuidById.clear()

        fun visit(node: BookmarkNode, parentFolderId: Long?) {
            when (node.type) {
                BookmarkNodeType.FOLDER -> {
                    val isRoot = node.guid == root.guid
                    val folderId = if (isRoot) parentFolderId else stableId(node.guid)
                    if (!isRoot) {
                        syncFolderGuidById[folderId!!] = node.guid
                        folders.add(BookmarkFolder(folderId, node.title.orEmpty(), parentFolderId, node.dateAdded))
                    }
                    node.children.orEmpty().forEach { visit(it, folderId) }
                }
                BookmarkNodeType.ITEM -> {
                    val id = stableId(node.guid)
                    syncGuidById[id] = node.guid
                    val url = node.url.orEmpty()
                    if (url.isNotBlank()) {
                        bookmarks.add(Bookmark(id, url, node.title.orEmpty(), addedAt = node.dateAdded, folderId = parentFolderId))
                    }
                }
                BookmarkNodeType.SEPARATOR -> Unit
            }
        }
        visit(root, null)
        return SyncedBookmarkData(bookmarks, folders)
    }

    private fun syncFolderGuid(id: Long?): String =
        id?.let { syncFolderGuidById[it] } ?: BookmarkRoot.Mobile.id

    private const val IN_PROFILE = "${BookmarkDatabase.COL_PROFILE_ID} = ?"

    private fun db(context: Context): BookmarkDatabase {
        return db ?: synchronized(this) {
            db ?: BookmarkDatabase(context.applicationContext).also {
                db = it
                migrateLegacyPrefs(context, it)
            }
        }
    }

    private fun invalidateUrlCache(profileId: String) {
        urlSetCache.remove(profileId)
    }

    private fun loadUrlSet(context: Context, profileId: String): Set<String> {
        val cursor = db(context).readableDatabase.query(
            BookmarkDatabase.TABLE,
            arrayOf(BookmarkDatabase.COL_URL),
            IN_PROFILE,
            arrayOf(profileId),
            null, null, null
        )
        val urls = HashSet<String>()
        cursor.use { while (it.moveToNext()) urls.add(it.getString(0)) }
        urlSetCache[profileId] = urls
        return urls
    }

    private fun migrateLegacyPrefs(context: Context, database: BookmarkDatabase) {
        val prefs = context.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.contains(LEGACY_KEY)) return
        val json = prefs.getString(LEGACY_KEY, null) ?: return
        val writable = database.writableDatabase
        runQuietly {
            val array = JSONArray(json)
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val values = ContentValues().apply {
                    put(BookmarkDatabase.COL_URL, obj.getString("url"))
                    put(BookmarkDatabase.COL_TITLE, obj.optString("title", ""))
                    put(BookmarkDatabase.COL_FAVICON_URL, obj.optString("faviconUrl", ""))
                    put(BookmarkDatabase.COL_ADDED_AT, obj.optLong("addedAt", System.currentTimeMillis()))
                    put(BookmarkDatabase.COL_LAST_VISIT, obj.optLong("lastVisit", 0L))
                }
                writable.insertWithOnConflict(BookmarkDatabase.TABLE, null, values, SQLiteDatabase.CONFLICT_IGNORE)
            }
        }
        prefs.edit().remove(LEGACY_KEY).apply()
    }

    private fun readBookmark(cursor: Cursor): Bookmark {
        return Bookmark(
            id = cursor.getLong(0),
            url = cursor.getString(1),
            title = cursor.getString(2),
            faviconUrl = cursor.getString(3),
            lastVisit = cursor.getLong(4),
            addedAt = cursor.getLong(5),
            folderId = if (cursor.isNull(6)) null else cursor.getLong(6)
        )
    }

    private fun readFolder(cursor: Cursor): BookmarkFolder {
        return BookmarkFolder(
            id = cursor.getLong(0),
            name = cursor.getString(1),
            parentId = if (cursor.isNull(2)) null else cursor.getLong(2),
            createdAt = cursor.getLong(3)
        )
    }

    fun getAll(context: Context): MutableList<Bookmark> {
        if (isSyncProfile(context)) {
            val data = syncedData(context)
            urlSetCache[pid(context)] = data.bookmarks.mapTo(HashSet()) { it.url }
            return data.bookmarks
        }
        val cursor = db(context).readableDatabase.query(
            BookmarkDatabase.TABLE, BOOKMARK_COLUMNS,
            IN_PROFILE, arrayOf(pid(context)), null, null,
            "${BookmarkDatabase.COL_ADDED_AT} DESC"
        )
        val list = mutableListOf<Bookmark>()
        cursor.use { while (it.moveToNext()) list.add(readBookmark(it)) }
        return list
    }

    fun getAllFoldersFlat(context: Context): List<BookmarkFolder> {
        if (isSyncProfile(context)) return syncedData(context).folders
        val cursor = db(context).readableDatabase.query(
            BookmarkDatabase.FOLDER_TABLE, FOLDER_COLUMNS,
            "${BookmarkDatabase.COL_FOLDER_PROFILE_ID} = ?", arrayOf(pid(context)), null, null,
            "${BookmarkDatabase.COL_FOLDER_NAME} COLLATE NOCASE ASC"
        )
        val list = mutableListOf<BookmarkFolder>()
        cursor.use { while (it.moveToNext()) list.add(readFolder(it)) }
        return list
    }

    fun createFolder(context: Context, name: String, parentId: Long?): Long {
        if (isSyncProfile(context)) {
            val guid = syncCallResult {
                org.modafox.browser.sync.ModaFoxSync.bookmarksStorage()
                    .addFolder(syncFolderGuid(parentId), name, null).getOrThrow()
            }
            return stableId(guid).also { syncFolderGuidById[it] = guid }
        }
        val values = ContentValues().apply {
            put(BookmarkDatabase.COL_FOLDER_NAME, name)
            if (parentId == null) putNull(BookmarkDatabase.COL_FOLDER_PARENT_ID) else put(BookmarkDatabase.COL_FOLDER_PARENT_ID, parentId)
            put(BookmarkDatabase.COL_FOLDER_CREATED_AT, System.currentTimeMillis())
            put(BookmarkDatabase.COL_FOLDER_PROFILE_ID, pid(context))
        }
        return db(context).writableDatabase.insert(BookmarkDatabase.FOLDER_TABLE, null, values)
    }

    fun renameFolder(context: Context, folderId: Long, name: String) {
        if (isSyncProfile(context)) {
            val guid = syncFolderGuidById[folderId] ?: syncedData(context).let { syncFolderGuidById[folderId] }
            if (guid != null) syncCall {
                org.modafox.browser.sync.ModaFoxSync.bookmarksStorage()
                    .updateNode(guid, BookmarkInfo(null, null, name, null)).getOrThrow()
            }
            return
        }
        val values = ContentValues().apply { put(BookmarkDatabase.COL_FOLDER_NAME, name) }
        db(context).writableDatabase.update(
            BookmarkDatabase.FOLDER_TABLE, values,
            "${BookmarkDatabase.COL_FOLDER_ID} = ?", arrayOf(folderId.toString())
        )
    }

    fun moveFolder(context: Context, folderId: Long, targetParentId: Long?) {
        if (targetParentId == folderId) return
        if (isSyncProfile(context)) {
            val guid = syncFolderGuidById[folderId] ?: syncedData(context).let { syncFolderGuidById[folderId] }
            if (guid != null) syncCall {
                org.modafox.browser.sync.ModaFoxSync.bookmarksStorage()
                    .updateNode(guid, BookmarkInfo(syncFolderGuid(targetParentId), null, null, null)).getOrThrow()
            }
            return
        }
        val values = ContentValues().apply {
            if (targetParentId == null) putNull(BookmarkDatabase.COL_FOLDER_PARENT_ID) else put(BookmarkDatabase.COL_FOLDER_PARENT_ID, targetParentId)
        }
        db(context).writableDatabase.update(
            BookmarkDatabase.FOLDER_TABLE, values,
            "${BookmarkDatabase.COL_FOLDER_ID} = ?", arrayOf(folderId.toString())
        )
    }

    fun deleteFolderRecursive(context: Context, folderId: Long) {
        if (isSyncProfile(context)) {
            val guid = syncFolderGuidById[folderId] ?: syncedData(context).let { syncFolderGuidById[folderId] }
            if (guid != null) syncCall {
                org.modafox.browser.sync.ModaFoxSync.bookmarksStorage().deleteNode(guid).getOrThrow()
            }
            syncFolderGuidById.remove(folderId)
            invalidateUrlCache(pid(context))
            return
        }
        val writable = db(context).writableDatabase
        writable.beginTransaction()
        try {
            deleteFolderInternal(writable, folderId)
            writable.setTransactionSuccessful()
        } finally {
            writable.endTransaction()
        }
        invalidateUrlCache(pid(context))
    }

    private fun deleteFolderInternal(writable: SQLiteDatabase, folderId: Long) {
        val childCursor = writable.query(
            BookmarkDatabase.FOLDER_TABLE, arrayOf(BookmarkDatabase.COL_FOLDER_ID),
            "${BookmarkDatabase.COL_FOLDER_PARENT_ID} = ?", arrayOf(folderId.toString()),
            null, null, null
        )
        val childIds = mutableListOf<Long>()
        childCursor.use { while (it.moveToNext()) childIds.add(it.getLong(0)) }
        childIds.forEach { deleteFolderInternal(writable, it) }
        writable.delete(BookmarkDatabase.TABLE, "${BookmarkDatabase.COL_BOOKMARK_FOLDER_ID} = ?", arrayOf(folderId.toString()))
        writable.delete(BookmarkDatabase.FOLDER_TABLE, "${BookmarkDatabase.COL_FOLDER_ID} = ?", arrayOf(folderId.toString()))
    }

    fun moveBookmark(context: Context, url: String, targetFolderId: Long?) {
        if (isSyncProfile(context)) {
            syncCall {
                val storage = org.modafox.browser.sync.ModaFoxSync.bookmarksStorage()
                storage.getBookmarksWithUrl(url).getOrNull().orEmpty().forEach { node ->
                    storage.updateNode(node.guid, BookmarkInfo(syncFolderGuid(targetFolderId), null, null, null)).getOrThrow()
                }
            }
            return
        }
        val values = ContentValues().apply {
            if (targetFolderId == null) putNull(BookmarkDatabase.COL_BOOKMARK_FOLDER_ID) else put(BookmarkDatabase.COL_BOOKMARK_FOLDER_ID, targetFolderId)
        }
        db(context).writableDatabase.update(
            BookmarkDatabase.TABLE, values,
            "${BookmarkDatabase.COL_URL} = ? AND $IN_PROFILE", arrayOf(url, pid(context))
        )
    }

    fun updateBookmark(context: Context, oldUrl: String, newTitle: String, newUrl: String): Boolean {
        if (isSyncProfile(context)) {
            return runCatching {
                syncCallResult {
                    val storage = org.modafox.browser.sync.ModaFoxSync.bookmarksStorage()
                    val node = storage.getBookmarksWithUrl(oldUrl).getOrNull().orEmpty().firstOrNull()
                        ?: return@syncCallResult false
                    storage.updateNode(node.guid, BookmarkInfo(null, null, newTitle, newUrl)).getOrThrow()
                    true
                }
            }.getOrDefault(false).also { updated ->
                if (updated) {
                    val profileId = pid(context)
                    urlSetCache[profileId]?.let { cached ->
                        urlSetCache[profileId] = (cached - oldUrl) + newUrl
                    } ?: invalidateUrlCache(profileId)
                }
            }
        }
        val profileId = pid(context)
        val values = ContentValues().apply {
            put(BookmarkDatabase.COL_TITLE, newTitle)
            put(BookmarkDatabase.COL_URL, newUrl)
        }
        return runCatching {
            val updated = db(context).writableDatabase.update(
                BookmarkDatabase.TABLE, values,
                "${BookmarkDatabase.COL_URL} = ? AND $IN_PROFILE", arrayOf(oldUrl, profileId)
            ) > 0
            if (updated) invalidateUrlCache(profileId)
            updated
        }.getOrDefault(false)
    }

    fun add(context: Context, bookmark: Bookmark) {
        if (isSyncProfile(context)) {
            runCatching {
                syncCallResult {
                    org.modafox.browser.sync.ModaFoxSync.bookmarksStorage()
                        .addItem(syncFolderGuid(bookmark.folderId), bookmark.url, bookmark.title, null).getOrThrow()
                }
            }
            val profileId = pid(context)
            urlSetCache[profileId]?.let { cached ->
                urlSetCache[profileId] = cached + bookmark.url
            } ?: invalidateUrlCache(profileId)
            return
        }
        val profileId = pid(context)
        val values = ContentValues().apply {
            put(BookmarkDatabase.COL_URL, bookmark.url)
            put(BookmarkDatabase.COL_TITLE, bookmark.title)
            put(BookmarkDatabase.COL_FAVICON_URL, bookmark.faviconUrl)
            put(BookmarkDatabase.COL_ADDED_AT, System.currentTimeMillis())
            put(BookmarkDatabase.COL_PROFILE_ID, profileId)
            put(BookmarkDatabase.COL_LAST_VISIT, bookmark.lastVisit)
            if (bookmark.folderId == null) putNull(BookmarkDatabase.COL_BOOKMARK_FOLDER_ID) else put(BookmarkDatabase.COL_BOOKMARK_FOLDER_ID, bookmark.folderId)
        }
        db(context).writableDatabase.insertWithOnConflict(
            BookmarkDatabase.TABLE, null, values, SQLiteDatabase.CONFLICT_IGNORE
        )
        invalidateUrlCache(profileId)
    }

    fun remove(context: Context, url: String) {
        if (isSyncProfile(context)) {
            syncCall {
                val storage = org.modafox.browser.sync.ModaFoxSync.bookmarksStorage()
                storage.getBookmarksWithUrl(url).getOrNull().orEmpty().forEach { node ->
                    storage.deleteNode(node.guid).getOrThrow()
                }
            }
            val profileId = pid(context)
            urlSetCache[profileId]?.let { cached ->
                urlSetCache[profileId] = cached - url
            } ?: invalidateUrlCache(profileId)
            return
        }
        val profileId = pid(context)
        db(context).writableDatabase.delete(
            BookmarkDatabase.TABLE,
            "${BookmarkDatabase.COL_URL} = ? AND $IN_PROFILE",
            arrayOf(url, profileId)
        )
        invalidateUrlCache(profileId)
    }

    fun updateLastVisit(context: Context, url: String) {
        val values = ContentValues().apply {
            put(BookmarkDatabase.COL_LAST_VISIT, System.currentTimeMillis())
        }
        db(context).writableDatabase.update(
            BookmarkDatabase.TABLE,
            values,
            "${BookmarkDatabase.COL_URL} = ? AND $IN_PROFILE",
            arrayOf(url, pid(context))
        )
    }

    fun search(context: Context, query: String): List<Bookmark> {
        if (isSyncProfile(context)) {
            val q = query.trim()
            return getAll(context).filter { q.isBlank() || it.url.contains(q, true) || it.title.contains(q, true) }
        }
        val q = query.trim()
        if (q.isBlank()) return getAll(context)
        val cursor = db(context).readableDatabase.query(
            BookmarkDatabase.TABLE, BOOKMARK_COLUMNS,
            "(${BookmarkDatabase.COL_URL} LIKE ? OR ${BookmarkDatabase.COL_TITLE} LIKE ?) AND $IN_PROFILE",
            arrayOf("%$q%", "%$q%", pid(context)),
            null, null,
            "${BookmarkDatabase.COL_ADDED_AT} DESC"
        )
        val list = mutableListOf<Bookmark>()
        cursor.use { while (it.moveToNext()) list.add(readBookmark(it)) }
        return list
    }

    fun isBookmarkedCached(context: Context, url: String): Boolean? =
        urlSetCache[pid(context)]?.contains(url)

    fun isBookmarked(context: Context, url: String): Boolean {
        if (isSyncProfile(context)) {
            return urlSetCache[pid(context)]?.contains(url) ?: false
        }
        val profileId = pid(context)
        val cached = urlSetCache[profileId] ?: loadUrlSet(context, profileId)
        return url in cached
    }

    fun restoreBookmark(context: Context, bookmark: Bookmark) {
        if (isSyncProfile(context)) {
            add(context, bookmark)
            return
        }
        val profileId = pid(context)
        val values = ContentValues().apply {
            put(BookmarkDatabase.COL_URL, bookmark.url)
            put(BookmarkDatabase.COL_TITLE, bookmark.title)
            put(BookmarkDatabase.COL_FAVICON_URL, bookmark.faviconUrl)
            put(BookmarkDatabase.COL_ADDED_AT, if (bookmark.addedAt > 0) bookmark.addedAt else System.currentTimeMillis())
            put(BookmarkDatabase.COL_PROFILE_ID, profileId)
            put(BookmarkDatabase.COL_LAST_VISIT, bookmark.lastVisit)
            if (bookmark.folderId == null) putNull(BookmarkDatabase.COL_BOOKMARK_FOLDER_ID) else put(BookmarkDatabase.COL_BOOKMARK_FOLDER_ID, bookmark.folderId)
        }
        db(context).writableDatabase.insertWithOnConflict(
            BookmarkDatabase.TABLE, null, values, SQLiteDatabase.CONFLICT_IGNORE
        )
        invalidateUrlCache(profileId)
    }

    fun removeProfile(context: Context, profileId: String) {
        val writable = db(context).writableDatabase
        writable.delete(BookmarkDatabase.TABLE, IN_PROFILE, arrayOf(profileId))
        writable.delete(BookmarkDatabase.FOLDER_TABLE, "${BookmarkDatabase.COL_FOLDER_PROFILE_ID} = ?", arrayOf(profileId))
        invalidateUrlCache(profileId)
    }

    fun checkpointAndGetDatabaseFile(context: Context): File {
        db(context).writableDatabase.execSQL("PRAGMA wal_checkpoint(FULL)")
        return context.getDatabasePath(BookmarkDatabase.DB_NAME)
    }
}
