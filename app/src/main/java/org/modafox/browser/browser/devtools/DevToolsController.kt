package org.modafox.browser.browser.devtools

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import org.modafox.browser.browser.webview.ModaFoxGecko
import org.modafox.browser.browser.webview.ModaFoxWebView
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

object DevToolsController {
    private const val MAX_CONSOLE_ENTRIES = 500
    private const val MAX_NETWORK_ENTRIES = 300
    private const val MAX_REPL_HISTORY = 50

    private val entrySeq = AtomicLong(1L)
    private val sessions = ConcurrentHashMap<String, TabSession>()

    @Volatile
    private var activeTabId: String? = null

    private val _state = MutableStateFlow(DevToolsUiState())
    val state: StateFlow<DevToolsUiState> = _state.asStateFlow()

    init {
        ModaFoxGecko.devToolsNetListener = { extTabId, msg ->
            ModaFoxGecko.main.post { onWebRequestEvent(extTabId, msg) }
        }
    }

    private class TabSession(
        val tabId: String,
        val isIncognito: Boolean,
        var webViewRef: WeakReference<ModaFoxWebView>,
        var ui: DevToolsUiState
    )

    private fun isHttpOrFile(url: String): Boolean {
        val low = url.lowercase()
        return low.startsWith("http://") || low.startsWith("https://") || low.startsWith("file://")
    }

    private fun emitIfActive(session: TabSession) {
        if (session.tabId == activeTabId && sessions[session.tabId] === session) {
            _state.value = session.ui
        }
    }

    private fun currentSession(): TabSession? = activeTabId?.let { sessions[it] }

    fun isOpenFor(tabId: String?): Boolean = tabId != null && sessions[tabId]?.ui?.isOpen == true

    fun open(
        tabId: String,
        webView: ModaFoxWebView,
        pageUrl: String,
        isIncognito: Boolean = false,
        initialTab: DevToolsTab? = null,
        startPicker: Boolean = false
    ) {
        activeTabId = tabId
        val inspectable = isHttpOrFile(pageUrl)
        val session = sessions.getOrPut(tabId) {
            TabSession(
                tabId = tabId,
                isIncognito = isIncognito,
                webViewRef = WeakReference(webView),
                ui = DevToolsUiState(
                    isOpen = true,
                    tabId = tabId,
                    pageUrl = pageUrl,
                    isInspectablePage = inspectable
                )
            )
        }
        session.webViewRef = WeakReference(webView)
        bindViewListener(tabId, webView)

        val nextTab = initialTab ?: session.ui.activeTab
        session.ui = session.ui.copy(
            isOpen = true,
            pageUrl = pageUrl,
            isInspectablePage = inspectable,
            activeTab = if (startPicker) DevToolsTab.ELEMENTS else nextTab,
            dockMode = if (session.ui.dockMode == DevToolsDockMode.MINIMIZED) DevToolsDockMode.DOCKED else session.ui.dockMode
        )
        emitIfActive(session)

        ModaFoxGecko.main.postDelayed({
            if (sessions[tabId] !== session || activeTabId != tabId || !session.ui.isOpen) return@postDelayed
            val liveWv = session.webViewRef.get() ?: return@postDelayed
            liveWv.setDevToolsEnabled(true, session.ui.disableCache, session.ui.preserveLog)
            if (inspectable) {
                when {
                    startPicker -> togglePicker(true)
                    session.ui.activeTab == DevToolsTab.ELEMENTS -> refreshDomFor(session)
                    session.ui.activeTab == DevToolsTab.SOURCES -> refreshSourcesFor(session)
                    session.ui.activeTab == DevToolsTab.STORAGE -> refreshActiveStorageFor(session)
                    session.ui.activeTab == DevToolsTab.AUDIT -> refreshAuditFor(session)
                }
            }
        }, 48L)
    }

    fun close(tabId: String? = activeTabId) {
        val id = tabId ?: return
        val session = sessions.remove(id) ?: return
        session.ui = session.ui.copy(isOpen = false, pickerActive = false)
        session.webViewRef.get()?.let { wv ->
            wv.setDevToolsEnabled(false, disableCache = false, preserveLog = false)
            wv.devToolsEventListener = null
        }
        if (id == activeTabId) {
            _state.value = DevToolsUiState(isOpen = false, tabId = id)
        }
    }

    fun onActiveTabChanged(tabId: String?, webView: ModaFoxWebView?, pageUrl: String) {
        activeTabId = tabId
        if (tabId == null) {
            _state.value = DevToolsUiState()
            return
        }
        val session = sessions[tabId]
        if (session == null || !session.ui.isOpen) {
            _state.value = DevToolsUiState(isOpen = false, tabId = tabId, pageUrl = pageUrl)
            return
        }
        if (webView != null) {
            session.webViewRef = WeakReference(webView)
            bindViewListener(tabId, webView)
        }
        session.ui = session.ui.copy(pageUrl = pageUrl, isInspectablePage = isHttpOrFile(pageUrl))
        _state.value = session.ui
    }

    fun onTabClosed(tabId: String) {
        close(tabId)
    }

    fun closeIncognitoSessions() {
        val incognitoIds = sessions.entries.filter { it.value.isIncognito }.map { it.key }
        incognitoIds.forEach { close(it) }
    }

    fun onLocationChanged(tabId: String, url: String) {
        val session = sessions[tabId] ?: return
        val inspectable = isHttpOrFile(url)
        val sameUrl = session.ui.pageUrl == url
        val nextConsole = if (!session.ui.preserveLog && !sameUrl) emptyList() else session.ui.consoleEntries
        val nextNetwork = if (!session.ui.preserveLog && !sameUrl) emptyList() else session.ui.networkEntries
        session.ui = session.ui.copy(
            pageUrl = url,
            isInspectablePage = inspectable,
            consoleEntries = nextConsole,
            networkEntries = nextNetwork,
            domRoot = if (sameUrl) session.ui.domRoot else null,
            selectedStyles = if (sameUrl) session.ui.selectedStyles else null,
            selectedNodeId = if (sameUrl) session.ui.selectedNodeId else 0,
            canUndoDom = false,
            forcedPseudoStates = emptyMap(),
            disabledInlineStyles = emptyMap(),
            selectedNetworkId = if (!sameUrl && !session.ui.preserveLog) null else session.ui.selectedNetworkId,
            sources = if (sameUrl) session.ui.sources else emptyList(),
            selectedSourceUrl = if (sameUrl) session.ui.selectedSourceUrl else null,
            sourceContent = if (sameUrl) session.ui.sourceContent else "",
            sourceContentType = if (sameUrl) session.ui.sourceContentType else "",
            sourceLoading = if (sameUrl) session.ui.sourceLoading else false,
            sourceTruncated = if (sameUrl) session.ui.sourceTruncated else false,
            sourceSearchQuery = if (sameUrl) session.ui.sourceSearchQuery else "",
            cookies = if (sameUrl) session.ui.cookies else emptyList(),
            localStorage = if (sameUrl) session.ui.localStorage else emptyList(),
            sessionStorage = if (sameUrl) session.ui.sessionStorage else emptyList(),
            pageInfo = if (sameUrl) session.ui.pageInfo else null,
            appSnapshot = if (sameUrl) session.ui.appSnapshot else null,
            auditSnapshot = if (sameUrl) session.ui.auditSnapshot else null,
            emulation = EmulationState(),
            pickerActive = false
        )
        emitIfActive(session)
    }

    private fun bindViewListener(tabId: String, webView: ModaFoxWebView) {
        webView.devToolsEventListener = { msg ->
            sessions[tabId]?.let { onPageEvent(it, msg) }
        }
    }

    // ---- Navigation / Mode Controls ----
    fun selectTab(tab: DevToolsTab) {
        val session = currentSession() ?: return
        session.ui = session.ui.copy(activeTab = tab)
        emitIfActive(session)
        if (!session.ui.isInspectablePage) return
        when (tab) {
            DevToolsTab.ELEMENTS -> {
                if (session.ui.domRoot == null) refreshDom()
                if (session.ui.selectedNodeId > 0) highlightDomNode(session.ui.selectedNodeId)
            }
            DevToolsTab.SOURCES -> {
                highlightDomNode(0)
                if (session.ui.sources.isEmpty()) refreshSources()
            }
            DevToolsTab.STORAGE -> {
                highlightDomNode(0)
                refreshActiveStorage()
            }
            DevToolsTab.AUDIT -> {
                highlightDomNode(0)
                refreshAudit()
            }
            else -> highlightDomNode(0)
        }
    }

