package org.modafox.browser.browser.devtools

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.modafox.browser.R
import org.modafox.browser.ui.theme.LocalModaFoxColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun DevToolsConsoleTab(
    state: DevToolsUiState,
    modifier: Modifier = Modifier
) {
    val colors = LocalModaFoxColors.current
    val context = LocalContext.current
    var replInput by remember { mutableStateOf("") }
    var historyIdx by remember { mutableIntStateOf(-1) }
    val listState = rememberLazyListState()

    val filtered = remember(state.consoleEntries, state.consoleFilterText, state.consoleLevelFilter) {
        val q = state.consoleFilterText.trim()
        state.consoleEntries.filter { entry ->
            val levelOk = when (state.consoleLevelFilter) {
                null -> true
                ConsoleLevel.ERROR -> entry.level == ConsoleLevel.ERROR || entry.level == ConsoleLevel.EVAL_ERR
                ConsoleLevel.WARN -> entry.level == ConsoleLevel.WARN
                ConsoleLevel.LOG -> entry.level == ConsoleLevel.LOG || entry.level == ConsoleLevel.INFO ||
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

    Column(modifier = modifier.fillMaxSize()) {
        // Filter + Controls Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.cardBackground.copy(alpha = 0.6f))
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(6.dp))
                    .background(colors.background)
                    .border(0.8.dp, colors.divider, RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 5.dp)
            ) {
                if (state.consoleFilterText.isEmpty()) {
                    Text(
                        text = stringResource(R.string.devtools_filter_hint),
                        fontSize = 11.sp,
                        color = colors.secondaryText
                    )
                }
                BasicTextField(
                    value = state.consoleFilterText,
                    onValueChange = { DevToolsController.setConsoleFilter(it) },
                    singleLine = true,
                    textStyle = TextStyle(color = colors.onSurface, fontSize = 11.sp, fontFamily = FontFamily.Monospace),
                    cursorBrush = SolidColor(colors.primary),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChipButton(
                    label = stringResource(R.string.devtools_filter_all),
                    selected = state.consoleLevelFilter == null,
                    onClick = { DevToolsController.setConsoleLevelFilter(null) }
                )
                FilterChipButton(
                    label = stringResource(R.string.devtools_filter_errors),
                    selected = state.consoleLevelFilter == ConsoleLevel.ERROR,
                    onClick = {
                        DevToolsController.setConsoleLevelFilter(
                            if (state.consoleLevelFilter == ConsoleLevel.ERROR) null else ConsoleLevel.ERROR
                        )
                    }
                )
                FilterChipButton(
                    label = stringResource(R.string.devtools_filter_warnings),
                    selected = state.consoleLevelFilter == ConsoleLevel.WARN,
                    onClick = {
                        DevToolsController.setConsoleLevelFilter(
                            if (state.consoleLevelFilter == ConsoleLevel.WARN) null else ConsoleLevel.WARN
                        )
                    }
                )
                FilterChipButton(
                    label = stringResource(R.string.devtools_preserve_log),
                    selected = state.preserveLog,
                    onClick = { DevToolsController.setPreserveLog(!state.preserveLog) }
                )
            }

            IconButton(
                onClick = { DevToolsController.clearConsole() },
                modifier = Modifier.size(28.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.DeleteSweep,
                    contentDescription = stringResource(R.string.devtools_clear),
                    tint = colors.iconTint,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        HorizontalDivider(thickness = 0.6.dp, color = colors.divider)

        // Log stream
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            if (filtered.isEmpty()) {
                item(key = "empty") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.devtools_console_empty),
                            fontSize = 12.sp,
                            color = colors.secondaryText
                        )
                    }
                }
            } else {
                items(filtered, key = { it.id }) { entry ->
                    ConsoleEntryRow(
                        entry = entry,
                        onCopy = { text -> copyDevToolsText(context, text) }
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = colors.divider.copy(alpha = 0.45f))
                }
            }
        }

        HorizontalDivider(thickness = 0.8.dp, color = colors.divider)

        // Quick-insert chips + Interactive REPL bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.cardBackground.copy(alpha = 0.5f))
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf("\$0", "\$_", "document.title", "document.querySelector('')", "JSON.stringify(\$0)").forEach { snippet ->
                Text(
                    text = snippet,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = colors.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(colors.primary.copy(alpha = 0.1f))
                        .clickable {
                            replInput = if (replInput.isEmpty()) snippet else "$replInput $snippet"
                        }
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.cardBackground)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "›",
                fontSize = 16.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                color = colors.primary
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            ) {
                if (replInput.isEmpty()) {
                    Text(
                        text = stringResource(R.string.devtools_repl_hint),
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        color = colors.secondaryText
                    )
                }
                BasicTextField(
                    value = replInput,
                    onValueChange = { replInput = it },
                    maxLines = 3,
                    textStyle = TextStyle(color = colors.onSurface, fontSize = 12.sp, fontFamily = FontFamily.Monospace),
                    cursorBrush = SolidColor(colors.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = {
                        if (replInput.isNotBlank()) {
                            DevToolsController.runRepl(replInput)
                            replInput = ""
                            historyIdx = -1
                        }
                    }),
                    modifier = Modifier.fillMaxWidth()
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
                    Icon(Icons.Filled.KeyboardArrowUp, contentDescription = null, tint = colors.iconTint, modifier = Modifier.size(16.dp))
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
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = colors.iconTint, modifier = Modifier.size(16.dp))
                }
            }

            IconButton(
                onClick = {
                    if (replInput.isNotBlank()) {
                        DevToolsController.runRepl(replInput)
                        replInput = ""
                        historyIdx = -1
                    }
                },
                modifier = Modifier.size(30.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Send,
                    contentDescription = stringResource(R.string.devtools_run),
                    tint = colors.primary,
                    modifier = Modifier.size(17.dp)
                )
            }
        }
    }
}

