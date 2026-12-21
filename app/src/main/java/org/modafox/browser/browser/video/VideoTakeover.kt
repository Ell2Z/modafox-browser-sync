package org.modafox.browser.browser.video

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.preference.PreferenceManager
import org.modafox.browser.R

object VideoPlayerSettings {
    const val PREF_ENABLED = "video_player_enabled"
    const val PREF_FIT = "video_player_fit"
    private const val PREF_SUBTITLE_SIZE = "video_player_subtitle_size"
    private const val PREF_SUBTITLE_STYLE = "video_player_subtitle_style"
    const val DEFAULT_SKIP_SECONDS = 10
    const val DEFAULT_HIDE_DELAY_MS = 4000L
    private const val PREF_FLOATING_X = "video_player_floating_sx"
    private const val PREF_FLOATING_Y = "video_player_floating_sy"

    fun isEnabled(context: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context).getBoolean(PREF_ENABLED, true)

    internal fun fit(context: Context): VideoFit {
        val key = PreferenceManager.getDefaultSharedPreferences(context).getString(PREF_FIT, null)
        return VideoFit.entries.firstOrNull { it.key == key } ?: VideoFit.FIT
    }

    internal fun saveFit(context: Context, fit: VideoFit) {
        PreferenceManager.getDefaultSharedPreferences(context).edit().putString(PREF_FIT, fit.key).apply()
    }

    internal fun subtitleSize(context: Context): SubtitleTextSize {
        val key = PreferenceManager.getDefaultSharedPreferences(context).getString(PREF_SUBTITLE_SIZE, null)
        return SubtitleTextSize.entries.firstOrNull { it.key == key } ?: SubtitleTextSize.MEDIUM
    }

    internal fun saveSubtitleSize(context: Context, size: SubtitleTextSize) {
        PreferenceManager.getDefaultSharedPreferences(context).edit().putString(PREF_SUBTITLE_SIZE, size.key).apply()
    }

    internal fun subtitleStyle(context: Context): SubtitleVisualStyle {
        val key = PreferenceManager.getDefaultSharedPreferences(context).getString(PREF_SUBTITLE_STYLE, null)
        return SubtitleVisualStyle.entries.firstOrNull { it.key == key } ?: SubtitleVisualStyle.BOX
    }

    internal fun saveSubtitleStyle(context: Context, style: SubtitleVisualStyle) {
        PreferenceManager.getDefaultSharedPreferences(context).edit().putString(PREF_SUBTITLE_STYLE, style.key).apply()
    }

    internal fun savedFloatingPosition(context: Context): Pair<Float, Float>? {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        val x = prefs.getFloat(PREF_FLOATING_X, -1f)
        val y = prefs.getFloat(PREF_FLOATING_Y, -1f)
        return if (x in 0f..1f && y in 0f..1f) x to y else null
    }

    internal fun saveFloatingPosition(context: Context, fx: Float, fy: Float) {
        PreferenceManager.getDefaultSharedPreferences(context).edit()
            .putFloat(PREF_FLOATING_X, fx.coerceIn(0f, 1f))
            .putFloat(PREF_FLOATING_Y, fy.coerceIn(0f, 1f))
            .apply()
    }

    internal fun clearFloatingPosition(context: Context) {
        PreferenceManager.getDefaultSharedPreferences(context).edit()
            .remove(PREF_FLOATING_X)
            .remove(PREF_FLOATING_Y)
            .apply()
    }
}

internal enum class VideoFit(val key: String, val label: Int) {
    FIT("fit", R.string.video_player_fit_fit),
    STRETCH("fill", R.string.video_player_fit_stretch),
    ZOOM("cover", R.string.video_player_fit_zoom),
    ORIGINAL("none", R.string.video_player_fit_original),
    RATIO_16_9("r169", R.string.video_player_fit_16_9),
    RATIO_4_3("r43", R.string.video_player_fit_4_3)
}

internal data class VideoCandidate(
    val tabId: String?,
    val id: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
)

