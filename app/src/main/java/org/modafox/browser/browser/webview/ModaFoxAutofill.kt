package org.modafox.browser.browser.webview

import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.View
import android.view.autofill.AutofillManager
import org.modafox.browser.util.runQuietly

object ModaFoxAutofill {
    const val PREF_AUTOFILL_ENABLED = "autofill_enabled"
    const val DEFAULT_AUTOFILL_ENABLED = true

    private fun manager(context: Context): AutofillManager? =
        context.getSystemService(AutofillManager::class.java)

    fun isSupported(context: Context): Boolean =
        manager(context)?.isAutofillSupported == true

    fun hasService(context: Context): Boolean {
        val autofillManager = manager(context) ?: return false
        if (!autofillManager.isAutofillSupported) return false
        val configuredAutofill = runCatching {
            Settings.Secure.getString(context.contentResolver, "autofill_service")
        }.getOrNull()
        val configuredCredProvider = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            runCatching {
                Settings.Secure.getString(context.contentResolver, "credential_service_primary")
            }.getOrNull()
        } else null
        return !configuredAutofill.isNullOrBlank() || !configuredCredProvider.isNullOrBlank() || autofillManager.isEnabled
    }

    fun isPlatformPasskeyAvailable(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return false
        if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_CREDENTIALS)) return false
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        if (keyguard?.isDeviceSecure != true) return false
        return context.getSystemService(android.credentials.CredentialManager::class.java) != null
    }

    fun apply(webView: ModaFoxWebView, isIncognito: Boolean, enabled: Boolean) {
        val allowed = enabled && !isIncognito
        webView.autofillAllowed = allowed
        webView.importantForAutofill = if (allowed) {
            View.IMPORTANT_FOR_AUTOFILL_AUTO
        } else {
            View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        }
    }

    fun cancel(context: Context) {
        runQuietly { manager(context)?.cancel() }
    }

    fun openServicePicker(context: Context): Boolean {
        val pkgUri = Uri.parse("package:${context.packageName}")
        val intents = buildList {
            add(Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE, pkgUri))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                add(Intent(Settings.ACTION_CREDENTIAL_PROVIDER, pkgUri))
            }
            add(Intent(Settings.ACTION_SETTINGS))
        }
        return intents.any { intent ->
            if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(intent)
                true
            } catch (_: ActivityNotFoundException) {
                false
            } catch (_: SecurityException) {
                false
            }
        }
    }
}
