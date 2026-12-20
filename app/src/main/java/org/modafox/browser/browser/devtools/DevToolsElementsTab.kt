package org.modafox.browser.browser.devtools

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.modafox.browser.R
import org.modafox.browser.ui.ModaFoxCheckbox

private data class FlatDomRow(
    val node: DomNodeItem,
    val depth: Int,
    val isExpanded: Boolean,
    val isClosingTag: Boolean = false
)

private val CssHexRegex = Regex("#([0-9a-fA-F]{3}|[0-9a-fA-F]{4}|[0-9a-fA-F]{6}|[0-9a-fA-F]{8})\\b")
private val CssRgbRegex = Regex("rgba?\\(\\s*(\\d{1,3})\\s*[,\\s]\\s*(\\d{1,3})\\s*[,\\s]\\s*(\\d{1,3})(?:\\s*[,/]\\s*([0-9.]+%?))?\\s*\\)", RegexOption.IGNORE_CASE)
private val CssHslRegex = Regex("hsla?\\(\\s*([0-9.]+)(?:deg)?\\s*[,\\s]\\s*([0-9.]+)%\\s*[,\\s]\\s*([0-9.]+)%(?:\\s*[,/]\\s*([0-9.]+%?))?\\s*\\)", RegexOption.IGNORE_CASE)

