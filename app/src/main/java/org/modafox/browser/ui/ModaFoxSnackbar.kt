package org.modafox.browser.ui

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import org.modafox.browser.ui.theme.LocalModaFoxColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

interface SnackbarHostActivity {
    val snackbarHostState: SnackbarHostState
}

const val UNDO_SNACKBAR_TIMEOUT_MS = 4500L

private fun Any.recommendedSnackbarTimeout(timeoutMs: Long): Long {
    val context = this as? android.content.Context ?: return timeoutMs
    if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q) return timeoutMs
    val manager = context.getSystemService(android.view.accessibility.AccessibilityManager::class.java) ?: return timeoutMs
    return manager.getRecommendedTimeoutMillis(
        timeoutMs.toInt(),
        android.view.accessibility.AccessibilityManager.FLAG_CONTENT_TEXT or android.view.accessibility.AccessibilityManager.FLAG_CONTENT_CONTROLS
    ).toLong()
}

class ModaFoxRichSnackbarVisuals(
    override val message: String,
    override val actionLabel: String?,
    val icon: ImageVector? = null,
    val actionIcon: ImageVector? = null,
    override val duration: SnackbarDuration = SnackbarDuration.Indefinite
) : SnackbarVisuals {
    override val withDismissAction: Boolean = false
}

fun <T> T.showModaFoxSnackbar(
    message: String,
    actionLabel: String? = null,
    timeoutMs: Long? = null,
    icon: ImageVector? = null,
    actionIcon: ImageVector? = null,
    onAction: (() -> Unit)? = null
) where T : SnackbarHostActivity, T : LifecycleOwner {
    lifecycleScope.launch {
        snackbarHostState.currentSnackbarData?.dismiss()
        val timeout = timeoutMs?.let { ms ->
            val effective = recommendedSnackbarTimeout(ms)
            launch {
                delay(effective)
                snackbarHostState.currentSnackbarData?.dismiss()
            }
        }
        val duration = if (timeoutMs != null) SnackbarDuration.Indefinite else SnackbarDuration.Long
        val result = if (icon != null || actionIcon != null) {
            snackbarHostState.showSnackbar(
                ModaFoxRichSnackbarVisuals(
                    message = message,
                    actionLabel = actionLabel,
                    icon = icon,
                    actionIcon = actionIcon,
                    duration = duration
                )
            )
        } else {
            snackbarHostState.showSnackbar(
                message = message,
                actionLabel = actionLabel,
                duration = duration
            )
        }
        timeout?.cancel()
        if (result == SnackbarResult.ActionPerformed) onAction?.invoke()
    }
}

class ModaFoxDestinationSnackbarVisuals(
    override val message: String,
    val destination: String,
    override val actionLabel: String
) : SnackbarVisuals {
    override val withDismissAction: Boolean = false
    override val duration: SnackbarDuration = SnackbarDuration.Indefinite
}

class ModaFoxTwoActionSnackbarVisuals(
    override val message: String,
    override val actionLabel: String,
    val secondaryActionLabel: String,
    val onSecondaryAction: () -> Unit
) : SnackbarVisuals {
    override val withDismissAction: Boolean = false
    override val duration: SnackbarDuration = SnackbarDuration.Indefinite
}

fun <T> T.showModaFoxTwoActionSnackbar(
    message: String,
    actionLabel: String,
    onAction: () -> Unit,
    secondaryActionLabel: String,
    onSecondaryAction: () -> Unit
) where T : SnackbarHostActivity, T : LifecycleOwner {
    lifecycleScope.launch {
        snackbarHostState.currentSnackbarData?.dismiss()
        val timeout = launch {
            delay(recommendedSnackbarTimeout(UNDO_SNACKBAR_TIMEOUT_MS))
            snackbarHostState.currentSnackbarData?.dismiss()
        }
        val result = snackbarHostState.showSnackbar(
            ModaFoxTwoActionSnackbarVisuals(message, actionLabel, secondaryActionLabel, onSecondaryAction)
        )
        timeout.cancel()
        if (result == SnackbarResult.ActionPerformed) onAction()
    }
}

private const val DESTINATION_SNACKBAR_TIMEOUT_MS = 3000L

