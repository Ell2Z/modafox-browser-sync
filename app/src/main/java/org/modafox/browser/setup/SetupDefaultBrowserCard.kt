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
internal fun DefaultBrowserOnboardingCard(
    isDefault: Boolean,
    isSmallHeight: Boolean,
    palette: OnboardingPalette,
    onSetDefault: () -> Unit,
    onSkip: () -> Unit,
    onContinue: () -> Unit
) {
    val haptics = rememberSetupHaptics()
    val illustrationWidth = if (isSmallHeight) 182.dp else 234.dp

    OnboardingCardShell(
        palette = palette,
        isSmallHeight = isSmallHeight,
        bottomActions = {
            if (isDefault) {
                OnboardingPrimaryButton(
                    text = stringResource(R.string.setup_welcome_continue),
                    icon = Icons.Outlined.Check,
                    palette = palette,
                    onClick = {
                        haptics.confirm()
                        onContinue()
                    }
                )
            } else {
                OnboardingPrimaryButton(
                    text = stringResource(R.string.setup_card_default_cta),
                    palette = palette,
                    onClick = {
                        haptics.click()
                        onSetDefault()
                    }
                )
                OnboardingSecondaryButton(
                    text = stringResource(R.string.setup_not_now),
                    palette = palette,
                    onClick = {
                        haptics.click()
                        onSkip()
                    }
                )
            }
        }
    ) {
        Spacer(Modifier.height(if (isSmallHeight) 10.dp else 26.dp))

        OnboardingCheckedIllustration(
            drawableRes = R.drawable.illustration_default_browser_fox,
            aspectRatio = 78f / 53f,
            width = illustrationWidth,
            checked = isDefault,
            palette = palette
        )

        Spacer(Modifier.height(if (isSmallHeight) 18.dp else 26.dp))

        Text(
            text = stringResource(
                if (isDefault) R.string.setup_card_default_title_done else R.string.setup_card_default_title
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
                if (isDefault) R.string.setup_card_default_body_done else R.string.setup_card_default_body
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

@Preview(name = "Card 2 Default Browser Dark", showBackground = true, widthDp = 360, heightDp = 640)
@Composable
private fun PreviewDefaultBrowserDark() {
    ModaFoxComposeTheme(theme = "dark") {
        val palette = rememberOnboardingPalette()
        DefaultBrowserOnboardingCard(
            isDefault = false,
            isSmallHeight = false,
            palette = palette,
            onSetDefault = {},
            onSkip = {},
            onContinue = {}
        )
    }
}

@Preview(name = "Card 2 Default Browser Done Dark", showBackground = true, widthDp = 360, heightDp = 640)
@Composable
private fun PreviewDefaultBrowserDoneDark() {
    ModaFoxComposeTheme(theme = "dark") {
        val palette = rememberOnboardingPalette()
        DefaultBrowserOnboardingCard(
            isDefault = true,
            isSmallHeight = false,
            palette = palette,
            onSetDefault = {},
            onSkip = {},
            onContinue = {}
        )
    }
}
