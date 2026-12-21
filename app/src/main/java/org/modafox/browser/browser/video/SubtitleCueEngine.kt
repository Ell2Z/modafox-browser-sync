package org.modafox.browser.browser.video

import android.util.Xml
import java.io.StringReader
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Locale
import org.xmlpull.v1.XmlPullParser

internal enum class SubtitleFormat(val ext: String, val mimeType: String) {
    VTT("vtt", "text/vtt"),
    SRT("srt", "application/x-subrip"),
    ASS("ass", "text/x-ssa"),
    TTML("ttml", "application/ttml+xml")
}

internal data class SubtitleCue(
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val top: Boolean = false
)

internal data class LiveSubtitleCue(
    val text: String,
    val top: Boolean = false
)

internal data class LoadedSubtitleTrack(
    val id: String,
    val label: String,
    val cues: List<SubtitleCue>
)

internal object SubtitleCueEngine {

    private val VTT_SRT_TIMING = Regex(
        """^\s*(?:(\d+):)?(\d{1,2}):(\d{2})[.,](\d{1,3})\s*-->\s*(?:(\d+):)?(\d{1,2}):(\d{2})[.,](\d{1,3})(.*)$""",
        RegexOption.MULTILINE
    )
    private val VTT_LINE_TOP = Regex("""\bline:([0-2](?:\.\d+)?%?|[0-1]?\d%)\b""", RegexOption.IGNORE_CASE)
    private val ASS_TOP_ALIGN = Regex("""\\an[789](?!\d)|\\a[567](?!\d)""")
    private val ASS_EXPLICIT_ALIGN = Regex("""\\an([1-9])(?!\d)|\\a(\d+)""")
    private val ASS_TAG_BLOCK = Regex("""\{[^}]*\}""")
    private val ASS_DIGITS_P = Regex("""^p(\d+)$""")
    private val ASS_DIGITS_B = Regex("""^b(\d+)$""")
    private val VTT_TIMESTAMP_TAG = Regex("""<\d{1,2}:\d{2}(?::\d{2})?\.\d{3}>""")
    private val HTML_NON_STYLE_TAG = Regex("""<(?!/?(?:i|b|u)\b)[^>]*>""", RegexOption.IGNORE_CASE)
    private val HTML_NUMERIC_ENTITY = Regex("""&#(x?[0-9a-fA-F]+);""")
    private val TTML_CLOCK = Regex("""^(\d+):(\d{2}):(\d{2})(?:[.,](\d+)|:(\d+))?$""")
    private val TTML_OFFSET = Regex("""^([\d.]+)\s*(h|m|s|ms|f|t)$""", RegexOption.IGNORE_CASE)
    private val WINDOWS_1252: Charset = runCatching { Charset.forName("windows-1252") }.getOrDefault(Charsets.ISO_8859_1)

