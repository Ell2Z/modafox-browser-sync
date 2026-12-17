package org.modafox.browser.downloads

import android.content.SharedPreferences
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.preference.PreferenceManager
import org.modafox.browser.R
import org.modafox.browser.ui.AdaptiveWidthContainer
import org.modafox.browser.ui.theme.LocalModaFoxColors
import org.modafox.browser.util.formatFileSize
import java.util.Calendar

private val LibraryBottomPadding = 104.dp
private val GridMinCardWidth = 156.dp
private val GridSpacing = 10.dp

private data class LibrarySection(
    val bucket: LibraryBucket?,
    val items: List<DownloadItem>,
    val totalBytes: Long
)

@Composable
internal fun DownloadsLibraryContent(
    state: DownloadsUiState,
    unfinished: List<DownloadItem>,
    items: List<DownloadItem>,
    gridState: LazyGridState,
    maxContentWidth: Dp?,
    onPause: (Int) -> Unit,
    onResume: (Int) -> Unit,
    onRetry: (Int) -> Unit,
    onPauseAll: () -> Unit,
    onResumeAll: () -> Unit,
    onItemClick: (DownloadItem) -> Unit,
    onItemLongClick: (DownloadItem) -> Unit,
    onShowSheet: (DownloadItem) -> Unit,
    onShare: (DownloadItem) -> Unit,
    onRemove: (DownloadItem) -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { PreferenceManager.getDefaultSharedPreferences(context) }
    val haptics = LocalHapticFeedback.current
    val allCombined = remember(unfinished, items) { unfinished + items }
    val kindCounts = remember(allCombined) { allCombined.groupingBy { downloadFileKind(it.filename) }.eachCount() }
    val kind = state.libraryKind
    val visibleUnfinished = remember(unfinished, kind) {
        if (kind == null) unfinished else unfinished.filter { downloadFileKind(it.filename) == kind }
    }
    val visible = remember(items, kind) {
        if (kind == null) items else items.filter { downloadFileKind(it.filename) == kind }
    }
    val sections = remember(visible, state.sortKey) {
        if (state.sortKey != DownloadSortKey.DATE) {
            if (visible.isEmpty()) emptyList()
            else listOf(LibrarySection(null, visible, visible.sumOf { it.bytesDownloaded }))
        } else {
            val todayStart = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            val buckets = visible.groupBy { bucketFor(libraryTimestamp(it), todayStart) }
            LibraryBucket.entries.mapNotNull { bucket ->
                buckets[bucket]?.let { list ->
                    LibrarySection(bucket, list, list.sumOf { it.bytesDownloaded })
                }
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        if (allCombined.isNotEmpty()) {
            LibraryFilterRow(
                kindCounts = kindCounts,
                total = allCombined.size,
                selected = kind,
                viewMode = state.libraryViewMode,
                menuOpen = state.libraryViewModeMenuOpen,
                onSelectKind = { state.libraryKind = it },
                onOpenViewMenu = { state.libraryViewModeMenuOpen = true },
                onDismissViewMenu = { state.libraryViewModeMenuOpen = false },
                onSelectViewMode = { mode ->
                    if (mode != state.libraryViewMode) {
                        state.libraryViewMode = mode
                        LibraryViewModeStore.save(prefs, mode)
                    }
                }
            )
        }

        if (visibleUnfinished.isEmpty() && visible.isEmpty()) {
            DownloadsEmptyState(
                title = stringResource(
                    if (allCombined.isEmpty() && state.searchQuery.isBlank()) R.string.downloads_library_empty_title
                    else R.string.downloads_empty_filtered
                ),
                hint = if (allCombined.isEmpty() && state.searchQuery.isBlank()) stringResource(R.string.downloads_library_empty_hint) else null,
                actionLabel = null,
                onAction = {}
            )
            return@Column
        }

        AdaptiveWidthContainer(maxContentWidth) {
            LibraryContentGrid(
                state = state,
                prefs = prefs,
                unfinished = visibleUnfinished,
                sections = sections,
                totalCount = visible.size,
                totalBytes = visible.sumOf { it.bytesDownloaded },
                gridState = gridState,
                onStepViewMode = { nextMode ->
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    state.libraryViewMode = nextMode
                    LibraryViewModeStore.save(prefs, nextMode)
                },
                onPause = onPause,
                onResume = onResume,
                onRetry = onRetry,
                onPauseAll = onPauseAll,
                onResumeAll = onResumeAll,
                onItemClick = onItemClick,
                onItemLongClick = onItemLongClick,
                onShowSheet = onShowSheet,
                onShare = onShare,
                onRemove = onRemove
            )
        }
    }
}

@Composable
private fun LibraryContentGrid(
    state: DownloadsUiState,
    prefs: SharedPreferences,
    unfinished: List<DownloadItem>,
    sections: List<LibrarySection>,
    totalCount: Int,
    totalBytes: Long,
    gridState: LazyGridState,
    onStepViewMode: (LibraryViewMode) -> Unit,
    onPause: (Int) -> Unit,
    onResume: (Int) -> Unit,
    onRetry: (Int) -> Unit,
    onPauseAll: () -> Unit,
    onResumeAll: () -> Unit,
    onItemClick: (DownloadItem) -> Unit,
    onItemLongClick: (DownloadItem) -> Unit,
    onShowSheet: (DownloadItem) -> Unit,
    onShare: (DownloadItem) -> Unit,
    onRemove: (DownloadItem) -> Unit
) {
    val canPauseAll = remember(unfinished) {
        unfinished.any {
            it.status == DownloadStatus.QUEUED ||
                (it.status in DownloadStatus.ACTIVELY_WORKING && (it.resumable || it.bytesDownloaded == 0L))
        }
    }
    val canResumeAll = remember(unfinished) { unfinished.any { it.status == DownloadStatus.PAUSED } }

    AnimatedContent(
        targetState = state.libraryViewMode,
        transitionSpec = {
            (fadeIn(tween(180)) + scaleIn(initialScale = 0.98f, animationSpec = tween(180)))
                .togetherWith(fadeOut(tween(120)))
        },
        label = "downloadsViewMode",
        modifier = Modifier
            .fillMaxSize()
            .viewModeStepPinch(
                enabled = !state.libraryViewModeMenuOpen && totalCount > 0,
                currentMode = state.libraryViewMode,
                onStep = onStepViewMode
            )
    ) { mode ->
        val isGrid = mode.isGrid
        val isCompact = mode == LibraryViewMode.COMPACT
        val sidePadding = 16.dp

        LazyVerticalGrid(
            columns = if (isGrid) GridCells.Adaptive(minSize = GridMinCardWidth) else GridCells.Fixed(1),
            state = gridState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = sidePadding, end = sidePadding, bottom = LibraryBottomPadding),
            horizontalArrangement = if (isGrid) Arrangement.spacedBy(GridSpacing) else Arrangement.Start,
            verticalArrangement = if (isGrid) Arrangement.spacedBy(GridSpacing) else Arrangement.Top
        ) {
            if (unfinished.isNotEmpty()) {
                item(key = "h_in_progress", span = { GridItemSpan(maxLineSpan) }) {
                    InProgressHeader(
                        count = unfinished.size,
                        canPauseAll = canPauseAll,
                        canResumeAll = canResumeAll,
                        inset = 4.dp,
                        onPauseAll = onPauseAll,
                        onResumeAll = onResumeAll
                    )
                }
                val activeLastIndex = unfinished.lastIndex
                itemsIndexed(
                    items = unfinished,
                    key = { _, item -> "active_${item.id}" },
                    span = { _, _ -> GridItemSpan(maxLineSpan) }
                ) { index, item ->
                    ActiveDownloadRow(
                        item = item,
                        shape = libraryGroupShape(isFirst = index == 0, isLast = index == activeLastIndex, compact = isCompact),
                        isSelected = item.id in state.selectedIds,
                        isInSelectionMode = state.isInSelectionMode,
                        onPause = onPause,
                        onResume = onResume,
                        onRetry = onRetry,
                        onClick = { onItemClick(item) },
                        onLongClick = { onItemLongClick(item) },
                        onMore = { onShowSheet(item) },
                        onRemove = { onRemove(item) },
                        modifier = Modifier.animateItem()
                    )
                }
            }

            if (totalCount > 0) {
                item(key = "summary", span = { GridItemSpan(maxLineSpan) }) {
                    LibrarySummaryRow(totalCount, totalBytes)
                }
            }

            sections.forEach { section ->
                if (section.bucket != null) {
                    item(key = "h_${section.bucket.name}", span = { GridItemSpan(maxLineSpan) }) {
                        LibrarySectionHeaderRow(section.bucket, section.items.size, section.totalBytes)
                    }
                }
                val lastIndex = section.items.lastIndex
                itemsIndexed(
                    items = section.items,
                    key = { _, item -> item.id }
                ) { index, item ->
                    val isSelected = item.id in state.selectedIds
                    if (isGrid) {
                        LibraryGridCard(
                            item = item,
                            bucket = section.bucket,
                            selected = isSelected,
                            selectionMode = state.isInSelectionMode,
                            onClick = { onItemClick(item) },
                            onLongClick = { onItemLongClick(item) },
                            onShowSheet = { onShowSheet(item) },
                            modifier = Modifier.animateItem()
                        )
                    } else {
                        LibraryListRow(
                            item = item,
                            bucket = section.bucket,
                            compact = isCompact,
                            shape = libraryGroupShape(isFirst = index == 0, isLast = index == lastIndex, compact = isCompact),
                            selected = isSelected,
                            selectionMode = state.isInSelectionMode,
                            onClick = { onItemClick(item) },
                            onLongClick = { onItemLongClick(item) },
                            onShowSheet = { onShowSheet(item) },
                            onShare = { onShare(item) },
                            onRemove = { onRemove(item) },
                            modifier = Modifier.animateItem()
                        )
                    }
                }
            }
        }
    }
}

private val PinchOrder = listOf(LibraryViewMode.GRID, LibraryViewMode.LIST, LibraryViewMode.COMPACT)

private fun Modifier.viewModeStepPinch(
    enabled: Boolean,
    currentMode: LibraryViewMode,
    onStep: (LibraryViewMode) -> Unit
): Modifier = if (!enabled) this else pointerInput(currentMode) {
    val latestMode = currentMode
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        var pinching = false
        var accumulatedZoom = 1f
        var activeIndex = PinchOrder.indexOf(latestMode).coerceAtLeast(0)
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val pressed = event.changes.count { it.pressed }
            if (!pinching && pressed >= 2) {
                pinching = true
                accumulatedZoom = 1f
            }
            if (pinching) {
                if (pressed >= 2) {
                    val zoom = event.calculateZoom()
                    if (zoom > 0f) {
                        accumulatedZoom *= zoom
                        if (accumulatedZoom <= 0.78f && activeIndex < PinchOrder.lastIndex) {
                            activeIndex++
                            accumulatedZoom = 1f
                            onStep(PinchOrder[activeIndex])
                        } else if (accumulatedZoom >= 1.28f && activeIndex > 0) {
                            activeIndex--
                            accumulatedZoom = 1f
                            onStep(PinchOrder[activeIndex])
                        }
                    }
                }
                event.changes.forEach { it.consume() }
            }
        } while (event.changes.any { it.pressed })
    }
}

