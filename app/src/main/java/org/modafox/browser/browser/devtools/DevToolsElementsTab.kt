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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.modafox.browser.R
import org.modafox.browser.ui.ModaFoxDialog
import org.modafox.browser.ui.ModaFoxDialogActionFooter
import org.modafox.browser.ui.ModaFoxOutlinedTextField

private data class FlatDomRow(
    val node: DomNodeItem,
    val depth: Int,
    val isExpanded: Boolean
)

@Composable
internal fun DevToolsElementsTab(
    state: DevToolsUiState,
    theme: DevToolsTheme,
    hideStatusBar: Boolean,
    hideSystemNavigation: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var attrDialogOpen by remember { mutableStateOf(false) }
    var styleDialogTarget by remember { mutableStateOf<CssDecl?>(null) }
    var addStyleDialogOpen by remember { mutableStateOf(false) }

    val flatTree = remember(state.domRoot, state.expandedDomIds) {
        val out = ArrayList<FlatDomRow>(128)
        fun walk(node: DomNodeItem, depth: Int) {
            val expanded = node.nodeId in state.expandedDomIds
            out.add(FlatDomRow(node, depth, expanded))
            if (expanded) {
                node.children?.forEach { walk(it, depth + 1) }
            }
        }
        state.domRoot?.let { walk(it, 0) }
        out
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Toolbar: Search + Sub-tabs + Refresh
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
            }
        }

        if (state.domSearchHits.isNotEmpty()) {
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
                            .clickable { DevToolsController.focusDomPath(hit.nodeId, hit.path) }
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
        }

        HorizontalDivider(thickness = 0.6.dp, color = theme.colors.divider)

        when (state.elementsSubTab) {
            ElementsSubTab.TREE -> {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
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
                        items(flatTree, key = { it.node.nodeId }, contentType = { "dom_row" }) { row ->
                            DomTreeRow(
                                row = row,
                                selected = row.node.nodeId == state.selectedNodeId,
                                theme = theme,
                                onToggle = { DevToolsController.toggleDomNodeExpand(row.node.nodeId) },
                                onSelect = { DevToolsController.selectDomNode(row.node.nodeId) }
                            )
                        }
                    }
                }

                if (state.selectedNodeId > 0) {
                    HorizontalDivider(thickness = 0.6.dp, color = theme.colors.divider)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(theme.cardSurface)
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        NodeActionChip(Icons.Filled.CenterFocusStrong, stringResource(R.string.devtools_node_scroll), theme) {
                            DevToolsController.performNodeOp(state.selectedNodeId, "scroll")
                        }
                        NodeActionChip(Icons.Filled.ContentCopy, stringResource(R.string.devtools_node_copy_selector), theme) {
                            DevToolsController.performNodeOp(state.selectedNodeId, "selector") { sel ->
                                if (sel.isNotEmpty()) copyDevToolsText(context, sel)
                            }
                        }
                        NodeActionChip(Icons.Filled.ContentCopy, stringResource(R.string.devtools_node_copy_html), theme) {
                            DevToolsController.performNodeOp(state.selectedNodeId, "outerHtml") { html ->
                                if (html.isNotEmpty()) copyDevToolsText(context, html)
                            }
                        }
                        NodeActionChip(Icons.Filled.Edit, stringResource(R.string.devtools_node_edit_attr), theme) {
                            attrDialogOpen = true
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
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }

    if (attrDialogOpen && state.selectedNodeId > 0) {
        val selectedAttrs = remember(state.domRoot, state.selectedNodeId) {
            fun findAttrs(n: DomNodeItem?): List<DomAttr>? {
                if (n == null) return null
                if (n.nodeId == state.selectedNodeId) return n.attrs
                n.children?.forEach { ch -> findAttrs(ch)?.let { return it } }
                return null
            }
            findAttrs(state.domRoot).orEmpty()
        }
        EditAttrDialog(
            existingAttrs = selectedAttrs,
            theme = theme,
            hideStatusBar = hideStatusBar,
            hideSystemNavigation = hideSystemNavigation,
            onDismiss = { attrDialogOpen = false },
            onSave = { name, value, remove ->
                attrDialogOpen = false
                DevToolsController.setAttribute(state.selectedNodeId, name, value, remove)
            }
        )
    }

    val editingStyle = styleDialogTarget
    if (editingStyle != null && state.selectedNodeId > 0) {
        EditStyleDialog(
            initialProp = editingStyle.name,
            initialVal = editingStyle.value,
            allowDelete = true,
            hideStatusBar = hideStatusBar,
            hideSystemNavigation = hideSystemNavigation,
            onDismiss = { styleDialogTarget = null },
            onSave = { prop, value, remove ->
                styleDialogTarget = null
                DevToolsController.setInlineStyle(state.selectedNodeId, prop, value, remove)
            }
        )
    }

    if (addStyleDialogOpen && state.selectedNodeId > 0) {
        EditStyleDialog(
            initialProp = "",
            initialVal = "",
            allowDelete = false,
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (selected) theme.accent.copy(alpha = 0.14f) else Color.Transparent)
            .clickable(onClick = onSelect)
            .padding(start = (6 + row.depth * 14).dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (node.childCount > 0 && node.nodeType == 1) {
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

        if (node.nodeType != 1) {
            Text(
                text = node.inlineText,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                color = theme.colors.secondaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        } else {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("<${node.tag}", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = theme.syntaxTag)
                if (node.idAttr.isNotEmpty()) {
                    Text(" id=", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = theme.syntaxAttrName)
                    Text("\"${node.idAttr}\"", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = theme.syntaxAttrValue)
                }
                if (node.classAttr.isNotEmpty()) {
                    Text(" class=", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = theme.syntaxAttrName)
                    Text("\"${node.classAttr}\"", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = theme.syntaxAttrValue)
                }
                val extraAttrs = remember(node.attrs) {
                    node.attrs.filter { it.name != "id" && it.name != "class" }.take(2)
                }
                extraAttrs.forEach { attr ->
                    Text(" ${attr.name}=", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = theme.syntaxAttrName)
                    Text("\"${attr.value}\"", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = theme.syntaxAttrValue)
                }
                Text(">", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = theme.syntaxTag)
                if (node.inlineText.isNotEmpty() && !row.isExpanded) {
                    Text(
                        text = node.inlineText,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = theme.colors.onSurface,
                        modifier = Modifier.padding(horizontal = 3.dp)
                    )
                    Text("</${node.tag}>", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = theme.syntaxTag)
                } else if (!row.isExpanded && node.childCount > 0) {
                    Text("…", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = theme.colors.secondaryText)
                    Text("</${node.tag}>", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = theme.syntaxTag)
                }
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
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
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

    LazyColumn(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "sel_hdr", contentType = "selector") {
            Text(
                text = styles.selector,
                fontSize = 11.5.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                color = theme.accent,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(theme.accent.copy(alpha = 0.1f))
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            )
        }

        // element.style editable card
        item(key = "inline_block", contentType = "inline") {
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
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(theme.accent.copy(alpha = 0.12f))
                            .clickable(onClick = onAddInline)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, tint = theme.accent, modifier = Modifier.size(13.dp))
                        Text(stringResource(R.string.devtools_add_style), fontSize = 11.sp, fontWeight = FontWeight.Medium, color = theme.accent)
                    }
                }
                styles.inline.forEach { decl ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onEditInline(decl) }
                            .padding(start = 10.dp, top = 3.dp, bottom = 3.dp),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text("${decl.name}:", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = theme.accent)
                        Text(
                            text = decl.value + if (decl.important) " !important;" else ";",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = theme.colors.onSurface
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
                    Text(
                        text = "  ${decl.name}: ${decl.value}${if (decl.important) " !important" else ""};",
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = theme.colors.secondaryText
                    )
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
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(decl.name, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = theme.accent)
                Text(decl.value, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = theme.colors.onSurface)
            }
            HorizontalDivider(thickness = 0.4.dp, color = theme.colors.divider.copy(alpha = 0.4f))
        }
    }
}

@Composable
private fun BoxModelSubPanel(
    styles: ElementStylesSnapshot?,
    theme: DevToolsTheme,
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
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "${styles.selector}  (${box.width} × ${box.height})  @ (${box.x}, ${box.y})",
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            color = theme.colors.secondaryText
        )

        BoxModelLayer(
            label = "margin",
            bg = Color(0xFFF6B26B).copy(alpha = 0.24f),
            border = Color(0xFFE69138),
            top = box.marginTop,
            right = box.marginRight,
            bottom = box.marginBottom,
            left = box.marginLeft,
            theme = theme
        ) {
            BoxModelLayer(
                label = "border",
                bg = Color(0xFFFFE599).copy(alpha = 0.24f),
                border = Color(0xFFF1C232),
                top = box.borderTop,
                right = box.borderRight,
                bottom = box.borderBottom,
                left = box.borderLeft,
                theme = theme
            ) {
                BoxModelLayer(
                    label = "padding",
                    bg = Color(0xFF93C47D).copy(alpha = 0.26f),
                    border = Color(0xFF6AA84F),
                    top = box.paddingTop,
                    right = box.paddingRight,
                    bottom = box.paddingBottom,
                    left = box.paddingLeft,
                    theme = theme
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xFF6FA8DC).copy(alpha = 0.34f))
                            .border(1.dp, Color(0xFF3D85C6), RoundedCornerShape(6.dp))
                            .padding(vertical = 12.dp),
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
    theme: DevToolsTheme,
    content: @Composable () -> Unit
) {
    fun clean(s: String) = s.removeSuffix("px").let { if (it == "0") "–" else it }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(8.dp))
            .padding(5.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Text(label, fontSize = 9.sp, fontFamily = FontFamily.Monospace, color = theme.colors.secondaryText, modifier = Modifier.align(Alignment.CenterStart))
            Text(clean(top), fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = theme.colors.onSurface, modifier = Modifier.align(Alignment.Center))
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(clean(left), fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = theme.colors.onSurface, modifier = Modifier.padding(horizontal = 5.dp))
            Box(modifier = Modifier.weight(1f)) { content() }
            Text(clean(right), fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = theme.colors.onSurface, modifier = Modifier.padding(horizontal = 5.dp))
        }
        Text(clean(bottom), fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = theme.colors.onSurface)
    }
}