internal enum class SubtitleTextSize(val key: String, val label: Int, val fractionalSize: Float) {
    SMALL("s", R.string.video_player_subtitle_size_small, 0.042f),
    MEDIUM("m", R.string.video_player_subtitle_size_medium, 0.0533f),
    LARGE("l", R.string.video_player_subtitle_size_large, 0.068f),
    EXTRA_LARGE("xl", R.string.video_player_subtitle_size_xl, 0.084f)
}

internal enum class SubtitleVisualStyle(val key: String, val label: Int) {
    BOX("box", R.string.video_player_subtitle_style_box),
    OUTLINE("outline", R.string.video_player_subtitle_style_outline),
    YELLOW("yellow", R.string.video_player_subtitle_style_yellow)
}

internal data class VideoTrackOption(val id: String, val label: String, val selected: Boolean)

internal data class VideoPlaylistItem(val id: String, val label: String, val current: Boolean)

internal const val VIDEO_TRACK_AUTO = "auto"
internal const val VIDEO_TRACK_OFF = "off"

internal class VideoUiState {
    var candidate by mutableStateOf<VideoCandidate?>(null)
    var floatingWakeTick by mutableIntStateOf(0)
    var active by mutableStateOf(false)
    var paused by mutableStateOf(true)
    var buffering by mutableStateOf(false)
    var ended by mutableStateOf(false)
    var muted by mutableStateOf(false)
    var positionMs by mutableLongStateOf(0L)
    var durationMs by mutableLongStateOf(-1L)
    var bufferedMs by mutableLongStateOf(0L)
    var rate by mutableFloatStateOf(1f)
    var videoWidth by mutableIntStateOf(0)
    var videoHeight by mutableIntStateOf(0)
    var fit by mutableStateOf(VideoFit.FIT)
    var inPip by mutableStateOf(false)
    var qualities by mutableStateOf<List<VideoTrackOption>>(emptyList())
    var audioTracks by mutableStateOf<List<VideoTrackOption>>(emptyList())
    var subtitles by mutableStateOf<List<VideoTrackOption>>(emptyList())
    var subtitleSize by mutableStateOf(SubtitleTextSize.MEDIUM)
    var subtitleStyle by mutableStateOf(SubtitleVisualStyle.BOX)
    var activeCues by mutableStateOf<List<LiveSubtitleCue>>(emptyList())
    var pageQualities: List<VideoTrackOption> = emptyList()
    var pageAudioTracks: List<VideoTrackOption> = emptyList()
    var pageSubtitles: List<VideoTrackOption> = emptyList()
    var captureSubtitles: List<VideoTrackOption> = emptyList()
    var loadedSubtitles: List<LoadedSubtitleTrack> = emptyList()
    var activeLoadedSubtitleId by mutableStateOf<String?>(null)
    var activeVideoSrc: String = ""
    var canPrevious by mutableStateOf(false)
    var canNext by mutableStateOf(false)
    var previousLabel by mutableStateOf<String?>(null)
    var nextLabel by mutableStateOf<String?>(null)
    var playlistItems by mutableStateOf<List<VideoPlaylistItem>>(emptyList())
    var pageVideoCount = 1
    var pageVideoIndex = 0
    var navPrevious = false
    var navNext = false
    var autoFullscreenUntil = 0L
    var autoFullscreenTabId: String? = null
    var pipPending = false
    var pipRequestedAt = 0L
    var resumeAfterPip = false

    fun reset() {
        active = false
        paused = true
        buffering = false
        ended = false
        muted = false
        positionMs = 0L
        durationMs = -1L
        bufferedMs = 0L
        rate = 1f
        videoWidth = 0
        videoHeight = 0
        qualities = emptyList()
        audioTracks = emptyList()
        subtitles = emptyList()
        activeCues = emptyList()
        pageQualities = emptyList()
        pageAudioTracks = emptyList()
        pageSubtitles = emptyList()
        captureSubtitles = emptyList()
        loadedSubtitles = emptyList()
        activeLoadedSubtitleId = null
        activeVideoSrc = ""
        canPrevious = false
        canNext = false
        previousLabel = null
        nextLabel = null
        playlistItems = emptyList()
        pageVideoCount = 1
        pageVideoIndex = 0
        navPrevious = false
        navNext = false
        pipPending = false
        resumeAfterPip = false
    }
}
