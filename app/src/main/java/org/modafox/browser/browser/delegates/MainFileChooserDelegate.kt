package org.modafox.browser.browser.delegates
import org.modafox.browser.browser.MainActivity

internal fun MainActivity.onShowFileChooser(
    callback: android.webkit.ValueCallback<Array<android.net.Uri>>,
    params: org.modafox.browser.browser.webview.FileChooserParams
): Boolean {
    filePathCallback?.onReceiveValue(null)
    filePathCallback = null

    val accept = params.acceptTypes?.joinToString(",")?.lowercase().orEmpty()
    val wantsCameraCapture = params.isCaptureEnabled && (
        accept.isEmpty() || accept.contains("*/*") || accept.contains("image") || accept.contains("video")
    )

    if (wantsCameraCapture) {
        val hasCameraPermission = androidx.core.content.ContextCompat.checkSelfPermission(
            this, android.Manifest.permission.CAMERA
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED

        if (!hasCameraPermission) {
            pendingFileChooserCallback = callback
            pendingFileChooserParams = params
            if (shouldShowRequestPermissionRationale(android.Manifest.permission.CAMERA)) {
                uiState.confirmDialogConfig = org.modafox.browser.ui.listscreen.ConfirmDialogConfig(
                    title = getString(org.modafox.browser.R.string.camera_permission_title),
                    message = getString(org.modafox.browser.R.string.camera_permission_message),
                    cancelable = false,
                    positiveLabel = getString(org.modafox.browser.R.string.action_allow),
                    onPositive = { cameraPermissionLauncher.launch(android.Manifest.permission.CAMERA) },
                    negativeLabel = getString(org.modafox.browser.R.string.action_not_now),
                    onNegative = {
                        val cb = pendingFileChooserCallback
                        val pending = pendingFileChooserParams
                        pendingFileChooserCallback = null
                        pendingFileChooserParams = null
                        if (cb != null && pending != null && !launchFileChooser(cb, pending)) cb.onReceiveValue(null)
                    }
                )
            } else {
                cameraPermissionLauncher.launch(android.Manifest.permission.CAMERA)
            }
            return true
        }
    }

    return launchFileChooser(callback, params)
}

internal fun MainActivity.launchFileChooser(
    callback: android.webkit.ValueCallback<Array<android.net.Uri>>,
    params: org.modafox.browser.browser.webview.FileChooserParams
): Boolean {
    filePathCallback = callback

    val accept = params.acceptTypes?.joinToString(",")?.lowercase()?.ifBlank { "*/*" } ?: "*/*"
    val allowsAll = accept.contains("*/*")
    val allowsImage = allowsAll || accept.contains("image")
    val allowsVideo = allowsAll || accept.contains("video")
    val allowsAudio = allowsAll || accept.contains("audio")
    val isImageOnly = accept.contains("image") && !accept.contains("video") && !accept.contains("audio") && !allowsAll
    val isVideoOnly = accept.contains("video") && !accept.contains("image") && !allowsAll
    val allowMultiple = params.mode == org.modafox.browser.browser.webview.FileChooserParams.MODE_OPEN_MULTIPLE

    val extraIntents = mutableListOf<android.content.Intent>()

    val canUseCamera = androidx.core.content.ContextCompat.checkSelfPermission(
        this, android.Manifest.permission.CAMERA
    ) == android.content.pm.PackageManager.PERMISSION_GRANTED

    if (allowsImage && canUseCamera) {
        try {
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.Images.Media.TITLE, "modafox_capture_${System.currentTimeMillis()}")
                put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            }
            val uri = contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                cameraImageUri = uri
                extraIntents.add(android.content.Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE).apply {
                    putExtra(android.provider.MediaStore.EXTRA_OUTPUT, uri)
                })
            }
        } catch (_: Exception) {}
    }

    if (allowsAudio) {
        try { extraIntents.add(android.content.Intent(android.provider.MediaStore.Audio.Media.RECORD_SOUND_ACTION)) } catch (_: Exception) {}
    }
    if (allowsVideo && canUseCamera) {
        extraIntents.add(android.content.Intent(android.provider.MediaStore.ACTION_VIDEO_CAPTURE))
    }

    val mimeType = when {
        isImageOnly -> "image/*"
        isVideoOnly -> "video/*"
        accept.contains("audio") && !accept.contains("*/*") -> "audio/*"
        else -> "*/*"
    }

    val contentIntent = android.content.Intent(android.content.Intent.ACTION_GET_CONTENT).apply {
        type = mimeType
        addCategory(android.content.Intent.CATEGORY_OPENABLE)
        if (allowMultiple) putExtra(android.content.Intent.EXTRA_ALLOW_MULTIPLE, true)
    }

    val chooser = android.content.Intent.createChooser(contentIntent, null).apply {
        if (extraIntents.isNotEmpty()) putExtra(android.content.Intent.EXTRA_INITIAL_INTENTS, extraIntents.toTypedArray())
    }

    try {
        fileChooserLauncher.launch(chooser)
    } catch (_: android.content.ActivityNotFoundException) {
        filePathCallback = null
        cameraImageUri = null
        cameraVideoUri = null
        return false
    }
    return true
}
