package org.modafox.browser.browser.delegates

import android.view.WindowManager
import androidx.lifecycle.Lifecycle
import org.modafox.browser.browser.MainActivity
import org.modafox.browser.browser.video.VideoCandidate
import org.modafox.browser.browser.video.VideoFit
import org.modafox.browser.browser.video.VideoPipAction
import org.modafox.browser.browser.video.VideoPlayerController
import org.modafox.browser.browser.video.VideoPlayerSettings
import org.modafox.browser.browser.video.VideoTrackOption
import org.modafox.browser.browser.video.VIDEO_TRACK_AUTO
import org.modafox.browser.browser.video.VIDEO_TRACK_OFF
import org.modafox.browser.mediacapture.DetectedMedia
import org.modafox.browser.mediacapture.MediaCaptureStore
import org.modafox.browser.mediacapture.MediaKind
import org.modafox.browser.mediacapture.VideoPreviewActivity
import org.modafox.browser.mediacapture.audioTrackName
import org.modafox.browser.mediacapture.compatibleAudioTracks
import org.modafox.browser.mediacapture.trackLanguageName
import org.modafox.browser.R
import org.modafox.browser.browser.video.canEnterVideoPip
import org.modafox.browser.browser.video.registerVideoPipReceiver
import org.modafox.browser.browser.video.setVideoBrightness
import org.modafox.browser.browser.video.toggleVideoRotation
import org.modafox.browser.browser.video.videoBrightness
import org.modafox.browser.browser.video.videoPipParams
import org.modafox.browser.browser.webview.ModaFoxGecko
import org.modafox.browser.browser.webview.ModaFoxWebView
import org.modafox.browser.browser.webview.loadJsAsset
import org.json.JSONArray
import org.json.JSONObject
import org.modafox.browser.util.runQuietly

private val CANDIDATE_ID = Regex("[a-z0-9-]{1,48}")

@Volatile private var lastVideoTakeoverEnabled: Boolean? = null

internal fun MainActivity.addVideoTakeoverScript(force: Boolean = false) {
    val enabled = VideoPlayerSettings.isEnabled(this)
    if (!force && lastVideoTakeoverEnabled == enabled) return
    lastVideoTakeoverEnabled = enabled
    val code = if (enabled) loadJsAsset("video_takeover.js") else null
    ModaFoxGecko.setScript("videoTakeover", code)
    runOnUiThread {
        if (enabled) {
            tabManager.tabs.forEach { if (it.pendingUrl == null && it.webView.session.isOpen) it.webView.ensureVideoTakeover() }
        } else {
            uiState.video.candidate = null
            tabManager.tabs.forEach { if (it.pendingUrl == null && it.webView.session.isOpen) it.webView.broadcastScript("window.__modafoxVt&&window.__modafoxVt.release()") }
        }
    }
}

internal fun MainActivity.ensureVideoTakeover(webView: ModaFoxWebView) {
    if (VideoPlayerSettings.isEnabled(this)) webView.ensureVideoTakeover()
}

private fun MainActivity.isActiveWebView(webView: ModaFoxWebView): Boolean =
    tabManager.activeTab?.webView === webView

internal fun MainActivity.onVideoCandidates(webView: ModaFoxWebView, json: String?) {
    if (!isActiveWebView(webView)) return
    val list = runCatching { JSONArray(json ?: "[]") }.getOrNull() ?: JSONArray()
    val location = IntArray(2).also { webView.getLocationInWindow(it) }
    val viewRight = location[0] + webView.width
    val viewBottom = location[1] + webView.height
    var best: VideoCandidate? = null
    var bestArea = 0L
    for (i in 0 until list.length()) {
        val item = list.optJSONObject(i) ?: continue
        val id = item.optString("id")
        val rect = item.optJSONArray("r") ?: continue
        if (!CANDIDATE_ID.matches(id) || rect.length() != 4) continue
        val candidate = VideoCandidate(
            tabManager.activeTab?.id,
            id,
            location[0] + rect.optInt(0),
            location[1] + rect.optInt(1),
            location[0] + rect.optInt(2),
            location[1] + rect.optInt(3)
        )
        val visibleWidth = (minOf(candidate.right, viewRight) - maxOf(candidate.left, location[0])).coerceAtLeast(0)
        val visibleHeight = (minOf(candidate.bottom, viewBottom) - maxOf(candidate.top, location[1])).coerceAtLeast(0)
        val area = visibleWidth.toLong() * visibleHeight
        if (area > bestArea) {
            best = candidate
            bestArea = area
        }
    }
    uiState.video.candidate = best
}