@Composable
private fun ConsoleEntryRow(
    entry: ConsoleEntry,
    onCopy: (String) -> Unit
) {
    val colors = LocalModaFoxColors.current
    val warnAmber = Color(0xFFF59E0B)
    var showStack by remember { mutableStateOf(false) }

    val rowBg = when (entry.level) {
        ConsoleLevel.ERROR, ConsoleLevel.EVAL_ERR -> colors.colorErrorContainer.copy(alpha = 0.28f)
        ConsoleLevel.WARN -> warnAmber.copy(alpha = 0.12f)
        else -> Color.Transparent
    }
    val accent = when (entry.level) {
        ConsoleLevel.ERROR, ConsoleLevel.EVAL_ERR -> colors.colorError
        ConsoleLevel.WARN -> warnAmber
        ConsoleLevel.EVAL_IN, ConsoleLevel.INFO -> colors.primary
        else -> colors.secondaryText
    }

    val timeLabel = remember(entry.timestampMs) {
        SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(entry.timestampMs))
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBg)
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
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

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                entry.args.forEachIndexed { idx, arg ->
                    InspectableValueNode(
                        entryId = entry.id,
                        argIndex = idx,
                        path = emptyList(),
                        label = null,
                        value = arg,
                        depth = 0,
                        defaultTextColor = if (entry.level == ConsoleLevel.ERROR || entry.level == ConsoleLevel.EVAL_ERR) colors.colorError else colors.onSurface
                    )
                }
            }

            Column(horizontalAlignment = Alignment.End) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = entry.source.ifEmpty { timeLabel },
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = colors.secondaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Icon(
                        imageVector = Icons.Filled.ContentCopy,
                        contentDescription = stringResource(R.string.action_copy),
                        tint = colors.secondaryText.copy(alpha = 0.7f),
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
        }

        val combinedStack = entry.stack.ifEmpty { entry.args.firstOrNull { it.stack.isNotEmpty() }?.stack.orEmpty() }
        if (combinedStack.isNotEmpty()) {
            Text(
                text = if (showStack) stringResource(R.string.devtools_hide_stack) else stringResource(R.string.devtools_show_stack),
                fontSize = 10.sp,
                color = colors.primary,
                modifier = Modifier
                    .padding(start = 18.dp, top = 2.dp)
                    .clickable { showStack = !showStack }
            )
            if (showStack) {
                Text(
                    text = combinedStack,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = colors.secondaryText,
                    modifier = Modifier
                        .padding(start = 18.dp, top = 2.dp)
                        .fillMaxWidth()
                )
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
    defaultTextColor: Color
) {
    val colors = LocalModaFoxColors.current
    val expandable = value.objectId > 0
    val indent = (depth * 12).dp

    val valueColor = when (value.type) {
        "str" -> if (colors.isLight) Color(0xFF0B6E4F) else Color(0xFF86EFAC)
        "num", "bool", "big" -> colors.primary
        "null", "undef" -> colors.secondaryText
        "err" -> colors.colorError
        "el" -> if (colors.isLight) Color(0xFF7C3AED) else Color(0xFFC4B5FD)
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
                        value.nodeId > 0 -> Modifier.clickable {
                            DevToolsController.selectDomNode(value.nodeId, jumpToElements = true)
                        }
                        else -> Modifier
                    }
                )
        ) {
            if (expandable) {
                Icon(
                    imageVector = if (value.isExpanded) Icons.Filled.KeyboardArrowDown else Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = colors.secondaryText,
                    modifier = Modifier.size(14.dp)
                )
            }
            if (label != null) {
                Text(
                    text = "$label: ",
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = colors.secondaryText
                )
            }
            Text(
                text = value.preview,
                fontSize = 11.sp,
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
                    defaultTextColor = defaultTextColor
                )
            }
        }
    }
}

@Composable
internal fun FilterChipButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (selected) colors.primary.copy(alpha = 0.16f) else colors.background)
            .border(
                width = 0.8.dp,
                color = if (selected) colors.primary else colors.divider,
                shape = RoundedCornerShape(6.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 4.dp)
    ) {
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) colors.primary else colors.secondaryText
        )
    }
}

internal fun copyDevToolsText(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("DevTools", text))
    Toast.makeText(context, R.string.about_copied, Toast.LENGTH_SHORT).show()
}
