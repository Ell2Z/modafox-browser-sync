package org.modafox.browser.tabs

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import org.modafox.browser.history.SearchHistoryManager
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.modafox.browser.util.runQuietly

data class SavedTab(
    val position: Int,
    val url: String,
    val title: String,
    val isActive: Boolean,
    val tabId: String,
    val shortcutId: String? = null,
    val lastActiveAt: Long = System.currentTimeMillis(),
    val profileId: String = "default",
    val groupId: String? = null,
    val isPinned: Boolean = false,
    val sessionState: String? = null
)

data class ClosedTab(
    val id: Long = 0L,
    val url: String,
    val title: String,
    val profileId: String = "default",
    val groupName: String? = null,
    val groupColor: Int? = null,
    val closedAt: Long
)

object TabSessionManager {

    const val MAX_CLOSED_TABS = 25

    private const val PENDING_WRITE_TIMEOUT_MS = 2000L

    private val SEARCH_QUERY_PARAMS = listOf("q", "p", "query", "text", "search", "wd", "k")

    data class PreloadedSessionData(
        val tabs: List<SavedTab>,
        val groups: List<TabGroup>
    )

    @Volatile private var db: TabDatabase? = null
    @Volatile private var writerThread: Thread? = null
    @Volatile private var preloadedFuture: CompletableFuture<PreloadedSessionData>? = null

