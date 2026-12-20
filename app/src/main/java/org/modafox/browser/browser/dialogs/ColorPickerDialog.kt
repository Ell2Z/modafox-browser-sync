package org.modafox.browser.browser.dialogs

import org.modafox.browser.browser.webview.ModaFoxWebView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import org.modafox.browser.ui.ModaFoxColorPickerDialog
import java.lang.ref.WeakReference
import java.util.Locale

class ColorPickerRequest(
    val id: String,
    val value: String,
    val webView: WeakReference<ModaFoxWebView> = WeakReference(null),
    val onApply: ((String) -> Unit)? = null,
    val onCancel: (() -> Unit)? = null
)

private fun parseColorValue(value: String): Color {
    val match = Regex("^#([0-9a-fA-F]{6})$").matchEntire(value.trim())
    val rgb = match?.groupValues?.get(1)?.toLong(16) ?: 0L
    return Color(0xFF000000L or rgb)
}

private fun formatColorValue(color: Color): String =
    String.format(Locale.ROOT, "#%06x", color.toArgb() and 0xFFFFFF)

@Composable
internal fun ColorPickerDialog(request: ColorPickerRequest, hideStatusBar: Boolean, hideSystemNavigation: Boolean, onDismiss: () -> Unit) {
    val initial = remember(request) { parseColorValue(request.value) }

    fun applyValue(value: String) {
        request.onApply?.let {
            it(value)
            return
        }
        val webView = request.webView.get() ?: return
        val quotedId = org.json.JSONObject.quote(request.id)
        val quoted = org.json.JSONObject.quote(value)
        webView.evaluateJavascript("window.__modafoxApplyColor && window.__modafoxApplyColor($quotedId, $quoted)", null)
    }

    ModaFoxColorPickerDialog(
        initial = initial,
        hideStatusBar = hideStatusBar,
        hideSystemNavigation = hideSystemNavigation,
        onDismiss = {
            request.onCancel?.invoke()
            onDismiss()
        }
    ) { picked ->
        applyValue(formatColorValue(picked))
    }
}
