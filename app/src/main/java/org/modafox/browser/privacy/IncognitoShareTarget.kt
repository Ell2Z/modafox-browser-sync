package org.modafox.browser.privacy

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

object IncognitoShareTarget {
    const val ALIAS_CLASS_NAME = "org.modafox.browser.browser.ModaFoxIncognitoShareAlias"

    fun isEnabled(context: Context): Boolean {
        val component = ComponentName(context.packageName, ALIAS_CLASS_NAME)
        return context.packageManager.getComponentEnabledSetting(component) ==
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        val component = ComponentName(context.packageName, ALIAS_CLASS_NAME)
        val state = if (enabled) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }
        context.packageManager.setComponentEnabledSetting(
            component,
            state,
            PackageManager.DONT_KILL_APP
        )
    }
}
