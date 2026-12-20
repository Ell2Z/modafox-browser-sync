package org.modafox.browser.translation

import android.content.Context
import android.os.Build
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.modafox.browser.R
import org.modafox.browser.browser.webview.ModaFoxWebView
import org.modafox.browser.ui.listscreen.ListMenuItem
import org.modafox.browser.ui.listscreen.PopupShape
import org.modafox.browser.ui.theme.LocalModaFoxColors
import org.modafox.browser.util.formatFileSize
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class TranslateBarRequest(
    val webView: ModaFoxWebView,
    val tabId: String,
    val allowSiteSetting: Boolean,
    val offered: Boolean
)

private const val TRANSLATE_BAR_OFFER_TIMEOUT_MS = 10000L
private const val TRANSLATE_BAR_DONE_TIMEOUT_MS = 6000L
private val TranslateBarMaxWidth = 560.dp

private fun Context.accessibleTimeout(timeoutMs: Long): Long {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return timeoutMs
    val manager = getSystemService(AccessibilityManager::class.java) ?: return timeoutMs
    return manager.getRecommendedTimeoutMillis(
        timeoutMs.toInt(),
        AccessibilityManager.FLAG_CONTENT_TEXT or AccessibilityManager.FLAG_CONTENT_CONTROLS
    ).toLong()
}

@Composable
internal fun TranslateBar(
    request: TranslateBarRequest?,
    visible: Boolean,
    activeTabId: String?,
    anchorBottom: Boolean = false,
    onTranslate: (ModaFoxWebView, String, String) -> Unit,
    onRestore: (ModaFoxWebView) -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    var lastRequest by remember { mutableStateOf(request) }
    LaunchedEffect(request) {
        if (request != null) lastRequest = request
    }
    LaunchedEffect(request, activeTabId) {
        if (request != null && request.tabId != activeTabId) onDismiss()
    }

    AnimatedVisibility(
        visible = visible && request != null,
        enter = slideInVertically(tween(220)) { if (anchorBottom) it else -it } + fadeIn(tween(220)),
        exit = slideOutVertically(tween(180)) { if (anchorBottom) it else -it } + fadeOut(tween(180)),
        modifier = modifier
    ) {
        val current = request ?: lastRequest
        if (current != null) {
            TranslateBarContent(
                request = current,
                active = request != null,
                anchorBottom = anchorBottom,
                onTranslate = onTranslate,
                onRestore = onRestore,
                onOpenSettings = onOpenSettings,
                onDismiss = onDismiss
            )
        }
    }
}