fun <T> T.showModaFoxDestinationSnackbar(
    message: String,
    destination: String,
    actionLabel: String,
    onAction: () -> Unit,
    onDismissed: () -> Unit = {}
) where T : SnackbarHostActivity, T : LifecycleOwner {
    lifecycleScope.launch {
        var acted = false
        try {
            snackbarHostState.currentSnackbarData?.dismiss()
            val timeout = launch {
                delay(DESTINATION_SNACKBAR_TIMEOUT_MS)
                snackbarHostState.currentSnackbarData?.dismiss()
            }
            val result = snackbarHostState.showSnackbar(
                ModaFoxDestinationSnackbarVisuals(message, destination, actionLabel)
            )
            timeout.cancel()
            if (result == SnackbarResult.ActionPerformed) {
                acted = true
                onAction()
            }
        } finally {
            if (!acted) onDismissed()
        }
    }
}

@Composable
private fun SwipeToDismissSnackbar(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    var offsetX by remember { mutableFloatStateOf(0f) }
    var widthPx by remember { mutableFloatStateOf(0f) }
    val flingVelocityPx = with(LocalDensity.current) { 500.dp.toPx() }
    Box(
        modifier = Modifier
            .onSizeChanged { widthPx = it.width.toFloat() }
            .graphicsLayer {
                translationX = offsetX
                alpha = if (widthPx > 0f) (1f - abs(offsetX) / widthPx).coerceIn(0f, 1f) else 1f
            }
            .draggable(
                orientation = Orientation.Horizontal,
                state = rememberDraggableState { delta -> offsetX += delta },
                onDragStopped = { velocity ->
                    val shouldDismiss = abs(offsetX) > widthPx * 0.35f ||
                        (abs(velocity) > flingVelocityPx && velocity * offsetX > 0f)
                    if (shouldDismiss) {
                        val target = if (offsetX >= 0f) widthPx else -widthPx
                        try {
                            animate(offsetX, target, animationSpec = tween(150)) { value, _ -> offsetX = value }
                        } finally {
                            onDismiss()
                        }
                    } else {
                        animate(offsetX, 0f, animationSpec = spring()) { value, _ -> offsetX = value }
                    }
                }
            )
    ) {
        content()
    }
}

@Composable
fun ModaFoxSnackbarHost(hostState: SnackbarHostState, bottomOffset: Dp? = null) {
    val colors = LocalModaFoxColors.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (bottomOffset != null) {
                    Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = bottomOffset)
                } else {
                    Modifier
                        .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                        .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 12.dp)
                }
            ),
        contentAlignment = Alignment.BottomCenter
    ) {
        SnackbarHost(hostState, modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth()) { data ->
            val visuals = data.visuals
            val leadingIcon = (visuals as? ModaFoxRichSnackbarVisuals)?.icon
            val actionIcon = (visuals as? ModaFoxRichSnackbarVisuals)?.actionIcon
            SwipeToDismissSnackbar(onDismiss = { data.dismiss() }) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = colors.popupBackground,
                    contentColor = colors.popupText,
                    shadowElevation = 8.dp,
                    tonalElevation = 0.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                start = if (leadingIcon != null) 12.dp else 16.dp,
                                end = 10.dp,
                                top = 8.dp,
                                bottom = 8.dp
                            )
                    ) {
                        if (leadingIcon != null) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(colors.primary.copy(alpha = 0.14f))
                            ) {
                                Icon(
                                    imageVector = leadingIcon,
                                    contentDescription = null,
                                    tint = colors.primary,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                        }
                        Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                            Text(
                                text = visuals.message,
                                color = colors.popupText,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (visuals is ModaFoxDestinationSnackbarVisuals) {
                                Text(
                                    text = visuals.destination,
                                    color = colors.primary,
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                        }
                        if (visuals is ModaFoxTwoActionSnackbarVisuals) {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                TextButton(onClick = { data.dismiss(); visuals.onSecondaryAction() }) {
                                    Text(visuals.secondaryActionLabel, color = colors.primary, fontWeight = FontWeight.Medium)
                                }
                                SnackbarActionPill(visuals.actionLabel, colors.primary) { data.performAction() }
                            }
                        } else {
                            visuals.actionLabel?.let { label ->
                                SnackbarActionPill(label, colors.primary, leadingIcon = actionIcon) { data.performAction() }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SnackbarActionPill(
    label: String,
    accent: androidx.compose.ui.graphics.Color,
    leadingIcon: ImageVector? = null,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .clip(CircleShape)
            .background(accent.copy(alpha = 0.14f))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp)
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(15.dp)
            )
        }
        Text(label, color = accent, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
    }
}
