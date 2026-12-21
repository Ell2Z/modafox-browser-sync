package org.modafox.browser.browser

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

internal data class MegaOffer(val link: org.modafox.browser.downloads.mega.MegaLink, val userAgent: String)

internal enum class AddressBarPosition { TOP, BOTTOM }

internal enum class SuggestionType { FIND_IN_PAGE, TAB, BOOKMARK, HISTORY, SUGGESTION }

internal data class SuggestionItem(
    val query: String,
    val displayText: String,
    val type: SuggestionType,
    val tabId: String? = null
)

internal class MainUiState {

    var addressBarPosition by mutableStateOf(AddressBarPosition.TOP)

    var addressBarTextTop by mutableStateOf("")
    var addressBarTextBottom by mutableStateOf("")
    var addressBarSecureTop by mutableStateOf(true)
    var addressBarSecureBottom by mutableStateOf(true)

    var searchOverlayOpen by mutableStateOf(false)
    var searchOverlayIsBottom by mutableStateOf(false)
    var searchOverlayOpenInNewTab by mutableStateOf(false)
    var searchOverlayNewTabIncognito by mutableStateOf(false)
    var searchQuery by mutableStateOf("")
    var suggestions by mutableStateOf<List<SuggestionItem>>(emptyList())


    var pageLoadProgress by mutableIntStateOf(0)
    var isPageLoading by mutableStateOf(false)

    var canGoBack by mutableStateOf(false)
    var canGoForward by mutableStateOf(false)
    var isBookmarked by mutableStateOf(false)
    var hasActiveUrl by mutableStateOf(false)
    var isHomePage by mutableStateOf(false)
    var isDesktopMode by mutableStateOf(false)
    var homepageRefresh by mutableIntStateOf(0)

    var bookmarkFolderDialogOpen by mutableStateOf(false)
    var bookmarkFolderTree by mutableStateOf<List<org.modafox.browser.bookmarks.FolderTreeEntry>>(emptyList())
    var pendingBookmarkUrl by mutableStateOf("")
    var pendingBookmarkTitle by mutableStateOf("")

    var tabCountText by mutableStateOf("1")
    var isIncognito by mutableStateOf(false)
    var hasIncognitoTabs by mutableStateOf(false)
    var isMediaCaptureEnabled by mutableStateOf(true)
    var showHomeButton by mutableStateOf(true)
    var toolbarLayout by mutableStateOf(org.modafox.browser.browser.toolbar.ToolbarLayout.DEFAULT)
    var activeTabId by mutableStateOf<String?>(null)
    val megaOffers = androidx.compose.runtime.mutableStateMapOf<String, MegaOffer>()

    var topBarFraction by mutableFloatStateOf(0f)
    var bottomBarFraction by mutableFloatStateOf(0f)

    var topBarAnimating: Boolean = false
    var bottomBarAnimating: Boolean = false
    var barsTargetHidden: Boolean = false
    var homeThumbnailCapture: (() -> Unit)? = null

    var topBarFullHeightPx by mutableIntStateOf(0)
    var bottomBarFullHeightPx by mutableIntStateOf(0)
    var statusBarInsetPx by mutableIntStateOf(0)
    var cachedStatusBarInsetPx by mutableIntStateOf(0)
    var navBarInsetPx by mutableIntStateOf(0)
    var systemNavInsetPx by mutableIntStateOf(0)
    var hideStatusBar by mutableStateOf(false)
    var hideSystemNavigation by mutableStateOf(false)

    var contentPaddingTopPx by mutableIntStateOf(0)
    var contentPaddingBottomPx by mutableIntStateOf(0)
    var imeInsetPx by mutableIntStateOf(0)
    var devToolsPanelHeightPx by mutableIntStateOf(0)

    var isFullscreen by mutableStateOf(false)
    val video = org.modafox.browser.browser.video.VideoUiState()
    val find = org.modafox.browser.browser.find.FindUiState()
    var isShortcutFrameless by mutableStateOf(false)

