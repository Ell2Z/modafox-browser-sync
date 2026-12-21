@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package org.modafox.browser.mediacapture

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.Format
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.preference.PreferenceManager
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.modafox.browser.R
import org.modafox.browser.base.ModaFoxActivity
import org.modafox.browser.browser.video.LiveSubtitleCue
import org.modafox.browser.browser.video.LoadedSubtitleTrack
import org.modafox.browser.browser.video.SubtitleCueEngine
import org.modafox.browser.browser.video.SubtitleTextSize
import org.modafox.browser.browser.video.SubtitleVisualStyle
import org.modafox.browser.browser.video.VIDEO_TRACK_AUTO
import org.modafox.browser.browser.video.VIDEO_TRACK_OFF
import org.modafox.browser.browser.video.VideoFit
import org.modafox.browser.browser.video.VideoPipAction
import org.modafox.browser.browser.video.VideoPlaylistItem
import org.modafox.browser.browser.video.VideoPlayerController
import org.modafox.browser.browser.video.VideoPlayerOverlay
import org.modafox.browser.browser.video.VideoPlayerSettings
import org.modafox.browser.browser.video.VideoSubtitleOverlay
import org.modafox.browser.browser.video.VideoTrackOption
import org.modafox.browser.browser.video.VideoUiState
import org.modafox.browser.browser.video.canEnterVideoPip
import org.modafox.browser.browser.video.registerVideoPipReceiver
import org.modafox.browser.browser.video.setVideoBrightness
import org.modafox.browser.browser.video.syncVideoPipParams
import org.modafox.browser.browser.video.toggleVideoRotation
import org.modafox.browser.browser.video.videoBrightness
import org.modafox.browser.browser.video.videoPipParams
import org.modafox.browser.mediacapture.download.HlsSubtitleResolver
import org.modafox.browser.ui.theme.LocalModaFoxColors
import org.modafox.browser.ui.theme.ModaFoxComposeTheme
import org.modafox.browser.util.runQuietly

private const val EXTRA_TAB_ID = "tab_id"
private const val EXTRA_MEDIA_ID = "media_id"
private const val EXTRA_AUDIO_MEDIA_ID = "audio_media_id"
private const val EXTRA_SUBTITLE_MEDIA_ID = "subtitle_media_id"
private const val EXTRA_START_MS = "start_ms"
private const val EXTRA_AUTO_QUALITY = "auto_quality"
private const val EXTRA_DIRECT_URL = "direct_url"
private const val EXTRA_DIRECT_TITLE = "direct_title"
private const val EXTRA_DIRECT_USER_AGENT = "direct_user_agent"
private const val EXTRA_DIRECT_REFERER = "direct_referer"
private const val EXTRA_DIRECT_COOKIES = "direct_cookies"

private const val DIRECT_MEDIA_ID = "direct"
private const val MEDIA_PREFIX = "m:"
private const val EXT_SUB_PREFIX = "extsub:"
private const val LOADED_SUB_PREFIX = "locsub:"
private const val MAX_LOCAL_SUBTITLE_BYTES = 10L * 1024L * 1024L

private fun orientationFor(width: Int?, height: Int?): Int = when {
    width == null || height == null || width <= 0 || height <= 0 -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    height > width -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
    else -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
}

class VideoPreviewActivity : ModaFoxActivity() {

    companion object {
        fun start(
            context: Context,
            tabId: String,
            mediaId: String,
            audioMediaId: String? = null,
            startMs: Long = 0L,
            autoQuality: Boolean = false,
            subtitleMediaId: String? = null
        ) {
            context.startActivity(
                Intent(context, VideoPreviewActivity::class.java)
                    .putExtra(EXTRA_TAB_ID, tabId)
                    .putExtra(EXTRA_MEDIA_ID, mediaId)
                    .putExtra(EXTRA_AUDIO_MEDIA_ID, audioMediaId)
                    .putExtra(EXTRA_SUBTITLE_MEDIA_ID, subtitleMediaId)
                    .putExtra(EXTRA_START_MS, startMs)
                    .putExtra(EXTRA_AUTO_QUALITY, autoQuality)
            )
        }

        fun startDirect(
            context: Context,
            url: String,
            title: String,
            userAgent: String,
            referer: String,
            cookies: String
        ) {
            context.startActivity(
                Intent(context, VideoPreviewActivity::class.java)
                    .putExtra(EXTRA_DIRECT_URL, url)
                    .putExtra(EXTRA_DIRECT_TITLE, title)
                    .putExtra(EXTRA_DIRECT_USER_AGENT, userAgent)
                    .putExtra(EXTRA_DIRECT_REFERER, referer)
                    .putExtra(EXTRA_DIRECT_COOKIES, cookies)
            )
        }
    }

    private fun directMedia(url: String): DetectedMedia {
        val headers = LinkedHashMap<String, String>()
        intent.getStringExtra(EXTRA_DIRECT_USER_AGENT)?.takeIf { it.isNotBlank() }?.let { headers["User-Agent"] = it }
        intent.getStringExtra(EXTRA_DIRECT_COOKIES)?.takeIf { it.isNotBlank() }?.let { headers["Cookie"] = it }
        val title = intent.getStringExtra(EXTRA_DIRECT_TITLE).orEmpty()
        return DetectedMedia(
            id = DIRECT_MEDIA_ID,
            url = url,
            kind = MediaKind.VIDEO,
            format = title.substringAfterLast('.', "").uppercase(Locale.ROOT).ifBlank { "VIDEO" },
            label = title.ifBlank { null },
            pageUrl = intent.getStringExtra(EXTRA_DIRECT_REFERER).orEmpty(),
            requestHeaders = headers
        )
    }

