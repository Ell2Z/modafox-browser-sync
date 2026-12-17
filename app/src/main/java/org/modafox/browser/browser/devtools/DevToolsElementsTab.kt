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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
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

private data class FlatDomRow(
    val node: DomNodeItem,
    val depth: Int,
    val isExpanded: Boolean
)

@Composable
internal fun DevToolsElementsTab(
    state: DevToolsUiState,
    modifier: Modifier = Modifier
) {
    val colors = LocalModaFoxColors.current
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
                if (state.domSearchQuery.isEmpty()) {
                    Text(
                        text = stringResource(R.string.devtools_dom_search_hint),
                        fontSize = 11.sp,
                        color = colors.secondaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = state.domSearchQuery,
                    onValueChange = { DevToolsController.searchDom(it) },
                    singleLine = true,
                    textStyle = TextStyle(color = colors.onSurface, fontSize = 11.sp, fontFamily = FontFamily.Monospace),
                    cursorBrush = SolidColor(colors.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { DevToolsController.searchDom(state.domSearchQuery) }),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            FilterChipButton(
                label = stringResource(R.string.devtools_elements_tree),
                selected = state.elementsSubTab == ElementsSubTab.TREE,
                onClick = { DevToolsController.setElementsSubTab(ElementsSubTab.TREE) }
            )
            FilterChipButton(
                label = stringResource(R.string.devtools_elements_styles),
                selected = state.elementsSubTab == ElementsSubTab.STYLES,
                onClick = { DevToolsController.setElementsSubTab(ElementsSubTab.STYLES) }
            )
            FilterChipButton(
                label = stringResource(R.string.devtools_elements_box),
                selected = state.elementsSubTab == ElementsSubTab.BOX_MODEL,
                onClick = { DevToolsController.setElementsSubTab(ElementsSubTab.BOX_MODEL) }
            )

            IconButton(
                onClick = { DevToolsController.refreshDom() },
                modifier = Modifier.size(28.dp)
            ) {
                Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.refresh), tint = colors.iconTint, modifier = Modifier.size(16.dp))
            }
        }

        if (state.domSearchHits.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.cardBackground.copy(alpha = 0.35f))
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.Search, contentDescription = null, tint = colors.primary, modifier = Modifier.size(13.dp))
                state.domSearchHits.forEach { hit ->
                    Text(
                        text = hit.label,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = if (hit.nodeId == state.selectedNodeId) colors.onPrimary else colors.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (hit.nodeId == state.selectedNodeId) colors.primary else colors.primary.copy(alpha = 0.12f))
                            .clickable { DevToolsController.focusDomPath(hit.nodeId, hit.path) }
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
            }
        }

        HorizontalDivider(thickness = 0.6.dp, color = colors.divider)

        when (state.elementsSubTab) {
            ElementsSubTab.TREE -> {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    if (flatTree.isEmpty()) {
                        item(key = "dom_empty") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = stringResource(R.string.devtools_dom_loading),
                                    fontSize = 12.sp,
                                    color = colors.secondaryText
                                )
                            }
                        }
                    } else {
                        items(flatTree, key = { it.node.nodeId }) { row ->
                            DomTreeRow(
                                row = row,
                                selected = row.node.nodeId == state.selectedNodeId,
                                onToggle = { DevToolsController.toggleDomNodeExpand(row.node.nodeId) },
                                onSelect = { DevToolsController.selectDomNode(row.node.nodeId) }
                            )
                        }
                    }
                }

                if (state.selectedNodeId > 0) {
                    HorizontalDivider(thickness = 0.6.dp, color = colors.divider)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colors.cardBackground)
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        NodeActionChip(Icons.Filled.CenterFocusStrong, stringResource(R.string.devtools_node_scroll)) {
                            DevToolsController.performNodeOp(state.selectedNodeId, "scroll")
                        }
                        NodeActionChip(Icons.Filled.ContentCopy, stringResource(R.string.devtools_node_copy_selector)) {
                            DevToolsController.performNodeOp(state.selectedNodeId, "selector") { sel ->
                                if (sel.isNotEmpty()) copyDevToolsText(context, sel)
                            }
                        }
                        NodeActionChip(Icons.Filled.ContentCopy, stringResource(R.string.devtools_node_copy_html)) {
                            DevToolsController.performNodeOp(state.selectedNodeId, "outerHtml") { html ->
                                if (html.isNotEmpty()) copyDevToolsText(context, html)
                            }
                        }
                        NodeActionChip(Icons.Filled.Edit, stringResource(R.string.devtools_node_edit_attr)) {
                            attrDialogOpen = true
                        }
                        NodeActionChip(Icons.Filled.Delete, stringResource(R.string.action_delete)) {
                            DevToolsController.performNodeOp(state.selectedNodeId, "remove")
                        }
                    }
                }
            }

            ElementsSubTab.STYLES -> {
                StylesSubPanel(
                    state = state,
                    onEditInline = { decl -> styleDialogTarget = decl },
                    onAddInline = { addStyleDialogOpen = true },
                    modifier = Modifier.weight(1f)
                )
            }

            ElementsSubTab.BOX_MODEL -> {
                BoxModelSubPanel(
                    styles = state.selectedStyles,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }

    if (attrDialogOpen && state.selectedNodeId > 0) {
        EditAttrDialog(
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
    onToggle: () -> Unit,
    onSelect: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    val node = row.node
    val tagColor = if (colors.isLight) Color(0xFF7C3AED) else Color(0xFFC4B5FD)
    val attrNameColor = if (colors.isLight) Color(0xFFB45309) else Color(0xFFFCD34D)
    val attrValColor = if (colors.isLight) Color(0xFF047857) else Color(0xFF6EE7B7)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (selected) colors.primary.copy(alpha = 0.14f) else Color.Transparent)
            .clickable(onClick = onSelect)
            .padding(start = (6 + row.depth * 14).dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (node.childCount > 0 && node.nodeType == 1) {
            Icon(
                imageVector = if (row.isExpanded) Icons.Filled.KeyboardArrowDown else Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = colors.secondaryText,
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
                color = colors.secondaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        } else {
            Row(
                modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("<${node.tag}", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = tagColor)
                if (node.idAttr.isNotEmpty()) {
                    Text(" id=", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = attrNameColor)
                    Text("\"${node.idAttr}\"", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = attrValColor)
                }
                if (node.classAttr.isNotEmpty()) {
                    Text(" class=", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = attrNameColor)
                    Text("\"${node.classAttr}\"", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = attrValColor)
                }
                Text(">", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = tagColor)
                if (node.inlineText.isNotEmpty() && !row.isExpanded) {
                    Text(
                        text = node.inlineText,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = colors.onSurface,
                        modifier = Modifier.padding(horizontal = 3.dp)
                    )
                    Text("</${node.tag}>", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = tagColor)
                } else if (!row.isExpanded && node.childCount > 0) {
                    Text("…", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = colors.secondaryText)
                    Text("</${node.tag}>", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = tagColor)
                }
                if (selected) {
                    Text(
                        text = " == \$0",
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = colors.primary,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun NodeActionChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(colors.background)
            .border(0.8.dp, colors.divider, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(icon, contentDescription = null, tint = colors.primary, modifier = Modifier.size(13.dp))
        Text(label, fontSize = 11.sp, color = colors.onSurface)
    }
}

@Composable
private fun StylesSubPanel(
    state: DevToolsUiState,
    onEditInline: (CssDecl) -> Unit,
    onAddInline: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalModaFoxColors.current
    val styles = state.selectedStyles
    var computedQuery by remember { mutableStateOf("") }

    if (styles == null) {
        Box(modifier = modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.devtools_styles_select_hint), fontSize = 12.sp, color = colors.secondaryText)
        }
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
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(key = "sel_hdr") {
            Text(
                text = styles.selector,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                color = colors.primary
            )
        }

        // element.style editable block
        item(key = "inline_block") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.cardBackground)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "element.style {",
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .clickable(onClick = onAddInline)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, tint = colors.primary, modifier = Modifier.size(14.dp))
                        Text(stringResource(R.string.devtools_add_style), fontSize = 11.sp, color = colors.primary)
                    }
                }
                styles.inline.forEach { decl ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(4.dp))
                            .clickable { onEditInline(decl) }
                            .padding(start = 10.dp, top = 2.dp, bottom = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("${decl.name}:", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = colors.primary)
                        Text(
                            text = decl.value + if (decl.important) " !important;" else ";",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = colors.onSurface
                        )
                    }
                }
                Text("}", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = colors.onSurface)
            }
        }

        if (styles.blockedSheets > 0) {
            item(key = "cors_note") {
                Text(
                    text = stringResource(R.string.devtools_blocked_stylesheets, styles.blockedSheets),
                    fontSize = 11.sp,
                    color = colors.secondaryText
                )
            }
        }

        items(styles.rules.size, key = { "rule_$it" }) { idx ->
            val rule = styles.rules[idx]
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.cardBackground)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        text = "${rule.selector} {",
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    Text(rule.source, fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = colors.secondaryText)
                }
                rule.declarations.forEach { decl ->
                    Text(
                        text = "  ${decl.name}: ${decl.value}${if (decl.important) " !important" else ""};",
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = colors.secondaryText
                    )
                }
                Text("}", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = colors.onSurface)
            }
        }

        item(key = "computed_header") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.devtools_computed_styles),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(6.dp))
                        .background(colors.cardBackground)
                        .border(0.8.dp, colors.divider, RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    if (computedQuery.isEmpty()) {
                        Text(stringResource(R.string.devtools_filter_hint), fontSize = 11.sp, color = colors.secondaryText)
                    }
                    BasicTextField(
                        value = computedQuery,
                        onValueChange = { computedQuery = it },
                        singleLine = true,
                        textStyle = TextStyle(color = colors.onSurface, fontSize = 11.sp, fontFamily = FontFamily.Monospace),
                        cursorBrush = SolidColor(colors.primary),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                FilterChipButton(
                    label = if (state.showingAllComputed) stringResource(R.string.devtools_computed_key) else stringResource(R.string.devtools_computed_all),
                    selected = state.showingAllComputed,
                    onClick = { DevToolsController.toggleAllComputedStyles() }
                )
            }
        }

        items(filteredComputed, key = { "comp_${it.name}" }) { decl ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(decl.name, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = colors.primary)
                Text(decl.value, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = colors.onSurface)
            }
            HorizontalDivider(thickness = 0.4.dp, color = colors.divider.copy(alpha = 0.4f))
        }
    }
}

