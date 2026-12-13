package org.modafox.browser.browser.delegates

import android.graphics.Bitmap
import org.modafox.browser.R
import org.modafox.browser.browser.MainActivity
import org.modafox.browser.browser.home.HomeEditRequest
import org.modafox.browser.browser.home.HomeSiteTile
import org.modafox.browser.browser.home.HomeTileStore
import org.modafox.browser.browser.home.isModaFoxHomeUrl
import org.modafox.browser.browser.home.newHomeTileId
import org.modafox.browser.browser.home.readHomepageLayout
import org.modafox.browser.browser.webview.ModaFoxGecko
import org.modafox.browser.profiles.WebProfiles
import org.modafox.browser.ui.showModaFoxSnackbar

internal fun MainActivity.openCreateFavorite() {
    val tab = tabManager.activeTab ?: return
    val url = tab.webView.url
    if (url.isNullOrEmpty() || isModaFoxHomeUrl(url)) return
    val title = tab.title.trim().takeIf { it.isNotEmpty() && it != url }.orEmpty()
    uiState.favoriteRequest = HomeEditRequest(null, url, title)
}

internal fun MainActivity.saveFavorite(url: String, title: String, icon: Bitmap?) {
    val profileId = uiState.activeTabId?.let { WebProfiles.profileOfTab(it) } ?: WebProfiles.DEFAULT_ID
    val tileProfile = if (readHomepageLayout(prefs, profileId).separateTiles) profileId else null
    val appContext = applicationContext
    val site = HomeSiteTile(newHomeTileId(), url, title, icon != null)
    ModaFoxGecko.io.execute {
        val tiles = HomeTileStore.load(appContext, tileProfile)
        HomeTileStore.saveAsync(appContext, tiles + site, icon?.let { site.id to it }, tileProfile) {
            if (!isFinishing && !isDestroyed) showModaFoxSnackbar(message = getString(R.string.home_favorite_added))
        }
    }
}
