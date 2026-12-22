package org.modafox.browser.update

import android.util.TypedValue
import android.widget.TextView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import io.noties.markwon.Markwon
import org.modafox.browser.R
import org.modafox.browser.ui.ModaFoxDialog
import org.modafox.browser.ui.theme.LocalModaFoxColors
import java.io.File

@Composable
fun UpdateFlowHost(
    state: UpdateFlowState,
    onDismiss: () -> Unit,
    onSkip: (Long, String) -> Unit,
    onDownload: (version: String, url: String, versionCode: Long, expectedSha256: String?) -> Unit,
    onViewGithub: () -> Unit,
    onCancelCheck: () -> Unit,
    onHideDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onOpenInstallSettings: () -> Unit,
    onRetryInstall: (File) -> Unit
) {
    when (val step = state.step) {
        UpdateFlowStep.None -> Unit
        UpdateFlowStep.Checking -> CheckingDialog(
            hideStatusBar = state.hideStatusBar,
            hideSystemNavigation = state.hideSystemNavigation,
            onCancel = onCancelCheck
        )
        UpdateFlowStep.NoUpdate -> SimpleMessageDialog(
            title = stringResource(R.string.update_up_to_date_title),
            message = stringResource(R.string.update_up_to_date_message),
            hideStatusBar = state.hideStatusBar,
            hideSystemNavigation = state.hideSystemNavigation,
            onDismiss = onDismiss
        )
        UpdateFlowStep.CheckFailed -> SimpleMessageDialog(
            title = stringResource(R.string.update_check_failed_title),
            message = stringResource(R.string.update_check_failed_message),
            hideStatusBar = state.hideStatusBar,
            hideSystemNavigation = state.hideSystemNavigation,
            onDismiss = onDismiss
        )
        is UpdateFlowStep.Available -> UpdateAvailableDialog(
            step = step,
            hideStatusBar = state.hideStatusBar,
            hideSystemNavigation = state.hideSystemNavigation,
            onSkip = { onSkip(step.versionCode, step.version) },
            onLater = onDismiss,
            onAction = {
                if (!step.downloadUrl.isNullOrEmpty()) {
                    onDownload(step.version, step.downloadUrl, step.versionCode, step.expectedSha256)
                } else {
                    onViewGithub()
                }
            }
        )
        UpdateFlowStep.Downloading -> DownloadProgressDialog(
            progress = state.download,
            hideStatusBar = state.hideStatusBar,
            hideSystemNavigation = state.hideSystemNavigation,
            onHide = onHideDownload,
            onCancel = onCancelDownload
        )
        is UpdateFlowStep.DownloadFailed -> DownloadFailedDialog(
            step = step,
            hideStatusBar = state.hideStatusBar,
            hideSystemNavigation = state.hideSystemNavigation,
            onRetry = { onDownload(step.version, step.downloadUrl, step.versionCode, step.expectedSha256) },
            onViewGithub = onViewGithub,
            onDismiss = onDismiss
        )
        is UpdateFlowStep.InstallPermissionRequired -> InstallPermissionDialog(
            hideStatusBar = state.hideStatusBar,
            hideSystemNavigation = state.hideSystemNavigation,
            onOpenSettings = onOpenInstallSettings,
            onInstall = { onRetryInstall(step.apkFile) },
            onDismiss = onDismiss
        )
    }
}

@Composable
private fun CheckingDialog(hideStatusBar: Boolean, hideSystemNavigation: Boolean, onCancel: () -> Unit) {
    val colors = LocalModaFoxColors.current
    ModaFoxDialog(
        title = stringResource(R.string.update_checking_title),
        hideStatusBar = hideStatusBar,
        hideSystemNavigation = hideSystemNavigation,
        onDismiss = onCancel,
        footer = {
            Row(Modifier.fillMaxWidth().padding(end = 12.dp, bottom = 8.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onCancel) {
                    Text(stringResource(R.string.action_cancel), color = colors.primary, fontWeight = FontWeight.Medium)
                }
            }
        }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircularProgressIndicator(
                color = colors.primary,
                strokeWidth = 2.5.dp,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(14.dp))
            Text(
                stringResource(R.string.update_checking_message),
                color = colors.onSurface,
                fontSize = 14.sp
            )
        }
    }
}

