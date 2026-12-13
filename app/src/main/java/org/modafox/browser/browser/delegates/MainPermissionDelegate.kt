package org.modafox.browser.browser.delegates

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.preference.PreferenceManager
import org.modafox.browser.R
import org.modafox.browser.browser.MainActivity
import org.modafox.browser.browser.webview.GeolocationCallback
import org.modafox.browser.browser.webview.ModaFoxPermissionRequest as PermissionRequest
import org.modafox.browser.settings.sitepermissions.SitePermissionActivity
import org.modafox.browser.settings.sitepermissions.SitePermissionDatabase
import org.modafox.browser.settings.sitepermissions.SitePermissionManager
import org.modafox.browser.ui.WebPermissionDialogRequest
import org.modafox.browser.ui.WebPermissionKind
import org.modafox.browser.ui.listscreen.ConfirmDialogConfig

internal enum class SiteRuleDecision { ALLOW, DENY, ASK }

private fun originFromRequest(request: PermissionRequest): String =
    request.origin.host?.takeIf { it.isNotEmpty() }
        ?: request.origin.toString()

internal fun originFromUriString(origin: String): String =
    runCatching { Uri.parse(origin).host }.getOrNull()?.takeIf { it.isNotEmpty() } ?: origin

internal fun isSecureOriginString(origin: String?): Boolean {
    if (origin.isNullOrBlank()) return true
    val scheme = runCatching { Uri.parse(origin).scheme }.getOrNull()?.lowercase()
    return scheme == null || scheme == "https" || scheme == "about" || scheme == "moz-extension"
}

internal fun MainActivity.isSystemPermissionGranted(permission: String): Boolean =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

private fun MainActivity.isSystemLocationGranted(): Boolean =
    isSystemPermissionGranted(Manifest.permission.ACCESS_FINE_LOCATION) ||
        isSystemPermissionGranted(Manifest.permission.ACCESS_COARSE_LOCATION)

internal fun MainActivity.resolveSitePermissionDecision(
    rawOrigin: String,
    type: String,
    isIncognito: Boolean
): SiteRuleDecision {
    if (isIncognito) return SiteRuleDecision.ASK
    when (SitePermissionManager.getState(this, rawOrigin, type)) {
        SitePermissionDatabase.STATE_ALLOW -> return SiteRuleDecision.ALLOW
        SitePermissionDatabase.STATE_DENY -> return SiteRuleDecision.DENY
    }
    val globalDefault = PreferenceManager.getDefaultSharedPreferences(this)
        .getString("site_perm_default_$type", SitePermissionActivity.PREF_VALUE_ASK)
        ?: SitePermissionActivity.PREF_VALUE_ASK
    return when (globalDefault) {
        SitePermissionActivity.PREF_VALUE_ALLOW -> SiteRuleDecision.ALLOW
        SitePermissionActivity.PREF_VALUE_DENY -> SiteRuleDecision.DENY
        else -> SiteRuleDecision.ASK
    }
}

internal fun MainActivity.enqueueWebPermissionDialog(request: WebPermissionDialogRequest) {
    var answered = false
    val guarded = request.copy(
        onAllow = { remember ->
            if (!answered) {
                answered = true
                request.onAllow(remember)
            }
        },
        onDeny = { remember ->
            if (!answered) {
                answered = true
                request.onDeny(remember)
            }
        }
    )
    runOnUiThread {
        if (isFinishing || isDestroyed) {
            guarded.onDeny(false)
            return@runOnUiThread
        }
        if (uiState.webPermissionDialogRequest == null) {
            uiState.webPermissionDialogRequest = guarded
        } else {
            webPermissionQueue.addLast(guarded)
        }
    }
}

internal fun MainActivity.advanceWebPermissionDialog(resolved: WebPermissionDialogRequest) {
    if (uiState.webPermissionDialogRequest === resolved) {
        uiState.webPermissionDialogRequest = if (webPermissionQueue.isEmpty()) null else webPermissionQueue.removeFirst()
    } else {
        webPermissionQueue.remove(resolved)
    }
}

