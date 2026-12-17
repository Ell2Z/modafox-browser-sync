package org.modafox.browser.downloads

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import org.modafox.browser.R
import org.modafox.browser.util.formatFileSize
import org.modafox.browser.util.formatRelativeTimestamp
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

internal enum class LibraryBucket { TODAY, YESTERDAY, THIS_WEEK, THIS_MONTH, OLDER }

internal fun bucketFor(timestamp: Long, todayStart: Long): LibraryBucket {
    val day = 24L * 60L * 60L * 1000L
    return when {
        timestamp >= todayStart -> LibraryBucket.TODAY
        timestamp >= todayStart - day -> LibraryBucket.YESTERDAY
        timestamp >= todayStart - 6 * day -> LibraryBucket.THIS_WEEK
        timestamp >= todayStart - 29 * day -> LibraryBucket.THIS_MONTH
        else -> LibraryBucket.OLDER
    }
}

internal fun libraryTimestamp(item: DownloadItem): Long =
    item.completedAt.takeIf { it > 0L } ?: item.startedAt

@Immutable
internal data class DownloadRowMeta(
    val title: String,
    val subtitle: String,
    val gridSubtitle: String,
    val sizeText: String,
    val extension: String?
)

@Composable
internal fun rememberDownloadRowMeta(
    item: DownloadItem,
    thumbnail: DownloadThumbnail?,
    bucket: LibraryBucket?
): DownloadRowMeta {
    val context = LocalContext.current
    val kind = downloadFileKind(item.filename)
    val details = libraryMetaParts(item, thumbnail, includeSize = false)
    val title = thumbnail?.appLabel?.takeIf { it.isNotBlank() }
        ?: thumbnail?.title?.takeIf { kind == DownloadFileKind.AUDIO && it.isNotBlank() }
        ?: item.filename

    return remember(
        item.id,
        title,
        item.filename,
        item.bytesDownloaded,
        item.completedAt,
        item.startedAt,
        item.url,
        item.streamPageUrl,
        details,
        thumbnail?.durationMs,
        bucket
    ) {
        val sizeText = formatFileSize(item.bytesDownloaded)
        val ts = libraryTimestamp(item)
        val timeText = if (ts > 0L) formatLibraryItemTime(context, ts, bucket) else null
        val duration = thumbnail?.durationMs?.takeIf { it > 0L }?.let { formatMediaDuration(it) }
        val host = sourceHost(item)
        val subtitleParts = buildList {
            addAll(details)
            timeText?.let { add(it) }
            host?.let { add(it) }
        }
        val gridParts = listOfNotNull(sizeText, duration ?: timeText)
        val extension = item.filename.substringAfterLast('.', "")
            .uppercase(Locale.US)
            .takeIf { it.isNotEmpty() && it.length <= 5 }

        DownloadRowMeta(
            title = title,
            subtitle = subtitleParts.joinToString(" · "),
            gridSubtitle = gridParts.joinToString(" · "),
            sizeText = sizeText,
            extension = extension
        )
    }
}

private fun formatLibraryItemTime(
    context: Context,
    millis: Long,
    bucket: LibraryBucket?
): String {
    if (bucket == null) return formatRelativeTimestamp(millis)
    val locale = Locale.getDefault()
    val date = Date(millis)
    val is24h = DateFormat.is24HourFormat(context)
    return when (bucket) {
        LibraryBucket.TODAY, LibraryBucket.YESTERDAY -> {
            val pattern = if (is24h) "HH:mm" else "h:mm a"
            SimpleDateFormat(pattern, locale).format(date)
        }
        LibraryBucket.THIS_WEEK -> {
            val pattern = if (is24h) "EEE, HH:mm" else "EEE, h:mm a"
            SimpleDateFormat(pattern, locale).format(date)
        }
        LibraryBucket.THIS_MONTH, LibraryBucket.OLDER -> {
            val itemYear = Calendar.getInstance().apply { timeInMillis = millis }.get(Calendar.YEAR)
            val nowYear = Calendar.getInstance().get(Calendar.YEAR)
            val pattern = if (itemYear == nowYear) "MMM d" else "MMM d, yyyy"
            SimpleDateFormat(pattern, locale).format(date)
        }
    }
}

@Composable
internal fun libraryMetaParts(
    item: DownloadItem,
    thumbnail: DownloadThumbnail?,
    includeSize: Boolean = true
): List<String> {
    val kind = downloadFileKind(item.filename)
    val details = mutableListOf<String>()
    if (includeSize) details += formatFileSize(item.bytesDownloaded)
    if (thumbnail != null) {
        when (kind) {
            DownloadFileKind.VIDEO -> {
                if (thumbnail.width > 0 && thumbnail.height > 0) details += "${thumbnail.width} × ${thumbnail.height}"
                if (thumbnail.durationMs > 0L) details += formatMediaDuration(thumbnail.durationMs)
            }
            DownloadFileKind.AUDIO -> {
                thumbnail.artist?.let { details += it }
                if (thumbnail.durationMs > 0L) details += formatMediaDuration(thumbnail.durationMs)
            }
            DownloadFileKind.IMAGE -> if (thumbnail.width > 0 && thumbnail.height > 0) details += "${thumbnail.width} × ${thumbnail.height}"
            DownloadFileKind.APP -> thumbnail.appVersion?.let { details += stringResource(R.string.downloads_meta_version, it) }
            else -> if (thumbnail.pageCount > 0) details += pluralStringResource(R.plurals.downloads_meta_pages, thumbnail.pageCount, thumbnail.pageCount)
        }
    }
    return details
}
