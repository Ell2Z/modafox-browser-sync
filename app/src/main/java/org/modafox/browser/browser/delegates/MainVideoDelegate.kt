package org.modafox.browser.browser.delegates

import android.net.Uri
import android.provider.OpenableColumns
import android.view.WindowManager
import android.widget.Toast
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.modafox.browser.R
import org.modafox.browser.browser.MainActivity
import org.modafox.browser.browser.video.LiveSubtitleCue
import org.modafox.browser.browser.video.LoadedSubtitleTrack
import org.modafox.browser.browser.video.SubtitleCueEngine
import org.modafox.browser.browser.video.SubtitleTextSize
import org.modafox.browser.browser.video.SubtitleVisualStyle
import org.modafox.browser.browser.video.VIDEO_TRACK_AUTO
import org.modafox.browser.browser.video.VIDEO_TRACK_OFF
import org.modafox.browser.browser.video.VideoCandidate
import org.modafox.browser.browser.video.VideoFit
import org.modafox.browser.browser.video.VideoPipAction
import org.modafox.browser.browser.video.VideoPlaylistItem
import org.modafox.browser.browser.video.VideoPlayerController
import org.modafox.browser.browser.video.VideoPlayerSettings
import org.modafox.browser.browser.video.VideoTrackOption
import org.modafox.browser.browser.video.canEnterVideoPip
import org.modafox.browser.browser.video.registerVideoPipReceiver
import org.modafox.browser.browser.video.setVideoBrightness
import org.modafox.browser.browser.video.syncVideoPipParams
import org.modafox.browser.browser.video.toggleVideoRotation
import org.modafox.browser.browser.video.videoBrightness
import org.modafox.browser.browser.video.videoPipParams
import org.modafox.browser.browser.webview.ModaFoxGecko
import org.modafox.browser.browser.webview.ModaFoxWebView
import org.modafox.browser.mediacapture.DetectedMedia
import org.modafox.browser.mediacapture.MediaCaptureStore
import org.modafox.browser.mediacapture.MediaKind
import org.modafox.browser.mediacapture.VideoPreviewActivity
import org.modafox.browser.mediacapture.audioTrackName
import org.modafox.browser.mediacapture.compatibleAudioTracks
import org.modafox.browser.mediacapture.compatibleCaptureSubtitles
import org.modafox.browser.mediacapture.download.HlsSubtitleResolver
import org.modafox.browser.mediacapture.trackLanguageName
import org.modafox.browser.mediacapture.trackRoleSuffix
import org.modafox.browser.util.runQuietly
import java.io.ByteArrayOutputStream
import java.util.UUID

private val CANDIDATE_ID = Regex("[a-z0-9-]{1,48}")
private const val MAX_LOCAL_SUBTITLE_BYTES = 10L * 1024L * 1024L
private const val CAPTURE_PREFIX = "cap:"
private const val CAPTURE_SUBTITLE_PREFIX = "capsub:"
private const val LOADED_SUBTITLE_PREFIX = "locsub:"

@Volatile private var lastVideoTakeoverEnabled: Boolean? = null

internal fun MainActivity.addVideoTakeoverScript(force: Boolean = false) {
    val enabled = VideoPlayerSettings.isEnabled(this)
    if (!force && lastVideoTakeoverEnabled == enabled) return
    lastVideoTakeoverEnabled = enabled
    ModaFoxGecko.setVideoTakeoverEnabled(enabled)
    runOnUiThread {
        if (!enabled) uiState.video.candidate = null
        tabManager.tabs.forEach {
            if (it.pendingUrl == null && it.webView.session.isOpen) {
                it.webView.setVideoTakeoverEnabled(enabled)
            }
        }
    }
}

internal fun MainActivity.ensureVideoTakeover(webView: ModaFoxWebView) {
    if (VideoPlayerSettings.isEnabled(this)) webView.setVideoTakeoverEnabled(true)
}

private fun MainActivity.isActiveWebView(webView: ModaFoxWebView): Boolean =
    tabManager.activeTab?.webView === webView

internal fun MainActivity.onVideoTakeoverMessage(webView: ModaFoxWebView, msg: JSONObject) {
    when (msg.optString("e")) {
        "candidates" -> onVideoCandidates(webView, msg.optString("list"))
        "state" -> onVideoState(webView, msg.optString("s"))
        "cues" -> onVideoCues(webView, msg.optString("c"))
        "detached" -> onVideoDetached(webView)
        "nav" -> onVideoNavState(webView, msg)
        "poke" -> onVideoFloatingWake(webView)
        "spaNav" -> onVideoSpaNav(webView, msg.optString("u"))
    }
}

