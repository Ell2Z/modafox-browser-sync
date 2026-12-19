package org.modafox.browser.browser.devtools

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import org.modafox.browser.R

private val SourceTypeChips = listOf(
    SourceFilterType.ALL to "All",
    SourceFilterType.DOC to "Doc",
    SourceFilterType.JS to "JS",
    SourceFilterType.CSS to "CSS",
    SourceFilterType.OTHER to "Other"
)

private val JsKeywordRegex = Regex(
    "\\b(const|let|var|function|return|if|else|for|while|do|switch|case|break|continue|new|this|class|extends|import|export|from|async|await|try|catch|finally|throw|typeof|instanceof|in|of|true|false|null|undefined)\\b"
)
private val StringRegex = Regex("(\"([^\"\\\\]|\\\\.)*\"|'([^'\\\\]|\\\\.)*'|`[^`]*`)")
private val CommentRegex = Regex("(//.*$|/\\*.*?\\*/)")
private val NumberRegex = Regex("\\b\\d+(?:\\.\\d+)?\\b")
private val TagRegex = Regex("</?[A-Za-z][A-Za-z0-9-]*|/?>")

@Composable
internal fun DevToolsSourcesTab(
    state: DevToolsUiState,
    theme: DevToolsTheme,
    modifier: Modifier = Modifier
) {
    val selectedUrl = state.selectedSourceUrl
    if (selectedUrl != null) {
        BackHandler(enabled = true) { DevToolsController.closeSource() }
        SourceViewerPanel(
            url = selectedUrl,
            content = state.sourceContent,
            contentType = state.sourceContentType,
            loading = state.sourceLoading,
            truncated = state.sourceTruncated,
            pretty = state.sourcePretty,
            searchQuery = state.sourceSearchQuery,
            theme = theme,
            onBack = { DevToolsController.closeSource() },
            modifier = modifier
        )
        return
    }

    val filtered = remember(state.sources, state.sourcesFilterType, state.sourcesFilterText) {
        val q = state.sourcesFilterText.trim()
        state.sources.filter { item ->
            item.matchesType(state.sourcesFilterType) &&
                (q.isEmpty() || item.url.contains(q, ignoreCase = true))
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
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
                    value = state.sourcesFilterText,
                    onValueChange = { DevToolsController.setSourcesFilter(text = it) },
                    placeholder = stringResource(R.string.devtools_filter_hint),
                    theme = theme,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = { DevToolsController.refreshSources() },
                    modifier = Modifier.size(30.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = stringResource(R.string.refresh),
                        tint = theme.colors.iconTint,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                SourceTypeChips.forEach { (type, label) ->
                    DevToolsFilterChip(
                        label = label,
                        selected = state.sourcesFilterType == type,
                        theme = theme,
                        onClick = { DevToolsController.setSourcesFilter(type = type) }
                    )
                }
            }
        }

        HorizontalDivider(thickness = 0.6.dp, color = theme.colors.divider)

        LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (filtered.isEmpty()) {
                item(key = "src_empty", contentType = "empty") {
                    DevToolsEmptyState(
                        icon = Icons.Filled.Description,
                        message = stringResource(R.string.devtools_sources_empty),
                        theme = theme
                    ) {
                        DevToolsFilterChip(
                            label = stringResource(R.string.refresh),
                            selected = true,
                            theme = theme,
                            onClick = { DevToolsController.refreshSources() }
                        )
                    }
                }
            } else {
                items(filtered, key = { it.url }, contentType = { "source_row" }) { item ->
                    SourceRow(
                        item = item,
                        theme = theme,
                        onClick = { DevToolsController.openSource(item.url) }
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = theme.colors.divider.copy(alpha = 0.45f))
                }
            }
        }
    }
}

