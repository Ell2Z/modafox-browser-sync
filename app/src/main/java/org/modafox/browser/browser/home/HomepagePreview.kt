package org.modafox.browser.browser.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.preference.PreferenceManager
import org.modafox.browser.R
import org.modafox.browser.browser.customSearchEngineName
import org.modafox.browser.browser.engineDisplayName
import org.modafox.browser.browser.searchEngineFor
import org.modafox.browser.ui.theme.LocalModaFoxColors
import java.util.Calendar

private const val PREVIEW_WIDTH = 360
private const val PREVIEW_HEIGHT = 680
private const val PREVIEW_COLUMNS = 3

internal const val HOMEPAGE_PREVIEW_RATIO = PREVIEW_HEIGHT.toFloat() / PREVIEW_WIDTH

@Composable
internal fun HomepagePreview(layout: HomepageLayout, profileId: String?, width: Dp, modifier: Modifier = Modifier) {
    val colors = LocalModaFoxColors.current
    val baseDensity = LocalDensity.current
    val scale = width.value / PREVIEW_WIDTH
    val scaledDensity = remember(baseDensity, scale) { Density(baseDensity.density * scale, baseDensity.fontScale) }
    val shape = RoundedCornerShape(width * 0.08f)
    Box(
        modifier
            .size(width, width * HOMEPAGE_PREVIEW_RATIO)
            .clip(shape)
            .border(1.dp, colors.divider, shape)
    ) {
        CompositionLocalProvider(LocalDensity provides scaledDensity) {
            HomepagePreviewContent(layout, profileId)
        }
        Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } })
    }
}

@Composable
private fun HomepagePreviewContent(layout: HomepageLayout, profileId: String?) {
    val colors = LocalModaFoxColors.current
    val context = LocalContext.current
    val prefs = remember { PreferenceManager.getDefaultSharedPreferences(context) }
    val tileProfile = if (layout.separateTiles) profileId else null
    val historyRevision by org.modafox.browser.history.SearchHistoryManager.revision.collectAsState()
    val tiles by produceState<List<HomeTile>>(emptyList(), tileProfile) { value = loadHomeTiles(context, tileProfile) }
    val recent by produceState<List<HomeSite>>(emptyList(), historyRevision) { value = loadRecentSites(context) }
    val isExtended = layout.design == HOMEPAGE_DESIGN_EXTENDED
    val tileUrls = remember(tiles) { tiles.allSites().map { it.url }.toSet() }
    val recentShown = remember(recent, tileUrls) { recent.filter { it.url !in tileUrls }.take(5) }
    val engineName = engineDisplayName(searchEngineFor(prefs, false), customSearchEngineName(prefs, false))
    val hint = stringResource(R.string.search_bar_hint_short, engineName)
    val greeting = stringResource(
        when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
            in 5..11 -> R.string.home_greeting_morning
            in 12..17 -> R.string.home_greeting_afternoon
            else -> R.string.home_greeting_evening
        }
    )
    val dateText = remember {
        val locale = java.util.Locale.getDefault()
        val pattern = android.text.format.DateFormat.getBestDateTimePattern(locale, "EEEEMMMMd")
        java.text.SimpleDateFormat(pattern, locale).format(java.util.Date())
    }
    val columns = if (layout.columns > 0) layout.columns else PREVIEW_COLUMNS
    val searchCorner = 28.dp

    Box(
        Modifier
            .fillMaxSize()
            .background(colors.background)
            .clipToBounds()
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = HomepageOpticalCenterArrangement
        ) {
            if (isExtended) {
                HomeDesktopHero(
                    isIncognito = false,
                    compact = false,
                    greeting = greeting,
                    date = dateText
                )
                Spacer(Modifier.height(24.dp))
                HomeSearchPill(
                    hint = hint, onClick = {}, onVoice = {}, corner = searchCorner
                )
            } else {
                HomeHero(
                    isIncognito = false,
                    compact = false
                )
                Spacer(Modifier.height(28.dp))
            }
            if (layout.showFavorites) {
                if (isExtended) Spacer(Modifier.height(18.dp))
                Column(Modifier.fillMaxWidth()) {
                    HomeSectionTitle(stringResource(R.string.home_favorites))
                    if (tiles.isEmpty()) {
                        HomeEmptyFavorites {}
                    } else {
                        tiles.take(columns * 2).chunked(columns).forEach { row ->
                            Row(Modifier.fillMaxWidth()) {
                                row.forEach { tile ->
                                    Box(Modifier.weight(1f)) {
                                        HomeTileCell(tile, isExtended, 0, false, {}, {}) {}
                                    }
                                }
                                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
            if (layout.showRecent && recentShown.isNotEmpty()) {
                if (isExtended || layout.showFavorites) Spacer(Modifier.height(18.dp))
                Column(Modifier.fillMaxWidth()) {
                    HomeSectionTitle(stringResource(R.string.home_recent))
                    HomeRecentCard(recentShown, {}, { emptyList() })
                }
            }
        }
    }
    }