@Composable
private fun SimpleMessageDialog(title: String, message: String, hideStatusBar: Boolean, hideSystemNavigation: Boolean, onDismiss: () -> Unit) {
    val colors = LocalModaFoxColors.current
    ModaFoxDialog(
        title = title,
        hideStatusBar = hideStatusBar,
        hideSystemNavigation = hideSystemNavigation,
        onDismiss = onDismiss,
        footer = {
            Row(Modifier.fillMaxWidth().padding(end = 12.dp, bottom = 8.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.action_ok), color = colors.primary, fontWeight = FontWeight.Medium)
                }
            }
        }
    ) {
        Text(
            message,
            color = colors.onSurface,
            fontSize = 14.sp,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UpdateAvailableDialog(
    step: UpdateFlowStep.Available,
    hideStatusBar: Boolean,
    hideSystemNavigation: Boolean,
    onSkip: () -> Unit,
    onLater: () -> Unit,
    onAction: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    val context = LocalContext.current
    val markwon = remember(context) { Markwon.create(context) }
    val onSurfaceArgb = colors.onSurface.toArgb()
    val linkArgb = colors.primary.toArgb()
    val hasDirectDownload = !step.downloadUrl.isNullOrEmpty()

    ModaFoxDialog(
        title = stringResource(R.string.update_dialog_title, step.version, ""),
        hideStatusBar = hideStatusBar,
        hideSystemNavigation = hideSystemNavigation,
        onDismiss = onLater,
        cancelable = false,
        footer = {
            Row(
                Modifier.fillMaxWidth().padding(start = 10.dp, end = 16.dp, bottom = 12.dp, top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onSkip) {
                    Text(stringResource(R.string.update_dialog_skip), color = colors.secondaryText, fontWeight = FontWeight.Medium)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = onLater) {
                        Text(stringResource(R.string.action_later), color = colors.secondaryText, fontWeight = FontWeight.Medium)
                    }
                    Button(
                        onClick = onAction,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.primary,
                            contentColor = colors.onPrimary
                        ),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = if (hasDirectDownload) Icons.Filled.Download else Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (hasDirectDownload) {
                                stringResource(R.string.update_dialog_download)
                            } else {
                                stringResource(R.string.update_dialog_view_github)
                            },
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(bottom = 12.dp)
            ) {
                if (step.currentVersion.isNotEmpty()) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.primary.copy(alpha = 0.14f))
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.update_version_transition, step.currentVersion, step.version),
                            color = colors.primary,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                if (!step.expectedSha256.isNullOrEmpty()) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.surfaceVariant)
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            Icons.Filled.VerifiedUser,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = stringResource(R.string.update_sha256_verified),
                            color = colors.secondaryText,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            if (step.changelog.isNotEmpty()) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.surfaceVariant.copy(alpha = 0.5f))
                        .padding(12.dp)
                ) {
                    AndroidView(
                        modifier = Modifier.fillMaxWidth(),
                        factory = { ctx ->
                            TextView(ctx).apply {
                                setTextColor(onSurfaceArgb)
                                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                                setLineSpacing(0f, 1.32f)
                            }
                        },
                        update = { tv ->
                            tv.setTextColor(onSurfaceArgb)
                            tv.setLinkTextColor(linkArgb)
                            markwon.setMarkdown(tv, step.changelog)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun DownloadProgressDialog(
    progress: DownloadProgressState,
    hideStatusBar: Boolean,
    hideSystemNavigation: Boolean,
    onHide: () -> Unit,
    onCancel: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    ModaFoxDialog(
        title = stringResource(R.string.update_download_dialog_title),
        hideStatusBar = hideStatusBar,
        hideSystemNavigation = hideSystemNavigation,
        onDismiss = onHide,
        cancelable = true,
        footer = {
            Row(
                Modifier.fillMaxWidth().padding(start = 10.dp, end = 16.dp, bottom = 12.dp, top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onCancel) {
                    Text(stringResource(R.string.action_cancel), color = colors.secondaryText, fontWeight = FontWeight.Medium)
                }
                Button(
                    onClick = onHide,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.surfaceVariant,
                        contentColor = colors.onSurface
                    ),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Text(
                        stringResource(R.string.update_download_background),
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    if (progress.isVerifying) {
                        Icon(
                            Icons.Filled.VerifiedUser,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Text(
                        text = progress.statusText,
                        color = colors.onSurface,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
                if (!progress.isIndeterminate && !progress.isVerifying) {
                    Text(
                        text = "${progress.percentage}%",
                        color = colors.primary,
                        fontSize = 14.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            if (progress.isIndeterminate || progress.isVerifying) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                    color = colors.primary,
                    trackColor = colors.surfaceVariant,
                    strokeCap = StrokeCap.Round
                )
            } else {
                LinearProgressIndicator(
                    progress = { progress.progressFraction },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                    color = colors.primary,
                    trackColor = colors.surfaceVariant,
                    strokeCap = StrokeCap.Round
                )
            }

            if (progress.sizeText.isNotEmpty() || progress.speedText.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        text = progress.sizeText,
                        color = colors.secondaryText,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace
                    )
                    Text(
                        text = progress.speedText,
                        color = colors.secondaryText,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }

            if (progress.hasChecksum && !progress.isVerifying) {
                Spacer(Modifier.height(10.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        Icons.Filled.VerifiedUser,
                        contentDescription = null,
                        tint = colors.secondaryText,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = stringResource(R.string.update_sha256_verified),
                        color = colors.secondaryText,
                        fontSize = 11.5.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun DownloadFailedDialog(
    step: UpdateFlowStep.DownloadFailed,
    hideStatusBar: Boolean,
    hideSystemNavigation: Boolean,
    onRetry: () -> Unit,
    onViewGithub: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    ModaFoxDialog(
        title = stringResource(R.string.update_download_failed_title),
        hideStatusBar = hideStatusBar,
        hideSystemNavigation = hideSystemNavigation,
        onDismiss = onDismiss,
        footer = {
            Row(
                Modifier.fillMaxWidth().padding(start = 10.dp, end = 16.dp, bottom = 12.dp, top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onViewGithub) {
                    Text(stringResource(R.string.update_dialog_view_github), color = colors.secondaryText, fontWeight = FontWeight.Medium)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.action_cancel), color = colors.secondaryText, fontWeight = FontWeight.Medium)
                    }
                    Button(
                        onClick = onRetry,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.primary,
                            contentColor = colors.onPrimary
                        ),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Text(stringResource(R.string.downloads_action_retry), fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    ) {
        Text(
            stringResource(
                if (step.checksumMismatch) R.string.update_checksum_failed_message
                else R.string.update_download_failed_message
            ),
            color = colors.onSurface,
            fontSize = 14.sp,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        )
    }
}

@Composable
private fun InstallPermissionDialog(
    hideStatusBar: Boolean,
    hideSystemNavigation: Boolean,
    onOpenSettings: () -> Unit,
    onInstall: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    ModaFoxDialog(
        title = stringResource(R.string.update_install_permission_title),
        hideStatusBar = hideStatusBar,
        hideSystemNavigation = hideSystemNavigation,
        onDismiss = onDismiss,
        footer = {
            Row(
                Modifier.fillMaxWidth().padding(start = 10.dp, end = 16.dp, bottom = 12.dp, top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.action_cancel), color = colors.secondaryText, fontWeight = FontWeight.Medium)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = onOpenSettings) {
                        Text(stringResource(R.string.update_open_settings), color = colors.primary, fontWeight = FontWeight.Medium)
                    }
                    Button(
                        onClick = onInstall,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.primary,
                            contentColor = colors.onPrimary
                        ),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Text(stringResource(R.string.update_install_now), fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    ) {
        Text(
            stringResource(R.string.update_install_permission_message),
            color = colors.onSurface,
            fontSize = 14.sp,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        )
    }
}
