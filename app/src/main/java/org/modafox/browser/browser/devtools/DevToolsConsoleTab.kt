package org.modafox.browser.browser.devtools

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.modafox.browser.R
import org.modafox.browser.ui.rememberSyncedTextFieldState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val ReplSnippets = listOf("\$0", "\$_", "document.title", "document.querySelector('')", "JSON.stringify(\$0)")
private val ReplCompletions = listOf(
    "document.title",
    "document.body",
    "document.head",
    "document.cookie",
    "document.querySelector('')",
    "document.querySelectorAll('')",
    "window.location.href",
    "localStorage",
    "sessionStorage",
    "navigator.userAgent",
    "performance.now()",
    "console.clear()",
    "JSON.stringify(\$0)"
)

@Composable
internal fun DevToolsConsoleTab(
    state: DevToolsUiState,
    theme: DevToolsTheme,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var replInput by remember { mutableStateOf("") }
    var historyIdx by remember { mutableIntStateOf(-1) }
    val listState = rememberLazyListState()

    val errorCount = remember(state.consoleEntries) {
        state.consoleEntries.count { it.level == ConsoleLevel.ERROR || it.level == ConsoleLevel.EVAL_ERR }
    }
    val warnCount = remember(state.consoleEntries) {
        state.consoleEntries.count { it.level == ConsoleLevel.WARN }
    }

    val filtered = remember(state.consoleEntries, state.consoleFilterText, state.consoleLevelFilter) {
        val q = state.consoleFilterText.trim()
        state.consoleEntries.filter { entry ->
            val levelOk = when (state.consoleLevelFilter) {
                null -> true
                ConsoleLevel.ERROR -> entry.level == ConsoleLevel.ERROR || entry.level == ConsoleLevel.EVAL_ERR
                ConsoleLevel.WARN -> entry.level == ConsoleLevel.WARN
                ConsoleLevel.INFO -> entry.level == ConsoleLevel.INFO
                ConsoleLevel.LOG -> entry.level == ConsoleLevel.LOG ||
                    entry.level == ConsoleLevel.EVAL_IN || entry.level == ConsoleLevel.EVAL_OUT
                else -> entry.level == state.consoleLevelFilter
            }
            if (!levelOk) return@filter false
            if (q.isEmpty()) true
            else entry.args.any { it.preview.contains(q, ignoreCase = true) } ||
                entry.source.contains(q, ignoreCase = true)
        }
    }

    LaunchedEffect(filtered.size) {
        if (filtered.isNotEmpty()) {
            listState.scrollToItem(filtered.lastIndex)
        }
    }

    fun submitRepl() {
        if (replInput.isNotBlank()) {
            DevToolsController.runRepl(replInput)
            replInput = ""
            historyIdx = -1
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Filter + Controls Bar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(theme.cardSurface.copy(alpha = 0.65f))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                DevToolsSearchField(
                    value = state.consoleFilterText,
                    onValueChange = { DevToolsController.setConsoleFilter(it) },
                    placeholder = stringResource(R.string.devtools_filter_hint),
                    theme = theme,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = {
                        if (filtered.isEmpty()) return@IconButton
                        val logText = NetworkEntry.formatConsoleLogExport(filtered, state.redactSecrets)
                        if (logText.length > 120_000) {
                            copyDevToolsText(context, logText)
                        } else {
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, logText)
                            }
                            runCatching {
                                context.startActivity(Intent.createChooser(intent, "Console").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }.onFailure {
                                copyDevToolsText(context, logText)
                            }
                        }
                    },
                    modifier = Modifier.size(30.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Share,
                        contentDescription = stringResource(R.string.devtools_export_log),
                        tint = theme.colors.iconTint,
                        modifier = Modifier.size(16.dp)
                    )
                }
                IconButton(
                    onClick = { DevToolsController.clearConsole() },
                    modifier = Modifier.size(30.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.DeleteSweep,
                        contentDescription = stringResource(R.string.devtools_clear),
                        tint = theme.colors.iconTint,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                DevToolsFilterChip(
                    label = "${stringResource(R.string.devtools_filter_all)} (${state.consoleEntries.size})",
                    selected = state.consoleLevelFilter == null,
                    theme = theme,
                    onClick = { DevToolsController.setConsoleLevelFilter(null) }
                )
                DevToolsFilterChip(
                    label = if (errorCount > 0) "${stringResource(R.string.devtools_filter_errors)} ($errorCount)"
                    else stringResource(R.string.devtools_filter_errors),
                    selected = state.consoleLevelFilter == ConsoleLevel.ERROR,
                    theme = theme,
                    accentOverride = theme.colors.colorError,
                    onClick = {
                        DevToolsController.setConsoleLevelFilter(
                            if (state.consoleLevelFilter == ConsoleLevel.ERROR) null else ConsoleLevel.ERROR
                        )
                    }
                )
                DevToolsFilterChip(
                    label = if (warnCount > 0) "${stringResource(R.string.devtools_filter_warnings)} ($warnCount)"
                    else stringResource(R.string.devtools_filter_warnings),
                    selected = state.consoleLevelFilter == ConsoleLevel.WARN,
                    theme = theme,
                    accentOverride = theme.warning,
                    onClick = {
                        DevToolsController.setConsoleLevelFilter(
                            if (state.consoleLevelFilter == ConsoleLevel.WARN) null else ConsoleLevel.WARN
                        )
                    }
                )
                DevToolsFilterChip(
                    label = stringResource(R.string.devtools_filter_info),
                    selected = state.consoleLevelFilter == ConsoleLevel.INFO,
                    theme = theme,
                    onClick = {
                        DevToolsController.setConsoleLevelFilter(
                            if (state.consoleLevelFilter == ConsoleLevel.INFO) null else ConsoleLevel.INFO
                        )
                    }
                )
                DevToolsFilterChip(
                    label = stringResource(R.string.devtools_filter_logs),
                    selected = state.consoleLevelFilter == ConsoleLevel.LOG,
                    theme = theme,
                    onClick = {
                        DevToolsController.setConsoleLevelFilter(
                            if (state.consoleLevelFilter == ConsoleLevel.LOG) null else ConsoleLevel.LOG
                        )
                    }
                )
                DevToolsFilterChip(
                    label = stringResource(R.string.devtools_timestamps),
                    selected = state.consoleShowTimestamps,
                    theme = theme,
                    onClick = { DevToolsController.toggleConsoleTimestamps() }
                )
                DevToolsFilterChip(
                    label = stringResource(R.string.devtools_preserve_log),
                    selected = state.preserveLog,
                    theme = theme,
                    onClick = { DevToolsController.setPreserveLog(!state.preserveLog) }
                )
            }
        }

        HorizontalDivider(thickness = 0.6.dp, color = theme.colors.divider)

        // Log stream
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            if (filtered.isEmpty()) {
                item(key = "empty", contentType = "empty") {
                    DevToolsEmptyState(
                        icon = Icons.Filled.Terminal,
                        message = stringResource(R.string.devtools_console_empty),
                        theme = theme
                    )
                }
            } else {
                items(filtered, key = { it.id }, contentType = { "console_row" }) { entry ->
                    ConsoleEntryRow(
                        entry = entry,
                        showTimestamp = state.consoleShowTimestamps,
                        theme = theme,
                        onCopy = { text -> copyDevToolsText(context, text) }
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = theme.colors.divider.copy(alpha = 0.45f))
                }
            }
        }

        HorizontalDivider(thickness = 0.7.dp, color = theme.colors.divider)

        // Quick-insert chips + Interactive REPL bar
        val suggestions = remember(replInput, state.replHistory) {
            val q = replInput.trim()
            if (q.isEmpty()) ReplSnippets
            else (ReplCompletions + state.replHistory)
                .distinct()
                .filter { it.contains(q, ignoreCase = true) && it != q }
                .take(8)
        }
        if (suggestions.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(theme.cardSurface.copy(alpha = 0.55f))
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                suggestions.forEach { snippet ->
                    Text(
                        text = snippet,
                        fontSize = 10.5.sp,
                        fontFamily = FontFamily.Monospace,
                        color = theme.accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(theme.accent.copy(alpha = 0.11f))
                            .clickable {
                                replInput = if (replInput.trim().isEmpty()) snippet
                                else if (snippet.startsWith(replInput.trim(), ignoreCase = true)) snippet
                                else "$replInput $snippet"
                            }
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
            }
        }

        val replState = rememberSyncedTextFieldState(replInput) { replInput = it }
        val replView = LocalView.current
        val replKeyboard = LocalSoftwareKeyboardController.current
        val replFocusRequester = remember { FocusRequester() }
        val replTapSource = remember { MutableInteractionSource() }
        var replFocused by remember { mutableStateOf(false) }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(theme.cardSurface)
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(theme.inputSurface)
                    .border(
                        width = if (replFocused) 1.dp else 0.8.dp,
                        color = if (replFocused) theme.accent else theme.colors.divider.copy(alpha = 0.6f),
                        shape = RoundedCornerShape(12.dp)
                    )
                    .clickable(interactionSource = replTapSource, indication = null) {
                        releaseWebViewFocusAndShowIme(replView, replKeyboard, replFocusRequester)
                    }
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "›",
                    fontSize = 15.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = theme.accent
                )
                BasicTextField(
                    state = replState,
                    lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 3),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    onKeyboardAction = KeyboardActionHandler { submitRepl() },
                    textStyle = TextStyle(color = theme.colors.onSurface, fontSize = 12.sp, fontFamily = FontFamily.Monospace),
                    cursorBrush = SolidColor(theme.accent),
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(replFocusRequester)
                        .onFocusChanged {
                            val gained = it.isFocused && !replFocused
                            replFocused = it.isFocused
                            if (gained) releaseWebViewFocusAndShowIme(replView, replKeyboard)
                        },
                    decorator = TextFieldDecorator { innerTextField ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (replState.text.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.devtools_repl_hint),
                                    fontSize = 11.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = theme.colors.secondaryText
                                )
                            }
                            innerTextField()
                        }
                    }
                )
            }

            if (state.replHistory.isNotEmpty()) {
                IconButton(
                    onClick = {
                        val nextIdx = (historyIdx + 1).coerceAtMost(state.replHistory.lastIndex)
                        historyIdx = nextIdx
                        replInput = state.replHistory[nextIdx]
                    },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(Icons.Filled.KeyboardArrowUp, contentDescription = null, tint = theme.colors.iconTint, modifier = Modifier.size(16.dp))
                }
                IconButton(
                    onClick = {
                        if (historyIdx <= 0) {
                            historyIdx = -1
                            replInput = ""
                        } else {
                            historyIdx--
                            replInput = state.replHistory[historyIdx]
                        }
                    },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = theme.colors.iconTint, modifier = Modifier.size(16.dp))
                }
            }

            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(if (replInput.isNotBlank()) theme.accent else theme.accent.copy(alpha = 0.14f))
                    .clickable(enabled = replInput.isNotBlank()) { submitRepl() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Send,
                    contentDescription = stringResource(R.string.devtools_run),
                    tint = if (replInput.isNotBlank()) theme.onAccent else theme.accent,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
}

