package org.modafox.browser.setup

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.modafox.browser.R
import org.modafox.browser.ui.theme.LocalModaFoxColors

@Immutable
internal data class OnboardingPalette(
    val isLight: Boolean,
    val bgTop: Color,
    val bgMid: Color,
    val bgBottom: Color,
    val card: Color,
    val cardInner: Color,
    val cardBorder: Color,
    val title: Color,
    val body: Color,
    val link: Color,
    val primaryButton: Color,
    val primaryButtonText: Color,
    val secondaryButtonText: Color,
    val activeDot: Color,
    val inactiveDot: Color,
    val accentGlow: Color,
    val success: Color
)

@Composable
internal fun rememberOnboardingPalette(): OnboardingPalette {
    val isLight = LocalModaFoxColors.current.isLight
    return if (isLight) {
        OnboardingPalette(
            isLight = true,
            bgTop = Color(0xFFEDE7FF),
            bgMid = Color(0xFFF7EEFF),
            bgBottom = Color(0xFFFFF1E6),
            card = Color(0xFFFFFFFF),
            cardInner = Color(0xFFF5F3FA),
            cardBorder = Color(0xFFE5E0F2),
            title = Color(0xFF1B1926),
            body = Color(0xFF535061),
            link = Color(0xFF6D28D9),
            primaryButton = Color(0xFF6D28D9),
            primaryButtonText = Color(0xFFFFFFFF),
            secondaryButtonText = Color(0xFF5B4A8A),
            activeDot = Color(0xFF4C1D95),
            inactiveDot = Color(0xFF4C1D95).copy(alpha = 0.24f),
            accentGlow = Color(0xFF8B5CF6),
            success = Color(0xFF16A34A)
        )
    } else {
        OnboardingPalette(
            isLight = false,
            bgTop = Color(0xFF1A0836),
            bgMid = Color(0xFF280F4D),
            bgBottom = Color(0xFF14062A),
            card = Color(0xFF2E2D33),
            cardInner = Color(0xFF393742),
            cardBorder = Color(0xFF4A4756),
            title = Color(0xFFF3F3F7),
            body = Color(0xFFC5C4CE),
            link = Color(0xFFA792FA),
            primaryButton = Color(0xFFC4B0FF),
            primaryButtonText = Color(0xFF1A1429),
            secondaryButtonText = Color(0xFFD2C8F0),
            activeDot = Color(0xFFE6E4F0),
            inactiveDot = Color(0xFFE6E4F0).copy(alpha = 0.30f),
            accentGlow = Color(0xFF7C3AED),
            success = Color(0xFF4ADE80)
        )
    }
}

@Composable
internal fun ModaFoxOnboardingBackdrop(
    palette: OnboardingPalette,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height

        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(palette.bgTop, palette.bgMid, palette.bgBottom)
            )
        )

        val upperArc = Path().apply {
            moveTo(-w * 0.15f, h * 0.22f)
            cubicTo(w * 0.12f, h * 0.10f, w * 0.42f, h * 0.30f, w * 0.22f, h * 0.42f)
            cubicTo(w * 0.02f, h * 0.54f, -w * 0.20f, h * 0.38f, -w * 0.15f, h * 0.22f)
            close()
        }
        drawPath(
            path = upperArc,
            brush = Brush.radialGradient(
                colors = if (palette.isLight) {
                    listOf(Color(0xFF8B5CF6).copy(alpha = 0.16f), Color.Transparent)
                } else {
                    listOf(Color(0xFF6D28D9).copy(alpha = 0.34f), Color.Transparent)
                },
                center = Offset(w * 0.04f, h * 0.26f),
                radius = w * 0.72f
            )
        )

        val lowerWave = Path().apply {
            moveTo(-w * 0.1f, h * 0.58f)
            cubicTo(w * 0.35f, h * 0.50f, w * 0.72f, h * 0.78f, w * 1.12f, h * 0.66f)
            lineTo(w * 1.12f, h * 1.05f)
            lineTo(-w * 0.1f, h * 1.05f)
            close()
        }
        drawPath(
            path = lowerWave,
            brush = Brush.linearGradient(
                colors = if (palette.isLight) {
                    listOf(
                        Color(0xFFA78BFA).copy(alpha = 0.22f),
                        Color(0xFFFB923C).copy(alpha = 0.16f)
                    )
                } else {
                    listOf(
                        Color(0xFF4C1D95).copy(alpha = 0.52f),
                        Color(0xFF3B0764).copy(alpha = 0.42f),
                        Color(0xFF7C2D12).copy(alpha = 0.22f)
                    )
                },
                start = Offset(0f, h * 0.55f),
                end = Offset(w, h)
            )
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = if (palette.isLight) {
                    listOf(Color(0xFFFB923C).copy(alpha = 0.18f), Color.Transparent)
                } else {
                    listOf(Color(0xFF581C87).copy(alpha = 0.40f), Color.Transparent)
                },
                center = Offset(w * 0.92f, h * 0.18f),
                radius = w * 0.62f
            ),
            radius = w * 0.62f,
            center = Offset(w * 0.92f, h * 0.18f)
        )
    }
}