    private val video = VideoUiState().apply { active = true }
    private var player: ExoPlayer? = null
    private var pipReceiver: BroadcastReceiver? = null
    private var resumeOnStart = false
    private var previewTitle = ""
    private var currentMedia: DetectedMedia? = null
    private var currentAudio: DetectedMedia? = null
    private var alternates: List<DetectedMedia> = emptyList()
    private var playlist: List<DetectedMedia> = emptyList()
    private var allDetectedMedia: List<DetectedMedia> = emptyList()
    private var externalCapturedSubs: List<DetectedMedia> = emptyList()
    private var pendingVideo: DetectedMedia? = null
    private var pendingAudio: DetectedMedia? = null
    private var pendingSubtitle: DetectedMedia? = null
    private var optimisticQualityId: String? = null
    private var optimisticAudioId: String? = null
    private var optimisticSubtitleId: String? = null
    private var userLockedOrientation = false
    private var appliedInitialOrientation = false
    private var exoTextCues by mutableStateOf<List<LiveSubtitleCue>>(emptyList())
    private var hasBitmapCues by mutableStateOf(false)
    private var buffering by mutableStateOf(false)
    private var hasError by mutableStateOf(false)

    private val subtitlePickerLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importLocalSubtitle(uri)
    }

    private val canForceOrientation: Boolean
        get() = Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA ||
            resources.configuration.smallestScreenWidthDp < 600

    private val controller = object : VideoPlayerController {
        override val title: String get() = previewTitle
        override val canPip: Boolean get() = canEnterVideoPip()
        override val canBackground: Boolean = false
        override val canLoadSubtitle: Boolean = true
        override val canStyleSubtitles: Boolean = true
        override fun exit() = finish()
        override fun setPaused(paused: Boolean) = setPreviewPaused(paused)
        override fun setMuted(muted: Boolean) {
            video.muted = muted
            player?.volume = if (muted) 0f else 1f
        }
        override fun seek(positionMs: Long) {
            val target = positionMs.coerceAtLeast(0L)
            video.positionMs = target
            player?.seekTo(target)
            updateLoadedSubtitleCues(target)
        }
        override fun skip(seconds: Int) {
            val p = player ?: return
            val target = (p.currentPosition + seconds * 1000L).coerceAtLeast(0L)
            seek(if (video.durationMs > 0) target.coerceAtMost(video.durationMs) else target)
        }
        override fun setRate(rate: Float) {
            video.rate = rate
            player?.setPlaybackSpeed(rate)
        }
        override fun setFit(fit: VideoFit) {
            video.fit = fit
            VideoPlayerSettings.saveFit(this@VideoPreviewActivity, fit)
        }
        override fun enterPip() = enterPreviewPip()
        override fun playInBackground() = Unit
        override fun toggleRotation() {
            userLockedOrientation = true
            toggleVideoRotation()
        }
        override fun brightness(): Float = videoBrightness()
        override fun setBrightness(value: Float) = setVideoBrightness(value)
        override fun selectQuality(id: String) {
            if (id.startsWith(MEDIA_PREFIX)) {
                switchMedia(id.removePrefix(MEDIA_PREFIX))
                return
            }
            optimisticQualityId = id
            updateParameters { params ->
                if (id == VIDEO_TRACK_AUTO) params.clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                else trackOverride(id)?.let { params.setOverrideForType(it) }
            }
        }
        override fun selectAudio(id: String) {
            optimisticAudioId = id
            val p = player ?: return
            val pos = p.currentPosition.coerceAtLeast(0L)
            val isLive = p.isCurrentMediaItemLive
            val wasPlaying = p.playWhenReady
            updateParameters { params ->
                if (id == VIDEO_TRACK_AUTO) params.clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                else trackOverride(id)?.let { params.setOverrideForType(it) }
            }
            if (p.playbackState != Player.STATE_IDLE && p.playbackState != Player.STATE_ENDED) {
                if (!isLive) {
                    p.seekTo(pos)
                } else if (wasPlaying) {
                    p.pause()
                    p.play()
                }
            }
        }
        override fun selectSubtitle(id: String) {
            if (id == VIDEO_TRACK_OFF) {
                video.activeLoadedSubtitleId = null
                exoTextCues = emptyList()
                video.activeCues = emptyList()
                optimisticSubtitleId = VIDEO_TRACK_OFF
                updateParameters { params ->
                    params.clearOverridesOfType(C.TRACK_TYPE_TEXT)
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                }
                return
            }
            if (id.startsWith(LOADED_SUB_PREFIX)) {
                val track = video.loadedSubtitles.firstOrNull { it.id == id } ?: return
                activateLoadedSubtitle(track)
                return
            }
            if (id.startsWith(EXT_SUB_PREFIX)) {
                loadExternalSubtitleAsync(id.removePrefix(EXT_SUB_PREFIX))
                return
            }
            video.activeLoadedSubtitleId = null
            optimisticSubtitleId = id
            updateParameters { params ->
                trackOverride(id)?.let {
                    params.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                        .setOverrideForType(it)
                }
            }
        }
        override fun loadLocalSubtitle() {
            runQuietly { subtitlePickerLauncher.launch(arrayOf("*/*")) }
        }
        override fun setSubtitleSize(size: SubtitleTextSize) {
            video.subtitleSize = size
            VideoPlayerSettings.saveSubtitleSize(this@VideoPreviewActivity, size)
        }
        override fun setSubtitleStyle(style: SubtitleVisualStyle) {
            video.subtitleStyle = style
            VideoPlayerSettings.saveSubtitleStyle(this@VideoPreviewActivity, style)
        }
        override fun playPrevious() = stepPlaylist(-1)
        override fun playNext() = stepPlaylist(1)
        override fun selectPlaylistItem(id: String) {
            val target = playlist.firstOrNull { it.id == id } ?: return
            if (target.id != currentMedia?.id) loadPlaylistItem(target)
        }
    }

    private fun updateParameters(block: (androidx.media3.common.TrackSelectionParameters.Builder) -> Unit) {
        val p = player ?: return
        val builder = p.trackSelectionParameters.buildUpon()
        block(builder)
        p.trackSelectionParameters = builder.build()
        updateTrackOptions(p.currentTracks)
    }

    private fun trackOverride(id: String): TrackSelectionOverride? {
        val parts = id.split(":")
        val groupIndex = parts.getOrNull(1)?.toIntOrNull() ?: return null
        val trackIndex = parts.getOrNull(2)?.toIntOrNull() ?: return null
        val group = player?.currentTracks?.groups?.getOrNull(groupIndex) ?: return null
        if (trackIndex !in 0 until group.length) return null
        return TrackSelectionOverride(group.mediaTrackGroup, trackIndex)
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()

    private fun importLocalSubtitle(uri: Uri) {
        lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                val displayName = queryDisplayName(uri) ?: uri.lastPathSegment ?: "subtitle.srt"
                val rawBytes = runCatching {
                    contentResolver.openInputStream(uri)?.use { input ->
                        val out = ByteArrayOutputStream()
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            if (out.size() + read > MAX_LOCAL_SUBTITLE_BYTES) return@use null
                            out.write(buf, 0, read)
                        }
                        out.toByteArray()
                    }
                }.getOrNull() ?: return@withContext null
                val text = SubtitleCueEngine.decodeSubtitleText(rawBytes)
                val format = SubtitleCueEngine.detectSubtitleFormat(displayName, text) ?: return@withContext null
                val cues = SubtitleCueEngine.parseCues(text, format)
                if (cues.isEmpty()) return@withContext null
                val label = displayName.substringBeforeLast('.').ifBlank { displayName }
                LoadedSubtitleTrack(id = LOADED_SUB_PREFIX + UUID.randomUUID(), label = label, cues = cues)
            }
            if (loaded == null) {
                Toast.makeText(this@VideoPreviewActivity, R.string.video_player_subtitle_load_error, Toast.LENGTH_SHORT).show()
                return@launch
            }
            video.loadedSubtitles = video.loadedSubtitles + loaded
            activateLoadedSubtitle(loaded)
        }
    }

    private fun loadExternalSubtitleAsync(subtitleId: String) {
        val sub = externalCapturedSubs.firstOrNull { it.id == subtitleId }
            ?: allDetectedMedia.firstOrNull { it.id == subtitleId && it.kind == MediaKind.SUBTITLE }
            ?: return
        val loadedKey = LOADED_SUB_PREFIX + sub.id
        video.loadedSubtitles.firstOrNull { it.id == loadedKey }?.let { cached ->
            activateLoadedSubtitle(cached)
            return
        }
        lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                val fetched = HlsSubtitleResolver.fetch(
                    url = sub.url,
                    pageUrl = sub.pageUrl,
                    userAgent = "",
                    headers = sub.requestHeaders,
                    isCancelled = { false }
                ) ?: return@withContext null
                val text = SubtitleCueEngine.decodeSubtitleText(fetched.bytes)
                val format = SubtitleCueEngine.detectSubtitleFormat(sub.url, text) ?: return@withContext null
                val cues = SubtitleCueEngine.parseCues(text, format)
                if (cues.isEmpty()) return@withContext null
                val label = audioTrackName(sub) ?: sub.format
                LoadedSubtitleTrack(id = loadedKey, label = label, cues = cues)
            }
            if (isFinishing || isDestroyed) return@launch
            if (loaded == null) {
                Toast.makeText(this@VideoPreviewActivity, R.string.video_player_subtitle_load_error, Toast.LENGTH_SHORT).show()
                return@launch
            }
            video.loadedSubtitles = video.loadedSubtitles.filterNot { it.id == loadedKey } + loaded
            activateLoadedSubtitle(loaded)
        }
    }

    private fun activateLoadedSubtitle(track: LoadedSubtitleTrack) {
        video.activeLoadedSubtitleId = track.id
        optimisticSubtitleId = track.id
        exoTextCues = emptyList()
        hasBitmapCues = false
        updateParameters { params ->
            params.clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        }
        val pos = player?.currentPosition?.coerceAtLeast(0L) ?: video.positionMs
        updateLoadedSubtitleCues(pos)
    }

    private fun updateLoadedSubtitleCues(positionMs: Long) {
        val activeId = video.activeLoadedSubtitleId ?: return
        val track = video.loadedSubtitles.firstOrNull { it.id == activeId } ?: return
        video.activeCues = SubtitleCueEngine.activeCuesAt(track.cues, positionMs)
    }

    private fun loadPlaylistItem(
        media: DetectedMedia,
        audio: DetectedMedia? = null,
        startMs: Long = 0L,
        autoQuality: Boolean = false,
        subtitle: DetectedMedia? = null
    ) {
        val manifestUrl = media.groupUrl?.takeIf { media.format.uppercase(Locale.ROOT) in setOf("HLS", "DASH") }
        val playMedia = if (manifestUrl != null) media.copy(url = manifestUrl) else media
        val playAudio = if (manifestUrl != null) null else audio?.takeIf { !it.isMuxed }
        currentMedia = media
        currentAudio = audio
        userLockedOrientation = false
        appliedInitialOrientation = false
        optimisticQualityId = null
        optimisticAudioId = null
        optimisticSubtitleId = null
        video.activeLoadedSubtitleId = null
        exoTextCues = emptyList()
        video.activeCues = emptyList()
        hasBitmapCues = false

        if (manifestUrl != null) {
            pendingVideo = if (autoQuality) null else media
            pendingAudio = audio
            alternates = emptyList()
        } else {
            pendingVideo = null
            pendingAudio = null
            val mediaSeconds = media.durationSeconds
            alternates = allDetectedMedia.filter { item ->
                val seconds = item.durationSeconds
                item.kind == MediaKind.VIDEO && item.groupUrl == null &&
                    (seconds == null || mediaSeconds == null || seconds <= 0.0 || mediaSeconds <= 0.0 || kotlin.math.abs(seconds - mediaSeconds) < 3.0)
            }.sortedWith(compareByDescending<DetectedMedia> { it.height ?: 0 }.thenByDescending { it.bandwidthBitsPerSec ?: 0L })
        }
        // Keep standalone external & HLS subtitle playlists ready for instant zero-reload rendering.
        externalCapturedSubs = compatibleCaptureSubtitles(media, allDetectedMedia)
            .filter { it.groupUrl == null || it.groupUrl != media.groupUrl }
        val isExternalSub = subtitle != null && (subtitle.groupUrl == null || subtitle.groupUrl != media.groupUrl)
        pendingSubtitle = if (isExternalSub) null else subtitle

        previewTitle = mediaDisplayName(media)
        val idx = playlist.indexOfFirst { it.id == media.id }
        video.canPrevious = idx > 0
        video.canNext = idx in 0 until playlist.lastIndex
        video.previousLabel = playlist.getOrNull(idx - 1)?.let(::mediaDisplayName)
        video.nextLabel = playlist.getOrNull(idx + 1)?.let(::mediaDisplayName)
        video.playlistItems = if (playlist.size >= 2) {
            playlist.map { item -> VideoPlaylistItem(item.id, mediaDisplayName(item), item.id == media.id) }
        } else {
            emptyList()
        }
        video.ended = false

        val p = player ?: return
        // Reset previous item's track overrides and disabled text flag cleanly.
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .build()
        hasError = false
        video.positionMs = startMs
        video.durationMs = -1L
        p.setMediaSource(buildCombinedMediaPreviewSource(this, playMedia, playAudio), startMs)
        p.prepare()
        p.playWhenReady = true
        updateTrackOptions(p.currentTracks)
        if (isExternalSub) {
            loadExternalSubtitleAsync(subtitle.id)
        }
    }

    private fun mediaDisplayName(media: DetectedMedia): String =
        media.label?.takeIf { it.isNotBlank() }
            ?: runCatching { Uri.parse(media.url).lastPathSegment }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: media.format

    private fun stepPlaylist(delta: Int) {
        val current = currentMedia ?: return
        val idx = playlist.indexOfFirst { it.id == current.id }
        val target = playlist.getOrNull(idx + delta) ?: return
        loadPlaylistItem(target)
    }

    private fun switchMedia(mediaId: String) {
        val p = player ?: return
        val target = alternates.firstOrNull { it.id == mediaId } ?: return
        if (target.id == currentMedia?.id) return
        val position = p.currentPosition.coerceAtLeast(0L)
        val playWhenReady = p.playWhenReady
        currentMedia = target
        // Preserve separate audio track when switching progressive quality alternates.
        val audioToKeep = currentAudio?.takeIf { !it.isMuxed && target.hasAudio != true }
        p.setMediaSource(buildCombinedMediaPreviewSource(this, target, audioToKeep), position)
        p.prepare()
        p.playWhenReady = playWhenReady
        updateTrackOptions(p.currentTracks)
    }

    private fun formatQualityLabel(format: Format, duplicateHeights: Set<Int>): String {
        val base = when {
            format.height > 0 -> getString(R.string.video_player_quality_value, format.height)
            format.bitrate > 0 -> getString(R.string.video_player_bitrate, format.bitrate / 1000)
            else -> format.label ?: format.id ?: getString(R.string.video_player_quality)
        }
        if (format.height <= 0 || format.height !in duplicateHeights) return base
        val extras = ArrayList<String>(2)
        if (format.frameRate >= 48f) extras += "${format.frameRate.toInt()}fps"
        if (ColorInfo.isTransferHdr(format.colorInfo)) extras += "HDR"
        val codecTag = shortVideoCodec(format.codecs)
        if (codecTag != null) extras += codecTag
        if (extras.isEmpty() && format.bitrate > 0) {
            extras += getString(R.string.video_player_bitrate, format.bitrate / 1000)
        }
        return if (extras.isEmpty()) base else "$base · ${extras.joinToString(" ")}"
    }

    private fun shortVideoCodec(codecs: String?): String? {
        val c = codecs?.lowercase(Locale.ROOT) ?: return null
        return when {
            "av01" in c -> "AV1"
            "hvc1" in c || "hev1" in c -> "HEVC"
            "vp09" in c || "vp9" in c -> "VP9"
            else -> null
        }
    }

    private fun mediaQualityLabel(media: DetectedMedia): String =
        media.height?.takeIf { it > 0 }?.let { getString(R.string.video_player_quality_value, it) }
            ?: media.bandwidthBitsPerSec?.takeIf { it > 0 }?.let { getString(R.string.video_player_bitrate, (it / 1000).toInt()) }
            ?: media.label?.takeIf { it.isNotBlank() }
            ?: media.format

    private fun formatRoleHints(format: Format, includeChannels: Boolean): String? {
        val parts = ArrayList<String>(3)
        val rf = format.roleFlags
        val sf = format.selectionFlags
        if ((rf and C.ROLE_FLAG_CAPTION) != 0) parts += "CC"
        if ((sf and C.SELECTION_FLAG_FORCED) != 0) parts += "Forced"
        if ((rf and C.ROLE_FLAG_DESCRIBES_VIDEO) != 0) parts += "AD"
        if ((rf and C.ROLE_FLAG_COMMENTARY) != 0) parts += "Commentary"
        if ((rf and C.ROLE_FLAG_DUB) != 0) parts += "Dub"
        if (includeChannels && format.channelCount >= 6) {
            parts += if (format.channelCount >= 8) "7.1" else "5.1"
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    private fun enrichedTrackLabel(format: Format, ordinal: Int, includeChannels: Boolean): String {
        val base = trackLanguageName(format.label, format.language)
            ?: getString(R.string.video_player_track, ordinal)
        val hints = formatRoleHints(format, includeChannels)
        return if (hints != null && !base.contains(hints, ignoreCase = true)) "$base · $hints" else base
    }

    private fun applyPendingSelection(tracks: Tracks) {
        val p = player ?: return
        if (tracks.groups.isEmpty()) return
        val builder = p.trackSelectionParameters.buildUpon()
        var changed = false

        val targetVideo = pendingVideo
        if (targetVideo != null && tracks.groups.any { it.type == C.TRACK_TYPE_VIDEO }) {
            pendingVideo = null
            findTrack(tracks, C.TRACK_TYPE_VIDEO) { format ->
                (targetVideo.height == null || format.height == targetVideo.height) &&
                    (targetVideo.width == null || format.width <= 0 || format.width == targetVideo.width) &&
                    (targetVideo.bandwidthBitsPerSec == null || format.bitrate <= 0 ||
                        kotlin.math.abs(format.bitrate - targetVideo.bandwidthBitsPerSec) <= targetVideo.bandwidthBitsPerSec / 10)
            }?.let {
                builder.setOverrideForType(it)
                changed = true
            }
        }

        val targetAudio = pendingAudio
        if (targetAudio != null && tracks.groups.any { it.type == C.TRACK_TYPE_AUDIO }) {
            pendingAudio = null
            // Prefer exact language + label match before language-only fallback
            val matched = findTrack(tracks, C.TRACK_TYPE_AUDIO) { format ->
                val langOk = targetAudio.language == null || languagesMatch(format.language, targetAudio.language)
                val labelOk = targetAudio.label != null && format.label.equals(targetAudio.label, ignoreCase = true)
                langOk && labelOk
            } ?: findTrack(tracks, C.TRACK_TYPE_AUDIO) { format ->
                (targetAudio.language != null && languagesMatch(format.language, targetAudio.language)) ||
                    (targetAudio.label != null && format.label.equals(targetAudio.label, ignoreCase = true))
            }
            matched?.let {
                builder.setOverrideForType(it)
                changed = true
            }
        }

        val targetSub = pendingSubtitle
        if (targetSub != null && tracks.groups.any { it.type == C.TRACK_TYPE_TEXT }) {
            val matched = findTrack(tracks, C.TRACK_TYPE_TEXT) { format -> format.id == targetSub.id }
                ?: findTrack(tracks, C.TRACK_TYPE_TEXT) { format ->
                    val langOk = targetSub.language == null || languagesMatch(format.language, targetSub.language)
                    val labelOk = targetSub.label != null && format.label.equals(targetSub.label, ignoreCase = true)
                    langOk && labelOk
                }
                ?: findTrack(tracks, C.TRACK_TYPE_TEXT) { format ->
                    (targetSub.language != null && languagesMatch(format.language, targetSub.language)) ||
                        (targetSub.label != null && format.label.equals(targetSub.label, ignoreCase = true))
                }
            if (matched != null) {
                pendingSubtitle = null
                builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).setOverrideForType(matched)
                changed = true
            }
        }

        if (changed) p.trackSelectionParameters = builder.build()
    }

    private fun findTrack(tracks: Tracks, type: Int, match: (Format) -> Boolean): TrackSelectionOverride? {
        for (group in tracks.groups) {
            if (group.type != type) continue
            for (i in 0 until group.length) {
                if (group.isTrackSupported(i) && match(group.getTrackFormat(i))) {
                    return TrackSelectionOverride(group.mediaTrackGroup, i)
                }
            }
        }
        return null
    }

    private fun updateTrackOptions(tracks: Tracks) {
        val p = player ?: return
        val overrides = p.trackSelectionParameters.overrides.values
        val videoOverride = overrides.firstOrNull { it.type == C.TRACK_TYPE_VIDEO }
        val audioOverride = overrides.firstOrNull { it.type == C.TRACK_TYPE_AUDIO }
        val textOverride = overrides.firstOrNull { it.type == C.TRACK_TYPE_TEXT }
        val textDisabled = C.TRACK_TYPE_TEXT in p.trackSelectionParameters.disabledTrackTypes

        val videoFormats = mutableListOf<Triple<String, Format, Boolean>>()
        val audioFormats = mutableListOf<Triple<String, Format, Boolean>>()
        val textFormats = mutableListOf<Triple<String, Format, Boolean>>()
        var activeAdaptiveHeight = video.videoHeight

        tracks.groups.forEachIndexed { groupIndex, group ->
            for (i in 0 until group.length) {
                if (!group.isTrackSupported(i)) continue
                val format = group.getTrackFormat(i)
                val id = "$groupIndex:$i"
                when (group.type) {
                    C.TRACK_TYPE_VIDEO -> {
                        if (group.isTrackSelected(i) && format.height > 0) activeAdaptiveHeight = format.height
                        val vidId = "v:$id"
                        val isOverridden = videoOverride != null && videoOverride.mediaTrackGroup == group.mediaTrackGroup && i in videoOverride.trackIndices
                        val selected = if (optimisticQualityId != null) optimisticQualityId == vidId else isOverridden
                        videoFormats += Triple(vidId, format, selected)
                    }
                    C.TRACK_TYPE_AUDIO -> {
                        val audId = "a:$id"
                        val isOverridden = audioOverride != null && audioOverride.mediaTrackGroup == group.mediaTrackGroup && i in audioOverride.trackIndices
                        val selected = when {
                            optimisticAudioId == VIDEO_TRACK_AUTO -> false
                            optimisticAudioId != null -> optimisticAudioId == audId
                            audioOverride != null -> isOverridden
                            else -> false
                        }
                        audioFormats += Triple(audId, format, selected)
                    }
                    C.TRACK_TYPE_TEXT -> {
                        val subId = "s:$id"
                        val isOverridden = textOverride != null && textOverride.mediaTrackGroup == group.mediaTrackGroup && i in textOverride.trackIndices
                        val selected = when {
                            video.activeLoadedSubtitleId != null -> false
                            optimisticSubtitleId != null -> optimisticSubtitleId == subId
                            textDisabled -> false
                            textOverride != null -> isOverridden
                            else -> group.isTrackSelected(i)
                        }
                        textFormats += Triple(subId, format, selected)
                    }
                }
            }
        }

        // Qualities
        val current = currentMedia
        val dupHeights = videoFormats.groupingBy { it.second.height }.eachCount().filterValues { it > 1 }.keys
        video.qualities = when {
            videoFormats.size >= 2 -> {
                val autoSelected = if (optimisticQualityId != null) optimisticQualityId == VIDEO_TRACK_AUTO else videoOverride == null
                val autoLabel = if (autoSelected && activeAdaptiveHeight > 0) {
                    "${getString(R.string.video_player_auto)} (${getString(R.string.video_player_quality_value, activeAdaptiveHeight)})"
                } else {
                    getString(R.string.video_player_auto)
                }
                listOf(VideoTrackOption(VIDEO_TRACK_AUTO, autoLabel, autoSelected)) +
                    videoFormats
                        .sortedWith(compareByDescending<Triple<String, Format, Boolean>> { it.second.height }
                            .thenByDescending { it.second.frameRate }
                            .thenByDescending { it.second.bitrate })
                        .map { (id, fmt, sel) -> VideoTrackOption(id, formatQualityLabel(fmt, dupHeights), sel) }
            }
            alternates.size >= 2 && current != null ->
                alternates.map { VideoTrackOption(MEDIA_PREFIX + it.id, mediaQualityLabel(it), it.id == current.id) }
            else -> emptyList()
        }

        // Audio tracks (with Auto option to clear manual overrides)
        video.audioTracks = if (audioFormats.size >= 2) {
            val autoSelected = if (optimisticAudioId != null) optimisticAudioId == VIDEO_TRACK_AUTO else audioOverride == null
            val mapped = audioFormats.mapIndexed { idx, (id, fmt, sel) ->
                VideoTrackOption(id, enrichedTrackLabel(fmt, idx + 1, includeChannels = true), sel)
            }
            listOf(VideoTrackOption(VIDEO_TRACK_AUTO, getString(R.string.video_player_auto), autoSelected)) + mapped
        } else {
            emptyList()
        }

        // Subtitles: Embedded Media3 + Loaded Local/External + Remaining Captured External
        val embeddedOptions = textFormats.mapIndexed { idx, (id, fmt, sel) ->
            VideoTrackOption(id, enrichedTrackLabel(fmt, idx + 1, includeChannels = false), sel)
        }
        val activeLoadedId = video.activeLoadedSubtitleId
        val loadedIds = video.loadedSubtitles.map { it.id }.toSet()
        val loadedOptions = video.loadedSubtitles.map { track ->
            VideoTrackOption(track.id, track.label, track.id == activeLoadedId)
        }
        val embeddedLabels = embeddedOptions.map { it.label.lowercase() }.toSet()
        val extraExternal = externalCapturedSubs
            .filter { (LOADED_SUB_PREFIX + it.id) !in loadedIds }
            .mapIndexed { n, sub ->
                val rawLabel = audioTrackName(sub) ?: getString(R.string.video_player_track, n + 1)
                val label = if (embeddedOptions.isNotEmpty() && rawLabel.lowercase() !in embeddedLabels) {
                    getString(R.string.video_player_subtitle_external_format, rawLabel)
                } else {
                    rawLabel
                }
                VideoTrackOption(EXT_SUB_PREFIX + sub.id, label, false)
            }
            .filter { opt -> embeddedOptions.isEmpty() || opt.label.lowercase() !in embeddedLabels }

        val allSubs = embeddedOptions + loadedOptions + extraExternal
        video.subtitles = if (allSubs.isEmpty()) emptyList() else {
            val offSelected = activeLoadedId == null && embeddedOptions.none { it.selected }
            listOf(VideoTrackOption(VIDEO_TRACK_OFF, getString(R.string.video_player_off), offSelected)) + allSubs
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        hideSystemBars()

        val tabId = intent.getStringExtra(EXTRA_TAB_ID)
        val mediaId = intent.getStringExtra(EXTRA_MEDIA_ID)
        val audioMediaId = intent.getStringExtra(EXTRA_AUDIO_MEDIA_ID)
        val subtitleMediaId = intent.getStringExtra(EXTRA_SUBTITLE_MEDIA_ID)
        val directUrl = intent.getStringExtra(EXTRA_DIRECT_URL)?.takeIf { it.isNotBlank() }
        val detected = if (directUrl != null) emptyList<DetectedMedia>() else tabId?.let { id -> MediaCaptureStore.observe(id).value }.orEmpty()
        allDetectedMedia = detected
        val media = if (directUrl != null) directMedia(directUrl) else detected.firstOrNull { it.id == mediaId }
        if (media == null) {
            finish()
            return
        }
        val audio = audioMediaId?.let { id -> detected.firstOrNull { it.id == id && it.kind == MediaKind.AUDIO } }
        val subtitle = subtitleMediaId?.let { id -> detected.firstOrNull { it.id == id && it.kind == MediaKind.SUBTITLE } }
        val startMs = intent.getLongExtra(EXTRA_START_MS, 0L).coerceAtLeast(0L)
        val autoQuality = intent.getBooleanExtra(EXTRA_AUTO_QUALITY, false)

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
        val exo = ExoPlayer.Builder(this)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
            .apply { addListener(playerListener) }
        player = exo
        playlist = if (directUrl != null) emptyList() else buildDistinctPlaylist(detected, media)
        video.subtitleSize = VideoPlayerSettings.subtitleSize(this)
        video.subtitleStyle = VideoPlayerSettings.subtitleStyle(this)
        video.fit = VideoPlayerSettings.fit(this)
        loadPlaylistItem(media, audio, startMs, autoQuality, subtitle)

        if (canForceOrientation && media.width != null && media.height != null) {
            requestedOrientation = orientationFor(media.width, media.height)
            appliedInitialOrientation = true
        }
        video.paused = false

        val theme = PreferenceManager.getDefaultSharedPreferences(this).getString("app_theme", "system") ?: "system"

        setContent {
            ModaFoxComposeTheme(theme = theme) {
                PreviewScreen(exo)
            }
        }
    }

    private fun buildDistinctPlaylist(detected: List<DetectedMedia>, current: DetectedMedia): List<DetectedMedia> {
        val videos = detected.filter { it.kind == MediaKind.VIDEO }
        if (videos.size <= 1) return videos
        val curSec = current.durationSeconds
        val curUngroupedAlt = videos.filter { item ->
            current.groupUrl == null && item.groupUrl == null &&
                (item.durationSeconds == null || curSec == null || item.durationSeconds <= 0.0 || curSec <= 0.0 || kotlin.math.abs(item.durationSeconds - curSec) < 3.0)
        }.map { it.id }.toSet()
        return videos.groupBy { item ->
            item.groupUrl ?: if (item.id in curUngroupedAlt) "__cur__" else item.id
        }.values.mapNotNull { group ->
            group.firstOrNull { it.id == current.id }
                ?: group.maxWithOrNull(compareBy<DetectedMedia> { it.height ?: 0 }.thenBy { it.bandwidthBitsPerSec ?: 0L })
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(state: Int) {
            buffering = state == Player.STATE_BUFFERING
            if (state == Player.STATE_READY) hasError = false
            video.ended = state == Player.STATE_ENDED
            if (state == Player.STATE_ENDED) video.paused = true
            syncPlayback()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            video.paused = !playWhenReady || player?.playbackState == Player.STATE_ENDED
            syncPlayback()
        }

        override fun onPlayerError(error: PlaybackException) {
            hasError = true
            video.paused = true
            syncPlayback()
        }

        override fun onTracksChanged(tracks: Tracks) {
            optimisticQualityId = null
            optimisticAudioId = null
            optimisticSubtitleId = null
            applyPendingSelection(tracks)
            updateTrackOptions(tracks)
        }

        override fun onCues(cueGroup: CueGroup) {
            if (video.activeLoadedSubtitleId != null) return
            val bitmapFound = cueGroup.cues.any { it.bitmap != null }
            hasBitmapCues = bitmapFound
            if (bitmapFound) {
                exoTextCues = emptyList()
                return
            }
            exoTextCues = cueGroup.cues.mapNotNull { cue ->
                val text = cue.text?.toString()?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val isTop = cue.line != Cue.DIMEN_UNSET && (
                    (cue.lineType == Cue.LINE_TYPE_FRACTION && cue.line <= 0.25f) ||
                        (cue.lineType == Cue.LINE_TYPE_NUMBER && cue.line in 0f..3f)
                    )
                LiveSubtitleCue(text = text, top = isTop)
            }
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (videoSize.width > 0 && videoSize.height > 0) {
                video.videoWidth = videoSize.width
                video.videoHeight = videoSize.height
                // Apply initial orientation once per item; never fight manual rotation on ABR resolution switches.
                if (!video.inPip && !userLockedOrientation && !appliedInitialOrientation && canForceOrientation) {
                    appliedInitialOrientation = true
                    requestedOrientation = orientationFor(videoSize.width, videoSize.height)
                }
                syncVideoPipParams(video, autoEnter = !video.paused)
            }
        }
    }

    private fun setPreviewPaused(paused: Boolean) {
        val p = player ?: return
        if (!paused && p.playbackState == Player.STATE_ENDED) p.seekTo(0L)
        if (!paused && p.playbackState == Player.STATE_IDLE) p.prepare()
        p.playWhenReady = !paused
        video.paused = paused
        syncPlayback()
    }

    private fun syncPlayback() {
        if (video.paused) window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        syncVideoPipParams(video, autoEnter = !video.paused)
    }

    private fun enterPreviewPip() {
        if (!canEnterVideoPip()) return
        runQuietly { enterPictureInPictureMode(videoPipParams(video, autoEnter = false)) }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (!video.paused && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) enterPreviewPip()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        video.inPip = isInPictureInPictureMode
        if (isInPictureInPictureMode) {
            if (pipReceiver == null) {
                pipReceiver = registerVideoPipReceiver { action ->
                    when (action) {
                        VideoPipAction.PLAY -> setPreviewPaused(false)
                        VideoPipAction.PAUSE -> setPreviewPaused(true)
                        VideoPipAction.REWIND -> controller.skip(-VideoPlayerSettings.DEFAULT_SKIP_SECONDS)
                        VideoPipAction.FORWARD -> controller.skip(VideoPlayerSettings.DEFAULT_SKIP_SECONDS)
                    }
                    syncPlayback()
                }
            }
            return
        }
        releasePipReceiver()
        hideSystemBars()
        // Immediately pause when PiP is dismissed to avoid leaking audio before finish().
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            setPreviewPaused(true)
        }
        schedulePipDismissCheck()
    }

    private fun schedulePipDismissCheck() {
        window.decorView.postDelayed({
            if (!isFinishing && !isInPictureInPictureMode && !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) finish()
        }, 350)
    }

    private fun releasePipReceiver() {
        pipReceiver?.let { runQuietly { unregisterReceiver(it) } }
        pipReceiver = null
    }

    override fun onStart() {
        super.onStart()
        if (resumeOnStart) {
            resumeOnStart = false
            setPreviewPaused(false)
        }
    }

    override fun onStop() {
        super.onStop()
        if (isInPictureInPictureMode || video.inPip) {
            schedulePipDismissCheck()
            return
        }
        if (isChangingConfigurations) return
        resumeOnStart = !video.paused
        if (!video.paused) setPreviewPaused(true)
    }

    override fun isImmersiveFullscreen(): Boolean = !video.inPip

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        window.decorView.post { hideSystemBars() }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            hideSystemBars()
            window.decorView.post { hideSystemBars() }
        }
    }

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.action == android.view.KeyEvent.ACTION_DOWN && !video.inPip) {
            val noMod = !event.isCtrlPressed && !event.isAltPressed
            val skip = VideoPlayerSettings.DEFAULT_SKIP_SECONDS
            when {
                noMod && !event.isShiftPressed && (event.keyCode == android.view.KeyEvent.KEYCODE_SPACE || event.keyCode == android.view.KeyEvent.KEYCODE_K) -> {
                    if (event.repeatCount == 0) controller.setPaused(!video.paused)
                    return true
                }
                noMod && !event.isShiftPressed && (event.keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT || event.keyCode == android.view.KeyEvent.KEYCODE_J) -> {
                    controller.skip(-skip)
                    return true
                }
                noMod && !event.isShiftPressed && (event.keyCode == android.view.KeyEvent.KEYCODE_DPAD_RIGHT || event.keyCode == android.view.KeyEvent.KEYCODE_L) -> {
                    controller.skip(skip)
                    return true
                }
                noMod && !event.isShiftPressed && event.keyCode == android.view.KeyEvent.KEYCODE_M -> {
                    if (event.repeatCount == 0) controller.setMuted(!video.muted)
                    return true
                }
                noMod && event.isShiftPressed && event.keyCode == android.view.KeyEvent.KEYCODE_N && video.canNext -> {
                    if (event.repeatCount == 0) controller.playNext()
                    return true
                }
                noMod && event.isShiftPressed && event.keyCode == android.view.KeyEvent.KEYCODE_P && video.canPrevious -> {
                    if (event.repeatCount == 0) controller.playPrevious()
                    return true
                }
                noMod && !event.isShiftPressed && (event.keyCode == android.view.KeyEvent.KEYCODE_ESCAPE || event.keyCode == android.view.KeyEvent.KEYCODE_F) -> {
                    if (event.repeatCount == 0) finish()
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onDestroy() {
        releasePipReceiver()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        player?.removeListener(playerListener)
        player?.release()
        player = null
        super.onDestroy()
    }

    private fun hideSystemBars() {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    @Composable
    private fun PreviewScreen(exo: ExoPlayer) {
        val colors = LocalModaFoxColors.current
        var controlsVisible by remember { mutableStateOf(true) }
        var panelOpen by remember { mutableStateOf(false) }
        LaunchedEffect(exo) {
            while (true) {
                val pos = exo.currentPosition.coerceAtLeast(0L)
                video.positionMs = pos
                video.bufferedMs = exo.bufferedPosition.coerceAtLeast(0L)
                val duration = exo.duration
                video.durationMs = if (exo.isCurrentMediaItemLive || duration == C.TIME_UNSET || duration <= 0) -1L else duration
                video.rate = exo.playbackParameters.speed
                if (video.activeLoadedSubtitleId != null) {
                    updateLoadedSubtitleCues(pos)
                }
                delay(if (video.activeLoadedSubtitleId != null) 120L else 500L)
            }
        }
        val activeOverlayCues = if (video.activeLoadedSubtitleId != null) video.activeCues else exoTextCues
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            PreviewSurface(
                exo = exo,
                fit = video.fit,
                videoWidth = video.videoWidth,
                videoHeight = video.videoHeight,
                showInternalSubtitleView = hasBitmapCues
            )
            if (!video.inPip && activeOverlayCues.isNotEmpty()) {
                VideoSubtitleOverlay(
                    cues = activeOverlayCues,
                    size = video.subtitleSize,
                    style = video.subtitleStyle,
                    controlsVisible = controlsVisible,
                    panelOpen = panelOpen
                )
            }
            if (buffering && !hasError) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.56f))
                ) {
                    CircularProgressIndicator(
                        color = colors.primary,
                        trackColor = Color.White.copy(alpha = 0.22f),
                        modifier = Modifier.size(34.dp)
                    )
                }
            }
            if (hasError) {
                Surface(
                    color = Color.Black.copy(alpha = 0.78f),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                    modifier = Modifier.align(Alignment.Center).padding(horizontal = 24.dp)
                ) {
                    Text(
                        stringResource(R.string.media_capture_video_preview_error),
                        color = Color.White,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp)
                    )
                }
            }
            if (!video.inPip) {
                VideoPlayerOverlay(
                    video = video,
                    controller = controller,
                    onControlsVisibilityChanged = { visible -> controlsVisible = visible },
                    onPanelOpenChanged = { open -> panelOpen = open }
                )
            }
        }
    }
}

