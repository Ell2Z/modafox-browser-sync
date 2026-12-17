package org.modafox.browser.profiles

import android.content.ContentValues
import android.content.Context
import androidx.preference.PreferenceManager
import java.util.UUID

data class BrowserProfile(val id: String, val name: String, val color: Int, val temporary: Boolean = false)

object ProfileRepository {

    val defaultColor: Int = 0xFF757575.toInt()

    val palette: List<Int> = listOf(
        0xFF1E88E5, 0xFFE53935, 0xFF43A047, 0xFFFB8C00,
        0xFF8E24AA, 0xFF00ACC1, 0xFFD81B60, 0xFF6D4C41
    ).map { it.toInt() }

    private const val PREF_HAS_TEMPORARY_PROFILES = "has_temporary_profiles"

    @Volatile
    private var db: ProfileDatabase? = null

    fun mayHaveTemporaryProfiles(context: Context): Boolean {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context.applicationContext)
        if (!prefs.contains(PREF_HAS_TEMPORARY_PROFILES)) {
            val hasTemp = hasTemporary(context)
            prefs.edit().putBoolean(PREF_HAS_TEMPORARY_PROFILES, hasTemp).apply()
            return hasTemp
        }
        return prefs.getBoolean(PREF_HAS_TEMPORARY_PROFILES, false)
    }

    fun refreshTemporaryFlag(context: Context) {
        val appContext = context.applicationContext
        val hasTemp = hasTemporary(appContext)
        PreferenceManager.getDefaultSharedPreferences(appContext)
            .edit().putBoolean(PREF_HAS_TEMPORARY_PROFILES, hasTemp).apply()
    }

    private fun hasTemporary(context: Context): Boolean {
        database(context).readableDatabase.query(
            ProfileDatabase.TABLE,
            arrayOf(ProfileDatabase.COL_ID),
            "${ProfileDatabase.COL_TEMPORARY} = 1",
            null, null, null, null, "1"
        ).use { cursor ->
            return cursor.moveToFirst()
        }
    }

    private fun database(context: Context): ProfileDatabase =
        db ?: synchronized(this) {
            db ?: ProfileDatabase(context.applicationContext).also { db = it }
        }

    fun all(context: Context): List<BrowserProfile> {
        val result = mutableListOf<BrowserProfile>()
        database(context).readableDatabase.query(
            ProfileDatabase.TABLE,
            arrayOf(ProfileDatabase.COL_ID, ProfileDatabase.COL_NAME, ProfileDatabase.COL_COLOR, ProfileDatabase.COL_TEMPORARY),
            null, null, null, null,
            "${ProfileDatabase.COL_POSITION} ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result.add(BrowserProfile(cursor.getString(0), cursor.getString(1), cursor.getInt(2), cursor.getInt(3) != 0))
            }
        }
        return result
    }

    fun get(context: Context, id: String): BrowserProfile? = all(context).firstOrNull { it.id == id }

    fun create(context: Context, name: String, color: Int, temporary: Boolean = false): BrowserProfile {
        val profile = BrowserProfile("p" + UUID.randomUUID().toString().replace("-", "").take(12), name, color, temporary)
        val values = ContentValues().apply {
            put(ProfileDatabase.COL_ID, profile.id)
            put(ProfileDatabase.COL_NAME, profile.name)
            put(ProfileDatabase.COL_COLOR, profile.color)
            put(ProfileDatabase.COL_TEMPORARY, if (temporary) 1 else 0)
        }
        database(context).writableDatabase.insert(ProfileDatabase.TABLE, null, values)
        if (temporary) {
            PreferenceManager.getDefaultSharedPreferences(context.applicationContext)
                .edit().putBoolean(PREF_HAS_TEMPORARY_PROFILES, true).apply()
        }
        return profile
    }

    fun update(context: Context, id: String, name: String, color: Int, temporary: Boolean) {
        val values = ContentValues().apply {
            put(ProfileDatabase.COL_NAME, name)
            put(ProfileDatabase.COL_COLOR, color)
            put(ProfileDatabase.COL_TEMPORARY, if (temporary) 1 else 0)
        }
        database(context).writableDatabase.update(ProfileDatabase.TABLE, values, "${ProfileDatabase.COL_ID} = ?", arrayOf(id))
        refreshTemporaryFlag(context)
    }

    fun remove(context: Context, id: String) {
        database(context).writableDatabase.delete(ProfileDatabase.TABLE, "${ProfileDatabase.COL_ID} = ?", arrayOf(id))
        refreshTemporaryFlag(context)
    }
}
