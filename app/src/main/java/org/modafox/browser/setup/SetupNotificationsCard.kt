package org.modafox.browser.setup

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.modafox.browser.R
import org.modafox.browser.ui.theme.ModaFoxComposeTheme
import kotlin.math.PI
import kotlin.math.sin

@Composable
internal fun NotificationsOnboardingCard(
    granted: Boolean,
    isSmallHeight: Boolean,
    palette: OnboardingPalette,
    onAllow: () -> Unit,
    onFinish: () -> Unit
) {
    val haptics = rememberSetupHaptics()
    val illustrationSize = if (isSmallHeight) 132.dp else 182.dp

    OnboardingCardShell(
        palette = palette,
        isSmallHeight = isSmallHeight,
        bottomActions = {
            if (granted) {
                OnboardingPrimaryButton(
                    text = stringResource(R.string.setup_start_browsing),
                    icon = Icons.Outlined.Check,
                    palette = palette,
                    onClick = {
                        haptics.confirm()
                        onFinish()
                    }
                )
            } else {
                OnboardingPrimaryButton(
                    text = stringResource(R.string.setup_notifications_allow),
                    palette = palette,
                    onClick = {
                        haptics.click()
                        onAllow()
                    }
                )
                OnboardingSecondaryButton(
                    text = stringResource(R.string.setup_not_now),
                    palette = palette,
                    onClick = {
                        haptics.click()
                        onFinish()
                    }
                )
            }
        }
    ) {
        Spacer(Modifier.height(if (isSmallHeight) 6.dp else 22.dp))

        ModaFoxNotificationsIllustration(
            granted = granted,
            palette = palette,
            size = illustrationSize
        )

        Spacer(Modifier.height(if (isSmallHeight) 16.dp else 24.dp))

        Text(
            text = stringResource(
                if (granted) R.string.setup_card_notif_title_done else R.string.setup_card_notif_title
            ),
            style = MaterialTheme.typography.headlineSmall.copy(
                fontSize = if (isSmallHeight) 20.sp else 22.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.2).sp
            ),
            color = palette.title,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() }
        )

        Spacer(Modifier.height(if (isSmallHeight) 10.dp else 14.dp))

        Text(
            text = stringResource(
                if (granted) R.string.setup_card_notif_body_done else R.string.setup_card_notif_body
            ),
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 14.sp,
                lineHeight = 20.sp
            ),
            color = palette.body,
            textAlign = TextAlign.Center
        )

        Spacer(Modifier.weight(1f, fill = true))
    }
}

/**
 * Custom ModaFox Notifications illustration matching Card 2's visual weight:
 * A glowing bell centerpiece flanked by floating live ADM download progress &
 * background media playback notification preview cards.
 */
