package org.modafox.browser.browser.devtools

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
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
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.modafox.browser.R
import java.util.Locale

internal const val MaxReadOnlyHtmlPreviewChars = 16_000
internal const val MaxEditableHtmlChars = 80_000
private const val MaxPrettyPrintHtmlChars = 50_000
private val TabletBreakpoint = 560.dp

internal val AttrNameRegex = Regex("^[A-Za-z_:][A-Za-z0-9_.:-]*$")

internal val QuickCssProps = listOf(
    "color", "background-color", "display", "padding", "margin", "font-size", "border", "opacity", "width", "gap"
)

internal fun formatCharSize(chars: Int): String =
    if (chars >= 1024) String.format(Locale.US, "%.1f KB", chars / 1024f) else "$chars ch"

private fun findTagEnd(s: String, start: Int): Int {
    var quote = '\u0000'
    var i = start
    while (i < s.length) {
        val ch = s[i]
        if (quote != '\u0000') {
            if (ch == quote) quote = '\u0000'
        } else if (ch == '"' || ch == '\'') {
            quote = ch
        } else if (ch == '>') {
            return i
        }
        i++
    }
    return -1
}

private fun formatHtmlSnippet(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty() || trimmed.length > MaxPrettyPrintHtmlChars) return raw
    val voidTags = setOf("area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "param", "source", "track", "wbr")
    val rawTags = setOf("script", "style", "pre", "textarea")
    val out = StringBuilder()
    var indent = 0
    var i = 0
    fun newlineIndent() {
        if (out.isNotEmpty() && out.last() != '\n') out.append('\n')
        out.append("  ".repeat(indent))
    }
    while (i < trimmed.length) {
        if (trimmed.startsWith("<!--", i)) {
            val end = trimmed.indexOf("-->", i + 4)
            val stop = if (end >= 0) end + 3 else trimmed.length
            newlineIndent()
            out.append(trimmed.substring(i, stop)).append('\n')
            i = stop
            continue
        }
        if (trimmed[i] == '<') {
            val close = findTagEnd(trimmed, i + 1)
            if (close < 0) {
                out.append(trimmed.substring(i))
                break
            }
            val tok = trimmed.substring(i, close + 1)
            if (tok.startsWith("</")) {
                indent = (indent - 1).coerceAtLeast(0)
                newlineIndent()
                out.append(tok).append('\n')
                i = close + 1
                continue
            }
            val tagName = Regex("^<([a-zA-Z0-9-]+)").find(tok)?.groupValues?.getOrNull(1)?.lowercase().orEmpty()
            val selfClose = tok.endsWith("/>") || tagName in voidTags
            if (tagName in rawTags && !selfClose) {
                val closeTag = Regex("</$tagName\\s*>", RegexOption.IGNORE_CASE).find(trimmed, close + 1)
                newlineIndent()
                if (closeTag != null) {
                    out.append(trimmed.substring(i, closeTag.range.last + 1)).append('\n')
                    i = closeTag.range.last + 1
                } else {
                    out.append(trimmed.substring(i))
                    break
                }
                continue
            }
            if (!selfClose && tagName.isNotEmpty()) {
                val nextLt = trimmed.indexOf('<', close + 1)
                if (nextLt > close + 1) {
                    val innerText = trimmed.substring(close + 1, nextLt)
                    val endTag = "</$tagName>"
                    if (innerText.length <= 60 && !innerText.contains('\n') && trimmed.startsWith(endTag, nextLt, ignoreCase = true)) {
                        newlineIndent()
                        out.append(tok).append(innerText).append(trimmed.substring(nextLt, nextLt + endTag.length)).append('\n')
                        i = nextLt + endTag.length
                        continue
                    }
                }
            }
            newlineIndent()
            out.append(tok).append('\n')
            if (!selfClose && !tok.startsWith("<!")) indent = (indent + 1).coerceAtMost(10)
            i = close + 1
            continue
        }
        val nextLt = trimmed.indexOf('<', i).let { if (it < 0) trimmed.length else it }
        val textChunk = trimmed.substring(i, nextLt).trim()
        if (textChunk.isNotEmpty()) {
            newlineIndent()
            out.append(textChunk).append('\n')
        }
        i = nextLt
    }
    return out.toString().trimEnd()
}

