package org.modafox.browser.setup

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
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
import org.modafox.browser.ui.CustomSearchEngineDialog
import org.modafox.browser.ui.rememberModaFoxFavicon
import org.modafox.browser.ui.theme.ModaFoxComposeTheme

private data class OnboardingSearchEngine(
    val key: String,
    val titleRes: Int,
    val descRes: Int,
    val homeUrl: String,
    val recommended: Boolean
)

private val OnboardingSearchEngines = listOf(
    OnboardingSearchEngine("brave", R.string.engine_brave, R.string.engine_brave_desc, "https://search.brave.com", true),
    OnboardingSearchEngine("google", R.string.engine_google, R.string.engine_google_desc, "https://www.google.com", false),
    OnboardingSearchEngine("duckduckgo", R.string.engine_duckduckgo, R.string.engine_duckduckgo_desc, "https://duckduckgo.com", false),
    OnboardingSearchEngine("ecosia", R.string.engine_ecosia, R.string.engine_ecosia_desc, "https://www.ecosia.org", false)
)

@Composable
internal fun SearchOnboardingCard(
    state: SetupUiState,
    isSmallHeight: Boolean,
    palette: OnboardingPalette,
    onContinue: () -> Unit
) {
    val haptics = rememberSetupHaptics()
    var customEditorOpen by remember { mutableStateOf(false) }
    val hasCustom = state.customEngineName.isNotBlank() && state.customEngineUrl.isNotBlank()

    if (customEditorOpen) {
        CustomSearchEngineDialog(
            initialName = state.customEngineName,
            initialUrl = state.customEngineUrl,
            hideStatusBar = state.hideStatusBar,
            hideSystemNavigation = state.hideSystemNavigation,
            onConfirm = { name, url ->
                state.customEngineName = name
                state.customEngineUrl = url
                state.engine = "custom"
                customEditorOpen = false
                haptics.confirm()
            },
            onDismiss = { customEditorOpen = false }
        )
    }

    val select: (String) -> Unit = { key ->
        if (state.engine != key) {
            haptics.tick()
            state.engine = key
        }
    }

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
            text = stringResource(R.string.setup_card_search_title),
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
            text = stringResource(R.string.setup_card_search_body),
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 14.sp,
                lineHeight = 20.sp
            ),
            color = palette.body,
            textAlign = TextAlign.Center
        )

        Spacer(Modifier.height(if (isSmallHeight) 16.dp else 22.dp))

        val totalRows = OnboardingSearchEngines.size + 1
        Column(
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            OnboardingSearchEngines.forEachIndexed { idx, engine ->
                SearchEngineOptionRow(
                    title = stringResource(engine.titleRes),
                    subtitle = stringResource(engine.descRes),
                    faviconUrl = engine.homeUrl,
                    selected = state.engine == engine.key,
                    recommended = engine.recommended,
                    shape = onboardingListItemShape(idx, totalRows),
                    palette = palette,
                    onClick = { select(engine.key) }
                )
            }

            SearchEngineOptionRow(
                title = if (hasCustom) state.customEngineName else stringResource(R.string.engine_custom),
                subtitle = if (hasCustom) state.customEngineUrl else stringResource(R.string.engine_custom_desc),
                faviconUrl = if (hasCustom) state.customEngineUrl else null,
                selected = state.engine == "custom",
                recommended = false,
                shape = onboardingListItemShape(totalRows - 1, totalRows),
                palette = palette,
                trailingEdit = if (hasCustom) {
                    {
                        IconButton(
                            onClick = { customEditorOpen = true },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Edit,
                                contentDescription = stringResource(R.string.setup_card_search_edit),
                                tint = palette.link,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                } else null,
                onClick = {
                    if (hasCustom) select("custom") else customEditorOpen = true
                }
            )
        }

        Spacer(Modifier.weight(1f, fill = true))
    }
}

@Composable
private fun SearchEngineOptionRow(
    title: String,
    subtitle: String,
    faviconUrl: String?,
    selected: Boolean,
    recommended: Boolean,
    shape: RoundedCornerShape,
    palette: OnboardingPalette,
    trailingEdit: (@Composable () -> Unit)? = null,
    onClick: () -> Unit
) {
    val bgColor by animateColorAsState(
        if (selected) palette.link.copy(alpha = if (palette.isLight) 0.12f else 0.16f) else palette.cardInner,
        label = "search_row_bg"
    )
    val favicon = faviconUrl?.let { rememberModaFoxFavicon(it) }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bgColor)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(28.dp)
        ) {
            if (favicon != null) {
                Image(
                    bitmap = favicon.asImageBitmap(),
                    contentDescription = null,
                    modifier = Modifier
                        .size(24.dp)
                        .clip(RoundedCornerShape(6.dp))
                )
            } else {
                Icon(
                    imageVector = if (faviconUrl == null) Icons.Outlined.Language else Icons.Outlined.Search,
                    contentDescription = null,
                    tint = if (selected) palette.link else palette.body,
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
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 14.5.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    color = palette.title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (recommended) {
                    Text(
                        text = stringResource(R.string.setup_card_search_recommended),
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
                text = subtitle,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                ),
                color = palette.body,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (trailingEdit != null) {
            trailingEdit()
            Spacer(Modifier.width(4.dp))
        }

        RadioButton(
            selected = selected,
            onClick = null,
            colors = RadioButtonDefaults.colors(
                selectedColor = palette.link,
                unselectedColor = palette.body.copy(alpha = 0.55f)
            ),
            modifier = Modifier.size(20.dp)
        )
    }
}

@Preview(name = "Card 4 Search Dark", showBackground = true, widthDp = 360, heightDp = 640)
@Composable
private fun PreviewSearchCardDark() {
    ModaFoxComposeTheme(theme = "dark") {
        val state = remember { SetupUiState(SetupStep.entries) }
        SearchOnboardingCard(
            state = state,
            isSmallHeight = false,
            palette = rememberOnboardingPalette(),
            onContinue = {}
        )
    }
}
