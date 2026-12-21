package org.modafox.browser.browser.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset

class SubtitleCueEngineTest {

    @Test
    fun decodeSubtitleTextHandlesUtf8Utf16AndWindows1252() {
        val utf8Bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "WEBVTT\n".toByteArray(Charsets.UTF_8)
        assertEquals("WEBVTT\n", SubtitleCueEngine.decodeSubtitleText(utf8Bom))

        val sample = "1\n00:00:01,000 --> 00:00:03,000\nHello — world\n"
        val utf16LeBom = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + sample.toByteArray(Charsets.UTF_16LE)
        assertEquals(sample, SubtitleCueEngine.decodeSubtitleText(utf16LeBom))

        val utf16BeBom = byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + sample.toByteArray(Charsets.UTF_16BE)
        assertEquals(sample, SubtitleCueEngine.decodeSubtitleText(utf16BeBom))

        val utf16LeNoBom = sample.toByteArray(Charsets.UTF_16LE)
        assertEquals(sample, SubtitleCueEngine.decodeSubtitleText(utf16LeNoBom))

        val cp1252 = Charset.forName("windows-1252")
        val smartQuotes = "“Hello” — test…".toByteArray(cp1252)
        assertEquals("“Hello” — test…", SubtitleCueEngine.decodeSubtitleText(smartQuotes))
    }

    @Test
    fun detectSubtitleFormatSniffsContentEvenWithoutExtension() {
        assertEquals(SubtitleFormat.VTT, SubtitleCueEngine.detectSubtitleFormat("sub", "WEBVTT\n\n00:01.000 --> 00:02.000\nHi"))
        assertEquals(SubtitleFormat.SRT, SubtitleCueEngine.detectSubtitleFormat("track.txt", "1\n00:00:01,000 --> 00:00:02,000\nHi"))
        assertEquals(SubtitleFormat.ASS, SubtitleCueEngine.detectSubtitleFormat("sub", "[Script Info]\nTitle: Test\n[Events]\nDialogue: 0,0:00:01.00,0:00:02.00,Default,,0,0,0,,Hi"))
        assertEquals(SubtitleFormat.TTML, SubtitleCueEngine.detectSubtitleFormat("sub.xml", "<tt xmlns=\"http://www.w3.org/ns/ttml\"><body><p begin=\"1s\" end=\"2s\">Hi</p></body></tt>"))
    }

    @Test
    fun parsesVttSrtAndAssWithTopAlignmentAndActiveCueLookup() {
        val vtt = """
            WEBVTT

            NOTE ignore this comment

            00:01.000 --> 00:04.000 line:0
            <v Alice><i>Top line</i></v>

            00:02.000 --> 00:05.500
            Second &amp; overlapping line
        """.trimIndent()
        val vttCues = SubtitleCueEngine.parseCues(vtt, SubtitleFormat.VTT)
        assertEquals(2, vttCues.size)
        assertTrue(vttCues[0].top)
        assertEquals("<i>Top line</i>", vttCues[0].text)
        assertFalse(vttCues[1].top)
        assertEquals("Second & overlapping line", vttCues[1].text)

        val at2500 = SubtitleCueEngine.activeCuesAt(vttCues, 2500L)
        assertEquals(2, at2500.size)
        assertEquals("<i>Top line</i>", at2500[0].text)
        assertEquals("Second & overlapping line", at2500[1].text)
        assertTrue(SubtitleCueEngine.activeCuesAt(vttCues, 6000L).isEmpty())

        val ass = """
            [Script Info]
            ScriptType: v4.00+
            [V4+ Styles]
            Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding
            Style: Default,Arial,20,&H00FFFFFF,&H000000FF,&H00000000,&H00000000,0,0,0,0,100,100,0,0,1,2,2,2,10,10,10,1
            Style: TopSign,Arial,20,&H00FFFFFF,&H000000FF,&H00000000,&H00000000,0,0,0,0,100,100,0,0,1,2,2,8,10,10,10,1
            [Events]
            Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
            Dialogue: 0,0:00:05.50,0:00:08.00,Default,,0,0,0,,{\an8}Sign text\NLine 2, with comma
            Dialogue: 0,0:00:09.00,0:00:11.00,TopSign,,0,0,0,,{\i1}Opening lyrics{\i0}
            Dialogue: 0,0:00:12.00,0:00:14.00,Default,,0,0,0,,{\p1}m 0 0 l 100 0 100 100 0 100{\p0}
            Dialogue: 0,0:00:15.00,0:00:17.00,Default,,0,0,0,,{\p1}m 0 0 l 50 50{\p0}{\b1}Visible{\r} normal
        """.trimIndent()
        val assCues = SubtitleCueEngine.parseCues(ass, SubtitleFormat.ASS)
        assertEquals(3, assCues.size)
        assertEquals(5500L, assCues[0].startMs)
        assertEquals(8000L, assCues[0].endMs)
        assertTrue(assCues[0].top)
        assertEquals("Sign text\nLine 2, with comma", assCues[0].text)
        assertTrue(assCues[1].top)
        assertEquals("<i>Opening lyrics</i>", assCues[1].text)
        assertFalse(assCues[2].top)
        assertEquals("<b>Visible</b> normal", assCues[2].text)
    }

    @Test
    fun sanitizeLiveCueTextStripsVttTagsAndDecodesEntities() {
        val raw = "<v Narrator><c.white>It&apos;s &#39;fine&#x21;&#39;</c></v> <00:01:23.456><i>whisper</i>"
        assertEquals("It's 'fine!' <i>whisper</i>", SubtitleCueEngine.sanitizeLiveCueText(raw))
    }
}
