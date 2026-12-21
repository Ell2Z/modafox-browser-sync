package org.modafox.browser.mediacapture

import java.util.Locale

data class MediaCaptureOption(val video: DetectedMedia, val audio: DetectedMedia?, val audioOrdinal: Int = 0) {
    val key: String get() = "${video.id}|${audio?.id.orEmpty()}"
}

private const val SUBTITLE_DURATION_TOLERANCE_SECONDS = 15.0
private const val MAX_ATTACHED_SUBTITLES = 12

fun resolveSubtitleMimeType(media: DetectedMedia): String {
    val declared = media.mimeType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)
    when (declared) {
        "text/vtt", "application/x-subrip", "application/ttml+xml", "text/x-ssa" -> return declared
        "text/x-ass", "text/ass", "text/ssa" -> return "text/x-ssa"
        "text/srt", "application/srt" -> return "application/x-subrip"
    }
    val fmt = media.format.lowercase(Locale.ROOT)
    val ext = media.url.substringBefore('?').substringBefore('#').substringAfterLast('.', "").lowercase(Locale.ROOT)
    return when {
        fmt == "srt" || ext == "srt" -> "application/x-subrip"
        fmt == "ttml" || fmt == "dfxp" || ext == "ttml" || ext == "dfxp" -> "application/ttml+xml"
        fmt == "ass" || fmt == "ssa" || ext == "ass" || ext == "ssa" -> "text/x-ssa"
        else -> "text/vtt"
    }
}

fun compatibleExternalSubtitles(
    video: DetectedMedia,
    all: List<DetectedMedia>,
    maxCount: Int = MAX_ATTACHED_SUBTITLES
): List<DetectedMedia> {
    val videoDuration = video.durationSeconds
    val videoPage = video.pageUrl
    val candidates = all.asSequence()
        .filter { it.kind == MediaKind.SUBTITLE }
        .filter { it.groupUrl == null || it.groupUrl != video.groupUrl }
        .filter { !it.isHlsPlaylist }
        .filter { sub ->
            val subDuration = sub.durationSeconds
            videoDuration == null || subDuration == null || videoDuration <= 0.0 || subDuration <= 0.0 ||
                kotlin.math.abs(subDuration - videoDuration) <= SUBTITLE_DURATION_TOLERANCE_SECONDS
        }
        .distinctBy { it.url }
        .toList()
    val samePage = if (videoPage.isNotBlank()) {
        candidates.filter { it.pageUrl.isBlank() || it.pageUrl == videoPage }
    } else {
        candidates
    }
    return samePage.ifEmpty { candidates }
        .sortedWith(
            compareByDescending<DetectedMedia> { it.isDefaultTrack }
                .thenBy { audioTrackName(it) ?: it.url }
        )
        .take(maxCount)
}

fun compatibleCaptureSubtitles(
    video: DetectedMedia?,
    all: List<DetectedMedia>,
    maxCount: Int = MAX_ATTACHED_SUBTITLES
): List<DetectedMedia> {
    val manifestSubs = video?.groupUrl?.let { group ->
        all.filter { it.kind == MediaKind.SUBTITLE && it.groupUrl == group }
            .distinctBy { "${it.url}|${it.language}|${it.label}" }
    }.orEmpty()
    val videoDuration = video?.durationSeconds
    val videoPage = video?.pageUrl.orEmpty()
    val standaloneAll = all.asSequence()
        .filter { it.kind == MediaKind.SUBTITLE }
        .filter { video == null || it.groupUrl == null || it.groupUrl != video.groupUrl }
        .filter { sub ->
            val subDuration = sub.durationSeconds
            videoDuration == null || subDuration == null || videoDuration <= 0.0 || subDuration <= 0.0 ||
                kotlin.math.abs(subDuration - videoDuration) <= SUBTITLE_DURATION_TOLERANCE_SECONDS
        }
        .distinctBy { it.url }
        .toList()
    val standaloneSamePage = if (videoPage.isNotBlank()) {
        standaloneAll.filter { it.pageUrl.isBlank() || it.pageUrl == videoPage }
    } else {
        standaloneAll
    }
    val standaloneSubs = standaloneSamePage.ifEmpty { standaloneAll }
    return (manifestSubs + standaloneSubs)
        .sortedWith(
            compareByDescending<DetectedMedia> { it.isDefaultTrack }
                .thenBy { audioTrackName(it) ?: it.url }
        )
        .take(maxCount)
}

