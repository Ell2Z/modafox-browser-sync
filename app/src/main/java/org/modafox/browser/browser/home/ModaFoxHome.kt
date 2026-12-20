package org.modafox.browser.browser.home

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import org.modafox.browser.ui.IncognitoIcon
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.layer.*
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import org.modafox.browser.R
import org.modafox.browser.browser.MainActivity
import org.modafox.browser.browser.MainUiState
import org.modafox.browser.browser.delegates.loadUrl
import org.modafox.browser.browser.delegates.openNewTab
import org.modafox.browser.browser.delegates.switchToTabMode
import org.modafox.browser.history.SearchHistoryManager
import org.modafox.browser.profiles.WebProfiles
import org.modafox.browser.ui.rememberModaFoxFavicon
import org.modafox.browser.tabs.TabThumbnailCache
import org.modafox.browser.ui.theme.LocalModaFoxColors
import org.modafox.browser.ui.theme.ModaFoxPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val PREF_HOMEPAGE = "homepage"
const val HOMEPAGE_MODAFOX = "modafox"
const val HOMEPAGE_SEARCH_ENGINE = "search_engine"
const val PREF_HOMEPAGE_SHOW_FAVORITES = "homepage_show_favorites"
const val PREF_HOMEPAGE_SHOW_RECENT = "homepage_show_recent"

internal const val MODAFOX_HOME_HOST = "appassets.androidplatform.net"
internal const val MODAFOX_HOME_PATH = "/modafox/home"
internal const val MODAFOX_HOME_URL = "https://$MODAFOX_HOME_HOST$MODAFOX_HOME_PATH"

private const val RECENT_LOAD_LIMIT = 20
private const val DEFAULT_RECENT_COUNT = 5
private val ContentMaxWidth = 680.dp

internal fun isModaFoxHomeUrl(url: String?): Boolean {
    if (url.isNullOrEmpty()) return false
    return url.substringBefore('#').substringBefore('?').trimEnd('/') == MODAFOX_HOME_URL
}

internal class HomeSite(val url: String, val title: String, val faviconUrl: String)

internal fun hostOf(url: String): String =
    runCatching { Uri.parse(url).host.orEmpty().removePrefix("www.") }.getOrDefault("")

internal fun labelOf(site: HomeSite): String = site.title.ifBlank { hostOf(site.url) }.ifBlank { site.url }

internal suspend fun loadRecentSites(context: Context): List<HomeSite> =
    withContext(Dispatchers.IO) {
        val history = runCatching { SearchHistoryManager.getRecent(context) }.getOrElse { emptyList() }
        history
            .filter { it.query.startsWith("http") && !isModaFoxHomeUrl(it.query) }
            .distinctBy { hostOf(it.query) }
            .take(RECENT_LOAD_LIMIT)
            .map { HomeSite(it.query, it.title, "") }
    }

