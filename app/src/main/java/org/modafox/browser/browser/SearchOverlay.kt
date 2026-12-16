package org.modafox.browser.browser

import android.content.pm.PackageManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.delete
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FindInPage
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.modafox.browser.R
import org.modafox.browser.ui.listscreen.ListMenuItem
import org.modafox.browser.ui.listscreen.PopupShape
import org.modafox.browser.ui.rememberModaFoxFavicon
import org.modafox.browser.ui.theme.LocalModaFoxColors
import kotlinx.coroutines.flow.drop
import android.content.Context
import android.content.res.Configuration
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.preference.PreferenceManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.unit.Dp
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Tab
import androidx.compose.material.icons.outlined.Home
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import org.modafox.browser.browser.home.HomeSiteTile
import org.modafox.browser.browser.home.HomeTileStore
import org.modafox.browser.browser.home.HomeTileVisual
import org.modafox.browser.browser.home.allSites
import org.modafox.browser.browser.home.label
import org.modafox.browser.browser.suggestions.SUGGESTIONS_ORDER_HISTORY
import org.modafox.browser.browser.suggestions.SUGGESTIONS_ORDER_MIXED
import org.modafox.browser.browser.suggestions.SUGGESTIONS_ORDER_WEB
import org.modafox.browser.browser.suggestions.SuggestionDisplay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.sign

private val SuggestionContentMaxWidth = 720.dp
private val SuggestionRowShape = RoundedCornerShape(14.dp)

internal data class SearchEngineOption(val key: String, val name: String, val homeUrl: String)

internal enum class ClipboardKind { LINK, TEXT, UNKNOWN }

internal data class ClipboardSuggestionState(
    val available: Boolean = false,
    val kind: ClipboardKind = ClipboardKind.UNKNOWN,
    val timestamp: Long = 0L,
    val pendingClassification: Boolean = false
)

private object ImeHeightCache {
    private const val PREF_PORTRAIT = "search_overlay_ime_height_portrait"
    private const val PREF_LANDSCAPE = "search_overlay_ime_height_landscape"
    @Volatile private var portraitPx = -1
    @Volatile private var landscapePx = -1

    fun get(context: Context, isLandscape: Boolean): Int {
        val mem = if (isLandscape) landscapePx else portraitPx
        if (mem >= 0) return mem
        val prefs = PreferenceManager.getDefaultSharedPreferences(context.applicationContext)
        val loaded = prefs.getInt(if (isLandscape) PREF_LANDSCAPE else PREF_PORTRAIT, 0).coerceAtLeast(0)
        if (isLandscape) landscapePx = loaded else portraitPx = loaded
        return loaded
    }

    fun save(context: Context, isLandscape: Boolean, heightPx: Int) {
        val prev = if (isLandscape) landscapePx else portraitPx
        if (prev == heightPx) return
        if (isLandscape) landscapePx = heightPx else portraitPx = heightPx
        PreferenceManager.getDefaultSharedPreferences(context.applicationContext)
            .edit()
            .putInt(if (isLandscape) PREF_LANDSCAPE else PREF_PORTRAIT, heightPx)
            .apply()
    }
}

private data class SuggestionSection(val type: SuggestionType?, val items: List<SuggestionItem>)