private fun MainActivity.onVideoSpaNav(webView: ModaFoxWebView, newUrl: String) {
    val tab = tabManager.tabs.firstOrNull { it.webView === webView } ?: return
    val prev = MediaCaptureStore.pageUrlFor(tab.id)
    if (newUrl.isNotBlank() && prev != null && prev != newUrl) {
        MediaCaptureStore.clearForTab(tab.id)
        MediaCaptureStore.updatePageUrl(tab.id, newUrl)
        if (isActiveWebView(webView) && uiState.isFullscreen) {
            uiState.video.captureSubtitles = emptyList()
            updateCaptureTrackOptions()
            syncMergedTracks()
        }
    }
}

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
    if (best != null) maybeAutoReenterFullscreen(webView, best.id)
}

private fun MainActivity.armAutoFullscreenForNav() {
    val tabId = tabManager.activeTab?.id ?: return
    uiState.video.autoFullscreenTabId = tabId
    uiState.video.autoFullscreenUntil = android.os.SystemClock.elapsedRealtime() + 12_000L
}

private fun MainActivity.clearAutoFullscreenForNav() {
    uiState.video.autoFullscreenUntil = 0L
    uiState.video.autoFullscreenTabId = null
}

private fun MainActivity.isAutoFullscreenArmedFor(webView: ModaFoxWebView): Boolean {
    val tab = tabManager.activeTab ?: return false
    if (tab.webView !== webView || uiState.isFullscreen || !VideoPlayerSettings.isEnabled(this)) return false
    return uiState.video.autoFullscreenTabId == tab.id &&
        android.os.SystemClock.elapsedRealtime() < uiState.video.autoFullscreenUntil
}

private fun MainActivity.maybeAutoReenterFullscreen(webView: ModaFoxWebView, candidateId: String? = null) {
    if (!isAutoFullscreenArmedFor(webView)) return
    ModaFoxGecko.allowScriptedFullscreen {
        webView.sendVideoTakeover("autoEnter", id = candidateId)
    }
}

private fun MainActivity.onVideoCues(webView: ModaFoxWebView, json: String?) {
    if (!isActiveWebView(webView) || !uiState.isFullscreen) return
    val video = uiState.video
    if (video.activeLoadedSubtitleId != null) return
    val arr = runCatching { JSONArray(json ?: "[]") }.getOrNull() ?: JSONArray()
    val cues = ArrayList<LiveSubtitleCue>(arr.length())
    for (i in 0 until arr.length()) {
        val obj = arr.optJSONObject(i) ?: continue
        val raw = obj.optString("t")
        val text = SubtitleCueEngine.sanitizeLiveCueText(raw)
        if (text.isNotEmpty()) {
            val isTop = obj.optBoolean("top", false) || SubtitleCueEngine.hasAssTopAlignment(raw)
            cues += LiveSubtitleCue(text = text, top = isTop)
        }
    }
    video.activeCues = cues
}

internal fun MainActivity.onVideoState(webView: ModaFoxWebView, json: String?) {
    if (!isActiveWebView(webView) || !uiState.isFullscreen) return
    val o = runCatching { JSONObject(json ?: return) }.getOrNull() ?: return
    val video = uiState.video
    val wasActive = video.active
    val wasPaused = video.paused
    // Trust the active <video> element's own paused/ended state instead of overriding with tab-wide MediaSession
    // (which is wrong for muted/no-audio videos or pages with background <audio>).
    video.paused = o.optBoolean("p", true)
    video.buffering = !video.paused && !o.optBoolean("ed", false) && o.optBoolean("buf", false)
    video.ended = o.optBoolean("ed", false)
    video.muted = o.optBoolean("m", false)
    video.positionMs = (o.optDouble("t", 0.0) * 1000).toLong().coerceAtLeast(0L)
    val duration = o.optDouble("d", -1.0)
    video.durationMs = if (duration > 0) (duration * 1000).toLong() else -1L
    video.bufferedMs = (o.optDouble("b", 0.0) * 1000).toLong().coerceAtLeast(0L)
    video.rate = o.optDouble("r", 1.0).toFloat()
    video.videoWidth = o.optInt("w")
    video.videoHeight = o.optInt("h")
    video.activeVideoSrc = o.optString("src", "")
    video.active = true
    video.pageVideoCount = o.optInt("vc", 1)
    video.pageVideoIndex = o.optInt("vi", 0)
    updateVideoSwitchAvailability(webView)

    video.pageSubtitles = pageSubtitleOptions(o.optJSONArray("tt"))
    video.pageAudioTracks = pageAudioOptions(o.optJSONArray("at"))
    video.pageQualities = pageQualityOptions(
        list = o.optJSONArray("qt"),
        isAuto = o.optBoolean("qAuto", true),
        curHeight = o.optInt("qCurH", video.videoHeight)
    )
    updateCaptureTrackOptions()
    syncMergedTracks()

    video.activeLoadedSubtitleId?.let { loadedId ->
        val track = video.loadedSubtitles.firstOrNull { it.id == loadedId }
        if (track != null) {
            video.activeCues = SubtitleCueEngine.activeCuesAt(track.cues, video.positionMs)
        }
    }

    if (video.paused) window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    else window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

    if (!wasActive) {
        clearAutoFullscreenForNav()
        video.candidate = null
        video.fit = VideoPlayerSettings.fit(this)
        video.subtitleSize = VideoPlayerSettings.subtitleSize(this)
        video.subtitleStyle = VideoPlayerSettings.subtitleStyle(this)
        if (o.optString("f") != video.fit.key) videoCommand("fit", video.fit.key)
        syncVideoPipParams(video, autoEnter = !video.paused)
        if (video.pipPending) {
            video.pipPending = false
            enterVideoPip()
        }
    } else if (wasPaused != video.paused || video.inPip) {
        syncVideoPipParams(video, autoEnter = uiState.isFullscreen && !video.paused)
    }
}

