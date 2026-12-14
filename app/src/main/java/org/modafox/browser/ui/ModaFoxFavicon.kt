package org.modafox.browser.ui

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import org.modafox.browser.browser.home.HomeTileIconFetcher

@Composable
fun rememberModaFoxFavicon(
    pageUrl: String,
    storedFaviconUrl: String = "",
    isIncognito: Boolean = false
): Bitmap? {
    val context = LocalContext.current
    var bitmap by remember(pageUrl, storedFaviconUrl, isIncognito) { mutableStateOf<Bitmap?>(null) }
    var sharp by remember(pageUrl, isIncognito) { mutableStateOf(SharpFavicon.cached(pageUrl, isIncognito)) }
    LaunchedEffect(pageUrl, storedFaviconUrl, isIncognito) {
        val faviconUrl = storedFaviconUrl.ifBlank { FaviconCache.faviconUrlFor(pageUrl) }
        if (faviconUrl.isNotEmpty()) {
            if (isIncognito) {
                FaviconCache.loadMemoryOnly(context, faviconUrl) { bmp -> bitmap = bmp }
            } else {
                FaviconCache.load(context, faviconUrl) { bmp -> bitmap = bmp }
            }
        }
    }
    LaunchedEffect(pageUrl, isIncognito) {
        if (sharp == null) sharp = SharpFavicon.load(context, pageUrl, isIncognito)
        HomeTileIconFetcher.iconUpdates.collect { updatedScope ->
            if (HomeTileIconFetcher.matchesUpdatedScope(pageUrl, updatedScope)) {
                val updated = SharpFavicon.cached(pageUrl, isIncognito)
                    ?: SharpFavicon.load(context, pageUrl, isIncognito)
                if (updated != null) sharp = updated
            }
        }
    }
    return SharpFavicon.pick(bitmap, sharp)
}