internal fun MainActivity.dismissWebPermissionsForTab(exceptTabId: String? = null) {
    val current = uiState.webPermissionDialogRequest
    if (current != null && (exceptTabId == null || (current.tabId != null && current.tabId != exceptTabId))) {
        uiState.webPermissionDialogRequest = null
        current.onDeny(false)
    }
    if (webPermissionQueue.isNotEmpty()) {
        val remaining = ArrayDeque<WebPermissionDialogRequest>()
        val toDeny = mutableListOf<WebPermissionDialogRequest>()
        while (webPermissionQueue.isNotEmpty()) {
            val item = webPermissionQueue.removeFirst()
            if (exceptTabId == null || (item.tabId != null && item.tabId != exceptTabId)) {
                toDeny.add(item)
            } else {
                remaining.addLast(item)
            }
        }
        webPermissionQueue.addAll(remaining)
        toDeny.forEach { it.onDeny(false) }
    }
    if (uiState.webPermissionDialogRequest == null && webPermissionQueue.isNotEmpty()) {
        uiState.webPermissionDialogRequest = webPermissionQueue.removeFirst()
    }
}

internal fun MainActivity.dismissWebPermissionByKind(kind: WebPermissionKind) {
    val current = uiState.webPermissionDialogRequest
    if (current?.kind == kind) {
        uiState.webPermissionDialogRequest = null
        current.onDeny(false)
    }
    if (webPermissionQueue.isNotEmpty()) {
        val remaining = ArrayDeque<WebPermissionDialogRequest>()
        val toDeny = mutableListOf<WebPermissionDialogRequest>()
        while (webPermissionQueue.isNotEmpty()) {
            val item = webPermissionQueue.removeFirst()
            if (item.kind == kind) toDeny.add(item) else remaining.addLast(item)
        }
        webPermissionQueue.addAll(remaining)
        toDeny.forEach { it.onDeny(false) }
    }
    if (uiState.webPermissionDialogRequest == null && webPermissionQueue.isNotEmpty()) {
        uiState.webPermissionDialogRequest = webPermissionQueue.removeFirst()
    }
}

internal fun MainActivity.requestAndroidPermissionsWithRationale(
    permissions: Array<String>,
    rationaleTitleRes: Int,
    rationaleMessageRes: Int,
    onResult: (Boolean) -> Unit
) {
    val missing = permissions.filter { !isSystemPermissionGranted(it) }.toTypedArray()
    if (missing.isEmpty()) {
        onResult(true)
        return
    }
    val needsRationale = missing.any { shouldShowRequestPermissionRationale(it) }
    if (needsRationale) {
        var answered = false
        fun finish(granted: Boolean) {
            if (!answered) {
                answered = true
                onResult(granted)
            }
        }
        uiState.confirmDialogConfig = ConfirmDialogConfig(
            title = getString(rationaleTitleRes),
            message = getString(rationaleMessageRes),
            positiveLabel = getString(R.string.action_allow),
            onPositive = { requestGeckoAndroidPermissions(missing) { finish(it) } },
            negativeLabel = getString(R.string.action_deny),
            onNegative = { finish(false) },
            cancelable = false
        )
    } else {
        requestGeckoAndroidPermissions(missing, onResult)
    }
}