@Composable
private fun BoxModelSubPanel(
    styles: ElementStylesSnapshot?,
    modifier: Modifier = Modifier
) {
    val colors = LocalModaFoxColors.current
    if (styles == null) {
        Box(modifier = modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.devtools_styles_select_hint), fontSize = 12.sp, color = colors.secondaryText)
        }
        return
    }
    val box = styles.box
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "${styles.selector}  (${box.width} × ${box.height})  @ (${box.x}, ${box.y})",
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            color = colors.secondaryText
        )

        // Margin layer
        BoxModelLayer(
            label = "margin",
            bg = Color(0xFFF6B26B).copy(alpha = 0.25f),
            border = Color(0xFFE69138),
            top = box.marginTop,
            right = box.marginRight,
            bottom = box.marginBottom,
            left = box.marginLeft
        ) {
            BoxModelLayer(
                label = "border",
                bg = Color(0xFFFFE599).copy(alpha = 0.25f),
                border = Color(0xFFF1C232),
                top = box.borderTop,
                right = box.borderRight,
                bottom = box.borderBottom,
                left = box.borderLeft
            ) {
                BoxModelLayer(
                    label = "padding",
                    bg = Color(0xFF93C47D).copy(alpha = 0.28f),
                    border = Color(0xFF6AA84F),
                    top = box.paddingTop,
                    right = box.paddingRight,
                    bottom = box.paddingBottom,
                    left = box.paddingLeft
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF6FA8DC).copy(alpha = 0.35f))
                            .border(1.dp, Color(0xFF3D85C6))
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "${box.width} × ${box.height}",
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = colors.onSurface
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
    content: @Composable () -> Unit
) {
    val colors = LocalModaFoxColors.current
    fun clean(s: String) = s.removeSuffix("px").let { if (it == "0") "–" else it }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(bg)
            .border(1.dp, border)
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Text(label, fontSize = 9.sp, fontFamily = FontFamily.Monospace, color = colors.secondaryText, modifier = Modifier.align(Alignment.CenterStart))
            Text(clean(top), fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = colors.onSurface, modifier = Modifier.align(Alignment.Center))
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(clean(left), fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = colors.onSurface, modifier = Modifier.padding(horizontal = 4.dp))
            Box(modifier = Modifier.weight(1f)) { content() }
            Text(clean(right), fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = colors.onSurface, modifier = Modifier.padding(horizontal = 4.dp))
        }
        Text(clean(bottom), fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = colors.onSurface)
    }
}