    var imageLongPressRequest by mutableStateOf<org.modafox.browser.browser.sheets.ImageLongPressRequest?>(null)
    var linkLongPressRequest by mutableStateOf<org.modafox.browser.browser.sheets.LinkLongPressRequest?>(null)
    var contentPreviewRequest by mutableStateOf<org.modafox.browser.browser.sheets.ContentPreviewRequest?>(null)
    var selectPickerRequest by mutableStateOf<org.modafox.browser.browser.dialogs.SelectPickerRequest?>(null)
    var jsDialogRequest by mutableStateOf<org.modafox.browser.browser.dialogs.JsDialogRequest?>(null)
    var dateTimePickerRequest by mutableStateOf<org.modafox.browser.browser.dialogs.DateTimePickerRequest?>(null)
    var colorPickerRequest by mutableStateOf<org.modafox.browser.browser.dialogs.ColorPickerRequest?>(null)
    var httpAuthRequest by mutableStateOf<org.modafox.browser.browser.dialogs.HttpAuthRequest?>(null)
    var sslWarningRequest by mutableStateOf<org.modafox.browser.browser.dialogs.SslWarningRequest?>(null)
    var httpsOnlyRequest by mutableStateOf<org.modafox.browser.browser.dialogs.HttpsOnlyRequest?>(null)

    var confirmDialogConfig by mutableStateOf<org.modafox.browser.ui.listscreen.ConfirmDialogConfig?>(null)
    var conflictDialogRequest by mutableStateOf<org.modafox.browser.downloads.DownloadConflictDialogRequest?>(null)
    var webPermissionDialogRequest by mutableStateOf<org.modafox.browser.ui.WebPermissionDialogRequest?>(null)
    var refreshLinkDialogRequest by mutableStateOf<org.modafox.browser.browser.dialogs.RefreshLinkDialogRequest?>(null)
    var cookiesControlRequest by mutableStateOf<org.modafox.browser.browser.dialogs.CookiesControlRequest?>(null)
    var siteInfoRequest by mutableStateOf<org.modafox.browser.browser.siteinfo.SiteInfoRequest?>(null)
    var cookiesControlExportRequest by mutableStateOf<org.modafox.browser.browser.dialogs.CookiesControlExportRequest?>(null)
    var cookiesControlImportRequest by mutableStateOf<org.modafox.browser.browser.dialogs.CookiesControlImportRequest?>(null)
    var translateBarRequest by mutableStateOf<org.modafox.browser.translation.TranslateBarRequest?>(null)
    var showTranslateButton by mutableStateOf(true)
    var profilePickerOpen by mutableStateOf(false)
    var profileRevision by mutableIntStateOf(0)
    var tabGroupBar by mutableStateOf<org.modafox.browser.tabs.TabGroupBarState?>(null)
    var tabMenuFocusGroupId by mutableStateOf<String?>(null)
    var tabSwitcherOpen by mutableStateOf(false)
    var tabMenuToastDismissTick by mutableIntStateOf(0)
    var tabMenuPendingToastMessage by mutableStateOf<String?>(null)
    var tabsRevision by mutableIntStateOf(0)
    var tabStrip by mutableStateOf<org.modafox.browser.tabs.TabStripState?>(null)
    var tabStripNewGroupTabId by mutableStateOf<String?>(null)
    var tabStripPosition by mutableStateOf(org.modafox.browser.tabs.TabBarPlacement.FOLLOW)
    var tabGroupBarPosition by mutableStateOf(org.modafox.browser.tabs.TabBarPlacement.FOLLOW)
    var createShortcutRequest by mutableStateOf<org.modafox.browser.browser.dialogs.CreateShortcutRequest?>(null)
    var favoriteRequest by mutableStateOf<org.modafox.browser.browser.home.HomeEditRequest?>(null)
    var openInAppRequest by mutableStateOf<org.modafox.browser.browser.webview.OpenInAppRequest?>(null)
    var qrCodeRequest by mutableStateOf<org.modafox.browser.browser.qr.QrCodeRequest?>(null)
    var qrScannerOpen by mutableStateOf(false)
    var pendingQrSearchText by mutableStateOf<String?>(null)
    var searchOverlaySelectAllTick by mutableIntStateOf(0)
}