@Composable
internal fun SearchOverlay(
    fieldShape: androidx.compose.ui.graphics.Shape,
    initialText: String,
    isBottom: Boolean,
    hint: String,
    suggestions: List<SuggestionItem>,
    statusBarPaddingPx: Int,
    display: SuggestionDisplay,
    navBarPaddingPx: Int = 0,
    onQueryChange: (String, Boolean) -> Unit,
    onSubmit: (String) -> Unit,
    onVoiceSearch: () -> Unit,
    onQrScan: () -> Unit = {},
    onClose: () -> Unit,
    onSuggestionClick: (SuggestionItem) -> Unit,
    onSuggestionDelete: (String) -> Unit,
    modifier: Modifier = Modifier,
    isIncognito: Boolean = false,
    incognitoKeyboard: Boolean = false,
    engines: List<SearchEngineOption> = emptyList(),
    currentEngine: String = "",
    onSearchWithEngine: (query: String, engine: String) -> Unit = { _, _ -> },
    onSearchWithShortcut: (query: String, shortcut: SearchShortcut) -> Unit = { _, _ -> },
    clipboardSuggestion: ClipboardSuggestionState = ClipboardSuggestionState(),
    onReadClipboard: suspend () -> String? = { null },
    isUrlCheck: (String) -> Boolean = { it.startsWith("http://") || it.startsWith("https://") },
    showHomeButton: Boolean = false,
    onHomeClick: () -> Unit = {},
    currentPageUrl: String = "",
    currentPageTitle: String = "",
    onOpenCurrentPage: () -> Unit = {},
    onCopyCurrentPage: () -> Unit = {},
    onShareCurrentPage: () -> Unit = {},
    onQrCurrentPage: () -> Unit = {},
    pendingFillText: String? = null,
    onConsumePendingFillText: () -> Unit = {},
    selectAllTick: Int = 0,
    collapsedEndPaddingDp: Int = 10,
    isVisible: Boolean = true
) {
    val colors = LocalModaFoxColors.current
    val density = LocalDensity.current
    val context = LocalContext.current
    val prefs = remember(context) { PreferenceManager.getDefaultSharedPreferences(context) }
    val keyboardController = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }
    val hasCamera = remember(context) { context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) }
    val fieldState = remember { TextFieldState(initialText, TextRange(0, initialText.length)) }
    val currentOnQueryChange by rememberUpdatedState(onQueryChange)
    val query by remember { derivedStateOf { fieldState.text.toString().trim() } }
    var oneTimeEngine by remember { mutableStateOf<String?>(null) }
    var activeShortcut by remember { mutableStateOf<SearchShortcut?>(null) }
    val shortcutsEnabled = remember(isVisible) { isSearchShortcutsEnabled(prefs) }
    val enabledShortcuts = remember(isVisible, shortcutsEnabled) {
        if (shortcutsEnabled) enabledSearchShortcuts(prefs) else emptyList()
    }
    val shortcutMatches by remember(enabledShortcuts, shortcutsEnabled) {
        derivedStateOf {
            if (activeShortcut == null && shortcutsEnabled) {
                matchingShortcutSuggestions(enabledShortcuts, fieldState.text.toString())
            } else {
                emptyList()
            }
        }
    }
    var engineMenuOpen by remember { mutableStateOf(false) }
    val activeEngine = engines.firstOrNull { it.key == (oneTimeEngine ?: currentEngine) }
    val fieldHint = when {
        activeShortcut != null -> stringResource(R.string.search_bar_hint, activeShortcut!!.name)
        oneTimeEngine != null && activeEngine != null -> stringResource(R.string.search_bar_hint, activeEngine.name)
        else -> hint
    }

    fun activateShortcut(shortcut: SearchShortcut, initialQuery: String = "") {
        activeShortcut = shortcut
        oneTimeEngine = null
        fieldState.setTextAndPlaceCursorAtEnd(initialQuery)
        currentOnQueryChange(initialQuery, true)
        focusRequester.requestFocus()
        keyboardController?.show()
    }

    fun clearShortcut() {
        if (activeShortcut == null) return
        activeShortcut = null
        val currentText = fieldState.text.toString()
        val suppress = currentText.trimStart().startsWith("@") || currentText.trimStart().startsWith("!")
        currentOnQueryChange(currentText, suppress)
        focusRequester.requestFocus()
    }

    fun submit(text: String) {
        val shortcut = activeShortcut
        if (shortcut != null) {
            if (text.isNotEmpty()) onSearchWithShortcut(text, shortcut)
            return
        }
        val engine = oneTimeEngine
        if (engine != null && text.isNotEmpty()) onSearchWithEngine(text, engine) else onSubmit(text)
    }

    fun choose(item: SuggestionItem) {
        val shortcut = activeShortcut
        val engine = oneTimeEngine
        val isSearchTerm = !item.query.startsWith("http://") && !item.query.startsWith("https://") &&
            (item.type == SuggestionType.SUGGESTION || item.type == SuggestionType.HISTORY)
        when {
            shortcut != null && isSearchTerm -> onSearchWithShortcut(item.query, shortcut)
            engine != null && isSearchTerm -> onSearchWithEngine(item.query, engine)
            else -> onSuggestionClick(item)
        }
    }

    LaunchedEffect(fieldState, enabledShortcuts, shortcutsEnabled) {
        snapshotFlow { fieldState.text.toString() }.drop(1).collect { raw ->
            if (activeShortcut == null && shortcutsEnabled) {
                val triggered = matchShortcutOnSpace(enabledShortcuts, raw)
                if (triggered != null) {
                    activateShortcut(triggered.first, triggered.second)
                    return@collect
                }
            }
            val suppressOnline = activeShortcut != null ||
                raw.trimStart().startsWith("@") ||
                raw.trimStart().startsWith("!") ||
                matchShortcutOnSubmit(prefs, raw) != null
            currentOnQueryChange(raw, suppressOnline)
        }
    }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
        keyboardController?.show()
    }

    LaunchedEffect(pendingFillText) {
        val text = pendingFillText ?: return@LaunchedEffect
        fieldState.setTextAndPlaceCursorAtEnd(text)
        focusRequester.requestFocus()
        keyboardController?.show()
        onConsumePendingFillText()
    }

    LaunchedEffect(selectAllTick) {
        if (selectAllTick > 0) {
            fieldState.edit { selection = TextRange(0, length) }
            focusRequester.requestFocus()
            keyboardController?.show()
        }
    }

    val cachedFavorites = remember(display.showFavorites) {
        if (display.showFavorites) HomeTileStore.peekCached()?.allSites() else emptyList()
    }
    val favorites by produceState(cachedFavorites ?: emptyList(), display.showFavorites) {
        if (display.showFavorites && cachedFavorites == null) {
            value = withContext(Dispatchers.IO) { HomeTileStore.load(context).allSites() }
        }
    }

    fun fill(text: String) {
        fieldState.setTextAndPlaceCursorAtEnd(text)
    }

    val withoutAutoSpaceAfterPeriod = remember {
        InputTransformation {
            val newText = asCharSequence()
            val cursor = selection.end
            val insertedAutoSpace = length == originalText.length + 1 &&
                selection.collapsed &&
                cursor == length &&
                cursor >= 2 &&
                newText[cursor - 1] == ' ' &&
                newText[cursor - 2] == '.' &&
                (cursor < 3 || newText[cursor - 3] != ' ') &&
                newText.startsWith(originalText)
            if (insertedAutoSpace) delete(cursor - 1, cursor)
        }
    }

    var stableSuggestions by remember { mutableStateOf(suggestions) }
    if (isVisible) stableSuggestions = suggestions

    val sections = remember(stableSuggestions, display.order) {
        if (display.order == SUGGESTIONS_ORDER_MIXED) {
            listOf(SuggestionSection(null, rankMixed(stableSuggestions, fieldState.text.toString().trim()))).filter { it.items.isNotEmpty() }
        } else {
            sectionOrder(display.order).mapNotNull { type ->
                stableSuggestions.filter { it.type == type }.takeIf { it.isNotEmpty() }?.let { SuggestionSection(type, it) }
            }
        }
    }

    val hideKeyboardOnDrag = remember(keyboardController) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y != 0f) keyboardController?.hide()
                return Offset.Zero
            }
        }
    }

    val expandedEndPadding = 10f
    val startEndPadding = collapsedEndPaddingDp.coerceAtLeast(10).toFloat()
    val pillEndPadding = remember(collapsedEndPaddingDp) { Animatable(if (isVisible) startEndPadding else expandedEndPadding) }
    LaunchedEffect(isVisible, startEndPadding) {
        if (isVisible) {
            pillEndPadding.snapTo(startEndPadding)
            pillEndPadding.animateTo(expandedEndPadding, tween(durationMillis = 220, easing = FastOutSlowInEasing))
        } else {
            pillEndPadding.animateTo(startEndPadding, tween(durationMillis = 130, easing = FastOutSlowInEasing))
        }
    }

    val fieldRow = @Composable {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = SuggestionContentMaxWidth)
                .padding(
                    start = if (showHomeButton) 4.dp else 10.dp,
                    end = pillEndPadding.value.dp,
                    top = 6.dp,
                    bottom = 6.dp
                ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (showHomeButton) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(width = 40.dp, height = 46.dp)
                        .clip(RoundedCornerShape(50))
                        .clickable(
                            onClickLabel = stringResource(R.string.home),
                            onClick = {
                                keyboardController?.hide()
                                onHomeClick()
                            }
                        )
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Home,
                        contentDescription = stringResource(R.string.home),
                        tint = colors.onSurface.copy(alpha = 0.9f),
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
            val currentShortcut = activeShortcut
            val showEngineButton = currentShortcut == null && display.showEngines && activeEngine != null
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .clip(fieldShape)
                    .background(colors.addressBarColor)
                    .padding(start = if (showEngineButton || currentShortcut != null) 6.dp else 16.dp, end = 4.dp)
            ) {
                if (currentShortcut != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .height(36.dp)
                            .clip(CircleShape)
                            .background(colors.primary.copy(alpha = 0.14f))
                            .clickable(
                                onClickLabel = stringResource(R.string.search_shortcut_clear_desc, currentShortcut.name),
                                onClick = ::clearShortcut
                            )
                            .padding(start = 6.dp, end = 8.dp)
                    ) {
                        ShortcutIcon(currentShortcut, 22.dp)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = currentShortcut.name,
                            color = colors.primary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.width(5.dp))
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = null,
                            tint = colors.primary.copy(alpha = 0.85f),
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                } else if (showEngineButton) {
                    Box {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .height(38.dp)
                                .clip(CircleShape)
                                .background(colors.background.copy(alpha = 0.72f))
                                .clickable { engineMenuOpen = true }
                                .semantics { contentDescription = activeEngine.name }
                                .padding(start = 5.dp, end = 4.dp)
                        ) {
                            EngineIcon(activeEngine, 20.dp)
                            Icon(
                                imageVector = Icons.Filled.KeyboardArrowDown,
                                contentDescription = null,
                                tint = colors.secondaryText,
                                modifier = Modifier.padding(start = 2.dp).size(16.dp)
                            )
                        }
                        DropdownMenu(
                            expanded = engineMenuOpen,
                            onDismissRequest = { engineMenuOpen = false },
                            shape = PopupShape,
                            containerColor = colors.popupBackground,
                            border = BorderStroke(1.dp, colors.popupStroke)
                        ) {
                            Text(
                                text = stringResource(R.string.suggestion_this_time_search_in),
                                color = colors.popupText,
                                fontSize = 15.sp,
                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp)
                            )
                            engines.forEach { engine ->
                                DropdownMenuItem(
                                    text = { Text(engine.name, color = colors.popupText, fontSize = 15.sp) },
                                    leadingIcon = { EngineIcon(engine, 24.dp) },
                                    trailingIcon = if (engine.key == activeEngine.key) {
                                        { Icon(Icons.Filled.Check, contentDescription = null, tint = colors.primary, modifier = Modifier.size(18.dp)) }
                                    } else null,
                                    onClick = {
                                        oneTimeEngine = engine.key.takeIf { it != currentEngine }
                                        activeShortcut = null
                                        engineMenuOpen = false
                                        focusRequester.requestFocus()
                                    }
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Box(modifier = Modifier.weight(1f)) {
                    if (fieldState.text.isEmpty()) {
                        Text(
                            text = fieldHint,
                            color = colors.secondaryText,
                            fontSize = 15.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    org.modafox.browser.privacy.IncognitoKeyboardScope(enabled = incognitoKeyboard) {
                        BasicTextField(
                            state = fieldState,
                            inputTransformation = withoutAutoSpaceAfterPeriod,
                            lineLimits = TextFieldLineLimits.SingleLine,
                            textStyle = TextStyle(color = colors.onSurface, fontSize = 15.5.sp),
                            cursorBrush = SolidColor(colors.primary),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                            onKeyboardAction = { submit(fieldState.text.toString().trim()) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester)
                                .onPreviewKeyEvent { keyEvent ->
                                    if (activeShortcut != null &&
                                        fieldState.text.isEmpty() &&
                                        keyEvent.type == KeyEventType.KeyDown &&
                                        keyEvent.key == Key.Backspace
                                    ) {
                                        clearShortcut()
                                        true
                                    } else {
                                        false
                                    }
                                }
                        )
                    }
                }
                if (fieldState.text.isNotEmpty()) {
                    FieldIconButton(Icons.Filled.Close, stringResource(R.string.action_clear_search)) { fill("") }
                } else {
                    if (hasCamera) {
                        FieldIconButton(
                            icon = Icons.Outlined.QrCodeScanner,
                            description = stringResource(R.string.qr_scanner_title),
                            tint = colors.onSurface.copy(alpha = 0.86f),
                            onClick = {
                                keyboardController?.hide()
                                onQrScan()
                            }
                        )
                    }
                    FieldIconButton(
                        icon = Icons.Outlined.Mic,
                        description = stringResource(R.string.voice_search),
                        tint = colors.onSurface.copy(alpha = 0.86f),
                        onClick = onVoiceSearch
                    )
                }
            }
        }
    }

    var revealedClip by remember(clipboardSuggestion.timestamp, clipboardSuggestion.available) {
        mutableStateOf<String?>(null)
    }
    var previewVisible by remember(clipboardSuggestion.timestamp, clipboardSuggestion.available) {
        mutableStateOf(false)
    }
    var clipboardEmptyAfterRead by remember(clipboardSuggestion.timestamp, clipboardSuggestion.available) {
        mutableStateOf(false)
    }

    fun resolveClipboardText(onReady: (String) -> Unit) {
        val cached = revealedClip
        if (!cached.isNullOrEmpty()) {
            onReady(cached)
            return
        }
        scope.launch {
            val text = onReadClipboard()
            if (text.isNullOrEmpty()) {
                clipboardEmptyAfterRead = true
            } else {
                revealedClip = text
                onReady(text)
            }
        }
    }

    fun toggleClipboardPreview() {
        if (previewVisible) {
            previewVisible = false
            return
        }
        resolveClipboardText { previewVisible = true }
    }

    fun activateClipboardCard() {
        resolveClipboardText(::submit)
    }

    val showCurrentPage = activeShortcut == null && currentPageUrl.isNotBlank() && query.isEmpty()
    val showPaste = clipboardSuggestion.available &&
        !clipboardEmptyAfterRead &&
        display.showPaste &&
        (query.isEmpty() || query == initialText.trim())
    val showFavorites = activeShortcut == null && display.showFavorites && query.isEmpty() && favorites.isNotEmpty()

    val suggestionsList = @Composable {
        LazyColumn(
            reverseLayout = isBottom,
            verticalArrangement = if (isBottom) Arrangement.Bottom else Arrangement.Top,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxSize().nestedScroll(hideKeyboardOnDrag)
        ) {
            if (shortcutMatches.isNotEmpty()) {
                item(key = "shortcut_matches") {
                    ShortcutSuggestionsBar(
                        shortcuts = shortcutMatches,
                        onSelect = { activateShortcut(it) },
                        modifier = Modifier.animateItem()
                    )
                }
            }
            if (showCurrentPage) {
                item(key = "current_page") {
                    CurrentPageCard(
                        url = currentPageUrl,
                        title = currentPageTitle,
                        isIncognito = isIncognito,
                        onOpen = {
                            keyboardController?.hide()
                            onOpenCurrentPage()
                        },
                        onEdit = {
                            fill(currentPageUrl)
                            focusRequester.requestFocus()
                            keyboardController?.show()
                        },
                        onCopy = onCopyCurrentPage,
                        onShare = onShareCurrentPage,
                        onQrCode = onQrCurrentPage,
                        modifier = Modifier.animateItem()
                    )
                }
            }
            if (showPaste) {
                item(key = "paste") {
                    ClipboardSuggestionCard(
                        suggestion = clipboardSuggestion,
                        revealedText = revealedClip,
                        previewVisible = previewVisible,
                        isBottom = isBottom,
                        isUrlCheck = isUrlCheck,
                        onOpen = ::activateClipboardCard,
                        onTogglePreview = ::toggleClipboardPreview,
                        onFill = { revealedClip?.let(::fill) },
                        modifier = Modifier.animateItem()
                    )
                }
            }
            if (showFavorites) {
                item(key = "favorites") {
                    FavoritesGrid(
                        sites = favorites,
                        onClick = { choose(SuggestionItem(it.url, it.label(), SuggestionType.BOOKMARK)) },
                        modifier = Modifier.animateItem()
                    )
                }
            }
            items(sections, key = { it.type?.name ?: "mixed" }) { section ->
                SuggestionSectionCard(
                    section = section,
                    query = query,
                    isBottom = isBottom,
                    isIncognito = isIncognito,
                    display = display,
                    onClick = { choose(it) },
                    onFill = { fill(it.query) },
                    onDelete = { onSuggestionDelete(it.query) },
                    modifier = Modifier.animateItem()
                )
            }
        }
    }

    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val minImePx = with(density) { 150.dp.roundToPx() }
    val maxImePx = with(density) { (configuration.screenHeightDp.dp.toPx() * 0.65f).roundToInt() }
    val cachedImePx = remember(isLandscape) {
        ImeHeightCache.get(context, isLandscape).takeIf { it in minImePx..maxImePx } ?: 0
    }
    val initialBottomPx = remember(isBottom, isLandscape, navBarPaddingPx) {
        if (isBottom && cachedImePx > navBarPaddingPx) cachedImePx else navBarPaddingPx
    }
    val bottomPaddingPx = remember(isBottom, isLandscape) { Animatable(initialBottomPx.toFloat()) }
    val currentIsVisible by rememberUpdatedState(isVisible)
    val currentNavBarPx by rememberUpdatedState(navBarPaddingPx)
    val imeInsets = WindowInsets.ime

    LaunchedEffect(isBottom, isLandscape) {
        var holdCachedFloor = isBottom && cachedImePx > currentNavBarPx
        var imeEverOpened = false
        var peakImePx = 0
        var settleJob: Job? = null

        val fallbackJob = if (holdCachedFloor) {
            launch {
                delay(550)
                if (currentIsVisible && holdCachedFloor && !imeEverOpened) {
                    holdCachedFloor = false
                    val target = maxOf(imeInsets.getBottom(density), currentNavBarPx).toFloat()
                    bottomPaddingPx.animateTo(target, tween(180, easing = FastOutSlowInEasing))
                }
            }
        } else null

        try {
            snapshotFlow { imeInsets.getBottom(density) }.collect { liveIme ->
                if (!currentIsVisible) return@collect

                if (liveIme > peakImePx) peakImePx = liveIme
                if (liveIme >= minImePx) imeEverOpened = true

                if (holdCachedFloor && imeEverOpened && liveIme < peakImePx - 16) {
                    holdCachedFloor = false
                    settleJob?.cancel()
                }

                settleJob?.cancel()
                if (liveIme in minImePx..maxImePx) {
                    settleJob = launch {
                        delay(180)
                        if (!currentIsVisible) return@launch
                        ImeHeightCache.save(context, isLandscape, liveIme)
                        if (holdCachedFloor) {
                            holdCachedFloor = false
                            val target = maxOf(liveIme, currentNavBarPx).toFloat()
                            if (abs(bottomPaddingPx.value - target) > 2f) {
                                bottomPaddingPx.animateTo(target, tween(140, easing = FastOutSlowInEasing))
                            }
                        }
                    }
                }

                val desired = if (holdCachedFloor) {
                    maxOf(liveIme, cachedImePx, currentNavBarPx).toFloat()
                } else {
                    maxOf(liveIme, currentNavBarPx).toFloat()
                }

                if (abs(bottomPaddingPx.value - desired) >= 1f) {
                    if (!bottomPaddingPx.isRunning || !holdCachedFloor) {
                        bottomPaddingPx.snapTo(desired)
                    }
                }
            }
        } finally {
            fallbackJob?.cancel()
            settleJob?.cancel()
        }
    }

    Surface(color = colors.background, modifier = modifier.fillMaxSize()) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .padding(top = with(density) { statusBarPaddingPx.toDp() })
                .layout { measurable, constraints ->
                    val padBottom = bottomPaddingPx.value.roundToInt().coerceIn(0, constraints.maxHeight)
                    val childHeight = (constraints.maxHeight - padBottom).coerceAtLeast(0)
                    val placeable = measurable.measure(
                        constraints.copy(
                            minHeight = childHeight,
                            maxHeight = childHeight
                        )
                    )
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        placeable.placeRelative(0, 0)
                    }
                }
        ) {
            if (isBottom) {
                Box(modifier = Modifier.weight(1f, fill = true), contentAlignment = Alignment.BottomCenter) { suggestionsList() }
                fieldRow()
            } else {
                fieldRow()
                Box(modifier = Modifier.weight(1f, fill = true), contentAlignment = Alignment.TopCenter) { suggestionsList() }
            }
        }
    }
}