    fun decodeSubtitleText(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        // 1. BOM checks
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }
        // 2. BOM-less UTF-16 heuristic (alternating NUL bytes in sample)
        val sampleLen = minOf(bytes.size, 512)
        if (sampleLen >= 16) {
            var evenZeros = 0
            var oddZeros = 0
            for (i in 0 until sampleLen) {
                if (bytes[i] == 0.toByte()) {
                    if (i % 2 == 0) evenZeros++ else oddZeros++
                }
            }
            val pairs = sampleLen / 2
            if (oddZeros > pairs / 3 && evenZeros < pairs / 10) {
                return String(bytes, Charsets.UTF_16LE)
            }
            if (evenZeros > pairs / 3 && oddZeros < pairs / 10) {
                return String(bytes, Charsets.UTF_16BE)
            }
        }
        // 3. Strict UTF-8 validation
        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (_: CharacterCodingException) {
            // 4. Windows-1252 superset of ISO-8859-1 (preserves smart quotes, em-dash, ellipsis, etc.)
            String(bytes, WINDOWS_1252)
        }
    }

    fun detectSubtitleFormat(filenameOrUrl: String?, text: String): SubtitleFormat? {
        val head = text.trimStart('\uFEFF', ' ', '\t', '\r', '\n').take(2048)
        when {
            head.startsWith("WEBVTT", ignoreCase = true) -> return SubtitleFormat.VTT
            head.startsWith("[Script Info]", ignoreCase = true) ||
                head.contains("\n[Events]", ignoreCase = true) ||
                head.contains("\nDialogue:", ignoreCase = false) -> return SubtitleFormat.ASS
            head.startsWith("<") && (head.contains("<tt", ignoreCase = true) || head.contains("ttml", ignoreCase = true)) ->
                return SubtitleFormat.TTML
            VTT_SRT_TIMING.containsMatchIn(head) -> {
                val extHint = extensionOf(filenameOrUrl)
                return if (extHint == "vtt") SubtitleFormat.VTT else SubtitleFormat.SRT
            }
        }
        return when (extensionOf(filenameOrUrl)) {
            "vtt" -> SubtitleFormat.VTT
            "srt" -> SubtitleFormat.SRT
            "ass", "ssa" -> SubtitleFormat.ASS
            "ttml", "dfxp" -> SubtitleFormat.TTML
            else -> null
        }
    }

    private fun extensionOf(nameOrUrl: String?): String =
        nameOrUrl.orEmpty()
            .substringBefore('?')
            .substringBefore('#')
            .substringAfterLast('/')
            .substringAfterLast('.', "")
            .lowercase(Locale.ROOT)

    fun parseCues(text: String, format: SubtitleFormat): List<SubtitleCue> {
        val normalized = text.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
        val raw = when (format) {
            SubtitleFormat.VTT, SubtitleFormat.SRT -> parseVttOrSrt(normalized)
            SubtitleFormat.ASS -> parseAss(normalized)
            SubtitleFormat.TTML -> parseTtml(normalized)
        }
        return raw.filter { it.text.isNotBlank() && it.endMs > it.startMs }.sortedBy { it.startMs }
    }

    fun activeCuesAt(cues: List<SubtitleCue>, positionMs: Long): List<LiveSubtitleCue> {
        if (cues.isEmpty() || positionMs < 0L) return emptyList()
        // Binary search for the first cue whose startMs > positionMs
        var lo = 0
        var hi = cues.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (cues[mid].startMs <= positionMs) lo = mid + 1 else hi = mid
        }
        if (lo == 0) return emptyList()
        val result = ArrayList<LiveSubtitleCue>(2)
        // Scan backwards over recent cues (handles overlapping cues cleanly without scanning entire list)
        var i = lo - 1
        var missStreak = 0
        while (i >= 0 && missStreak < 16) {
            val cue = cues[i]
            if (cue.endMs > positionMs) {
                result += LiveSubtitleCue(cue.text, cue.top)
                missStreak = 0
            } else {
                missStreak++
            }
            i--
        }
        if (result.size > 1) result.reverse()
        return result
    }

    private fun parseVttOrSrt(text: String): List<SubtitleCue> {
        val lines = text.split('\n')
        val out = ArrayList<SubtitleCue>()
        var i = 0
        while (i < lines.size) {
            val line = lines[i].trim()
            if (line.isEmpty() || line.startsWith("WEBVTT", ignoreCase = true)) {
                i++
                continue
            }
            if (line.startsWith("NOTE") || line.startsWith("STYLE") || line.startsWith("REGION")) {
                i++
                while (i < lines.size && lines[i].isNotBlank()) i++
                continue
            }
            val match = VTT_SRT_TIMING.matchEntire(line)
            if (match == null) {
                i++
                continue
            }
            val startMs = parseClockMs(match.groupValues[1], match.groupValues[2], match.groupValues[3], match.groupValues[4])
            val endMs = parseClockMs(match.groupValues[5], match.groupValues[6], match.groupValues[7], match.groupValues[8])
            val settings = match.groupValues[9]
            val bodyLines = ArrayList<String>(3)
            i++
            while (i < lines.size && lines[i].isNotBlank()) {
                bodyLines += lines[i]
                i++
            }
            val rawBody = bodyLines.joinToString("\n")
            val isTop = VTT_LINE_TOP.containsMatchIn(settings) || ASS_TOP_ALIGN.containsMatchIn(rawBody)
            val cleaned = cleanCueText(rawBody)
            if (cleaned.isNotEmpty()) {
                out += SubtitleCue(startMs, endMs, cleaned, isTop)
            }
        }
        return out
    }

    fun sanitizeLiveCueText(raw: String): String =
        cleanCueText(raw.replace("\r\n", "\n").replace('\r', '\n'))

    fun hasAssTopAlignment(raw: String): Boolean =
        ASS_TOP_ALIGN.containsMatchIn(raw)

    private fun parseAss(text: String): List<SubtitleCue> {
        val out = ArrayList<SubtitleCue>()
        var section = ""
        var styleNameCol = 0
        var styleAlignCol = -1
        var styleFieldCount = 0
        val styleTopAlign = HashMap<String, Boolean>()

        var startCol = 1
        var endCol = 2
        var styleCol = 3
        var textCol = 9
        var fieldCount = 10

        for (rawLine in text.split('\n')) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith(";")) continue
            if (line.startsWith("[")) {
                section = line.lowercase(Locale.ROOT)
                continue
            }
            if (section == "[v4+ styles]" || section == "[v4 styles]") {
                if (line.startsWith("Format:", ignoreCase = true)) {
                    val cols = line.substringAfter(':').split(',').map { it.trim().lowercase(Locale.ROOT) }
                    styleFieldCount = cols.size
                    cols.indexOf("name").takeIf { it >= 0 }?.let { styleNameCol = it }
                    cols.indexOf("alignment").takeIf { it >= 0 }?.let { styleAlignCol = it }
                } else if (line.startsWith("Style:", ignoreCase = true) && styleAlignCol >= 0) {
                    val fields = splitLimited(line.substringAfter(':'), ',', maxOf(styleFieldCount, styleAlignCol + 1))
                    if (fields.size > maxOf(styleNameCol, styleAlignCol)) {
                        val name = fields[styleNameCol].trim().lowercase(Locale.ROOT)
                        val align = fields[styleAlignCol].trim().toIntOrNull()
                        if (name.isNotEmpty() && align != null) {
                            val isTop = if (section == "[v4+ styles]") align in 7..9 else align in 5..7
                            styleTopAlign[name] = isTop
                        }
                    }
                }
                continue
            }
            if (section != "[events]") continue
            if (line.startsWith("Format:", ignoreCase = true)) {
                val cols = line.substringAfter(':').split(',').map { it.trim().lowercase(Locale.ROOT) }
                fieldCount = cols.size
                cols.indexOf("start").takeIf { it >= 0 }?.let { startCol = it }
                cols.indexOf("end").takeIf { it >= 0 }?.let { endCol = it }
                cols.indexOf("style").takeIf { it >= 0 }?.let { styleCol = it }
                cols.indexOf("text").takeIf { it >= 0 }?.let { textCol = it }
                continue
            }
            if (!line.startsWith("Dialogue:", ignoreCase = true)) continue
            val payload = line.substringAfter(':')
            val fields = splitLimited(payload, ',', fieldCount)
            if (fields.size <= maxOf(startCol, endCol, textCol)) continue
            val startMs = parseAssClockMs(fields[startCol].trim()) ?: continue
            val endMs = parseAssClockMs(fields[endCol].trim()) ?: continue
            val styleName = fields.getOrNull(styleCol)?.trim()?.lowercase(Locale.ROOT).orEmpty()
            val rawText = fields[textCol]
            val explicitAlign = ASS_EXPLICIT_ALIGN.find(rawText)
            val isTop = when {
                explicitAlign != null -> {
                    val an = explicitAlign.groupValues[1].toIntOrNull()
                    val a = explicitAlign.groupValues[2].toIntOrNull()
                    (an != null && an in 7..9) || (a != null && a in 5..7)
                }
                else -> styleTopAlign[styleName] == true
            }
            val cleaned = cleanAssText(rawText)
            if (cleaned.isNotEmpty()) {
                out += SubtitleCue(startMs, endMs, cleaned, isTop)
            }
        }
        return out
    }

    private fun parseTtml(text: String): List<SubtitleCue> {
        val out = ArrayList<SubtitleCue>()
        try {
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(StringReader(text))
            var tickRate = 10_000_000.0
            var frameRate = 30.0
            var event = parser.eventType
            var inP = false
            var pStart = -1L
            var pEnd = -1L
            val buf = StringBuilder()

            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        val name = parser.name.substringAfter(':').lowercase(Locale.ROOT)
                        when (name) {
                            "tt" -> {
                                parser.getAttributeValue(null, "ttp:tickRate")?.toDoubleOrNull()?.takeIf { it > 0 }?.let { tickRate = it }
                                parser.getAttributeValue(null, "ttp:frameRate")?.toDoubleOrNull()?.takeIf { it > 0 }?.let { frameRate = it }
                            }
                            "p" -> {
                                val begin = parser.getAttributeValue(null, "begin")?.let { parseTtmlTimeMs(it, tickRate, frameRate) }
                                val end = parser.getAttributeValue(null, "end")?.let { parseTtmlTimeMs(it, tickRate, frameRate) }
                                val dur = parser.getAttributeValue(null, "dur")?.let { parseTtmlTimeMs(it, tickRate, frameRate) }
                                if (begin != null && (end != null || dur != null)) {
                                    inP = true
                                    pStart = begin
                                    pEnd = end ?: (begin + (dur ?: 0L))
                                    buf.setLength(0)
                                }
                            }
                            "br" -> if (inP) buf.append('\n')
                        }
                    }
                    XmlPullParser.TEXT -> if (inP) buf.append(parser.text)
                    XmlPullParser.END_TAG -> {
                        val name = parser.name.substringAfter(':').lowercase(Locale.ROOT)
                        if (name == "p" && inP) {
                            val cueText = buf.toString()
                                .split('\n')
                                .joinToString("\n") { it.trim().replace(Regex("\\s+"), " ") }
                                .trim()
                            if (cueText.isNotEmpty() && pEnd > pStart) {
                                out += SubtitleCue(pStart, pEnd, cueText)
                            }
                            inP = false
                        }
                    }
                }
                event = parser.next()
            }
        } catch (_: Exception) {
        }
        return out
    }

    private fun cleanCueText(raw: String): String {
        val noAss = ASS_TAG_BLOCK.replace(raw, "")
        val noVttTs = VTT_TIMESTAMP_TAG.replace(noAss, "")
        val keepBasicStyle = HTML_NON_STYLE_TAG.replace(noVttTs, "")
        return decodeHtmlEntities(keepBasicStyle)
            .split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
    }

    private fun cleanAssText(raw: String): String {
        val out = StringBuilder(raw.length)
        var drawingLevel = 0
        var italic = false
        var bold = false
        var underline = false
        var cursor = 0

        fun emitSegment(segment: String) {
            if (drawingLevel > 0 || segment.isEmpty()) return
            val normalized = segment.replace("\\N", "\n").replace("\\n", "\n").replace("\\h", " ")
            if (normalized.isEmpty()) return
            if (italic) out.append("<i>")
            if (bold) out.append("<b>")
            if (underline) out.append("<u>")
            out.append(normalized)
            if (underline) out.append("</u>")
            if (bold) out.append("</b>")
            if (italic) out.append("</i>")
        }

        for (match in ASS_TAG_BLOCK.findAll(raw)) {
            if (match.range.first > cursor) {
                emitSegment(raw.substring(cursor, match.range.first))
            }
            val block = raw.substring(match.range.first + 1, match.range.last)
            for (rawTag in block.split('\\')) {
                val tag = rawTag.trim()
                if (tag.isEmpty()) continue
                val pMatch = ASS_DIGITS_P.matchEntire(tag)
                if (pMatch != null) {
                    drawingLevel = pMatch.groupValues[1].toIntOrNull() ?: 0
                    continue
                }
                when {
                    tag == "i1" -> italic = true
                    tag == "i0" -> italic = false
                    tag == "u1" -> underline = true
                    tag == "u0" -> underline = false
                    tag == "r" || (tag.startsWith("r") && !tag.startsWith("rnd")) -> {
                        italic = false
                        bold = false
                        underline = false
                    }
                    else -> {
                        val bMatch = ASS_DIGITS_B.matchEntire(tag)
                        if (bMatch != null) {
                            val w = bMatch.groupValues[1].toIntOrNull() ?: 0
                            bold = w == 1 || w >= 500
                        }
                    }
                }
            }
            cursor = match.range.last + 1
        }
        if (cursor < raw.length) {
            emitSegment(raw.substring(cursor))
        }
        return out.toString()
            .split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
    }

    private fun decodeHtmlEntities(text: String): String {
        val named = text
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&nbsp;", " ")
        if ("&#" !in named) return named
        return HTML_NUMERIC_ENTITY.replace(named) { m ->
            val raw = m.groupValues[1]
            val code = if (raw.startsWith("x", ignoreCase = true)) {
                raw.substring(1).toIntOrNull(16)
            } else {
                raw.toIntOrNull(10)
            }
            if (code != null && code in 0x20..0x10FFFF && Character.isValidCodePoint(code)) {
                String(Character.toChars(code))
            } else {
                m.value
            }
        }
    }

    private fun parseClockMs(hours: String, minutes: String, seconds: String, fraction: String): Long {
        val h = hours.toLongOrNull() ?: 0L
        val m = minutes.toLongOrNull() ?: 0L
        val s = seconds.toLongOrNull() ?: 0L
        val ms = when (fraction.length) {
            1 -> (fraction.toLongOrNull() ?: 0L) * 100L
            2 -> (fraction.toLongOrNull() ?: 0L) * 10L
            else -> fraction.take(3).toLongOrNull() ?: 0L
        }
        return ((h * 3600L) + (m * 60L) + s) * 1000L + ms
    }

    private fun parseAssClockMs(raw: String): Long? {
        val parts = raw.split(':')
        if (parts.size != 3) return null
        val h = parts[0].toLongOrNull() ?: return null
        val m = parts[1].toLongOrNull() ?: return null
        val secParts = parts[2].split('.', ',')
        val s = secParts[0].toLongOrNull() ?: return null
        val frac = secParts.getOrNull(1) ?: "0"
        val ms = when (frac.length) {
            1 -> (frac.toLongOrNull() ?: 0L) * 100L
            2 -> (frac.toLongOrNull() ?: 0L) * 10L
            else -> frac.take(3).toLongOrNull() ?: 0L
        }
        return ((h * 3600L) + (m * 60L) + s) * 1000L + ms
    }

    private fun parseTtmlTimeMs(raw: String, tickRate: Double, frameRate: Double): Long? {
        val trimmed = raw.trim()
        TTML_CLOCK.matchEntire(trimmed)?.let { m ->
            val h = m.groupValues[1].toLongOrNull() ?: 0L
            val mi = m.groupValues[2].toLongOrNull() ?: 0L
            val s = m.groupValues[3].toLongOrNull() ?: 0L
            val frac = m.groupValues[4]
            val frames = m.groupValues[5]
            val extraMs = when {
                frac.isNotEmpty() -> (("0.$frac".toDoubleOrNull() ?: 0.0) * 1000.0).toLong()
                frames.isNotEmpty() -> (((frames.toDoubleOrNull() ?: 0.0) / frameRate) * 1000.0).toLong()
                else -> 0L
            }
            return ((h * 3600L) + (mi * 60L) + s) * 1000L + extraMs
        }
        TTML_OFFSET.matchEntire(trimmed)?.let { m ->
            val value = m.groupValues[1].toDoubleOrNull() ?: return null
            val ms = when (m.groupValues[2].lowercase(Locale.ROOT)) {
                "h" -> value * 3_600_000.0
                "m" -> value * 60_000.0
                "s" -> value * 1000.0
                "ms" -> value
                "f" -> (value / frameRate) * 1000.0
                "t" -> (value / tickRate) * 1000.0
                else -> return null
            }
            return ms.toLong()
        }
        return null
    }

    private fun splitLimited(input: String, delimiter: Char, limit: Int): List<String> {
        val out = ArrayList<String>(limit)
        var start = 0
        while (out.size < limit - 1) {
            val idx = input.indexOf(delimiter, start)
            if (idx < 0) break
            out += input.substring(start, idx)
            start = idx + 1
        }
        out += input.substring(start)
        return out
    }
}