@Composable
private fun EditorHeaderBar(
    title: String,
    selector: String,
    theme: DevToolsTheme,
    dirty: Boolean = false,
    onBack: () -> Unit,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(theme.cardSurface)
            .padding(horizontal = 6.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        IconButton(onClick = onBack, modifier = Modifier.size(32.dp)) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.action_cancel),
                tint = theme.colors.iconTint,
                modifier = Modifier.size(18.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = title,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = theme.colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (dirty) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(theme.accent)
                    )
                }
            }
            if (selector.isNotBlank()) {
                Text(
                    text = selector,
                    fontSize = 10.5.sp,
                    fontFamily = FontFamily.Monospace,
                    color = theme.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        trailing?.invoke()
    }
}

@Composable
private fun PillActionButton(
    label: String,
    enabled: Boolean,
    theme: DevToolsTheme,
    onClick: () -> Unit
) {
    Text(
        text = label,
        fontSize = 11.5.sp,
        fontWeight = FontWeight.SemiBold,
        color = if (enabled) theme.onAccent else theme.colors.secondaryText.copy(alpha = 0.6f),
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (enabled) theme.accent else theme.inputSurface)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    )
}

@Composable
private fun InlineNoticeBanner(
    text: String,
    isError: Boolean,
    theme: DevToolsTheme,
    modifier: Modifier = Modifier
) {
    Text(
        text = text,
        fontSize = 11.sp,
        color = if (isError) theme.colors.colorError else theme.colors.secondaryText,
        modifier = modifier
            .fillMaxWidth()
            .background(
                if (isError) theme.colors.colorErrorContainer.copy(alpha = 0.35f)
                else theme.cardSurface.copy(alpha = 0.7f)
            )
            .padding(horizontal = 12.dp, vertical = 6.dp)
    )
}