internal fun MainActivity.onVideoState(webView: ModaFoxWebView, json: String?) {
    if (!isActiveWebView(webView) || !uiState.isFullscreen) return
    val o = runCatching { JSONObject(json ?: return) }.getOrNull() ?: return
    val video = uiState.video
    val wasActive = video.active
    val wasPaused = video.paused
    video.paused = org.modafox.browser.media.MediaPlaybackController.playingState(webView)?.not() ?: o.optBoolean("p", true)
    video.positionMs = (o.optDouble("t", 0.0) * 1000).toLong()
    val duration = o.optDouble("d", -1.0)
    video.durationMs = if (duration > 0) (duration * 1000).toLong() else -1L
    video.bufferedMs = (o.optDouble("b", 0.0) * 1000).toLong()
    video.rate = o.optDouble("r", 1.0).toFloat()
    video.videoWidth = o.optInt("w")
    video.videoHeight = o.optInt("h")
    video.active = true
    video.pageVideoCount = o.optInt("vc", 1)
    video.pageVideoIndex = o.optInt("vi", 0)
    updateVideoSwitchAvailability(webView)
    video.subtitles = pageSubtitleOptions(o.optJSONArray("tt"))
    updateCaptureTrackOptions()
    if (video.paused) window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    else window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    if (!wasActive) {
        video.candidate = null
        video.fit = VideoPlayerSettings.fit(this)
        if (o.optString("f") != video.fit.key) videoCommand("fit", "'${video.fit.key}'")
        if (video.pipPending) {
            video.pipPending = false
            enterVideoPip()
        }
    } else if (video.inPip && wasPaused != video.paused) {
        runQuietly { setPictureInPictureParams(videoPipParams(uiState.video)) }
    }
}

internal fun MainActivity.onVideoNavState(webView: ModaFoxWebView, json: String?) {
    if (!isActiveWebView(webView) || !uiState.isFullscreen) return
    val o = runCatching { JSONObject(json ?: return) }.getOrNull() ?: return
    uiState.video.navPrevious = o.optBoolean("p", false)
    uiState.video.navNext = o.optBoolean("n", false)
    updateVideoSwitchAvailability(webView)
}

private fun MainActivity.updateVideoSwitchAvailability(webView: ModaFoxWebView) {
    val video = uiState.video
    val vc = video.pageVideoCount
    val vi = video.pageVideoIndex
    video.canPrevious = org.modafox.browser.media.MediaPlaybackController.supportsPrevious(webView) ||
        (vc > 1 && vi > 0) ||
        video.navPrevious
    video.canNext = org.modafox.browser.media.MediaPlaybackController.supportsNext(webView) ||
        (vc > 1 && vi in 0 until vc - 1) ||
        video.navNext
}

internal fun MainActivity.onVideoPlaybackChanged() {
    val video = uiState.video
    val webView = tabManager.activeTab?.webView ?: return
    if (video.active && uiState.isFullscreen) updateVideoSwitchAvailability(webView)
    val playing = org.modafox.browser.media.MediaPlaybackController.playingState(webView) ?: return
    if (!video.active) {
        if (playing && video.candidate == null && VideoPlayerSettings.isEnabled(this)) {
            webView.ensureVideoTakeover()
        }
        return
    }
    if (video.paused != playing) return
    video.paused = !playing
    if (video.inPip) runQuietly { setPictureInPictureParams(videoPipParams(uiState.video)) }
}