    private val writer = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "tab-session-io").also { writerThread = it }
    }

    private fun invalidatePreload() {
        preloadedFuture = null
    }

    fun prewarmAsync(context: Context) {
        if (preloadedFuture != null) return
        val appContext = context.applicationContext
        preloadedFuture = CompletableFuture.supplyAsync({
            runCatching {
                PreloadedSessionData(loadInternal(appContext), loadGroupsInternal(appContext))
            }.getOrDefault(PreloadedSessionData(emptyList(), emptyList()))
        }, writer)
    }

    fun consumePreloaded(context: Context): PreloadedSessionData? {
        val future = preloadedFuture ?: return null
        preloadedFuture = null
        return runCatching { future.get(PENDING_WRITE_TIMEOUT_MS, TimeUnit.MILLISECONDS) }.getOrNull()
    }

    private fun <T> runOnWriter(default: T, block: () -> T): T {
        if (Thread.currentThread() === writerThread) return runCatching(block).getOrDefault(default)
        return runCatching {
            writer.submit<T>(block).get(PENDING_WRITE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        }.getOrDefault(default)
    }

    private fun runOnWriterUnit(block: () -> Unit) {
        if (Thread.currentThread() === writerThread) {
            runQuietly(block)
            return
        }
        runQuietly {
            writer.submit(Runnable { runQuietly(block) }).get(PENDING_WRITE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        }
    }

    private fun db(context: Context): TabDatabase {
        return db ?: synchronized(this) {
            db ?: TabDatabase(context.applicationContext).also { db = it }
        }
    }

    fun saveAsync(context: Context, tabs: List<SavedTab>, groups: List<TabGroup> = emptyList()) {
        invalidatePreload()
        val appContext = context.applicationContext
        writer.execute {
            runQuietly {
                saveInternal(appContext, tabs, groups)
                org.modafox.browser.sync.ModaFoxSync.updateLocalTabs(tabs)
            }
        }
    }

    fun clearAsync(context: Context) {
        invalidatePreload()
        val appContext = context.applicationContext
        writer.execute { runQuietly { clearInternal(appContext) } }
    }

    fun addClosedAsync(context: Context, entries: List<ClosedTab>) {
        if (entries.isEmpty()) return
        val appContext = context.applicationContext
        writer.execute { runQuietly { addClosedInternal(appContext, entries) } }
    }

    fun addClosed(context: Context, entries: List<ClosedTab>) {
        if (entries.isEmpty()) return
        val appContext = context.applicationContext
        runOnWriterUnit { addClosedInternal(appContext, entries) }
    }

    private fun addClosedInternal(appContext: Context, entries: List<ClosedTab>) {
        val writable = db(appContext).writableDatabase
        writable.beginTransaction()
        try {
            entries.forEach { entry ->
                val values = ContentValues().apply {
                    put(TabDatabase.COL_URL, entry.url)
                    put(TabDatabase.COL_TITLE, entry.title)
                    put(TabDatabase.COL_PROFILE_ID, entry.profileId)
                    put(TabDatabase.COL_CLOSED_GROUP_NAME, entry.groupName)
                    put(TabDatabase.COL_CLOSED_GROUP_COLOR, entry.groupColor)
                    put(TabDatabase.COL_CLOSED_AT, entry.closedAt)
                }
                writable.insert(TabDatabase.CLOSED_TABLE, null, values)
            }
            writable.execSQL(
                "DELETE FROM ${TabDatabase.CLOSED_TABLE} WHERE ${TabDatabase.COL_ID} NOT IN " +
                    "(SELECT ${TabDatabase.COL_ID} FROM ${TabDatabase.CLOSED_TABLE} " +
                    "ORDER BY ${TabDatabase.COL_CLOSED_AT} DESC, ${TabDatabase.COL_ID} DESC LIMIT $MAX_CLOSED_TABS)"
            )
            writable.setTransactionSuccessful()
        } finally {
            writable.endTransaction()
        }
    }

    fun removeClosedBatchAsync(context: Context, closedAt: Long) {
        val appContext = context.applicationContext
        writer.execute {
            runQuietly {
                db(appContext).writableDatabase.delete(
                    TabDatabase.CLOSED_TABLE,
                    "${TabDatabase.COL_CLOSED_AT} = ?",
                    arrayOf(closedAt.toString())
                )
            }
        }
    }

    fun removeClosedAsync(context: Context, id: Long) {
        val appContext = context.applicationContext
        writer.execute {
            runQuietly {
                db(appContext).writableDatabase.delete(
                    TabDatabase.CLOSED_TABLE,
                    "${TabDatabase.COL_ID} = ?",
                    arrayOf(id.toString())
                )
            }
        }
    }

    fun clearClosedAsync(context: Context) {
        val appContext = context.applicationContext
        writer.execute { runQuietly { clearClosedInternal(appContext) } }
    }

    fun loadClosed(context: Context): List<ClosedTab> {
        awaitPendingWrites()
        return queryClosed(context, null, null)
    }

    fun loadClosedSince(context: Context, since: Long): List<ClosedTab> {
        awaitPendingWrites()
        return queryClosed(context, "${TabDatabase.COL_CLOSED_AT} >= ?", arrayOf(since.toString()))
    }

    private fun queryClosed(context: Context, selection: String?, selectionArgs: Array<String>?): List<ClosedTab> {
        val cursor = db(context).readableDatabase.query(
            TabDatabase.CLOSED_TABLE,
            arrayOf(
                TabDatabase.COL_ID,
                TabDatabase.COL_URL,
                TabDatabase.COL_TITLE,
                TabDatabase.COL_PROFILE_ID,
                TabDatabase.COL_CLOSED_GROUP_NAME,
                TabDatabase.COL_CLOSED_GROUP_COLOR,
                TabDatabase.COL_CLOSED_AT
            ),
            selection, selectionArgs, null, null,
            "${TabDatabase.COL_CLOSED_AT} DESC, ${TabDatabase.COL_ID} ASC"
        )
        val list = mutableListOf<ClosedTab>()
        cursor.use {
            while (it.moveToNext()) {
                list.add(
                    ClosedTab(
                        id = it.getLong(0),
                        url = it.getString(1),
                        title = it.getString(2) ?: "",
                        profileId = it.getString(3) ?: "default",
                        groupName = if (it.isNull(4)) null else it.getString(4),
                        groupColor = if (it.isNull(5)) null else it.getInt(5),
                        closedAt = it.getLong(6)
                    )
                )
            }
        }
        return list
    }

    fun clearClosed(context: Context) {
        val appContext = context.applicationContext
        runOnWriterUnit { clearClosedInternal(appContext) }
    }

    private fun clearClosedInternal(appContext: Context) {
        db(appContext).writableDatabase.delete(TabDatabase.CLOSED_TABLE, null, null)
    }

    fun clearClosedForProfile(context: Context, profileId: String): List<ClosedTab> {
        val appContext = context.applicationContext
        return runOnWriter(emptyList()) {
            val existing = queryClosed(appContext, "${TabDatabase.COL_PROFILE_ID} = ?", arrayOf(profileId))
            if (existing.isNotEmpty()) {
                db(appContext).writableDatabase.delete(
                    TabDatabase.CLOSED_TABLE,
                    "${TabDatabase.COL_PROFILE_ID} = ?",
                    arrayOf(profileId)
                )
            }
            existing
        }
    }

    fun deleteClosedSince(context: Context, since: Long) {
        val appContext = context.applicationContext
        runOnWriterUnit {
            db(appContext).writableDatabase.delete(
                TabDatabase.CLOSED_TABLE,
                "${TabDatabase.COL_CLOSED_AT} >= ?",
                arrayOf(since.toString())
            )
        }
    }

    fun deleteClosedMatching(context: Context, queries: Set<String>, profileId: String): List<ClosedTab> {
        if (queries.isEmpty()) return emptyList()
        val appContext = context.applicationContext
        return runOnWriter(emptyList()) {
            val existing = queryClosed(appContext, "${TabDatabase.COL_PROFILE_ID} = ?", arrayOf(profileId))
            if (existing.isEmpty()) return@runOnWriter emptyList()
            val urlTargets = HashSet<String>()
            val searchTargets = HashSet<String>()
            queries.forEach { raw ->
                val trimmed = raw.trim()
                if (trimmed.isEmpty()) return@forEach
                if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                    urlTargets.add(trimmed)
                    urlTargets.add(trimmed.trimEnd('/'))
                } else {
                    searchTargets.add(trimmed.lowercase())
                }
            }
            val matched = existing.filter { entry ->
                entry.url in urlTargets ||
                    entry.url.trimEnd('/') in urlTargets ||
                    (searchTargets.isNotEmpty() &&
                        SearchHistoryManager.isSearchEngineUrl(appContext, entry.url) &&
                        extractSearchQuery(entry.url) in searchTargets)
            }
            if (matched.isEmpty()) return@runOnWriter emptyList()
            val writable = db(appContext).writableDatabase
            writable.beginTransaction()
            try {
                matched.forEach { entry ->
                    writable.delete(
                        TabDatabase.CLOSED_TABLE,
                        "${TabDatabase.COL_ID} = ?",
                        arrayOf(entry.id.toString())
                    )
                }
                writable.setTransactionSuccessful()
            } finally {
                writable.endTransaction()
            }
            matched
        }
    }

    private fun extractSearchQuery(url: String): String? {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return null
        for (param in SEARCH_QUERY_PARAMS) {
            val value = uri.getQueryParameter(param)?.trim()
            if (!value.isNullOrEmpty()) return value.lowercase()
        }
        return null
    }

    fun deleteSavedTabsSince(context: Context, since: Long) {
        invalidatePreload()
        val appContext = context.applicationContext
        runOnWriterUnit {
            if (since <= 0L) {
                clearInternal(appContext)
                return@runOnWriterUnit
            }
            val writable = db(appContext).writableDatabase
            writable.beginTransaction()
            try {
                writable.delete(
                    TabDatabase.TABLE,
                    "${TabDatabase.COL_ACTIVE} = 1 OR ${TabDatabase.COL_LAST_ACTIVE} >= ?",
                    arrayOf(since.toString())
                )
                writable.execSQL(
                    "DELETE FROM ${TabDatabase.GROUPS_TABLE} WHERE ${TabDatabase.COL_GROUP_ID} NOT IN " +
                        "(SELECT DISTINCT ${TabDatabase.COL_GROUP_ID} FROM ${TabDatabase.TABLE} " +
                        "WHERE ${TabDatabase.COL_GROUP_ID} IS NOT NULL)"
                )
                writable.setTransactionSuccessful()
            } finally {
                writable.endTransaction()
            }
        }
    }

    fun awaitPendingWrites() {
        if (Thread.currentThread() === writerThread) return
        runQuietly { writer.submit(Runnable {}).get(PENDING_WRITE_TIMEOUT_MS, TimeUnit.MILLISECONDS) }
    }

    fun save(context: Context, tabs: List<SavedTab>, groups: List<TabGroup> = emptyList()) {
        invalidatePreload()
        val appContext = context.applicationContext
        runOnWriterUnit { saveInternal(appContext, tabs, groups) }
    }

    private fun saveInternal(context: Context, tabs: List<SavedTab>, groups: List<TabGroup>) {
        val writable = db(context).writableDatabase
        writable.beginTransaction()
        try {
            writable.delete(TabDatabase.TABLE, null, null)
            writable.delete(TabDatabase.GROUPS_TABLE, null, null)
            groups.forEachIndexed { index, group ->
                val values = ContentValues().apply {
                    put(TabDatabase.COL_GROUP_ID, group.id)
                    put(TabDatabase.COL_GROUP_POSITION, index)
                    put(TabDatabase.COL_GROUP_NAME, group.name)
                    put(TabDatabase.COL_GROUP_COLOR, group.color)
                    put(TabDatabase.COL_GROUP_COLLAPSED, if (group.collapsed) 1 else 0)
                }
                writable.insert(TabDatabase.GROUPS_TABLE, null, values)
            }
            tabs.forEach { tab ->
                val values = ContentValues().apply {
                    put(TabDatabase.COL_POSITION, tab.position)
                    put(TabDatabase.COL_URL, tab.url)
                    put(TabDatabase.COL_TITLE, tab.title)
                    put(TabDatabase.COL_ACTIVE, if (tab.isActive) 1 else 0)
                    put(TabDatabase.COL_TAB_ID, tab.tabId)
                    put(TabDatabase.COL_SHORTCUT_ID, tab.shortcutId)
                    put(TabDatabase.COL_LAST_ACTIVE, tab.lastActiveAt)
                    put(TabDatabase.COL_PROFILE_ID, tab.profileId)
                    put(TabDatabase.COL_GROUP_ID, tab.groupId)
                    put(TabDatabase.COL_PINNED, if (tab.isPinned) 1 else 0)
                    put(TabDatabase.COL_SESSION_STATE, tab.sessionState)
                }
                writable.insert(TabDatabase.TABLE, null, values)
            }
            writable.setTransactionSuccessful()
        } finally {
            writable.endTransaction()
        }
    }

    fun load(context: Context): List<SavedTab> {
        awaitPendingWrites()
        return loadInternal(context)
    }

    private fun loadInternal(context: Context): List<SavedTab> {
        val cursor = db(context).readableDatabase.query(
            TabDatabase.TABLE,
            arrayOf(
                TabDatabase.COL_POSITION,
                TabDatabase.COL_URL,
                TabDatabase.COL_TITLE,
                TabDatabase.COL_ACTIVE,
                TabDatabase.COL_TAB_ID,
                TabDatabase.COL_SHORTCUT_ID,
                TabDatabase.COL_LAST_ACTIVE,
                TabDatabase.COL_PROFILE_ID,
                TabDatabase.COL_GROUP_ID,
                TabDatabase.COL_PINNED,
                TabDatabase.COL_SESSION_STATE
            ),
            null, null, null, null,
            "${TabDatabase.COL_POSITION} ASC"
        )
        val list = mutableListOf<SavedTab>()
        cursor.use {
            while (it.moveToNext()) {
                list.add(
                    SavedTab(
                        position = it.getInt(0),
                        url = it.getString(1),
                        title = it.getString(2),
                        isActive = it.getInt(3) == 1,
                        tabId = it.getString(4) ?: java.util.UUID.randomUUID().toString(),
                        shortcutId = it.getString(5),
                        lastActiveAt = it.getLong(6),
                        profileId = it.getString(7) ?: "default",
                        groupId = it.getString(8),
                        isPinned = it.getInt(9) == 1,
                        sessionState = if (it.isNull(10)) null else it.getString(10)
                    )
                )
            }
        }
        return list
    }

    fun loadGroups(context: Context): List<TabGroup> {
        awaitPendingWrites()
        return loadGroupsInternal(context)
    }

    private fun loadGroupsInternal(context: Context): List<TabGroup> {
        val cursor = db(context).readableDatabase.query(
            TabDatabase.GROUPS_TABLE,
            arrayOf(
                TabDatabase.COL_GROUP_ID,
                TabDatabase.COL_GROUP_NAME,
                TabDatabase.COL_GROUP_COLOR,
                TabDatabase.COL_GROUP_COLLAPSED
            ),
            null, null, null, null,
            "${TabDatabase.COL_GROUP_POSITION} ASC"
        )
        val list = mutableListOf<TabGroup>()
        cursor.use {
            while (it.moveToNext()) {
                list.add(
                    TabGroup(
                        id = it.getString(0),
                        name = it.getString(1) ?: "",
                        color = it.getInt(2),
                        collapsed = it.getInt(3) == 1
                    )
                )
            }
        }
        return list
    }

    fun isEmpty(context: Context): Boolean {
        awaitPendingWrites()
        val cursor = db(context).readableDatabase.query(
            TabDatabase.TABLE,
            arrayOf(TabDatabase.COL_ID),
            null, null, null, null, null,
            "1"
        )
        return cursor.use { !it.moveToFirst() }
    }

    fun removeProfile(context: Context, profileId: String) {
        invalidatePreload()
        val appContext = context.applicationContext
        runOnWriterUnit {
            val writable = db(appContext).writableDatabase
            writable.delete(TabDatabase.TABLE, "${TabDatabase.COL_PROFILE_ID} = ?", arrayOf(profileId))
            writable.delete(TabDatabase.CLOSED_TABLE, "${TabDatabase.COL_PROFILE_ID} = ?", arrayOf(profileId))
        }
    }

    fun clear(context: Context) {
        invalidatePreload()
        val appContext = context.applicationContext
        runOnWriterUnit { clearInternal(appContext) }
    }

    private fun clearInternal(context: Context) {
        val writable = db(context).writableDatabase
        writable.delete(TabDatabase.TABLE, null, null)
        writable.delete(TabDatabase.GROUPS_TABLE, null, null)
    }
}