@Composable
private fun SourceRow(
    item: SourceFileItem,
    theme: DevToolsTheme,
    onClick: () -> Unit
) {
    val typeColor = when (item.resourceType) {
        "script" -> theme.warning
        "stylesheet" -> theme.syntaxTag
        "document", "sub_frame" -> theme.accent
        else -> theme.colors.secondaryText
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(5.dp))
                .background(typeColor.copy(alpha = 0.14f))
                .padding(horizontal = 6.dp, vertical = 2.dp)
        ) {
            Text(
                text = when (item.resourceType) {
                    "script" -> "JS"
                    "stylesheet" -> "CSS"
                    "document", "sub_frame" -> "DOC"
                    "xhr", "fetch" -> "XHR"
                    else -> "OTH"
                },
                fontSize = 9.5.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                color = typeColor
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = item.displayName(),
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                color = theme.colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val meta = buildList {
                val host = item.displayHost()
                if (host.isNotEmpty()) add(host)
                if (item.sizeBytes > 0L) add(formatSourceSize(item.sizeBytes))
                if (item.durationMs > 0L) add("${item.durationMs} ms")
            }.joinToString(" · ")
            if (meta.isNotEmpty()) {
                Text(
                    text = meta,
                    fontSize = 10.sp,
                    color = theme.colors.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun SourceViewerPanel(
    url: String,
    content: String,
    contentType: String,
    loading: Boolean,
    truncated: Boolean,
    pretty: Boolean,
    searchQuery: String,
    theme: DevToolsTheme,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val displayTitle = remember(url) { SourceFileItem(url, "other").displayName() }
    val displayText = remember(content, contentType, pretty) {
        if (pretty) prettyPrintSource(content, contentType, url) else content
    }
    val lines = remember(displayText) {
        if (displayText.isEmpty()) emptyList() else displayText.split('\n').take(2000)
    }
    val q = searchQuery.trim()
    val matchCount = remember(lines, q) {
        if (q.isEmpty()) 0 else lines.count { it.contains(q, ignoreCase = true) }
    }
    val isMarkup = remember(contentType, url) {
        contentType.contains("html") || contentType.contains("xml") ||
            url.substringBefore('?').endsWith(".html", ignoreCase = true)
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(theme.cardSurface)
                .padding(horizontal = 6.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(34.dp)) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.back),
                    tint = theme.colors.iconTint,
                    modifier = Modifier.size(18.dp)
                )
            }
            Text(
                text = displayTitle,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            DevToolsFilterChip(
                label = stringResource(R.string.devtools_pretty_print),
                selected = pretty,
                theme = theme,
                onClick = { DevToolsController.toggleSourcePretty() }
            )
            IconButton(
                onClick = { copyDevToolsText(context, displayText) },
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.ContentCopy,
                    contentDescription = stringResource(R.string.action_copy),
                    tint = theme.accent,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(theme.cardSurface.copy(alpha = 0.55f))
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            DevToolsSearchField(
                value = searchQuery,
                onValueChange = { DevToolsController.setSourceSearch(it) },
                placeholder = stringResource(R.string.devtools_source_search_hint),
                theme = theme,
                modifier = Modifier.weight(1f)
            )
            if (q.isNotEmpty()) {
                Text(
                    text = "$matchCount",
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = theme.accent
                )
            }
        }

        HorizontalDivider(thickness = 0.6.dp, color = theme.colors.divider)

        when {
            loading -> {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp, color = theme.accent)
                }
            }
            lines.isEmpty() -> {
                DevToolsEmptyState(
                    icon = Icons.Filled.Description,
                    message = stringResource(R.string.devtools_sources_empty),
                    theme = theme,
                    modifier = Modifier.weight(1f)
                )
            }
            else -> {
                if (truncated) {
                    Text(
                        text = stringResource(R.string.devtools_source_truncated),
                        fontSize = 10.5.sp,
                        color = theme.warning,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(theme.warning.copy(alpha = 0.12f))
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
                val hScroll = rememberScrollState()
                SelectionContainer(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .horizontalScroll(hScroll)
                            .padding(vertical = 4.dp)
                    ) {
                        itemsIndexed(lines, key = { idx, _ -> idx }) { idx, rawLine ->
                            val line = if (rawLine.length > 1500) rawLine.take(1500) + "…" else rawLine
                            val isMatch = q.isNotEmpty() && rawLine.contains(q, ignoreCase = true)
                            val highlighted = remember(line, isMarkup, q, theme) {
                                highlightLine(line, isMarkup, q, theme)
                            }
                            Row(
                                modifier = Modifier
                                    .background(if (isMatch) theme.accent.copy(alpha = 0.14f) else Color.Transparent)
                                    .padding(horizontal = 8.dp, vertical = 1.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Text(
                                    text = "${idx + 1}",
                                    fontSize = 10.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = theme.colors.secondaryText.copy(alpha = 0.65f),
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.width(34.dp).padding(end = 8.dp)
                                )
                                Text(
                                    text = highlighted,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = theme.colors.onSurface,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun highlightLine(
    line: String,
    isMarkup: Boolean,
    query: String,
    theme: DevToolsTheme
): AnnotatedString = buildAnnotatedString {
    append(line)
    if (line.length > 500) return@buildAnnotatedString
    if (isMarkup) {
        TagRegex.findAll(line).forEach { m ->
            addStyle(SpanStyle(color = theme.syntaxTag), m.range.first, m.range.last + 1)
        }
    } else {
        JsKeywordRegex.findAll(line).forEach { m ->
            addStyle(SpanStyle(color = theme.syntaxTag, fontWeight = FontWeight.Medium), m.range.first, m.range.last + 1)
        }
        NumberRegex.findAll(line).forEach { m ->
            addStyle(SpanStyle(color = theme.accent), m.range.first, m.range.last + 1)
        }
    }
    StringRegex.findAll(line).forEach { m ->
        addStyle(SpanStyle(color = theme.success), m.range.first, m.range.last + 1)
    }
    CommentRegex.findAll(line).forEach { m ->
        addStyle(SpanStyle(color = theme.colors.secondaryText), m.range.first, m.range.last + 1)
    }
    if (query.isNotEmpty()) {
        var idx = line.indexOf(query, ignoreCase = true)
        while (idx >= 0) {
            addStyle(
                SpanStyle(background = theme.warning.copy(alpha = 0.35f), fontWeight = FontWeight.Bold),
                idx,
                (idx + query.length).coerceAtMost(line.length)
            )
            idx = line.indexOf(query, startIndex = idx + query.length, ignoreCase = true)
        }
    }
}

private fun prettyPrintSource(raw: String, contentType: String, url: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty() || trimmed.length > 120_000) return raw
    if (contentType.contains("json") || trimmed.startsWith("{") || trimmed.startsWith("[")) {
        runCatching {
            if (trimmed.startsWith("{")) JSONObject(trimmed).toString(2)
            else JSONArray(trimmed).toString(2)
        }.getOrNull()?.let { return it }
    }
    val looksCode = contentType.contains("javascript") || contentType.contains("css") ||
        url.substringBefore('?').let { it.endsWith(".js") || it.endsWith(".css") }
    if (!looksCode) return raw
    return buildString {
        var indent = 0
        var parenDepth = 0
        var inStr: Char? = null
        var inLineComment = false
        var inBlockComment = false
        var escaped = false
        var i = 0
        while (i < trimmed.length) {
            val ch = trimmed[i]
            val next = if (i + 1 < trimmed.length) trimmed[i + 1] else '\u0000'
            if (inLineComment) {
                append(ch)
                if (ch == '\n') {
                    inLineComment = false
                    append("  ".repeat(indent))
                }
                i++
                continue
            }
            if (inBlockComment) {
                append(ch)
                if (ch == '*' && next == '/') {
                    append('/')
                    inBlockComment = false
                    i += 2
                    continue
                }
                i++
                continue
            }
            if (inStr != null) {
                append(ch)
                if (escaped) escaped = false
                else if (ch == '\\') escaped = true
                else if (ch == inStr) inStr = null
                i++
                continue
            }
            if (ch == '/' && next == '/') {
                inLineComment = true
                append("//")
                i += 2
                continue
            }
            if (ch == '/' && next == '*') {
                inBlockComment = true
                append("/*")
                i += 2
                continue
            }
            when (ch) {
                '"', '\'' -> {
                    inStr = ch
                    append(ch)
                }
                '(' -> {
                    parenDepth++
                    append(ch)
                }
                ')' -> {
                    parenDepth = (parenDepth - 1).coerceAtLeast(0)
                    append(ch)
                }
                '{' -> {
                    append("{\n")
                    indent = (indent + 1).coerceAtMost(12)
                    append("  ".repeat(indent))
                }
                '}' -> {
                    indent = (indent - 1).coerceAtLeast(0)
                    append('\n')
                    append("  ".repeat(indent))
                    append('}')
                }
                ';' -> {
                    append(';')
                    if (parenDepth == 0) {
                        append('\n')
                        append("  ".repeat(indent))
                    } else {
                        append(' ')
                    }
                }
                else -> append(ch)
            }
            i++
        }
    }
}

private fun formatSourceSize(bytes: Long): String = when {
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> "%.1f KB".format(bytes / 1024.0)
    else -> "%.2f MB".format(bytes / (1024.0 * 1024.0))
}