private fun MainActivity.onVideoNavState(webView: ModaFoxWebView, msg: JSONObject) {
    if (!isActiveWebView(webView) || !uiState.isFullscreen) return
    val data = msg.optString("d").takeIf { it.isNotEmpty() }?.let { runCatching { JSONObject(it) }.getOrNull() } ?: msg
    val video = uiState.video
    video.navPrevious = data.optBoolean("p", false)
    video.navNext = data.optBoolean("n", false)
    video.previousLabel = data.optString("pl").trim().takeIf { it.isNotEmpty() }
    video.nextLabel = data.optString("nl").trim().takeIf { it.isNotEmpty() }
    val arr = data.optJSONArray("items")
    val parsed = if (arr != null && arr.length() >= 2) {
        (0 until arr.length()).mapNotNull { idx ->
            val obj = arr.optJSONObject(idx) ?: return@mapNotNull null
            val label = obj.optString("l").trim().ifEmpty { (idx + 1).toString() }
            VideoPlaylistItem(
                id = obj.optInt("i", idx).toString(),
                label = label,
                current = obj.optBoolean("cur", false)
            )
        }
    } else {
        emptyList()
    }
    video.playlistItems = parsed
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
    if (!video.active && playing && video.candidate == null && VideoPlayerSettings.isEnabled(this)) {
        webView.setVideoTakeoverEnabled(true)
    }
}

internal fun MainActivity.onVideoDetached(webView: ModaFoxWebView) {
    if (!isActiveWebView(webView)) return
    uiState.video.active = false
    uiState.video.buffering = false
    uiState.video.activeCues = emptyList()
    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    syncVideoPipParams(uiState.video, autoEnter = false)
}

internal fun MainActivity.onVideoFloatingWake(webView: ModaFoxWebView) {
    if (!isActiveWebView(webView) || uiState.isFullscreen) return
    uiState.video.floatingWakeTick++
}

internal fun MainActivity.onPageFullscreenHidden() {
    val video = uiState.video
    val pipActive = video.inPip || android.os.SystemClock.elapsedRealtime() - video.pipRequestedAt < 3500
    if (fullscreenView != null && pipActive) {
        tabManager.activeTab?.webView?.sendVideoTakeover("pin")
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
        webView.setVideoTakeoverEnabled(true)
        if (isAutoFullscreenArmedFor(webView)) {
            window.decorView.postDelayed({ maybeAutoReenterFullscreen(webView) }, 400)
            window.decorView.postDelayed({ maybeAutoReenterFullscreen(webView) }, 1400)
        }
    } else {
        webView.sendVideoTakeover("refresh")
    }
}

internal fun MainActivity.onVideoTakeoverEnded() {
    tabManager.activeTab?.webView?.sendVideoTakeover("release")
    uiState.video.reset()
    syncVideoPipParams(uiState.video, autoEnter = false)
    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    window.attributes = window.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
}

internal fun MainActivity.videoCommand(name: String, arg: Any? = null) {
    tabManager.activeTab?.webView?.sendVideoTakeover(name, arg)
}

internal fun MainActivity.setVideoPaused(paused: Boolean) {
    uiState.video.paused = paused
    syncVideoPipParams(uiState.video, autoEnter = uiState.isFullscreen && !paused)
    videoCommand(if (paused) "pause" else "play")
}