    fun setDockMode(mode: DevToolsDockMode) {
        val session = currentSession() ?: return
        session.ui = session.ui.copy(dockMode = mode)
        emitIfActive(session)
    }

    fun setPreserveLog(preserve: Boolean) {
        val session = currentSession() ?: return
        session.ui = session.ui.copy(preserveLog = preserve)
        session.webViewRef.get()?.devToolsPreserveLog = preserve
        emitIfActive(session)
    }

    // ---- Console & REPL ----
    fun setConsoleFilter(text: String) {
        val session = currentSession() ?: return
        session.ui = session.ui.copy(consoleFilterText = text)
        emitIfActive(session)
    }

    fun setConsoleLevelFilter(level: ConsoleLevel?) {
        val session = currentSession() ?: return
        session.ui = session.ui.copy(consoleLevelFilter = level)
        emitIfActive(session)
    }

    fun toggleConsoleTimestamps() {
        val session = currentSession() ?: return
        session.ui = session.ui.copy(consoleShowTimestamps = !session.ui.consoleShowTimestamps)
        emitIfActive(session)
    }

    fun clearConsole() {
        val session = currentSession() ?: return
        session.ui = session.ui.copy(consoleEntries = emptyList())
        emitIfActive(session)
    }

    fun runRepl(code: String) {
        val session = currentSession() ?: return
        val wv = session.webViewRef.get() ?: return
        val trimmed = code.trim()
        if (trimmed.isEmpty()) return

        val cmdId = "repl_" + entrySeq.incrementAndGet()
        val inEntry = ConsoleEntry(
            id = entrySeq.incrementAndGet(),
            level = ConsoleLevel.EVAL_IN,
            timestampMs = System.currentTimeMillis(),
            source = "",
            stack = "",
            args = listOf(InspectableValue("raw", trimmed)),
            cmdId = cmdId
        )
        val history = (listOf(trimmed) + session.ui.replHistory.filter { it != trimmed }).take(MAX_REPL_HISTORY)
        session.ui = session.ui.copy(
            consoleEntries = appendBounded(session.ui.consoleEntries, inEntry, MAX_CONSOLE_ENTRIES),
            replHistory = history
        )
        emitIfActive(session)
        wv.evalDevTools(cmdId, trimmed)
    }