internal fun MainActivity.onVideoDetached(webView: ModaFoxWebView) {
    if (!isActiveWebView(webView)) return
    uiState.video.active = false
    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
}

internal fun MainActivity.onVideoFloatingWake(webView: ModaFoxWebView) {
    if (!isActiveWebView(webView) || uiState.isFullscreen) return
    uiState.video.floatingWakeTick++
}

internal fun MainActivity.onPageFullscreenHidden() {
    val video = uiState.video
    val pipActive = video.inPip || android.os.SystemClock.elapsedRealtime() - video.pipRequestedAt < 3000
    if (fullscreenView != null && pipActive) {
        tabManager.activeTab?.webView?.broadcastScript("window.__modafoxVt&&window.__modafoxVt.pin()")
        if (video.resumeAfterPip) {
            video.resumeAfterPip = false
            window.decorView.postDelayed({ if (fullscreenView != null) setVideoPaused(false) }, 400)
        }
        return
    }
    exitFullscreen()
}

internal fun MainActivity.refreshVideoCandidates(webView: ModaFoxWebView) {
    uiState.video.candidate = null
    if (VideoPlayerSettings.isEnabled(this)) {
        webView.ensureVideoTakeover()
    } else {
        webView.broadcastScript("window.__modafoxVt&&window.__modafoxVt.refresh()")
    }
}

internal fun MainActivity.onVideoTakeoverEnded() {
    tabManager.activeTab?.webView?.broadcastScript("window.__modafoxVt&&window.__modafoxVt.release()")
    uiState.video.reset()
    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    window.attributes = window.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
}

internal fun MainActivity.videoCommand(name: String, arg: String = "0") {
    tabManager.activeTab?.webView?.broadcastScript("window.__modafoxVt&&window.__modafoxVt.cmd('$name',$arg)")
}

internal fun MainActivity.setVideoPaused(paused: Boolean) {
    uiState.video.paused = paused
    if (uiState.video.inPip) runQuietly { setPictureInPictureParams(videoPipParams(uiState.video)) }
    videoCommand(if (paused) "pause" else "play")
}

internal fun MainActivity.pauseVideoTakeover(view: ModaFoxWebView): Boolean {
    if (!uiState.video.active || tabManager.activeTab?.webView !== view) return false
    setVideoPaused(true)
    return true
}

internal fun MainActivity.seekVideo(positionMs: Long) {
    val target = positionMs.coerceAtLeast(0L)
    uiState.video.positionMs = target
    videoCommand("seek", (target / 1000.0).toString())
}

internal fun MainActivity.skipVideo(seconds: Int) {
    val video = uiState.video
    val target = video.positionMs + seconds * 1000L
    video.positionMs = if (video.durationMs > 0) target.coerceIn(0L, video.durationMs) else target.coerceAtLeast(0L)
    videoCommand("skip", seconds.toString())
}

internal fun MainActivity.setVideoRate(rate: Float) {
    uiState.video.rate = rate
    videoCommand("rate", rate.toString())
}

internal fun MainActivity.setVideoFit(fit: VideoFit) {
    uiState.video.fit = fit
    VideoPlayerSettings.saveFit(this, fit)
    videoCommand("fit", "'${fit.key}'")
}

internal fun MainActivity.enterVideoTakeover(pip: Boolean) {
    val candidate = uiState.video.candidate ?: return
    val webView = tabManager.activeTab?.webView ?: return
    uiState.video.pipPending = pip
    ModaFoxGecko.allowScriptedFullscreen {
        webView.broadcastScript("window.__modafoxVt&&window.__modafoxVt.enter('${candidate.id}')")
    }
    window.decorView.postDelayed({ if (!uiState.video.active) uiState.video.pipPending = false }, 3000)
}

internal fun MainActivity.enterVideoPip() {
    if (!canEnterVideoPip()) return
    uiState.video.pipRequestedAt = android.os.SystemClock.elapsedRealtime()
    uiState.video.resumeAfterPip = uiState.video.active && !uiState.video.paused
    runQuietly { enterPictureInPictureMode(videoPipParams(uiState.video)) }
}