private fun MainActivity.grantMediaWithSystemPermissions(
    request: PermissionRequest,
    grantCamera: Boolean,
    grantMic: Boolean,
    onCompleted: (cameraGranted: Boolean, micGranted: Boolean) -> Unit = { _, _ -> }
) {
    val needed = buildList {
        if (grantCamera && !isSystemPermissionGranted(Manifest.permission.CAMERA)) add(Manifest.permission.CAMERA)
        if (grantMic && !isSystemPermissionGranted(Manifest.permission.RECORD_AUDIO)) add(Manifest.permission.RECORD_AUDIO)
    }.toTypedArray()

    fun completeGrant() {
        val camOk = grantCamera && isSystemPermissionGranted(Manifest.permission.CAMERA)
        val micOk = grantMic && isSystemPermissionGranted(Manifest.permission.RECORD_AUDIO)
        val grantedResources = buildList {
            if (camOk) add(PermissionRequest.RESOURCE_VIDEO_CAPTURE)
            if (micOk) add(PermissionRequest.RESOURCE_AUDIO_CAPTURE)
        }
        onCompleted(camOk, micOk)
        if (grantedResources.isEmpty()) request.deny() else request.grant(grantedResources.toTypedArray())
    }

    if (needed.isEmpty()) {
        completeGrant()
        return
    }

    val (titleRes, messageRes) = when {
        Manifest.permission.CAMERA in needed && Manifest.permission.RECORD_AUDIO in needed ->
            R.string.camera_mic_permission_title to R.string.camera_mic_permission_message
        Manifest.permission.CAMERA in needed ->
            R.string.camera_permission_title to R.string.camera_permission_message
        else ->
            R.string.mic_permission_title to R.string.mic_permission_message
    }

    requestAndroidPermissionsWithRationale(needed, titleRes, messageRes) {
        completeGrant()
    }
}

internal fun MainActivity.onWebPermissionRequest(request: PermissionRequest) {
    val resources = request.resources
    val wantsCamera = PermissionRequest.RESOURCE_VIDEO_CAPTURE in resources
    val wantsMic = PermissionRequest.RESOURCE_AUDIO_CAPTURE in resources

    if (!wantsCamera && !wantsMic) {
        request.deny()
        return
    }

    val activeTab = tabManager.activeTab
    val isIncognito = activeTab?.isIncognito == true
    val tabId = activeTab?.id
    val rawOrigin = originFromRequest(request)
    val isSecure = isSecureOriginString(request.origin.toString())

    val cameraRule = if (wantsCamera) {
        resolveSitePermissionDecision(rawOrigin, SitePermissionDatabase.TYPE_CAMERA, isIncognito)
    } else {
        SiteRuleDecision.DENY
    }
    val micRule = if (wantsMic) {
        resolveSitePermissionDecision(rawOrigin, SitePermissionDatabase.TYPE_MIC, isIncognito)
    } else {
        SiteRuleDecision.DENY
    }

    val askCamera = wantsCamera && cameraRule == SiteRuleDecision.ASK
    val askMic = wantsMic && micRule == SiteRuleDecision.ASK
    val autoCamera = wantsCamera && cameraRule == SiteRuleDecision.ALLOW
    val autoMic = wantsMic && micRule == SiteRuleDecision.ALLOW

    if (!askCamera && !askMic) {
        if (!autoCamera && !autoMic) {
            request.deny()
        } else {
            grantMediaWithSystemPermissions(request, grantCamera = autoCamera, grantMic = autoMic)
        }
        return
    }

    val kind = when {
        askCamera && askMic -> WebPermissionKind.CAMERA_AND_MICROPHONE
        askCamera -> WebPermissionKind.CAMERA
        else -> WebPermissionKind.MICROPHONE
    }

    val displayOrigin = rawOrigin.ifEmpty {
        getString(
            if (kind == WebPermissionKind.MICROPHONE) R.string.mic_web_request_origin_unknown
            else R.string.camera_web_request_origin_unknown
        )
    }

    val (title, message) = when (kind) {
        WebPermissionKind.CAMERA_AND_MICROPHONE ->
            getString(R.string.camera_mic_web_request_title) to getString(R.string.camera_mic_web_request_message, displayOrigin)
        WebPermissionKind.CAMERA ->
            getString(R.string.camera_web_request_title) to getString(R.string.camera_web_request_message, displayOrigin)
        else ->
            getString(R.string.mic_web_request_title) to getString(R.string.mic_web_request_message, displayOrigin)
    }

    enqueueWebPermissionDialog(
        WebPermissionDialogRequest(
            kind = kind,
            title = title,
            host = displayOrigin,
            message = message,
            isIncognito = isIncognito,
            isSecure = isSecure,
            canRemember = true,
            tabId = tabId,
            onAllow = { remember ->
                grantMediaWithSystemPermissions(
                    request = request,
                    grantCamera = autoCamera || askCamera,
                    grantMic = autoMic || askMic
                ) { camOk, micOk ->
                    if (remember && !isIncognito) {
                        if (askCamera && camOk) {
                            SitePermissionManager.setState(this, rawOrigin, SitePermissionDatabase.TYPE_CAMERA, SitePermissionDatabase.STATE_ALLOW)
                        }
                        if (askMic && micOk) {
                            SitePermissionManager.setState(this, rawOrigin, SitePermissionDatabase.TYPE_MIC, SitePermissionDatabase.STATE_ALLOW)
                        }
                    }
                }
            },
            onDeny = { remember ->
                if (remember && !isIncognito) {
                    if (askCamera) {
                        SitePermissionManager.setState(this, rawOrigin, SitePermissionDatabase.TYPE_CAMERA, SitePermissionDatabase.STATE_DENY)
                    }
                    if (askMic) {
                        SitePermissionManager.setState(this, rawOrigin, SitePermissionDatabase.TYPE_MIC, SitePermissionDatabase.STATE_DENY)
                    }
                }
                if (autoCamera || autoMic) {
                    grantMediaWithSystemPermissions(request, grantCamera = autoCamera, grantMic = autoMic)
                } else {
                    request.deny()
                }
            }
        )
    )
}