@Composable
internal fun DevToolsElementsTab(
    state: DevToolsUiState,
    theme: DevToolsTheme,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var attrsEditorList by remember { mutableStateOf<List<DomAttr>?>(null) }
    var htmlEditorText by remember { mutableStateOf<String?>(null) }
    var previousDockMode by remember { mutableStateOf<DevToolsDockMode?>(null) }
    var editingStyleTarget by remember { mutableStateOf<CssDecl?>(null) }
    var addingStyleInline by remember { mutableStateOf(false) }

    fun closeHtmlEditor() {
        htmlEditorText = null
        previousDockMode?.let { prev ->
            if (prev != DevToolsDockMode.EXPANDED) DevToolsController.setDockMode(prev)
        }
        previousDockMode = null
    }

    val latestTabId by rememberUpdatedState(state.tabId)
    val latestSelectedNodeId by rememberUpdatedState(state.selectedNodeId)
    val latestDockMode by rememberUpdatedState(state.dockMode)

    LaunchedEffect(state.tabId, state.pageUrl, state.selectedNodeId) {
        if (attrsEditorList != null) attrsEditorList = null
        if (htmlEditorText != null) closeHtmlEditor()
        editingStyleTarget = null
        addingStyleInline = false
    }

    val targetSelector = state.selectedStyles?.selector.orEmpty()
    val selectedTag = remember(state.domRoot, state.selectedNodeId) {
        fun findTag(n: DomNodeItem?): String? {
            if (n == null) return null
            if (n.nodeId == state.selectedNodeId) return n.tag.lowercase()
            n.children?.forEach { ch -> findTag(ch)?.let { return it } }
            return null
        }
        findTag(state.domRoot).orEmpty()
    }
    val displaySelector = targetSelector.ifEmpty { if (selectedTag.isNotEmpty()) "<$selectedTag>" else "" }

    val activeHtmlDraft = htmlEditorText
    if (activeHtmlDraft != null && state.selectedNodeId > 0) {
        val isRootTag = selectedTag == "html" || selectedTag == "head" || selectedTag == "body"
        val tooLarge = activeHtmlDraft.length > MaxEditableHtmlChars
        val readOnly = isRootTag || tooLarge
        val reason = when {
            isRootTag -> stringResource(R.string.devtools_html_root_readonly, selectedTag)
            tooLarge -> stringResource(R.string.devtools_html_too_large, formatCharSize(activeHtmlDraft.length))
            else -> null
        }
        HtmlEditorPane(
            nodeId = state.selectedNodeId,
            selector = displaySelector,
            initialHtml = activeHtmlDraft,
            isReadOnly = readOnly,
            readOnlyReason = reason,
            theme = theme,
            onClose = ::closeHtmlEditor,
            onSave = { updated, onError ->
                DevToolsController.setOuterHtml(state.selectedNodeId, updated) { err ->
                    if (err == null) closeHtmlEditor() else onError(err)
                }
            },
            modifier = modifier.fillMaxSize()
        )
        return
    }

    val activeAttrs = attrsEditorList
    if (activeAttrs != null && state.selectedNodeId > 0) {
        AttrsEditorPane(
            nodeId = state.selectedNodeId,
            selector = displaySelector,
            initialAttrs = activeAttrs,
            theme = theme,
            onClose = { attrsEditorList = null },
            onApply = { name, value, remove, oldName, onResult ->
                DevToolsController.setAttribute(state.selectedNodeId, name, value, remove, oldName, onResult)
            },
            modifier = modifier.fillMaxSize()
        )
        return
    }

    val flatTree = remember(state.domRoot, state.expandedDomIds) {
        val out = ArrayList<FlatDomRow>(128)
        fun walk(node: DomNodeItem, depth: Int) {
            val expanded = node.nodeId in state.expandedDomIds
            out.add(FlatDomRow(node, depth, expanded))
            if (expanded) {
                val children = node.children
                children?.forEach { walk(it, depth + 1) }
                if (node.nodeType == 1 && !children.isNullOrEmpty()) {
                    out.add(FlatDomRow(node, depth, isExpanded = false, isClosingTag = true))
                }
            }
        }
        state.domRoot?.let { walk(it, 0) }
        out
    }

    val breadcrumbs = remember(state.domRoot, state.selectedNodeId) {
        val root = state.domRoot ?: return@remember emptyList()
        if (state.selectedNodeId <= 0) return@remember emptyList()
        val path = ArrayList<DomNodeItem>()
        fun find(node: DomNodeItem): Boolean {
            path.add(node)
            if (node.nodeId == state.selectedNodeId) return true
            node.children?.forEach { ch ->
                if (find(ch)) return true
            }
            path.removeAt(path.lastIndex)
            return false
        }
        if (find(root)) path.filter { it.nodeType == 1 } else emptyList()
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Toolbar: Search (Tree only) + Sub-tabs + Refresh
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(theme.cardSurface.copy(alpha = 0.65f))
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (state.elementsSubTab == ElementsSubTab.TREE) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DevToolsSearchField(
                        value = state.domSearchQuery,
                        onValueChange = { DevToolsController.searchDom(it) },
                        placeholder = stringResource(R.string.devtools_dom_search_hint),
                        theme = theme,
                        imeAction = ImeAction.Search,
                        onSubmit = { DevToolsController.searchDom(state.domSearchQuery) },
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = { DevToolsController.refreshDom() },
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.refresh), tint = theme.colors.iconTint, modifier = Modifier.size(17.dp))
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                DevToolsFilterChip(
                    label = stringResource(R.string.devtools_elements_tree),
                    selected = state.elementsSubTab == ElementsSubTab.TREE,
                    theme = theme,
                    onClick = { DevToolsController.setElementsSubTab(ElementsSubTab.TREE) }
                )
                DevToolsFilterChip(
                    label = stringResource(R.string.devtools_elements_styles),
                    selected = state.elementsSubTab == ElementsSubTab.STYLES,
                    theme = theme,
                    onClick = { DevToolsController.setElementsSubTab(ElementsSubTab.STYLES) }
                )
                DevToolsFilterChip(
                    label = stringResource(R.string.devtools_elements_box),
                    selected = state.elementsSubTab == ElementsSubTab.BOX_MODEL,
                    theme = theme,
                    onClick = { DevToolsController.setElementsSubTab(ElementsSubTab.BOX_MODEL) }
                )
                if (state.elementsSubTab != ElementsSubTab.TREE) {
                    Spacer(Modifier.weight(1f))
                    IconButton(
                        onClick = { DevToolsController.refreshDom() },
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.refresh), tint = theme.colors.iconTint, modifier = Modifier.size(17.dp))
                    }
                }
            }
        }

        if (state.elementsSubTab == ElementsSubTab.TREE && state.domSearchHits.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(theme.cardSurface.copy(alpha = 0.4f))
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.Search, contentDescription = null, tint = theme.accent, modifier = Modifier.size(13.dp))
                state.domSearchHits.forEach { hit ->
                    val hitSelected = hit.nodeId == state.selectedNodeId
                    Text(
                        text = hit.label,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = if (hitSelected) theme.onAccent else theme.accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (hitSelected) theme.accent else theme.accent.copy(alpha = 0.12f))
                            .clickable { DevToolsController.focusDomPath(hit.nodeId, hit.path, scrollIntoView = true) }
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
        }

        HorizontalDivider(thickness = 0.6.dp, color = theme.colors.divider)

        when (state.elementsSubTab) {
            ElementsSubTab.TREE -> {
                val treeHScroll = rememberScrollState()
                val domListState = rememberLazyListState()
                val selectedIdx = remember(flatTree, state.selectedNodeId) {
                    if (state.selectedNodeId <= 0) -1
                    else flatTree.indexOfFirst { !it.isClosingTag && it.node.nodeId == state.selectedNodeId }
                }
                LaunchedEffect(state.selectedNodeId, selectedIdx) {
                    if (selectedIdx >= 0) {
                        val visible = domListState.layoutInfo.visibleItemsInfo.any { it.index == selectedIdx }
                        if (!visible) {
                            domListState.animateScrollToItem((selectedIdx - 2).coerceAtLeast(0))
                        }
                    }
                }
                LazyColumn(
                    state = domListState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .horizontalScroll(treeHScroll)
                ) {
                    if (flatTree.isEmpty()) {
                        item(key = "dom_empty", contentType = "empty") {
                            DevToolsEmptyState(
                                icon = Icons.Filled.Code,
                                message = stringResource(R.string.devtools_dom_loading),
                                theme = theme
                            )
                        }
                    } else {
                        items(
                            items = flatTree,
                            key = { if (it.isClosingTag) -it.node.nodeId else it.node.nodeId },
                            contentType = { if (it.isClosingTag) "dom_close" else "dom_row" }
                        ) { row ->
                            DomTreeRow(
                                row = row,
                                selected = !row.isClosingTag && row.node.nodeId == state.selectedNodeId,
                                theme = theme,
                                onToggle = { DevToolsController.toggleDomNodeExpand(row.node.nodeId) },
                                onSelect = { DevToolsController.selectDomNode(row.node.nodeId) }
                            )
                        }
                    }
                }

                if (breadcrumbs.isNotEmpty()) {
                    HorizontalDivider(thickness = 0.5.dp, color = theme.colors.divider.copy(alpha = 0.6f))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(theme.panelSurface)
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        breadcrumbs.forEachIndexed { idx, node ->
                            if (idx > 0) {
                                Text("›", fontSize = 11.sp, color = theme.colors.secondaryText.copy(alpha = 0.6f))
                            }
                            val crumbLabel = buildString {
                                append(node.tag)
                                if (node.idAttr.isNotEmpty()) append("#${node.idAttr}")
                                else if (node.classAttr.isNotEmpty()) {
                                    node.classAttr.trim().split(Regex("\\s+")).firstOrNull()?.let { append(".$it") }
                                }
                            }
                            val isLast = idx == breadcrumbs.lastIndex
                            Text(
                                text = crumbLabel,
                                fontSize = 10.5.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (isLast) theme.accent else theme.colors.secondaryText,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(if (isLast) theme.accent.copy(alpha = 0.12f) else Color.Transparent)
                                    .clickable { DevToolsController.selectDomNode(node.nodeId) }
                                    .padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                if (state.selectedNodeId > 0) {
                    HorizontalDivider(thickness = 0.6.dp, color = theme.colors.divider)
                    val actionScroll = rememberScrollState()
                    val showActionFade = actionScroll.canScrollForward
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(theme.cardSurface)
                            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                            .drawWithContent {
                                drawContent()
                                if (showActionFade) {
                                    drawRect(
                                        brush = Brush.horizontalGradient(
                                            colors = listOf(Color.Black, Color.Transparent),
                                            startX = size.width - 28.dp.toPx(),
                                            endX = size.width
                                        ),
                                        blendMode = BlendMode.DstIn
                                    )
                                }
                            }
                            .horizontalScroll(actionScroll)
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (state.canUndoDom) {
                            NodeActionChip(Icons.AutoMirrored.Filled.Undo, stringResource(R.string.devtools_undo), theme) {
                                DevToolsController.undoDomEdit()
                            }
                        }
                        NodeActionChip(Icons.Filled.CenterFocusStrong, stringResource(R.string.devtools_node_scroll), theme) {
                            DevToolsController.performNodeOp(state.selectedNodeId, "scroll")
                        }
                        NodeActionChip(Icons.Filled.Code, stringResource(R.string.devtools_edit_html), theme) {
                            val reqTabId = state.tabId
                            val reqNodeId = state.selectedNodeId
                            DevToolsController.performNodeOp(reqNodeId, "outerHtml") { html ->
                                if (latestTabId != reqTabId || latestSelectedNodeId != reqNodeId) return@performNodeOp
                                if (html.isNotEmpty()) {
                                    previousDockMode = latestDockMode
                                    htmlEditorText = html
                                    if (latestDockMode != DevToolsDockMode.EXPANDED) {
                                        DevToolsController.setDockMode(DevToolsDockMode.EXPANDED)
                                    }
                                } else {
                                    DevToolsController.refreshDom()
                                }
                            }
                        }
                        NodeActionChip(Icons.Filled.ContentCopy, stringResource(R.string.devtools_node_copy_selector), theme) {
                            DevToolsController.performNodeOp(state.selectedNodeId, "selector") { sel ->
                                if (sel.isNotEmpty()) copyDevToolsText(context, sel)
                            }
                        }
                        NodeActionChip(Icons.Filled.ContentCopy, stringResource(R.string.devtools_copy_xpath), theme) {
                            DevToolsController.performNodeOp(state.selectedNodeId, "xpath") { xp ->
                                if (xp.isNotEmpty()) copyDevToolsText(context, xp)
                            }
                        }
                        NodeActionChip(Icons.Filled.ContentCopy, stringResource(R.string.devtools_node_copy_html), theme) {
                            DevToolsController.performNodeOp(state.selectedNodeId, "outerHtml") { html ->
                                if (html.isNotEmpty()) copyDevToolsText(context, html)
                            }
                        }
                        NodeActionChip(Icons.Filled.Edit, stringResource(R.string.devtools_node_edit_attr), theme) {
                            val reqTabId = state.tabId
                            val reqNodeId = state.selectedNodeId
                            DevToolsController.fetchNodeAttributes(reqNodeId) { fullAttrs ->
                                if (latestTabId != reqTabId || latestSelectedNodeId != reqNodeId) return@fetchNodeAttributes
                                if (fullAttrs != null) attrsEditorList = fullAttrs
                                else DevToolsController.refreshDom()
                            }
                        }
                        NodeActionChip(Icons.Filled.Delete, stringResource(R.string.action_delete), theme, isDestructive = true) {
                            DevToolsController.performNodeOp(state.selectedNodeId, "remove")
                        }
                    }
                }
            }

            ElementsSubTab.STYLES -> {
                StylesSubPanel(
                    state = state,
                    theme = theme,
                    editingTarget = editingStyleTarget,
                    addingNew = addingStyleInline,
                    onEditInline = { decl ->
                        addingStyleInline = false
                        editingStyleTarget = decl
                    },
                    onAddInline = {
                        editingStyleTarget = null
                        addingStyleInline = true
                    },
                    onCancelInlineEdit = {
                        editingStyleTarget = null
                        addingStyleInline = false
                    },
                    onApplyInlineStyle = { origProp, prop, value, remove ->
                        editingStyleTarget = null
                        addingStyleInline = false
                        if (remove) {
                            DevToolsController.setInlineStyle(state.selectedNodeId, prop, "", remove = true)
                        } else {
                            if (origProp != null && origProp.isNotBlank() && origProp != prop) {
                                DevToolsController.setInlineStyle(state.selectedNodeId, origProp, "", remove = true)
                            }
                            DevToolsController.setInlineStyle(state.selectedNodeId, prop, value, remove = false)
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
            }

            ElementsSubTab.BOX_MODEL -> {
                BoxModelSubPanel(
                    styles = state.selectedStyles,
                    theme = theme,
                    onEditBoxProp = { prop, currentVal ->
                        addingStyleInline = false
                        editingStyleTarget = CssDecl(prop, currentVal)
                        DevToolsController.setElementsSubTab(ElementsSubTab.STYLES)
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun DomTreeRow(
    row: FlatDomRow,
    selected: Boolean,
    theme: DevToolsTheme,
    onToggle: () -> Unit,
    onSelect: () -> Unit
) {
    val node = row.node
    val guideColor = theme.colors.divider.copy(alpha = 0.45f)
    val lineText = remember(node, row.isExpanded, row.isClosingTag, theme) {
        buildDomRowAnnotatedString(node, row.isExpanded, row.isClosingTag, theme)
    }

    Row(
        modifier = Modifier
            .background(if (selected) theme.accent.copy(alpha = 0.14f) else Color.Transparent)
            .clickable(onClick = onSelect)
            .drawBehind {
                val stepPx = 14.dp.toPx()
                val startPx = 13.dp.toPx()
                for (i in 0 until row.depth) {
                    val x = startPx + i * stepPx
                    drawLine(
                        color = guideColor,
                        start = Offset(x, 0f),
                        end = Offset(x, size.height),
                        strokeWidth = 1f
                    )
                }
            }
            .padding(start = (6 + row.depth * 14).dp, end = 12.dp, top = 3.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (!row.isClosingTag && node.childCount > 0 && node.nodeType == 1) {
            Icon(
                imageVector = if (row.isExpanded) Icons.Filled.KeyboardArrowDown else Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = theme.colors.secondaryText,
                modifier = Modifier
                    .size(16.dp)
                    .clickable(onClick = onToggle)
            )
        } else {
            Spacer(modifier = Modifier.width(16.dp))
        }

        Text(
            text = lineText,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            softWrap = false,
            maxLines = 1
        )

        if (selected) {
            Text(
                text = "\$0",
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                color = theme.onAccent,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .padding(start = 6.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(theme.accent)
                    .padding(horizontal = 5.dp, vertical = 1.dp)
            )
        }
    }
}

private fun buildDomRowAnnotatedString(
    node: DomNodeItem,
    isExpanded: Boolean,
    isClosingTag: Boolean,
    theme: DevToolsTheme
): AnnotatedString = buildAnnotatedString {
    if (isClosingTag) {
        pushStyle(SpanStyle(color = theme.syntaxTag))
        append("</${node.tag}>")
        pop()
        return@buildAnnotatedString
    }
    if (node.nodeType != 1) {
        pushStyle(SpanStyle(color = if (node.nodeType == 8) theme.success.copy(alpha = 0.78f) else theme.colors.secondaryText))
        append(if (node.nodeType == 8) "<!-- ${node.inlineText} -->" else node.inlineText)
        pop()
        return@buildAnnotatedString
    }
    pushStyle(SpanStyle(color = theme.syntaxTag))
    append("<${node.tag}")
    pop()
    node.attrs.forEach { attr ->
        pushStyle(SpanStyle(color = theme.syntaxAttrName))
        append(" ${attr.name}=")
        pop()
        pushStyle(SpanStyle(color = theme.syntaxAttrValue))
        val valShown = if (attr.value.length > 100) attr.value.take(100) + "…" else attr.value
        append("\"$valShown\"")
        pop()
    }
    pushStyle(SpanStyle(color = theme.syntaxTag))
    append(">")
    pop()
    if (node.inlineText.isNotEmpty() && !isExpanded) {
        pushStyle(SpanStyle(color = theme.colors.onSurface))
        append(node.inlineText)
        pop()
        pushStyle(SpanStyle(color = theme.syntaxTag))
        append("</${node.tag}>")
        pop()
    } else if (!isExpanded && node.childCount > 0) {
        pushStyle(SpanStyle(color = theme.colors.secondaryText))
        append("…")
        pop()
        pushStyle(SpanStyle(color = theme.syntaxTag))
        append("</${node.tag}>")
        pop()
    }
}

@Composable
private fun NodeActionChip(
    icon: ImageVector,
    label: String,
    theme: DevToolsTheme,
    isDestructive: Boolean = false,
    onClick: () -> Unit
) {
    val fg = if (isDestructive) theme.colors.colorError else theme.colors.onSurface
    val iconTint = if (isDestructive) theme.colors.colorError else theme.accent
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(theme.inputSurface)
            .border(0.7.dp, theme.colors.divider.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(13.dp))
        Text(label, fontSize = 11.sp, color = fg, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun StylesSubPanel(
    state: DevToolsUiState,
    theme: DevToolsTheme,
    editingTarget: CssDecl?,
    addingNew: Boolean,
    onEditInline: (CssDecl) -> Unit,
    onAddInline: () -> Unit,
    onCancelInlineEdit: () -> Unit,
    onApplyInlineStyle: (origProp: String?, prop: String, value: String, remove: Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val styles = state.selectedStyles
    var computedQuery by remember { mutableStateOf("") }

    if (styles == null) {
        DevToolsEmptyState(
            icon = Icons.Filled.Code,
            message = stringResource(R.string.devtools_styles_select_hint),
            theme = theme,
            modifier = modifier
        )
        return
    }

    val filteredComputed = remember(styles.computed, computedQuery) {
        val q = computedQuery.trim()
        if (q.isEmpty()) styles.computed
        else styles.computed.filter { it.name.contains(q, ignoreCase = true) || it.value.contains(q, ignoreCase = true) }
    }

    val context = LocalContext.current
    val activeStates = state.forcedPseudoStates[styles.nodeId].orEmpty()

    Column(modifier = modifier.fillMaxWidth()) {
        // Pinned selector + pseudo-state + Add Style bar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(theme.cardSurface.copy(alpha = 0.55f))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(theme.accent.copy(alpha = 0.1f))
                    .clickable { DevToolsController.performNodeOp(styles.nodeId, "scroll") }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = styles.selector,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    color = theme.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = Icons.Filled.CenterFocusStrong,
                    contentDescription = stringResource(R.string.devtools_node_scroll),
                    tint = theme.accent,
                    modifier = Modifier.size(14.dp)
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf("hover", "focus", "active").forEach { pseudo ->
                    DevToolsFilterChip(
                        label = ":$pseudo",
                        selected = pseudo in activeStates,
                        theme = theme,
                        onClick = { DevToolsController.togglePseudoState(styles.nodeId, pseudo) }
                    )
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(theme.accent.copy(alpha = 0.14f))
                        .clickable(onClick = onAddInline)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, tint = theme.accent, modifier = Modifier.size(13.dp))
                    Text(stringResource(R.string.devtools_add_style), fontSize = 11.sp, fontWeight = FontWeight.Medium, color = theme.accent)
                }
            }
        }

        HorizontalDivider(thickness = 0.5.dp, color = theme.colors.divider)

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // element.style editable card
            item(key = "inline_block", contentType = "inline") {
                val disabledList = state.disabledInlineStyles[styles.nodeId].orEmpty()
                DevToolsCard(theme = theme) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "element.style {",
                            fontSize = 11.5.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            color = theme.colors.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                    }
                val targetIsExistingInline = editingTarget != null && styles.inline.any { it.name == editingTarget.name }
                if (addingNew || (editingTarget != null && !targetIsExistingInline)) {
                    val draft = editingTarget
                    InlineStyleEditorRow(
                        initialProp = draft?.name.orEmpty(),
                        initialVal = draft?.value.orEmpty(),
                        allowDelete = draft != null,
                        showSuggestions = draft == null,
                        theme = theme,
                        onCancel = onCancelInlineEdit,
                        onSave = { prop, value, remove ->
                            onApplyInlineStyle(draft?.name, prop, value, remove)
                        }
                    )
                }
                styles.inline.forEach { decl ->
                    if (editingTarget?.name == decl.name) {
                        InlineStyleEditorRow(
                            initialProp = decl.name,
                            initialVal = decl.value,
                            allowDelete = true,
                            showSuggestions = false,
                            theme = theme,
                            onCancel = onCancelInlineEdit,
                            onSave = { prop, value, remove ->
                                onApplyInlineStyle(decl.name, prop, value, remove)
                            }
                        )
                    } else {
                        val swatch = remember(decl.value) { parseCssColor(decl.value) }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { onEditInline(decl) }
                                .padding(start = 2.dp, top = 2.dp, bottom = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            ModaFoxCheckbox(
                                checked = true,
                                onCheckedChange = { DevToolsController.toggleInlineStyleEnabled(styles.nodeId, decl, enable = false) }
                            )
                            Text("${decl.name}:", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = theme.accent)
                            if (swatch != null) ColorSwatchDot(swatch, theme)
                            Text(
                                text = decl.value + if (decl.important) " !important;" else ";",
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                color = theme.colors.onSurface
                            )
                        }
                    }
                }
                disabledList.forEach { decl ->
                    val swatch = remember(decl.value) { parseCssColor(decl.value) }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .padding(start = 2.dp, top = 2.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        ModaFoxCheckbox(
                            checked = false,
                            onCheckedChange = { DevToolsController.toggleInlineStyleEnabled(styles.nodeId, decl, enable = true) }
                        )
                        Text(
                            text = "${decl.name}:",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = theme.colors.secondaryText.copy(alpha = 0.6f),
                            textDecoration = TextDecoration.LineThrough
                        )
                        if (swatch != null) ColorSwatchDot(swatch, theme)
                        Text(
                            text = decl.value + ";",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = theme.colors.secondaryText.copy(alpha = 0.6f),
                            textDecoration = TextDecoration.LineThrough
                        )
                    }
                }
                Text("}", fontSize = 11.5.sp, fontFamily = FontFamily.Monospace, color = theme.colors.onSurface)
            }
        }

        if (styles.blockedSheets > 0) {
            item(key = "cors_note", contentType = "note") {
                Text(
                    text = stringResource(R.string.devtools_blocked_stylesheets, styles.blockedSheets),
                    fontSize = 11.sp,
                    color = theme.colors.secondaryText
                )
            }
        }

        items(styles.rules.size, key = { "rule_$it" }, contentType = { "rule" }) { idx ->
            val rule = styles.rules[idx]
            DevToolsCard(theme = theme) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        text = "${rule.selector} {",
                        fontSize = 11.5.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        color = theme.colors.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    Text(rule.source, fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = theme.colors.secondaryText)
                }
                rule.declarations.forEach { decl ->
                    val swatch = remember(decl.value) { parseCssColor(decl.value) }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(4.dp))
                            .clickable { copyDevToolsText(context, "${decl.name}: ${decl.value}${if (decl.important) " !important" else ""};") }
                            .padding(vertical = 1.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "  ${decl.name}: ",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = theme.accent
                        )
                        if (swatch != null) ColorSwatchDot(swatch, theme)
                        Text(
                            text = "${decl.value}${if (decl.important) " !important" else ""};",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = theme.colors.onSurface
                        )
                    }
                }
                Text("}", fontSize = 11.5.sp, fontFamily = FontFamily.Monospace, color = theme.colors.onSurface)
            }
        }

        item(key = "computed_header", contentType = "comp_hdr") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.devtools_computed_styles),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = theme.colors.onSurface
                )
                DevToolsSearchField(
                    value = computedQuery,
                    onValueChange = { computedQuery = it },
                    placeholder = stringResource(R.string.devtools_filter_hint),
                    theme = theme,
                    modifier = Modifier.weight(1f)
                )
                DevToolsFilterChip(
                    label = if (state.showingAllComputed) stringResource(R.string.devtools_computed_key) else stringResource(R.string.devtools_computed_all),
                    selected = state.showingAllComputed,
                    theme = theme,
                    onClick = { DevToolsController.toggleAllComputedStyles() }
                )
            }
        }

        items(filteredComputed, key = { "comp_${it.name}" }, contentType = { "comp_row" }) { decl ->
            val swatch = remember(decl.value) { parseCssColor(decl.value) }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(decl.name, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = theme.accent)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (swatch != null) ColorSwatchDot(swatch, theme)
                    Text(decl.value, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = theme.colors.onSurface)
                }
            }
            HorizontalDivider(thickness = 0.4.dp, color = theme.colors.divider.copy(alpha = 0.4f))
        }
        }
    }
}