internal fun MainActivity.onVideoPipModeChanged(inPip: Boolean) {
    uiState.video.inPip = inPip
    org.modafox.browser.media.MediaPlaybackController.inPictureInPicture = inPip
    if (inPip) {
        if (videoPipReceiver == null) {
            videoPipReceiver = registerVideoPipReceiver { action ->
                when (action) {
                    VideoPipAction.PLAY -> setVideoPaused(false)
                    VideoPipAction.PAUSE -> setVideoPaused(true)
                    VideoPipAction.REWIND -> skipVideo(-VideoPlayerSettings.DEFAULT_SKIP_SECONDS)
                    VideoPipAction.FORWARD -> skipVideo(VideoPlayerSettings.DEFAULT_SKIP_SECONDS)
                }
                runQuietly { setPictureInPictureParams(videoPipParams(uiState.video)) }
            }
        }
        return
    }
    releaseVideoPipReceiver()
    scheduleVideoPipDismissCheck()
}

internal fun MainActivity.scheduleVideoPipDismissCheck() {
    window.decorView.postDelayed({
        if (fullscreenView != null && !isInPictureInPictureMode && !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            setVideoPaused(true)
            exitFullscreen()
        }
    }, 500)
}

internal fun MainActivity.releaseVideoPipReceiver() {
    videoPipReceiver?.let { runQuietly { unregisterReceiver(it) } }
    videoPipReceiver = null
}

internal fun MainActivity.onVideoUserLeaveHint() {
    val video = uiState.video
    if (uiState.isFullscreen && video.active && !video.paused) enterVideoPip()
}

internal fun MainActivity.playVideoInBackground() {
    moveTaskToBack(true)
}

internal fun MainActivity.videoPlayerController(): VideoPlayerController = object : VideoPlayerController {
    override val title: String get() = tabManager.activeTab?.webView?.title.orEmpty()
    override val canPip: Boolean = canEnterVideoPip()
    override val canBackground: Boolean = org.modafox.browser.media.MediaPlaybackSettings.isBackgroundPlaybackEnabled(this@videoPlayerController)
    override val mediaTabId: String? get() = tabManager.activeTab?.id
    override val canDownloadMedia: Boolean get() = uiState.isMediaCaptureEnabled
    override val isYouTubePage: Boolean get() = isYouTubeUrl(tabManager.activeTab?.webView?.url.orEmpty())
    override fun exit() = exitFullscreen()
    override fun setPaused(paused: Boolean) = setVideoPaused(paused)
    override fun seek(positionMs: Long) = seekVideo(positionMs)
    override fun skip(seconds: Int) = skipVideo(seconds)
    override fun setRate(rate: Float) = setVideoRate(rate)
    override fun setFit(fit: VideoFit) = setVideoFit(fit)
    override fun enterPip() = enterVideoPip()
    override fun playInBackground() = playVideoInBackground()
    override fun toggleRotation() = toggleVideoRotation()
    override fun brightness(): Float = videoBrightness()
    override fun setBrightness(value: Float) = setVideoBrightness(value)
    override fun selectQuality(id: String) {
        if (id.startsWith(CAPTURE_PREFIX)) handOffToNativePlayer(id.removePrefix(CAPTURE_PREFIX), null, autoQuality = false)
    }
    override fun selectAudio(id: String) {
        if (!id.startsWith(CAPTURE_PREFIX)) return
        val video = captureVideoGroup().firstOrNull() ?: return
        handOffToNativePlayer(video.id, id.removePrefix(CAPTURE_PREFIX), autoQuality = true)
    }
    override fun selectSubtitle(id: String) {
        val index = if (id == VIDEO_TRACK_OFF) -1 else id.removePrefix(SUBTITLE_PREFIX).toIntOrNull() ?: return
        uiState.video.subtitles = uiState.video.subtitles.map { it.copy(selected = it.id == id) }
        videoCommand("sub", index.toString())
    }
    override fun downloadMedia() = downloadPlayingVideo()
    override fun playPrevious() {
        val webView = tabManager.activeTab?.webView ?: return
        if (org.modafox.browser.media.MediaPlaybackController.supportsPrevious(webView)) {
            org.modafox.browser.media.MediaPlaybackController.previousFor(webView)
        } else {
            videoCommand("switch", "-1")
        }
    }
    override fun playNext() {
        val webView = tabManager.activeTab?.webView ?: return
        if (org.modafox.browser.media.MediaPlaybackController.supportsNext(webView)) {
            org.modafox.browser.media.MediaPlaybackController.nextFor(webView)
        } else {
            videoCommand("switch", "1")
        }
    }
}