internal fun MainActivity.setVideoMuted(muted: Boolean) {
    uiState.video.muted = muted
    videoCommand("mute", muted)
}

internal fun MainActivity.pauseVideoTakeover(view: ModaFoxWebView): Boolean {
    if (!uiState.video.active || tabManager.activeTab?.webView !== view) return false
    setVideoPaused(true)
    return true
}

internal fun MainActivity.seekVideo(positionMs: Long) {
    val target = positionMs.coerceAtLeast(0L)
    uiState.video.positionMs = target
    uiState.video.activeLoadedSubtitleId?.let { loadedId ->
        uiState.video.loadedSubtitles.firstOrNull { it.id == loadedId }?.let { track ->
            uiState.video.activeCues = SubtitleCueEngine.activeCuesAt(track.cues, target)
        }
    }
    videoCommand("seek", target / 1000.0)
}

internal fun MainActivity.skipVideo(seconds: Int) {
    val video = uiState.video
    val target = video.positionMs + seconds * 1000L
    val clamped = if (video.durationMs > 0) target.coerceIn(0L, video.durationMs) else target.coerceAtLeast(0L)
    video.positionMs = clamped
    video.activeLoadedSubtitleId?.let { loadedId ->
        video.loadedSubtitles.firstOrNull { it.id == loadedId }?.let { track ->
            video.activeCues = SubtitleCueEngine.activeCuesAt(track.cues, clamped)
        }
    }
    videoCommand("skip", seconds)
}

internal fun MainActivity.setVideoRate(rate: Float) {
    uiState.video.rate = rate
    videoCommand("rate", rate.toDouble())
}

internal fun MainActivity.setVideoFit(fit: VideoFit) {
    uiState.video.fit = fit
    VideoPlayerSettings.saveFit(this, fit)
    videoCommand("fit", fit.key)
}

internal fun MainActivity.enterVideoTakeover(pip: Boolean) {
    val candidate = uiState.video.candidate ?: return
    val webView = tabManager.activeTab?.webView ?: return
    uiState.video.pipPending = pip
    ModaFoxGecko.allowScriptedFullscreen {
        webView.sendVideoTakeover("enter", id = candidate.id)
    }
    window.decorView.postDelayed({ if (!uiState.video.active) uiState.video.pipPending = false }, 3000)
}

internal fun MainActivity.enterVideoPip() {
    if (!canEnterVideoPip()) return
    uiState.video.pipRequestedAt = android.os.SystemClock.elapsedRealtime()
    uiState.video.resumeAfterPip = uiState.video.active && !uiState.video.paused
    tabManager.activeTab?.webView?.sendVideoTakeover("pipPrepare")
    runQuietly { enterPictureInPictureMode(videoPipParams(uiState.video, autoEnter = false)) }
}

internal fun MainActivity.onVideoPipModeChanged(inPip: Boolean) {
    uiState.video.inPip = inPip
    org.modafox.browser.media.MediaPlaybackController.inPictureInPicture = inPip
    if (inPip) {
        tabManager.activeTab?.webView?.sendVideoTakeover("pipPrepare")
        if (videoPipReceiver == null) {
            videoPipReceiver = registerVideoPipReceiver { action ->
                when (action) {
                    VideoPipAction.PLAY -> setVideoPaused(false)
                    VideoPipAction.PAUSE -> setVideoPaused(true)
                    VideoPipAction.REWIND -> skipVideo(-VideoPlayerSettings.DEFAULT_SKIP_SECONDS)
                    VideoPipAction.FORWARD -> skipVideo(VideoPlayerSettings.DEFAULT_SKIP_SECONDS)
                }
                syncVideoPipParams(uiState.video, autoEnter = uiState.isFullscreen && !uiState.video.paused)
            }
        }
        return
    }
    releaseVideoPipReceiver()
    if (fullscreenView != null && !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
        setVideoPaused(true)
    }
    scheduleVideoPipDismissCheck()
}

internal fun MainActivity.scheduleVideoPipDismissCheck() {
    window.decorView.postDelayed({
        if (fullscreenView != null && !isInPictureInPictureMode && !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            setVideoPaused(true)
            exitFullscreen()
        }
    }, 350)
}

internal fun MainActivity.releaseVideoPipReceiver() {
    videoPipReceiver?.let { runQuietly { unregisterReceiver(it) } }
    videoPipReceiver = null
}

internal fun MainActivity.onVideoUserLeaveHint() {
    val video = uiState.video
    if (uiState.isFullscreen && video.active && !video.paused) {
        tabManager.activeTab?.webView?.sendVideoTakeover("pipPrepare")
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S) {
            enterVideoPip()
        }
    }
}

