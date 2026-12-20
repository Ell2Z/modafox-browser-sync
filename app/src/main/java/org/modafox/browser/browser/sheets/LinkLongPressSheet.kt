package org.modafox.browser.browser.sheets

import android.content.res.Configuration
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.ShortText
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tab
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Workspaces
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.preference.PreferenceManager
import org.modafox.browser.R
import org.modafox.browser.browser.MainActivity
import org.modafox.browser.ui.IncognitoIcon
import org.modafox.browser.ui.ModaFoxDialogStatusBarEffect
import org.modafox.browser.ui.ModaFoxSheetWindowInsets
import org.modafox.browser.ui.rememberModaFoxBottomSheetState
import org.modafox.browser.ui.rememberModaFoxFavicon
import org.modafox.browser.ui.rememberSheetFlingConnection
import org.modafox.browser.ui.theme.LocalModaFoxColors

data class LinkLongPressRequest(
    val url: String,
    val linkText: String,
    val imageUrl: String = "",
    val imageAlt: String = "",
    val referer: String = ""
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LinkLongPressSheet(request: LinkLongPressRequest, activity: MainActivity, onDismiss: () -> Unit) {
    val colors = LocalModaFoxColors.current
    val sheetState = rememberModaFoxBottomSheetState(skipPartiallyExpanded = true)
    val flingBoundaryConnection = rememberSheetFlingConnection(sheetState)
    val incognito = remember(request) { activity.isIncognitoActive() }
    val favicon = rememberModaFoxFavicon(request.url, isIncognito = incognito)
    val referer = remember(request) { request.referer.ifEmpty { activity.tabManager.activeTab?.url.orEmpty() } }
    val hideStatusBar = remember { PreferenceManager.getDefaultSharedPreferences(activity).getBoolean("hide_status_bar", false) }
    val hideSystemNavigation = remember { PreferenceManager.getDefaultSharedPreferences(activity).getBoolean("hide_system_navigation", false) }

    fun dismissAnd(action: () -> Unit) {
        onDismiss()
        action()
    }

    val hasLinkText = request.linkText.isNotEmpty() && request.linkText != request.url
    val hasImage = request.imageUrl.isNotEmpty()
    var showImageActions by remember(request) { mutableStateOf(false) }
    val groupsEnabled = remember(request) { activity.isTabGroupsEnabled() }
    val listState = rememberLazyListState()
    val configuration = LocalConfiguration.current

    val isPortrait = configuration.orientation == Configuration.ORIENTATION_PORTRAIT
    val maxSheetHeight = if (isPortrait) {
        (configuration.screenHeightDp.dp * 0.8f).coerceAtLeast(320.dp)
    } else {
        (configuration.screenHeightDp.dp - 96.dp).coerceAtLeast(320.dp)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        contentWindowInsets = { ModaFoxSheetWindowInsets },
        shape = LongPressSheetShape,
        containerColor = colors.background,
        dragHandle = { LongPressSheetDragHandle() }
    ) {
        ModaFoxDialogStatusBarEffect(hideStatusBar, hideSystemNavigation)
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxSheetHeight)
                .nestedScroll(flingBoundaryConnection),
            state = listState
        ) {
            item {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = LongPressContentMaxWidth)
                            .animateContentSize(tween(180))
                            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (hasImage && showImageActions) {
                            val imageTitle = resolveImageDisplayTitle(request.imageUrl, request.imageAlt)
                            Surface(
                                color = colors.cardBackground,
                                shape = LongPressGroupShape,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column {
                                    LongPressImageThumbnail(request.imageUrl, referer)
                                    Text(
                                        text = imageTitle,
                                        color = colors.secondaryText,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 10.dp)
                                    )
                                }
                            }
                        } else {
                            Surface(
                                color = colors.cardBackground,
                                shape = LongPressGroupShape,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    LongPressFaviconChip(favicon)
                                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                        if (hasLinkText) {
                                            Text(
                                                text = request.linkText,
                                                color = colors.onSurface,
                                                fontSize = 14.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Text(
                                            text = request.url,
                                            color = colors.secondaryText,
                                            fontSize = 12.sp,
                                            maxLines = if (hasLinkText) 1 else 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }

                        if (hasImage) {
                            LongPressModeSwitcher(
                                linkLabel = stringResource(R.string.long_press_section_link),
                                imageLabel = stringResource(R.string.long_press_section_image),
                                showImage = showImageActions,
                                onSelectImage = { showImageActions = it }
                            )
                        }

                        if (hasImage && showImageActions) {
                            LongPressQuickActionRow(
                                actions = listOf(
                                    LongPressQuickAction(
                                        icon = Icons.Filled.Download,
                                        label = stringResource(R.string.action_download),
                                        onClick = { dismissAnd { activity.onImageDownload(request.imageUrl, request.imageAlt) } }
                                    ),
                                    LongPressQuickAction(
                                        icon = Icons.Filled.ZoomIn,
                                        label = stringResource(R.string.media_capture_menu_preview),
                                        onClick = { dismissAnd { activity.onImagePreview(request.imageUrl) } }
                                    ),
                                    LongPressQuickAction(
                                        icon = Icons.Filled.ContentCopy,
                                        label = stringResource(R.string.action_copy),
                                        onClick = { dismissAnd { activity.onImageCopy(request.imageUrl) } }
                                    ),
                                    LongPressQuickAction(
                                        icon = Icons.Filled.Share,
                                        label = stringResource(R.string.qr_code_share),
                                        onClick = { dismissAnd { activity.onImageShare(request.imageUrl) } }
                                    )
                                )
                            )
                            LongPressSheetGroup {
                                LongPressActionRow(Icons.AutoMirrored.Filled.OpenInNew, stringResource(R.string.image_open_in_new_tab)) {
                                    dismissAnd { activity.onImageOpenInNewTab(request.imageUrl) }
                                }
                                if (incognito) {
                                    LongPressActionRow(Icons.Filled.Visibility, stringResource(R.string.image_open_in_normal_tab)) {
                                        dismissAnd { activity.onImageOpenInNormalTab(request.imageUrl) }
                                    }
                                } else {
                                    LongPressActionRow(IncognitoIcon, stringResource(R.string.image_open_incognito)) {
                                        dismissAnd { activity.onImageOpenIncognito(request.imageUrl) }
                                    }
                                }
                            }
                        } else {
                            LongPressSheetGroup {
                                LongPressActionRow(Icons.AutoMirrored.Filled.OpenInNew, stringResource(R.string.link_open_in_new_tab)) {
                                    dismissAnd { activity.onLinkOpenInNewTab(request.url) }
                                }
                                LongPressActionRow(Icons.Filled.Tab, stringResource(R.string.link_open_new_tab_background)) {
                                    dismissAnd { activity.onLinkOpenNewTabBackground(request.url) }
                                }
                                if (groupsEnabled) {
                                    LongPressActionRow(Icons.Filled.Workspaces, stringResource(R.string.link_open_in_new_tab_in_group)) {
                                        dismissAnd { activity.onLinkOpenInNewTabInGroup(request.url) }
                                    }
                                }
                                if (incognito) {
                                    LongPressActionRow(Icons.Filled.Visibility, stringResource(R.string.link_open_in_normal_tab)) {
                                        dismissAnd { activity.onLinkOpenInNormalTab(request.url) }
                                    }
                                } else {
                                    LongPressActionRow(IncognitoIcon, stringResource(R.string.link_open_incognito)) {
                                        dismissAnd { activity.onLinkOpenIncognito(request.url) }
                                    }
                                }
                            }

                            LongPressQuickActionRow(
                                actions = listOf(
                                    LongPressQuickAction(
                                        icon = Icons.Filled.ZoomIn,
                                        label = stringResource(R.string.media_capture_menu_preview),
                                        onClick = { dismissAnd { activity.onLinkPreviewPage(request.url) } }
                                    ),
                                    LongPressQuickAction(
                                        icon = Icons.Filled.ContentCopy,
                                        label = stringResource(R.string.action_copy),
                                        onClick = { dismissAnd { activity.onLinkCopyAddress(request.url) } }
                                    ),
                                    LongPressQuickAction(
                                        icon = Icons.Filled.Share,
                                        label = stringResource(R.string.qr_code_share),
                                        onClick = { dismissAnd { activity.onLinkShare(request.url) } }
                                    )
                                )
                            )

                            if (hasLinkText) {
                                LongPressSheetGroup {
                                    LongPressActionRow(Icons.AutoMirrored.Filled.ShortText, stringResource(R.string.link_copy_text)) {
                                        dismissAnd { activity.onLinkCopyText(request.url, request.linkText) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
