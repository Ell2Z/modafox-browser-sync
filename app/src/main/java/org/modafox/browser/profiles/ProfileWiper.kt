package org.modafox.browser.profiles

import android.content.Context
import org.modafox.browser.bookmarks.BookmarkManager
import org.modafox.browser.browser.webview.ModaFoxGecko
import org.modafox.browser.downloads.ModaFoxDownloadManager
import org.modafox.browser.extensions.ProfileExtensions
import org.modafox.browser.history.SearchHistoryManager
import org.modafox.browser.settings.sitepermissions.SitePermissionManager
import org.modafox.browser.shortcuts.ShortcutStore
import org.modafox.browser.tabs.TabSessionManager

object ProfileWiper {

    fun eraseData(context: Context, profileId: String, keepDownloads: Boolean, synchronous: Boolean = false) {
        if (profileId == WebProfiles.DEFAULT_ID) return
        val app = context.applicationContext
        WebProfiles.clearData(profileId)
        if (synchronous) TabSessionManager.removeProfile(app, profileId)
        ModaFoxGecko.io.execute {
            if (!synchronous) TabSessionManager.removeProfile(app, profileId)
            ShortcutStore.clearProfile(app, profileId)
            BookmarkManager.removeProfile(app, profileId)
            SearchHistoryManager.removeProfile(app, profileId)
            SitePermissionManager.removeProfile(app, profileId)
            ProfileExtensions.forget(app, profileId)
            if (keepDownloads) ModaFoxDownloadManager.reassignProfile(app, profileId)
            else ModaFoxDownloadManager.removeProfileDownloads(app, profileId)
        }
    }

    fun purgeTemporary(context: Context, synchronous: Boolean) {
        if (!ProfileRepository.mayHaveTemporaryProfiles(context)) return
        ProfileRepository.all(context).filter { it.temporary }.forEach {
            eraseData(context, it.id, keepDownloads = false, synchronous = synchronous)
        }
        ProfileRepository.refreshTemporaryFlag(context)
    }
}