@Composable
private fun ModaFoxNotificationsIllustration(
    granted: Boolean,
    palette: OnboardingPalette,
    size: Dp,
    modifier: Modifier = Modifier
) {
    val idle = rememberInfiniteTransition(label = "notif_idle")
    val sway by idle.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "bell_sway"
    )
    val progress by idle.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.88f,
        animationSpec = infiniteRepeatable(
            animation = tween(2800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "dl_progress"
    )
    val checkScale by animateFloatAsState(
        targetValue = if (granted) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.48f, stiffness = 320f),
        label = "notif_check"
    )
    val haloColor by animateColorAsState(
        targetValue = if (granted) palette.success else Color(0xFFFF8C24),
        label = "notif_halo"
    )

    Canvas(modifier = modifier.size(size)) {
        val sx = this.size.width / 200f
        val sy = this.size.height / 200f

        withTransform({ scale(sx, sy, pivot = Offset.Zero) }) {
            val c = Offset(100f, 96f)

            // Ambient radial glow
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        haloColor.copy(alpha = if (palette.isLight) 0.22f else 0.26f),
                        Color(0xFF7C3AED).copy(alpha = if (palette.isLight) 0.10f else 0.16f),
                        Color.Transparent
                    ),
                    center = c,
                    radius = 88f
                ),
                radius = 88f,
                center = c
            )

            // Floating mini ADM download notification card (top-left)
            val dlBob = sin((sway * PI / 2f).toFloat()) * 3f
            val dlTopLeft = Offset(16f, 28f + dlBob)
            drawRoundRect(
                color = if (palette.isLight) Color.White else Color(0xFF393746),
                topLeft = dlTopLeft,
                size = Size(88f, 34f),
                cornerRadius = CornerRadius(11f, 11f)
            )
            drawRoundRect(
                color = palette.link.copy(alpha = 0.45f),
                topLeft = dlTopLeft,
                size = Size(88f, 34f),
                cornerRadius = CornerRadius(11f, 11f),
                style = Stroke(width = 1.4f)
            )
            // Download progress track + animated fill bar
            drawRoundRect(
                color = palette.body.copy(alpha = 0.22f),
                topLeft = Offset(dlTopLeft.x + 10f, dlTopLeft.y + 11f),
                size = Size(42f, 4.5f),
                cornerRadius = CornerRadius(2.5f, 2.5f)
            )
            drawRoundRect(
                color = palette.body.copy(alpha = 0.18f),
                topLeft = Offset(dlTopLeft.x + 10f, dlTopLeft.y + 21f),
                size = Size(68f, 5f),
                cornerRadius = CornerRadius(2.5f, 2.5f)
            )
            drawRoundRect(
                brush = Brush.horizontalGradient(listOf(Color(0xFFFFB703), Color(0xFFFF7A18))),
                topLeft = Offset(dlTopLeft.x + 10f, dlTopLeft.y + 21f),
                size = Size(68f * progress, 5f),
                cornerRadius = CornerRadius(2.5f, 2.5f)
            )

            // Floating mini Media playback card (bottom-right)
            val mediaTopLeft = Offset(102f, 138f - dlBob)
            drawRoundRect(
                color = if (palette.isLight) Color.White else Color(0xFF393746),
                topLeft = mediaTopLeft,
                size = Size(84f, 34f),
                cornerRadius = CornerRadius(11f, 11f)
            )
            drawRoundRect(
                color = Color(0xFFFF8C24).copy(alpha = 0.45f),
                topLeft = mediaTopLeft,
                size = Size(84f, 34f),
                cornerRadius = CornerRadius(11f, 11f),
                style = Stroke(width = 1.4f)
            )
            // Mini play icon circle
            val playCenter = Offset(mediaTopLeft.x + 17f, mediaTopLeft.y + 17f)
            drawCircle(
                brush = Brush.linearGradient(listOf(Color(0xFFFF8C24), Color(0xFFE11D48))),
                radius = 9f,
                center = playCenter
            )
            val tri = Path().apply {
                moveTo(playCenter.x - 2.5f, playCenter.y - 4f)
                lineTo(playCenter.x + 4.5f, playCenter.y)
                lineTo(playCenter.x - 2.5f, playCenter.y + 4f)
                close()
            }
            drawPath(tri, Color.White)
            // Mini audio lines
            drawRoundRect(
                color = palette.title.copy(alpha = 0.55f),
                topLeft = Offset(mediaTopLeft.x + 32f, mediaTopLeft.y + 11f),
                size = Size(38f, 4.5f),
                cornerRadius = CornerRadius(2.2f, 2.2f)
            )
            drawRoundRect(
                color = palette.body.copy(alpha = 0.30f),
                topLeft = Offset(mediaTopLeft.x + 32f, mediaTopLeft.y + 19f),
                size = Size(26f, 4f),
                cornerRadius = CornerRadius(2f, 2f)
            )

            // Centerpiece Bell Circle
            drawCircle(
                brush = Brush.linearGradient(
                    colors = listOf(Color(0xFF23173B), Color(0xFF15121F)),
                    start = Offset(c.x - 38f, c.y - 38f),
                    end = Offset(c.x + 38f, c.y + 38f)
                ),
                radius = 40f,
                center = c
            )
            drawCircle(
                brush = Brush.linearGradient(
                    colors = listOf(Color(0xFFFFB703), Color(0xFFE11D48), Color(0xFF8B5CF6)),
                    start = Offset(c.x - 40f, c.y - 40f),
                    end = Offset(c.x + 40f, c.y + 40f)
                ),
                radius = 40f,
                center = c,
                style = Stroke(width = 2.4f)
            )

            // Stylized animated bell inside centerpiece
            rotate(degrees = if (granted) 0f else sway * 7f, pivot = Offset(c.x, c.y - 18f)) {
                val bellPath = Path().apply {
                    moveTo(c.x, c.y - 20f)
                    cubicTo(c.x - 14f, c.y - 20f, c.x - 18f, c.y - 6f, c.x - 19f, c.y + 7f)
                    lineTo(c.x - 23f, c.y + 13f)
                    lineTo(c.x + 23f, c.y + 13f)
                    lineTo(c.x + 19f, c.y + 7f)
                    cubicTo(c.x + 18f, c.y - 6f, c.x + 14f, c.y - 20f, c.x, c.y - 20f)
                    close()
                }
                drawPath(
                    path = bellPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(Color(0xFFFFD166), Color(0xFFFF7A18), Color(0xFFEA580C)),
                        startY = c.y - 20f,
                        endY = c.y + 14f
                    )
                )
                // Bell clapper
                drawCircle(Color(0xFFFFB703), radius = 5.2f, center = Offset(c.x, c.y + 16.5f))
                // Top crown knob
                drawCircle(Color(0xFFFFE599), radius = 3.2f, center = Offset(c.x, c.y - 21.5f))
            }

            // Notification badge dot or animated granted check badge
            val badgeCenter = Offset(c.x + 30f, c.y - 26f)
            if (checkScale > 0.01f) {
                withTransform({ scale(checkScale, checkScale, pivot = badgeCenter) }) {
                    drawCircle(palette.success, radius = 15f, center = badgeCenter)
                    drawCircle(palette.card, radius = 15f, center = badgeCenter, style = Stroke(width = 3f))
                    val check = Path().apply {
                        moveTo(badgeCenter.x - 5.5f, badgeCenter.y + 0.5f)
                        lineTo(badgeCenter.x - 1.5f, badgeCenter.y + 4.5f)
                        lineTo(badgeCenter.x + 6f, badgeCenter.y - 4f)
                    }
                    drawPath(
                        path = check,
                        color = Color(0xFF0A2614),
                        style = Stroke(width = 3f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                }
            } else {
                drawCircle(Color(0xFFE11D48), radius = 9.5f, center = badgeCenter)
                drawCircle(palette.card, radius = 9.5f, center = badgeCenter, style = Stroke(width = 2.6f))
            }
        }
    }
}

@Preview(name = "Card 6 Notifications Dark", showBackground = true, widthDp = 360, heightDp = 640)
@Composable
private fun PreviewNotificationsCardDark() {
    ModaFoxComposeTheme(theme = "dark") {
        NotificationsOnboardingCard(
            granted = false,
            isSmallHeight = false,
            palette = rememberOnboardingPalette(),
            onAllow = {},
            onFinish = {}
        )
    }
}
