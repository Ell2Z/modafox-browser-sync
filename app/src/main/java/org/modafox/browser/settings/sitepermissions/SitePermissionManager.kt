package org.modafox.browser.settings.sitepermissions

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import org.modafox.browser.profiles.ActiveProfile
import org.modafox.browser.util.registeredDomain
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

object SitePermissionManager {

    private const val MISSING = "\u0000"

    @Volatile private var db: SitePermissionDatabase? = null
    private val stateCache = ConcurrentHashMap<String, String>()
    private val writeExecutor = Executors.newSingleThreadExecutor()

    private fun db(context: Context): SitePermissionDatabase {
        return db ?: synchronized(this) {
            db ?: SitePermissionDatabase(context.applicationContext).also { db = it }
        }
    }

    private fun pid(context: Context): String = ActiveProfile.id(context)

    private fun cacheKey(profileId: String, type: String, origin: String): String = "$profileId|$type|$origin"

    private const val IN_PROFILE = "${SitePermissionDatabase.COL_PROFILE_ID} = ?"

    private fun normalizeOrigin(origin: String): String = registeredDomain(origin)

    fun getState(context: Context, origin: String, type: String): String? {
        val key = normalizeOrigin(origin)
        val profileId = pid(context)
        val entryKey = cacheKey(profileId, type, key)
        stateCache[entryKey]?.let { return if (it == MISSING) null else it }
        val cursor = db(context).readableDatabase.query(
            SitePermissionDatabase.TABLE,
            arrayOf(SitePermissionDatabase.COL_STATE),
            "${SitePermissionDatabase.COL_ORIGIN} = ? AND ${SitePermissionDatabase.COL_TYPE} = ? AND $IN_PROFILE",
            arrayOf(key, type, profileId),
            null, null, null
        )
        val value = cursor.use { if (it.moveToFirst()) it.getString(0) else null }
        stateCache[entryKey] = value ?: MISSING
        return value
    }

    fun setState(context: Context, origin: String, type: String, state: String) {
        val key = normalizeOrigin(origin)
        val profileId = pid(context)
        val values = ContentValues().apply {
            put(SitePermissionDatabase.COL_ORIGIN, key)
            put(SitePermissionDatabase.COL_TYPE, type)
            put(SitePermissionDatabase.COL_STATE, state)
            put(SitePermissionDatabase.COL_UPDATED, System.currentTimeMillis())
            put(SitePermissionDatabase.COL_PROFILE_ID, profileId)
        }
        db(context).writableDatabase.insertWithOnConflict(
            SitePermissionDatabase.TABLE,
            null,
            values,
            SQLiteDatabase.CONFLICT_REPLACE
        )
        stateCache[cacheKey(profileId, type, key)] = state
    }

    fun setStateAsync(context: Context, origin: String, type: String, state: String) {
        val appContext = context.applicationContext
        val key = normalizeOrigin(origin)
        val profileId = pid(appContext)
        val now = System.currentTimeMillis()
        stateCache[cacheKey(profileId, type, key)] = state
        writeExecutor.execute {
            val values = ContentValues().apply {
                put(SitePermissionDatabase.COL_ORIGIN, key)
                put(SitePermissionDatabase.COL_TYPE, type)
                put(SitePermissionDatabase.COL_STATE, state)
                put(SitePermissionDatabase.COL_UPDATED, now)
                put(SitePermissionDatabase.COL_PROFILE_ID, profileId)
            }
            db(appContext).writableDatabase.insertWithOnConflict(
                SitePermissionDatabase.TABLE,
                null,
                values,
                SQLiteDatabase.CONFLICT_REPLACE
            )
        }
    }

