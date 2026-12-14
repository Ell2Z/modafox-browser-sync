package org.modafox.browser.setup

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BrightnessAuto
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.modafox.browser.R
import org.modafox.browser.ui.theme.ModaFoxComposeTheme

private data class ThemeOption(val key: String, val labelRes: Int, val icon: ImageVector)
private data class ToolbarOption(val key: String, val labelRes: Int, val descRes: Int)

private val OnboardingThemes = listOf(
    ThemeOption("system", R.string.theme_system, Icons.Outlined.BrightnessAuto),
    ThemeOption("light", R.string.theme_light, Icons.Outlined.LightMode),
    ThemeOption("dark", R.string.theme_dark, Icons.Outlined.DarkMode)
)

private val OnboardingToolbarPositions = listOf(
    ToolbarOption("top", R.string.address_bar_position_top, R.string.address_bar_position_top_desc),
    ToolbarOption("bottom", R.string.address_bar_position_bottom, R.string.address_bar_position_bottom_desc)
)

@Composable
internal fun AppearanceOnboardingCard(
    theme: String,
    addressBarPosition: String,
    isSmallHeight: Boolean,
    palette: OnboardingPalette,
    onSelectTheme: (String) -> Unit,
    onSelectAddressBarPosition: (String) -> Unit,
    onContinue: () -> Unit
) {
    val haptics = rememberSetupHaptics()

    OnboardingCardShell(
        palette = palette,
        isSmallHeight = isSmallHeight,
        bottomActions = {
            OnboardingPrimaryButton(
                text = stringResource(R.string.setup_welcome_continue),
                palette = palette,
                onClick = {
                    haptics.click()
                    onContinue()
                }
            )
        }
    ) {
        Spacer(Modifier.height(if (isSmallHeight) 4.dp else 12.dp))

        Text(
            text = stringResource(R.string.setup_card_appearance_title),
            style = MaterialTheme.typography.headlineSmall.copy(
                fontSize = if (isSmallHeight) 20.sp else 22.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.2).sp
            ),
            color = palette.title,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() }
        )

        Spacer(Modifier.height(8.dp))

        Text(
            text = stringResource(R.string.setup_card_appearance_body),
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 14.sp,
                lineHeight = 20.sp
            ),
            color = palette.body,
            textAlign = TextAlign.Center
        )

        Spacer(Modifier.height(if (isSmallHeight) 16.dp else 24.dp))

        // Theme section
        OnboardingSectionHeader(
            text = stringResource(R.string.setup_section_theme),
            palette = palette
        )
        Spacer(Modifier.height(10.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            OnboardingThemes.forEach { option ->
                ThemeChoiceTile(
                    label = stringResource(option.labelRes),
                    icon = option.icon,
                    selected = theme == option.key,
                    palette = palette,
                    onClick = {
                        if (theme != option.key) {
                            haptics.tick()
                            onSelectTheme(option.key)
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        Spacer(Modifier.height(if (isSmallHeight) 18.dp else 24.dp))

        // Address bar position section
        OnboardingSectionHeader(
            text = stringResource(R.string.setup_section_address_bar),
            palette = palette
        )
        Spacer(Modifier.height(10.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            OnboardingToolbarPositions.forEach { option ->
                ToolbarChoiceTile(
                    key = option.key,
                    label = stringResource(option.labelRes),
                    selected = addressBarPosition == option.key,
                    palette = palette,
                    isSmallHeight = isSmallHeight,
                    onClick = {
                        if (addressBarPosition != option.key) {
                            haptics.tick()
                            onSelectAddressBarPosition(option.key)
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        Crossfade(targetState = addressBarPosition, label = "toolbar_desc") { pos ->
            val desc = OnboardingToolbarPositions.firstOrNull { it.key == pos }?.descRes
            if (desc != null) {
                Text(
                    text = stringResource(desc),
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp
                    ),
                    color = palette.body.copy(alpha = 0.85f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp)
                )
            }
        }

        Spacer(Modifier.weight(1f, fill = true))
    }
}

@Composable
internal fun OnboardingSectionHeader(
    text: String,
    palette: OnboardingPalette,
    modifier: Modifier = Modifier
) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelSmall.copy(
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.9.sp
        ),
        color = palette.link,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 2.dp)
    )
}

@Composable
private fun ThemeChoiceTile(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    palette: OnboardingPalette,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val borderColor by animateColorAsState(
        if (selected) palette.link else palette.cardBorder,
        label = "theme_tile_border"
    )
    val bgColor by animateColorAsState(
        if (selected) palette.link.copy(alpha = if (palette.isLight) 0.12f else 0.18f) else palette.cardInner,
        label = "theme_tile_bg"
    )
    val iconTint by animateColorAsState(
        if (selected) palette.link else palette.body,
        label = "theme_tile_icon"
    )

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(bgColor)
            .border(if (selected) 2.dp else 1.dp, borderColor, RoundedCornerShape(16.dp))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 14.dp, horizontal = 6.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(
                    if (selected) palette.link.copy(alpha = 0.20f) else palette.card.copy(alpha = 0.65f)
                )
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(18.dp)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            ),
            color = if (selected) palette.title else palette.body,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ToolbarChoiceTile(
    key: String,
    label: String,
    selected: Boolean,
    palette: OnboardingPalette,
    isSmallHeight: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val borderColor by animateColorAsState(
        if (selected) palette.link else palette.cardBorder,
        label = "toolbar_tile_border"
    )
    val bgColor by animateColorAsState(
        if (selected) palette.link.copy(alpha = if (palette.isLight) 0.12f else 0.18f) else palette.cardInner,
        label = "toolbar_tile_bg"
    )

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(bgColor)
            .border(if (selected) 2.dp else 1.dp, borderColor, RoundedCornerShape(16.dp))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 8.dp)
    ) {
        MiniPhoneToolbarPreview(
            position = key,
            selected = selected,
            palette = palette,
            modifier = Modifier.size(width = 48.dp, height = if (isSmallHeight) 66.dp else 78.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            ),
            color = if (selected) palette.title else palette.body,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun MiniPhoneToolbarPreview(
    position: String,
    selected: Boolean,
    palette: OnboardingPalette,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val r = 9.dp.toPx()

        // Mini phone screen body
        drawRoundRect(
            color = if (palette.isLight) Color(0xFFFFFFFF) else Color(0xFF1F1D27),
            cornerRadius = CornerRadius(r, r)
        )
        drawRoundRect(
            color = if (selected) palette.link.copy(alpha = 0.85f) else palette.cardBorder,
            cornerRadius = CornerRadius(r, r),
            style = Stroke(width = 1.4.dp.toPx())
        )

        // Subtle mock webpage content lines in center
        val contentColor = palette.body.copy(alpha = 0.22f)
        val midY = h * 0.44f
        drawRoundRect(
            color = contentColor,
            topLeft = Offset(w * 0.20f, midY - 6.dp.toPx()),
            size = Size(w * 0.60f, 4.dp.toPx()),
            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
        )
        drawRoundRect(
            color = contentColor,
            topLeft = Offset(w * 0.20f, midY + 2.dp.toPx()),
            size = Size(w * 0.44f, 4.dp.toPx()),
            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
        )

        val barBrush = if (selected) {
            Brush.horizontalGradient(listOf(Color(0xFFFF8C24), palette.link))
        } else {
            Brush.horizontalGradient(listOf(palette.body.copy(alpha = 0.55f), palette.body.copy(alpha = 0.55f)))
        }
        val barH = 7.dp.toPx()
        val barX = w * 0.14f
        val barW = w * 0.72f
        val barR = CornerRadius(barH / 2f, barH / 2f)

        when (position) {
            "bottom" -> {
                drawRoundRect(brush = barBrush, topLeft = Offset(barX, h - barH - 7.dp.toPx()), size = Size(barW, barH), cornerRadius = barR)
            }
            else -> {
                drawRoundRect(brush = barBrush, topLeft = Offset(barX, 7.dp.toPx()), size = Size(barW, barH), cornerRadius = barR)
            }
        }
    }
}

@Preview(name = "Card 3 Appearance Dark", showBackground = true, widthDp = 360, heightDp = 640)
@Composable
private fun PreviewAppearanceDark() {
    ModaFoxComposeTheme(theme = "dark") {
        AppearanceOnboardingCard(
            theme = "dark",
            addressBarPosition = "bottom",
            isSmallHeight = false,
            palette = rememberOnboardingPalette(),
            onSelectTheme = {},
            onSelectAddressBarPosition = {},
            onContinue = {}
        )
    }
}