@Composable
private fun TranslateBarContent(
    request: TranslateBarRequest,
    active: Boolean,
    anchorBottom: Boolean,
    onTranslate: (ModaFoxWebView, String, String) -> Unit,
    onRestore: (ModaFoxWebView) -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    val context = LocalContext.current
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val locale = remember(configuration) { ModaFoxTranslations.appLocale(context) }
    val pageState by request.webView.translator.state.collectAsState()
    val scope = rememberCoroutineScope()

    val initialEngineSupported = remember(request) { ModaFoxTranslations.cachedEngineSupported() }
    val initialSupport = remember(request, locale) { ModaFoxTranslations.cachedSupportedLanguages(locale) }
    val initialPreferred = remember(request) { ModaFoxTranslations.cachedPreferredLanguages() }
    var loading by remember(request) {
        mutableStateOf(initialEngineSupported == null || (initialEngineSupported && initialSupport == null))
    }
    var engineSupported by remember(request) { mutableStateOf(initialEngineSupported ?: true) }
    var support by remember(request, locale) { mutableStateOf(initialSupport) }
    var preferredLangs by remember(request) { mutableStateOf(initialPreferred.orEmpty()) }
    var fromCode by remember(request) { mutableStateOf<String?>(null) }
    var toCode by remember(request) { mutableStateOf<String?>(null) }
    var useAutoSource by remember(request) { mutableStateOf(true) }
    var userPicked by remember(request) { mutableStateOf(false) }
    var downloadSize by remember(request) { mutableStateOf<Long?>(null) }
    var checkingMeteredSize by remember(request) { mutableStateOf(false) }
    var pendingMeteredConfirm by remember(request) { mutableStateOf(false) }
    var languageSetting by remember(request) { mutableStateOf<TranslationLanguageSetting?>(null) }
    var neverSite by remember(request) { mutableStateOf<Boolean?>(null) }
    var hadPageState by remember(request) { mutableStateOf(false) }
    var fromMenuOpen by remember(request) { mutableStateOf(false) }
    var toMenuOpen by remember(request) { mutableStateOf(false) }
    var overflowOpen by remember(request) { mutableStateOf(false) }
    var dragging by remember(request) { mutableStateOf(false) }
    var dragOffset by remember(request) { mutableFloatStateOf(0f) }
    val dismissThresholdPx = with(density) { 48.dp.toPx() }

    LaunchedEffect(request) {
        val supported = initialEngineSupported ?: ModaFoxTranslations.isEngineSupported()
        engineSupported = supported
        if (supported) {
            if (request.allowSiteSetting) {
                launch { neverSite = request.webView.translator.isNeverTranslateSite() }
            }
            coroutineScope {
                val supportJob = async { ModaFoxTranslations.supportedLanguages(locale) }
                val preferredJob = async { ModaFoxTranslations.preferredLanguages() }
                support = supportJob.await()
                preferredLangs = preferredJob.await()
            }
        }
        loading = false
    }

    LaunchedEffect(support, preferredLangs, pageState.docLanguage, pageState.requestedFrom, pageState.requestedTo, useAutoSource) {
        val loaded = support ?: return@LaunchedEffect
        val detectedFrom = ModaFoxTranslations.findCompatible(pageState.requestedFrom ?: pageState.docLanguage, loaded.fromLanguages)?.code
        if (useAutoSource || !userPicked) {
            fromCode = detectedFrom
        }
        if (userPicked) return@LaunchedEffect
        val candidates = buildList {
            add(pageState.requestedTo)
            add(ModaFoxTranslations.defaultTarget(context, pageState))
            addAll(preferredLangs)
            add(locale.toLanguageTag())
        }
        toCode = candidates
            .firstNotNullOfOrNull { candidate ->
                ModaFoxTranslations.findCompatible(candidate, loaded.toLanguages)?.takeIf { !ModaFoxTranslations.sameLanguage(it.code, detectedFrom) }
            }?.code
    }

    LaunchedEffect(fromCode, toCode, pageState.isRequested) {
        downloadSize = null
        checkingMeteredSize = false
        pendingMeteredConfirm = false
        if (pageState.isRequested) return@LaunchedEffect
        val from = fromCode
        val to = toCode
        if (from != null && to != null && !ModaFoxTranslations.sameLanguage(from, to)) {
            downloadSize = ModaFoxTranslations.downloadSize(from, to)
        }
    }

    LaunchedEffect(fromCode) {
        languageSetting = null
        val from = fromCode ?: return@LaunchedEffect
        languageSetting = ModaFoxTranslations.languageSetting(from)
    }

    LaunchedEffect(pageState) {
        if (pageState.docLanguage != null || pageState.isRequested) {
            hadPageState = true
        } else if (hadPageState && active) {
            onDismiss()
        }
    }

    val interacting = fromMenuOpen || toMenuOpen || overflowOpen || dragging || pendingMeteredConfirm
    LaunchedEffect(request, active, interacting, pageState.isTranslated, pageState.isTranslating, pageState.isRequested) {
        if (!active || interacting || pageState.isTranslating) return@LaunchedEffect
        val timeout = when {
            pageState.isTranslated -> TRANSLATE_BAR_DONE_TIMEOUT_MS
            request.offered && !pageState.isRequested -> TRANSLATE_BAR_OFFER_TIMEOUT_MS
            else -> return@LaunchedEffect
        }
        delay(context.accessibleTimeout(timeout))
        onDismiss()
    }

    val loadedSupport = support
    val from = fromCode
    val to = toCode
    val canTranslate = !loading && engineSupported && loadedSupport != null && from != null && to != null &&
        !ModaFoxTranslations.sameLanguage(from, to) && !pageState.isTranslating
    val fromName = from?.let { code -> loadedSupport?.fromLanguages?.firstOrNull { it.code == code }?.name ?: ModaFoxTranslations.displayName(code, locale) }
    val toName = to?.let { code -> loadedSupport?.toLanguages?.firstOrNull { it.code == code }?.name ?: ModaFoxTranslations.displayName(code, locale) }
    val sentenceName = from?.let { ModaFoxTranslations.displayName(it, locale, capitalize = false) }.orEmpty()
    val hasError = pageState.error != null

    val title = when {
        hasError -> stringResource(R.string.translation_failed)
        pageState.isTranslating -> stringResource(R.string.translation_translating)
        pageState.isTranslated -> stringResource(R.string.translation_translated)
        else -> stringResource(R.string.translation_bar_prompt)
    }
    val size = downloadSize
    val subtitle = when {
        loading -> null
        !engineSupported -> stringResource(R.string.translation_engine_unsupported)
        loadedSupport == null -> stringResource(R.string.translation_languages_unavailable)
        hasError -> stringResource(R.string.translation_error_hint)
        !pageState.isRequested && size != null && size > 0L -> stringResource(R.string.translation_download_short, formatFileSize(size))
        else -> null
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = colors.popupBackground,
        border = BorderStroke(1.dp, colors.popupStroke),
        shadowElevation = 8.dp,
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = TranslateBarMaxWidth)
            .graphicsLayer {
                translationY = dragOffset
                val dismissProgress = if (anchorBottom) dragOffset / (dismissThresholdPx * 2f) else -dragOffset / (dismissThresholdPx * 2f)
                alpha = 1f - dismissProgress.coerceIn(0f, 0.6f)
            }
            .draggable(
                orientation = Orientation.Vertical,
                state = rememberDraggableState { delta ->
                    dragOffset = if (anchorBottom) (dragOffset + delta).coerceAtLeast(0f) else (dragOffset + delta).coerceAtMost(0f)
                },
                onDragStarted = { dragging = true },
                onDragStopped = {
                    dragging = false
                    val dismissed = if (anchorBottom) dragOffset >= dismissThresholdPx else dragOffset <= -dismissThresholdPx
                    if (dismissed) {
                        onDismiss()
                    } else {
                        androidx.compose.animation.core.animate(dragOffset, 0f, animationSpec = tween(180)) { value, _ -> dragOffset = value }
                    }
                }
            )
    ) {
        Column(Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(34.dp).clip(CircleShape).background(colors.primary.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Filled.Translate, contentDescription = null, tint = colors.primary, modifier = Modifier.size(18.dp))
                }
                Column(Modifier.weight(1f).padding(start = 12.dp, end = 4.dp)) {
                    Text(
                        title,
                        color = if (hasError) colors.colorError else colors.onSurface,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (subtitle != null) {
                        Text(
                            subtitle,
                            color = colors.secondaryText,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 1.dp)
                        )
                    }
                }
                Box {
                    IconButton(onClick = { overflowOpen = true }, enabled = engineSupported && !loading) {
                        Icon(
                            Icons.Filled.MoreVert,
                            contentDescription = stringResource(R.string.translation_more_options),
                            tint = colors.iconTint
                        )
                    }
                    DropdownMenu(
                        expanded = overflowOpen,
                        onDismissRequest = { overflowOpen = false },
                        shape = PopupShape,
                        containerColor = colors.popupBackground
                    ) {
                        val currentSetting = languageSetting
                        if (from != null && currentSetting != null) {
                            ListMenuItem(
                                Icons.Filled.Translate,
                                stringResource(R.string.translation_always_language, sentenceName),
                                currentSetting == TranslationLanguageSetting.ALWAYS
                            ) {
                                overflowOpen = false
                                val next = if (currentSetting == TranslationLanguageSetting.ALWAYS) TranslationLanguageSetting.OFFER else TranslationLanguageSetting.ALWAYS
                                scope.launch { if (ModaFoxTranslations.setLanguageSetting(from, next)) languageSetting = next }
                            }
                            ListMenuItem(
                                Icons.Filled.Block,
                                stringResource(R.string.translation_never_language, sentenceName),
                                currentSetting == TranslationLanguageSetting.NEVER
                            ) {
                                overflowOpen = false
                                val next = if (currentSetting == TranslationLanguageSetting.NEVER) TranslationLanguageSetting.OFFER else TranslationLanguageSetting.NEVER
                                scope.launch {
                                    if (ModaFoxTranslations.setLanguageSetting(from, next)) {
                                        languageSetting = next
                                        if (next == TranslationLanguageSetting.NEVER && !pageState.isRequested) onDismiss()
                                    }
                                }
                            }
                        }
                        val siteValue = neverSite
                        if (request.allowSiteSetting && siteValue != null) {
                            ListMenuItem(
                                Icons.Filled.Language,
                                stringResource(R.string.translation_never_site),
                                siteValue
                            ) {
                                overflowOpen = false
                                val next = !siteValue
                                scope.launch {
                                    if (request.webView.translator.setNeverTranslateSite(next)) {
                                        neverSite = next
                                        if (next && !pageState.isRequested) onDismiss()
                                    }
                                }
                            }
                        }
                        HorizontalDivider(color = colors.popupStroke, modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp))
                        ListMenuItem(Icons.Filled.Settings, stringResource(R.string.translation_open_settings), false) {
                            overflowOpen = false
                            onDismiss()
                            onOpenSettings()
                        }
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.action_close), tint = colors.iconTint)
                }
            }
            if (engineSupported && (loading || loadedSupport != null)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        val fromDisplayValue = if (useAutoSource) {
                            if (fromName != null) stringResource(R.string.translation_auto_detected_fmt, fromName)
                            else stringResource(R.string.translation_auto_detect)
                        } else {
                            fromName ?: stringResource(R.string.translation_choose_language)
                        }
                        TranslateLanguageChip(
                            label = stringResource(R.string.translation_from),
                            value = fromDisplayValue,
                            languages = loadedSupport?.fromLanguages.orEmpty(),
                            selected = if (useAutoSource) null else from,
                            enabled = loadedSupport != null && !pageState.isTranslating,
                            expanded = fromMenuOpen,
                            onExpandedChange = { fromMenuOpen = it },
                            onSelect = { code ->
                                userPicked = true
                                useAutoSource = false
                                fromCode = code
                            },
                            autoOptionSelected = useAutoSource,
                            onSelectAuto = {
                                useAutoSource = true
                                fromCode = loadedSupport?.let {
                                    ModaFoxTranslations.findCompatible(pageState.requestedFrom ?: pageState.docLanguage, it.fromLanguages)?.code
                                }
                            },
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        val canSwap = loadedSupport != null && !pageState.isTranslating && from != null && to != null &&
                            ModaFoxTranslations.findCompatible(to, loadedSupport.fromLanguages) != null &&
                            ModaFoxTranslations.findCompatible(from, loadedSupport.toLanguages) != null
                        IconButton(
                            onClick = {
                                if (loadedSupport != null && from != null && to != null) {
                                    val nextFrom = ModaFoxTranslations.findCompatible(to, loadedSupport.fromLanguages)?.code
                                    val nextTo = ModaFoxTranslations.findCompatible(from, loadedSupport.toLanguages)?.code
                                    if (nextFrom != null && nextTo != null) {
                                        userPicked = true
                                        useAutoSource = false
                                        fromCode = nextFrom
                                        toCode = nextTo
                                    }
                                }
                            },
                            enabled = canSwap,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                Icons.Filled.SwapHoriz,
                                contentDescription = stringResource(R.string.translation_swap_languages),
                                tint = if (canSwap) colors.iconTint else colors.secondaryText.copy(alpha = 0.45f),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        TranslateLanguageChip(
                            label = stringResource(R.string.translation_to),
                            value = toName ?: stringResource(R.string.translation_choose_language),
                            languages = loadedSupport?.toLanguages.orEmpty(),
                            selected = to,
                            enabled = loadedSupport != null && !pageState.isTranslating,
                            expanded = toMenuOpen,
                            onExpandedChange = { toMenuOpen = it },
                            onSelect = { code ->
                                userPicked = true
                                toCode = code
                            },
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }
                    Box(Modifier.heightIn(min = 48.dp).padding(start = 4.dp), contentAlignment = Alignment.Center) {
                        when {
                            loading || pageState.isTranslating || checkingMeteredSize -> CircularProgressIndicator(
                                color = colors.primary,
                                strokeWidth = 2.dp,
                                modifier = Modifier.padding(horizontal = 20.dp).size(20.dp)
                            )
                            pageState.isTranslated && from != null && to != null &&
                                pageState.requestedTo?.let { ModaFoxTranslations.sameLanguage(it, to) } == true &&
                                pageState.requestedFrom?.let { ModaFoxTranslations.sameLanguage(it, from) } == true -> TextButton(onClick = { onRestore(request.webView) }) {
                                Text(stringResource(R.string.translation_show_original), color = colors.primary, fontWeight = FontWeight.Medium)
                            }
                            else -> TextButton(
                                onClick = {
                                    if (from != null && to != null && !checkingMeteredSize) {
                                        if (ModaFoxTranslations.isMeteredNetwork(context)) {
                                            val bytes = downloadSize
                                            if (bytes == null) {
                                                checkingMeteredSize = true
                                                scope.launch {
                                                    val resolved = try {
                                                        ModaFoxTranslations.downloadSize(from, to)
                                                    } finally {
                                                        checkingMeteredSize = false
                                                    }
                                                    downloadSize = resolved
                                                    if (resolved != null && resolved > 0L) {
                                                        pendingMeteredConfirm = true
                                                    } else {
                                                        onTranslate(request.webView, from, to)
                                                    }
                                                }
                                            } else if (bytes > 0L) {
                                                pendingMeteredConfirm = true
                                            } else {
                                                onTranslate(request.webView, from, to)
                                            }
                                        } else {
                                            onTranslate(request.webView, from, to)
                                        }
                                    }
                                },
                                enabled = canTranslate && !checkingMeteredSize
                            ) {
                                Text(
                                    stringResource(R.string.translation_action_translate),
                                    color = if (canTranslate) colors.primary else colors.secondaryText,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }
                if (pendingMeteredConfirm && from != null && to != null && size != null && size > 0L) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp, end = 8.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.surfaceVariant)
                            .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.translation_metered_confirm, formatFileSize(size)),
                            color = colors.onSurface,
                            fontSize = 12.5.sp,
                            lineHeight = 16.sp,
                            modifier = Modifier.weight(1f).padding(end = 4.dp)
                        )
                        TextButton(onClick = { pendingMeteredConfirm = false }) {
                            Text(stringResource(R.string.action_cancel), color = colors.secondaryText, fontSize = 13.sp)
                        }
                        TextButton(onClick = {
                            pendingMeteredConfirm = false
                            onTranslate(request.webView, from, to)
                        }) {
                            Text(stringResource(R.string.translation_metered_download), color = colors.primary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TranslateLanguageChip(
    label: String,
    value: String,
    languages: List<TranslationLanguage>,
    selected: String?,
    enabled: Boolean,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onSelect: (String) -> Unit,
    autoOptionSelected: Boolean = false,
    onSelectAuto: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val colors = LocalModaFoxColors.current
    Box(modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(colors.surfaceVariant)
                .clickable(enabled = enabled, onClickLabel = label) { onExpandedChange(true) }
                .heightIn(min = 36.dp)
                .padding(start = 10.dp, end = 4.dp)
        ) {
            Text(
                value,
                color = colors.onSurface,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = colors.iconTint, modifier = Modifier.size(20.dp))
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { onExpandedChange(false) },
            modifier = Modifier.heightIn(max = 360.dp),
            shape = PopupShape,
            containerColor = colors.popupBackground
        ) {
            if (onSelectAuto != null) {
                DropdownMenuItem(
                    text = {
                        Text(
                            stringResource(R.string.translation_auto_detect),
                            color = colors.popupText,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        )
                    },
                    trailingIcon = if (autoOptionSelected) {
                        { Icon(Icons.Filled.Check, contentDescription = null, tint = colors.primary, modifier = Modifier.size(18.dp)) }
                    } else null,
                    onClick = {
                        onExpandedChange(false)
                        onSelectAuto()
                    }
                )
                HorizontalDivider(color = colors.popupStroke, modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp))
            }
            languages.forEach { language ->
                val isSelected = language.code == selected
                DropdownMenuItem(
                    text = { Text(language.name, color = colors.popupText, fontSize = 14.sp) },
                    trailingIcon = if (isSelected) {
                        { Icon(Icons.Filled.Check, contentDescription = null, tint = colors.primary, modifier = Modifier.size(18.dp)) }
                    } else null,
                    onClick = {
                        onExpandedChange(false)
                        onSelect(language.code)
                    }
                )
            }
        }
    }
}