    fun toggleExpandObject(entryId: Long, argIndex: Int, path: List<String>, objectId: Int) {
        val session = currentSession() ?: return
        val wv = session.webViewRef.get() ?: return
        if (objectId <= 0) return

        // Toggle collapse if already loaded
        val targetEntry = session.ui.consoleEntries.firstOrNull { it.id == entryId } ?: return
        val targetVal = findValueAtPath(targetEntry.args.getOrNull(argIndex), path)
        if (targetVal?.children != null) {
            updateConsoleValue(session, entryId, argIndex, path) { it.copy(isExpanded = !it.isExpanded) }
            return
        }

        wv.sendDevToolsCmd("expandObj", JSONObject().put("oid", objectId)) { res ->
            val arr = res?.optJSONArray("res") ?: return@sendDevToolsCmd
            val props = ArrayList<InspectableProperty>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                props.add(
                    InspectableProperty(
                        key = obj.optString("k"),
                        value = parseInspectableValue(obj.optJSONObject("v"))
                    )
                )
            }
            ModaFoxGecko.main.post {
                updateConsoleValue(session, entryId, argIndex, path) {
                    it.copy(children = props, isExpanded = true)
                }
            }
        }
    }

    private fun findValueAtPath(root: InspectableValue?, path: List<String>): InspectableValue? {
        var cur = root ?: return null
        for (k in path) {
            cur = cur.children?.firstOrNull { it.key == k }?.value ?: return null
        }
        return cur
    }

    private fun mapValueAtPath(
        node: InspectableValue,
        path: List<String>,
        depth: Int,
        transform: (InspectableValue) -> InspectableValue
    ): InspectableValue {
        if (depth >= path.size) return transform(node)
        val key = path[depth]
        val nextChildren = node.children?.map { prop ->
            if (prop.key == key) prop.copy(value = mapValueAtPath(prop.value, path, depth + 1, transform))
            else prop
        }
        return node.copy(children = nextChildren)
    }

    private fun updateConsoleValue(
        session: TabSession,
        entryId: Long,
        argIndex: Int,
        path: List<String>,
        transform: (InspectableValue) -> InspectableValue
    ) {
        val nextEntries = session.ui.consoleEntries.map { entry ->
            if (entry.id != entryId) entry
            else {
                val nextArgs = entry.args.mapIndexed { idx, v ->
                    if (idx == argIndex) mapValueAtPath(v, path, 0, transform) else v
                }
                entry.copy(args = nextArgs)
            }
        }
        session.ui = session.ui.copy(consoleEntries = nextEntries)
        emitIfActive(session)
    }

    // ---- Elements / DOM / Styles / Picker ----
    fun refreshDom() {
        val session = currentSession() ?: return
        refreshDomFor(session)
    }

    private fun refreshDomFor(session: TabSession) {
        val wv = session.webViewRef.get() ?: return
        wv.sendDevToolsCmd("domRoot") { res ->
            val data = res?.optJSONObject("res") ?: return@sendDevToolsCmd
            val root = parseDomNode(data.optJSONObject("root"))
            val selectedNid = data.optInt("selectedNid", 0)
            val pathArr = data.optJSONArray("selectedPath")
            val expanded = HashSet<Int>(session.ui.expandedDomIds)
            if (root != null) expanded.add(root.nodeId)
            if (pathArr != null) {
                for (i in 0 until pathArr.length()) expanded.add(pathArr.optInt(i))
            }
            ModaFoxGecko.main.post {
                if (sessions[session.tabId] !== session) return@post
                session.ui = session.ui.copy(
                    domRoot = root,
                    expandedDomIds = expanded,
                    selectedNodeId = if (selectedNid > 0) selectedNid else (root?.nodeId ?: 0)
                )
                emitIfActive(session)
                if (session.ui.selectedNodeId > 0) loadStylesFor(session, session.ui.selectedNodeId, session.ui.showingAllComputed)
            }
        }
    }

    fun toggleDomNodeExpand(nodeId: Int) {
        val session = currentSession() ?: return
        val wv = session.webViewRef.get() ?: return
        if (nodeId in session.ui.expandedDomIds) {
            session.ui = session.ui.copy(expandedDomIds = session.ui.expandedDomIds - nodeId)
            emitIfActive(session)
            return
        }
        val existing = findDomNode(session.ui.domRoot, nodeId)
        if (existing?.children != null) {
            session.ui = session.ui.copy(expandedDomIds = session.ui.expandedDomIds + nodeId)
            emitIfActive(session)
            return
        }
        wv.sendDevToolsCmd("domChildren", JSONObject().put("nid", nodeId)) { res ->
            val arr = res?.optJSONArray("res") ?: return@sendDevToolsCmd
            val children = ArrayList<DomNodeItem>(arr.length())
            for (i in 0 until arr.length()) {
                parseDomNode(arr.optJSONObject(i))?.let { children.add(it) }
            }
            ModaFoxGecko.main.post {
                val updatedRoot = session.ui.domRoot?.let { replaceDomChildren(it, nodeId, children) }
                session.ui = session.ui.copy(
                    domRoot = updatedRoot,
                    expandedDomIds = session.ui.expandedDomIds + nodeId
                )
                emitIfActive(session)
            }
        }
    }

    fun selectDomNode(nodeId: Int, jumpToElements: Boolean = false) {
        val session = currentSession() ?: return
        session.ui = session.ui.copy(
            selectedNodeId = nodeId,
            activeTab = if (jumpToElements) DevToolsTab.ELEMENTS else session.ui.activeTab
        )
        emitIfActive(session)
        loadStyles(nodeId, session.ui.showingAllComputed)
        highlightDomNode(nodeId)
    }

    fun highlightDomNode(nodeId: Int, layer: String = "all") {
        val session = currentSession() ?: return
        val wv = session.webViewRef.get() ?: return
        wv.sendDevToolsCmd("highlightNode", JSONObject().put("nid", nodeId).put("layer", layer))
    }

    fun setElementsSubTab(subTab: ElementsSubTab) {
        val session = currentSession() ?: return
        session.ui = session.ui.copy(elementsSubTab = subTab)
        emitIfActive(session)
        if ((subTab == ElementsSubTab.STYLES || subTab == ElementsSubTab.BOX_MODEL) && session.ui.selectedNodeId > 0) {
            loadStyles(session.ui.selectedNodeId, session.ui.showingAllComputed)
        }
    }

    fun toggleAllComputedStyles() {
        val session = currentSession() ?: return
        val next = !session.ui.showingAllComputed
        session.ui = session.ui.copy(showingAllComputed = next)
        emitIfActive(session)
        if (session.ui.selectedNodeId > 0) loadStyles(session.ui.selectedNodeId, next)
    }

    private fun loadStyles(nodeId: Int, allComputed: Boolean) {
        val session = currentSession() ?: return
        loadStylesFor(session, nodeId, allComputed)
    }

    private fun loadStylesFor(session: TabSession, nodeId: Int, allComputed: Boolean) {
        val wv = session.webViewRef.get() ?: return
        wv.sendDevToolsCmd("styles", JSONObject().put("nid", nodeId).put("all", allComputed)) { res ->
            val obj = res?.optJSONObject("res") ?: return@sendDevToolsCmd
            val parsed = parseStylesSnapshot(obj) ?: return@sendDevToolsCmd
            ModaFoxGecko.main.post {
                if (sessions[session.tabId] !== session) return@post
                session.ui = session.ui.copy(selectedStyles = parsed)
                emitIfActive(session)
            }
        }
    }

    fun setInlineStyle(nodeId: Int, prop: String, value: String, remove: Boolean = false) {
        val session = currentSession() ?: return
        val wv = session.webViewRef.get() ?: return
        wv.sendDevToolsCmd(
            "setStyle",
            JSONObject().put("nid", nodeId).put("prop", prop).put("val", value).put("rm", remove).put("all", session.ui.showingAllComputed)
        ) { res ->
            val obj = res?.optJSONObject("res") ?: return@sendDevToolsCmd
            val parsed = parseStylesSnapshot(obj) ?: return@sendDevToolsCmd
            ModaFoxGecko.main.post {
                session.ui = session.ui.copy(selectedStyles = parsed)
                emitIfActive(session)
            }
        }
    }

    fun toggleInlineStyleEnabled(nodeId: Int, decl: CssDecl, enable: Boolean) {
        val session = currentSession() ?: return
        val curDisabled = session.ui.disabledInlineStyles[nodeId].orEmpty()
        if (enable) {
            val nextDisabled = curDisabled.filterNot { it.name == decl.name }
            session.ui = session.ui.copy(
                disabledInlineStyles = if (nextDisabled.isEmpty()) session.ui.disabledInlineStyles - nodeId
                else session.ui.disabledInlineStyles + (nodeId to nextDisabled)
            )
            emitIfActive(session)
            setInlineStyle(nodeId, decl.name, decl.value, remove = false)
        } else {
            val nextDisabled = curDisabled.filterNot { it.name == decl.name } + decl
            session.ui = session.ui.copy(
                disabledInlineStyles = session.ui.disabledInlineStyles + (nodeId to nextDisabled)
            )
            emitIfActive(session)
            setInlineStyle(nodeId, decl.name, "", remove = true)
        }
    }

    fun togglePseudoState(nodeId: Int, state: String) {
        val session = currentSession() ?: return
        val wv = session.webViewRef.get() ?: return
        val cur = session.ui.forcedPseudoStates[nodeId].orEmpty()
        val enable = state !in cur
        val nextSet = if (enable) cur + state else cur - state
        session.ui = session.ui.copy(
            forcedPseudoStates = if (nextSet.isEmpty()) session.ui.forcedPseudoStates - nodeId
            else session.ui.forcedPseudoStates + (nodeId to nextSet)
        )
        emitIfActive(session)
        wv.sendDevToolsCmd(
            "forcePseudo",
            JSONObject().put("nid", nodeId).put("state", state).put("on", enable).put("all", session.ui.showingAllComputed)
        ) { res ->
            val obj = res?.optJSONObject("res")?.optJSONObject("styles") ?: return@sendDevToolsCmd
            val parsed = parseStylesSnapshot(obj) ?: return@sendDevToolsCmd
            ModaFoxGecko.main.post {
                session.ui = session.ui.copy(selectedStyles = parsed)
                emitIfActive(session)
            }
        }
    }

    fun fetchNodeAttributes(nodeId: Int, callback: (List<DomAttr>?) -> Unit) {
        val session = currentSession() ?: run { callback(null); return }
        val wv = session.webViewRef.get() ?: run { callback(null); return }
        wv.sendDevToolsCmd("getAttrs", JSONObject().put("nid", nodeId)) { res ->
            val obj = res?.optJSONObject("res")
            if (obj == null || !obj.optBoolean("ok", false)) {
                ModaFoxGecko.main.post { callback(null) }
                return@sendDevToolsCmd
            }
            val arr = obj.optJSONArray("attrs")
            val out = ArrayList<DomAttr>(arr?.length() ?: 0)
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    out.add(DomAttr(o.optString("n"), o.optString("v")))
                }
            }
            ModaFoxGecko.main.post { callback(out) }
        }
    }

    fun setOuterHtml(nodeId: Int, html: String, onResult: ((String?) -> Unit)? = null) {
        val session = currentSession() ?: return
        val wv = session.webViewRef.get() ?: return
        wv.sendDevToolsCmd("setOuterHtml", JSONObject().put("nid", nodeId).put("html", html)) { res ->
            val obj = res?.optJSONObject("res")
            val ok = obj?.optBoolean("ok", false) ?: false
            val err = if (ok) null else obj?.optString("err").orEmpty()
            val canUndo = obj?.optBoolean("canUndo") ?: session.ui.canUndoDom
            val newNid = obj?.optInt("newNid", 0) ?: 0
            ModaFoxGecko.main.post {
                if (sessions[session.tabId] !== session) return@post
                session.ui = session.ui.copy(
                    canUndoDom = canUndo,
                    selectedNodeId = if (ok && newNid > 0) newNid else session.ui.selectedNodeId
                )
                emitIfActive(session)
                if (ok) refreshDomFor(session)
                onResult?.invoke(err)
            }
        }
    }

    fun undoDomEdit() {
        val session = currentSession() ?: return
        val wv = session.webViewRef.get() ?: return
        wv.sendDevToolsCmd("undoDom") { res ->
            val obj = res?.optJSONObject("res")
            val canUndo = obj?.optBoolean("canUndo") ?: false
            ModaFoxGecko.main.post {
                if (sessions[session.tabId] !== session) return@post
                session.ui = session.ui.copy(canUndoDom = canUndo)
                emitIfActive(session)
                refreshDomFor(session)
            }
        }
    }

    fun setAttribute(
        nodeId: Int,
        name: String,
        value: String,
        remove: Boolean = false,
        oldName: String? = null,
        onResult: ((String?) -> Unit)? = null
    ) {
        val session = currentSession() ?: return
        val wv = session.webViewRef.get() ?: return
        val payload = JSONObject()
            .put("nid", nodeId)
            .put("name", name)
            .put("val", value)
            .put("rm", remove)
        if (!oldName.isNullOrBlank()) payload.put("oldName", oldName)
        wv.sendDevToolsCmd("setAttr", payload) { res ->
            val resObj = res?.optJSONObject("res")
            if (resObj == null) {
                ModaFoxGecko.main.post { onResult?.invoke("") }
                return@sendDevToolsCmd
            }
            if (resObj.has("ok") && !resObj.optBoolean("ok")) {
                val err = resObj.optString("err")
                ModaFoxGecko.main.post { onResult?.invoke(err) }
                return@sendDevToolsCmd
            }
            val updated = parseDomNode(resObj.optJSONObject("node") ?: resObj)
            val canUndo = resObj.optBoolean("canUndo", session.ui.canUndoDom)
            ModaFoxGecko.main.post {
                if (sessions[session.tabId] !== session) return@post
                val nextRoot = if (updated != null) {
                    session.ui.domRoot?.let { replaceDomNodeMetadata(it, updated) }
                } else session.ui.domRoot
                session.ui = session.ui.copy(domRoot = nextRoot, canUndoDom = canUndo)
                emitIfActive(session)
                loadStylesFor(session, nodeId, session.ui.showingAllComputed)
                onResult?.invoke(null)
            }
        }
    }

    fun performNodeOp(nodeId: Int, op: String, onTextResult: ((String) -> Unit)? = null) {
        val session = currentSession() ?: return
        val wv = session.webViewRef.get() ?: return
        if (op == "scroll" && session.ui.dockMode == DevToolsDockMode.EXPANDED) {
            session.ui = session.ui.copy(dockMode = DevToolsDockMode.DOCKED)
            emitIfActive(session)
        }
        wv.sendDevToolsCmd("nodeOp", JSONObject().put("nid", nodeId).put("op", op)) { res ->
            if (op == "remove") {
                val canUndo = res?.optJSONObject("res")?.optBoolean("canUndo") ?: true
                ModaFoxGecko.main.post {
                    if (sessions[session.tabId] !== session) return@post
                    session.ui = session.ui.copy(canUndoDom = canUndo)
                    emitIfActive(session)
                    refreshDomFor(session)
                }
            } else if (onTextResult != null) {
                val txt = res?.optString("res").orEmpty()
                ModaFoxGecko.main.post { onTextResult(txt) }
            }
        }
    }

    fun searchDom(query: String) {
        val session = currentSession() ?: return
        session.ui = session.ui.copy(domSearchQuery = query)
        emitIfActive(session)
        val wv = session.webViewRef.get() ?: return
        if (query.isBlank()) {
            session.ui = session.ui.copy(domSearchHits = emptyList())
            emitIfActive(session)
            return
        }
        wv.sendDevToolsCmd("domSearch", JSONObject().put("q", query)) { res ->
            val arr = res?.optJSONArray("res") ?: return@sendDevToolsCmd
            val hits = ArrayList<DomSearchHit>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val pathArr = o.optJSONArray("path")
                val path = ArrayList<Int>(pathArr?.length() ?: 0)
                if (pathArr != null) {
                    for (j in 0 until pathArr.length()) path.add(pathArr.optInt(j))
                }
                hits.add(DomSearchHit(o.optInt("nid"), o.optString("label"), path))
            }
            ModaFoxGecko.main.post {
                session.ui = session.ui.copy(domSearchHits = hits)
                emitIfActive(session)
            }
        }
    }

    fun focusDomPath(nodeId: Int, path: List<Int>, scrollIntoView: Boolean = false) {
        val session = currentSession() ?: return
        val wv = session.webViewRef.get() ?: return
        val expanded = session.ui.expandedDomIds + path.dropLast(1)
        session.ui = session.ui.copy(expandedDomIds = expanded, selectedNodeId = nodeId)
        emitIfActive(session)
        loadStyles(nodeId, session.ui.showingAllComputed)
        if (scrollIntoView) {
            performNodeOp(nodeId, "scroll")
        } else {
            highlightDomNode(nodeId)
        }

        // Load missing ancestors strictly top-down so child replacements never miss an unloaded parent.
        val ancestors = path.dropLast(1)
        fun loadStep(index: Int) {
            if (index >= ancestors.size) return
            val pid = ancestors[index]
            if (findDomNode(session.ui.domRoot, pid)?.children != null) {
                loadStep(index + 1)
                return
            }
            wv.sendDevToolsCmd("domChildren", JSONObject().put("nid", pid)) { res ->
                val arr = res?.optJSONArray("res")
                val children = ArrayList<DomNodeItem>(arr?.length() ?: 0)
                if (arr != null) {
                    for (i in 0 until arr.length()) parseDomNode(arr.optJSONObject(i))?.let { children.add(it) }
                }
                ModaFoxGecko.main.post {
                    val nextRoot = session.ui.domRoot?.let { replaceDomChildren(it, pid, children) }
                    if (nextRoot != null) {
                        session.ui = session.ui.copy(domRoot = nextRoot)
                        emitIfActive(session)
                    }
                    loadStep(index + 1)
                }
            }
        }
        loadStep(0)
    }

    fun togglePicker(force: Boolean? = null) {
        val session = currentSession() ?: return
        val wv = session.webViewRef.get() ?: return
        val next = force ?: !session.ui.pickerActive
        session.ui = session.ui.copy(
            pickerActive = next,
            dockMode = if (next) DevToolsDockMode.MINIMIZED else (
                if (session.ui.dockMode == DevToolsDockMode.MINIMIZED) DevToolsDockMode.DOCKED else session.ui.dockMode
                )
        )
        emitIfActive(session)
        wv.sendDevToolsCmd("picker", JSONObject().put("on", next))
    }

    // ---- Network ----
    fun clearNetwork() {
        val session = currentSession() ?: return
        session.ui = session.ui.copy(networkEntries = emptyList(), selectedNetworkId = null)
        emitIfActive(session)
    }

    fun setNetworkFilter(type: NetworkFilterType? = null, text: String? = null) {
        val session = currentSession() ?: return
        session.ui = session.ui.copy(
            networkFilterType = type ?: session.ui.networkFilterType,
            networkFilterText = text ?: session.ui.networkFilterText
        )
        emitIfActive(session)
    }

    fun setDisableCache(disable: Boolean) {
        val session = currentSession() ?: return
        session.ui = session.ui.copy(disableCache = disable)
        session.webViewRef.get()?.setDevToolsDisableCache(disable)
        emitIfActive(session)
    }

    fun setRedactSecrets(redact: Boolean) {
        val session = currentSession() ?: return
        session.ui = session.ui.copy(redactSecrets = redact)
        emitIfActive(session)
    }

    fun setNetworkSort(mode: NetworkSortMode) {
        val session = currentSession() ?: return
        session.ui = session.ui.copy(networkSortMode = mode)
        emitIfActive(session)
    }

    fun replayNetworkRequest(entry: NetworkEntry) {
        val session = currentSession() ?: return
        val wv = session.webViewRef.get() ?: return
        val headersArr = JSONArray()
        entry.requestHeaders.forEach { h ->
            headersArr.put(JSONObject().put("n", h.name).put("v", h.value))
        }
        val payload = JSONObject()
            .put("url", entry.url)
            .put("method", entry.method)
            .put("headers", headersArr)
            .put("body", entry.requestBody)
        wv.sendDevToolsCmd("replayReq", payload) { res ->
            val ok = res?.optBoolean("ok", false) ?: false
            val msgText = if (ok) {
                val status = res.optJSONObject("res")?.optInt("status", 0) ?: 0
                "Replayed ${entry.method.uppercase()} ${entry.displayName()} → HTTP $status"
            } else {
                val err = res?.optString("res").orEmpty().ifEmpty { "Failed" }
                "Replay failed for ${entry.method.uppercase()} ${entry.displayName()}: $err"
            }
            ModaFoxGecko.main.post {
                val logEntry = ConsoleEntry(
                    id = entrySeq.incrementAndGet(),
                    level = if (ok) ConsoleLevel.INFO else ConsoleLevel.ERROR,
                    timestampMs = System.currentTimeMillis(),
                    source = "replay",
                    stack = "",
                    args = listOf(InspectableValue(if (ok) "str" else "err", msgText))
                )
                session.ui = session.ui.copy(
                    consoleEntries = appendBounded(session.ui.consoleEntries, logEntry, MAX_CONSOLE_ENTRIES)
                )
                emitIfActive(session)
            }
        }
    }

    fun fetchNetworkImageBytes(url: String, callback: (ByteArray?) -> Unit) {
        val session = currentSession() ?: run { callback(null); return }
        val wv = session.webViewRef.get() ?: run { callback(null); return }
        wv.sendDevToolsCmd("fetchImage", JSONObject().put("url", url)) { res ->
            val obj = res?.optJSONObject("res")
            val b64 = if (obj?.optBoolean("ok") == true) obj.optString("b64") else ""
            val bytes = if (b64.isNotEmpty()) {
                runCatching { android.util.Base64.decode(b64, android.util.Base64.DEFAULT) }.getOrNull()
            } else null
            callback(bytes)
        }
    }

    // ---- Sources ----
    fun setSourcesFilter(type: SourceFilterType? = null, text: String? = null) {
        val session = currentSession() ?: return
        session.ui = session.ui.copy(
            sourcesFilterType = type ?: session.ui.sourcesFilterType,
            sourcesFilterText = text ?: session.ui.sourcesFilterText
        )
        emitIfActive(session)
    }

    fun refreshSources() {
        val session = currentSession() ?: return
        refreshSourcesFor(session)
    }

    private fun refreshSourcesFor(session: TabSession) {
        val wv = session.webViewRef.get() ?: return
        wv.sendDevToolsCmd("listSources") { res ->
            val arr = res?.optJSONArray("res")
            val parsed = ArrayList<SourceFileItem>(arr?.length() ?: 0)
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val u = o.optString("u")
                    if (u.isEmpty()) continue
                    parsed.add(
                        SourceFileItem(
                            url = u,
                            resourceType = o.optString("t", "other"),
                            sizeBytes = o.optLong("sz", 0L),
                            durationMs = o.optLong("dur", 0L)
                        )
                    )
                }
            }
            ModaFoxGecko.main.post {
                val merged = LinkedHashMap<String, SourceFileItem>()
                parsed.forEach { merged[it.url] = it }
                session.ui.networkEntries.forEach { net ->
                    if (net.resourceType in setOf("document", "script", "stylesheet", "xhr") && net.url !in merged) {
                        merged[net.url] = SourceFileItem(
                            url = net.url,
                            resourceType = net.resourceType,
                            sizeBytes = net.contentLengthBytes(),
                            durationMs = net.durationMs
                        )
                    }
                }
                session.ui = session.ui.copy(sources = merged.values.toList())
                emitIfActive(session)
            }
        }
    }

    fun openSource(url: String) {
        val session = currentSession() ?: return
        val cached = session.ui.networkEntries.lastOrNull { it.url == url && it.responseBody.isNotEmpty() }
        if (cached != null) {
            val ct = cached.responseHeaders.firstOrNull { it.name.equals("content-type", ignoreCase = true) }?.value.orEmpty()
            session.ui = session.ui.copy(
                selectedSourceUrl = url,
                sourceContent = cached.responseBody,
                sourceContentType = ct,
                sourceLoading = false,
                sourceTruncated = false,
                sourcePretty = false,
                sourceSearchQuery = ""
            )
            emitIfActive(session)
            return
        }
        val wv = session.webViewRef.get() ?: return
        session.ui = session.ui.copy(
            selectedSourceUrl = url,
            sourceContent = "",
            sourceContentType = "",
            sourceLoading = true,
            sourceTruncated = false,
            sourcePretty = false,
            sourceSearchQuery = ""
        )
        emitIfActive(session)
        wv.sendDevToolsCmd("fetchSource", JSONObject().put("url", url)) { res ->
            val obj = res?.optJSONObject("res")
            val text = obj?.optString("text") ?: (res?.optString("res").orEmpty().ifEmpty { "Unable to load resource." })
            val ct = obj?.optString("ct").orEmpty()
            val truncated = obj?.optBoolean("trunc") ?: false
            ModaFoxGecko.main.post {
                if (session.ui.selectedSourceUrl == url) {
                    session.ui = session.ui.copy(
                        sourceContent = text,
                        sourceContentType = ct,
                        sourceLoading = false,
                        sourceTruncated = truncated
                    )
                    emitIfActive(session)
                }
            }
        }
    }

    fun closeSource() {
        val session = currentSession() ?: return
        session.ui = session.ui.copy(
            selectedSourceUrl = null,
            sourceContent = "",
            sourceContentType = "",
            sourceLoading = false,
            sourceTruncated = false,
            sourceSearchQuery = ""
        )
        emitIfActive(session)
    }

    fun toggleSourcePretty() {
        val session = currentSession() ?: return
        session.ui = session.ui.copy(sourcePretty = !session.ui.sourcePretty)
        emitIfActive(session)
    }

    fun setSourceSearch(query: String) {
        val session = currentSession() ?: return
        session.ui = session.ui.copy(sourceSearchQuery = query)
        emitIfActive(session)
    }

    fun selectNetworkRequest(requestId: String?) {
        val session = currentSession() ?: return
        session.ui = session.ui.copy(selectedNetworkId = requestId)
        emitIfActive(session)
    }

    // ---- Storage & Page Info ----
    fun setStorageSubTab(subTab: StorageSubTab) {
        val session = currentSession() ?: return
        session.ui = session.ui.copy(storageSubTab = subTab)
        emitIfActive(session)
        refreshActiveStorage()
    }

    fun refreshActiveStorage() {
        val session = currentSession() ?: return
        refreshActiveStorageFor(session)
    }

    private fun refreshActiveStorageFor(session: TabSession) {
        when (session.ui.storageSubTab) {
            StorageSubTab.COOKIES -> refreshCookiesFor(session)
            StorageSubTab.LOCAL_STORAGE -> refreshWebStorageFor(session, "local")
            StorageSubTab.SESSION_STORAGE -> refreshWebStorageFor(session, "session")
            StorageSubTab.APP -> refreshAppSnapshotFor(session)
            StorageSubTab.PAGE_INFO -> refreshPageInfoFor(session)
        }
    }

    fun refreshAppSnapshot() {
        val session = currentSession() ?: return
        refreshAppSnapshotFor(session)
    }

    private fun refreshAppSnapshotFor(session: TabSession) {
        val wv = session.webViewRef.get() ?: return
        wv.sendDevToolsCmd("appSnapshot") { res ->
            val obj = res?.optJSONObject("res") ?: return@sendDevToolsCmd
            val parsed = parseAppSnapshot(obj)
            ModaFoxGecko.main.post {
                session.ui = session.ui.copy(appSnapshot = parsed)
                emitIfActive(session)
            }
        }
    }

    fun runAppOp(op: String, target: String = "") {
        val session = currentSession() ?: return
        val wv = session.webViewRef.get() ?: return
        wv.sendDevToolsCmd("appOp", JSONObject().put("op", op).put("target", target)) { res ->
            val obj = res?.optJSONObject("res")
            val parsed = obj?.let { parseAppSnapshot(it) }
            ModaFoxGecko.main.post {
                if (parsed != null) session.ui = session.ui.copy(appSnapshot = parsed)
                if (op == "clearSiteData") {
                    session.ui = session.ui.copy(localStorage = emptyList(), sessionStorage = emptyList())
                }
                emitIfActive(session)
            }
        }
        if (op == "clearSiteData") {
            clearDomainCookies()
        }
    }

    private fun parseAppSnapshot(obj: JSONObject): AppSnapshot {
        val swArr = obj.optJSONArray("sws")
        val sws = ArrayList<SwItem>(swArr?.length() ?: 0)
        if (swArr != null) {
            for (i in 0 until swArr.length()) {
                val o = swArr.optJSONObject(i) ?: continue
                sws.add(SwItem(o.optString("scope"), o.optString("script"), o.optString("state")))
            }
        }
        val cArr = obj.optJSONArray("caches")
        val caches = ArrayList<CacheItem>(cArr?.length() ?: 0)
        if (cArr != null) {
            for (i in 0 until cArr.length()) {
                val o = cArr.optJSONObject(i) ?: continue
                caches.add(CacheItem(o.optString("name"), o.optInt("count")))
            }
        }
        val idbArr = obj.optJSONArray("idbs")
        val idbs = ArrayList<IdbItem>(idbArr?.length() ?: 0)
        if (idbArr != null) {
            for (i in 0 until idbArr.length()) {
                val o = idbArr.optJSONObject(i) ?: continue
                idbs.add(IdbItem(o.optString("name"), o.optLong("ver")))
            }
        }
        return AppSnapshot(
            serviceWorkers = sws,
            caches = caches,
            indexedDbs = idbs,
            manifestUrl = obj.optString("manifestUrl"),
            manifestJson = obj.optString("manifestJson")
        )
    }

    // ---- Audit & Emulation ----
    fun setAuditSubTab(subTab: AuditSubTab) {
        val session = currentSession() ?: return
        session.ui = session.ui.copy(auditSubTab = subTab)
        emitIfActive(session)
        if (subTab != AuditSubTab.EMULATE) refreshAudit()
    }

    fun refreshAudit() {
        val session = currentSession() ?: return
        refreshAuditFor(session)
    }

    private fun refreshAuditFor(session: TabSession) {
        val wv = session.webViewRef.get() ?: return
        wv.sendDevToolsCmd("auditSnapshot") { res ->
            val o = res?.optJSONObject("res") ?: return@sendDevToolsCmd
            val metasArr = o.optJSONArray("metas")
            val metas = ArrayList<MetaTagItem>(metasArr?.length() ?: 0)
            if (metasArr != null) {
                for (i in 0 until metasArr.length()) {
                    val m = metasArr.optJSONObject(i) ?: continue
                    metas.add(MetaTagItem(m.optString("k"), m.optString("v")))
                }
            }
            val ldArr = o.optJSONArray("jsonLd")
            val jsonLd = ArrayList<String>(ldArr?.length() ?: 0)
            if (ldArr != null) {
                for (i in 0 until ldArr.length()) {
                    val s = ldArr.optString(i)
                    if (s.isNotEmpty()) jsonLd.add(s)
                }
            }
            val snap = AuditSnapshot(
                fcpMs = o.optInt("fcp", -1),
                lcpMs = o.optInt("lcp", -1),
                cls = o.optDouble("cls", 0.0).toFloat(),
                longTasks = o.optInt("longTasks", 0),
                domNodes = o.optInt("domNodes", 0),
                brokenImgs = o.optInt("brokenImgs", 0),
                missingAlt = o.optInt("missingAlt", 0),
                unlabeledInputs = o.optInt("unlabeledInputs", 0),
                h1Count = o.optInt("h1Count", 0),
                mixedContent = o.optInt("mixedContent", 0),
                hasTitle = o.optBoolean("hasTitle"),
                hasDesc = o.optBoolean("hasDesc"),
                hasViewport = o.optBoolean("hasViewport"),
                hasLang = o.optBoolean("hasLang"),
                isHttps = o.optBoolean("isHttps"),
                metas = metas,
                jsonLd = jsonLd
            )
            ModaFoxGecko.main.post {
                session.ui = session.ui.copy(auditSnapshot = snap)
                emitIfActive(session)
            }
        }
    }

    fun updateEmulation(transform: (EmulationState) -> EmulationState) {
        val session = currentSession() ?: return
        val wv = session.webViewRef.get() ?: return
        val next = transform(session.ui.emulation)
        session.ui = session.ui.copy(emulation = next)
        emitIfActive(session)
        wv.sendDevToolsCmd(
            "setEmulation",
            JSONObject()
                .put("scheme", next.colorScheme)
                .put("reducedMotion", next.reducedMotion)
                .put("printMedia", next.printMedia)
                .put("maxWidth", next.maxWidthPx)
        )
    }

    fun refreshWebStorage(kind: String) {
        val session = currentSession() ?: return
        refreshWebStorageFor(session, kind)
    }

    private fun refreshWebStorageFor(session: TabSession, kind: String) {
        val wv = session.webViewRef.get() ?: return
        wv.sendDevToolsCmd("storageList", JSONObject().put("kind", kind)) { res ->
            val arr = res?.optJSONArray("res") ?: return@sendDevToolsCmd
            val items = parseStorageList(arr)
            ModaFoxGecko.main.post {
                session.ui = if (kind == "session") session.ui.copy(sessionStorage = items)
                else session.ui.copy(localStorage = items)
                emitIfActive(session)
            }
        }
    }

    fun storageOp(kind: String, op: String, key: String = "", value: String = "") {
        val session = currentSession() ?: return
        val wv = session.webViewRef.get() ?: return
        wv.sendDevToolsCmd(
            "storageOp",
            JSONObject().put("kind", kind).put("op", op).put("key", key).put("val", value)
        ) { res ->
            val arr = res?.optJSONArray("res") ?: return@sendDevToolsCmd
            val items = parseStorageList(arr)
            ModaFoxGecko.main.post {
                session.ui = if (kind == "session") session.ui.copy(sessionStorage = items)
                else session.ui.copy(localStorage = items)
                emitIfActive(session)
            }
        }
    }

    fun refreshCookies() {
        val session = currentSession() ?: return
        refreshCookiesFor(session)
    }

    private fun refreshCookiesFor(session: TabSession) {
        val wv = session.webViewRef.get() ?: return
        val url = session.ui.pageUrl.ifBlank { wv.url.orEmpty() }
        if (url.isBlank()) return
        ModaFoxGecko.cookieOpAsync("list", url, wv.cookieStoreId, null) { res ->
            val arr = res as? JSONArray ?: return@cookieOpAsync
            val out = ArrayList<CookieItem>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out.add(
                    CookieItem(
                        name = o.optString("name"),
                        value = o.optString("value"),
                        domain = o.optString("domain"),
                        hostOnly = o.optBoolean("hostOnly"),
                        path = o.optString("path", "/"),
                        secure = o.optBoolean("secure"),
                        httpOnly = o.optBoolean("httpOnly"),
                        expirationDate = o.optDouble("exp", 0.0),
                        sameSite = o.optString("sameSite"),
                        storeId = o.optString("storeId"),
                        firstPartyDomain = o.optString("firstPartyDomain"),
                        partitionKeyJson = o.optString("partitionKey")
                    )
                )
            }
            ModaFoxGecko.main.post {
                session.ui = session.ui.copy(cookies = out)
                emitIfActive(session)
            }
        }
    }

    fun saveCookie(
        name: String,
        value: String,
        path: String,
        secure: Boolean,
        httpOnly: Boolean,
        initial: CookieItem? = null
    ) {
        val session = currentSession() ?: return
        val wv = session.webViewRef.get() ?: return
        val url = session.ui.pageUrl.ifBlank { wv.url.orEmpty() }
        if (url.isBlank() || name.isBlank()) return
        val cookieObj = JSONObject()
            .put("url", url)
            .put("name", name)
            .put("value", value)
            .put("path", path.ifBlank { "/" })
            .put("secure", secure)
            .put("httpOnly", httpOnly)
        if (initial != null) {
            cookieObj.put("hostOnly", initial.hostOnly)
            if (initial.domain.isNotBlank() && !initial.hostOnly) {
                cookieObj.put("domain", initial.domain)
            }
            if (initial.expirationDate > 0.0) {
                cookieObj.put("exp", initial.expirationDate)
            }
            if (initial.sameSite.isNotBlank()) {
                cookieObj.put("sameSite", initial.sameSite)
            }
            if (initial.storeId.isNotBlank()) {
                cookieObj.put("storeId", initial.storeId)
            }
            if (initial.firstPartyDomain.isNotBlank()) {
                cookieObj.put("firstPartyDomain", initial.firstPartyDomain)
            }
            if (initial.partitionKeyJson.isNotBlank()) {
                cookieObj.put("partitionKey", initial.partitionKeyJson)
            }
        }
        val payload = JSONObject().put("cookies", JSONArray().put(cookieObj))
        ModaFoxGecko.cookieOpAsync("set", url, wv.cookieStoreId, payload) {
            if (sessions[session.tabId] === session) refreshCookiesFor(session)
        }
    }

    fun clearDomainCookies() {
        val session = currentSession() ?: return
        val wv = session.webViewRef.get() ?: return
        val url = session.ui.pageUrl.ifBlank { wv.url.orEmpty() }
        if (url.isBlank()) return
        ModaFoxGecko.cookieOpAsync("remove", url, wv.cookieStoreId, null) {
            if (sessions[session.tabId] === session) refreshCookiesFor(session)
        }
    }

    fun refreshPageInfo() {
        val session = currentSession() ?: return
        refreshPageInfoFor(session)
    }

    private fun refreshPageInfoFor(session: TabSession) {
        val wv = session.webViewRef.get() ?: return
        wv.sendDevToolsCmd("pageInfo") { res ->
            val o = res?.optJSONObject("res") ?: return@sendDevToolsCmd
            val navObj = o.optJSONObject("nav")
            val timing = navObj?.let {
                NavTimingInfo(
                    type = it.optString("type"),
                    dnsMs = it.optInt("dns"),
                    tcpMs = it.optInt("tcp"),
                    ttfbMs = it.optInt("ttfb"),
                    dclMs = it.optInt("dcl"),
                    loadMs = it.optInt("load")
                )
            }
            val info = PageInfoSnapshot(
                url = o.optString("url"),
                origin = o.optString("origin"),
                title = o.optString("title"),
                charset = o.optString("charset"),
                compatMode = o.optString("compat"),
                viewportWidth = o.optInt("vw"),
                viewportHeight = o.optInt("vh"),
                dpr = o.optDouble("dpr", 1.0).toFloat(),
                userAgent = o.optString("ua"),
                swCount = o.optInt("swCount"),
                timing = timing
            )
            ModaFoxGecko.main.post {
                session.ui = session.ui.copy(pageInfo = info)
                emitIfActive(session)
            }
        }
    }

    // ---- Incoming Events from Content & Background ----
    private fun onPageEvent(session: TabSession, msg: JSONObject) {
        when (msg.optString("k")) {
            "dtLog" -> {
                val lvl = when (msg.optString("lvl")) {
                    "error" -> ConsoleLevel.ERROR
                    "warn" -> ConsoleLevel.WARN
                    "info" -> ConsoleLevel.INFO
                    else -> ConsoleLevel.LOG
                }
                val argsArr = msg.optJSONArray("args")
                val args = ArrayList<InspectableValue>(argsArr?.length() ?: 0)
                if (argsArr != null) {
                    for (i in 0 until argsArr.length()) args.add(parseInspectableValue(argsArr.optJSONObject(i)))
                }
                val tblObj = msg.optJSONObject("tbl")
                val tableData = tblObj?.let { t ->
                    val colsArr = t.optJSONArray("cols")
                    val rowsArr = t.optJSONArray("rows")
                    val cols = ArrayList<String>(colsArr?.length() ?: 0)
                    if (colsArr != null) {
                        for (i in 0 until colsArr.length()) cols.add(colsArr.optString(i))
                    }
                    val rows = ArrayList<List<String>>(rowsArr?.length() ?: 0)
                    if (rowsArr != null) {
                        for (i in 0 until rowsArr.length()) {
                            val rArr = rowsArr.optJSONArray(i) ?: continue
                            val row = ArrayList<String>(rArr.length())
                            for (j in 0 until rArr.length()) row.add(rArr.optString(j))
                            rows.add(row)
                        }
                    }
                    if (cols.isNotEmpty()) ConsoleTableData(cols, rows) else null
                }
                val entry = ConsoleEntry(
                    id = entrySeq.incrementAndGet(),
                    level = lvl,
                    timestampMs = msg.optLong("ts", System.currentTimeMillis()),
                    source = msg.optString("src"),
                    stack = msg.optString("st"),
                    args = args,
                    groupDepth = msg.optInt("gd", 0),
                    isGroupHeader = msg.optBoolean("gh", false),
                    tableData = tableData
                )
                session.ui = session.ui.copy(
                    consoleEntries = appendBounded(session.ui.consoleEntries, entry, MAX_CONSOLE_ENTRIES)
                )
                emitIfActive(session)
            }
            "dtConsoleClear" -> {
                if (!session.ui.preserveLog) {
                    session.ui = session.ui.copy(consoleEntries = emptyList())
                    emitIfActive(session)
                }
            }
            "dtEvalRes" -> {
                val ok = msg.optBoolean("ok", true)
                val valObj = parseInspectableValue(msg.optJSONObject("v"))
                val entry = ConsoleEntry(
                    id = entrySeq.incrementAndGet(),
                    level = if (ok) ConsoleLevel.EVAL_OUT else ConsoleLevel.EVAL_ERR,
                    timestampMs = System.currentTimeMillis(),
                    source = "",
                    stack = valObj.stack,
                    args = listOf(valObj),
                    cmdId = msg.optString("id")
                )
                session.ui = session.ui.copy(
                    consoleEntries = appendBounded(session.ui.consoleEntries, entry, MAX_CONSOLE_ENTRIES)
                )
                emitIfActive(session)
            }
            "dtEvalAsync" -> {
                val cmdId = msg.optString("id")
                val ok = msg.optBoolean("ok", true)
                val valObj = parseInspectableValue(msg.optJSONObject("v"))
                val idx = session.ui.consoleEntries.indexOfLast {
                    it.cmdId == cmdId && it.level == ConsoleLevel.EVAL_OUT
                }
                val entry = ConsoleEntry(
                    id = entrySeq.incrementAndGet(),
                    level = if (ok) ConsoleLevel.EVAL_OUT else ConsoleLevel.EVAL_ERR,
                    timestampMs = System.currentTimeMillis(),
                    source = "Promise",
                    stack = valObj.stack,
                    args = listOf(valObj),
                    cmdId = cmdId
                )
                val next = if (idx >= 0) {
                    session.ui.consoleEntries.toMutableList().apply { set(idx, entry) }
                } else {
                    appendBounded(session.ui.consoleEntries, entry, MAX_CONSOLE_ENTRIES)
                }
                session.ui = session.ui.copy(consoleEntries = next)
                emitIfActive(session)
            }
            "dtNetBody" -> {
                val u = msg.optString("u")
                val mt = msg.optString("mt", "GET")
                val sc = msg.optInt("sc", 0)
                val ts = msg.optLong("ts", 0L)
                val reqB = msg.optString("reqB")
                val resB = msg.optString("resB")
                val list = session.ui.networkEntries.toMutableList()
                val candidates = list.indices.filter { i ->
                    val it = list[i]
                    it.url == u && it.method.equals(mt, ignoreCase = true) && it.responseBody.isEmpty()
                }
                val statusFiltered = if (sc > 0) {
                    candidates.filter { list[it].statusCode == sc }.ifEmpty {
                        candidates.filter { list[it].statusCode == 0 }
                    }
                } else {
                    candidates
                }
                val matchIdx = if (statusFiltered.isEmpty()) {
                    -1
                } else if (ts > 0L) {
                    statusFiltered.minByOrNull { kotlin.math.abs(list[it].startTimeMs - ts) }
                        ?.takeIf { kotlin.math.abs(list[it].startTimeMs - ts) <= 60_000L } ?: -1
                } else {
                    statusFiltered.last()
                }
                if (matchIdx >= 0) {
                    val existing = list[matchIdx]
                    list[matchIdx] = existing.copy(
                        requestBody = existing.requestBody.ifEmpty { reqB },
                        responseBody = resB
                    )
                    session.ui = session.ui.copy(networkEntries = list)
                    emitIfActive(session)
                }
            }
            "dtPicked" -> {
                val nid = msg.optInt("nid", 0)
                val root = parseDomNode(msg.optJSONObject("root")) ?: session.ui.domRoot
                val styles = msg.optJSONObject("styles")?.let { parseStylesSnapshot(it) }
                val pathArr = msg.optJSONArray("path")
                val expanded = HashSet<Int>(session.ui.expandedDomIds)
                if (root != null) expanded.add(root.nodeId)
                if (pathArr != null) {
                    for (i in 0 until pathArr.length()) expanded.add(pathArr.optInt(i))
                }
                session.ui = session.ui.copy(
                    pickerActive = false,
                    dockMode = DevToolsDockMode.DOCKED,
                    activeTab = DevToolsTab.ELEMENTS,
                    domRoot = root,
                    expandedDomIds = expanded,
                    selectedNodeId = nid,
                    selectedStyles = styles ?: session.ui.selectedStyles
                )
                emitIfActive(session)
                if (pathArr != null && pathArr.length() > 1) {
                    val path = (0 until pathArr.length()).map { pathArr.optInt(it) }
                    focusDomPath(nid, path)
                }
            }
            "dtPickerCancelled" -> {
                session.ui = session.ui.copy(
                    pickerActive = false,
                    dockMode = DevToolsDockMode.DOCKED
                )
                emitIfActive(session)
            }
            "dtReady" -> {
                when (session.ui.activeTab) {
                    DevToolsTab.ELEMENTS -> refreshDomFor(session)
                    DevToolsTab.SOURCES -> refreshSourcesFor(session)
                    DevToolsTab.STORAGE -> refreshActiveStorageFor(session)
                    DevToolsTab.AUDIT -> refreshAuditFor(session)
                    else -> Unit
                }
            }
        }
    }

    private fun onWebRequestEvent(extTabId: Int, msg: JSONObject) {
        val view = ModaFoxGecko.viewForExtTab(extTabId) ?: return
        val session = sessions.values.firstOrNull { it.webViewRef.get() === view } ?: return
        val rid = msg.optString("rid")
        if (rid.isEmpty()) return

        val list = session.ui.networkEntries.toMutableList()
        val idx = list.indexOfFirst { it.requestId == rid }

        when (msg.optString("phase")) {
            "start" -> {
                val entry = NetworkEntry(
                    requestId = rid,
                    url = msg.optString("u"),
                    method = msg.optString("mt", "GET"),
                    resourceType = msg.optString("t", "other"),
                    startTimeMs = msg.optLong("ts", System.currentTimeMillis()),
                    requestBody = msg.optString("body")
                )
                if (idx >= 0) list[idx] = entry else {
                    if (list.size >= MAX_NETWORK_ENTRIES) list.removeAt(0)
                    list.add(entry)
                }
            }
            "reqH" -> {
                if (idx < 0) return
                list[idx] = list[idx].copy(requestHeaders = parseHeaders(msg.optJSONArray("rh")))
            }
            "resH" -> {
                if (idx < 0) return
                list[idx] = list[idx].copy(
                    statusCode = msg.optInt("sc"),
                    statusLine = msg.optString("sl"),
                    responseHeaders = parseHeaders(msg.optJSONArray("sh"))
                )
            }
            "done" -> {
                val resHeaders = parseHeaders(msg.optJSONArray("sh"))
                if (idx >= 0) {
                    val cur = list[idx]
                    list[idx] = cur.copy(
                        statusCode = msg.optInt("sc"),
                        statusLine = msg.optString("sl"),
                        fromCache = msg.optBoolean("fc"),
                        ip = msg.optString("ip"),
                        durationMs = msg.optLong("dur"),
                        ttfbMs = msg.optLong("ttfb"),
                        responseHeaders = if (resHeaders.isNotEmpty()) resHeaders else cur.responseHeaders,
                        completed = true
                    )
                } else {
                    if (list.size >= MAX_NETWORK_ENTRIES) list.removeAt(0)
                    list.add(
                        NetworkEntry(
                            requestId = rid,
                            url = msg.optString("u"),
                            method = msg.optString("mt", "GET"),
                            resourceType = msg.optString("t", "other"),
                            startTimeMs = msg.optLong("ts", System.currentTimeMillis()),
                            statusCode = msg.optInt("sc"),
                            statusLine = msg.optString("sl"),
                            fromCache = msg.optBoolean("fc"),
                            ip = msg.optString("ip"),
                            durationMs = msg.optLong("dur"),
                            ttfbMs = msg.optLong("ttfb"),
                            responseHeaders = resHeaders,
                            completed = true
                        )
                    )
                }
            }
            "err" -> {
                val errText = msg.optString("err", "Failed")
                if (idx >= 0) {
                    list[idx] = list[idx].copy(errorText = errText, completed = true)
                }
                val failedUrl = msg.optString("u").ifEmpty { if (idx >= 0) list[idx].url else "" }
                if (failedUrl.isNotEmpty()) {
                    val errEntry = ConsoleEntry(
                        id = entrySeq.incrementAndGet(),
                        level = ConsoleLevel.ERROR,
                        timestampMs = msg.optLong("ts", System.currentTimeMillis()),
                        source = "network",
                        stack = "",
                        args = listOf(InspectableValue("err", "Network error: $errText ($failedUrl)"))
                    )
                    session.ui = session.ui.copy(
                        consoleEntries = appendBounded(session.ui.consoleEntries, errEntry, MAX_CONSOLE_ENTRIES)
                    )
                }
            }
        }
        session.ui = session.ui.copy(networkEntries = list)
        emitIfActive(session)
    }

    // ---- Parsers & Helpers ----
    private fun <T> appendBounded(list: List<T>, item: T, max: Int): List<T> {
        val next = ArrayList<T>(minOf(list.size + 1, max))
        val drop = (list.size + 1 - max).coerceAtLeast(0)
        for (i in drop until list.size) next.add(list[i])
        next.add(item)
        return next
    }

    private fun parseInspectableValue(obj: JSONObject?): InspectableValue {
        if (obj == null) return InspectableValue("undef", "undefined")
        return InspectableValue(
            type = obj.optString("t", "str"),
            preview = obj.optString("p"),
            objectId = obj.optInt("oid", 0),
            nodeId = obj.optInt("nid", 0),
            stack = obj.optString("st")
        )
    }

    private fun parseHeaders(arr: JSONArray?): List<HttpHeader> {
        if (arr == null) return emptyList()
        val out = ArrayList<HttpHeader>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(HttpHeader(o.optString("n"), o.optString("v")))
        }
        return out
    }

    private fun parseStorageList(arr: JSONArray): List<StorageItem> {
        val out = ArrayList<StorageItem>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(StorageItem(o.optString("k"), o.optString("v")))
        }
        return out
    }

    private fun parseDomNode(obj: JSONObject?): DomNodeItem? {
        if (obj == null) return null
        val attrsArr = obj.optJSONArray("attrs")
        val attrs = ArrayList<DomAttr>(attrsArr?.length() ?: 0)
        if (attrsArr != null) {
            for (i in 0 until attrsArr.length()) {
                val a = attrsArr.optJSONObject(i) ?: continue
                attrs.add(DomAttr(a.optString("n"), a.optString("v")))
            }
        }
        val chArr = obj.optJSONArray("ch")
        val children = if (chArr != null) {
            ArrayList<DomNodeItem>(chArr.length()).apply {
                for (i in 0 until chArr.length()) parseDomNode(chArr.optJSONObject(i))?.let { add(it) }
            }
        } else null
        return DomNodeItem(
            nodeId = obj.optInt("nid"),
            nodeType = obj.optInt("nt", 1),
            tag = obj.optString("tag"),
            idAttr = obj.optString("id"),
            classAttr = obj.optString("cls"),
            attrs = attrs,
            childCount = obj.optInt("cc"),
            inlineText = obj.optString("txt"),
            children = children
        )
    }

    private fun findDomNode(node: DomNodeItem?, targetId: Int): DomNodeItem? {
        if (node == null) return null
        if (node.nodeId == targetId) return node
        node.children?.forEach { ch ->
            findDomNode(ch, targetId)?.let { return it }
        }
        return null
    }

    private fun replaceDomChildren(node: DomNodeItem, targetId: Int, children: List<DomNodeItem>): DomNodeItem {
        if (node.nodeId == targetId) return node.copy(children = children, childCount = children.size)
        val cur = node.children ?: return node
        return node.copy(children = cur.map { replaceDomChildren(it, targetId, children) })
    }

    private fun replaceDomNodeMetadata(node: DomNodeItem, updated: DomNodeItem): DomNodeItem {
        if (node.nodeId == updated.nodeId) {
            return updated.copy(children = node.children, childCount = node.childCount)
        }
        val cur = node.children ?: return node
        return node.copy(children = cur.map { replaceDomNodeMetadata(it, updated) })
    }

    private fun parseDecls(arr: JSONArray?): List<CssDecl> {
        if (arr == null) return emptyList()
        val out = ArrayList<CssDecl>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(CssDecl(o.optString("n"), o.optString("v"), o.optBoolean("imp")))
        }
        return out
    }

    private fun parseStylesSnapshot(obj: JSONObject): ElementStylesSnapshot? {
        val boxObj = obj.optJSONObject("box") ?: return null
        val box = BoxModelMetrics(
            width = boxObj.optDouble("w").toFloat(),
            height = boxObj.optDouble("h").toFloat(),
            x = boxObj.optDouble("x").toFloat(),
            y = boxObj.optDouble("y").toFloat(),
            marginTop = boxObj.optString("mt", "0"),
            marginRight = boxObj.optString("mr", "0"),
            marginBottom = boxObj.optString("mb", "0"),
            marginLeft = boxObj.optString("ml", "0"),
            borderTop = boxObj.optString("bt", "0"),
            borderRight = boxObj.optString("br", "0"),
            borderBottom = boxObj.optString("bb", "0"),
            borderLeft = boxObj.optString("bl", "0"),
            paddingTop = boxObj.optString("pt", "0"),
            paddingRight = boxObj.optString("pr", "0"),
            paddingBottom = boxObj.optString("pb", "0"),
            paddingLeft = boxObj.optString("pl", "0"),
            position = boxObj.optString("pos", "static"),
            posTop = boxObj.optString("posT", "auto"),
            posRight = boxObj.optString("posR", "auto"),
            posBottom = boxObj.optString("posB", "auto"),
            posLeft = boxObj.optString("posL", "auto")
        )
        val rulesArr = obj.optJSONArray("rules")
        val rules = ArrayList<CssRuleBlock>(rulesArr?.length() ?: 0)
        if (rulesArr != null) {
            for (i in 0 until rulesArr.length()) {
                val r = rulesArr.optJSONObject(i) ?: continue
                rules.add(CssRuleBlock(r.optString("sel"), r.optString("src"), parseDecls(r.optJSONArray("decls"))))
            }
        }
        return ElementStylesSnapshot(
            nodeId = obj.optInt("nid"),
            selector = obj.optString("sel"),
            box = box,
            inline = parseDecls(obj.optJSONArray("inline")),
            rules = rules,
            blockedSheets = obj.optInt("blockedSheets"),
            computed = parseDecls(obj.optJSONArray("computed"))
        )
    }
}