    fun getAllByType(context: Context, type: String): List<Triple<String, String, Long>> {
        val cursor = db(context).readableDatabase.query(
            SitePermissionDatabase.TABLE,
            arrayOf(SitePermissionDatabase.COL_ORIGIN, SitePermissionDatabase.COL_STATE, SitePermissionDatabase.COL_ID),
            "${SitePermissionDatabase.COL_TYPE} = ? AND $IN_PROFILE",
            arrayOf(type, pid(context)),
            null, null,
            "${SitePermissionDatabase.COL_ORIGIN} ASC"
        )
        return cursor.use { c ->
            val result = mutableListOf<Triple<String, String, Long>>()
            while (c.moveToNext()) {
                result.add(Triple(c.getString(0), c.getString(1), c.getLong(2)))
            }
            result
        }
    }

    fun countOrigins(context: Context): Int {
        val cursor = db(context).readableDatabase.rawQuery(
            "SELECT COUNT(DISTINCT ${SitePermissionDatabase.COL_ORIGIN}) FROM ${SitePermissionDatabase.TABLE} WHERE $IN_PROFILE",
            arrayOf(pid(context))
        )
        return cursor.use { if (it.moveToFirst()) it.getInt(0) else 0 }
    }

    fun countOriginsSince(context: Context, since: Long): Int {
        val cursor = db(context).readableDatabase.rawQuery(
            "SELECT COUNT(DISTINCT ${SitePermissionDatabase.COL_ORIGIN}) FROM ${SitePermissionDatabase.TABLE} WHERE ${SitePermissionDatabase.COL_UPDATED} >= ? AND $IN_PROFILE",
            arrayOf(since.toString(), pid(context))
        )
        return cursor.use { if (it.moveToFirst()) it.getInt(0) else 0 }
    }

    fun deleteSince(context: Context, since: Long): Set<String> {
        val writable = db(context).writableDatabase
        val origins = writable.rawQuery(
            "SELECT DISTINCT ${SitePermissionDatabase.COL_ORIGIN} FROM ${SitePermissionDatabase.TABLE} WHERE ${SitePermissionDatabase.COL_UPDATED} >= ? AND $IN_PROFILE",
            arrayOf(since.toString(), pid(context))
        ).use { c ->
            val result = mutableSetOf<String>()
            while (c.moveToNext()) result.add(c.getString(0))
            result
        }
        writable.delete(
            SitePermissionDatabase.TABLE,
            "${SitePermissionDatabase.COL_UPDATED} >= ? AND $IN_PROFILE",
            arrayOf(since.toString(), pid(context))
        )
        stateCache.clear()
        return origins
    }

    fun clearAll(context: Context) {
        db(context).writableDatabase.delete(SitePermissionDatabase.TABLE, IN_PROFILE, arrayOf(pid(context)))
        stateCache.clear()
    }

    fun clearAllProfiles(context: Context) {
        db(context).writableDatabase.delete(SitePermissionDatabase.TABLE, null, null)
        stateCache.clear()
    }

    fun removeProfile(context: Context, profileId: String) {
        db(context).writableDatabase.delete(SitePermissionDatabase.TABLE, IN_PROFILE, arrayOf(profileId))
        stateCache.clear()
    }

    fun deleteEntry(context: Context, origin: String, type: String) {
        val key = normalizeOrigin(origin)
        val profileId = pid(context)
        db(context).writableDatabase.delete(
            SitePermissionDatabase.TABLE,
            "${SitePermissionDatabase.COL_ORIGIN} IN (?, ?) AND ${SitePermissionDatabase.COL_TYPE} = ? AND $IN_PROFILE",
            arrayOf(key, origin, type, profileId)
        )
        stateCache[cacheKey(profileId, type, key)] = MISSING
    }

    fun deleteEntryAsync(context: Context, origin: String, type: String) {
        val appContext = context.applicationContext
        val key = normalizeOrigin(origin)
        val profileId = pid(appContext)
        stateCache[cacheKey(profileId, type, key)] = MISSING
        writeExecutor.execute {
            db(appContext).writableDatabase.delete(
                SitePermissionDatabase.TABLE,
                "${SitePermissionDatabase.COL_ORIGIN} IN (?, ?) AND ${SitePermissionDatabase.COL_TYPE} = ? AND $IN_PROFILE",
                arrayOf(key, origin, type, profileId)
            )
        }
    }
}