internal suspend fun loadHomeTiles(context: Context, profileId: String?): List<HomeTile> =
    withContext(Dispatchers.IO) { HomeTileStore.load(context, profileId) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ModaFoxHomeScreen(
    activity: MainActivity,
    state: MainUiState,
    topInset: Dp = 0.dp,
    bottomInset: Dp = 0.dp,
    modifier: Modifier = Modifier
) {
    val colors = LocalModaFoxColors.current
    val context = LocalContext.current
    val isIncognito = state.isIncognito
    val profileId = remember(state.activeTabId) { state.activeTabId?.let { WebProfiles.profileOfTab(it) } ?: WebProfiles.DEFAULT_ID }
    val layout = remember(state.homepageRefresh, profileId) { readHomepageLayout(activity.prefs, profileId) }
    val tileProfile = if (layout.separateTiles) profileId else null
    val historyRevision by SearchHistoryManager.revision.collectAsState()
    var tiles by remember { mutableStateOf<List<HomeTile>>(emptyList()) }
    var recent by remember { mutableStateOf<List<HomeSite>>(emptyList()) }
    var iconVersion by remember { mutableIntStateOf(0) }
    var showAddShortcutSheet by remember { mutableStateOf(false) }
    var editRequest by remember { mutableStateOf<HomeEditRequest?>(null) }
    var openFolderId by remember { mutableStateOf<String?>(null) }
    var renameFolderId by remember { mutableStateOf<String?>(null) }
    var moveSiteId by remember { mutableStateOf<String?>(null) }
    val scrollState = rememberScrollState()
    val thumbnailLayer = rememberGraphicsLayer()
    val captureScope = rememberCoroutineScope()
    val revealAnim = remember { Animatable(0f) }

    LaunchedEffect(state.activeTabId, isIncognito, tileProfile, state.homepageRefresh) {
        tiles = if (isIncognito) emptyList() else loadHomeTiles(context, tileProfile)
    }
    LaunchedEffect(state.activeTabId, isIncognito, tileProfile, state.homepageRefresh, historyRevision) {
        recent = if (isIncognito) emptyList() else loadRecentSites(context)
    }
    LaunchedEffect(state.activeTabId) {
        revealAnim.snapTo(0.08f)
        revealAnim.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing)
        )
    }

    val captureThumbnail: suspend () -> Unit = {
        val tabId = state.activeTabId
        if (tabId != null) {
            val bitmap = runCatching { thumbnailLayer.toImageBitmap().asAndroidBitmap() }.getOrNull()
            if (bitmap != null) {
                withContext(Dispatchers.Default) {
                    TabThumbnailCache.put(context, tabId, bitmap, isIncognito)
                    if (!isIncognito) {
                        TabThumbnailCache.put(context, TabThumbnailCache.HOME_FALLBACK_KEY, bitmap, false)
                    }
                }
            }
        }
    }
    DisposableEffect(state.activeTabId, isIncognito) {
        val trigger = { captureScope.launch { captureThumbnail() }; Unit }
        state.homeThumbnailCapture = trigger
        onDispose {
            if (state.homeThumbnailCapture === trigger) state.homeThumbnailCapture = null
        }
    }
    LaunchedEffect(state.tabSwitcherOpen) {
        if (state.tabSwitcherOpen) captureThumbnail()
    }
    val tileUrls = remember(tiles) { tiles.allSites().map { it.url }.toSet() }
    val recentShown = remember(recent, tileUrls) { recent.filter { it.url !in tileUrls }.take(DEFAULT_RECENT_COUNT) }
    LaunchedEffect(state.activeTabId, isIncognito, colors.background, tiles, recentShown) {
        delay(480)
        captureThumbnail()
    }
    val hideStatusBar = remember { activity.prefs.getBoolean("hide_status_bar", false) }
    val hideSystemNavigation = remember { activity.prefs.getBoolean("hide_system_navigation", false) }
    val defaultFolderName = stringResource(R.string.home_folder_default_name)
    val openNewTabLabel = stringResource(R.string.link_open_in_new_tab)
    val editLabel = stringResource(R.string.action_edit)
    val moveToFolderLabel = stringResource(R.string.home_tile_move_to_folder)
    val moveOutLabel = stringResource(R.string.home_tile_move_out_of_folder)
    val removeLabel = stringResource(R.string.home_tile_remove)
    val renameLabel = stringResource(R.string.home_folder_rename)
    val ungroupLabel = stringResource(R.string.home_folder_ungroup)
    val addToFavoritesLabel = stringResource(R.string.home_tile_add_to_favorites)

    fun commitTiles(updated: List<HomeTile>, icon: Pair<String, Bitmap>? = null) {
        tiles = updated
        HomeTileStore.saveAsync(context, updated, icon, tileProfile) { if (icon != null) iconVersion++ }
    }

    fun siteMenu(site: HomeSiteTile): List<HomeMenuEntry> = buildList {
        add(HomeMenuEntry(Icons.AutoMirrored.Filled.OpenInNew, openNewTabLabel) { activity.openNewTab(false, site.url) })
        add(HomeMenuEntry(Icons.Filled.Edit, editLabel) { editRequest = HomeEditRequest(site) })
        if (tiles.folderOf(site.id) != null) {
            add(HomeMenuEntry(Icons.AutoMirrored.Filled.DriveFileMove, moveOutLabel) { commitTiles(tiles.moveSiteOutOfFolder(site.id)) })
        } else {
            add(HomeMenuEntry(Icons.Filled.Folder, moveToFolderLabel) { moveSiteId = site.id })
        }
        add(HomeMenuEntry(Icons.Filled.Delete, removeLabel) { commitTiles(tiles.removeSite(site.id)) })
    }

    fun runQuickAction(key: String) {
        when (key) {
            HOMEPAGE_ACTION_BOOKMARKS -> activity.onMenuBookmarks()
            HOMEPAGE_ACTION_HISTORY -> activity.onMenuHistory()
            HOMEPAGE_ACTION_DOWNLOADS -> activity.onMenuDownloads()
            HOMEPAGE_ACTION_SETTINGS -> activity.onMenuSettings()
            HOMEPAGE_ACTION_EXTENSIONS -> activity.onMenuOpenExtensionsSettings()
            HOMEPAGE_ACTION_PROFILES -> activity.onMenuOpenProfiles()
            else -> activity.switchToTabMode(!isIncognito)
        }
    }

    fun tileMenu(tile: HomeTile): List<HomeMenuEntry> = when (tile) {
        is HomeSiteTile -> siteMenu(tile)
        is HomeActionTile -> listOf(
            HomeMenuEntry(Icons.Filled.Delete, removeLabel) { commitTiles(tiles.removeSite(tile.id)) }
        )
        is HomeFolderTile -> listOf(
            HomeMenuEntry(Icons.Filled.Edit, renameLabel) { renameFolderId = tile.id },
            HomeMenuEntry(Icons.Filled.FolderOpen, ungroupLabel) { commitTiles(tiles.ungroup(tile.id)) }
        )
    }

    val openTile: (HomeTile) -> Unit = { tile ->
        when (tile) {
            is HomeSiteTile -> activity.loadUrl(tile.url)
            is HomeActionTile -> runQuickAction(tile.actionKey)
            is HomeFolderTile -> openFolderId = tile.id
        }
    }
    val dropTiles: (List<HomeTile>, String, String?) -> Unit = { order, draggedId, targetId ->
        commitTiles(if (targetId == null) order else order.mergeTiles(draggedId, targetId, defaultFolderName))
    }
    val addTile: () -> Unit = { showAddShortcutSheet = true }
    val pinRecent: (HomeSite) -> Unit = { site -> commitTiles(tiles + HomeSiteTile(newHomeTileId(), site.url, site.title)) }
    val recentMenu: (HomeSite) -> List<HomeMenuEntry> = { site ->
        listOf(
            HomeMenuEntry(Icons.Filled.Add, addToFavoritesLabel) { pinRecent(site) },
            HomeMenuEntry(Icons.AutoMirrored.Filled.OpenInNew, openNewTabLabel) { activity.openNewTab(false, site.url) }
        )
    }

    BoxWithConstraints(
        modifier = modifier
            .drawWithContent {
                thumbnailLayer.record { this@drawWithContent.drawContent() }
                drawLayer(thumbnailLayer)
            }
            .background(colors.background)
            .pointerInput(Unit) {}
    ) {
        val viewportHeight = (maxHeight - topInset - bottomInset).coerceAtLeast(0.dp)
        val compact = viewportHeight < 480.dp
        val contentWidth = if (maxWidth < ContentMaxWidth) maxWidth else ContentMaxWidth
        val showFavorites = !isIncognito && layout.showFavorites
        val showRecent = !isIncognito && layout.showRecent && recentShown.isNotEmpty()
        val gridWidth = contentWidth - 40.dp
        val columns = if (layout.columns > 0) layout.columns else (gridWidth / 84.dp).toInt().coerceIn(3, 6)
        val openSite: (HomeSite) -> Unit = { activity.loadUrl(it.url) }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = topInset, bottom = bottomInset)
                .verticalScroll(scrollState),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .heightIn(min = viewportHeight)
                    .widthIn(max = ContentMaxWidth)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .graphicsLayer {
                        val p = revealAnim.value
                        val scale = 0.965f + (0.035f * p)
                        alpha = p
                        scaleX = scale
                        scaleY = scale
                        translationY = (1f - p) * 14.dp.toPx()
                    },
                verticalArrangement = HomepageOpticalCenterArrangement,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.height(12.dp))
                HomeHero(
                    isIncognito = isIncognito,
                    compact = compact
                )
                Spacer(Modifier.height(if (compact) 24.dp else 52.dp))
                if (showFavorites) {
                    HomeTilesSection(tiles, columns, iconVersion, openTile, dropTiles, addTile, { tileMenu(it) })
                }
                if (showRecent) {
                    if (showFavorites) Spacer(Modifier.height(if (compact) 16.dp else 22.dp))
                    HomeRecentSection(recentShown, openSite, recentMenu)
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    if (showAddShortcutSheet) {
        val pinnedHosts = remember(tiles) { tiles.allSites().map { homeTileHost(it.url) }.toSet() }
        val pinnedActionKeys = remember(tiles) { tiles.actionKeys() }
        HomeAddShortcutSheet(
            pinnedHosts = pinnedHosts,
            pinnedActionKeys = pinnedActionKeys,
            hideStatusBar = hideStatusBar,
            hideSystemNavigation = hideSystemNavigation,
            onDismiss = { showAddShortcutSheet = false },
            onAddWebsite = { editRequest = HomeEditRequest(null) },
            onAddAction = { actionKey ->
                commitTiles(tiles + HomeActionTile(newHomeTileId(), actionKey))
            },
            onAddPopularSite = { site ->
                commitTiles(tiles + HomeSiteTile(newHomeTileId(), site.url, site.title))
            }
        )
    }

    editRequest?.let { request ->
        HomeSiteEditDialog(
            activity = activity,
            request = request,
            iconVersion = iconVersion,
            hideStatusBar = hideStatusBar,
            hideSystemNavigation = hideSystemNavigation,
            onDismiss = { editRequest = null }
        ) { url, title, icon, reset ->
            val existing = request.site
            if (existing == null) {
                val site = HomeSiteTile(newHomeTileId(), url, title, icon != null)
                commitTiles(tiles + site, icon?.let { site.id to it })
            } else {
                val updated = existing.copy(
                    url = url,
                    title = title,
                    customIcon = when {
                        icon != null -> true
                        reset -> false
                        else -> existing.customIcon
                    }
                )
                commitTiles(tiles.replaceSite(updated), icon?.let { existing.id to it })
            }
        }
    }

    openFolderId?.let { folderId ->
        val folder = tiles.firstOrNull { it.id == folderId } as? HomeFolderTile
        if (folder == null) {
            LaunchedEffect(folderId) { openFolderId = null }
        } else {
            HomeFolderDialog(
                folder = folder,
                iconVersion = iconVersion,
                hideStatusBar = hideStatusBar,
                hideSystemNavigation = hideSystemNavigation,
                onDismiss = { openFolderId = null },
                onOpen = { site ->
                    openFolderId = null
                    activity.loadUrl(site.url)
                },
                onReorder = { sites ->
                    (tiles.firstOrNull { it.id == folderId } as? HomeFolderTile)?.let {
                        commitTiles(tiles.replaceFolder(it.copy(sites = sites)))
                    }
                },
                onRename = { renameFolderId = folderId },
                siteMenu = { siteMenu(it) }
            )
        }
    }

    renameFolderId?.let { folderId ->
        val folder = tiles.firstOrNull { it.id == folderId } as? HomeFolderTile
        if (folder == null) {
            LaunchedEffect(folderId) { renameFolderId = null }
        } else {
            HomeFolderNameDialog(
                initialName = folder.name.ifBlank { defaultFolderName },
                hideStatusBar = hideStatusBar,
                hideSystemNavigation = hideSystemNavigation,
                onDismiss = { renameFolderId = null }
            ) { name ->
                (tiles.firstOrNull { it.id == folderId } as? HomeFolderTile)?.let {
                    commitTiles(tiles.replaceFolder(it.copy(name = name)))
                }
            }
        }
    }

    moveSiteId?.let { siteId ->
        val currentFolder = tiles.folderOf(siteId)?.id
        HomeMoveToFolderDialog(
            folders = tiles.filterIsInstance<HomeFolderTile>().filter { it.id != currentFolder },
            hideStatusBar = hideStatusBar,
            hideSystemNavigation = hideSystemNavigation,
            onDismiss = { moveSiteId = null }
        ) { folderId ->
            val target = folderId ?: newHomeTileId()
            commitTiles(tiles.moveSiteToFolder(siteId, target, defaultFolderName))
            if (folderId == null) renameFolderId = target
        }
    }
}

