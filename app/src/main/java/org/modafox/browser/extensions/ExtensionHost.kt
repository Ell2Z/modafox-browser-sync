package org.modafox.browser.extensions

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.preference.PreferenceManager
import org.modafox.browser.R
import org.modafox.browser.browser.dialogs.ColorPickerDialog
import org.modafox.browser.browser.dialogs.DateTimePickerDialog
import org.modafox.browser.browser.dialogs.HttpAuthDialog
import org.modafox.browser.browser.dialogs.JsDialog
import org.modafox.browser.browser.dialogs.SelectPickerDialog
import org.modafox.browser.ui.ModaFoxDialog
import org.modafox.browser.ui.ModaFoxDialogActionFooter
import org.modafox.browser.ui.ModaFoxSwitch
import org.modafox.browser.ui.theme.LocalModaFoxColors
import org.mozilla.geckoview.BasicSelectionActionDelegate
import org.mozilla.geckoview.GeckoView
import org.modafox.browser.util.runQuietly

@Composable
fun ExtensionHost(bottomOffset: Dp? = null) {
    val token = remember { Any() }
    DisposableEffect(token) {
        ModaFoxExtensions.registerHost(token)
        onDispose { ModaFoxExtensions.unregisterHost(token) }
    }
    if (ModaFoxExtensions.activeHost !== token) return

    val context = LocalContext.current
    val prefs = remember { PreferenceManager.getDefaultSharedPreferences(context) }
    val hideStatusBar = prefs.getBoolean("hide_status_bar", false)
    val hideSystemNavigation = prefs.getBoolean("hide_system_navigation", false)

    ModaFoxExtensions.prompt?.let { prompt ->
        ExtensionPromptDialog(prompt, hideStatusBar, hideSystemNavigation)
    }
    ModaFoxExtensions.unsignedRequest?.let { request ->
        UnsignedInstallDialog(request, hideStatusBar, hideSystemNavigation)
    }
    if (ModaFoxExtensions.processDisabledPrompt) {
        ExtensionProcessDisabledDialog(hideStatusBar, hideSystemNavigation)
    }
    ModaFoxExtensions.popup?.let { popup ->
        ExtensionPopupDialog(popup)
    }
    ModaFoxExtensions.popupDialog?.let { request ->
        JsDialog(request, hideStatusBar, hideSystemNavigation) { ModaFoxExtensions.dismissPopupDialog(request) }
    }
    ModaFoxExtensions.popupSelect?.let { request ->
        SelectPickerDialog(request, hideStatusBar, hideSystemNavigation) {
            request.onCancel?.invoke()
            ModaFoxExtensions.dismissPopupSelect(request)
        }
    }
    ModaFoxExtensions.popupColor?.let { request ->
        ColorPickerDialog(request, hideStatusBar, hideSystemNavigation) {
            ModaFoxExtensions.dismissPopupColor(request)
        }
    }
    ModaFoxExtensions.popupDateTime?.let { request ->
        DateTimePickerDialog(request, hideStatusBar, hideSystemNavigation) {
            ModaFoxExtensions.dismissPopupDateTime(request)
        }
    }
    ModaFoxExtensions.popupAuth?.let { request ->
        HttpAuthDialog(request, hideStatusBar, hideSystemNavigation) {
            ModaFoxExtensions.dismissPopupAuth(request)
        }
    }
    ModaFoxExtensions.popupPermission?.let { request ->
        ExtensionPopupPermissionDialog(request, hideStatusBar, hideSystemNavigation)
    }
    ExtensionInstallingIndicator(
        visible = ModaFoxExtensions.isInstallingIndicatorVisible,
        name = ModaFoxExtensions.installingName,
        bottomOffset = bottomOffset
    )
    ExtensionFilePicker()
    ExtensionAndroidPermissionRequester()
}

