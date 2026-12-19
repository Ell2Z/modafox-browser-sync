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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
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
import org.modafox.browser.ui.ModaFoxDialog
import org.modafox.browser.ui.rememberSyncedTextFieldState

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
    hideStatusBar: Boolean,
    hideSystemNavigation: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var attrDialogAttrs by remember { mutableStateOf<List<DomAttr>?>(null) }
    var editHtmlText by remember { mutableStateOf<String?>(null) }
    var styleDialogTarget by remember { mutableStateOf<CssDecl?>(null) }
    var addStyleDialogOpen by remember { mutableStateOf(false) }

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
                            DevToolsController.performNodeOp(state.selectedNodeId, "outerHtml") { html ->
                                if (html.isNotEmpty()) editHtmlText = html
                                else DevToolsController.refreshDom()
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
                            DevToolsController.fetchNodeAttributes(state.selectedNodeId) { fullAttrs ->
                                if (fullAttrs != null) attrDialogAttrs = fullAttrs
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
                    onEditInline = { decl -> styleDialogTarget = decl },
                    onAddInline = { addStyleDialogOpen = true },
                    modifier = Modifier.weight(1f)
                )
            }

            ElementsSubTab.BOX_MODEL -> {
                BoxModelSubPanel(
                    styles = state.selectedStyles,
                    theme = theme,
                    onEditBoxProp = { prop, currentVal ->
                        styleDialogTarget = CssDecl(prop, currentVal)
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }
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

    val loadedAttrs = attrDialogAttrs
    if (loadedAttrs != null && state.selectedNodeId > 0) {
        EditAttrDialog(
            selector = targetSelector,
            existingAttrs = loadedAttrs,
            theme = theme,
            hideStatusBar = hideStatusBar,
            hideSystemNavigation = hideSystemNavigation,
            onDismiss = { attrDialogAttrs = null },
            onSave = { name, value, remove, oldName, onError ->
                DevToolsController.setAttribute(state.selectedNodeId, name, value, remove, oldName) { err ->
                    if (err == null) attrDialogAttrs = null else onError(err)
                }
            }
        )
    }

    val editingStyle = styleDialogTarget
    if (editingStyle != null && state.selectedNodeId > 0) {
        EditStyleDialog(
            selector = targetSelector,
            initialProp = editingStyle.name,
            initialVal = editingStyle.value,
            allowDelete = true,
            theme = theme,
            hideStatusBar = hideStatusBar,
            hideSystemNavigation = hideSystemNavigation,
            onDismiss = { styleDialogTarget = null },
            onSave = { prop, value, remove ->
                styleDialogTarget = null
                DevToolsController.setInlineStyle(state.selectedNodeId, prop, value, remove)
            }
        )
    }

    val htmlDraft = editHtmlText
    if (htmlDraft != null && state.selectedNodeId > 0) {
        val isRootTag = selectedTag == "html" || selectedTag == "head" || selectedTag == "body"
        val tooLarge = htmlDraft.length > MaxEditableHtmlChars
        val readOnly = isRootTag || tooLarge
        val reason = when {
            isRootTag -> stringResource(R.string.devtools_html_root_readonly, selectedTag)
            tooLarge -> stringResource(R.string.devtools_html_too_large, formatCharSize(htmlDraft.length))
            else -> null
        }
        EditHtmlDialog(
            selector = targetSelector.ifEmpty { if (selectedTag.isNotEmpty()) "<$selectedTag>" else "" },
            initialHtml = htmlDraft,
            isReadOnly = readOnly,
            readOnlyReason = reason,
            theme = theme,
            hideStatusBar = hideStatusBar,
            hideSystemNavigation = hideSystemNavigation,
            onDismiss = { editHtmlText = null },
            onSave = { updated, onError ->
                DevToolsController.setOuterHtml(state.selectedNodeId, updated) { err ->
                    if (err == null) editHtmlText = null else onError(err)
                }
            }
        )
    }

    if (addStyleDialogOpen && state.selectedNodeId > 0) {
        EditStyleDialog(
            selector = targetSelector,
            initialProp = "",
            initialVal = "",
            allowDelete = false,
            theme = theme,
            hideStatusBar = hideStatusBar,
            hideSystemNavigation = hideSystemNavigation,
            onDismiss = { addStyleDialogOpen = false },
            onSave = { prop, value, _ ->
                addStyleDialogOpen = false
                if (prop.isNotBlank()) DevToolsController.setInlineStyle(state.selectedNodeId, prop, value, false)
            }
        )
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
    onEditInline: (CssDecl) -> Unit,
    onAddInline: () -> Unit,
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
                styles.inline.forEach { decl ->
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

private fun parseCssColor(value: String): Color? {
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

private val QuickCssProps = listOf(
    "color", "background-color", "display", "padding", "margin", "font-size", "border", "opacity", "width", "gap"
)

private const val MaxReadOnlyHtmlPreviewChars = 16_000
private const val MaxEditableHtmlChars = 80_000
private const val MaxPrettyPrintHtmlChars = 50_000

private fun formatCharSize(chars: Int): String =
    if (chars >= 1024) String.format(java.util.Locale.US, "%.1f KB", chars / 1024f) else "$chars ch"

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

private val AttrNameRegex = Regex("^[A-Za-z_:][A-Za-z0-9_.:-]*$")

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
            // Keep short single-text elements on one line (e.g. <span>Hello</span>)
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
private fun DialogSelectorHeader(selector: String, theme: DevToolsTheme) {
    if (selector.isBlank()) return
    Text(
        text = selector,
        fontSize = 11.sp,
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        color = theme.accent,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(theme.accent.copy(alpha = 0.10f))
            .padding(horizontal = 10.dp, vertical = 6.dp)
    )
}

@Composable
private fun MonospaceCodeField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    theme: DevToolsTheme,
    singleLine: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = theme.colors.secondaryText
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(theme.inputSurface)
                .border(0.8.dp, theme.colors.divider.copy(alpha = 0.8f), RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val fieldState = rememberSyncedTextFieldState(value, onValueChange)
            BasicTextField(
                state = fieldState,
                lineLimits = if (singleLine) TextFieldLineLimits.SingleLine else TextFieldLineLimits.MultiLine(maxHeightInLines = 6),
                textStyle = TextStyle(
                    color = theme.colors.onSurface,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    lineHeight = 17.sp
                ),
                cursorBrush = SolidColor(theme.accent),
                modifier = Modifier.weight(1f)
            )
            trailing?.invoke()
        }
    }
}

@Composable
private fun DevToolsDialogFooter(
    theme: DevToolsTheme,
    onCancel: () -> Unit,
    positiveLabel: String,
    positiveEnabled: Boolean,
    onPositive: () -> Unit,
    showDelete: Boolean = false,
    deleteEnabled: Boolean = true,
    onDelete: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (showDelete && onDelete != null) {
            TextButton(enabled = deleteEnabled, onClick = onDelete) {
                Text(
                    text = stringResource(R.string.action_delete),
                    color = if (deleteEnabled) theme.colors.colorError else theme.colors.secondaryText,
                    fontWeight = FontWeight.Medium
                )
            }
        }
        Spacer(Modifier.weight(1f))
        TextButton(onClick = onCancel) {
            Text(
                text = stringResource(R.string.action_cancel),
                color = theme.colors.primary,
                fontWeight = FontWeight.Medium
            )
        }
        TextButton(enabled = positiveEnabled, onClick = onPositive) {
            Text(
                text = positiveLabel,
                color = if (positiveEnabled) theme.colors.primary else theme.colors.secondaryText,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
private fun EditHtmlDialog(
    selector: String,
    initialHtml: String,
    isReadOnly: Boolean,
    readOnlyReason: String?,
    theme: DevToolsTheme,
    hideStatusBar: Boolean,
    hideSystemNavigation: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, (String) -> Unit) -> Unit
) {
    val context = LocalContext.current
    val fallbackErr = stringResource(R.string.devtools_html_update_failed)
    val previewTruncated = isReadOnly && initialHtml.length > MaxReadOnlyHtmlPreviewChars
    val displayedInitial = remember(initialHtml, previewTruncated) {
        if (previewTruncated) initialHtml.take(MaxReadOnlyHtmlPreviewChars) else initialHtml
    }
    var html by remember(displayedInitial) { mutableStateOf(displayedInitial) }
    var wrapLines by remember { mutableStateOf(true) }
    var errorMsg by remember(readOnlyReason) { mutableStateOf(readOnlyReason) }
    var saving by remember { mutableStateOf(false) }
    val vScroll = rememberScrollState()
    val hScroll = rememberScrollState()
    val dirty = !isReadOnly && html != displayedInitial
    val canPretty = !isReadOnly && html.length <= MaxPrettyPrintHtmlChars

    ModaFoxDialog(
        title = stringResource(R.string.devtools_edit_html),
        hideStatusBar = hideStatusBar,
        hideSystemNavigation = hideSystemNavigation,
        onDismiss = onDismiss,
        footer = {
            DevToolsDialogFooter(
                theme = theme,
                onCancel = onDismiss,
                positiveLabel = stringResource(R.string.action_save),
                positiveEnabled = !isReadOnly && !saving && dirty && html.isNotBlank(),
                onPositive = {
                    saving = true
                    errorMsg = null
                    onSave(html) { err ->
                        saving = false
                        errorMsg = err.ifBlank { fallbackErr }
                    }
                }
            )
        }
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            DialogSelectorHeader(selector, theme)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (canPretty) {
                    DevToolsFilterChip(
                        label = stringResource(R.string.devtools_pretty_print),
                        selected = false,
                        theme = theme,
                        onClick = { html = formatHtmlSnippet(html) }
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
                    onClick = { copyDevToolsText(context, if (dirty) html else initialHtml) }
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = formatCharSize(if (dirty) html.length else initialHtml.length),
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = theme.colors.secondaryText
                )
            }
            if (!errorMsg.isNullOrBlank()) {
                Text(
                    text = errorMsg!!,
                    fontSize = 11.sp,
                    color = theme.colors.colorError,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(theme.colors.colorErrorContainer.copy(alpha = 0.35f))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
            if (previewTruncated) {
                Text(
                    text = stringResource(R.string.devtools_html_preview_truncated),
                    fontSize = 10.5.sp,
                    color = theme.colors.secondaryText
                )
            }
            val htmlState = rememberSyncedTextFieldState(html) {
                html = it
                if (!isReadOnly) errorMsg = null
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 160.dp, max = 300.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(theme.inputSurface)
                    .border(0.8.dp, theme.colors.divider.copy(alpha = 0.85f), RoundedCornerShape(10.dp))
                    .verticalScroll(vScroll)
                    .then(if (!wrapLines) Modifier.horizontalScroll(hScroll) else Modifier)
                    .padding(10.dp)
            ) {
                BasicTextField(
                    state = htmlState,
                    readOnly = isReadOnly,
                    lineLimits = TextFieldLineLimits.MultiLine(),
                    textStyle = TextStyle(
                        color = theme.colors.onSurface,
                        fontSize = 11.5.sp,
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 16.5.sp
                    ),
                    cursorBrush = SolidColor(theme.accent),
                    modifier = if (wrapLines) Modifier.fillMaxWidth() else Modifier
                )
            }
        }
    }
}

@Composable
private fun EditAttrDialog(
    selector: String,
    existingAttrs: List<DomAttr>,
    theme: DevToolsTheme,
    hideStatusBar: Boolean,
    hideSystemNavigation: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, String, Boolean, String?, (String) -> Unit) -> Unit
) {
    val context = LocalContext.current
    val fallbackErr = stringResource(R.string.devtools_attr_update_failed)
    var originalName by remember { mutableStateOf(existingAttrs.firstOrNull()?.name) }
    var name by remember { mutableStateOf(existingAttrs.firstOrNull()?.name.orEmpty()) }
    var value by remember { mutableStateOf(existingAttrs.firstOrNull()?.value.orEmpty()) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }

    val trimmedName = name.trim()
    val nameValid = trimmedName.isEmpty() || AttrNameRegex.matches(trimmedName)
    val isEditingExisting = originalName != null && existingAttrs.any { it.name == originalName }
    val origValue = originalName?.let { on -> existingAttrs.firstOrNull { it.name == on }?.value }
    val isDirty = trimmedName != (originalName ?: "") || value != (origValue ?: "")
    val willOverwrite = trimmedName.isNotEmpty() && nameValid && trimmedName != originalName &&
        existingAttrs.any { it.name == trimmedName }

    ModaFoxDialog(
        title = stringResource(R.string.devtools_node_edit_attr),
        hideStatusBar = hideStatusBar,
        hideSystemNavigation = hideSystemNavigation,
        onDismiss = onDismiss,
        footer = {
            DevToolsDialogFooter(
                theme = theme,
                showDelete = isEditingExisting,
                deleteEnabled = !saving,
                onDelete = {
                    saving = true
                    errorMsg = null
                    onSave(originalName!!, "", true, null) { err ->
                        saving = false
                        errorMsg = err.ifBlank { fallbackErr }
                    }
                },
                onCancel = onDismiss,
                positiveLabel = stringResource(R.string.action_save),
                positiveEnabled = !saving && trimmedName.isNotEmpty() && nameValid && isDirty,
                onPositive = {
                    saving = true
                    errorMsg = null
                    onSave(trimmedName, value, false, originalName) { err ->
                        saving = false
                        errorMsg = err.ifBlank { fallbackErr }
                    }
                }
            )
        }
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            DialogSelectorHeader(selector, theme)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val newSelected = originalName == null
                Text(
                    text = stringResource(R.string.devtools_attr_new),
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    color = if (newSelected) theme.onAccent else theme.accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (newSelected) theme.accent else theme.accent.copy(alpha = 0.12f))
                        .clickable {
                            originalName = null
                            name = ""
                            value = ""
                            errorMsg = null
                        }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
                existingAttrs.forEach { attr ->
                    val selected = attr.name == originalName
                    Text(
                        text = attr.name,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = if (selected) theme.onAccent else theme.colors.onSurface,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (selected) theme.accent else theme.inputSurface)
                            .clickable {
                                originalName = attr.name
                                name = attr.name
                                value = attr.value
                                errorMsg = null
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
            if (!nameValid) {
                Text(
                    text = stringResource(R.string.devtools_attr_invalid_name),
                    fontSize = 11.sp,
                    color = theme.colors.colorError
                )
            } else if (!errorMsg.isNullOrBlank()) {
                Text(
                    text = errorMsg!!,
                    fontSize = 11.sp,
                    color = theme.colors.colorError
                )
            } else if (willOverwrite) {
                Text(
                    text = stringResource(R.string.devtools_attr_overwrite_warning, trimmedName),
                    fontSize = 11.sp,
                    color = theme.colors.colorError
                )
            }
            MonospaceCodeField(
                value = name,
                onValueChange = {
                    name = it
                    errorMsg = null
                },
                label = stringResource(R.string.devtools_attr_name),
                theme = theme,
                singleLine = true
            )
            MonospaceCodeField(
                value = value,
                onValueChange = {
                    value = it
                    errorMsg = null
                },
                label = stringResource(R.string.devtools_attr_value),
                theme = theme,
                singleLine = false,
                trailing = if (value.isNotEmpty()) {
                    {
                        Icon(
                            imageVector = Icons.Filled.ContentCopy,
                            contentDescription = stringResource(R.string.action_copy),
                            tint = theme.accent,
                            modifier = Modifier
                                .size(16.dp)
                                .clickable { copyDevToolsText(context, value) }
                        )
                    }
                } else null
            )
        }
    }
}

@Composable
private fun EditStyleDialog(
    selector: String,
    initialProp: String,
    initialVal: String,
    allowDelete: Boolean,
    theme: DevToolsTheme,
    hideStatusBar: Boolean,
    hideSystemNavigation: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, String, Boolean) -> Unit
) {
    var prop by remember { mutableStateOf(initialProp) }
    var value by remember { mutableStateOf(initialVal) }
    val previewColor = remember(value) { parseCssColor(value) }

    ModaFoxDialog(
        title = stringResource(R.string.devtools_add_style),
        hideStatusBar = hideStatusBar,
        hideSystemNavigation = hideSystemNavigation,
        onDismiss = onDismiss,
        footer = {
            DevToolsDialogFooter(
                theme = theme,
                showDelete = allowDelete && prop.isNotBlank(),
                onDelete = { onSave(prop.trim(), "", true) },
                onCancel = onDismiss,
                positiveLabel = stringResource(R.string.action_save),
                positiveEnabled = prop.isNotBlank(),
                onPositive = { onSave(prop.trim(), value.trim(), false) }
            )
        }
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            DialogSelectorHeader(selector, theme)
            if (initialProp.isEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    QuickCssProps.forEach { suggestion ->
                        val selected = prop == suggestion
                        Text(
                            text = suggestion,
                            fontSize = 10.5.sp,
                            fontFamily = FontFamily.Monospace,
                            color = if (selected) theme.onAccent else theme.accent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (selected) theme.accent else theme.accent.copy(alpha = 0.12f))
                                .clickable { prop = suggestion }
                                .padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }
            }
            MonospaceCodeField(
                value = prop,
                onValueChange = { prop = it },
                label = stringResource(R.string.devtools_css_property),
                theme = theme,
                singleLine = true
            )
            MonospaceCodeField(
                value = value,
                onValueChange = { value = it },
                label = stringResource(R.string.devtools_css_value),
                theme = theme,
                singleLine = true,
                trailing = if (previewColor != null) {
                    {
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(previewColor)
                                .border(0.8.dp, theme.colors.onSurface.copy(alpha = 0.35f), RoundedCornerShape(4.dp))
                        )
                    }
                } else null
            )
        }
    }
}