@Composable
private fun EditAttrDialog(
    existingAttrs: List<DomAttr>,
    theme: DevToolsTheme,
    hideStatusBar: Boolean,
    hideSystemNavigation: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, String, Boolean) -> Unit
) {
    var name by remember { mutableStateOf(existingAttrs.firstOrNull()?.name.orEmpty()) }
    var value by remember { mutableStateOf(existingAttrs.firstOrNull()?.value.orEmpty()) }
    ModaFoxDialog(
        title = stringResource(R.string.devtools_node_edit_attr),
        hideStatusBar = hideStatusBar,
        hideSystemNavigation = hideSystemNavigation,
        onDismiss = onDismiss,
        footer = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (name.isNotBlank()) {
                    TextButton(onClick = { onSave(name.trim(), "", true) }) {
                        Text(stringResource(R.string.action_delete))
                    }
                } else {
                    Spacer(Modifier.width(1.dp))
                }
                ModaFoxDialogActionFooter(
                    onCancel = onDismiss,
                    positiveLabel = stringResource(R.string.action_save),
                    positiveEnabled = name.isNotBlank(),
                    onPositive = { onSave(name.trim(), value, false) }
                )
            }
        }
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (existingAttrs.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    existingAttrs.forEach { attr ->
                        val selected = attr.name == name
                        Text(
                            text = attr.name,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = if (selected) theme.onAccent else theme.colors.onSurface,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (selected) theme.accent else theme.inputSurface)
                                .clickable {
                                    name = attr.name
                                    value = attr.value
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
            ModaFoxOutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.devtools_attr_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            ModaFoxOutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text(stringResource(R.string.devtools_attr_value)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun EditStyleDialog(
    initialProp: String,
    initialVal: String,
    allowDelete: Boolean,
    hideStatusBar: Boolean,
    hideSystemNavigation: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, String, Boolean) -> Unit
) {
    var prop by remember { mutableStateOf(initialProp) }
    var value by remember { mutableStateOf(initialVal) }
    ModaFoxDialog(
        title = stringResource(R.string.devtools_add_style),
        hideStatusBar = hideStatusBar,
        hideSystemNavigation = hideSystemNavigation,
        onDismiss = onDismiss,
        footer = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (allowDelete && prop.isNotBlank()) {
                    TextButton(onClick = { onSave(prop.trim(), "", true) }) {
                        Text(stringResource(R.string.action_delete))
                    }
                } else {
                    Spacer(Modifier.width(1.dp))
                }
                ModaFoxDialogActionFooter(
                    onCancel = onDismiss,
                    positiveLabel = stringResource(R.string.action_save),
                    positiveEnabled = prop.isNotBlank(),
                    onPositive = { onSave(prop.trim(), value.trim(), false) }
                )
            }
        }
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ModaFoxOutlinedTextField(
                value = prop,
                onValueChange = { prop = it },
                label = { Text(stringResource(R.string.devtools_css_property)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            ModaFoxOutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text(stringResource(R.string.devtools_css_value)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