@Composable
private fun ExtensionInstallingIndicator(visible: Boolean, name: String?, bottomOffset: Dp?) {
    val colors = LocalModaFoxColors.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (bottomOffset != null) {
                    Modifier.padding(start = 16.dp, end = 16.dp, bottom = bottomOffset)
                } else {
                    Modifier
                        .navigationBarsPadding()
                        .padding(start = 16.dp, end = 16.dp, bottom = 20.dp)
                }
            ),
        contentAlignment = Alignment.BottomCenter
    ) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 }
        ) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = colors.popupBackground,
                shadowElevation = 6.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = colors.primary
                    )
                    Text(
                        text = if (name != null) {
                            stringResource(R.string.ext_progress_installing_named, name)
                        } else {
                            stringResource(R.string.ext_progress_preparing)
                        },
                        color = colors.onSurface,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun ExtensionFilePicker() {
    val single = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        ModaFoxExtensions.finishFilePick(listOfNotNull(uri))
    }
    val multiple = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        ModaFoxExtensions.finishFilePick(uris)
    }
    val request = ModaFoxExtensions.popupFileRequest
    LaunchedEffect(request) {
        if (request == null || request.launched) return@LaunchedEffect
        request.launched = true
        val launched = runCatching {
            if (request.multiple) multiple.launch(request.mimeTypes) else single.launch(request.mimeTypes)
        }.isSuccess
        if (!launched) ModaFoxExtensions.finishFilePick(emptyList())
    }
}

@Composable
private fun ExtensionAndroidPermissionRequester() {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        val granted = results.isNotEmpty() && results.values.all { it }
        ModaFoxExtensions.finishAndroidPermission(granted)
    }
    val request = ModaFoxExtensions.popupAndroidPermission
    LaunchedEffect(request) {
        if (request == null || request.launched) return@LaunchedEffect
        request.launched = true
        val launched = runCatching { launcher.launch(request.permissions) }.isSuccess
        if (!launched) ModaFoxExtensions.finishAndroidPermission(false)
    }
}