@Composable
internal fun HomeHero(isIncognito: Boolean, compact: Boolean) {
    val colors = LocalModaFoxColors.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        if (isIncognito) {
            Box(
                modifier = Modifier
                    .size(if (compact) 56.dp else 68.dp)
                    .clip(CircleShape)
                    .background(ModaFoxPalette.incognitoAccent.copy(alpha = 0.16f))
                    .border(1.dp, ModaFoxPalette.incognitoAccent.copy(alpha = 0.30f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = IncognitoIcon,
                    contentDescription = null,
                    tint = ModaFoxPalette.incognitoAccent,
                    modifier = Modifier.size(if (compact) 28.dp else 34.dp)
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.incognito),
                color = colors.onSurface,
                fontSize = if (compact) 24.sp else 28.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = stringResource(R.string.home_incognito_message),
                color = colors.secondaryText,
                fontSize = 13.5.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 6.dp, start = 16.dp, end = 16.dp)
            )
        } else {
            ModaFoxBrandLockup(fontSize = if (compact) 34.sp else 42.sp)
        }
    }
}

@Composable
internal fun ModaFoxBrandLockup(fontSize: androidx.compose.ui.unit.TextUnit) {
    val colors = LocalModaFoxColors.current
    val brandFoxBrush = Brush.linearGradient(
        listOf(
            androidx.compose.ui.graphics.lerp(colors.primary, Color.White, 0.32f),
            colors.primary,
            androidx.compose.ui.graphics.lerp(colors.primary, Color.Black, 0.18f)
        )
    )
    val defaultName = stringResource(R.string.app_name)
    val inlineContent = mapOf(
        "foxM" to InlineTextContent(
            Placeholder(
                width = 0.94.em,
                height = 0.81.em,
                placeholderVerticalAlign = PlaceholderVerticalAlign.AboveBaseline
            )
        ) {
            Box(
                modifier = Modifier.fillMaxSize().padding(end = 1.dp),
                contentAlignment = Alignment.BottomCenter
            ) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            Brush.radialGradient(
                                listOf(
                                    colors.primary.copy(alpha = 0.14f),
                                    Color.Transparent
                                )
                            ),
                            CircleShape
                        )
                )
                Image(
                    painter = painterResource(R.drawable.ic_modafox_m_logo),
                    contentDescription = defaultName,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    )
    Text(
        text = buildAnnotatedString {
            appendInlineContent("foxM", "M")
            withStyle(SpanStyle(color = colors.onSurface, fontWeight = FontWeight.SemiBold)) {
                append("oda")
            }
            withStyle(SpanStyle(brush = brandFoxBrush, fontWeight = FontWeight.Bold)) {
                append("Fox")
            }
        },
        inlineContent = inlineContent,
        fontSize = fontSize,
        letterSpacing = (-0.4).sp
    )
}