@Composable
private fun EditAttrDialog(
    onDismiss: () -> Unit,
    onSave: (String, String, Boolean) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var value by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.devtools_node_edit_attr)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.devtools_attr_name)) },
                    singleLine = true
                )
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    label = { Text(stringResource(R.string.devtools_attr_value)) },
                    singleLine = true
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { if (name.isNotBlank()) onSave(name.trim(), value, false) }) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            Row {
                if (name.isNotBlank()) {
                    TextButton(onClick = { onSave(name.trim(), "", true) }) {
                        Text(stringResource(R.string.action_delete))
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        }
    )
}

@Composable
private fun EditStyleDialog(
    initialProp: String,
    initialVal: String,
    allowDelete: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, String, Boolean) -> Unit
) {
    var prop by remember { mutableStateOf(initialProp) }
    var value by remember { mutableStateOf(initialVal) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.devtools_add_style)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = prop,
                    onValueChange = { prop = it },
                    label = { Text(stringResource(R.string.devtools_css_property)) },
                    singleLine = true
                )
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    label = { Text(stringResource(R.string.devtools_css_value)) },
                    singleLine = true
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { if (prop.isNotBlank()) onSave(prop.trim(), value.trim(), false) }) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            Row {
                if (allowDelete && prop.isNotBlank()) {
                    TextButton(onClick = { onSave(prop.trim(), "", true) }) {
                        Text(stringResource(R.string.action_delete))
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        }
    )
}