private fun sectionOrder(order: String): List<SuggestionType> = when (order) {
    SUGGESTIONS_ORDER_HISTORY -> listOf(SuggestionType.FIND_IN_PAGE, SuggestionType.TAB, SuggestionType.HISTORY, SuggestionType.BOOKMARK, SuggestionType.SUGGESTION)
    SUGGESTIONS_ORDER_WEB -> listOf(SuggestionType.FIND_IN_PAGE, SuggestionType.TAB, SuggestionType.SUGGESTION, SuggestionType.BOOKMARK, SuggestionType.HISTORY)
    else -> listOf(SuggestionType.FIND_IN_PAGE, SuggestionType.TAB, SuggestionType.BOOKMARK, SuggestionType.HISTORY, SuggestionType.SUGGESTION)
}

private fun rankMixed(items: List<SuggestionItem>, query: String): List<SuggestionItem> {
    val q = query.lowercase()
    return items.sortedBy { item ->
        val texts = listOf(item.displayText.lowercase(), readableUrl(item.query).lowercase())
        when {
            item.type == SuggestionType.FIND_IN_PAGE || item.type == SuggestionType.TAB -> 0
            q.isEmpty() -> 1
            texts.any { it.startsWith(q) } -> 1
            texts.any { text -> text.split(' ', '.', '/', '-', '_').any { it.startsWith(q) } } -> 2
            else -> 3
        }
    }
}