@Composable
private fun BoxModelSubPanel(
    styles: ElementStylesSnapshot?,
    theme: DevToolsTheme,
    onEditBoxProp: (String, String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (styles == null) {
        DevToolsEmptyState(
            icon = Icons.Filled.Code,
            message = stringResource(R.string.devtools_styles_select_hint),
            theme = theme,
            modifier = modifier
        )
        return
    }
    val box = styles.box
    var activeLayer by remember(styles.nodeId) { mutableStateOf("all") }
    fun toggleLayer(layer: String) {
        val next = if (activeLayer == layer) "all" else layer
        activeLayer = next
        DevToolsController.highlightDomNode(styles.nodeId, next)
    }

    val coreBox: @Composable () -> Unit = {
        BoxModelLayer(
            label = "margin",
            bg = Color(0xFFF6B26B).copy(alpha = if (activeLayer == "margin") 0.40f else 0.24f),
            border = Color(0xFFE69138),
            top = box.marginTop,
            right = box.marginRight,
            bottom = box.marginBottom,
            left = box.marginLeft,
            propPrefix = "margin",
            propSuffix = "",
            theme = theme,
            onLabelClick = { toggleLayer("margin") },
            onEdit = onEditBoxProp
        ) {
            BoxModelLayer(
                label = "border",
                bg = Color(0xFFFFE599).copy(alpha = if (activeLayer == "border") 0.40f else 0.24f),
                border = Color(0xFFF1C232),
                top = box.borderTop,
                right = box.borderRight,
                bottom = box.borderBottom,
                left = box.borderLeft,
                propPrefix = "border",
                propSuffix = "-width",
                theme = theme,
                onLabelClick = { toggleLayer("border") },
                onEdit = onEditBoxProp
            ) {
                BoxModelLayer(
                    label = "padding",
                    bg = Color(0xFF93C47D).copy(alpha = if (activeLayer == "padding") 0.42f else 0.26f),
                    border = Color(0xFF6AA84F),
                    top = box.paddingTop,
                    right = box.paddingRight,
                    bottom = box.paddingBottom,
                    left = box.paddingLeft,
                    propPrefix = "padding",
                    propSuffix = "",
                    theme = theme,
                    onLabelClick = { toggleLayer("padding") },
                    onEdit = onEditBoxProp
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xFF6FA8DC).copy(alpha = if (activeLayer == "content") 0.50f else 0.34f))
                            .border(1.dp, Color(0xFF3D85C6), RoundedCornerShape(6.dp))
                            .clickable { toggleLayer("content") }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "${box.width} × ${box.height}",
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = theme.colors.onSurface
                        )
                    }
                }
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(theme.accent.copy(alpha = 0.1f))
                .clickable { DevToolsController.performNodeOp(styles.nodeId, "scroll") }
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "${styles.selector}  (${box.width} × ${box.height})  @ (${box.x}, ${box.y})",
                fontSize = 10.5.sp,
                fontFamily = FontFamily.Monospace,
                color = theme.accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = Icons.Filled.CenterFocusStrong,
                contentDescription = stringResource(R.string.devtools_node_scroll),
                tint = theme.accent,
                modifier = Modifier.size(14.dp)
            )
        }

        if (box.position != "static" && box.position.isNotBlank()) {
            BoxModelLayer(
                label = "pos: ${box.position}",
                bg = theme.cardSurface.copy(alpha = 0.55f),
                border = theme.colors.secondaryText.copy(alpha = 0.45f),
                top = box.posTop,
                right = box.posRight,
                bottom = box.posBottom,
                left = box.posLeft,
                propPrefix = "",
                propSuffix = "",
                theme = theme,
                onLabelClick = { toggleLayer("all") },
                onEdit = { prop, currentVal ->
                    onEditBoxProp(prop.removePrefix("-"), currentVal)
                }
            ) {
                coreBox()
            }
        } else {
            coreBox()
        }
    }
}

