package org.modafox.browser.setup

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.modafox.browser.R
import org.modafox.browser.settings.appearance.LanguageSelectorDialog
import org.modafox.browser.ui.theme.ModaFoxComposeTheme

@Composable
internal fun WelcomeOnboardingCard(
    activity: SetupActivity,
    state: SetupUiState,
    isSmallHeight: Boolean,
    palette: OnboardingPalette,
    onContinue: () -> Unit
) {
    var showLanguageDialog by remember { mutableStateOf(false) }
    if (showLanguageDialog) {
        LanguageSelectorDialog(
            current = state.language,
            hideStatusBar = state.hideStatusBar,
            hideSystemNavigation = state.hideSystemNavigation,
            onSelect = {
                showLanguageDialog = false
                activity.selectLanguage(it)
            },
            onDismiss = { showLanguageDialog = false }
        )
    }

    WelcomeOnboardingCardContent(
        isSmallHeight = isSmallHeight,
        palette = palette,
        onTermsClick = { activity.openTerms() },
        onPrivacyClick = { activity.openPrivacyPolicy() },
        onLanguageClick = { showLanguageDialog = true },
        onContinue = onContinue
    )
}

@Composable
private fun WelcomeOnboardingCardContent(
    isSmallHeight: Boolean,
    palette: OnboardingPalette,
    onTermsClick: () -> Unit,
    onPrivacyClick: () -> Unit,
    onLanguageClick: () -> Unit,
    onContinue: () -> Unit
) {
    val haptics = rememberSetupHaptics()
    val foxHeight = if (isSmallHeight) 128.dp else 178.dp

    OnboardingCardShell(
        palette = palette,
        isSmallHeight = isSmallHeight,
        bottomActions = {
            OnboardingPrimaryButton(
                text = stringResource(R.string.setup_welcome_continue),
                palette = palette,
                onClick = {
                    haptics.confirm()
                    onContinue()
                }
            )
        }
    ) {
        Spacer(Modifier.height(if (isSmallHeight) 4.dp else 16.dp))

        ModaFoxWelcomeFox(
            height = foxHeight,
            onTap = { haptics.tick() }
        )

        Spacer(Modifier.height(if (isSmallHeight) 14.dp else 20.dp))

        Text(
            text = stringResource(R.string.setup_welcome_title),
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
            text = stringResource(R.string.setup_welcome_tagline),
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 14.sp,
                lineHeight = 20.sp
            ),
            color = palette.body,
            textAlign = TextAlign.Center
        )

        Spacer(
            Modifier
                .heightIn(min = if (isSmallHeight) 18.dp else 32.dp)
                .weight(1f, fill = true)
        )

        WelcomeLegalNoticeBlock(
            bodyColor = palette.body,
            linkColor = palette.link,
            onTermsClick = {
                haptics.click()
                onTermsClick()
            },
            onPrivacyClick = {
                haptics.click()
                onPrivacyClick()
            },
            onLanguageClick = {
                haptics.click()
                onLanguageClick()
            }
        )
    }
}

@Composable
private fun WelcomeLegalNoticeBlock(
    bodyColor: Color,
    linkColor: Color,
    onTermsClick: () -> Unit,
    onPrivacyClick: () -> Unit,
    onLanguageClick: () -> Unit
) {
    val tosLink = stringResource(R.string.setup_welcome_tos_link)
    val tosFull = stringResource(R.string.setup_welcome_tos_text, tosLink)

    val privacyLink = stringResource(R.string.setup_welcome_privacy_link)
    val privacyFull = stringResource(R.string.setup_welcome_privacy_text, privacyLink)

    val languageLink = stringResource(R.string.setup_welcome_language_link)
    val telemetryFull = stringResource(R.string.setup_welcome_telemetry_text, languageLink)

    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp)
    ) {
        WelcomeLinkParagraph(tosFull, tosLink, bodyColor, linkColor, onTermsClick)
        WelcomeLinkParagraph(privacyFull, privacyLink, bodyColor, linkColor, onPrivacyClick)
        WelcomeLinkParagraph(telemetryFull, languageLink, bodyColor, linkColor, onLanguageClick)
    }
}

@Composable
private fun WelcomeLinkParagraph(
    fullText: String,
    linkText: String,
    bodyColor: Color,
    linkColor: Color,
    onClick: () -> Unit
) {
    val annotated = remember(fullText, linkText, linkColor) {
        val start = fullText.indexOf(linkText)
        buildAnnotatedString {
            if (start >= 0) {
                append(fullText.substring(0, start))
                withLink(
                    LinkAnnotation.Clickable(
                        tag = linkText,
                        styles = TextLinkStyles(
                            style = SpanStyle(
                                color = linkColor,
                                textDecoration = TextDecoration.Underline,
                                fontWeight = FontWeight.Medium
                            )
                        ),
                        linkInteractionListener = { onClick() }
                    )
                ) {
                    append(linkText)
                }
                append(fullText.substring(start + linkText.length))
            } else {
                append(fullText)
            }
        }
    }

    Text(
        text = annotated,
        style = MaterialTheme.typography.bodySmall.copy(
            fontSize = 12.sp,
            lineHeight = 17.5.sp,
            color = bodyColor,
            textAlign = TextAlign.Start
        ),
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun ModaFoxWelcomeFox(
    height: Dp,
    onTap: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val bounce = remember { Animatable(1f) }

    Image(
        painter = painterResource(R.drawable.illustration_welcome_fox),
        contentDescription = null,
        modifier = modifier
            .height(height)
            .aspectRatio(257f / 297f)
            .clickable(
                role = Role.Button,
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                onTap()
                scope.launch {
                    bounce.animateTo(0.92f, tween(90))
                    bounce.animateTo(1.06f, spring(dampingRatio = 0.42f, stiffness = 420f))
                    bounce.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = 320f))
                }
            }
            .graphicsLayer {
                val b = bounce.value
                scaleX = b
                scaleY = b
            }
    )
}

@Preview(name = "Card 1 Welcome Dark", showBackground = true, widthDp = 360, heightDp = 640)
@Composable
private fun PreviewWelcomeCardDark() {
    ModaFoxComposeTheme(theme = "dark") {
        val palette = rememberOnboardingPalette()
        WelcomeOnboardingCardContent(
            isSmallHeight = false,
            palette = palette,
            onTermsClick = {},
            onPrivacyClick = {},
            onLanguageClick = {},
            onContinue = {}
        )
    }
}