internal fun MainActivity.playVideoInBackground() {
    moveTaskToBack(true)
}

internal fun MainActivity.importInBrowserLocalSubtitle(uri: Uri) {
    lifecycleScope.launch {
        val loaded = withContext(Dispatchers.IO) {
            val displayName = runCatching {
                contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }.getOrNull() ?: uri.lastPathSegment ?: "subtitle.srt"
            val bytes = runCatching {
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
            val text = SubtitleCueEngine.decodeSubtitleText(bytes)
            val format = SubtitleCueEngine.detectSubtitleFormat(displayName, text) ?: return@withContext null
            val cues = SubtitleCueEngine.parseCues(text, format)
            if (cues.isEmpty()) return@withContext null
            val label = displayName.substringBeforeLast('.').ifBlank { displayName }
            LoadedSubtitleTrack(id = LOADED_SUBTITLE_PREFIX + UUID.randomUUID(), label = label, cues = cues)
        }
        if (loaded == null) {
            Toast.makeText(this@importInBrowserLocalSubtitle, R.string.video_player_subtitle_load_error, Toast.LENGTH_SHORT).show()
            return@launch
        }
        val video = uiState.video
        video.loadedSubtitles = video.loadedSubtitles + loaded
        activateLoadedSubtitleInBrowser(loaded)
    }
}

private fun MainActivity.activateLoadedSubtitleInBrowser(track: LoadedSubtitleTrack) {
    val video = uiState.video
    video.activeLoadedSubtitleId = track.id
    video.pageSubtitles = video.pageSubtitles.map { it.copy(selected = false) }
    videoCommand("sub", "ext")
    video.activeCues = SubtitleCueEngine.activeCuesAt(track.cues, video.positionMs)
    syncMergedTracks()
}

private fun MainActivity.loadCapturedSubtitleInBrowser(subtitleId: String) {
    val tabId = tabManager.activeTab?.id ?: return
    val sub = MediaCaptureStore.observe(tabId).value.firstOrNull { it.id == subtitleId && it.kind == MediaKind.SUBTITLE } ?: return
    val loadedKey = LOADED_SUBTITLE_PREFIX + sub.id
    uiState.video.loadedSubtitles.firstOrNull { it.id == loadedKey }?.let { cached ->
        activateLoadedSubtitleInBrowser(cached)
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
        if (loaded == null || isFinishing || isDestroyed || !uiState.isFullscreen) {
            if (!isFinishing && !isDestroyed) {
                Toast.makeText(this@loadCapturedSubtitleInBrowser, R.string.video_player_subtitle_load_error, Toast.LENGTH_SHORT).show()
            }
            return@launch
        }
        val video = uiState.video
        video.loadedSubtitles = video.loadedSubtitles.filterNot { it.id == loadedKey } + loaded
        activateLoadedSubtitleInBrowser(loaded)
    }
}

internal fun MainActivity.videoPlayerController(): VideoPlayerController = object : VideoPlayerController {
    override val title: String get() = tabManager.activeTab?.webView?.title.orEmpty()
    override val canPip: Boolean = canEnterVideoPip()
    override val canBackground: Boolean = org.modafox.browser.media.MediaPlaybackSettings.isBackgroundPlaybackEnabled(this@videoPlayerController)
    override val mediaTabId: String? get() = tabManager.activeTab?.id
    override val canDownloadMedia: Boolean get() = uiState.isMediaCaptureEnabled
    override val isYouTubePage: Boolean get() = isYouTubeUrl(tabManager.activeTab?.webView?.url.orEmpty())
    override val canLoadSubtitle: Boolean = true
    override val canStyleSubtitles: Boolean = true
    override fun exit() {
        clearAutoFullscreenForNav()
        exitFullscreen()
    }
    override fun setPaused(paused: Boolean) = setVideoPaused(paused)
    override fun setMuted(muted: Boolean) = setVideoMuted(muted)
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
        if (id.startsWith(CAPTURE_PREFIX)) {
            handOffToNativePlayer(id.removePrefix(CAPTURE_PREFIX), null, autoQuality = false)
            return
        }
        if (uiState.video.pageQualities.isNotEmpty()) {
            uiState.video.pageQualities = uiState.video.pageQualities.map { it.copy(selected = it.id == id) }
            syncMergedTracks()
            videoCommand("quality", id)
        }
    }
    override fun selectAudio(id: String) {
        if (id.startsWith(CAPTURE_PREFIX)) {
            val videoItem = captureVideoGroup().firstOrNull() ?: return
            handOffToNativePlayer(videoItem.id, id.removePrefix(CAPTURE_PREFIX), autoQuality = true)
            return
        }
        if (uiState.video.pageAudioTracks.isNotEmpty()) {
            uiState.video.pageAudioTracks = uiState.video.pageAudioTracks.map { it.copy(selected = it.id == id) }
            syncMergedTracks()
            videoCommand("audio", id)
        }
    }
    override fun selectSubtitle(id: String) {
        val video = uiState.video
        if (id == VIDEO_TRACK_OFF) {
            video.activeLoadedSubtitleId = null
            video.activeCues = emptyList()
            video.pageSubtitles = video.pageSubtitles.map { it.copy(selected = it.id == VIDEO_TRACK_OFF) }
            syncMergedTracks()
            videoCommand("sub", "off")
            return
        }
        if (id.startsWith(LOADED_SUBTITLE_PREFIX)) {
            val track = video.loadedSubtitles.firstOrNull { it.id == id } ?: return
            activateLoadedSubtitleInBrowser(track)
            return
        }
        if (id.startsWith(CAPTURE_SUBTITLE_PREFIX)) {
            loadCapturedSubtitleInBrowser(id.removePrefix(CAPTURE_SUBTITLE_PREFIX))
            return
        }
        video.activeLoadedSubtitleId = null
        video.activeCues = emptyList()
        video.pageSubtitles = video.pageSubtitles.map { it.copy(selected = it.id == id) }
        syncMergedTracks()
        videoCommand("sub", id)
    }
    override fun loadLocalSubtitle() {
        runQuietly { videoSubtitlePickerLauncher.launch(arrayOf("*/*")) }
    }
    override fun setSubtitleSize(size: SubtitleTextSize) {
        uiState.video.subtitleSize = size
        VideoPlayerSettings.saveSubtitleSize(this@videoPlayerController, size)
    }
    override fun setSubtitleStyle(style: SubtitleVisualStyle) {
        uiState.video.subtitleStyle = style
        VideoPlayerSettings.saveSubtitleStyle(this@videoPlayerController, style)
    }
    override fun downloadMedia() = downloadPlayingVideo()
    override fun playPrevious() {
        val webView = tabManager.activeTab?.webView ?: return
        armAutoFullscreenForNav()
        if (org.modafox.browser.media.MediaPlaybackController.supportsPrevious(webView)) {
            org.modafox.browser.media.MediaPlaybackController.previousFor(webView)
        } else {
            videoCommand("switch", -1)
        }
    }
    override fun playNext() {
        val webView = tabManager.activeTab?.webView ?: return
        armAutoFullscreenForNav()
        if (org.modafox.browser.media.MediaPlaybackController.supportsNext(webView)) {
            org.modafox.browser.media.MediaPlaybackController.nextFor(webView)
        } else {
            videoCommand("switch", 1)
        }
    }
    override fun selectPlaylistItem(id: String) {
        val idx = id.toIntOrNull() ?: return
        armAutoFullscreenForNav()
        videoCommand("navItem", idx)
    }
}