@Composable
internal fun HtmlEditorPane(
    nodeId: Int,
    selector: String,
    initialHtml: String,
    isReadOnly: Boolean,
    readOnlyReason: String?,
    theme: DevToolsTheme,
    onClose: () -> Unit,
    onSave: (String, (String) -> Unit) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val fallbackErr = stringResource(R.string.devtools_html_update_failed)
    val previewTruncated = isReadOnly && initialHtml.length > MaxReadOnlyHtmlPreviewChars
    val displayedInitial = remember(nodeId, initialHtml, previewTruncated) {
        if (previewTruncated) initialHtml.take(MaxReadOnlyHtmlPreviewChars) else initialHtml
    }
    val textState = remember(nodeId, displayedInitial) { TextFieldState(displayedInitial) }
    val currentText by remember(textState) { derivedStateOf { textState.text.toString() } }
    val dirty = !isReadOnly && currentText != displayedInitial
    val lineCount by remember(textState) {
        derivedStateOf {
            var count = 1
            val txt = textState.text
            for (i in 0 until txt.length) {
                if (txt[i] == '\n') count++
            }
            count
        }
    }
    val canPretty = !isReadOnly && currentText.length <= MaxPrettyPrintHtmlChars
    var errorMsg by remember(nodeId, readOnlyReason) { mutableStateOf(readOnlyReason) }
    var saving by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }

    LaunchedEffect(currentText) {
        if (!isReadOnly && errorMsg != null && errorMsg != readOnlyReason) {
            errorMsg = null
        }
    }

    fun requestClose() {
        if (dirty && !saving) confirmDiscard = true else onClose()
    }

    BackHandler(enabled = true) {
        requestClose()
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isWide = maxWidth >= TabletBreakpoint
        var wrapLines by remember { mutableStateOf(!isWide) }
        val vScroll = rememberScrollState()
        val hScroll = rememberScrollState()

        Column(modifier = Modifier.fillMaxSize()) {
            EditorHeaderBar(
                title = stringResource(R.string.devtools_edit_html),
                selector = selector,
                theme = theme,
                dirty = dirty,
                onBack = ::requestClose,
                trailing = {
                    if (isReadOnly) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .background(theme.inputSurface)
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Lock,
                                contentDescription = null,
                                tint = theme.colors.secondaryText,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = stringResource(R.string.devtools_html_readonly_badge),
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = theme.colors.secondaryText
                            )
                        }
                    } else {
                        PillActionButton(
                            label = stringResource(R.string.action_save),
                            enabled = !saving && dirty && currentText.isNotBlank(),
                            theme = theme,
                            onClick = {
                                saving = true
                                errorMsg = null
                                onSave(currentText) { err ->
                                    saving = false
                                    errorMsg = err.ifBlank { fallbackErr }
                                }
                            }
                        )
                    }
                }
            )

            HorizontalDivider(thickness = 0.5.dp, color = theme.colors.divider)

            // Slim IDE toolbar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(theme.cardSurface.copy(alpha = 0.55f))
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (canPretty) {
                    DevToolsFilterChip(
                        label = stringResource(R.string.devtools_pretty_print),
                        selected = false,
                        theme = theme,
                        onClick = {
                            val formatted = formatHtmlSnippet(textState.text.toString())
                            textState.setTextAndPlaceCursorAtEnd(formatted)
                        }
                    )
                }
                DevToolsFilterChip(
                    label = stringResource(if (wrapLines) R.string.devtools_html_wrap else R.string.devtools_html_scroll),
                    selected = wrapLines,
                    theme = theme,
                    onClick = { wrapLines = !wrapLines }
                )
                DevToolsFilterChip(
                    label = stringResource(R.string.action_copy),
                    selected = false,
                    theme = theme,
                    onClick = { copyDevToolsText(context, if (dirty) currentText else initialHtml) }
                )
                if (dirty) {
                    DevToolsFilterChip(
                        label = stringResource(R.string.devtools_revert),
                        selected = false,
                        theme = theme,
                        onClick = {
                            textState.setTextAndPlaceCursorAtEnd(displayedInitial)
                            confirmDiscard = false
                            errorMsg = null
                        }
                    )
                }
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "$lineCount ln · ${formatCharSize(if (dirty) currentText.length else initialHtml.length)}",
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = theme.colors.secondaryText
                )
            }

            if (confirmDiscard) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(theme.colors.colorErrorContainer.copy(alpha = 0.45f))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.devtools_discard_changes),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = theme.colors.colorError,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = stringResource(R.string.devtools_keep_editing),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = theme.colors.onSurface,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { confirmDiscard = false }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                    Text(
                        text = stringResource(R.string.devtools_discard),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = theme.colors.colorError,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(theme.colors.colorError.copy(alpha = 0.14f))
                            .clickable { onClose() }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            if (!errorMsg.isNullOrBlank()) {
                InlineNoticeBanner(errorMsg!!, isError = true, theme = theme)
            }
            if (previewTruncated) {
                InlineNoticeBanner(
                    text = stringResource(R.string.devtools_html_preview_truncated),
                    isError = false,
                    theme = theme
                )
            }

            HorizontalDivider(thickness = 0.5.dp, color = theme.colors.divider)

            // Full-width editor surface with exact synced line-number gutter (only in Scroll mode so wrapping never drifts line numbers)
            val editorView = LocalView.current
            val editorKeyboard = LocalSoftwareKeyboardController.current
            val editorFocusRequester = remember { FocusRequester() }
            var editorFocused by remember { mutableStateOf(false) }
            val editorTapSource = remember { MutableInteractionSource() }
            val codeStyle = TextStyle(
                color = theme.colors.onSurface,
                fontSize = if (isWide) 12.sp else 11.5.sp,
                fontFamily = FontFamily.Monospace,
                lineHeight = 17.sp
            )
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(theme.inputSurface)
                    .verticalScroll(vScroll)
                    .then(
                        if (!isReadOnly) {
                            Modifier.clickable(
                                interactionSource = editorTapSource,
                                indication = null
                            ) {
                                releaseWebViewFocusAndShowIme(editorView, editorKeyboard, editorFocusRequester)
                            }
                        } else Modifier
                    )
            ) {
                if (!wrapLines) {
                    val gutterText = remember(lineCount) {
                        val sb = StringBuilder(lineCount * 4)
                        for (i in 1..lineCount) {
                            if (i > 1) sb.append('\n')
                            sb.append(i)
                        }
                        sb.toString()
                    }
                    val gutterDigits = lineCount.toString().length.coerceAtLeast(2)
                    val dividerColor = theme.colors.divider.copy(alpha = 0.6f)
                    Text(
                        text = gutterText,
                        style = codeStyle.copy(
                            color = theme.colors.secondaryText.copy(alpha = 0.55f),
                            textAlign = TextAlign.End
                        ),
                        modifier = Modifier
                            .widthIn(min = (gutterDigits * 9 + 14).dp)
                            .background(theme.cardSurface.copy(alpha = 0.45f))
                            .drawBehind {
                                drawLine(
                                    color = dividerColor,
                                    start = Offset(size.width, 0f),
                                    end = Offset(size.width, size.height),
                                    strokeWidth = 1f
                                )
                            }
                            .padding(horizontal = 7.dp, vertical = 10.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 240.dp)
                        .then(if (!wrapLines) Modifier.horizontalScroll(hScroll) else Modifier)
                        .padding(horizontal = 10.dp, vertical = 10.dp)
                ) {
                    BasicTextField(
                        state = textState,
                        readOnly = isReadOnly,
                        lineLimits = TextFieldLineLimits.MultiLine(),
                        textStyle = codeStyle,
                        cursorBrush = SolidColor(theme.accent),
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.None,
                            autoCorrectEnabled = false,
                            keyboardType = KeyboardType.Ascii
                        ),
                        modifier = (if (wrapLines) Modifier.fillMaxWidth() else Modifier)
                            .focusRequester(editorFocusRequester)
                            .onFocusChanged {
                                val gained = it.isFocused && !editorFocused
                                editorFocused = it.isFocused
                                if (gained && !isReadOnly) {
                                    releaseWebViewFocusAndShowIme(editorView, editorKeyboard)
                                }
                            }
                    )
                }
            }
        }
    }
}

