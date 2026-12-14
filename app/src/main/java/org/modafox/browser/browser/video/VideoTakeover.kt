package org.modafox.browser.browser.video

import android.content.Context
import android.webkit.JavascriptInterface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.preference.PreferenceManager
import org.modafox.browser.R
import org.modafox.browser.browser.MainActivity
import org.modafox.browser.browser.delegates.onVideoCandidates
import org.modafox.browser.browser.delegates.onVideoDetached
import org.modafox.browser.browser.delegates.onVideoFloatingWake
import org.modafox.browser.browser.delegates.onVideoNavState
import org.modafox.browser.browser.delegates.onVideoState
import org.modafox.browser.browser.webview.ModaFoxWebView

object VideoPlayerSettings {
    const val PREF_ENABLED = "video_player_enabled"
    const val PREF_FIT = "video_player_fit"
    const val DEFAULT_SKIP_SECONDS = 10
    const val DEFAULT_HIDE_DELAY_MS = 4000L
    private const val PREF_FLOATING_X = "video_player_floating_vx"
    private const val PREF_FLOATING_Y = "video_player_floating_vy"

    fun isEnabled(context: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context).getBoolean(PREF_ENABLED, true)

    internal fun fit(context: Context): VideoFit {
        val key = PreferenceManager.getDefaultSharedPreferences(context).getString(PREF_FIT, null)
        return VideoFit.entries.firstOrNull { it.key == key } ?: VideoFit.FIT
    }

    internal fun saveFit(context: Context, fit: VideoFit) {
        PreferenceManager.getDefaultSharedPreferences(context).edit().putString(PREF_FIT, fit.key).apply()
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

internal data class VideoTrackOption(val id: String, val label: String, val selected: Boolean)

internal const val VIDEO_TRACK_AUTO = "auto"
internal const val VIDEO_TRACK_OFF = "off"

internal class VideoUiState {
    var candidate by mutableStateOf<VideoCandidate?>(null)
    var floatingWakeTick by mutableIntStateOf(0)
    var active by mutableStateOf(false)
    var paused by mutableStateOf(true)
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
    var canPrevious by mutableStateOf(false)
    var canNext by mutableStateOf(false)
    var pageVideoCount = 1
    var pageVideoIndex = 0
    var navPrevious = false
    var navNext = false
    var pipPending = false
    var pipRequestedAt = 0L
    var resumeAfterPip = false

    fun reset() {
        active = false
        paused = true
        positionMs = 0L
        durationMs = -1L
        bufferedMs = 0L
        rate = 1f
        videoWidth = 0
        videoHeight = 0
        qualities = emptyList()
        audioTracks = emptyList()
        subtitles = emptyList()
        canPrevious = false
        canNext = false
        pageVideoCount = 1
        pageVideoIndex = 0
        navPrevious = false
        navNext = false
        pipPending = false
        resumeAfterPip = false
    }
}

internal class VideoTakeoverBridge(private val activity: MainActivity, private val webView: ModaFoxWebView) {
    @JavascriptInterface
    fun candidates(json: String?) {
        activity.runOnUiThread { activity.onVideoCandidates(webView, json) }
    }

    @JavascriptInterface
    fun state(json: String?) {
        activity.runOnUiThread { activity.onVideoState(webView, json) }
    }

    @JavascriptInterface
    fun detached(frame: String?) {
        activity.runOnUiThread { activity.onVideoDetached(webView) }
    }

    @JavascriptInterface
    fun nav(json: String?) {
        activity.runOnUiThread { activity.onVideoNavState(webView, json) }
    }

    @JavascriptInterface
    fun poke(id: String?) {
        activity.runOnUiThread { activity.onVideoFloatingWake(webView) }
    }
}