private fun MainActivity.pageSubtitleOptions(list: JSONArray?): List<VideoTrackOption> {
    if (list == null || list.length() == 0) return emptyList()
    val items = (0 until list.length()).mapNotNull { list.optJSONObject(it) }
    val rawEntries = items.mapIndexed { n, item ->
        val id = item.optString("id").takeIf { it.isNotEmpty() } ?: "nt:$n"
        val base = trackLanguageName(item.optString("l"), item.optString("g"))
            ?: getString(R.string.video_player_track, n + 1)
        val roleSuffix = trackRoleSuffix(item.optString("k"))
        val label = if (roleSuffix != null && !base.contains(roleSuffix, ignoreCase = true)) "$base · $roleSuffix" else base
        VideoTrackOption(id, label, item.optBoolean("on"))
    }
    val off = VideoTrackOption(VIDEO_TRACK_OFF, getString(R.string.video_player_off), rawEntries.none { it.selected })
    return listOf(off) + rawEntries
}

private fun MainActivity.pageAudioOptions(list: JSONArray?): List<VideoTrackOption> {
    if (list == null || list.length() < 2) return emptyList()
    val items = (0 until list.length()).mapNotNull { list.optJSONObject(it) }
    return items.mapIndexed { n, item ->
        val id = item.optString("id").takeIf { it.isNotEmpty() } ?: "na:$n"
        val base = trackLanguageName(item.optString("l"), item.optString("g"))
            ?: getString(R.string.video_player_track, n + 1)
        val ch = item.optInt("ch", 0).takeIf { it > 0 }
        val suffix = trackRoleSuffix(item.optString("k"), ch)
        val label = if (suffix != null && !base.contains(suffix, ignoreCase = true)) "$base · $suffix" else base
        VideoTrackOption(id, label, item.optBoolean("on"))
    }
}