@Composable
private fun BoxModelLayer(
    label: String,
    bg: Color,
    border: Color,
    top: String,
    right: String,
    bottom: String,
    left: String,
    propPrefix: String,
    propSuffix: String,
    theme: DevToolsTheme,
    onLabelClick: () -> Unit,
    onEdit: (String, String) -> Unit,
    content: @Composable () -> Unit
) {
    fun clean(s: String) = s.removeSuffix("px").let { if (it == "0" || it == "auto") "–" else it }
    fun propName(edge: String) = if (propPrefix.isEmpty()) edge else "$propPrefix-$edge$propSuffix"
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(8.dp))
            .padding(3.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Text(
                label,
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
                color = theme.colors.secondaryText,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .clip(RoundedCornerShape(4.dp))
                    .clickable(onClick = onLabelClick)
                    .padding(horizontal = 3.dp, vertical = 1.dp)
            )
            Text(
                clean(top),
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                color = theme.colors.onSurface,
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(4.dp))
                    .clickable { onEdit(propName("top"), top) }
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                clean(left),
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                color = theme.colors.onSurface,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .clickable { onEdit(propName("left"), left) }
                    .padding(horizontal = 5.dp, vertical = 2.dp)
            )
            Box(modifier = Modifier.weight(1f)) { content() }
            Text(
                clean(right),
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                color = theme.colors.onSurface,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .clickable { onEdit(propName("right"), right) }
                    .padding(horizontal = 5.dp, vertical = 2.dp)
            )
        }
        Text(
            clean(bottom),
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            color = theme.colors.onSurface,
            modifier = Modifier
                .clip(RoundedCornerShape(4.dp))
                .clickable { onEdit(propName("bottom"), bottom) }
                .padding(horizontal = 4.dp, vertical = 1.dp)
        )
    }
}