@Composable
private fun LibrarySummaryRow(count: Int, bytes: Long) {
    val colors = LocalModaFoxColors.current
    Text(
        text = pluralStringResource(R.plurals.downloads_library_summary, count, count, formatFileSize(bytes)),
        color = colors.secondaryText,
        fontSize = 12.sp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 4.dp)
    )
}

@Composable
private fun LibrarySectionHeaderRow(bucket: LibraryBucket, count: Int, bytes: Long) {
    val colors = LocalModaFoxColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 4.dp, top = 14.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = bucketLabel(bucket),
            color = colors.primary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.2.sp,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = pluralStringResource(R.plurals.downloads_library_summary, count, count, formatFileSize(bytes)),
            color = colors.secondaryText,
            fontSize = 12.sp
        )
    }
}

@Composable
private fun bucketLabel(bucket: LibraryBucket): String = stringResource(
    when (bucket) {
        LibraryBucket.TODAY -> R.string.downloads_group_today
        LibraryBucket.YESTERDAY -> R.string.downloads_group_yesterday
        LibraryBucket.THIS_WEEK -> R.string.downloads_group_this_week
        LibraryBucket.THIS_MONTH -> R.string.downloads_group_this_month
        LibraryBucket.OLDER -> R.string.downloads_group_older
    }
)