private fun MainActivity.pageQualityOptions(list: JSONArray?, isAuto: Boolean, curHeight: Int): List<VideoTrackOption> {
    if (list == null || list.length() < 2) return emptyList()
    val items = (0 until list.length()).mapNotNull { list.optJSONObject(it) }
    val autoLabel = if (curHeight > 0 && isAuto) {
        "${getString(R.string.video_player_auto)} (${getString(R.string.video_player_quality_value, curHeight)})"
    } else {
        getString(R.string.video_player_auto)
    }
    data class QEntry(val id: String, val height: Int, val bitrate: Long, val fps: Double, val rawLabel: String, val selected: Boolean)
    val parsed = items.mapIndexed { n, item ->
        QEntry(
            id = item.optString("id").takeIf { it.isNotEmpty() } ?: "eq:$n",
            height = item.optInt("h", 0),
            bitrate = item.optLong("br", 0L),
            fps = item.optDouble("fps", 0.0),
            rawLabel = item.optString("l", ""),
            selected = item.optBoolean("on")
        )
    }.sortedWith(compareByDescending<QEntry> { it.height }.thenByDescending { it.fps }.thenByDescending { it.bitrate })
    val dupHeights = parsed.groupingBy { it.height }.eachCount().filterValues { it > 1 }.keys
    val mapped = parsed.map { entry ->
        val base = when {
            entry.height > 0 -> getString(R.string.video_player_quality_value, entry.height)
            entry.rawLabel.isNotBlank() -> entry.rawLabel
            entry.bitrate > 0 -> getString(R.string.video_player_bitrate, (entry.bitrate / 1000).toInt())
            else -> getString(R.string.video_player_quality)
        }
        val extra = if (entry.height > 0 && entry.height in dupHeights) {
            when {
                entry.fps >= 48.0 -> "${entry.fps.toInt()}fps"
                entry.bitrate > 0 -> getString(R.string.video_player_bitrate, (entry.bitrate / 1000).toInt())
                else -> null
            }
        } else null
        val label = if (extra != null && !base.contains(extra, ignoreCase = true)) "$base · $extra" else base
        VideoTrackOption(entry.id, label, !isAuto && entry.selected)
    }
    return listOf(VideoTrackOption(VIDEO_TRACK_AUTO, autoLabel, isAuto || mapped.none { it.selected })) + mapped
}

internal fun selectMatchingCaptureVideoGroup(
    allItems: List<DetectedMedia>,
    pageDurationSeconds: Double,
    activeVideoSrc: String
): List<DetectedMedia> {
    val videos = allItems.filter { media ->
        val seconds = media.durationSeconds
        media.kind == MediaKind.VIDEO && (
            seconds == null || seconds <= 0.0 || pageDurationSeconds <= 0.0 ||
                kotlin.math.abs(seconds - pageDurationSeconds) < 3.0
            )
    }
    if (videos.isEmpty()) return emptyList()
    // 1. Direct URL match with active <video>.currentSrc
    if (activeVideoSrc.isNotBlank()) {
        val exact = videos.firstOrNull { it.url == activeVideoSrc }
        if (exact != null) {
            val group = if (exact.groupUrl != null) videos.filter { it.groupUrl == exact.groupUrl } else listOf(exact)
            return group.sortedWith(compareByDescending<DetectedMedia> { it.height ?: 0 }.thenByDescending { it.bandwidthBitsPerSec ?: 0L })
        }
    }
    // 2. Prefer manifest-backed HLS/DASH groups over ungrouped MP4 ads/previews
    val manifestGroups = videos.filter { !it.groupUrl.isNullOrBlank() }.groupBy { it.groupUrl!! }
    val bestGroup = if (manifestGroups.isNotEmpty()) {
        manifestGroups.values.maxWithOrNull(
            compareBy<List<DetectedMedia>> { grp -> grp.any { it.durationSeconds != null && pageDurationSeconds > 0.0 && kotlin.math.abs(it.durationSeconds - pageDurationSeconds) < 3.0 } }
                .thenBy { it.size }
                .thenBy { grp -> grp.maxOfOrNull { it.detectedAtMillis } ?: 0L }
        ).orEmpty()
    } else {
        videos
    }
    return bestGroup.sortedWith(compareByDescending<DetectedMedia> { it.height ?: 0 }.thenByDescending { it.bandwidthBitsPerSec ?: 0L })
}