@Composable
internal fun OnboardingCardShell(
    palette: OnboardingPalette,
    isSmallHeight: Boolean,
    modifier: Modifier = Modifier,
    scrollable: Boolean = true,
    bottomActions: @Composable ColumnScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        color = palette.card,
        shape = RoundedCornerShape(22.dp),
        shadowElevation = if (isSmallHeight) 2.dp else 10.dp,
        modifier = modifier.fillMaxSize()
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    horizontal = if (isSmallHeight) 20.dp else 24.dp,
                    vertical = if (isSmallHeight) 18.dp else 26.dp
                )
        ) {
            val scrollState = rememberScrollState()
            val contentModifier = if (scrollable) {
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                    .drawWithContent {
                        drawContent()
                        if (scrollState.canScrollForward) {
                            val fadeHeight = 28.dp.toPx()
                            drawRect(
                                brush = Brush.verticalGradient(
                                    colors = listOf(Color.Black, Color.Transparent),
                                    startY = size.height - fadeHeight,
                                    endY = size.height
                                ),
                                blendMode = BlendMode.DstIn
                            )
                        }
                    }
                    .verticalScroll(scrollState)
            } else {
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = contentModifier,
                content = content
            )
            Spacer(Modifier.height(if (isSmallHeight) 12.dp else 18.dp))
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth(),
                content = bottomActions
            )
        }
    }
}

@Composable
internal fun OnboardingPrimaryButton(
    text: String,
    palette: OnboardingPalette,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null
) {
    Button(
        onClick = onClick,
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = palette.primaryButton,
            contentColor = palette.primaryButtonText
        ),
        elevation = ButtonDefaults.buttonElevation(
            defaultElevation = 0.dp,
            pressedElevation = 0.dp
        ),
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
        )
    }
}

@Composable
internal fun OnboardingSecondaryButton(
    text: String,
    palette: OnboardingPalette,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    TextButton(
        onClick = onClick,
        shape = CircleShape,
        colors = ButtonDefaults.textButtonColors(
            contentColor = palette.secondaryButtonText
        ),
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
        )
    }
}

@Composable
internal fun OnboardingPagerDots(
    count: Int,
    current: Int,
    palette: OnboardingPalette,
    modifier: Modifier = Modifier
) {
    val description = stringResource(R.string.setup_step_counter, current + 1, count)
    val dotSize = 7.dp
    val activeWidth = 20.dp

    Row(
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.clearAndSetSemantics { contentDescription = description }
    ) {
        repeat(count) { idx ->
            val selected = idx == current
            val width by animateDpAsState(
                targetValue = if (selected) activeWidth else dotSize,
                animationSpec = spring(dampingRatio = 0.65f, stiffness = 340f),
                label = "onboarding_dot_w"
            )
            val tint by animateColorAsState(
                targetValue = when {
                    selected -> palette.activeDot
                    idx < current -> palette.activeDot.copy(alpha = 0.55f)
                    else -> palette.inactiveDot
                },
                label = "onboarding_dot_c"
            )
            Box(
                modifier = Modifier
                    .height(dotSize)
                    .width(width)
                    .clip(CircleShape)
                    .background(tint)
            )
        }
    }
}

/**
 * Shared onboarding illustration slot with an optional animated completion check badge.
 */
@Composable
internal fun OnboardingCheckedIllustration(
    @DrawableRes drawableRes: Int,
    aspectRatio: Float,
    width: Dp,
    checked: Boolean,
    palette: OnboardingPalette,
    modifier: Modifier = Modifier
) {
    val checkScale by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.48f, stiffness = 320f),
        label = "onboarding_check_scale"
    )

    Box(
        modifier = modifier
            .width(width)
            .aspectRatio(aspectRatio),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(drawableRes),
            contentDescription = null,
            modifier = Modifier.fillMaxSize()
        )
        if (checkScale > 0.01f) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 6.dp, bottom = 2.dp)
                    .graphicsLayer {
                        scaleX = checkScale
                        scaleY = checkScale
                    }
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(palette.success)
                    .border(3.dp, palette.card, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.Check,
                    contentDescription = null,
                    tint = Color(0xFF0A2614),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

internal fun onboardingListItemShape(index: Int, count: Int): RoundedCornerShape {
    val outer = 16.dp
    val inner = 4.dp
    return when {
        count <= 1 -> RoundedCornerShape(outer)
        index == 0 -> RoundedCornerShape(topStart = outer, topEnd = outer, bottomStart = inner, bottomEnd = inner)
        index == count - 1 -> RoundedCornerShape(topStart = inner, topEnd = inner, bottomStart = outer, bottomEnd = outer)
        else -> RoundedCornerShape(inner)
    }
}