@Composable
internal fun kindLabel(kind: DownloadFileKind): String = stringResource(
    when (kind) {
        DownloadFileKind.VIDEO -> R.string.downloads_type_video
        DownloadFileKind.AUDIO -> R.string.downloads_type_audio
        DownloadFileKind.IMAGE -> R.string.downloads_type_image
        DownloadFileKind.DOCUMENT -> R.string.downloads_type_document
        DownloadFileKind.ARCHIVE -> R.string.downloads_type_archive
        DownloadFileKind.APP -> R.string.downloads_type_app
        DownloadFileKind.OTHER -> R.string.downloads_type_other
    }
)

@Composable
private fun LibraryFilterRow(
    kindCounts: Map<DownloadFileKind, Int>,
    total: Int,
    selected: DownloadFileKind?,
    viewMode: LibraryViewMode,
    menuOpen: Boolean,
    onSelectKind: (DownloadFileKind?) -> Unit,
    onOpenViewMenu: () -> Unit,
    onDismissViewMenu: () -> Unit,
    onSelectViewMode: (LibraryViewMode) -> Unit
) {
    val colors = LocalModaFoxColors.current
    val kinds = DownloadFileKind.entries.filter { (kindCounts[it] ?: 0) > 0 || it == selected }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        LazyRow(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item(key = "all") {
                FilterChipPill(stringResource(R.string.downloads_filter_all), total, null, selected == null) {
                    onSelectKind(null)
                }
            }
            kinds.forEach { kind ->
                item(key = kind.name) {
                    FilterChipPill(
                        label = kindLabel(kind),
                        count = kindCounts[kind] ?: 0,
                        icon = downloadKindIcon(kind),
                        selected = selected == kind
                    ) {
                        onSelectKind(if (selected == kind) null else kind)
                    }
                }
            }
        }
        Box(
            modifier = Modifier
                .width(1.dp)
                .height(20.dp)
                .background(colors.divider)
        )
        Box(modifier = Modifier.padding(start = 2.dp, end = 6.dp)) {
            IconButton(onClick = onOpenViewMenu) {
                Icon(
                    imageVector = viewModeIcon(viewMode),
                    contentDescription = stringResource(R.string.downloads_view_mode),
                    tint = colors.iconTint
                )
            }
            LibraryViewModeMenu(
                expanded = menuOpen,
                current = viewMode,
                onDismiss = onDismissViewMenu,
                onSelect = onSelectViewMode
            )
        }
    }
}

@Composable
internal fun FilterChipPill(
    label: String,
    count: Int?,
    icon: ImageVector?,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    val shape = RoundedCornerShape(50)
    val content = if (selected) colors.onPrimary else colors.onSurface
    Row(
        Modifier
            .height(34.dp)
            .clip(shape)
            .background(if (selected) colors.primary else colors.cardBackground)
            .then(if (selected) Modifier else Modifier.border(1.dp, colors.divider, shape))
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(label, color = content, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        if (count != null) {
            Spacer(Modifier.width(5.dp))
            Text(count.toString(), color = content.copy(alpha = 0.65f), fontSize = 12.sp, maxLines = 1)
        }
    }
}
