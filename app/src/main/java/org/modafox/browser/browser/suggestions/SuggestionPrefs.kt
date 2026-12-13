package org.modafox.browser.browser.suggestions

import android.content.SharedPreferences

const val PREF_SUGGESTIONS_SHOW_HISTORY = "suggestions_show_history"
const val PREF_SUGGESTIONS_SHOW_BOOKMARKS = "suggestions_show_bookmarks"
const val PREF_SUGGESTIONS_ORDER = "suggestions_order"
const val PREF_SUGGESTIONS_SHOW_TABS = "suggestions_show_tabs"
const val PREF_SUGGESTIONS_SHOW_FAVORITES = "suggestions_show_favorites"
const val PREF_SUGGESTIONS_SHOW_PASTE = "suggestions_show_paste"
const val PREF_SUGGESTIONS_SHOW_ENGINES = "suggestions_show_engines"

const val SUGGESTIONS_ORDER_BOOKMARKS = "bookmarks"
const val SUGGESTIONS_ORDER_HISTORY = "history"
const val SUGGESTIONS_ORDER_WEB = "web"
const val SUGGESTIONS_ORDER_MIXED = "mixed"

const val SUGGESTIONS_HISTORY_LIMIT_DEFAULT = 5
const val SUGGESTIONS_BOOKMARK_LIMIT_DEFAULT = 5

internal data class SuggestionDisplay(
    val order: String,
    val showFavorites: Boolean,
    val showPaste: Boolean,
    val showEngines: Boolean
)

internal fun readSuggestionDisplay(prefs: SharedPreferences) = SuggestionDisplay(
    order = prefs.getString(PREF_SUGGESTIONS_ORDER, SUGGESTIONS_ORDER_BOOKMARKS) ?: SUGGESTIONS_ORDER_BOOKMARKS,
    showFavorites = prefs.getBoolean(PREF_SUGGESTIONS_SHOW_FAVORITES, true),
    showPaste = prefs.getBoolean(PREF_SUGGESTIONS_SHOW_PASTE, true),
    showEngines = prefs.getBoolean(PREF_SUGGESTIONS_SHOW_ENGINES, true)
)
