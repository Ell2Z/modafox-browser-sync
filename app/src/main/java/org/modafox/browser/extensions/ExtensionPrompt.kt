package org.modafox.browser.extensions

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.WebExtension

sealed class ExtensionPrompt(
    val extension: WebExtension,
    val permissions: List<String>,
    val origins: List<String>,
    val dataCollection: List<String>
) {
    val name: String get() = extension.metaData.name?.takeIf { it.isNotBlank() } ?: extension.id

    class Install(
        extension: WebExtension,
        permissions: List<String>,
        origins: List<String>,
        dataCollection: List<String>,
        val result: GeckoResult<WebExtension.PermissionPromptResponse>
    ) : ExtensionPrompt(extension, permissions, origins, dataCollection) {
        val supportsPrivateBrowsing: Boolean
            get() = !extension.metaData.incognito.equals("not_allowed", ignoreCase = true)
    }

    class Update(
        extension: WebExtension,
        permissions: List<String>,
        origins: List<String>,
        dataCollection: List<String>,
        val result: GeckoResult<AllowOrDeny>
    ) : ExtensionPrompt(extension, permissions, origins, dataCollection)

    class Optional(
        extension: WebExtension,
        permissions: List<String>,
        origins: List<String>,
        dataCollection: List<String>,
        val result: GeckoResult<AllowOrDeny>
    ) : ExtensionPrompt(extension, permissions, origins, dataCollection)
}

class UnsignedInstallRequest(
    val uri: String,
    val stagedFile: java.io.File,
    val name: String = "",
    val version: String = "",
    val extensionId: String = "",
    val permissions: List<String> = emptyList()
) {
    val fileName: String
        get() = name.takeIf { it.isNotBlank() }
            ?: runCatching { android.net.Uri.decode(uri.substringBefore('#').substringBefore('?').substringAfterLast('/')) }
                .getOrNull()
                ?.takeIf { it.isNotBlank() }
            ?: uri
}

class ExtensionPopup(
    val extensionId: String,
    initialTitle: String,
    val session: GeckoSession,
    val fullScreen: Boolean
) {
    var title by mutableStateOf(initialTitle)
    var canGoBack by mutableStateOf(false)
}

class ExtensionFileRequest(
    val mimeTypes: Array<String>,
    val multiple: Boolean,
    val onResult: (List<android.net.Uri>) -> Unit
) {
    var launched = false
}

class ExtensionAndroidPermissionRequest(
    val permissions: Array<String>,
    val onResult: (Boolean) -> Unit
) {
    var launched = false
}

class ExtensionPopupPermissionRequest(
    val extensionName: String,
    val messageRes: Int,
    val onDecision: (Boolean) -> Unit
) {
    private var completed = false

    fun decide(allow: Boolean) {
        if (completed) return
        completed = true
        onDecision(allow)
    }
}
