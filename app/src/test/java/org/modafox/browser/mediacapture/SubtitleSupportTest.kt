package org.modafox.browser.mediacapture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleSupportTest {

    private fun video(
        url: String = "https://example.com/movie.mp4",
        groupUrl: String? = null,
        pageUrl: String = "https://example.com/watch",
        durationSeconds: Double? = 120.0
    ) = DetectedMedia(
        id = "vid-1",
        url = url,
        kind = MediaKind.VIDEO,
        format = if (groupUrl != null) "HLS" else "MP4",
        groupUrl = groupUrl,
        pageUrl = pageUrl,
        durationSeconds = durationSeconds
    )

    private fun sub(
        id: String,
        url: String,
        format: String = "VTT",
        mimeType: String? = null,
        label: String? = null,
        language: String? = null,
        groupUrl: String? = null,
        pageUrl: String = "https://example.com/watch",
        durationSeconds: Double? = 118.0,
        isDefaultTrack: Boolean = false,
        isHlsPlaylist: Boolean = false
    ) = DetectedMedia(
        id = id,
        url = url,
        kind = MediaKind.SUBTITLE,
        format = format,
        mimeType = mimeType,
        label = label,
        language = language,
        groupUrl = groupUrl,
        pageUrl = pageUrl,
        durationSeconds = durationSeconds,
        isDefaultTrack = isDefaultTrack,
        isHlsPlaylist = isHlsPlaylist
    )

    @Test
    fun resolveSubtitleMimeTypeHandlesFormatsAndExtensions() {
        assertEquals("text/vtt", resolveSubtitleMimeType(sub("1", "https://cdn.example.com/a.vtt?token=1", format = "VTT")))
        assertEquals("application/x-subrip", resolveSubtitleMimeType(sub("2", "https://cdn.example.com/a.srt", format = "SRT")))
        assertEquals("application/ttml+xml", resolveSubtitleMimeType(sub("3", "https://cdn.example.com/a.ttml", format = "TTML")))
        assertEquals("application/ttml+xml", resolveSubtitleMimeType(sub("4", "https://cdn.example.com/a.dfxp", format = "DFXP")))
        assertEquals("text/x-ssa", resolveSubtitleMimeType(sub("5", "https://cdn.example.com/a.ass", format = "ASS")))
        assertEquals("text/x-ssa", resolveSubtitleMimeType(sub("6", "https://cdn.example.com/a.ssa", format = "SSA")))
        assertEquals("text/x-ssa", resolveSubtitleMimeType(sub("7", "https://cdn.example.com/sub", format = "BIN", mimeType = "text/x-ass; charset=utf-8")))
        assertEquals("application/x-subrip", resolveSubtitleMimeType(sub("8", "https://cdn.example.com/sub", format = "BIN", mimeType = "application/srt")))
    }

    @Test
    fun compatibleExternalSubtitlesExcludesManifestOwnedAndPlaylistsAndMismatchedDuration() {
        val manifest = "https://example.com/master.m3u8"
        val v = video(url = manifest, groupUrl = manifest, durationSeconds = 120.0)
        val all = listOf(
            sub("manifest-en", "https://example.com/en.m3u8", groupUrl = manifest, language = "en"),
            sub("hls-playlist", "https://example.com/pl.vtt", isHlsPlaylist = true, language = "fr"),
            sub("wrong-duration", "https://example.com/ad.vtt", durationSeconds = 30.0, language = "de"),
            sub("other-page", "https://example.com/other.vtt", pageUrl = "https://example.com/other", language = "it"),
            sub("ext-es", "https://example.com/es.srt", format = "SRT", language = "es"),
            sub("ext-es-dup", "https://example.com/es.srt", format = "SRT", language = "es"),
            sub("ext-en-def", "https://example.com/en.vtt", language = "en", isDefaultTrack = true)
        )
        val result = compatibleExternalSubtitles(v, all)
        assertEquals(listOf("ext-en-def", "ext-es"), result.map { it.id })
    }

    @Test
    fun compatibleExternalSubtitlesFallsBackToIframeSubtitlesWhenPageUrlDiffers() {
        val v = video(pageUrl = "https://top.example.com/watch", durationSeconds = 120.0)
        val iframeSub = sub("iframe-en", "https://embed.example.com/en.vtt", pageUrl = "https://embed.example.com/e/1", language = "en")
        assertEquals(listOf("iframe-en"), compatibleExternalSubtitles(v, listOf(iframeSub)).map { it.id })
        assertEquals(listOf("iframe-en"), compatibleCaptureSubtitles(null, listOf(iframeSub)).map { it.id })
    }

    @Test
    fun compatibleExternalSubtitlesCapsCount() {
        val v = video()
        val many = (1..20).map { i -> sub("s$i", "https://example.com/$i.vtt", language = "en") }
        assertEquals(12, compatibleExternalSubtitles(v, many).size)
    }

    @Test
    fun compatibleCaptureSubtitlesIncludesManifestTracksAndStandaloneTracks() {
        val manifest = "https://example.com/master.m3u8"
        val v = video(url = manifest, groupUrl = manifest)
        val all = listOf(
            sub("manifest-en", "https://example.com/en.m3u8", groupUrl = manifest, language = "en", isDefaultTrack = true),
            sub("ext-es", "https://example.com/es.vtt", language = "es"),
            sub("hls-fr", "https://example.com/fr.vtt", language = "fr", isHlsPlaylist = true)
        )
        val ids = compatibleCaptureSubtitles(v, all).map { it.id }
        assertTrue("manifest-en" in ids)
        assertTrue("ext-es" in ids)
        assertTrue("hls-fr" in ids)
        assertFalse(ids.isEmpty())
        assertEquals("manifest-en", ids.first())
    }

    @Test
    fun languagesMatchNormalizesIso639AndRegions() {
        assertTrue(languagesMatch("en", "en-US"))
        assertTrue(languagesMatch("eng", "en"))
        assertTrue(languagesMatch("jpn", "ja-JP"))
        assertFalse(languagesMatch("en", "fr"))
        assertFalse(languagesMatch("und", "en"))
    }

    @Test
    fun parseHlsPreservesMuxedPrimaryAudioTrackAndForcedSubtitles() {
        val m3u8 = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="English",LANGUAGE="en",DEFAULT=YES
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="Japanese",LANGUAGE="ja",URI="ja.m3u8",CHANNELS="6"
            #EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="subs",NAME="English Forced",LANGUAGE="en",FORCED=YES,URI="en_forced.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=3000000,RESOLUTION=1920x1080,AUDIO="aud",SUBTITLES="subs"
            1080p.m3u8
        """.trimIndent()
        val parsed = MediaManifestParser.parseHls(m3u8, "https://example.com/master.m3u8")
        val audios = parsed.filter { it.kind == MediaKind.AUDIO }
        assertEquals(2, audios.size)
        assertTrue(audios.any { it.language == "en" && it.isMuxed })
        assertTrue(audios.any { it.language == "ja" && !it.isMuxed && it.channels == 6 })

        val subs = parsed.filter { it.kind == MediaKind.SUBTITLE }
        assertEquals(1, subs.size)
        assertEquals("forced", subs[0].role)

        val videoItem = parsed.first { it.kind == MediaKind.VIDEO }
        assertEquals(2, compatibleAudioTracks(videoItem, parsed, includeMuxed = true).size)
        assertEquals(1, compatibleAudioTracks(videoItem, parsed, includeMuxed = false).size)
    }

    @Test
    fun selectMatchingCaptureVideoGroupPrefersManifestOverUnrelatedMp4s() {
        val manifest = "https://cdn.example.com/master.m3u8"
        val items = listOf(
            video(url = "https://ads.example.com/ad1.mp4", groupUrl = null, durationSeconds = 120.0).copy(id = "ad1"),
            video(url = "https://ads.example.com/ad2.mp4", groupUrl = null, durationSeconds = 120.0).copy(id = "ad2"),
            video(url = "https://ads.example.com/ad3.mp4", groupUrl = null, durationSeconds = 120.0).copy(id = "ad3"),
            video(url = "https://cdn.example.com/720.m3u8", groupUrl = manifest, durationSeconds = 120.0).copy(id = "hls720", height = 720),
            video(url = "https://cdn.example.com/1080.m3u8", groupUrl = manifest, durationSeconds = 120.0).copy(id = "hls1080", height = 1080)
        )
        val picked = org.modafox.browser.browser.delegates.selectMatchingCaptureVideoGroup(items, 120.0, "")
        assertEquals(listOf("hls1080", "hls720"), picked.map { it.id })
    }
}