@Composable
private fun FieldIconButton(
    icon: ImageVector,
    description: String,
    tint: androidx.compose.ui.graphics.Color = LocalModaFoxColors.current.secondaryText,
    onClick: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(width = 38.dp, height = 42.dp)
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = tint,
            modifier = Modifier.size(21.dp)
        )
    }
}

@Composable
internal fun EngineIcon(engine: SearchEngineOption, size: Dp) {
    val colors = LocalModaFoxColors.current
    val favicon = rememberModaFoxFavicon(engine.homeUrl)
    val needsLightDisc = favicon != null && engine.key != "duckduckgo"
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .then(if (needsLightDisc) Modifier.background(androidx.compose.ui.graphics.Color.White) else Modifier)
    ) {
        if (favicon != null) {
            Image(
                bitmap = favicon.asImageBitmap(),
                contentDescription = null,
                contentScale = if (needsLightDisc) androidx.compose.ui.layout.ContentScale.Fit else androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(if (needsLightDisc) 2.5.dp else 0.dp)
                    .clip(CircleShape)
            )
        } else {
            Icon(
                imageVector = Icons.Filled.Search,
                contentDescription = null,
                tint = colors.iconTint,
                modifier = Modifier.size(size * 0.8f)
            )
        }
    }
}

@Composable
private fun CurrentPageCard(
    url: String,
    title: String,
    isIncognito: Boolean,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onQrCode: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalModaFoxColors.current
    val favicon = rememberModaFoxFavicon(url, isIncognito = isIncognito)
    val displayTitle = title.trim().ifBlank { readableUrl(url) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = SuggestionContentMaxWidth)
            .padding(vertical = 4.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(SuggestionRowShape)
                .clickable(onClick = onOpen)
                .padding(start = 14.dp, end = 2.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(24.dp)
            ) {
                if (favicon != null) {
                    val faviconBitmap = remember(favicon) { favicon.asImageBitmap() }
                    Image(
                        bitmap = faviconBitmap,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp).clip(RoundedCornerShape(4.dp))
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.Public,
                        contentDescription = null,
                        tint = colors.iconTint,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 14.dp, end = 2.dp)
            ) {
                Text(
                    text = displayTitle,
                    color = colors.onSurface,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = readableUrl(url),
                    color = colors.secondaryText,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(onClick = onQrCode) {
                Icon(
                    imageVector = Icons.Filled.QrCode2,
                    contentDescription = stringResource(R.string.qr_code_title),
                    tint = colors.secondaryText,
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(onClick = onShare) {
                Icon(
                    imageVector = Icons.Filled.Share,
                    contentDescription = stringResource(R.string.share_url),
                    tint = colors.secondaryText,
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(onClick = onCopy) {
                Icon(
                    imageVector = Icons.Filled.ContentCopy,
                    contentDescription = stringResource(R.string.address_bar_copy_link),
                    tint = colors.secondaryText,
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(onClick = onEdit) {
                Icon(
                    imageVector = Icons.Filled.Edit,
                    contentDescription = stringResource(R.string.search_overlay_edit_url),
                    tint = colors.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun ClipboardSuggestionCard(
    suggestion: ClipboardSuggestionState,
    revealedText: String?,
    previewVisible: Boolean,
    isBottom: Boolean,
    isUrlCheck: (String) -> Boolean,
    onOpen: () -> Unit,
    onTogglePreview: () -> Unit,
    onFill: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalModaFoxColors.current
    val effectiveKind = remember(suggestion.kind, revealedText) {
        if (revealedText != null) {
            if (isUrlCheck(revealedText)) ClipboardKind.LINK else ClipboardKind.TEXT
        } else {
            suggestion.kind
        }
    }
    val titleRes = when (effectiveKind) {
        ClipboardKind.LINK -> R.string.clipboard_card_link_title
        ClipboardKind.TEXT -> R.string.clipboard_card_text_title
        ClipboardKind.UNKNOWN -> R.string.clipboard_card_unknown_title
    }
    val hiddenSubtitleRes = when (effectiveKind) {
        ClipboardKind.LINK -> R.string.clipboard_card_link_subtitle
        ClipboardKind.TEXT -> R.string.clipboard_card_text_subtitle
        ClipboardKind.UNKNOWN -> R.string.clipboard_card_unknown_subtitle
    }
    val subtitle = if (previewVisible && !revealedText.isNullOrEmpty()) {
        if (effectiveKind == ClipboardKind.LINK) readableUrl(revealedText) else revealedText
    } else {
        stringResource(hiddenSubtitleRes)
    }
    val leadingIcon = if (effectiveKind == ClipboardKind.LINK) Icons.Filled.Link else Icons.Filled.ContentPaste
    val previewDesc = stringResource(
        if (previewVisible) R.string.clipboard_card_hide_desc else R.string.clipboard_card_preview_desc
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = SuggestionContentMaxWidth)
            .padding(vertical = 4.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(SuggestionRowShape)
                .clickable(onClick = onOpen)
                .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(24.dp)
            ) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.size(20.dp)
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 16.dp, end = 4.dp)
            ) {
                Text(
                    text = stringResource(titleRes),
                    color = colors.onSurface,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    color = if (previewVisible && effectiveKind == ClipboardKind.LINK) colors.primary else colors.secondaryText,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (previewVisible && !revealedText.isNullOrEmpty()) {
                IconButton(onClick = onFill) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.suggestion_fill_desc),
                        tint = colors.secondaryText,
                        modifier = Modifier
                            .size(18.dp)
                            .rotate(if (isBottom) -45f else 45f)
                    )
                }
            }

            IconButton(onClick = onTogglePreview) {
                Icon(
                    imageVector = if (previewVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                    contentDescription = previewDesc,
                    tint = if (previewVisible) colors.primary else colors.secondaryText,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    val colors = LocalModaFoxColors.current
    Text(
        text = text,
        color = colors.secondaryText,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.4.sp,
        modifier = Modifier.padding(start = 14.dp, bottom = 2.dp)
    )
}

@Composable
private fun FavoritesGrid(
    sites: List<HomeSiteTile>,
    onClick: (HomeSiteTile) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalModaFoxColors.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = SuggestionContentMaxWidth)
            .padding(vertical = 4.dp)
    ) {
        SectionHeader(stringResource(R.string.home_favorites))
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val columns = (maxWidth / 80.dp).toInt().coerceIn(4, 8)
            Column {
                sites.take(columns * 2).chunked(columns).forEach { row ->
                    Row(modifier = Modifier.fillMaxWidth()) {
                        row.forEach { site ->
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(SuggestionRowShape)
                                    .clickable { onClick(site) }
                                    .padding(vertical = 8.dp)
                            ) {
                                HomeTileVisual(
                                    tile = site,
                                    size = 44.dp,
                                    corner = 14.dp,
                                    background = colors.surfaceVariant,
                                    iconVersion = 0
                                )
                                Text(
                                    text = site.label(),
                                    color = colors.secondaryText,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 6.dp, start = 4.dp, end = 4.dp)
                                )
                            }
                        }
                        repeat(columns - row.size) { Spacer(modifier = Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SuggestionSectionCard(
    section: SuggestionSection,
    query: String,
    isBottom: Boolean,
    isIncognito: Boolean,
    display: SuggestionDisplay,
    onClick: (SuggestionItem) -> Unit,
    onFill: (SuggestionItem) -> Unit,
    onDelete: (SuggestionItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val rows = if (isBottom) section.items.asReversed() else section.items

    Column(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = SuggestionContentMaxWidth)
            .padding(vertical = 4.dp)
    ) {
        if (section.type != null) {
            SectionHeader(
                text = stringResource(
                    when (section.type) {
                        SuggestionType.FIND_IN_PAGE -> R.string.suggestion_section_find
                        SuggestionType.TAB -> R.string.suggestion_section_tabs
                        SuggestionType.BOOKMARK -> R.string.bookmarks_title
                        SuggestionType.HISTORY -> R.string.history_title
                        SuggestionType.SUGGESTION -> R.string.suggestion_section_search
                    }
                )
            )
        }
        Column(modifier = Modifier.fillMaxWidth()) {
            rows.forEach { item ->
                key(item.type, item.query, item.tabId) {
                    SuggestionRow(
                        item = item,
                        query = query,
                        isBottom = isBottom,
                        isIncognito = isIncognito,
                        display = display,
                        onClick = { onClick(item) },
                        onFill = { onFill(item) },
                        onDelete = { onDelete(item) }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SuggestionRow(
    item: SuggestionItem,
    query: String,
    isBottom: Boolean,
    isIncognito: Boolean,
    display: SuggestionDisplay,
    onClick: () -> Unit,
    onFill: () -> Unit,
    onDelete: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    val isUrl = item.type != SuggestionType.FIND_IN_PAGE && (item.query.startsWith("http://") || item.query.startsWith("https://"))
    val isTab = item.type == SuggestionType.TAB
    val readableUrl = remember(item.query) { readableUrl(item.query) }
    val hasTitle = isUrl && item.displayText != item.query
    val titleText = if (isUrl && !hasTitle) readableUrl else item.displayText
    val addressText = when {
        !hasTitle -> null
        isUrl -> domainOf(item.query).ifEmpty { readableUrl }
        else -> readableUrl
    }
    val switchLabel = stringResource(R.string.suggestion_switch_to_tab)
    val subtitle = if (isTab) listOfNotNull(switchLabel, addressText).joinToString(" · ") else addressText
    val isSearchTerm = !isUrl && (item.type == SuggestionType.SUGGESTION || item.type == SuggestionType.HISTORY)
    val favicon = if (isUrl) rememberModaFoxFavicon(item.query, isIncognito = isIncognito) else null
    val suggestionUrlDesc = stringResource(R.string.suggestion_url_desc)
    val removeLabel = stringResource(R.string.history_delete_desc)
    val fillLabel = stringResource(R.string.suggestion_fill_desc)
    var menuOpen by remember { mutableStateOf(false) }
    val canRemove = item.type == SuggestionType.HISTORY
    val isFind = item.type == SuggestionType.FIND_IN_PAGE
    val canFill = !isTab && !isFind

    var swipeOffset by remember { mutableFloatStateOf(0f) }
    var rowWidth by remember { mutableIntStateOf(0) }
    val swipeState = rememberDraggableState { delta -> swipeOffset += delta }
    val swiping = swipeOffset != 0f

    Box(modifier = Modifier.onSizeChanged { rowWidth = it.width }) {
        if (canRemove && swiping) {
            Box(
                contentAlignment = if (swipeOffset > 0f) AbsoluteAlignment.CenterLeft else AbsoluteAlignment.CenterRight,
                modifier = Modifier
                    .matchParentSize()
                    .clip(SuggestionRowShape)
                    .background(colors.colorErrorContainer)
            ) {
                Icon(
                    imageVector = Icons.Filled.DeleteOutline,
                    contentDescription = null,
                    tint = colors.colorOnErrorContainer,
                    modifier = Modifier.padding(horizontal = 20.dp).size(22.dp)
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { translationX = swipeOffset }
                .heightIn(min = 48.dp)
                .clip(SuggestionRowShape)
                .then(if (swiping) Modifier.background(colors.background) else Modifier)
                .then(
                    if (canRemove) {
                        Modifier.draggable(
                            state = swipeState,
                            orientation = Orientation.Horizontal,
                            onDragStopped = { velocity ->
                                val distance = abs(swipeOffset)
                                val dismiss = rowWidth > 0 && (distance > rowWidth * 0.4f || (abs(velocity) > 2500f && distance > rowWidth * 0.1f))
                                val target = if (dismiss) sign(swipeOffset) * rowWidth else 0f
                                animate(swipeOffset, target) { value, _ -> swipeOffset = value }
                                if (dismiss) onDelete()
                            }
                        )
                    } else Modifier
                )
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = if (canFill || canRemove) ({ menuOpen = true }) else null,
                    onLongClickLabel = if (canFill || canRemove) fillLabel else null
                )
                .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
        ) {
            Box(
                modifier = Modifier.size(24.dp),
                contentAlignment = Alignment.Center
            ) {
                if (favicon != null) {
                    val faviconBitmap = remember(favicon) { favicon.asImageBitmap() }
                    Image(
                        bitmap = faviconBitmap,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp).clip(RoundedCornerShape(4.dp))
                    )
                } else {
                    val fallbackIcon = when {
                        isFind -> Icons.Filled.FindInPage
                        isTab -> Icons.Filled.Tab
                        item.type == SuggestionType.BOOKMARK -> Icons.Filled.Bookmark
                        item.type == SuggestionType.HISTORY && !isUrl -> Icons.Filled.History
                        isUrl -> Icons.Filled.Public
                        else -> Icons.Filled.Search
                    }
                    Icon(
                        imageVector = fallbackIcon,
                        contentDescription = stringResource(R.string.suggestion_icon_desc),
                        tint = if (item.type == SuggestionType.BOOKMARK || isTab || isFind) colors.primary else colors.secondaryText,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f).padding(start = 16.dp, end = 4.dp)) {
                Text(
                    text = highlightMatch(titleText, query, boldUntyped = isSearchTerm),
                    color = colors.onSurface,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle != null) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        color = if (isTab) colors.primary else colors.secondaryText,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { contentDescription = suggestionUrlDesc }
                    )
                }
            }

            if (canFill) {
                IconButton(onClick = onFill) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = fillLabel,
                        tint = colors.secondaryText.copy(alpha = 0.7f),
                        modifier = Modifier.size(18.dp).rotate(if (isBottom) -45f else 45f)
                    )
                }
            } else {
                Spacer(modifier = Modifier.size(12.dp))
            }
        }

        DropdownMenu(
            expanded = menuOpen,
            onDismissRequest = { menuOpen = false },
            shape = PopupShape,
            containerColor = colors.popupBackground,
            border = BorderStroke(1.dp, colors.popupStroke)
        ) {
            if (canFill) {
                ListMenuItem(Icons.Filled.Edit, fillLabel, checked = false) {
                    menuOpen = false
                    onFill()
                }
            }
            if (canRemove) {
                ListMenuItem(Icons.Filled.DeleteOutline, removeLabel, checked = false) {
                    menuOpen = false
                    onDelete()
                }
            }
        }
    }
}

private data class ShortcutFaviconStyle(
    val backdrop: androidx.compose.ui.graphics.Color,
    val padded: Boolean
)

private fun resolveShortcutFaviconStyle(bitmap: android.graphics.Bitmap): ShortcutFaviconStyle {
    return runCatching {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0 || bitmap.config == android.graphics.Bitmap.Config.HARDWARE) {
            return ShortcutFaviconStyle(androidx.compose.ui.graphics.Color.White, padded = true)
        }
        var transparentCount = 0
        var opaqueCount = 0
        var lumSum = 0f
        val steps = 10
        for (i in 0 until steps) {
            val x = ((i * w + w / 2) / steps).coerceIn(0, w - 1)
            for (j in 0 until steps) {
                val y = ((j * h + h / 2) / steps).coerceIn(0, h - 1)
                val px = bitmap.getPixel(x, y)
                val alpha = android.graphics.Color.alpha(px)
                if (alpha < 32) {
                    transparentCount++
                } else if (alpha >= 128) {
                    val r = android.graphics.Color.red(px)
                    val g = android.graphics.Color.green(px)
                    val b = android.graphics.Color.blue(px)
                    lumSum += (0.299f * r + 0.587f * g + 0.114f * b) / 255f
                    opaqueCount++
                }
            }
        }
        if (opaqueCount == 0) {
            return ShortcutFaviconStyle(androidx.compose.ui.graphics.Color.White, padded = true)
        }
        val avgLum = lumSum / opaqueCount
        val hasTransparency = transparentCount > 0
        val backdrop = when {
            hasTransparency && avgLum > 0.72f -> androidx.compose.ui.graphics.Color(0xFF24292F)
            hasTransparency -> androidx.compose.ui.graphics.Color.White
            else -> androidx.compose.ui.graphics.Color.Transparent
        }
        ShortcutFaviconStyle(backdrop = backdrop, padded = hasTransparency)
    }.getOrElse { ShortcutFaviconStyle(androidx.compose.ui.graphics.Color.White, padded = true) }
}

@Composable
private fun ShortcutIcon(shortcut: SearchShortcut, size: Dp) {
    val colors = LocalModaFoxColors.current
    val homeUrl = remember(shortcut.searchUrlTemplate) { shortcut.homeUrl() }
    val favicon = rememberModaFoxFavicon(homeUrl)
    val badgeColor = remember(shortcut.id, colors.primary) {
        when (shortcut.id) {
            "builtin_b" -> androidx.compose.ui.graphics.Color(0xFFFB542B)
            "builtin_g" -> androidx.compose.ui.graphics.Color(0xFF4285F4)
            "builtin_ddg" -> androidx.compose.ui.graphics.Color(0xFFDE5833)
            "builtin_e" -> androidx.compose.ui.graphics.Color(0xFF368E45)
            "builtin_w" -> androidx.compose.ui.graphics.Color(0xFF54595D)
            "builtin_gh" -> androidx.compose.ui.graphics.Color(0xFF24292F)
            "builtin_yt" -> androidx.compose.ui.graphics.Color(0xFFFF0033)
            else -> colors.primary
        }
    }
    val faviconStyle = remember(favicon) { favicon?.let(::resolveShortcutFaviconStyle) }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(faviconStyle?.backdrop ?: badgeColor)
    ) {
        if (favicon != null && faviconStyle != null) {
            Image(
                bitmap = favicon.asImageBitmap(),
                contentDescription = null,
                contentScale = if (faviconStyle.padded) {
                    androidx.compose.ui.layout.ContentScale.Fit
                } else {
                    androidx.compose.ui.layout.ContentScale.Crop
                },
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (faviconStyle.padded) Modifier.padding(2.dp) else Modifier)
                    .clip(CircleShape)
            )
        } else {
            val initial = shortcut.name.firstOrNull()?.uppercaseChar()?.toString() ?: "@"
            Text(
                text = initial,
                color = androidx.compose.ui.graphics.Color.White,
                fontSize = (size.value * 0.5f).sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun ShortcutSuggestionsBar(
    shortcuts: List<SearchShortcut>,
    onSelect: (SearchShortcut) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalModaFoxColors.current
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = SuggestionContentMaxWidth)
    ) {
        items(shortcuts, key = { it.id }) { shortcut ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .height(38.dp)
                    .clip(CircleShape)
                    .background(colors.surfaceVariant)
                    .clickable { onSelect(shortcut) }
                    .padding(start = 7.dp, end = 12.dp)
            ) {
                ShortcutIcon(shortcut, 24.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = shortcut.name,
                    color = colors.onSurface,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = shortcut.keyword,
                    color = colors.secondaryText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    }
}

private fun readableUrl(url: String): String =
    if (url.startsWith("file:///", ignoreCase = true)) {
        "Local · ${url.substring(8)}"
    } else {
        url.removePrefix("https://").removePrefix("http://").removePrefix("www.").removeSuffix("/")
    }

private fun domainOf(url: String): String =
    runCatching { android.net.Uri.parse(url).host.orEmpty().removePrefix("www.") }.getOrDefault("")

@Composable
private fun highlightMatch(text: String, query: String, boldUntyped: Boolean): AnnotatedString {
    val colors = LocalModaFoxColors.current
    return remember(text, query, boldUntyped, colors.onSurface) {
        val start = if (query.isEmpty()) -1 else text.indexOf(query, ignoreCase = true)
        val bold = SpanStyle(fontWeight = FontWeight.SemiBold, color = colors.onSurface)
        buildAnnotatedString {
            when {
                start < 0 -> append(text)
                boldUntyped -> {
                    withStyle(bold) { append(text.substring(0, start)) }
                    append(text.substring(start, start + query.length))
                    withStyle(bold) { append(text.substring(start + query.length)) }
                }
                else -> {
                    append(text.substring(0, start))
                    withStyle(bold) { append(text.substring(start, start + query.length)) }
                    append(text.substring(start + query.length))
                }
            }
        }
    }
}