@Composable
private fun ConsoleEntryRow(
    entry: ConsoleEntry,
    showTimestamp: Boolean,
    theme: DevToolsTheme,
    onCopy: (String) -> Unit
) {
    var showStack by remember { mutableStateOf(false) }

    val rowBg = when (entry.level) {
        ConsoleLevel.ERROR, ConsoleLevel.EVAL_ERR -> theme.colors.colorErrorContainer.copy(alpha = 0.24f)
        ConsoleLevel.WARN -> theme.warning.copy(alpha = 0.10f)
        else -> Color.Transparent
    }
    val accent = when (entry.level) {
        ConsoleLevel.ERROR, ConsoleLevel.EVAL_ERR -> theme.colors.colorError
        ConsoleLevel.WARN -> theme.warning
        ConsoleLevel.EVAL_IN, ConsoleLevel.INFO -> theme.accent
        else -> theme.colors.secondaryText
    }

    val timeLabel = remember(entry.id) {
        SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date(entry.timestampMs))
    }
    val groupIndent = (entry.groupDepth.coerceIn(0, 6) * 14).dp

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBg)
            .padding(start = 4.dp + groupIndent, end = 10.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.Top
    ) {
        // Subtle severity indicator bar
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(16.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(if (entry.level == ConsoleLevel.LOG) Color.Transparent else accent)
        )

        Spacer(modifier = Modifier.width(6.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                when (entry.level) {
                    ConsoleLevel.ERROR, ConsoleLevel.EVAL_ERR -> Icon(
                        Icons.Filled.Error, contentDescription = null, tint = accent, modifier = Modifier.size(14.dp).padding(top = 2.dp)
                    )
                    ConsoleLevel.WARN -> Icon(
                        Icons.Filled.Warning, contentDescription = null, tint = accent, modifier = Modifier.size(14.dp).padding(top = 2.dp)
                    )
                    ConsoleLevel.EVAL_IN -> Text("›", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = accent, fontSize = 13.sp)
                    ConsoleLevel.EVAL_OUT -> Text("‹", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = accent, fontSize = 13.sp)
                    else -> Spacer(modifier = Modifier.width(12.dp))
                }

                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    if (showTimestamp) {
                        Text(
                            text = timeLabel,
                            fontSize = 9.5.sp,
                            fontFamily = FontFamily.Monospace,
                            color = theme.colors.secondaryText.copy(alpha = 0.75f)
                        )
                    }
                    if (entry.isGroupHeader) {
                        val label = entry.args.joinToString(" ") { it.preview }.ifEmpty { "Group" }
                        Text(
                            text = "▾ $label",
                            fontSize = 11.5.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            color = theme.accent
                        )
                    } else if (entry.tableData != null) {
                        ConsoleTableCard(entry.tableData, theme)
                    } else {
                        entry.args.forEachIndexed { idx, arg ->
                            InspectableValueNode(
                                entryId = entry.id,
                                argIndex = idx,
                                path = emptyList(),
                                label = null,
                                value = arg,
                                depth = 0,
                                theme = theme,
                                defaultTextColor = if (entry.level == ConsoleLevel.ERROR || entry.level == ConsoleLevel.EVAL_ERR) theme.colors.colorError else theme.colors.onSurface
                            )
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        text = entry.source.ifEmpty { timeLabel },
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = theme.colors.secondaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Icon(
                        imageVector = Icons.Filled.ContentCopy,
                        contentDescription = stringResource(R.string.action_copy),
                        tint = theme.colors.secondaryText.copy(alpha = 0.7f),
                        modifier = Modifier
                            .size(13.dp)
                            .clickable {
                                val text = entry.args.joinToString(" ") { it.preview } +
                                    if (entry.stack.isNotEmpty()) "\n${entry.stack}" else ""
                                onCopy(text)
                            }
                    )
                }
            }

            val combinedStack = entry.stack.ifEmpty { entry.args.firstOrNull { it.stack.isNotEmpty() }?.stack.orEmpty() }
            if (combinedStack.isNotEmpty()) {
                Text(
                    text = if (showStack) stringResource(R.string.devtools_hide_stack) else stringResource(R.string.devtools_show_stack),
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = theme.accent,
                    modifier = Modifier
                        .padding(start = 18.dp, top = 3.dp)
                        .clickable { showStack = !showStack }
                )
                if (showStack) {
                    Text(
                        text = combinedStack,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = theme.colors.secondaryText,
                        modifier = Modifier
                            .padding(start = 18.dp, top = 3.dp)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(theme.cardSurface.copy(alpha = 0.7f))
                            .padding(8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun InspectableValueNode(
    entryId: Long,
    argIndex: Int,
    path: List<String>,
    label: String?,
    value: InspectableValue,
    depth: Int,
    theme: DevToolsTheme,
    defaultTextColor: Color
) {
    val expandable = value.objectId > 0
    val indent = (depth * 12).dp

    val valueColor = when (value.type) {
        "str" -> theme.success
        "num", "bool", "big" -> theme.accent
        "null", "undef" -> theme.colors.secondaryText
        "err" -> theme.colors.colorError
        "el" -> theme.syntaxElement
        else -> defaultTextColor
    }

    Column(modifier = Modifier.padding(start = indent)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .then(
                    when {
                        expandable -> Modifier.clickable {
                            DevToolsController.toggleExpandObject(entryId, argIndex, path, value.objectId)
                        }
                        value.nodeId > 0 -> Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(theme.syntaxElement.copy(alpha = 0.12f))
                            .clickable { DevToolsController.selectDomNode(value.nodeId, jumpToElements = true) }
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                        else -> Modifier
                    }
                )
        ) {
            if (expandable) {
                Icon(
                    imageVector = if (value.isExpanded) Icons.Filled.KeyboardArrowDown else Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = theme.colors.secondaryText,
                    modifier = Modifier.size(14.dp)
                )
            }
            if (label != null) {
                Text(
                    text = "$label: ",
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = theme.colors.secondaryText
                )
            }
            Text(
                text = value.preview,
                fontSize = 11.5.sp,
                fontFamily = FontFamily.Monospace,
                color = valueColor
            )
        }

        if (value.isExpanded && value.children != null) {
            value.children.forEach { prop ->
                InspectableValueNode(
                    entryId = entryId,
                    argIndex = argIndex,
                    path = path + prop.key,
                    label = prop.key,
                    value = prop.value,
                    depth = depth + 1,
                    theme = theme,
                    defaultTextColor = defaultTextColor
                )
            }
        }
    }
}

@Composable
private fun ConsoleTableCard(table: ConsoleTableData, theme: DevToolsTheme) {
    val hScroll = rememberScrollState()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(theme.cardSurface.copy(alpha = 0.85f))
            .border(0.6.dp, theme.colors.divider.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
            .horizontalScroll(hScroll)
    ) {
        Row(
            modifier = Modifier
                .background(theme.accent.copy(alpha = 0.12f))
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            table.columns.forEach { col ->
                Text(
                    text = col,
                    fontSize = 10.5.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    color = theme.accent,
                    modifier = Modifier.width(96.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        table.rows.forEachIndexed { rIdx, row ->
            Row(
                modifier = Modifier
                    .background(if (rIdx % 2 == 1) theme.inputSurface.copy(alpha = 0.35f) else Color.Transparent)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                row.forEach { cell ->
                    Text(
                        text = cell,
                        fontSize = 10.5.sp,
                        fontFamily = FontFamily.Monospace,
                        color = theme.colors.onSurface,
                        modifier = Modifier.width(96.dp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
