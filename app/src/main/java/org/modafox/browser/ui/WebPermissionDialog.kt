package org.modafox.browser.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Cookie
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.modafox.browser.R
import org.modafox.browser.settings.common.dialogSectionBackground
import org.modafox.browser.ui.theme.LocalModaFoxColors

enum class WebPermissionKind {
    CAMERA,
    MICROPHONE,
    CAMERA_AND_MICROPHONE,
    LOCATION,
    NOTIFICATIONS,
    CLIPBOARD,
    LOCAL_NETWORK,
    LOCAL_DEVICE,
    STORAGE_ACCESS
}

data class WebPermissionDialogRequest(
    val kind: WebPermissionKind,
    val title: String,
    val host: String,
    val message: String,
    val isIncognito: Boolean = false,
    val isSecure: Boolean = true,
    val canRemember: Boolean = true,
    val tabId: String? = null,
    val onAllow: (remember: Boolean) -> Unit,
    val onDeny: (remember: Boolean) -> Unit
)

private fun iconForPermission(kind: WebPermissionKind): ImageVector = when (kind) {
    WebPermissionKind.CAMERA, WebPermissionKind.CAMERA_AND_MICROPHONE -> Icons.Default.Videocam
    WebPermissionKind.MICROPHONE -> Icons.Default.Mic
    WebPermissionKind.LOCATION -> Icons.Default.LocationOn
    WebPermissionKind.NOTIFICATIONS -> Icons.Default.Notifications
    WebPermissionKind.CLIPBOARD -> Icons.Default.ContentPaste
    WebPermissionKind.LOCAL_NETWORK -> Icons.Default.Router
    WebPermissionKind.LOCAL_DEVICE -> Icons.Default.Devices
    WebPermissionKind.STORAGE_ACCESS -> Icons.Default.Cookie
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WebPermissionDialog(
    request: WebPermissionDialogRequest,
    hideStatusBar: Boolean,
    hideSystemNavigation: Boolean,
    onResolve: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    val sheetState = rememberModaFoxBottomSheetState(skipPartiallyExpanded = true)
    var resolved by remember(request) { mutableStateOf(false) }

    fun finishAllow(rememberDecision: Boolean) {
        if (resolved) return
        resolved = true
        onResolve()
        request.onAllow(rememberDecision)
    }

    fun finishDeny(rememberDecision: Boolean) {
        if (resolved) return
        resolved = true
        onResolve()
        request.onDeny(rememberDecision)
    }

    val showPersistentOptions = request.canRemember && !request.isIncognito

    ModalBottomSheet(
        onDismissRequest = { finishDeny(false) },
        sheetState = sheetState,
        containerColor = colors.popupBackground,
        contentWindowInsets = { ModaFoxSheetWindowInsets },
        dragHandle = { BottomSheetDefaults.DragHandle(color = colors.secondaryText.copy(alpha = 0.4f)) }
    ) {
        ModaFoxDialogStatusBarEffect(hideStatusBar, hideSystemNavigation)

        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp)
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(start = 20.dp, end = 20.dp, bottom = 20.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(colors.primary.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = iconForPermission(request.kind),
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = request.title,
                            color = colors.onSurface,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = if (request.isSecure) Icons.Default.Lock else Icons.Default.LockOpen,
                                contentDescription = null,
                                tint = if (request.isSecure) colors.secondaryText else colors.colorError,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = request.host,
                                color = colors.secondaryText,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (request.isIncognito) {
                                Text(
                                    text = stringResource(R.string.incognito),
                                    color = colors.primary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(colors.primary.copy(alpha = 0.14f))
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = colors.dialogSectionBackground,
                    border = BorderStroke(1.dp, colors.divider.copy(alpha = 0.7f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = request.message,
                            color = colors.onSurface,
                            fontSize = 14.sp,
                            lineHeight = 20.sp
                        )
                        Text(
                            text = stringResource(
                                when {
                                    request.isIncognito -> R.string.perm_sheet_incognito_hint
                                    request.canRemember -> R.string.perm_sheet_manage_hint
                                    else -> R.string.perm_sheet_session_hint
                                }
                            ),
                            color = colors.secondaryText,
                            fontSize = 12.sp,
                            lineHeight = 16.sp
                        )
                    }
                }

                Spacer(Modifier.height(18.dp))

                Button(
                    onClick = { finishAllow(false) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primary,
                        contentColor = colors.onPrimary
                    )
                ) {
                    Text(
                        text = stringResource(
                            if (showPersistentOptions) R.string.perm_action_allow_once
                            else R.string.action_allow
                        ),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                if (showPersistentOptions) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { finishAllow(true) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, colors.divider)
                    ) {
                        Text(
                            text = stringResource(R.string.perm_action_always_allow),
                            color = colors.onSurface,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TextButton(
                            onClick = { finishDeny(false) },
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.action_deny),
                                color = colors.secondaryText,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        TextButton(
                            onClick = { finishDeny(true) },
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.perm_action_block),
                                color = colors.colorError,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                } else {
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { finishDeny(false) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, colors.divider)
                    ) {
                        Text(
                            text = stringResource(R.string.action_deny),
                            color = colors.onSurface,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}