@Composable
private fun ColorSwatchDot(color: Color, theme: DevToolsTheme) {
    Box(
        modifier = Modifier
            .size(10.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(color)
            .border(0.6.dp, theme.colors.onSurface.copy(alpha = 0.35f), RoundedCornerShape(2.dp))
    )
}

internal fun parseCssColor(value: String): Color? {
    CssHexRegex.find(value)?.let { m ->
        val hex = m.groupValues[1]
        val parsed = when (hex.length) {
            3 -> "FF${hex[0]}${hex[0]}${hex[1]}${hex[1]}${hex[2]}${hex[2]}"
            4 -> "${hex[3]}${hex[3]}${hex[0]}${hex[0]}${hex[1]}${hex[1]}${hex[2]}${hex[2]}"
            6 -> "FF$hex"
            8 -> hex.substring(6, 8) + hex.substring(0, 6)
            else -> return null
        }
        return parsed.toLongOrNull(16)?.let { Color(it.toInt()) }
    }
    CssRgbRegex.find(value)?.let { m ->
        val r = m.groupValues[1].toIntOrNull()?.coerceIn(0, 255) ?: return null
        val g = m.groupValues[2].toIntOrNull()?.coerceIn(0, 255) ?: return null
        val b = m.groupValues[3].toIntOrNull()?.coerceIn(0, 255) ?: return null
        val aRaw = m.groupValues[4]
        val a = when {
            aRaw.isEmpty() -> 1f
            aRaw.endsWith("%") -> (aRaw.dropLast(1).toFloatOrNull() ?: 100f) / 100f
            else -> aRaw.toFloatOrNull() ?: 1f
        }.coerceIn(0f, 1f)
        return Color(r / 255f, g / 255f, b / 255f, a)
    }
    CssHslRegex.find(value)?.let { m ->
        val h = ((m.groupValues[1].toFloatOrNull() ?: return null) % 360f + 360f) % 360f
        val s = (m.groupValues[2].toFloatOrNull()?.div(100f) ?: return null).coerceIn(0f, 1f)
        val l = (m.groupValues[3].toFloatOrNull()?.div(100f) ?: return null).coerceIn(0f, 1f)
        val aRaw = m.groupValues[4]
        val a = when {
            aRaw.isEmpty() -> 1f
            aRaw.endsWith("%") -> (aRaw.dropLast(1).toFloatOrNull() ?: 100f) / 100f
            else -> aRaw.toFloatOrNull() ?: 1f
        }.coerceIn(0f, 1f)
        return runCatching { Color.hsl(h, s, l, a) }.getOrNull()
    }
    return null
}