@Composable
internal fun AttrsEditorPane(
    nodeId: Int,
    selector: String,
    initialAttrs: List<DomAttr>,
    theme: DevToolsTheme,
    onClose: () -> Unit,
    onApply: (name: String, value: String, remove: Boolean, oldName: String?, onResult: (String?) -> Unit) -> Unit,
    modifier: Modifier = Modifier
) {
    var attrs by remember(nodeId, initialAttrs) { mutableStateOf(initialAttrs) }
    var addingNew by remember(nodeId) { mutableStateOf(initialAttrs.isEmpty()) }
    val fallbackErr = stringResource(R.string.devtools_attr_update_failed)
    val existingNamesLower = remember(attrs) { attrs.map { it.name.lowercase() }.toSet() }

    BackHandler(enabled = true) { onClose() }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isWide = maxWidth >= TabletBreakpoint

        Column(modifier = Modifier.fillMaxSize()) {
            EditorHeaderBar(
                title = stringResource(R.string.devtools_node_edit_attr),
                selector = selector,
                theme = theme,
                onBack = onClose,
                trailing = {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(theme.accent.copy(alpha = 0.14f))
                            .clickable { addingNew = true }
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, tint = theme.accent, modifier = Modifier.size(14.dp))
                        Text(
                            text = stringResource(R.string.devtools_attr_new).removePrefix("+ "),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = theme.accent
                        )
                    }
                }
            )

            HorizontalDivider(thickness = 0.5.dp, color = theme.colors.divider)

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (addingNew) {
                    item(key = "__new_attr__", contentType = "attr_new") {
                        AttrRowEditor(
                            originalName = null,
                            originalValue = "",
                            allAttrNamesLower = existingNamesLower,
                            isWide = isWide,
                            theme = theme,
                            onCancelNew = { addingNew = false },
                            onSave = { name, value, onDone ->
                                val normalized = name.lowercase()
                                onApply(normalized, value, false, null) { err ->
                                    if (err == null) {
                                        val next = attrs.filterNot { it.name.equals(normalized, ignoreCase = true) } + DomAttr(normalized, value)
                                        attrs = next
                                        addingNew = false
                                        onDone(null)
                                    } else {
                                        onDone(err.ifBlank { fallbackErr })
                                    }
                                }
                            },
                            onDelete = null
                        )
                    }
                }

                if (attrs.isEmpty() && !addingNew) {
                    item(key = "__empty__", contentType = "empty") {
                        DevToolsEmptyState(
                            icon = Icons.Filled.Add,
                            message = stringResource(R.string.devtools_attributes_empty),
                            theme = theme
                        )
                    }
                }

                items(attrs, key = { it.name.lowercase() }, contentType = { "attr_row" }) { attr ->
                    AttrRowEditor(
                        originalName = attr.name,
                        originalValue = attr.value,
                        allAttrNamesLower = existingNamesLower,
                        isWide = isWide,
                        theme = theme,
                        onCancelNew = null,
                        onSave = { newName, newValue, onDone ->
                            val normalized = newName.lowercase()
                            val renamed = !normalized.equals(attr.name, ignoreCase = true)
                            onApply(normalized, newValue, false, if (renamed) attr.name else null) { err ->
                                if (err == null) {
                                    attrs = if (renamed) {
                                        attrs.filterNot { it.name.equals(normalized, ignoreCase = true) }.map {
                                            if (it.name.equals(attr.name, ignoreCase = true)) DomAttr(normalized, newValue) else it
                                        }
                                    } else {
                                        attrs.map {
                                            if (it.name.equals(attr.name, ignoreCase = true)) DomAttr(normalized, newValue) else it
                                        }
                                    }
                                    onDone(null)
                                } else {
                                    onDone(err.ifBlank { fallbackErr })
                                }
                            }
                        },
                        onDelete = { onDone ->
                            onApply(attr.name, "", true, null) { err ->
                                if (err == null) {
                                    attrs = attrs.filterNot { it.name.equals(attr.name, ignoreCase = true) }
                                    onDone(null)
                                } else {
                                    onDone(err.ifBlank { fallbackErr })
                                }
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun AttrRowEditor(
    originalName: String?,
    originalValue: String,
    allAttrNamesLower: Set<String>,
    isWide: Boolean,
    theme: DevToolsTheme,
    onCancelNew: (() -> Unit)?,
    onSave: (name: String, value: String, onDone: (String?) -> Unit) -> Unit,
    onDelete: ((onDone: (String?) -> Unit) -> Unit)?
) {
    val context = LocalContext.current
    val nameState = remember(originalName) { TextFieldState(originalName.orEmpty()) }
    val valueState = remember(originalName, originalValue) { TextFieldState(originalValue) }
    val curName by remember(nameState) { derivedStateOf { nameState.text.toString() } }
    val curVal by remember(valueState) { derivedStateOf { valueState.text.toString() } }
    var saving by remember { mutableStateOf(false) }
    var rowError by remember { mutableStateOf<String?>(null) }

    val trimmedName = curName.trim()
    val nameValid = trimmedName.isEmpty() || AttrNameRegex.matches(trimmedName)
    val dirty = if (originalName == null) {
        trimmedName.isNotEmpty()
    } else {
        !trimmedName.equals(originalName, ignoreCase = true) || curVal != originalValue
    }
    val willOverwrite = trimmedName.isNotEmpty() &&
        nameValid &&
        !trimmedName.equals(originalName, ignoreCase = true) &&
        trimmedName.lowercase() in allAttrNamesLower
    val canApply = !saving && trimmedName.isNotEmpty() && nameValid && dirty

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(theme.cardSurface)
            .border(
                width = 0.8.dp,
                color = if (dirty) theme.accent.copy(alpha = 0.65f) else theme.colors.divider.copy(alpha = 0.65f),
                shape = RoundedCornerShape(10.dp)
            )
            .padding(horizontal = 9.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        val nameField: @Composable (Modifier) -> Unit = { mod ->
            CompactMonoInput(
                state = nameState,
                placeholder = stringResource(R.string.devtools_attr_name),
                theme = theme,
                singleLine = true,
                textColor = theme.accent,
                autoFocus = originalName == null,
                modifier = mod
            )
        }
        val valueField: @Composable (Modifier) -> Unit = { mod ->
            CompactMonoInput(
                state = valueState,
                placeholder = stringResource(R.string.devtools_attr_value),
                theme = theme,
                singleLine = false,
                textColor = theme.colors.onSurface,
                modifier = mod
            )
        }
        val actionsRow: @Composable () -> Unit = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (curVal.isNotEmpty()) {
                    IconButton(
                        onClick = { copyDevToolsText(context, curVal) },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ContentCopy,
                            contentDescription = stringResource(R.string.action_copy),
                            tint = theme.colors.secondaryText,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
                if (originalName != null && dirty) {
                    IconButton(
                        onClick = {
                            nameState.setTextAndPlaceCursorAtEnd(originalName)
                            valueState.setTextAndPlaceCursorAtEnd(originalValue)
                            rowError = null
                        },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = stringResource(R.string.devtools_revert),
                            tint = theme.colors.secondaryText,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
                if (onCancelNew != null) {
                    IconButton(onClick = onCancelNew, modifier = Modifier.size(28.dp)) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.action_cancel),
                            tint = theme.colors.secondaryText,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
                if (onDelete != null) {
                    IconButton(
                        enabled = !saving,
                        onClick = {
                            saving = true
                            rowError = null
                            onDelete { err ->
                                saving = false
                                rowError = err
                            }
                        },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Delete,
                            contentDescription = stringResource(R.string.action_delete),
                            tint = theme.colors.colorError,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
                IconButton(
                    enabled = canApply,
                    onClick = {
                        saving = true
                        rowError = null
                        onSave(trimmedName, curVal) { err ->
                            saving = false
                            rowError = err
                        }
                    },
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (canApply) theme.accent else Color.Transparent)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = stringResource(R.string.devtools_apply),
                        tint = if (canApply) theme.onAccent else theme.colors.secondaryText.copy(alpha = 0.35f),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        if (isWide) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                nameField(Modifier.weight(0.32f))
                Text("=", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = theme.colors.secondaryText)
                valueField(Modifier.weight(0.68f))
                actionsRow()
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                nameField(Modifier.weight(1f))
                actionsRow()
            }
            valueField(Modifier.fillMaxWidth())
        }

        if (!nameValid) {
            Text(
                text = stringResource(R.string.devtools_attr_invalid_name),
                fontSize = 10.5.sp,
                color = theme.colors.colorError
            )
        } else if (!rowError.isNullOrBlank()) {
            Text(text = rowError!!, fontSize = 10.5.sp, color = theme.colors.colorError)
        } else if (willOverwrite) {
            Text(
                text = stringResource(R.string.devtools_attr_overwrite_warning, trimmedName),
                fontSize = 10.5.sp,
                color = theme.colors.colorError
            )
        }
    }
}

@Composable
internal fun InlineStyleEditorRow(
    initialProp: String,
    initialVal: String,
    allowDelete: Boolean,
    showSuggestions: Boolean,
    theme: DevToolsTheme,
    onCancel: () -> Unit,
    onSave: (prop: String, value: String, remove: Boolean) -> Unit
) {
    val propState = remember(initialProp) { TextFieldState(initialProp) }
    val valState = remember(initialProp, initialVal) { TextFieldState(initialVal) }
    val curProp by remember(propState) { derivedStateOf { propState.text.toString() } }
    val curVal by remember(valState) { derivedStateOf { valState.text.toString() } }
    val previewColor = remember(curVal) { parseCssColor(curVal) }
    val canApply = curProp.trim().isNotEmpty()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(theme.panelSurface)
            .border(0.8.dp, theme.accent.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (showSuggestions) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                QuickCssProps.forEach { suggestion ->
                    val selected = curProp.trim() == suggestion
                    Text(
                        text = suggestion,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = if (selected) theme.onAccent else theme.accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(if (selected) theme.accent else theme.accent.copy(alpha = 0.12f))
                            .clickable { propState.setTextAndPlaceCursorAtEnd(suggestion) }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            CompactMonoInput(
                state = propState,
                placeholder = stringResource(R.string.devtools_css_property),
                theme = theme,
                singleLine = true,
                textColor = theme.accent,
                autoFocus = showSuggestions,
                modifier = Modifier.weight(0.42f)
            )
            Text(":", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = theme.colors.secondaryText)
            CompactMonoInput(
                state = valState,
                placeholder = stringResource(R.string.devtools_css_value),
                theme = theme,
                singleLine = true,
                textColor = theme.colors.onSurface,
                autoFocus = !showSuggestions,
                trailing = if (previewColor != null) {
                    {
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(previewColor)
                                .border(0.6.dp, theme.colors.onSurface.copy(alpha = 0.35f), RoundedCornerShape(3.dp))
                        )
                    }
                } else null,
                modifier = Modifier.weight(0.58f)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.End
        ) {
            if (allowDelete && initialProp.isNotBlank()) {
                IconButton(
                    onClick = { onSave(initialProp.trim(), "", true) },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = stringResource(R.string.action_delete),
                        tint = theme.colors.colorError,
                        modifier = Modifier.size(15.dp)
                    )
                }
                Spacer(Modifier.weight(1f))
            }
            IconButton(onClick = onCancel, modifier = Modifier.size(28.dp)) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(R.string.action_cancel),
                    tint = theme.colors.secondaryText,
                    modifier = Modifier.size(15.dp)
                )
            }
            IconButton(
                enabled = canApply,
                onClick = { onSave(curProp.trim(), curVal.trim(), false) },
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(if (canApply) theme.accent else Color.Transparent)
            ) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = stringResource(R.string.devtools_apply),
                    tint = if (canApply) theme.onAccent else theme.colors.secondaryText.copy(alpha = 0.35f),
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun CompactMonoInput(
    state: TextFieldState,
    placeholder: String,
    theme: DevToolsTheme,
    singleLine: Boolean,
    textColor: Color,
    autoFocus: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    val interactionSource = remember { MutableInteractionSource() }
    var focused by remember { mutableStateOf(false) }

    LaunchedEffect(autoFocus) {
        if (autoFocus) {
            delay(100)
            releaseWebViewFocusAndShowIme(view, keyboardController, focusRequester)
        }
    }

    Row(
        modifier = modifier
            .heightIn(min = 34.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(theme.inputSurface)
            .border(
                width = if (focused) 1.dp else 0.6.dp,
                color = if (focused) theme.accent else theme.colors.divider.copy(alpha = 0.8f),
                shape = RoundedCornerShape(7.dp)
            )
            .clickable(interactionSource = interactionSource, indication = null) {
                releaseWebViewFocusAndShowIme(view, keyboardController, focusRequester)
            }
            .padding(horizontal = 9.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(modifier = Modifier.weight(1f)) {
            if (state.text.isEmpty()) {
                Text(
                    text = placeholder,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = theme.colors.secondaryText.copy(alpha = 0.55f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            BasicTextField(
                state = state,
                lineLimits = if (singleLine) TextFieldLineLimits.SingleLine else TextFieldLineLimits.MultiLine(maxHeightInLines = 5),
                textStyle = TextStyle(
                    color = textColor,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    lineHeight = 15.5.sp
                ),
                cursorBrush = SolidColor(theme.accent),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Ascii,
                    imeAction = if (singleLine) ImeAction.Done else ImeAction.Default
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
                    .onFocusChanged {
                        val gained = it.isFocused && !focused
                        focused = it.isFocused
                        if (gained) releaseWebViewFocusAndShowIme(view, keyboardController)
                    }
            )
        }
        trailing?.invoke()
    }
}