@Composable
private fun ExtensionPopupPermissionDialog(
    request: ExtensionPopupPermissionRequest,
    hideStatusBar: Boolean,
    hideSystemNavigation: Boolean
) {
    val colors = LocalModaFoxColors.current
    val deny = { ModaFoxExtensions.answerPopupPermission(request, false) }
    ModaFoxDialog(
        title = request.extensionName,
        hideStatusBar = hideStatusBar,
        hideSystemNavigation = hideSystemNavigation,
        onDismiss = deny,
        cancelable = true,
        footer = {
            ModaFoxDialogActionFooter(
                onCancel = deny,
                positiveLabel = stringResource(R.string.ext_prompt_allow),
                onPositive = { ModaFoxExtensions.answerPopupPermission(request, true) },
                cancelLabel = stringResource(R.string.ext_prompt_deny)
            )
        }
    ) {
        Text(
            text = stringResource(request.messageRes),
            color = colors.onSurface,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun ExtensionPromptDialog(prompt: ExtensionPrompt, hideStatusBar: Boolean, hideSystemNavigation: Boolean) {
    val colors = LocalModaFoxColors.current
    var allowPrivate by remember(prompt) { mutableStateOf(false) }
    var icon by remember(prompt) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(prompt) {
        runQuietly {
            prompt.extension.metaData.icon.getBitmap(144).accept(
                { bitmap -> if (bitmap != null) icon = bitmap.asImageBitmap() },
                { }
            )
        }
    }
    val permissions = ExtensionPermissions.visible(prompt.permissions)
    val access = ExtensionPermissions.hostAccess(prompt.origins)
    val hasHosts = access.allSites || access.domains.isNotEmpty()
    val hasAny = permissions.isNotEmpty() || hasHosts || prompt.dataCollection.isNotEmpty()
    val risk = ExtensionPermissions.risk(prompt.permissions, prompt.origins)
    val deny = { ModaFoxExtensions.answer(prompt, false) }

    val titleRes = when (prompt) {
        is ExtensionPrompt.Install -> R.string.ext_prompt_install_title
        is ExtensionPrompt.Update -> R.string.ext_prompt_update_title
        is ExtensionPrompt.Optional -> R.string.ext_prompt_optional_title
    }
    val messageRes = when (prompt) {
        is ExtensionPrompt.Install -> R.string.ext_prompt_install_message
        is ExtensionPrompt.Update -> R.string.ext_prompt_update_message
        is ExtensionPrompt.Optional -> R.string.ext_prompt_optional_message
    }
    val positiveRes = when (prompt) {
        is ExtensionPrompt.Install -> R.string.ext_prompt_add
        is ExtensionPrompt.Update -> R.string.ext_prompt_update_action
        is ExtensionPrompt.Optional -> R.string.ext_prompt_allow
    }

    ModaFoxDialog(
        title = stringResource(titleRes, prompt.name),
        hideStatusBar = hideStatusBar,
        hideSystemNavigation = hideSystemNavigation,
        onDismiss = deny,
        cancelable = true,
        footer = {
            ModaFoxDialogActionFooter(
                onCancel = deny,
                positiveLabel = stringResource(positiveRes),
                onPositive = {
                    if (prompt is ExtensionPrompt.Install) {
                        ModaFoxExtensions.answerInstall(prompt, true, allowPrivate && prompt.supportsPrivateBrowsing)
                    } else {
                        ModaFoxExtensions.answer(prompt, true)
                    }
                },
                cancelLabel = if (prompt is ExtensionPrompt.Optional) stringResource(R.string.ext_prompt_deny) else stringResource(R.string.action_cancel)
            )
        }
    ) {
        Column(Modifier.padding(horizontal = 8.dp)) {
            Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                ExtensionIconTile(icon, prompt.extension.id, prompt.name, 56.dp)
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text(riskLabel(risk), color = riskColor(risk), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    RiskMeter(risk, Modifier.padding(top = 8.dp))
                }
            }
            Text(
                stringResource(messageRes),
                color = colors.secondaryText,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)
            )
            if (hasAny) {
                if (prompt is ExtensionPrompt.Install) {
                    Text(
                        stringResource(R.string.ext_prompt_can),
                        color = colors.onSurface,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(start = 8.dp, top = 4.dp)
                    )
                }
                permissions.forEach { permission ->
                    val spec = ExtensionPermissions.spec(permission)
                    PermissionLine(spec.icon, permissionText(permission), spec.risk)
                }
                HostAccessLine(prompt.origins)
                DataCollectionLines(prompt.dataCollection)
            } else {
                Text(
                    stringResource(R.string.ext_prompt_no_perms),
                    color = colors.onSurface,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)
                )
            }
            if (prompt is ExtensionPrompt.Install && prompt.supportsPrivateBrowsing) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { allowPrivate = !allowPrivate }
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        stringResource(R.string.ext_prompt_private),
                        color = colors.onSurface,
                        fontSize = 14.sp,
                        modifier = Modifier.weight(1f).padding(end = 12.dp)
                    )
                    ModaFoxSwitch(checked = allowPrivate)
                }
            }
        }
    }
}

@Composable
private fun UnsignedInstallDialog(request: UnsignedInstallRequest, hideStatusBar: Boolean, hideSystemNavigation: Boolean) {
    val colors = LocalModaFoxColors.current
    val deny = { ModaFoxExtensions.answerUnsigned(request, false) }
    ModaFoxDialog(
        title = stringResource(R.string.ext_unsigned_title),
        hideStatusBar = hideStatusBar,
        hideSystemNavigation = hideSystemNavigation,
        onDismiss = deny,
        cancelable = true,
        footer = {
            ModaFoxDialogActionFooter(
                onCancel = deny,
                positiveLabel = stringResource(R.string.ext_unsigned_install_anyway),
                onPositive = { ModaFoxExtensions.answerUnsigned(request, true) }
            )
        }
    ) {
        Column(Modifier.padding(horizontal = 8.dp)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.colorErrorContainer)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Filled.Warning,
                    contentDescription = null,
                    tint = colors.colorError,
                    modifier = Modifier.size(22.dp)
                )
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(
                        if (request.version.isNotBlank()) "${request.fileName} (${request.version})" else request.fileName,
                        color = colors.colorOnErrorContainer,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (request.extensionId.isNotBlank()) {
                        Text(
                            request.extensionId,
                            color = colors.colorOnErrorContainer.copy(alpha = 0.78f),
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            if (request.permissions.isNotEmpty()) {
                Text(
                    stringResource(R.string.ext_prompt_can),
                    color = colors.secondaryText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 2.dp)
                )
                Text(
                    request.permissions.take(12).joinToString(" · "),
                    color = colors.onSurface,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
            Text(
                stringResource(R.string.ext_unsigned_message),
                color = colors.onSurface,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)
            )
            Text(
                stringResource(R.string.ext_unsigned_note),
                color = colors.secondaryText,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp)
            )
        }
    }
}

