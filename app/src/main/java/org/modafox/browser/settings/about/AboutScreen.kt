package org.modafox.browser.settings.about

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Policy
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Update
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.modafox.browser.BrandConfig
import org.modafox.browser.R
import org.modafox.browser.settings.common.RowDivider
import org.modafox.browser.settings.common.SettingsRow
import org.modafox.browser.settings.common.SettingsScreenScaffold
import org.modafox.browser.settings.common.SettingsSection
import org.modafox.browser.settings.common.SettingsSectionLabel
import org.modafox.browser.settings.common.settingsSearchHighlight
import org.modafox.browser.ui.theme.LocalModaFoxColors

data class AboutBuildInfo(
    val versionName: String,
    val versionCode: Long,
    val geckoVersion: String,
    val arch: String
)

@Composable
fun AboutScreen(
    buildInfo: AboutBuildInfo,
    showUpdatesAction: Boolean,
    onCopyDiagnostics: () -> Unit,
    onUpdatesClick: () -> Unit,
    onChangelogClick: () -> Unit,
    onLinkClick: (String) -> Unit,
    onLicenseClick: () -> Unit,
    onPrivacyPolicyClick: () -> Unit,
    onTermsClick: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(2000)
            copied = false
        }
    }

    SettingsScreenScaffold {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp, bottom = 24.dp)
                .settingsSearchHighlight(stringResource(R.string.about_section_version), colors.primary),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(76.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(colorResource(R.color.ic_launcher_bg))
                    .border(1.dp, colors.divider, RoundedCornerShape(20.dp)),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_foreground),
                    contentDescription = stringResource(R.string.app_name),
                    modifier = Modifier
                        .size(76.dp)
                        .graphicsLayer(scaleX = 1.35f, scaleY = 1.35f)
                )
            }
            Spacer(Modifier.height(14.dp))
            val displayAppName = if (org.modafox.browser.BuildConfig.UPDATE_CHANNEL == "beta") {
                "${stringResource(R.string.app_name)} Dev"
            } else {
                stringResource(R.string.app_name)
            }
            Text(
                text = displayAppName,
                color = colors.onSurface,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = stringResource(R.string.about_acronym),
                color = colors.secondaryText,
                fontSize = 13.5.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 4.dp)
            )
            Spacer(Modifier.height(14.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(colors.cardBackground)
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Text(
                    text = "v${buildInfo.versionName} \u00b7 GeckoView ${buildInfo.geckoVersion} \u00b7 ${buildInfo.arch}",
                    color = colors.secondaryText,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center
                )
            }
            Spacer(Modifier.height(18.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = if (showUpdatesAction) onUpdatesClick else onChangelogClick,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primary,
                        contentColor = colors.onPrimary
                    ),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = if (showUpdatesAction) Icons.Filled.Update else Icons.Filled.History,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(
                            if (showUpdatesAction) R.string.pref_updates_title else R.string.view_changelog_title
                        ),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                FilledTonalButton(
                    onClick = {
                        onCopyDiagnostics()
                        copied = true
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = if (copied) colors.primary.copy(alpha = 0.18f) else colors.cardBackground,
                        contentColor = if (copied) colors.primary else colors.onSurface
                    ),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = if (copied) Icons.Filled.Check else Icons.Filled.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = stringResource(if (copied) R.string.about_copied else R.string.about_copy_info),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        SettingsSectionLabel(stringResource(R.string.about_section_project))
        SettingsSection(colors.cardBackground) {
            SettingsRow(
                icon = Icons.Filled.Code,
                title = stringResource(R.string.about_section_repository),
                summary = stringResource(R.string.about_github_url),
                colors = colors,
                onClick = { onLinkClick(BrandConfig.GITHUB_URL) },
                showChevron = true
            )
            RowDivider(colors.divider)
            SettingsRow(
                icon = Icons.Filled.BugReport,
                title = stringResource(R.string.about_report_issue_title),
                summary = stringResource(R.string.about_report_issue_summary),
                colors = colors,
                onClick = { onLinkClick(BrandConfig.GITHUB_ISSUES_URL) },
                showChevron = true
            )
            RowDivider(colors.divider)
            SettingsRow(
                icon = Icons.Filled.Star,
                title = stringResource(R.string.about_star_github_title),
                summary = stringResource(R.string.about_star_github_summary),
                colors = colors,
                onClick = { onLinkClick(BrandConfig.GITHUB_URL) },
                showChevron = true
            )
        }

        SettingsSectionLabel(stringResource(R.string.about_section_legal))
        SettingsSection(colors.cardBackground) {
            SettingsRow(
                icon = Icons.Filled.Gavel,
                title = stringResource(R.string.about_section_license),
                summary = stringResource(R.string.about_license_summary),
                colors = colors,
                onClick = onLicenseClick,
                showChevron = true
            )
            RowDivider(colors.divider)
            SettingsRow(
                icon = Icons.Filled.Policy,
                title = stringResource(R.string.document_viewer_privacy_policy_title),
                summary = "",
                colors = colors,
                onClick = onPrivacyPolicyClick,
                showChevron = true
            )
            RowDivider(colors.divider)
            SettingsRow(
                icon = Icons.Filled.Description,
                title = stringResource(R.string.document_viewer_terms_title),
                summary = "",
                colors = colors,
                onClick = onTermsClick,
                showChevron = true
            )
        }
    }
}
