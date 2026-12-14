package org.modafox.browser.setup

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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

@Composable
internal fun AddonsOnboardingCard(
    addonRequests: Set<String>,
    isLastPage: Boolean,
    isSmallHeight: Boolean,
    palette: OnboardingPalette,
    onInstallAddon: (SetupAddon) -> Unit,
    onContinue: () -> Unit,
    onSkip: () -> Unit
) {
    val haptics = rememberSetupHaptics()
    val hasRequested = addonRequests.isNotEmpty()

    OnboardingCardShell(
        palette = palette,
        isSmallHeight = isSmallHeight,
        bottomActions = {
            OnboardingPrimaryButton(
                text = stringResource(
                    when {
                        isLastPage -> R.string.setup_start_browsing
                        hasRequested -> R.string.setup_welcome_continue
                        else -> R.string.setup_card_addons_skip
                    }
                ),
                palette = palette,
                onClick = {
                    if (hasRequested || isLastPage) {
                        haptics.confirm()
                        onContinue()
                    } else {
                        haptics.click()
                        onSkip()
                    }
                }
            )
        }
    ) {
        Spacer(Modifier.height(if (isSmallHeight) 4.dp else 12.dp))

        Text(
            text = stringResource(R.string.setup_card_addons_title),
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
            text = stringResource(R.string.setup_card_addons_body),
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 14.sp,
                lineHeight = 20.sp
            ),
            color = palette.body,
            textAlign = TextAlign.Center
        )

        Spacer(Modifier.height(if (isSmallHeight) 16.dp else 22.dp))

        Column(
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            SetupAddons.forEachIndexed { idx, addon ->
                val installed = isAddonInstalled(addon)
                val installing = addon.id in addonRequests && !installed
                OnboardingAddonRow(
                    addon = addon,
                    installed = installed,
                    installing = installing,
                    shape = onboardingListItemShape(idx, SetupAddons.size),
                    palette = palette,
                    onAddClick = {
                        if (!installed && !installing) {
                            haptics.click()
                            onInstallAddon(addon)
                        }
                    }
                )
            }
        }

        Spacer(Modifier.weight(1f, fill = true))
    }
}

private enum class AddonChipState { IDLE, INSTALLING, INSTALLED }

@Composable
private fun OnboardingAddonRow(
    addon: SetupAddon,
    installed: Boolean,
    installing: Boolean,
    shape: RoundedCornerShape,
    palette: OnboardingPalette,
    onAddClick: () -> Unit
) {
    val chipState = when {
        installed -> AddonChipState.INSTALLED
        installing -> AddonChipState.INSTALLING
        else -> AddonChipState.IDLE
    }
    val bgColor by animateColorAsState(
        when (chipState) {
            AddonChipState.INSTALLED -> palette.success.copy(alpha = if (palette.isLight) 0.10f else 0.14f)
            AddonChipState.INSTALLING -> palette.link.copy(alpha = if (palette.isLight) 0.10f else 0.15f)
            AddonChipState.IDLE -> palette.cardInner
        },
        label = "addon_row_bg"
    )
    val iconBitmap = rememberAddonIcon(addon)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bgColor)
            .clickable(enabled = chipState == AddonChipState.IDLE, role = Role.Button, onClick = onAddClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(30.dp)
        ) {
            if (iconBitmap != null) {
                Image(
                    bitmap = iconBitmap,
                    contentDescription = null,
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(7.dp))
                )
            } else {
                Icon(
                    imageVector = addon.icon,
                    contentDescription = null,
                    tint = if (installed) palette.success else palette.link,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        Spacer(Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = stringResource(addon.nameRes),
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    color = palette.title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (addon.recommended && !installed) {
                    Text(
                        text = stringResource(R.string.setup_card_addons_recommended),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        color = palette.body,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(palette.card.copy(alpha = 0.72f))
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = stringResource(addon.descRes),
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                ),
                color = palette.body,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(Modifier.width(8.dp))

        AnimatedContent(
            targetState = chipState,
            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
            label = "addon_action_chip"
        ) { state ->
            when (state) {
                AddonChipState.INSTALLED -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(palette.success.copy(alpha = 0.16f))
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Check,
                            contentDescription = null,
                            tint = palette.success,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = stringResource(R.string.setup_card_addons_added),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = palette.success
                        )
                    }
                }
                AddonChipState.INSTALLING -> {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(palette.link.copy(alpha = 0.16f))
                    ) {
                        CircularProgressIndicator(
                            color = palette.link,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                AddonChipState.IDLE -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(palette.link.copy(alpha = if (palette.isLight) 0.12f else 0.18f))
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = null,
                            tint = palette.link,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = stringResource(R.string.setup_card_addons_add),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = palette.link
                        )
                    }
                }
            }
        }
    }
}

@Preview(name = "Card 5 Extensions Dark", showBackground = true, widthDp = 360, heightDp = 640)
@Composable
private fun PreviewAddonsCardDark() {
    ModaFoxComposeTheme(theme = "dark") {
        AddonsOnboardingCard(
            addonRequests = setOf("uBlock0@raymondhill.net"),
            isLastPage = false,
            isSmallHeight = false,
            palette = rememberOnboardingPalette(),
            onInstallAddon = {},
            onContinue = {},
            onSkip = {}
        )
    }
}
