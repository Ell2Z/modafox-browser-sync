package org.modafox.browser.browser.sheets

import android.annotation.SuppressLint
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ChromeReaderMode
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowInsetsControllerCompat
import androidx.preference.PreferenceManager
import org.modafox.browser.R
import org.modafox.browser.browser.MainActivity
import org.modafox.browser.browser.reader.ReaderAppearancePanel
import org.modafox.browser.browser.reader.ReaderSettings
import org.modafox.browser.browser.reader.readerThemeBackground
import org.modafox.browser.browser.webview.ContextMenuInfo
import org.modafox.browser.browser.webview.ModaFoxWebChromeClient
import org.modafox.browser.browser.webview.ModaFoxWebView
import org.modafox.browser.browser.webview.ModaFoxWebViewClient
import org.modafox.browser.ui.rememberModaFoxFavicon
import org.modafox.browser.ui.ModaFoxDialogStatusBarEffect
import org.modafox.browser.ui.rememberModaFoxBottomSheetState
import org.modafox.browser.ui.theme.LocalModaFoxColors
import org.modafox.browser.ui.theme.rememberIsLightTheme

data class ContentPreviewRequest(
    val url: String,
    val isPage: Boolean,
    val isDesktop: Boolean = false,
    val isReaderMode: Boolean = false,
    val readerHtml: String = "",
    val readerTitle: String = "",
    val readerFragment: String = ""
) {
    companion object {
        fun forImage(imageUrl: String) = ContentPreviewRequest(url = imageUrl, isPage = false)
        fun forPage(pageUrl: String, isDesktop: Boolean) = ContentPreviewRequest(url = pageUrl, isPage = true, isDesktop = isDesktop)
        fun forReaderMode(pageUrl: String, pageTitle: String, html: String, initialFragment: String = "") =
            ContentPreviewRequest(
                url = pageUrl,
                isPage = false,
                isReaderMode = true,
                readerHtml = html,
                readerTitle = pageTitle,
                readerFragment = initialFragment
            )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ContentPreviewSheet(request: ContentPreviewRequest, activity: MainActivity, onDismiss: () -> Unit) {
    val colors = LocalModaFoxColors.current
    val prefs = remember { PreferenceManager.getDefaultSharedPreferences(activity) }
    val hideStatusBar = remember { prefs.getBoolean("hide_status_bar", false) }
    val hideSystemNavigation = remember { prefs.getBoolean("hide_system_navigation", false) }
    val appTheme = remember { prefs.getString("app_theme", "system") ?: "system" }
    val isAppLight = rememberIsLightTheme(appTheme)

    val host = remember(request.url) { runCatching { java.net.URL(request.url).host }.getOrElse { "" } }

    var titleText by remember { mutableStateOf(if (request.isReaderMode) request.readerTitle.ifEmpty { host } else if (request.isPage) host else request.url.substringAfterLast("/").substringBefore("?").ifEmpty { request.url }) }
    var urlText by remember { mutableStateOf(if (request.isReaderMode) host.ifEmpty { request.url } else if (request.isPage) request.url else host) }
    val incognito = remember { activity.isIncognitoActive() }
    val showPageFavicon = (request.isReaderMode || request.isPage) && request.url.isNotEmpty()
    val favicon = if (showPageFavicon) rememberModaFoxFavicon(request.url, isIncognito = incognito) else null
    var webViewRef by remember { mutableStateOf<ModaFoxWebView?>(null) }
    var webViewScrollY by remember { mutableIntStateOf(0) }

    var readerSettings by remember { mutableStateOf(ReaderSettings.load(prefs)) }
    var showReaderAppearance by remember { mutableStateOf(false) }

    var nestedImageRequest by remember { mutableStateOf<ImageLongPressRequest?>(null) }
    var nestedPreviewLinkRequest by remember { mutableStateOf<PreviewLinkLongPressRequest?>(null) }

    val quiverGuardPreviewTabId = remember { "preview-" + System.identityHashCode(request) }
    val resolvedReaderTheme = if (readerSettings.theme == ReaderSettings.THEME_AUTO) {
        if (isAppLight) ReaderSettings.THEME_LIGHT else ReaderSettings.THEME_DARK
    } else {
        readerSettings.theme
    }
    val readerBackground = readerThemeBackground(resolvedReaderTheme)

    LaunchedEffect(isAppLight, request.isReaderMode) {
        if (request.isReaderMode && readerSettings.theme == ReaderSettings.THEME_AUTO) {
            webViewRef?.updateHtmlFragment(readerSettings.fragment(appTheme))
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.destroy()
        }
    }

    val previewBody: @Composable (useSheetScroll: Boolean) -> Unit = { useSheetScroll ->
        Column(Modifier.fillMaxSize()) {
            Surface(color = colors.popupBackground, modifier = Modifier.fillMaxWidth()) {
                val headerModifier = if (request.isReaderMode) {
                    Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                } else {
                    Modifier.fillMaxWidth()
                }
                Row(
                    headerModifier.height(56.dp).padding(start = 12.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (favicon != null) {
                        Image(favicon.asImageBitmap(), contentDescription = null, modifier = Modifier.size(20.dp))
                    } else {
                        Icon(
                            if (request.isReaderMode) Icons.AutoMirrored.Filled.ChromeReaderMode else Icons.Filled.Public,
                            contentDescription = null,
                            tint = colors.iconTint,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(Modifier.weight(1f).padding(start = 8.dp)) {
                        Text(titleText, color = colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        Text(urlText, color = colors.secondaryText, fontSize = 11.sp, maxLines = 1)
                    }
                    if (request.isReaderMode) {
                        IconButton(
                            onClick = { showReaderAppearance = !showReaderAppearance },
                            modifier = Modifier.size(44.dp)
                        ) {
                            Icon(
                                Icons.Filled.FormatSize,
                                contentDescription = stringResource(R.string.reader_appearance),
                                tint = if (showReaderAppearance) colors.primary else colors.iconTint
                            )
                        }
                    }
                    IconButton(onClick = {
                        val currentUrl = if (request.isPage) webViewRef?.url?.takeIf { it.isNotEmpty() } ?: request.url else request.url
                        onDismiss()
                        activity.onPreviewOpenInNewTab(currentUrl)
                    }, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = stringResource(R.string.link_open_in_new_tab), tint = colors.iconTint)
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.close_tab), tint = colors.iconTint)
                    }
                }
            }
            HorizontalDivider(color = colors.divider, thickness = 1.dp)

            AnimatedVisibility(
                visible = request.isReaderMode && showReaderAppearance,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column {
                    ReaderAppearancePanel(
                        settings = readerSettings,
                        onChange = { next ->
                            readerSettings = next
                            next.save(prefs)
                            webViewRef?.updateHtmlFragment(next.fragment(appTheme))
                        }
                    )
                    HorizontalDivider(color = colors.divider, thickness = 1.dp)
                }
            }

            val contentModifier = if (request.isReaderMode) {
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(readerBackground)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            } else {
                Modifier.weight(1f).fillMaxWidth()
            }
            Box(contentModifier) {
                PreviewWebView(
                    request = request,
                    activity = activity,
                    quiverGuardPreviewTabId = quiverGuardPreviewTabId,
                    useSheetScroll = useSheetScroll,
                    onWebViewCreated = { webViewRef = it },
                    onScrollYChanged = { webViewScrollY = it },
                    onTitleChanged = { titleText = it },
                    onUrlChanged = { urlText = it },
                    onReaderLinkClick = { linkUrl ->
                        activity.runOnUiThread {
                            onDismiss()
                            activity.onPreviewOpenInNewTab(linkUrl)
                        }
                    },
                    onImageLongPress = { nestedImageRequest = it },
                    onPreviewLinkLongPress = { nestedPreviewLinkRequest = it }
                )
            }
        }
    }

    if (request.isReaderMode) {
        Dialog(
            onDismissRequest = { if (showReaderAppearance) showReaderAppearance = false else onDismiss() },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false
            )
        ) {
            ModaFoxDialogStatusBarEffect(hideStatusBar, hideSystemNavigation)
            ReaderSystemBarsEffect(
                lightStatusBars = colors.popupBackground.luminance() > 0.5f,
                lightNavigationBars = readerBackground.luminance() > 0.5f
            )
            Surface(color = readerBackground, modifier = Modifier.fillMaxSize()) {
                previewBody(false)
            }
        }
    } else {
        val sheetState = rememberModaFoxBottomSheetState(
            skipPartiallyExpanded = true,
            confirmValueChange = { target -> !(target == SheetValue.Hidden && webViewScrollY > 0) }
        )

        ModalBottomSheet(
            onDismissRequest = onDismiss,
            sheetState = sheetState,
            containerColor = Color.Transparent,
            dragHandle = {}
        ) {
            BackHandler {
                val wv = webViewRef
                if (request.isPage && wv?.canGoBack() == true) {
                    wv.goBack()
                } else {
                    onDismiss()
                }
            }
            ModaFoxDialogStatusBarEffect(hideStatusBar, hideSystemNavigation)
            previewBody(true)
        }
    }

    nestedImageRequest?.let { req ->
        ImageLongPressSheet(request = req, activity = activity, onDismiss = { nestedImageRequest = null })
    }
    nestedPreviewLinkRequest?.let { req ->
        PreviewLinkLongPressSheet(request = req, activity = activity, onDismiss = { nestedPreviewLinkRequest = null })
    }
}

@Composable
private fun ReaderSystemBarsEffect(lightStatusBars: Boolean, lightNavigationBars: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, lightStatusBars, lightNavigationBars) {
        val window = (view.parent as? DialogWindowProvider)?.window
        if (window != null) {
            val controller = WindowInsetsControllerCompat(window, window.decorView)
            controller.isAppearanceLightStatusBars = lightStatusBars
            controller.isAppearanceLightNavigationBars = lightNavigationBars
        }
        onDispose {}
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun PreviewWebView(
    request: ContentPreviewRequest,
    activity: MainActivity,
    quiverGuardPreviewTabId: String,
    useSheetScroll: Boolean,
    onWebViewCreated: (ModaFoxWebView) -> Unit,
    onScrollYChanged: (Int) -> Unit,
    onTitleChanged: (String) -> Unit,
    onUrlChanged: (String) -> Unit,
    onReaderLinkClick: (String) -> Unit,
    onImageLongPress: (ImageLongPressRequest) -> Unit,
    onPreviewLinkLongPress: (PreviewLinkLongPressRequest) -> Unit
) {
    val webViewFactory: (android.content.Context) -> ModaFoxWebView = { ctx ->
        val prefs = PreferenceManager.getDefaultSharedPreferences(ctx)

        val isPrivatePreview = activity.isIncognitoActive()
        val rawProfileId = activity.tabManager.activeTab?.profileId
            ?: org.modafox.browser.profiles.ActiveProfile.id(ctx)
        val previewProfileId = if (isPrivatePreview || rawProfileId == org.modafox.browser.profiles.WebProfiles.DEFAULT_ID) {
            null
        } else {
            rawProfileId
        }
        val wv = ModaFoxWebView(ctx, isPrivate = isPrivatePreview, profileId = previewProfileId)
        onWebViewCreated(wv)

        wv.settings.apply {
            javaScriptEnabled = request.isPage || request.isReaderMode
            userAgentString = org.modafox.browser.browser.webview.ModaFoxGecko.defaultUserAgent()
            desktopMode = request.isDesktop
            mediaPlaybackRequiresUserGesture = false
        }

        wv.scrollListener = { scrollY, _ -> onScrollYChanged(scrollY) }
        wv.touchObserver = { wv.parent?.requestDisallowInterceptTouchEvent(true) }

        wv.webViewClient = ModaFoxWebViewClient(
            prefs = prefs,
            isActive = { true },
            onPageFinishedCallback = { pageUrl ->
                if (request.isPage) {
                    val pageTitle = wv.title
                    val pageHost = runCatching { java.net.URL(pageUrl).host }.getOrElse { "" }
                    if (!pageTitle.isNullOrEmpty()) onTitleChanged(pageTitle)
                    if (pageHost.isNotEmpty()) onUrlChanged(pageHost)
                }
            },
            getTabId = { quiverGuardPreviewTabId },
            onOverrideHttpUrl = if (request.isReaderMode) { url ->
                onReaderLinkClick(url)
                true
            } else null
        )

        if (request.isPage) {
            wv.webChromeClient = ModaFoxWebChromeClient(
                onTitleChanged = { title -> if (title.isNotEmpty()) onTitleChanged(title) }
            )
            wv.contextMenuListener = { info ->
                val linkUrl = info.linkUrl
                val hitUrl = info.srcUrl
                when {
                    !linkUrl.isNullOrEmpty() -> showPreviewLinkFromWebView(wv, linkUrl, onPreviewLinkLongPress)
                    info.type == ContextMenuInfo.TYPE_IMAGE && !hitUrl.isNullOrEmpty() ->
                        onImageLongPress(ImageLongPressRequest(hitUrl, "", isStandalone = false, isPreviewContext = true))
                }
            }
        } else {
            wv.contextMenuListener = { info ->
                val linkUrl = info.linkUrl
                val hitUrl = info.srcUrl
                when {
                    request.isReaderMode && !linkUrl.isNullOrEmpty() ->
                        onPreviewLinkLongPress(PreviewLinkLongPressRequest(linkUrl, ""))
                    info.type == ContextMenuInfo.TYPE_IMAGE -> {
                        val imgUrl = hitUrl ?: request.url
                        onImageLongPress(ImageLongPressRequest(imgUrl, "", isStandalone = false, isPreviewContext = true))
                    }
                }
            }
        }

        if (request.isReaderMode) {
            wv.loadHtml(request.readerHtml, request.readerFragment.takeIf { it.isNotEmpty() })
        } else if (request.url.isNotEmpty()) {
            wv.loadUrl(request.url)
        }

        wv
    }

    if (useSheetScroll) {
        CompositionLocalProvider(LocalOverscrollFactory provides null) {
            LazyColumn(Modifier.fillMaxSize()) {
                item {
                    AndroidView(
                        modifier = Modifier.fillParentMaxSize(),
                        factory = webViewFactory
                    )
                }
            }
        }
    } else {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = webViewFactory
        )
    }
}

private fun showPreviewLinkFromWebView(webView: ModaFoxWebView, linkUrl: String, onPreviewLinkLongPress: (PreviewLinkLongPressRequest) -> Unit) {
    webView.queryLinkText { raw ->
        val result = raw?.let { runCatching { org.json.JSONObject(it) }.getOrNull() }
        val current = result?.optString("c").orEmpty()
        val original = result?.optString("h").orEmpty()
        val sameLink = current.isNotEmpty() && (current == linkUrl || original == linkUrl)
        val linkText = if (sameLink) result?.optString("t").orEmpty().trim().replace(Regex("\\s+"), " ") else ""
        onPreviewLinkLongPress(PreviewLinkLongPressRequest(linkUrl, linkText))
    }
}