private fun MainActivity.captureVideoGroup(): List<DetectedMedia> {
    val tabId = tabManager.activeTab?.id ?: return emptyList()
    val pageSeconds = uiState.video.durationMs / 1000.0
    return selectMatchingCaptureVideoGroup(
        allItems = MediaCaptureStore.observe(tabId).value,
        pageDurationSeconds = pageSeconds,
        activeVideoSrc = uiState.video.activeVideoSrc
    )
}

private fun MainActivity.captureQualityLabel(media: DetectedMedia): String =
    media.height?.takeIf { it > 0 }?.let { getString(R.string.video_player_quality_value, it) }
        ?: media.bandwidthBitsPerSec?.takeIf { it > 0 }?.let { getString(R.string.video_player_bitrate, (it / 1000).toInt()) }
        ?: media.label?.takeIf { it.isNotBlank() }
        ?: media.format

private fun MainActivity.updateCaptureTrackOptions() {
    val video = uiState.video
    val tabId = tabManager.activeTab?.id ?: return
    val allItems = MediaCaptureStore.observe(tabId).value
    val group = captureVideoGroup()
    val auto = getString(R.string.video_player_auto)
    val capturedSubs = compatibleCaptureSubtitles(group.firstOrNull(), allItems)
    video.captureSubtitles = capturedSubs.mapIndexed { n, sub ->
        VideoTrackOption(
            CAPTURE_SUBTITLE_PREFIX + sub.id,
            audioTrackName(sub) ?: getString(R.string.video_player_track, n + 1),
            false
        )
    }
    // Only use captured audio/quality as fallback when the page itself doesn't expose in-page tracks.
    if (video.pageQualities.isEmpty()) {
        video.qualities = if (group.size < 2) emptyList() else {
            listOf(VideoTrackOption(VIDEO_TRACK_AUTO, auto, true)) +
                group.map { VideoTrackOption(CAPTURE_PREFIX + it.id, captureQualityLabel(it), false) }
        }
    }
    if (video.pageAudioTracks.isEmpty()) {
        val audios = group.firstOrNull()?.let { compatibleAudioTracks(it, allItems, includeMuxed = true) }.orEmpty()
        video.audioTracks = if (audios.size < 2) emptyList() else {
            listOf(VideoTrackOption(VIDEO_TRACK_AUTO, auto, true)) +
                audios.mapIndexed { n, audio ->
                    VideoTrackOption(
                        CAPTURE_PREFIX + audio.id,
                        audioTrackName(audio) ?: getString(R.string.video_player_track, n + 1),
                        false
                    )
                }
        }
    }
}

private fun MainActivity.syncMergedTracks() {
    val video = uiState.video
    if (video.pageQualities.isNotEmpty()) {
        video.qualities = video.pageQualities
    }
    if (video.pageAudioTracks.isNotEmpty()) {
        video.audioTracks = video.pageAudioTracks
    }

    val native = video.pageSubtitles
    val capture = video.captureSubtitles
    val loaded = video.loadedSubtitles
    val activeLoadedId = video.activeLoadedSubtitleId

    if (native.isEmpty() && capture.isEmpty() && loaded.isEmpty()) {
        video.subtitles = emptyList()
        return
    }
    val nativeTracks = native.filter { it.id != VIDEO_TRACK_OFF }
        .map { if (activeLoadedId != null) it.copy(selected = false) else it }
    val nativeLabels = nativeTracks.map { it.label.lowercase() }.toSet()
    val loadedIds = loaded.map { it.id }.toSet()
    val loadedOptions = loaded.map { track ->
        VideoTrackOption(track.id, track.label, track.id == activeLoadedId)
    }
    val extraCapture = capture
        .filter { (LOADED_SUBTITLE_PREFIX + it.id.removePrefix(CAPTURE_SUBTITLE_PREFIX)) !in loadedIds }
        .let { list ->
            if (nativeTracks.isEmpty()) list
            else list.filter { it.label.lowercase() !in nativeLabels }
                .map { opt -> opt.copy(label = getString(R.string.video_player_subtitle_external_format, opt.label)) }
        }
    val anySelected = activeLoadedId != null || nativeTracks.any { it.selected }
    val off = VideoTrackOption(VIDEO_TRACK_OFF, getString(R.string.video_player_off), !anySelected)
    video.subtitles = listOf(off) + nativeTracks + loadedOptions + extraCapture
}

private fun MainActivity.handOffToNativePlayer(
    videoId: String,
    audioId: String?,
    autoQuality: Boolean,
    subtitleId: String? = null
) {
    val tabId = tabManager.activeTab?.id ?: return
    val position = uiState.video.positionMs
    setVideoPaused(true)
    exitFullscreen()
    VideoPreviewActivity.start(this, tabId, videoId, audioId, position, autoQuality, subtitleId)
}
