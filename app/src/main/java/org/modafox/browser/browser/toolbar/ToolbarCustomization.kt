package org.modafox.browser.browser.toolbar

import android.content.SharedPreferences
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Tab
import androidx.compose.ui.graphics.vector.ImageVector
import org.modafox.browser.R

enum class ToolbarButton(val id: String, val canHide: Boolean) {
    EXTENSIONS("extensions", true),
    PROFILE("profile", true),
    NEW_TAB("new_tab", true),
    TAB_COUNT("tab_count", true),
    MENU("menu", false);

    companion object {
        fun fromId(id: String): ToolbarButton? = entries.find { it.id == id }
    }
}

fun ToolbarButton.icon(): ImageVector = when (this) {
    ToolbarButton.EXTENSIONS -> Icons.Filled.Extension
    ToolbarButton.PROFILE -> Icons.Filled.AccountCircle
    ToolbarButton.NEW_TAB -> Icons.Filled.Add
    ToolbarButton.TAB_COUNT -> Icons.Filled.Tab
    ToolbarButton.MENU -> Icons.Filled.MoreVert
}

fun ToolbarButton.titleRes(): Int = when (this) {
    ToolbarButton.EXTENSIONS -> R.string.ext_title
    ToolbarButton.PROFILE -> R.string.profiles_toolbar_button
    ToolbarButton.NEW_TAB -> R.string.new_tab
    ToolbarButton.TAB_COUNT -> R.string.toolbar_customization_tab_counter
    ToolbarButton.MENU -> R.string.menu
}

data class ToolbarLayout(
    val order: List<ToolbarButton>,
    val hidden: Set<ToolbarButton>
) {
    val visibleButtons: List<ToolbarButton>
        get() = order.filter { !it.canHide || it !in hidden }

    companion object {
        val DEFAULT = ToolbarLayout(ToolbarButton.entries.toList(), setOf(ToolbarButton.PROFILE))
    }
}

object ToolbarCustomizationStore {
    private const val PREF_ORDER = "toolbar_button_order"
    private const val PREF_HIDDEN = "toolbar_hidden_buttons"

    fun isLayoutKey(key: String?): Boolean = key == PREF_ORDER || key == PREF_HIDDEN

    private fun ids(prefs: SharedPreferences, key: String): List<String> =
        prefs.getString(key, null)?.split(",")?.filter { it.isNotBlank() }.orEmpty()

    fun read(prefs: SharedPreferences): ToolbarLayout {
        val stored = ids(prefs, PREF_ORDER).mapNotNull { ToolbarButton.fromId(it) }.distinct()
        val order = stored.toMutableList().also { list ->
            ToolbarButton.entries.filter { it !in stored }.forEach { missing ->
                val anchor = list.indexOf(ToolbarButton.TAB_COUNT)
                if ((missing == ToolbarButton.PROFILE || missing == ToolbarButton.NEW_TAB) && anchor >= 0) {
                    list.add(anchor, missing)
                } else {
                    list.add(missing)
                }
            }
        }
        val hidden = ids(prefs, PREF_HIDDEN).mapNotNull { ToolbarButton.fromId(it) }.filter { it.canHide }.toSet()
            .let { if (ToolbarButton.PROFILE !in stored) it + ToolbarButton.PROFILE else it }
        return ToolbarLayout(order, hidden)
    }

    fun write(prefs: SharedPreferences, layout: ToolbarLayout) {
        prefs.edit()
            .putString(PREF_ORDER, layout.order.joinToString(",") { it.id })
            .putString(PREF_HIDDEN, layout.hidden.joinToString(",") { it.id })
            .apply()
    }

    fun reset(prefs: SharedPreferences) {
        prefs.edit()
            .remove(PREF_ORDER)
            .remove(PREF_HIDDEN)
            .apply()
    }
}
