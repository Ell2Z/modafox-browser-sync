package org.modafox.browser.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.modafox.browser.R
import org.modafox.browser.base.ModaFoxActivity
import org.modafox.browser.ui.theme.LocalModaFoxColors
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

val ModaFoxDialogContentMaxHeight = 440.dp

private val ModaFoxDialogChromeHeight = 140.dp

@Composable
internal fun ModaFoxDialogStatusBarEffect(hideStatusBar: Boolean, hideSystemNavigation: Boolean) {
    val view = LocalView.current
    val context = LocalContext.current

    DisposableEffect(Unit) {
        val activity = context as? ModaFoxActivity
        activity?.trackDialogShown()
        onDispose { activity?.trackDialogDismissed() }
    }

    DisposableEffect(hideStatusBar, hideSystemNavigation) {
        val window = (view.parent as? DialogWindowProvider)?.window
        if (window != null) {
            val controller = WindowInsetsControllerCompat(window, window.decorView)
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (hideStatusBar) {
                controller.hide(WindowInsetsCompat.Type.statusBars())
            } else {
                controller.show(WindowInsetsCompat.Type.statusBars())
            }
            if (hideSystemNavigation) {
                controller.hide(WindowInsetsCompat.Type.navigationBars())
            } else {
                controller.show(WindowInsetsCompat.Type.navigationBars())
            }
        }
        onDispose {}
    }
}

fun Modifier.scrollToSelection(scrollState: ScrollState, selected: Boolean): Modifier = composed {
    val coroutineScope = rememberCoroutineScope()
    var hasScrolled by remember { mutableStateOf(false) }
    if (selected) {
        onGloballyPositioned { coordinates ->
            if (!hasScrolled) {
                hasScrolled = true
                val targetY = coordinates.positionInParent().y.roundToInt().coerceAtLeast(0)
                coroutineScope.launch { scrollState.scrollTo(targetY) }
            }
        }
    } else this
}

@Composable
fun ModaFoxDialogCancelFooter(onDismiss: () -> Unit) {
    val colors = LocalModaFoxColors.current
    Row(Modifier.fillMaxWidth().padding(end = 12.dp, bottom = 8.dp), horizontalArrangement = Arrangement.End) {
        TextButton(onClick = onDismiss) {
            Text(stringResource(R.string.action_cancel), color = colors.primary, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
fun ModaFoxDialogActionFooter(
    onCancel: () -> Unit,
    positiveLabel: String,
    onPositive: () -> Unit,
    positiveEnabled: Boolean = true,
    cancelLabel: String = stringResource(R.string.action_cancel)
) {
    val colors = LocalModaFoxColors.current
    Row(Modifier.fillMaxWidth().padding(end = 12.dp, bottom = 8.dp), horizontalArrangement = Arrangement.End) {
        TextButton(onClick = onCancel) {
            Text(cancelLabel, color = colors.primary, fontWeight = FontWeight.Medium)
        }
        TextButton(onClick = onPositive, enabled = positiveEnabled) {
            Text(
                positiveLabel,
                color = if (positiveEnabled) colors.primary else colors.secondaryText,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
fun ModaFoxDialog(
    title: String,
    hideStatusBar: Boolean, hideSystemNavigation: Boolean,
    onDismiss: () -> Unit,
    cancelable: Boolean = true,
    footer: @Composable () -> Unit = { ModaFoxDialogCancelFooter(onDismiss) },
    scrollState: ScrollState = rememberScrollState(),
    titleAlign: TextAlign = TextAlign.Start,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = LocalModaFoxColors.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = true,
            dismissOnBackPress = cancelable,
            dismissOnClickOutside = cancelable
        )
    ) {
        ModaFoxDialogStatusBarEffect(hideStatusBar, hideSystemNavigation)
        BoxWithConstraints {
            val maxContentHeight = (maxHeight - ModaFoxDialogChromeHeight)
                .coerceIn(0.dp, ModaFoxDialogContentMaxHeight)
            Surface(shape = RoundedCornerShape(24.dp), color = colors.popupBackground) {
                Column {
                    Text(
                        title,
                        color = colors.onSurface,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = titleAlign,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 8.dp)
                    )
                    Column(
                        Modifier
                            .heightIn(max = maxContentHeight)
                            .verticalScroll(scrollState)
                            .padding(horizontal = 8.dp)
                    ) { content() }
                    footer()
                }
            }
        }
    }
}

@Composable
fun ModaFoxTitlelessDialog(
    hideStatusBar: Boolean, hideSystemNavigation: Boolean,
    onDismiss: () -> Unit,
    cancelable: Boolean = true,
    footer: @Composable () -> Unit = { ModaFoxDialogCancelFooter(onDismiss) },
    scrollState: ScrollState = rememberScrollState(),
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = LocalModaFoxColors.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = true,
            dismissOnBackPress = cancelable,
            dismissOnClickOutside = cancelable
        )
    ) {
        ModaFoxDialogStatusBarEffect(hideStatusBar, hideSystemNavigation)
        BoxWithConstraints {
            val maxContentHeight = (maxHeight - ModaFoxDialogChromeHeight)
                .coerceIn(0.dp, ModaFoxDialogContentMaxHeight)
            Surface(shape = RoundedCornerShape(24.dp), color = colors.popupBackground) {
                Column {
                    Column(
                        Modifier
                            .heightIn(max = maxContentHeight)
                            .verticalScroll(scrollState)
                            .padding(horizontal = 8.dp, vertical = 8.dp)
                    ) { content() }
                    footer()
                }
            }
        }
    }
}