@Composable
internal fun HomeSectionTitle(text: String) {
    val colors = LocalModaFoxColors.current
    Text(
        text = text.uppercase(),
        color = colors.primary,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.sp,
        modifier = Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 10.dp)
    )
}

@Composable
internal fun HomeEmptyFavorites(onAdd: () -> Unit) {
    val colors = LocalModaFoxColors.current
    Surface(
        onClick = onAdd,
        color = colors.cardBackground,
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 20.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Add,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(24.dp)
            )
            Text(
                text = stringResource(R.string.home_favorites_empty),
                color = colors.secondaryText,
                fontSize = 14.sp,
                modifier = Modifier.padding(start = 14.dp)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HomeRecentCard(sites: List<HomeSite>, onOpen: (HomeSite) -> Unit, menuFor: (HomeSite) -> List<HomeMenuEntry>) {
    val colors = LocalModaFoxColors.current
    var menuUrl by remember { mutableStateOf<String?>(null) }
    val border = if (colors.cardBackground == colors.background) BorderStroke(1.dp, colors.divider.copy(alpha = 0.55f)) else null
    Surface(
        color = colors.cardBackground,
        shape = RoundedCornerShape(20.dp),
        border = border,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            sites.forEachIndexed { index, site ->
                Box {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .combinedClickable(onClick = { onOpen(site) }, onLongClick = { menuUrl = site.url })
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    SiteIcon(site, 40.dp, 22.dp, 12.dp, colors.surfaceVariant)
                    Column(modifier = Modifier.weight(1f).padding(start = 14.dp)) {
                        Text(
                            text = labelOf(site),
                            color = colors.onSurface,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = hostOf(site.url),
                            color = colors.secondaryText,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (menuUrl == site.url) {
                    HomeTileMenu(menuFor(site)) { menuUrl = null }
                }
                }
                if (index < sites.lastIndex) {
                    HorizontalDivider(
                        color = colors.divider,
                        thickness = 1.dp,
                        modifier = Modifier.padding(start = 68.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SiteIcon(site: HomeSite, boxSize: Dp, iconSize: Dp, corner: Dp, background: Color) {
    val colors = LocalModaFoxColors.current
    val bitmap = rememberModaFoxFavicon(site.url, site.faviconUrl)
    Box(
        modifier = Modifier
            .size(boxSize)
            .clip(RoundedCornerShape(corner))
            .background(background),
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null) {
            val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
            Image(
                bitmap = imageBitmap,
                contentDescription = null,
                modifier = Modifier.size(iconSize).clip(RoundedCornerShape(6.dp))
            )
        } else {
            Text(
                text = labelOf(site).take(1).uppercase(),
                color = colors.primary,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun HomeTilesSection(
    tiles: List<HomeTile>,
    columns: Int,
    iconVersion: Int,
    onOpen: (HomeTile) -> Unit,
    onDrop: (List<HomeTile>, String, String?) -> Unit,
    onAdd: () -> Unit,
    menuFor: (HomeTile) -> List<HomeMenuEntry>
) {
    HomeTileGrid(
        tiles = tiles,
        columns = columns,
        iconVersion = iconVersion,
        allowMerge = true,
        showAdd = true,
        onOpen = onOpen,
        onDrop = onDrop,
        onAdd = onAdd,
        menu = { tile, dismiss -> HomeTileMenu(menuFor(tile), dismiss) }
    )
}

@Composable
private fun HomeRecentSection(recent: List<HomeSite>, onOpen: (HomeSite) -> Unit, menuFor: (HomeSite) -> List<HomeMenuEntry>) {
    HomeSectionTitle(stringResource(R.string.home_recent))
    HomeRecentCard(sites = recent, onOpen = onOpen, menuFor = menuFor)
}