private fun MainActivity.grantWebLocation(
    origin: String,
    callback: GeolocationCallback,
    onResolved: (granted: Boolean) -> Unit = {}
) {
    if (isSystemLocationGranted()) {
        onResolved(true)
        callback.invoke(origin, true, false)
    } else {
        requestGeckoAndroidPermissions(
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        ) { granted ->
            val ok = granted && isSystemLocationGranted()
            onResolved(ok)
            callback.invoke(origin, ok, false)
        }
    }
}

internal fun MainActivity.onWebGeolocationRequest(origin: String, callback: GeolocationCallback) {
    val activeTab = tabManager.activeTab
    val isIncognito = activeTab?.isIncognito == true
    val tabId = activeTab?.id
    val rawOrigin = originFromUriString(origin)

    when (resolveSitePermissionDecision(rawOrigin, SitePermissionDatabase.TYPE_LOCATION, isIncognito)) {
        SiteRuleDecision.ALLOW -> {
            grantWebLocation(origin, callback)
            return
        }
        SiteRuleDecision.DENY -> {
            callback.invoke(origin, false, false)
            return
        }
        SiteRuleDecision.ASK -> {}
    }

    val displayOrigin = rawOrigin.ifEmpty { getString(R.string.location_web_request_origin_unknown) }
    enqueueWebPermissionDialog(
        WebPermissionDialogRequest(
            kind = WebPermissionKind.LOCATION,
            title = getString(R.string.location_web_request_title),
            host = displayOrigin,
            message = getString(R.string.location_web_request_message, displayOrigin),
            isIncognito = isIncognito,
            isSecure = isSecureOriginString(origin),
            canRemember = true,
            tabId = tabId,
            onAllow = { remember ->
                grantWebLocation(origin, callback) { granted ->
                    if (granted && remember && !isIncognito) {
                        SitePermissionManager.setState(this, rawOrigin, SitePermissionDatabase.TYPE_LOCATION, SitePermissionDatabase.STATE_ALLOW)
                    }
                }
            },
            onDeny = { remember ->
                if (remember && !isIncognito) {
                    SitePermissionManager.setState(this, rawOrigin, SitePermissionDatabase.TYPE_LOCATION, SitePermissionDatabase.STATE_DENY)
                }
                callback.invoke(origin, false, false)
            }
        )
    )
}