private const val CAPTURE_PREFIX = "cap:"
private const val SUBTITLE_PREFIX = "sub:"

private fun MainActivity.pageSubtitleOptions(list: JSONArray?): List<VideoTrackOption> {
    if (list == null || list.length() == 0) return emptyList()
    val items = (0 until list.length()).mapNotNull { list.optJSONObject(it) }
    val off = VideoTrackOption(VIDEO_TRACK_OFF, getString(R.string.video_player_off), items.none { it.optBoolean("on") })
    return listOf(off) + items.mapIndexed { n, item ->
        VideoTrackOption(
            SUBTITLE_PREFIX + item.optInt("i"),
            trackLanguageName(item.optString("l"), item.optString("g")) ?: getString(R.string.video_player_track, n + 1),
            item.optBoolean("on")
        )
    }
}

private fun MainActivity.captureVideoGroup(): List<DetectedMedia> {
    val tabId = tabManager.activeTab?.id ?: return emptyList()
    val pageSeconds = uiState.video.durationMs / 1000.0
    val videos = MediaCaptureStore.observe(tabId).value.filter { media ->
        val seconds = media.durationSeconds
        media.kind == MediaKind.VIDEO && (seconds == null || seconds <= 0.0 || pageSeconds <= 0.0 || kotlin.math.abs(seconds - pageSeconds) < 3.0)
    }
    return videos.groupBy { it.groupUrl.orEmpty() }.values.maxByOrNull { it.size }.orEmpty()
        .sortedWith(compareByDescending<DetectedMedia> { it.height ?: 0 }.thenByDescending { it.bandwidthBitsPerSec ?: 0L })
}

private fun MainActivity.captureQualityLabel(media: DetectedMedia): String =
    media.height?.takeIf { it > 0 }?.let { getString(R.string.video_player_quality_value, it) }
        ?: media.bandwidthBitsPerSec?.takeIf { it > 0 }?.let { getString(R.string.video_player_bitrate, (it / 1000).toInt()) }
        ?: media.label?.takeIf { it.isNotBlank() }
        ?: media.format

private fun MainActivity.updateCaptureTrackOptions() {
    val video = uiState.video
    val tabId = tabManager.activeTab?.id ?: return
    val group = captureVideoGroup()
    val auto = getString(R.string.video_player_auto)
    video.qualities = if (group.size < 2) emptyList() else {
        listOf(VideoTrackOption(VIDEO_TRACK_AUTO, auto, true)) +
            group.map { VideoTrackOption(CAPTURE_PREFIX + it.id, captureQualityLabel(it), false) }
    }
    val audios = group.firstOrNull()?.let { compatibleAudioTracks(it, MediaCaptureStore.observe(tabId).value) }.orEmpty()
    video.audioTracks = if (audios.size < 2) emptyList() else {
        listOf(VideoTrackOption(VIDEO_TRACK_AUTO, auto, true)) +
            audios.mapIndexed { n, audio -> VideoTrackOption(CAPTURE_PREFIX + audio.id, audioTrackName(audio) ?: getString(R.string.video_player_track, n + 1), false) }
    }
}

private fun MainActivity.handOffToNativePlayer(videoId: String, audioId: String?, autoQuality: Boolean) {
    val tabId = tabManager.activeTab?.id ?: return
    val position = uiState.video.positionMs
    setVideoPaused(true)
    exitFullscreen()
    VideoPreviewActivity.start(this, tabId, videoId, audioId, position, autoQuality)
}
