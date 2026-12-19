package org.modafox.browser.browser.devtools

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.View
import android.widget.Toast
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.SoftwareKeyboardController
import org.modafox.browser.ui.findActivity
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.modafox.browser.R
import org.modafox.browser.ui.rememberSyncedTextFieldState
import org.modafox.browser.ui.theme.LocalModaFoxColors
import org.modafox.browser.ui.theme.ModaFoxColors
import org.modafox.browser.ui.theme.ModaFoxPalette

@Immutable
internal data class DevToolsTheme(
    val colors: ModaFoxColors,
    val accent: Color,
    val onAccent: Color,
    val panelSurface: Color,
    val cardSurface: Color,
    val inputSurface: Color,
    val success: Color,
    val warning: Color,
    val syntaxTag: Color,
    val syntaxAttrName: Color,
    val syntaxAttrValue: Color,
    val syntaxElement: Color
)

@Composable
internal fun rememberDevToolsTheme(isIncognito: Boolean): DevToolsTheme {
    val colors = LocalModaFoxColors.current
    return remember(colors, isIncognito) {
        val accent = if (isIncognito) ModaFoxPalette.incognitoAccent else colors.primary
        val onAccent = if (isIncognito) Color(0xFF141418) else colors.onPrimary
        DevToolsTheme(
            colors = colors,
            accent = accent,
            onAccent = onAccent,
            panelSurface = colors.background,
            cardSurface = colors.cardBackground,
            inputSurface = colors.addressBarColor,
            success = if (colors.isLight) Color(0xFF047857) else Color(0xFF6EE7B7),
            warning = if (colors.isLight) Color(0xFFB45309) else Color(0xFFFBBF24),
            syntaxTag = if (colors.isLight) Color(0xFF6D28D9) else Color(0xFFC4B5FD),
            syntaxAttrName = if (colors.isLight) Color(0xFFB45309) else Color(0xFFFCD34D),
            syntaxAttrValue = if (colors.isLight) Color(0xFF047857) else Color(0xFF6EE7B7),
            syntaxElement = if (colors.isLight) Color(0xFF7C3AED) else Color(0xFFC4B5FD)
        )
    }
}

internal fun releaseWebViewFocusAndShowIme(
    view: View,
    keyboardController: SoftwareKeyboardController?,
    focusRequester: FocusRequester? = null
) {
    val activity = view.context.findActivity()
    val current = activity?.currentFocus
    if (current != null && current !== view) {
        try { current.clearFocus() } catch (_: Throwable) {}
    }
    if (!view.hasFocus()) {
        try { view.requestFocus() } catch (_: Throwable) {}
    }
    focusRequester?.let { try { it.requestFocus() } catch (_: Throwable) {} }
    keyboardController?.show()
    activity?.window?.let { win ->
        try { WindowCompat.getInsetsController(win, view).show(WindowInsetsCompat.Type.ime()) } catch (_: Throwable) {}
    }
}

@Composable
internal fun DevToolsSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    theme: DevToolsTheme,
    modifier: Modifier = Modifier,
    imeAction: ImeAction = ImeAction.Search,
    onSubmit: (() -> Unit)? = null
) {
    var focused by remember { mutableStateOf(false) }
    val view = LocalView.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val borderColor by animateColorAsState(
        targetValue = if (focused) theme.accent else theme.colors.divider.copy(alpha = 0.65f),
        animationSpec = tween(150),
        label = "dtSearchBorder"
    )
    val state = rememberSyncedTextFieldState(value, onValueChange)
    val shape = RoundedCornerShape(10.dp)

    BasicTextField(
        state = state,
        modifier = modifier.onFocusChanged {
            val gained = it.isFocused && !focused
            focused = it.isFocused
            if (gained) releaseWebViewFocusAndShowIme(view, keyboardController)
        },
        lineLimits = TextFieldLineLimits.SingleLine,
        keyboardOptions = KeyboardOptions(imeAction = imeAction),
        onKeyboardAction = onSubmit?.let { handler ->
            KeyboardActionHandler { handler() }
        },
        textStyle = TextStyle(
            color = theme.colors.onSurface,
            fontSize = 11.5.sp,
            fontFamily = FontFamily.Monospace
        ),
        cursorBrush = SolidColor(theme.accent),
        decorator = TextFieldDecorator { innerTextField ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 32.dp)
                    .clip(shape)
                    .background(theme.inputSurface)
                    .border(0.9.dp, borderColor, shape)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Search,
                    contentDescription = null,
                    tint = if (focused) theme.accent else theme.colors.secondaryText,
                    modifier = Modifier.size(14.dp)
                )
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (state.text.isEmpty()) {
                        Text(
                            text = placeholder,
                            color = theme.colors.secondaryText,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    innerTextField()
                }
                if (value.isNotEmpty()) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.devtools_clear),
                        tint = theme.colors.secondaryText,
                        modifier = Modifier
                            .size(15.dp)
                            .clip(CircleShape)
                            .clickable { onValueChange("") }
                    )
                }
            }
        }
    )
}

@Composable
internal fun DevToolsFilterChip(
    label: String,
    selected: Boolean,
    theme: DevToolsTheme,
    onClick: () -> Unit,
    accentOverride: Color? = null
) {
    val activeColor = accentOverride ?: theme.accent
    val bg by animateColorAsState(
        targetValue = if (selected) activeColor.copy(alpha = 0.16f) else theme.cardSurface,
        animationSpec = tween(140),
        label = "dtChipBg"
    )
    val border by animateColorAsState(
        targetValue = if (selected) activeColor.copy(alpha = 0.65f) else theme.colors.divider.copy(alpha = 0.55f),
        animationSpec = tween(140),
        label = "dtChipBorder"
    )
    val textColor = if (selected) activeColor else theme.colors.secondaryText

    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .border(0.8.dp, border, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = textColor,
            maxLines = 1
        )
    }
}

@Composable
internal fun DevToolsCard(
    theme: DevToolsTheme,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        color = theme.cardSurface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(0.6.dp, theme.colors.divider.copy(alpha = 0.5f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            content = content
        )
    }
}

@Composable
internal fun DevToolsEmptyState(
    icon: ImageVector,
    message: String,
    theme: DevToolsTheme,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(theme.accent.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = theme.accent,
                modifier = Modifier.size(20.dp)
            )
        }
        Text(
            text = message,
            fontSize = 12.5.sp,
            color = theme.colors.secondaryText,
            textAlign = TextAlign.Center
        )
        action?.invoke()
    }
}

internal fun copyDevToolsText(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("DevTools", text))
    Toast.makeText(context, R.string.about_copied, Toast.LENGTH_SHORT).show()
}