@Composable
private fun PreviewSurface(
    exo: ExoPlayer,
    fit: VideoFit,
    videoWidth: Int,
    videoHeight: Int,
    showInternalSubtitleView: Boolean
) {
    val density = LocalDensity.current
    val surfaceModifier = when (fit) {
        VideoFit.RATIO_16_9 -> Modifier.aspectRatio(16f / 9f)
        VideoFit.RATIO_4_3 -> Modifier.aspectRatio(4f / 3f)
        VideoFit.ORIGINAL ->
            if (videoWidth > 0 && videoHeight > 0) with(density) { Modifier.requiredSize(videoWidth.toDp(), videoHeight.toDp()) }
            else Modifier.fillMaxSize()
        else -> Modifier.fillMaxSize()
    }
    val resizeMode = when (fit) {
        VideoFit.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        VideoFit.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        else -> AspectRatioFrameLayout.RESIZE_MODE_FILL
    }
    Box(Modifier.fillMaxSize().clipToBounds(), contentAlignment = Alignment.Center) {
        AndroidView(
            factory = {
                PlayerView(it).apply {
                    useController = false
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    player = exo
                    subtitleView?.visibility = if (showInternalSubtitleView) View.VISIBLE else View.GONE
                }
            },
            update = { view ->
                view.resizeMode = resizeMode
                view.subtitleView?.visibility = if (showInternalSubtitleView) View.VISIBLE else View.GONE
            },
            modifier = surfaceModifier
        )
    }
}