fun compatibleAudioTracks(
    video: DetectedMedia,
    all: List<DetectedMedia>,
    includeMuxed: Boolean = false
): List<DetectedMedia> {
    if (video.kind != MediaKind.VIDEO) return emptyList()
    if (!includeMuxed && video.hasAudio != false) return emptyList()
    val group = video.groupUrl ?: return emptyList()
    val sameGroup = all.filter { it.kind == MediaKind.AUDIO && it.groupUrl == group && (includeMuxed || !it.isMuxed) }
    if (sameGroup.isEmpty()) return emptyList()
    val ref = video.audioGroupRef
    val scoped = if (ref != null) sameGroup.filter { it.mediaGroupId == ref } else sameGroup
    return scoped.ifEmpty { sameGroup }.sortedByDescending { it.isDefaultTrack }
}

fun buildVideoOptions(videos: List<DetectedMedia>, all: List<DetectedMedia>): List<MediaCaptureOption> =
    videos.flatMap { video ->
        val audioTracks = compatibleAudioTracks(video, all, includeMuxed = false)
        if (audioTracks.isEmpty()) listOf(MediaCaptureOption(video, null))
        else audioTracks.mapIndexed { index, audio -> MediaCaptureOption(video, audio, index + 1) }
    }

fun mediaEstimatedBytes(media: DetectedMedia): Long? {
    media.sizeBytes?.takeIf { it > 0L }?.let { return it }
    media.estimate?.estimatedBytes?.takeIf { it > 0L }?.let { return it }
    val duration = media.durationSeconds
    val bandwidth = media.bandwidthBitsPerSec
    if (duration != null && duration > 0.0 && bandwidth != null && bandwidth > 0L && !media.isLive) {
        return ((duration * bandwidth) / 8.0).toLong()
    }
    return null
}

fun optionEstimatedBytes(option: MediaCaptureOption): Long? {
    val video = mediaEstimatedBytes(option.video) ?: return null
    val audio = option.audio?.let { mediaEstimatedBytes(it) } ?: 0L
    return video + audio
}

fun audioTrackName(audio: DetectedMedia): String? {
    val base = trackLanguageName(audio.label, audio.language) ?: return null
    val suffix = trackRoleSuffix(audio.role, audio.channels)
    return if (suffix != null && !base.contains(suffix, ignoreCase = true)) "$base · $suffix" else base
}

fun trackRoleSuffix(role: String?, channels: Int? = null): String? {
    val parts = ArrayList<String>(2)
    when (role?.lowercase(Locale.ROOT)) {
        "caption", "captions" -> parts += "CC"
        "forced", "forced-subtitle" -> parts += "Forced"
        "description" -> parts += "AD"
        "commentary" -> parts += "Commentary"
        "dub" -> parts += "Dub"
    }
    if (channels != null && channels >= 6) parts += "5.1"
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

fun normalizeLanguageCode(raw: String?): String? {
    val tag = raw?.trim()?.takeIf { it.isNotEmpty() && !it.equals("und", ignoreCase = true) } ?: return null
    val locale = Locale.forLanguageTag(tag.replace('_', '-'))
    val lang = locale.language.lowercase(Locale.ROOT).takeIf { it.isNotEmpty() && it != "und" }
    if (lang != null && lang.length == 2) return lang
    // Handle ISO 639-2/3 3-letter codes (e.g., "eng" -> "en", "jpn" -> "ja")
    val lower = tag.substringBefore('-').substringBefore('_').lowercase(Locale.ROOT)
    if (lower.length == 3) {
        val mapped = ISO3_TO_ISO1[lower]
        if (mapped != null) return mapped
    }
    return lang ?: lower
}

private val ISO3_TO_ISO1: Map<String, String> by lazy {
    Locale.getISOLanguages()
        .mapNotNull { code -> runCatching { Locale.forLanguageTag(code).isO3Language.lowercase(Locale.ROOT) to code }.getOrNull() }
        .toMap()
}

fun languagesMatch(a: String?, b: String?): Boolean {
    val na = normalizeLanguageCode(a) ?: return false
    val nb = normalizeLanguageCode(b) ?: return false
    return na == nb
}

fun trackLanguageName(rawLabel: String?, rawLanguage: String?): String? {
    val label = rawLabel?.takeIf { it.isNotBlank() }
    val tag = rawLanguage?.takeIf { it.isNotBlank() && !it.equals("und", ignoreCase = true) }
    val locale = tag?.let { Locale.forLanguageTag(it.replace('_', '-')) }
    val languageName = locale?.getDisplayName(Locale.getDefault())
        ?.takeIf { name -> name.isNotBlank() && !name.equals(tag, ignoreCase = true) }
        ?.replaceFirstChar { c -> c.titlecase(Locale.getDefault()) }
    val englishName = locale?.getDisplayName(Locale.ENGLISH)?.takeIf { it.isNotBlank() }
    return when {
        languageName == null && label == null -> tag?.uppercase(Locale.ROOT)
        languageName == null -> label
        label == null -> languageName
        label.contains(languageName, ignoreCase = true) ||
            (englishName != null && label.contains(englishName, ignoreCase = true)) -> label
        else -> "$languageName ($label)"
    }
}