@Composable
private fun ExtensionProcessDisabledDialog(hideStatusBar: Boolean, hideSystemNavigation: Boolean) {
    val colors = LocalModaFoxColors.current
    ModaFoxDialog(
        title = stringResource(R.string.ext_process_crash_title),
        hideStatusBar = hideStatusBar,
        hideSystemNavigation = hideSystemNavigation,
        onDismiss = { ModaFoxExtensions.keepExtensionProcessDisabled() },
        cancelable = true,
        footer = {
            ModaFoxDialogActionFooter(
                onCancel = { ModaFoxExtensions.keepExtensionProcessDisabled() },
                positiveLabel = stringResource(R.string.ext_process_crash_restart),
                onPositive = { ModaFoxExtensions.restartExtensionProcess() },
                cancelLabel = stringResource(R.string.ext_process_crash_keep_disabled)
            )
        }
    ) {
        Text(
            text = stringResource(R.string.ext_process_crash_message),
            color = colors.onSurface,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        )
    }
}

@Composable
private fun ExtensionPopupDialog(popup: ExtensionPopup) {
    val colors = LocalModaFoxColors.current
    val close = { ModaFoxExtensions.closePopup() }
    val handleBack: () -> Unit = {
        if (popup.canGoBack) popup.session.goBack() else close()
    }
    val noRipple = remember { MutableInteractionSource() }
    Dialog(
        onDismissRequest = handleBack,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .imePadding()
                .then(
                    if (popup.fullScreen) Modifier
                    else Modifier.clickable(interactionSource = noRipple, indication = null, onClick = close)
                ),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(if (popup.fullScreen) 0.dp else 24.dp),
                color = colors.popupBackground,
                modifier = if (popup.fullScreen) {
                    Modifier.fillMaxSize()
                } else {
                    Modifier
                        .padding(16.dp)
                        .widthIn(max = 420.dp)
                        .fillMaxWidth()
                        .fillMaxHeight(0.78f)
                        .heightIn(max = 620.dp)
                        .clickable(interactionSource = noRipple, indication = null) { }
                }
            ) {
                Column(Modifier.fillMaxSize()) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .padding(start = if (popup.canGoBack) 4.dp else 18.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (popup.canGoBack) {
                            IconButton(onClick = { popup.session.goBack() }) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(R.string.ext_popup_back),
                                    tint = colors.iconTint
                                )
                            }
                        }
                        Text(
                            popup.title,
                            color = colors.onSurface,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = close) {
                            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.ext_action_close), tint = colors.iconTint)
                        }
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(colors.divider))
                    val background = colors.popupBackground.toArgb()
                    AndroidView(
                        factory = { ctx ->
                            ctx.findActivity()?.let { activity ->
                                runQuietly { popup.session.selectionActionDelegate = BasicSelectionActionDelegate(activity) }
                            }
                            GeckoView(ctx).apply {
                                setBackgroundColor(background)
                                setSession(popup.session)
                            }
                        },
                        onRelease = { view ->
                            runQuietly { popup.session.selectionActionDelegate = null }
                            runQuietly { view.releaseSession() }
                        },
                        modifier = Modifier.fillMaxWidth().weight(1f)
                    )
                }
            }
        }
    }
}
