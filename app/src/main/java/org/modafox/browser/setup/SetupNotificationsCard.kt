package org.modafox.browser.setup

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.modafox.browser.R
import org.modafox.browser.ui.theme.ModaFoxComposeTheme

@Composable
internal fun NotificationsOnboardingCard(
    granted: Boolean,
    isSmallHeight: Boolean,
    palette: OnboardingPalette,
    onAllow: () -> Unit,
    onFinish: () -> Unit
) {
    val haptics = rememberSetupHaptics()
    val illustrationWidth = if (isSmallHeight) 184.dp else 236.dp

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
        Spacer(Modifier.height(if (isSmallHeight) 10.dp else 24.dp))

        OnboardingCheckedIllustration(
            drawableRes = R.drawable.illustration_notifications_fox,
            aspectRatio = 202f / 150f,
            width = illustrationWidth,
            checked = granted,
            palette = palette
        )

        Spacer(Modifier.height(if (isSmallHeight) 18.dp else 24.dp))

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
