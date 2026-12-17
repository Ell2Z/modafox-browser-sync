package org.modafox.browser.browser.localfile

import android.util.Base64
import java.security.SecureRandom

/**
 * Self-contained, security-hardened GitHub Flavored Markdown (GFM) renderer.
 *
 * Security invariants:
 * - Strict CSP with per-load 128-bit CSPRNG nonce (`default-src 'none'; style-src 'unsafe-inline';
 *   img-src https: data:; script-src 'nonce-...'; form-action 'none';`).
 * - Only our single static Copy-button script carries the nonce; user Markdown can NEVER execute JS.
 * - Strict allowlist HTML tokenizer (GitHub-style): permits only safe structural tags (`div`, `p`,
 *   `h1`..`h6`, `a`, `img`, `details`, `summary`, `table`, `kbd`, `sub`, `sup`, `mark`, etc.) and
 *   validated attributes (`align`, `href`, `src`, `alt`, `title`, `width`, `height`, `colspan`,
 *   `rowspan`, `open`, `start`); strips all `on*` handlers, `style`, and escapes dangerous tags
 *   (`script`, `style`, `iframe`, `svg`, `object`, `embed`, `form`, `input`, `link`, `meta`, etc.).
 * - Linear-time parsing and syntax highlighting with strict depth/size caps to prevent ReDoS & OOM.
 */
internal object MarkdownRenderer {
    private const val MAX_BLOCKQUOTE_DEPTH = 8
    private const val MAX_LIST_DEPTH = 6
    private const val MAX_INLINE_LINE_CHARS = 16_384
    private const val MAX_HIGHLIGHT_CHARS = 64 * 1024
    private const val MAX_REF_LINKS = 512
    private const val MAX_FOOTNOTES = 256
    private const val MAX_HEADINGS = 200
    private const val MAX_FRONTMATTER_LINES = 40
    private const val MAX_HTML_TAG_LINES = 12
    private const val MAX_TITLE_CHARS = 200

    private val secureRandom = SecureRandom()

    private data class HeadingEntry(val level: Int, val text: String, val id: String)
    private data class FrontmatterItem(val key: String, val value: String)
    private data class AlertSpec(val key: String, val label: String, val cssClass: String, val iconSvg: String)

    private class RenderContext(
        val refLinks: Map<String, String>,
        val footnotes: LinkedHashMap<String, String>
    ) {
        val headings = ArrayList<HeadingEntry>()
        val usedIds = HashMap<String, Int>()
        val referencedFootnotes = LinkedHashSet<String>()

        fun registerHeading(level: Int, plainText: String): String {
            val base = slugify(plainText)
            val count = usedIds.getOrDefault(base, 0)
            usedIds[base] = count + 1
            val id = if (count == 0) base else "$base-$count"
            if (headings.size < MAX_HEADINGS) {
                headings.add(HeadingEntry(level, plainText, id))
            }
            return id
        }
    }

    private val ALLOWED_BLOCK_TAGS = setOf(
        "div", "p", "h1", "h2", "h3", "h4", "h5", "h6", "blockquote", "ul", "ol", "li",
        "table", "thead", "tbody", "tr", "th", "td", "details", "summary", "pre", "hr",
        "center", "picture", "figure", "figcaption"
    )
    private val ALLOWED_INLINE_TAGS = setOf(
        "span", "a", "img", "strong", "b", "em", "i", "del", "s", "code", "br", "kbd",
        "sub", "sup", "mark", "small", "ins", "q", "abbr"
    )
    private val ALLOWED_HTML_TAGS = ALLOWED_BLOCK_TAGS + ALLOWED_INLINE_TAGS
    private val VOID_HTML_TAGS = setOf("br", "hr", "img")
    private val SILENT_DROP_TAGS = setOf("source")

    private val COPY_ICON_SVG =
        """<svg class="ic-copy" viewBox="0 0 16 16" width="14" height="14" fill="currentColor" aria-hidden="true"><path d="M0 6.75C0 5.784.784 5 1.75 5h1.5a.75.75 0 0 1 0 1.5h-1.5a.25.25 0 0 0-.25.25v7.5c0 .138.112.25.25.25h7.5a.25.25 0 0 0 .25-.25v-1.5a.75.75 0 0 1 1.5 0v1.5A1.75 1.75 0 0 1 9.25 16h-7.5A1.75 1.75 0 0 1 0 14.25Z"/><path d="M5 1.75C5 .784 5.784 0 6.75 0h7.5C15.216 0 16 .784 16 1.75v7.5A1.75 1.75 0 0 1 14.25 11h-7.5A1.75 1.75 0 0 1 5 9.25Zm1.75-.25a.25.25 0 0 0-.25.25v7.5c0 .138.112.25.25.25h7.5a.25.25 0 0 0 .25-.25v-7.5a.25.25 0 0 0-.25-.25Z"/></svg>"""
    private val CHECK_ICON_SVG =
        """<svg class="ic-check" viewBox="0 0 16 16" width="14" height="14" fill="currentColor" aria-hidden="true"><path d="M13.78 4.22a.75.75 0 0 1 0 1.06l-7.25 7.25a.75.75 0 0 1-1.06 0L2.22 9.28a.751.751 0 0 1 .018-1.042.751.751 0 0 1 1.042-.018L6 10.94l6.72-6.72a.75.75 0 0 1 1.06 0Z"/></svg>"""

    private val ALERTS = mapOf(
        "NOTE" to AlertSpec(
            "NOTE", "Note", "alert-note",
            """<svg viewBox="0 0 16 16" width="16" height="16" fill="currentColor" aria-hidden="true"><path d="M0 8a8 8 0 1 1 16 0A8 8 0 0 1 0 8Zm8-6.5a6.5 6.5 0 1 0 0 13 6.5 6.5 0 0 0 0-13ZM6.5 7.75A.75.75 0 0 1 7.25 7h1a.75.75 0 0 1 .75.75v2.75h.25a.75.75 0 0 1 0 1.5h-2a.75.75 0 0 1 0-1.5h.25v-2h-.25a.75.75 0 0 1-.75-.75ZM8 6a1 1 0 1 1 0-2 1 1 0 0 1 0 2Z"/></svg>"""
        ),
        "TIP" to AlertSpec(
            "TIP", "Tip", "alert-tip",
            """<svg viewBox="0 0 16 16" width="16" height="16" fill="currentColor" aria-hidden="true"><path d="M8 1.5c-2.363 0-4 1.69-4 3.75 0 .984.424 1.625.984 2.304l.214.253c.223.264.47.556.673.848.284.411.537.896.621 1.49a.75.75 0 0 1-1.484.211c-.04-.282-.163-.547-.37-.847a8.456 8.456 0 0 0-.542-.68c-.084-.1-.173-.205-.268-.32C3.201 7.75 2.5 6.766 2.5 5.25 2.5 2.31 4.863 0 8 0s5.5 2.31 5.5 5.25c0 1.516-.701 2.5-1.328 3.259-.095.115-.184.22-.268.319-.207.245-.383.453-.541.681-.208.3-.33.565-.37.847a.751.751 0 0 1-1.485-.212c.084-.593.337-1.078.621-1.489.203-.292.45-.584.673-.848.075-.088.147-.173.213-.253.561-.679.985-1.32.985-2.304 0-2.06-1.637-3.75-4-3.75ZM5.75 12h4.5a.75.75 0 0 1 0 1.5h-4.5a.75.75 0 0 1 0-1.5ZM6 15.25a.75.75 0 0 1 .75-.75h2.5a.75.75 0 0 1 0 1.5h-2.5a.75.75 0 0 1-.75-.75Z"/></svg>"""
        ),
        "IMPORTANT" to AlertSpec(
            "IMPORTANT", "Important", "alert-important",
            """<svg viewBox="0 0 16 16" width="16" height="16" fill="currentColor" aria-hidden="true"><path d="M0 1.75C0 .784.784 0 1.75 0h12.5C15.216 0 16 .784 16 1.75v9.5A1.75 1.75 0 0 1 14.25 13H8.06l-2.573 2.573A1.458 1.458 0 0 1 3 14.543V13H1.75A1.75 1.75 0 0 1 0 11.25Zm1.75-.25a.25.25 0 0 0-.25.25v9.5c0 .138.112.25.25.25h2a.75.75 0 0 1 .75.75v2.19l2.72-2.72a.749.749 0 0 1 .53-.22h6.5a.25.25 0 0 0 .25-.25v-9.5a.25.25 0 0 0-.25-.25Zm7 2.25v2.5a.75.75 0 0 1-1.5 0v-2.5a.75.75 0 0 1 1.5 0ZM9 9a1 1 0 1 1-2 0 1 1 0 0 1 2 0Z"/></svg>"""
        ),
        "WARNING" to AlertSpec(
            "WARNING", "Warning", "alert-warning",
            """<svg viewBox="0 0 16 16" width="16" height="16" fill="currentColor" aria-hidden="true"><path d="M6.457 1.047c.659-1.234 2.427-1.234 3.086 0l6.082 11.378A1.75 1.75 0 0 1 14.082 15H1.918a1.75 1.75 0 0 1-1.543-2.575Zm1.763.707a.25.25 0 0 0-.44 0L1.698 13.132a.25.25 0 0 0 .22.368h12.164a.25.25 0 0 0 .22-.368Zm.53 3.996v2.5a.75.75 0 0 1-1.5 0v-2.5a.75.75 0 0 1 1.5 0ZM9 11a1 1 0 1 1-2 0 1 1 0 0 1 2 0Z"/></svg>"""
        ),
        "CAUTION" to AlertSpec(
            "CAUTION", "Caution", "alert-caution",
            """<svg viewBox="0 0 16 16" width="16" height="16" fill="currentColor" aria-hidden="true"><path d="M4.47.22A.749.749 0 0 1 5 0h6c.199 0 .389.079.53.22l4.25 4.25c.141.14.22.331.22.53v6a.749.749 0 0 1-.22.53l-4.25 4.25A.749.749 0 0 1 11 16H5a.749.749 0 0 1-.53-.22L.22 11.53A.749.749 0 0 1 0 11V5c0-.199.079-.389.22-.53Zm.84 1.28L1.5 5.31v5.38l3.81 3.81h5.38l3.81-3.81V5.31L10.69 1.5ZM8 4a.75.75 0 0 1 .75.75v3.5a.75.75 0 0 1-1.5 0v-3.5A.75.75 0 0 1 8 4Zm0 8a1 1 0 1 1 0-2 1 1 0 0 1 0 2Z"/></svg>"""
        )
    )

    private val refLinkDefRegex = Regex("""^\s*\[([^\]\r\n]{1,200})]:\s*<?([^\s>]+)>?(?:\s+["'(].*["')])?\s*$""")
    private val footnoteDefRegex = Regex("""^\s*\[\^([a-zA-Z0-9_-]{1,64})]:\s*(.*)$""")
    private val headingRegex = Regex("""^(#{1,6})\s+(.*)$""")
    private val alertHeaderRegex = Regex("""^\[!(NOTE|TIP|IMPORTANT|WARNING|CAUTION)]\s*$""", RegexOption.IGNORE_CASE)
    private val ulRegex = Regex("""^(\s*)[-*+]\s+(.*)$""")
    private val olRegex = Regex("""^(\s*)(\d+)\.\s+(.*)$""")
    private val taskRegex = Regex("""^\[([ xX])]\s+(.*)$""")
    private val htmlBlockStartRegex = Regex("""^</?([a-zA-Z][a-zA-Z0-9]*)(?:\s|/?>|$)""")

    private fun generateNonce(): String {
        val bytes = ByteArray(18)
        secureRandom.nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.NO_WRAP or Base64.URL_SAFE or Base64.NO_PADDING)
    }

    fun render(title: String, rawMarkdown: String, isDark: Boolean): String {
        val clean = rawMarkdown.replace("\u0000", "").replace("\r\n", "\n").replace('\r', '\n')
        val allLines = clean.split('\n')

        val (frontmatter, contentStart) = extractFrontmatter(allLines)

        val refLinks = HashMap<String, String>()
        val footnotes = LinkedHashMap<String, String>()
        val bodyLines = ArrayList<String>(allLines.size - contentStart)
        var inFenceChar = '\u0000'
        var inFenceLen = 0
        var i = contentStart
        while (i < allLines.size) {
            val line = allLines[i]
            val fence = parseFence(line)
            if (inFenceChar != '\u0000') {
                bodyLines.add(line)
                if (fence != null && fence.first == inFenceChar && fence.second >= inFenceLen && fence.third.isEmpty()) {
                    inFenceChar = '\u0000'
                    inFenceLen = 0
                }
                i++
                continue
            }
            if (fence != null) {
                inFenceChar = fence.first
                inFenceLen = fence.second
                bodyLines.add(line)
                i++
                continue
            }
            val fnMatch = footnoteDefRegex.matchEntire(line)
            if (fnMatch != null && footnotes.size < MAX_FOOTNOTES) {
                val id = fnMatch.groupValues[1]
                val fnBuf = StringBuilder(fnMatch.groupValues[2].trim())
                i++
                while (i < allLines.size && (allLines[i].startsWith("    ") || allLines[i].startsWith("\t"))) {
                    fnBuf.append(' ').append(allLines[i].trim())
                    i++
                }
                footnotes[id] = fnBuf.toString()
                continue
            }
            val refMatch = refLinkDefRegex.matchEntire(line)
            if (refMatch != null && refLinks.size < MAX_REF_LINKS) {
                val key = refMatch.groupValues[1].trim().lowercase()
                val url = refMatch.groupValues[2].trim()
                if (key.isNotEmpty() && !key.startsWith("^")) {
                    refLinks.putIfAbsent(key, url)
                    i++
                    continue
                }
            }
            bodyLines.add(line)
            i++
        }

        val ctx = RenderContext(refLinks, footnotes)
        val bodyHtml = renderBlocks(bodyLines, ctx, depth = 0)
        val footnotesHtml = renderFootnotesSection(ctx)
        val frontmatterHtml = renderFrontmatter(frontmatter)
        val headerHtml = renderDocHeader(title, clean, ctx.headings)
        val nonce = generateNonce()

        return buildHtmlDocument(
            title = title,
            isDark = isDark,
            nonce = nonce,
            headerHtml = headerHtml,
            frontmatterHtml = frontmatterHtml,
            bodyHtml = bodyHtml,
            footnotesHtml = footnotesHtml
        )
    }

    private fun extractFrontmatter(lines: List<String>): Pair<List<FrontmatterItem>, Int> {
        if (lines.size < 3 || lines[0].trim() != "---") return emptyList<FrontmatterItem>() to 0
        val items = ArrayList<FrontmatterItem>()
        val maxEnd = minOf(lines.size, MAX_FRONTMATTER_LINES + 2)
        for (idx in 1 until maxEnd) {
            val t = lines[idx].trim()
            if (t == "---" || t == "...") {
                return if (items.isNotEmpty()) items to (idx + 1) else emptyList<FrontmatterItem>() to 0
            }
            val colon = t.indexOf(':')
            if (colon <= 0) {
                if (t.isNotEmpty() && !t.startsWith("-") && !t.startsWith("#")) return emptyList<FrontmatterItem>() to 0
                continue
            }
            val k = t.substring(0, colon).trim()
            val v = t.substring(colon + 1).trim().removeSurrounding("\"").removeSurrounding("'")
            if (k.isNotEmpty() && v.isNotEmpty()) items.add(FrontmatterItem(k, v))
        }
        return emptyList<FrontmatterItem>() to 0
    }

    private fun renderFrontmatter(items: List<FrontmatterItem>): String {
        if (items.isEmpty()) return ""
        val sb = StringBuilder()
        sb.append("<div class=\"frontmatter\"><table><tbody>")
        for (item in items) {
            sb.append("<tr><th>").append(escapeHtml(item.key)).append("</th><td>")
                .append(escapeHtml(item.value)).append("</td></tr>")
        }
        sb.append("</tbody></table></div>\n")
        return sb.toString()
    }

    private fun renderDocHeader(title: String, cleanText: String, headings: List<HeadingEntry>): String {
        val wordCount = countWords(cleanText)
        val readMinutes = ((wordCount + 199) / 200).coerceAtLeast(1)
        val sb = StringBuilder()
        sb.append("<header class=\"doc-bar\">")
        sb.append("<div class=\"doc-meta\">")
        sb.append("<span class=\"doc-name\">").append(escapeHtml(title)).append("</span>")
        sb.append("<span class=\"doc-stats\">").append(wordCount).append(" words · ").append(readMinutes).append(" min read</span>")
        sb.append("</div>")
        if (headings.size >= 2) {
            val minLevel = headings.minOf { it.level }
            sb.append("<details class=\"toc\"><summary>")
            sb.append("""<svg viewBox="0 0 16 16" width="15" height="15" fill="currentColor" aria-hidden="true"><path d="M2 4a1 1 0 1 0 0-2 1 1 0 0 0 0 2Zm3.75-1.5a.75.75 0 0 0 0 1.5h8.5a.75.75 0 0 0 0-1.5h-8.5Zm0 5a.75.75 0 0 0 0 1.5h8.5a.75.75 0 0 0 0-1.5h-8.5Zm0 5a.75.75 0 0 0 0 1.5h8.5a.75.75 0 0 0 0-1.5h-8.5ZM3 8a1 1 0 1 1-2 0 1 1 0 0 1 2 0Zm-1 6a1 1 0 1 0 0-2 1 1 0 0 0 0 2Z"/></svg>""")
            sb.append("<span>Contents (").append(headings.size).append(")</span></summary><nav class=\"toc-list\">")
            for (h in headings) {
                val indent = ((h.level - minLevel).coerceIn(0, 4)) * 14
                sb.append("<a href=\"#").append(escapeHtml(h.id))
                    .append("\" style=\"padding-left:").append(indent + 8).append("px\">")
                    .append(escapeHtml(h.text)).append("</a>")
            }
            sb.append("</nav></details>")
        }
        sb.append("</header>\n")
        return sb.toString()
    }

    private fun countWords(text: String): Int {
        var count = 0
        var inWord = false
        for (ch in text) {
            if (ch.isLetterOrDigit()) {
                if (!inWord) {
                    count++
                    inWord = true
                }
            } else {
                inWord = false
            }
        }
        return count
    }

    private fun renderFootnotesSection(ctx: RenderContext): String {
        if (ctx.referencedFootnotes.isEmpty()) return ""
        val sb = StringBuilder()
        sb.append("<section class=\"footnotes\"><hr><ol>")
        for (id in ctx.referencedFootnotes) {
            val body = ctx.footnotes[id] ?: continue
            val safeId = escapeHtml(id)
            sb.append("<li id=\"fn-").append(safeId).append("\">")
                .append(renderInline(body, ctx))
                .append(" <a class=\"fn-back\" href=\"#fnref-").append(safeId).append("\" aria-label=\"Back\">&#8617;</a>")
                .append("</li>")
        }
        sb.append("</ol></section>\n")
        return sb.toString()
    }

    private fun parseFence(line: String): Triple<Char, Int, String>? {
        val trimmed = line.trimStart()
        if (trimmed.length < 3) return null
        val ch = trimmed[0]
        if (ch != '`' && ch != '~') return null
        var count = 0
        while (count < trimmed.length && trimmed[count] == ch) count++
        if (count < 3) return null
        val info = trimmed.substring(count).trim()
        if (ch == '`' && info.contains('`')) return null
        return Triple(ch, count, info)
    }

    private fun isSetextUnderline(line: String): Int {
        val t = line.trim()
        if (t.length < 2) return 0
        val ch = t[0]
        if (ch != '=' && ch != '-') return 0
        for (c in t) if (c != ch) return 0
        return if (ch == '=') 1 else 2
    }

    private fun isHorizontalRule(line: String): Boolean {
        var marker = '\u0000'
        var count = 0
        for (ch in line) {
            if (ch == ' ' || ch == '\t') continue
            if (ch != '-' && ch != '*' && ch != '_') return false
            if (marker == '\u0000') marker = ch else if (ch != marker) return false
            count++
        }
        return count >= 3
    }

    private fun isHtmlBlockLine(trimmed: String): Boolean {
        if (trimmed.startsWith("<!--")) return true
        val match = htmlBlockStartRegex.find(trimmed) ?: return false
        val tag = match.groupValues[1].lowercase()
        return tag in ALLOWED_BLOCK_TAGS || tag in SILENT_DROP_TAGS
    }

    private fun parseTableAlignments(line: String): List<String>? {
        val trimmed = line.trim()
        if (trimmed.isEmpty() || !trimmed.contains('|')) return null
        val cells = splitTableRow(trimmed)
        if (cells.isEmpty()) return null
        val aligns = ArrayList<String>(cells.size)
        for (cell in cells) {
            val c = cell.trim()
            if (c.isEmpty()) return null
            val left = c.startsWith(':')
            val right = c.endsWith(':')
            val start = if (left) 1 else 0
            val end = if (right) c.length - 1 else c.length
            if (end <= start) return null
            for (idx in start until end) {
                if (c[idx] != '-') return null
            }
            aligns.add(
                when {
                    left && right -> "center"
                    right -> "right"
                    else -> "left"
                }
            )
        }
        return aligns
    }

    private fun consumeHtmlBlock(lines: List<String>, startIdx: Int): Pair<String, Int> {
        val first = lines[startIdx].trim()
        if (first.startsWith("<!--") || first.startsWith("</")) return first to (startIdx + 1)
        // If opening HTML tag ends cleanly on this line, no lookahead needed.
        if (first.lastIndexOf('>') > first.lastIndexOf('<')) return first to (startIdx + 1)

        val buf = StringBuilder(first)
        var j = startIdx + 1
        var appended = 1
        while (j < lines.size && appended < MAX_HTML_TAG_LINES) {
            val next = lines[j].trim()
            if (next.isEmpty()) break
            if (buf.length + next.length + 1 > MAX_INLINE_LINE_CHARS) break
            buf.append(' ').append(next)
            j++
            appended++
            val candidate = buf.toString()
            if (parseHtmlTagAt(candidate, 0) != null) {
                return candidate to j
            }
        }
        return first to (startIdx + 1)
    }

    private fun renderBlocks(lines: List<String>, ctx: RenderContext, depth: Int, listDepth: Int = 0): String {
        val out = StringBuilder(lines.size * 48)
        var i = 0
        val openHtmlStack = ArrayList<String>()

        fun isBlockStart(idx: Int): Boolean {
            if (idx >= lines.size) return true
            val l = lines[idx]
            val t = l.trim()
            if (t.isEmpty()) return true
            if (parseFence(l) != null) return true
            if (headingRegex.matches(t) || isHorizontalRule(t) || t.startsWith(">")) return true
            if (ulRegex.matches(l) || olRegex.matches(l)) return true
            if (isHtmlBlockLine(t)) return true
            if (idx + 1 < lines.size && l.contains('|') && parseTableAlignments(lines[idx + 1]) != null) return true
            return false
        }

        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()

            if (trimmed.isEmpty()) {
                i++
                continue
            }

            // HTML comment block (<!-- ... -->)
            if (trimmed.startsWith("<!--")) {
                var endFound = trimmed.contains("-->")
                i++
                while (!endFound && i < lines.size) {
                    if (lines[i].contains("-->")) endFound = true
                    i++
                }
                continue
            }

            // Fenced code blocks (```lang or ~~~lang) with syntax highlighting + Copy button
            val fence = parseFence(line)
            if (fence != null) {
                val (fenceChar, fenceLen, info) = fence
                val lang = info.substringBefore(' ').lowercase()
                val code = StringBuilder()
                i++
                while (i < lines.size) {
                    val endFence = parseFence(lines[i])
                    if (endFence != null && endFence.first == fenceChar && endFence.second >= fenceLen && endFence.third.isEmpty()) {
                        i++
                        break
                    }
                    code.append(lines[i]).append('\n')
                    i++
                }
                out.append(renderCodeBlock(code.toString().trimEnd('\n'), lang))
                continue
            }

            // Safe allowlisted GitHub HTML block lines (<div align="center">, <p>, <h1>, <details>, <table>, etc.)
            if (isHtmlBlockLine(trimmed)) {
                val (fragment, nextIdx) = consumeHtmlBlock(lines, i)
                out.append(sanitizeHtmlFragment(fragment, ctx, openHtmlStack)).append('\n')
                i = nextIdx
                continue
            }

            // ATX headings (# ... ######) with GitHub anchor links
            headingRegex.matchEntire(trimmed)?.let { m ->
                val level = m.groupValues[1].length
                val rawHeading = m.groupValues[2].trimEnd('#').trim()
                val plain = stripMarkdownFormatting(rawHeading)
                val id = ctx.registerHeading(level, plain)
                out.append("<h$level id=\"").append(escapeHtml(id)).append("\">")
                    .append(renderInline(rawHeading, ctx))
                    .append("<a class=\"anchor\" href=\"#").append(escapeHtml(id)).append("\" aria-label=\"Link to section\">#</a>")
                    .append("</h$level>\n")
                i++
                continue
            }

            // Setext headings (Title\n=== or Title\n---)
            if (i + 1 < lines.size && !isBlockStart(i) && isSetextUnderline(lines[i + 1]) != 0) {
                val level = isSetextUnderline(lines[i + 1])
                val plain = stripMarkdownFormatting(trimmed)
                val id = ctx.registerHeading(level, plain)
                out.append("<h$level id=\"").append(escapeHtml(id)).append("\">")
                    .append(renderInline(trimmed, ctx))
                    .append("<a class=\"anchor\" href=\"#").append(escapeHtml(id)).append("\" aria-label=\"Link to section\">#</a>")
                    .append("</h$level>\n")
                i += 2
                continue
            }

            // Horizontal rule
            if (isHorizontalRule(trimmed)) {
                out.append("<hr>\n")
                i++
                continue
            }

            // Blockquotes & GitHub Alerts (> [!NOTE], > [!TIP], > [!IMPORTANT], > [!WARNING], > [!CAUTION])
            if (trimmed.startsWith(">")) {
                val quote = ArrayList<String>()
                while (i < lines.size && lines[i].trim().startsWith(">")) {
                    quote.add(lines[i].trim().removePrefix(">").removePrefix(" "))
                    i++
                }
                val alertMatch = quote.firstOrNull()?.trim()?.let { alertHeaderRegex.matchEntire(it) }
                val alert = alertMatch?.groupValues?.getOrNull(1)?.uppercase()?.let { ALERTS[it] }
                if (alert != null) {
                    val alertBody = quote.drop(1)
                    val inner = if (depth < MAX_BLOCKQUOTE_DEPTH) {
                        renderBlocks(alertBody, ctx, depth + 1)
                    } else {
                        "<p>${escapeHtml(alertBody.joinToString(" "))}</p>"
                    }
                    out.append("<div class=\"md-alert ").append(alert.cssClass).append("\">")
                        .append("<p class=\"md-alert-title\">").append(alert.iconSvg)
                        .append("<span>").append(alert.label).append("</span></p>")
                        .append(inner)
                        .append("</div>\n")
                } else {
                    val inner = if (depth < MAX_BLOCKQUOTE_DEPTH) {
                        renderBlocks(quote, ctx, depth + 1)
                    } else {
                        "<p>${escapeHtml(quote.joinToString(" "))}</p>"
                    }
                    out.append("<blockquote>").append(inner).append("</blockquote>\n")
                }
                continue
            }

            // GFM Tables with column alignments
            if (i + 1 < lines.size && line.contains('|')) {
                val alignments = parseTableAlignments(lines[i + 1])
                if (alignments != null) {
                    val headers = splitTableRow(line)
                    val colCount = maxOf(headers.size, alignments.size)
                    i += 2
                    out.append("<div class=\"table-wrap\"><table><thead><tr>")
                    for (c in 0 until colCount) {
                        val align = alignments.getOrElse(c) { "left" }
                        out.append("<th style=\"text-align:$align\">")
                            .append(renderInline(headers.getOrElse(c) { "" }, ctx))
                            .append("</th>")
                    }
                    out.append("</tr></thead><tbody>")
                    while (i < lines.size && lines[i].trim().isNotEmpty() && lines[i].contains('|')) {
                        val cells = splitTableRow(lines[i])
                        out.append("<tr>")
                        for (c in 0 until colCount) {
                            val align = alignments.getOrElse(c) { "left" }
                            out.append("<td style=\"text-align:$align\">")
                                .append(renderInline(cells.getOrElse(c) { "" }, ctx))
                                .append("</td>")
                        }
                        out.append("</tr>")
                        i++
                    }
                    out.append("</tbody></table></div>\n")
                    continue
                }
            }

            // Lists (nested bullet, numbered, and GFM task lists)
            if (ulRegex.matches(line) || olRegex.matches(line)) {
                val (listHtml, nextIdx) = renderList(lines, i, ctx, blockDepth = depth, listDepth = listDepth)
                out.append(listHtml)
                i = nextIdx
                continue
            }

            // Paragraph
            val para = ArrayList<String>()
            while (i < lines.size && !isBlockStart(i)) {
                if (i + 1 < lines.size && para.isEmpty() && isSetextUnderline(lines[i + 1]) != 0) break
                val rawLine = lines[i]
                val hardBreak = rawLine.endsWith("  ") || rawLine.endsWith("\\")
                val cleanedLine = if (rawLine.endsWith("\\")) rawLine.dropLast(1).trim() else rawLine.trim()
                para.add(if (hardBreak) "$cleanedLine\u0001" else cleanedLine)
                i++
            }
            if (para.isEmpty()) {
                out.append("<p>").append(renderInline(trimmed, ctx)).append("</p>\n")
                i++
            } else {
                val joined = para.joinToString(" ").replace("\u0001 ", "\u0001").removeSuffix("\u0001")
                val segments = joined.split('\u0001')
                out.append("<p>")
                for (s in segments.indices) {
                    if (s > 0) out.append("<br>")
                    out.append(renderInline(segments[s], ctx))
                }
                out.append("</p>\n")
            }
        }

        // Balance any unclosed allowlisted HTML container tags so malformed Markdown can never break layout.
        for (idx in openHtmlStack.lastIndex downTo 0) {
            out.append("</").append(openHtmlStack[idx]).append(">\n")
        }
        return out.toString()
    }

    /**
     * Strict allowlist HTML tokenizer & sanitizer (linear O(n), zero arbitrary raw HTML).
     * Rebuilds allowlisted tags from scratch with validated attributes only; escapes all others.
     */
    private fun sanitizeHtmlFragment(
        input: String,
        ctx: RenderContext,
        openStack: MutableList<String>?
    ): String {
        val out = StringBuilder(input.length + 32)
        val n = input.length
        var i = 0
        while (i < n) {
            if (input.startsWith("<!--", i)) {
                val end = input.indexOf("-->", i + 4)
                i = if (end >= 0) end + 3 else n
                continue
            }
            if (input[i] != '<') {
                val start = i
                while (i < n && input[i] != '<') i++
                val textRun = input.substring(start, i)
                out.append(renderInlinePlainSegment(textRun, ctx))
                continue
            }
            val angleLink = parseAngleAutolinkAt(input, i)
            if (angleLink != null) {
                val (nextIdx, rawUrl) = angleLink
                val safe = safeLinkUrl(escapeHtml(rawUrl))
                if (safe != null) {
                    out.append("<a href=\"").append(safe).append("\">").append(safe).append("</a>")
                } else {
                    out.append(escapeHtml(input.substring(i, nextIdx)))
                }
                i = nextIdx
                continue
            }
            val parsed = parseHtmlTagAt(input, i)
            if (parsed == null) {
                out.append("&lt;")
                i++
                continue
            }
            val (nextIdx, isClosing, rawTagName, attrs, selfClosing) = parsed
            val tag = rawTagName.lowercase()

            if (tag in SILENT_DROP_TAGS) {
                i = nextIdx
                continue
            }

            if (tag !in ALLOWED_HTML_TAGS) {
                out.append(escapeHtml(input.substring(i, nextIdx)))
                i = nextIdx
                continue
            }

            if (isClosing) {
                if (tag in VOID_HTML_TAGS) {
                    i = nextIdx
                    continue
                }
                if (openStack != null) {
                    val stackIdx = openStack.lastIndexOf(tag)
                    if (stackIdx >= 0) {
                        for (k in openStack.lastIndex downTo stackIdx) {
                            out.append("</").append(openStack.removeAt(k)).append('>')
                        }
                    }
                } else {
                    out.append("</").append(tag).append('>')
                }
                i = nextIdx
                continue
            }

            // Reconstruct safe opening/void tag with strictly allowlisted & validated attributes
            when (tag) {
                "img" -> {
                    val safeSrc = attrs["src"]?.let { safeImageUrl(it) }
                    val alt = attrs["alt"]?.trim().orEmpty().take(160)
                    if (safeSrc != null) {
                        out.append("<img src=\"").append(safeSrc).append("\" alt=\"").append(escapeHtml(alt))
                            .append("\" referrerpolicy=\"no-referrer\" loading=\"lazy\"")
                        appendSafeTitleAttr(out, attrs["title"])
                        attrs["width"]?.let(::safeDimension)?.let { out.append(" width=\"").append(it).append('"') }
                        attrs["height"]?.let(::safeDimension)?.let { out.append(" height=\"").append(it).append('"') }
                        out.append('>')
                    } else {
                        val label = alt.ifBlank { attrs["src"]?.substringAfterLast('/')?.take(48).orEmpty().ifBlank { "image" } }
                        out.append("<span class=\"ext-img-badge\">").append(escapeHtml(label)).append("</span>")
                    }
                }
                "a" -> {
                    val safeHref = attrs["href"]?.let { safeLinkUrl(escapeHtml(it)) }
                    if (safeHref != null) {
                        out.append("<a href=\"").append(safeHref).append('"')
                        appendSafeTitleAttr(out, attrs["title"])
                        out.append('>')
                        if (!selfClosing) openStack?.add("a")
                    } else {
                        out.append("<span class=\"rel-link\">")
                        if (!selfClosing) openStack?.add("span")
                    }
                }
                "h1", "h2", "h3", "h4", "h5", "h6" -> {
                    val level = tag[1] - '0'
                    // Peek inner plain text up to closing </hN> so HTML headings appear in TOC too!
                    val closeToken = "</$tag>"
                    val closePos = input.indexOf(closeToken, nextIdx, ignoreCase = true)
                    val headingPlain = if (closePos > nextIdx) {
                        stripHtmlTags(input.substring(nextIdx, closePos)).trim()
                    } else ""
                    val id = if (headingPlain.isNotEmpty()) ctx.registerHeading(level, headingPlain) else null
                    out.append('<').append(tag)
                    if (id != null) out.append(" id=\"").append(escapeHtml(id)).append('"')
                    appendSafeAlignClass(out, attrs["align"])
                    out.append('>')
                    if (!selfClosing) openStack?.add(tag)
                }
                "details" -> {
                    out.append("<details class=\"md-details\"")
                    if ("open" in attrs) out.append(" open")
                    out.append('>')
                    if (!selfClosing) openStack?.add("details")
                }
                "center" -> {
                    out.append("<div class=\"align-center\">")
                    if (!selfClosing) openStack?.add("div")
                }
                "br", "hr" -> out.append('<').append(tag).append('>')
                else -> {
                    out.append('<').append(tag)
                    appendSafeAlignClass(out, attrs["align"])
                    if (tag == "td" || tag == "th") {
                        attrs["colspan"]?.toIntOrNull()?.takeIf { it in 1..50 }?.let { out.append(" colspan=\"$it\"") }
                        attrs["rowspan"]?.toIntOrNull()?.takeIf { it in 1..50 }?.let { out.append(" rowspan=\"$it\"") }
                    } else if (tag == "ol") {
                        attrs["start"]?.toIntOrNull()?.takeIf { it in 1..99999 }?.let { out.append(" start=\"$it\"") }
                    } else if (tag == "abbr") {
                        appendSafeTitleAttr(out, attrs["title"])
                    }
                    out.append('>')
                    if (!selfClosing && tag !in VOID_HTML_TAGS) openStack?.add(tag)
                }
            }
            i = nextIdx
        }
        return out.toString()
    }

    private fun appendSafeAlignClass(sb: StringBuilder, rawAlign: String?) {
        when (rawAlign?.trim()?.lowercase()) {
            "center" -> sb.append(" class=\"align-center\"")
            "right" -> sb.append(" class=\"align-right\"")
            "left" -> sb.append(" class=\"align-left\"")
        }
    }

    private fun appendSafeTitleAttr(sb: StringBuilder, rawTitle: String?) {
        val cleaned = rawTitle?.trim()?.takeIf { it.isNotEmpty() }?.take(MAX_TITLE_CHARS) ?: return
        sb.append(" title=\"").append(escapeHtml(cleaned)).append('"')
    }

    private fun parseAngleAutolinkAt(s: String, start: Int): Pair<Int, String>? {
        val n = s.length
        if (start + 9 >= n || s[start] != '<') return null
        val rest = s.regionMatches(start + 1, "https://", 0, 8, ignoreCase = true) ||
            s.regionMatches(start + 1, "http://", 0, 7, ignoreCase = true)
        if (!rest) return null
        var i = start + 1
        while (i < n && i - start - 1 <= 2048) {
            val ch = s[i]
            if (ch == '>') {
                val url = s.substring(start + 1, i)
                return (i + 1) to url
            }
            if (ch.isWhitespace() || ch == '<' || ch == '\u0000' || ch == '\u0002') return null
            i++
        }
        return null
    }

    private fun safeDimension(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.endsWith("%")) {
            val pct = trimmed.dropLast(1).trim().toIntOrNull() ?: return null
            return if (pct in 1..100) "$pct%" else null
        }
        val cleaned = trimmed.removeSuffix("px").trim()
        val value = cleaned.toIntOrNull() ?: return null
        return if (value in 1..2000) value.toString() else null
    }

    private fun stripHtmlTags(s: String): String =
        s.replace(Regex("<[^>]+>"), "").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")

    private data class ParsedHtmlTag(
        val endIndex: Int,
        val isClosing: Boolean,
        val name: String,
        val attrs: Map<String, String>,
        val selfClosing: Boolean
    )

    // Linear-time O(tag_len) HTML tag parser (zero regex backtracking).
    private fun parseHtmlTagAt(s: String, start: Int): ParsedHtmlTag? {
        val n = s.length
        if (start + 2 >= n || s[start] != '<') return null
        var i = start + 1
        val isClosing = s[i] == '/'
        if (isClosing) i++
        if (i >= n || !s[i].isLetter()) return null
        val nameStart = i
        while (i < n && (s[i].isLetterOrDigit() || s[i] == '-')) i++
        val name = s.substring(nameStart, i)
        val attrs = HashMap<String, String>()
        var selfClosing = false
        var attrCount = 0

        while (i < n) {
            while (i < n && s[i].isWhitespace()) i++
            if (i >= n) return null
            if (s[i] == '>') {
                return ParsedHtmlTag(i + 1, isClosing, name, attrs, selfClosing)
            }
            if (s[i] == '/' && i + 1 < n && s[i + 1] == '>') {
                return ParsedHtmlTag(i + 2, isClosing, name, attrs, true)
            }
            if (isClosing) return null
            // Attribute name
            val aStart = i
            while (i < n && !s[i].isWhitespace() && s[i] != '=' && s[i] != '>' && s[i] != '/') i++
            if (i == aStart) return null
            val attrName = s.substring(aStart, i).lowercase()
            while (i < n && s[i].isWhitespace()) i++
            var attrValue = ""
            if (i < n && s[i] == '=') {
                i++
                while (i < n && s[i].isWhitespace()) i++
                if (i >= n) return null
                when (s[i]) {
                    '"', '\'' -> {
                        val q = s[i]
                        i++
                        val vStart = i
                        while (i < n && s[i] != q) i++
                        if (i >= n) return null
                        attrValue = decodeBasicEntities(s.substring(vStart, i))
                        i++
                    }
                    else -> {
                        val vStart = i
                        while (i < n && !s[i].isWhitespace() && s[i] != '>' && s[i] != '/') i++
                        attrValue = decodeBasicEntities(s.substring(vStart, i))
                    }
                }
            }
            if (attrCount < 16) {
                // Strip internal inline-code placeholder sentinel so backticks inside HTML attributes cannot inject <code>.
                attrs[attrName] = attrValue.replace("\u0002", "")
                attrCount++
            }
        }
        return null
    }

    private fun decodeBasicEntities(s: String): String =
        s.replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">")

    private fun indentWidth(spaces: String): Int {
        var w = 0
        for (ch in spaces) w += if (ch == '\t') 4 else 1
        return w
    }

    private fun lineIndent(line: String): Int {
        var w = 0
        for (ch in line) {
            when (ch) {
                ' ' -> w++
                '\t' -> w += 4
                else -> return w
            }
        }
        return w
    }

    private fun dedentLines(lines: List<String>): List<String> {
        var minIndent = Int.MAX_VALUE
        for (l in lines) {
            if (l.trim().isNotEmpty()) {
                minIndent = minOf(minIndent, lineIndent(l))
            }
        }
        if (minIndent == Int.MAX_VALUE || minIndent <= 0) return lines
        return lines.map { l ->
            var col = 0
            var idx = 0
            while (idx < l.length && col < minIndent) {
                when (l[idx]) {
                    ' ' -> {
                        col++
                        idx++
                    }
                    '\t' -> {
                        col += 4
                        idx++
                    }
                    else -> break
                }
            }
            l.substring(idx)
        }
    }

    private fun isListBlockInterrupt(trimmed: String): Boolean =
        trimmed.isEmpty() ||
            headingRegex.matches(trimmed) ||
            isHorizontalRule(trimmed) ||
            trimmed.startsWith(">") ||
            parseFence(trimmed) != null ||
            isHtmlBlockLine(trimmed)

    private fun renderList(
        lines: List<String>,
        startIdx: Int,
        ctx: RenderContext,
        blockDepth: Int,
        listDepth: Int
    ): Pair<String, Int> {
        val firstLine = lines[startIdx]
        val firstUl = ulRegex.matchEntire(firstLine)
        val firstOl = olRegex.matchEntire(firstLine)
        val ordered = firstUl == null && firstOl != null
        val baseIndent = indentWidth(firstUl?.groupValues?.get(1) ?: firstOl?.groupValues?.get(1).orEmpty())
        val startNum = firstOl?.groupValues?.get(2)?.toIntOrNull()?.takeIf { it != 1 }

        val sb = StringBuilder()
        if (ordered) {
            if (startNum != null) sb.append("<ol start=\"$startNum\">\n") else sb.append("<ol>\n")
        } else {
            sb.append("<ul>\n")
        }

        var i = startIdx
        while (i < lines.size) {
            val line = lines[i]
            if (line.trim().isEmpty()) {
                var peek = i + 1
                while (peek < lines.size && lines[peek].trim().isEmpty()) peek++
                if (peek < lines.size) {
                    val next = lines[peek]
                    val nextUl = ulRegex.matchEntire(next)
                    val nextOl = olRegex.matchEntire(next)
                    val nextMatchOrdered = nextUl == null && nextOl != null
                    val nextIndent = indentWidth(nextUl?.groupValues?.get(1) ?: nextOl?.groupValues?.get(1).orEmpty())
                    if ((nextUl != null || nextOl != null) && nextIndent == baseIndent && nextMatchOrdered == ordered) {
                        i = peek
                        continue
                    }
                }
                break
            }
            val ul = ulRegex.matchEntire(line)
            val ol = olRegex.matchEntire(line)
            if (ul == null && ol == null) break
            val isOl = ul == null
            val indent = indentWidth(ul?.groupValues?.get(1) ?: ol?.groupValues?.get(1).orEmpty())
            if (indent < baseIndent || (indent == baseIndent && isOl != ordered)) break

            if (indent > baseIndent) {
                if (listDepth < MAX_LIST_DEPTH) {
                    val (nested, next) = renderList(lines, i, ctx, blockDepth, listDepth + 1)
                    sb.append(nested)
                    i = next
                    continue
                } else {
                    val raw = ul?.groupValues?.get(2) ?: ol?.groupValues?.get(3).orEmpty()
                    sb.append("<li>").append(renderInline(raw, ctx)).append("</li>\n")
                    i++
                    continue
                }
            }

            val firstContent = ul?.groupValues?.get(2) ?: ol?.groupValues?.get(3).orEmpty()
            val task = if (!ordered) taskRegex.matchEntire(firstContent) else null
            val inlineHead = task?.groupValues?.get(2) ?: firstContent
            val inlineSegments = ArrayList<String>().apply { add(inlineHead) }
            val subBlockLines = ArrayList<String>()
            i++

            // Collect continuation lines and indented sub-blocks (fenced code, blockquotes, paragraphs, sublists).
            var inSubBlocks = false
            var itemFenceChar = '\u0000'
            var itemFenceLen = 0
            while (i < lines.size) {
                val cur = lines[i]
                val curTrimmed = cur.trim()
                if (itemFenceChar != '\u0000') {
                    subBlockLines.add(cur)
                    val endFence = parseFence(cur)
                    if (endFence != null && endFence.first == itemFenceChar && endFence.second >= itemFenceLen && endFence.third.isEmpty()) {
                        itemFenceChar = '\u0000'
                        itemFenceLen = 0
                    }
                    i++
                    continue
                }
                if (curTrimmed.isEmpty()) {
                    var peek = i + 1
                    while (peek < lines.size && lines[peek].trim().isEmpty()) peek++
                    if (peek >= lines.size) break
                    val nextLine = lines[peek]
                    val nextIndent = lineIndent(nextLine)
                    val nextIsNestedList = (ulRegex.matches(nextLine) || olRegex.matches(nextLine)) && nextIndent > baseIndent
                    if (!nextIsNestedList && nextIndent < baseIndent + 2) break
                    while (i < peek) {
                        subBlockLines.add(lines[i])
                        i++
                    }
                    inSubBlocks = true
                    continue
                }

                val curUl = ulRegex.matchEntire(cur)
                val curOl = olRegex.matchEntire(cur)
                val curIndent = lineIndent(cur)
                if (curUl != null || curOl != null) {
                    if (curIndent <= baseIndent) break
                    inSubBlocks = true
                    subBlockLines.add(cur)
                    i++
                    continue
                }

                if (!inSubBlocks && !isListBlockInterrupt(curTrimmed)) {
                    if (curIndent >= baseIndent + 2 || subBlockLines.isEmpty()) {
                        inlineSegments.add(curTrimmed)
                        i++
                        continue
                    }
                }

                if (curIndent >= baseIndent + 2) {
                    inSubBlocks = true
                    val subFence = parseFence(cur)
                    if (subFence != null) {
                        itemFenceChar = subFence.first
                        itemFenceLen = subFence.second
                    }
                    subBlockLines.add(cur)
                    i++
                    continue
                }
                break
            }

            val joinedHead = buildString {
                for (sIdx in inlineSegments.indices) {
                    val seg = inlineSegments[sIdx]
                    val hardBreak = sIdx < inlineSegments.lastIndex && (seg.endsWith("  ") || seg.endsWith("\\"))
                    val cleanedSeg = if (hardBreak && seg.endsWith("\\")) seg.dropLast(1).trimEnd() else seg.trimEnd()
                    append(renderInline(cleanedSeg, ctx))
                    if (sIdx < inlineSegments.lastIndex) {
                        append(if (hardBreak) "<br>" else " ")
                    }
                }
            }

            if (task != null) {
                val checked = task.groupValues[1].equals("x", ignoreCase = true)
                sb.append("<li class=\"task\"><div class=\"task-row\">")
                    .append(if (checked) "<span class=\"cb cb-on\" aria-label=\"Checked\">&#10003;</span>" else "<span class=\"cb\" aria-label=\"Unchecked\"></span>")
                    .append("<span>").append(joinedHead).append("</span></div>")
            } else {
                sb.append("<li>").append(joinedHead)
            }

            if (subBlockLines.isNotEmpty()) {
                val dedented = dedentLines(subBlockLines)
                if (listDepth < MAX_LIST_DEPTH) {
                    sb.append('\n').append(renderBlocks(dedented, ctx, blockDepth, listDepth + 1))
                } else {
                    for (sub in dedented) {
                        val t = sub.trim()
                        if (t.isNotEmpty()) sb.append(' ').append(renderInline(t, ctx))
                    }
                }
            }
            sb.append("</li>\n")
        }

        sb.append(if (ordered) "</ol>\n" else "</ul>\n")
        return sb.toString() to i
    }

    private fun splitTableRow(line: String): List<String> {
        var trimmed = line.trim().removePrefix("|")
        if (trimmed.endsWith("|") && !trimmed.endsWith("\\|")) {
            trimmed = trimmed.dropLast(1)
        }
        val cells = ArrayList<String>()
        val cur = StringBuilder()
        var i = 0
        while (i < trimmed.length) {
            if (trimmed[i] == '\\' && i + 1 < trimmed.length && trimmed[i + 1] == '|') {
                cur.append('|')
                i += 2
            } else if (trimmed[i] == '|') {
                cells.add(cur.toString().trim())
                cur.setLength(0)
                i++
            } else {
                cur.append(trimmed[i])
                i++
            }
        }
        cells.add(cur.toString().trim())
        return cells
    }

    private fun renderCodeBlock(code: String, lang: String): String {
        val sb = StringBuilder(code.length + 256)
        sb.append("<div class=\"code-block\"><div class=\"code-header\">")
        sb.append("<span class=\"code-lang\">").append(escapeHtml(lang.ifEmpty { "text" })).append("</span>")
        sb.append("<button type=\"button\" class=\"copy-btn\" aria-label=\"Copy code\">")
            .append(COPY_ICON_SVG).append(CHECK_ICON_SVG).append("<span class=\"copy-label\">Copy</span></button>")
        sb.append("</div>")
        val highlighted = if (code.length <= MAX_HIGHLIGHT_CHARS && lang.isNotEmpty()) {
            highlightCode(code, lang)
        } else {
            escapeHtml(code)
        }
        sb.append("<pre><code>").append(highlighted).append("</code></pre></div>\n")
        return sb.toString()
    }

    private fun highlightCode(code: String, rawLang: String): String {
        val lang = rawLang.lowercase()
        if (lang == "diff" || lang == "patch") {
            return code.split('\n').joinToString("\n") { line ->
                val esc = escapeHtml(line)
                when {
                    line.startsWith("+") && !line.startsWith("+++") -> "<span class=\"diff-add\">$esc</span>"
                    line.startsWith("-") && !line.startsWith("---") -> "<span class=\"diff-del\">$esc</span>"
                    line.startsWith("@@") -> "<span class=\"tok-kw\">$esc</span>"
                    else -> esc
                }
            }
        }
        if (lang == "xml" || lang == "html" || lang == "xhtml" || lang == "svg") {
            return highlightMarkup(code)
        }
        if (lang == "markdown" || lang == "md") {
            return highlightMarkdown(code)
        }
        if (lang == "ini" || lang == "properties" || lang == "conf" || lang == "env" || lang == "dotenv") {
            return highlightIni(code)
        }
        val keywords = keywordsFor(lang) ?: return escapeHtml(code)
        val hashComment = lang in setOf(
            "python", "py", "bash", "sh", "shell", "zsh", "yaml", "yml", "toml",
            "ruby", "rb", "perl", "r", "dockerfile", "docker"
        )
        val dashComment = lang == "sql"
        val slashComment = !hashComment && !dashComment && lang != "json"

        val out = StringBuilder(code.length * 2)
        val n = code.length
        var i = 0
        while (i < n) {
            val ch = code[i]
            if ((slashComment && ch == '/' && i + 1 < n && code[i + 1] == '/') ||
                (hashComment && ch == '#') ||
                (dashComment && ch == '-' && i + 1 < n && code[i + 1] == '-')
            ) {
                val start = i
                while (i < n && code[i] != '\n') i++
                out.append("<span class=\"tok-cm\">").append(escapeHtml(code.substring(start, i))).append("</span>")
                continue
            }
            if (slashComment && ch == '/' && i + 1 < n && code[i + 1] == '*') {
                val start = i
                i += 2
                while (i + 1 < n && !(code[i] == '*' && code[i + 1] == '/')) i++
                i = (i + 2).coerceAtMost(n)
                out.append("<span class=\"tok-cm\">").append(escapeHtml(code.substring(start, i))).append("</span>")
                continue
            }
            if (ch == '"' || ch == '\'' || (ch == '`' && lang in setOf("js", "javascript", "ts", "typescript", "jsx", "tsx", "go", "bash", "sh", "shell"))) {
                val quote = ch
                val start = i
                i++
                while (i < n) {
                    if (code[i] == '\\' && i + 1 < n) {
                        i += 2
                    } else if (code[i] == quote) {
                        i++
                        break
                    } else {
                        i++
                    }
                }
                val token = code.substring(start, i)
                val isJsonKey = lang == "json" && quote == '"' && nextNonSpace(code, i) == ':'
                val cls = if (isJsonKey) "tok-ty" else "tok-str"
                out.append("<span class=\"$cls\">").append(escapeHtml(token)).append("</span>")
                continue
            }
            if (ch == '@' && i + 1 < n && code[i + 1].isLetter()) {
                val start = i
                i++
                while (i < n && (code[i].isLetterOrDigit() || code[i] == '_')) i++
                out.append("<span class=\"tok-an\">").append(escapeHtml(code.substring(start, i))).append("</span>")
                continue
            }
            if (ch.isDigit() && (i == 0 || !code[i - 1].isLetterOrDigit() && code[i - 1] != '_')) {
                val start = i
                while (i < n && (code[i].isLetterOrDigit() || code[i] == '.' || code[i] == '_')) i++
                out.append("<span class=\"tok-num\">").append(escapeHtml(code.substring(start, i))).append("</span>")
                continue
            }
            if (ch.isLetter() || ch == '_') {
                val start = i
                while (i < n && (code[i].isLetterOrDigit() || code[i] == '_')) i++
                val word = code.substring(start, i)
                when {
                    word in keywords || (lang == "sql" && word.lowercase() in keywords) ->
                        out.append("<span class=\"tok-kw\">").append(escapeHtml(word)).append("</span>")
                    word.length >= 2 && word[0].isUpperCase() && word.any { it.isLowerCase() } ->
                        out.append("<span class=\"tok-ty\">").append(escapeHtml(word)).append("</span>")
                    else -> out.append(escapeHtml(word))
                }
                continue
            }
            appendEscapedChar(out, ch)
            i++
        }
        return out.toString()
    }

    private fun nextNonSpace(s: String, from: Int): Char {
        var i = from
        while (i < s.length && (s[i] == ' ' || s[i] == '\t')) i++
        return if (i < s.length) s[i] else '\u0000'
    }

    private fun highlightMarkup(code: String): String {
        val out = StringBuilder(code.length * 2)
        val n = code.length
        var i = 0
        while (i < n) {
            if (code.startsWith("<!--", i)) {
                val end = code.indexOf("-->", i + 4).let { if (it >= 0) it + 3 else n }
                out.append("<span class=\"tok-cm\">").append(escapeHtml(code.substring(i, end))).append("</span>")
                i = end
            } else if (code[i] == '<') {
                val close = code.indexOf('>', i + 1)
                if (close < 0) {
                    appendEscapedChar(out, code[i])
                    i++
                } else {
                    out.append(highlightTag(code.substring(i, close + 1)))
                    i = close + 1
                }
            } else {
                appendEscapedChar(out, code[i])
                i++
            }
        }
        return out.toString()
    }

    private fun highlightTag(tag: String): String {
        val out = StringBuilder(tag.length * 2)
        var i = 0
        val n = tag.length
        out.append("&lt;")
        i++
        if (i < n && (tag[i] == '/' || tag[i] == '!' || tag[i] == '?')) {
            appendEscapedChar(out, tag[i])
            i++
        }
        val nameStart = i
        while (i < n && !tag[i].isWhitespace() && tag[i] != '>' && tag[i] != '/') i++
        if (i > nameStart) {
            out.append("<span class=\"tok-kw\">").append(escapeHtml(tag.substring(nameStart, i))).append("</span>")
        }
        while (i < n) {
            val ch = tag[i]
            if (ch == '"' || ch == '\'') {
                val start = i
                i++
                while (i < n && tag[i] != ch) i++
                if (i < n) i++
                out.append("<span class=\"tok-str\">").append(escapeHtml(tag.substring(start, i))).append("</span>")
            } else if (ch.isLetter() || ch == ':' || ch == '-') {
                val start = i
                while (i < n && (tag[i].isLetterOrDigit() || tag[i] == ':' || tag[i] == '-' || tag[i] == '_')) i++
                out.append("<span class=\"tok-ty\">").append(escapeHtml(tag.substring(start, i))).append("</span>")
            } else {
                appendEscapedChar(out, ch)
                i++
            }
        }
        return out.toString()
    }

    private fun highlightMarkdown(code: String): String {
        val lines = code.split('\n')
        val out = StringBuilder(code.length * 2)
        var inFence = false
        for (idx in lines.indices) {
            if (idx > 0) out.append('\n')
            val line = lines[idx]
            val trimmed = line.trimStart()
            if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                inFence = !inFence
                out.append("<span class=\"tok-cm\">").append(escapeHtml(line)).append("</span>")
            } else if (inFence) {
                out.append("<span class=\"tok-str\">").append(escapeHtml(line)).append("</span>")
            } else if (trimmed.startsWith("#")) {
                out.append("<span class=\"tok-kw\">").append(escapeHtml(line)).append("</span>")
            } else if (trimmed.startsWith(">")) {
                out.append("<span class=\"tok-cm\">").append(escapeHtml(line)).append("</span>")
            } else {
                out.append(escapeHtml(line))
            }
        }
        return out.toString()
    }

    private fun highlightIni(code: String): String {
        val lines = code.split('\n')
        val out = StringBuilder(code.length * 2)
        for (idx in lines.indices) {
            if (idx > 0) out.append('\n')
            val line = lines[idx]
            val trimmed = line.trimStart()
            when {
                trimmed.startsWith("#") || trimmed.startsWith(";") -> {
                    out.append("<span class=\"tok-cm\">").append(escapeHtml(line)).append("</span>")
                }
                trimmed.startsWith("[") && trimmed.endsWith("]") -> {
                    out.append("<span class=\"tok-kw\">").append(escapeHtml(line)).append("</span>")
                }
                else -> {
                    val eq = line.indexOf('=')
                    if (eq > 0) {
                        out.append("<span class=\"tok-ty\">").append(escapeHtml(line.substring(0, eq))).append("</span>=")
                            .append("<span class=\"tok-str\">").append(escapeHtml(line.substring(eq + 1))).append("</span>")
                    } else {
                        out.append(escapeHtml(line))
                    }
                }
            }
        }
        return out.toString()
    }

    private fun keywordsFor(lang: String): Set<String>? = when (lang) {
        "kotlin", "kt", "kts" -> setOf(
            "package", "import", "class", "interface", "object", "fun", "val", "var", "data", "sealed",
            "enum", "open", "abstract", "override", "private", "protected", "public", "internal", "inline",
            "suspend", "companion", "init", "constructor", "if", "else", "when", "for", "while", "do",
            "try", "catch", "finally", "throw", "return", "break", "continue", "in", "is", "as", "by",
            "true", "false", "null", "this", "super", "lateinit", "const", "typealias"
        )
        "java" -> setOf(
            "package", "import", "class", "interface", "enum", "record", "extends", "implements", "new",
            "public", "private", "protected", "static", "final", "abstract", "synchronized", "volatile",
            "void", "boolean", "byte", "short", "int", "long", "float", "double", "char", "if", "else",
            "switch", "case", "default", "for", "while", "do", "try", "catch", "finally", "throw", "throws",
            "return", "break", "continue", "true", "false", "null", "this", "super", "instanceof"
        )
        "groovy", "gradle" -> setOf(
            "package", "import", "class", "interface", "enum", "def", "val", "var", "in", "as", "if", "else",
            "for", "while", "switch", "case", "default", "try", "catch", "finally", "return", "throw",
            "true", "false", "null", "plugins", "android", "dependencies", "implementation", "testImplementation",
            "debugImplementation", "api", "kapt", "ksp", "repositories", "buildTypes", "productFlavors", "tasks"
        )
        "js", "javascript", "ts", "typescript", "jsx", "tsx" -> setOf(
            "import", "export", "from", "default", "function", "const", "let", "var", "class", "extends",
            "implements", "interface", "type", "enum", "async", "await", "return", "if", "else", "switch",
            "case", "for", "while", "do", "try", "catch", "finally", "throw", "new", "typeof", "instanceof",
            "in", "of", "true", "false", "null", "undefined", "this", "super", "readonly", "public", "private"
        )
        "python", "py" -> setOf(
            "import", "from", "as", "def", "class", "return", "yield", "async", "await", "if", "elif",
            "else", "for", "while", "break", "continue", "pass", "try", "except", "finally", "raise",
            "with", "lambda", "and", "or", "not", "in", "is", "True", "False", "None", "self", "global", "nonlocal"
        )
        "ruby", "rb" -> setOf(
            "require", "require_relative", "include", "extend", "module", "class", "def", "end", "do",
            "if", "elsif", "else", "unless", "case", "when", "while", "until", "for", "in", "break", "next",
            "return", "yield", "begin", "rescue", "ensure", "raise", "true", "false", "nil", "self", "super",
            "attr_reader", "attr_writer", "attr_accessor", "private", "protected", "public"
        )
        "swift" -> setOf(
            "import", "class", "struct", "enum", "protocol", "extension", "func", "let", "var", "init",
            "deinit", "guard", "if", "else", "switch", "case", "default", "for", "in", "while", "repeat",
            "do", "try", "catch", "throw", "throws", "async", "await", "return", "break", "continue",
            "public", "private", "internal", "fileprivate", "open", "static", "override", "mutating",
            "true", "false", "nil", "self", "Self", "super", "as", "is"
        )
        "dart" -> setOf(
            "import", "export", "part", "library", "class", "mixin", "enum", "extension", "abstract",
            "implements", "extends", "with", "void", "var", "final", "const", "late", "required",
            "async", "await", "sync", "yield", "if", "else", "switch", "case", "default", "for", "in",
            "while", "do", "try", "on", "catch", "finally", "throw", "rethrow", "return", "break",
            "continue", "true", "false", "null", "this", "super", "is", "as", "override"
        )
        "dockerfile", "docker" -> setOf(
            "FROM", "AS", "RUN", "CMD", "LABEL", "MAINTAINER", "EXPOSE", "ENV", "ADD", "COPY",
            "ENTRYPOINT", "VOLUME", "USER", "WORKDIR", "ARG", "ONBUILD", "STOPSIGNAL", "HEALTHCHECK", "SHELL",
            "from", "as", "run", "cmd", "env", "add", "copy", "entrypoint", "workdir", "arg", "expose", "user"
        )
        "bash", "sh", "shell", "zsh" -> setOf(
            "if", "then", "else", "elif", "fi", "for", "in", "do", "done", "while", "case", "esac",
            "function", "return", "exit", "export", "local", "echo", "cd", "sudo", "chmod", "mkdir",
            "rm", "cp", "mv", "cat", "grep", "sed", "awk", "curl", "git", "adb", "true", "false"
        )
        "json" -> setOf("true", "false", "null")
        "yaml", "yml", "toml" -> setOf("true", "false", "null", "yes", "no")
        "c", "cpp", "c++", "h", "hpp", "rust", "rs", "go" -> setOf(
            "include", "define", "struct", "enum", "union", "typedef", "class", "namespace", "template",
            "fn", "func", "let", "mut", "pub", "impl", "trait", "mod", "use", "crate", "match", "package",
            "import", "var", "const", "type", "interface", "defer", "go", "chan", "select", "range",
            "int", "long", "short", "char", "float", "double", "void", "bool", "auto", "static", "extern",
            "if", "else", "switch", "case", "for", "while", "loop", "do", "return", "break", "continue",
            "true", "false", "null", "nullptr", "nil", "self", "Self", "Some", "None", "Ok", "Err"
        )
        "sql" -> setOf(
            "select", "from", "where", "insert", "into", "values", "update", "set", "delete", "create",
            "table", "alter", "drop", "index", "join", "left", "right", "inner", "outer", "on", "group",
            "order", "by", "having", "limit", "offset", "as", "and", "or", "not", "null", "is", "in",
            "distinct", "primary", "key", "foreign", "references", "default", "unique", "begin", "commit"
        )
        "css", "scss" -> setOf(
            "display", "position", "flex", "grid", "color", "background", "border", "margin", "padding",
            "width", "height", "font", "important", "none", "auto", "inherit", "solid", "relative", "absolute"
        )
        else -> null
    }

    private val doubleCodeRegex = Regex("``([^`]+(?:`[^`]+)*)``")
    private val inlineCodeRegex = Regex("`([^`]+)`")
    private val escapedCharRegex = Regex("""\\([\\`*_{}\[\]()#+\-.!~|])""")
    private val refLinkRegex = Regex("""\[([^]]+)]\[([^]]*)]""")
    private val footnoteRefRegex = Regex("""\[\^([a-zA-Z0-9_-]{1,64})]""")
    private val autoLinkRegex = Regex("""(?<![\w/])(https?://[^\s<>"'\u0000]+)""")
    private val angleLinkInMdRegex = Regex("""]\(<(https?://[^\s<>]+)>\)""")
    private val emojiShortcodeRegex = Regex(""":([a-z0-9_+-]{2,32}):""")
    private val boldItalicRegex = Regex("""\*\*\*([^*]+)\*\*\*|___([^_]+)___""")
    private val boldRegex = Regex("""\*\*([^*]+)\*\*|(?<!\w)__([^_]+)__(?!\w)""")
    private val strikeRegex = Regex("""~~([^~]+)~~""")
    private val italicRegex = Regex("""(?<!\*)\*([^*\s][^*]*?)\*(?!\*)|(?<!\w)_([^_\s][^_]*?)_(?!\w)""")
    private val placeholderRegex = Regex("\u0000(\\d+)\u0000")

    private val EMOJI_SHORTCODES = mapOf(
        "+1" to "\uD83D\uDC4D", "-1" to "\uD83D\uDC4E", "thumbsup" to "\uD83D\uDC4D", "thumbsdown" to "\uD83D\uDC4E",
        "100" to "\uD83D\uDCAF", "rocket" to "\uD83D\uDE80", "sparkles" to "\u2728", "fire" to "\uD83D\uDD25",
        "bug" to "\uD83D\uDC1B", "warning" to "\u26A0\uFE0F", "white_check_mark" to "\u2705", "check" to "\u2714\uFE0F",
        "heavy_check_mark" to "\u2714\uFE0F", "x" to "\u274C", "cross_mark" to "\u274C", "memo" to "\uD83D\uDCDD",
        "bulb" to "\uD83D\uDCA1", "lock" to "\uD83D\uDD12", "unlock" to "\uD83D\uDD13", "key" to "\uD83D\uDD11",
        "shield" to "\uD83D\uDEE1\uFE0F", "zap" to "\u26A1", "gear" to "\u2699\uFE0F", "wrench" to "\uD83D\uDD27",
        "hammer" to "\uD83D\uDD28", "package" to "\uD83D\uDCE6", "book" to "\uD83D\uDCD6", "link" to "\uD83D\uDD17",
        "pushpin" to "\uD83D\uDCCC", "star" to "\u2B50", "heart" to "\u2764\uFE0F", "tada" to "\uD83C\uDF89",
        "construction" to "\uD83D\uDEA7", "rotating_light" to "\uD83D\uDEA8", "art" to "\uD83C\uDFA8",
        "recycle" to "\u267B\uFE0F", "truck" to "\uD83D\uDE9A", "lipstick" to "\uD83D\uDC84",
        "pencil2" to "\u270F\uFE0F", "speech_balloon" to "\uD83D\uDCAC", "iphone" to "\uD83D\uDCF1",
        "globe_with_meridians" to "\uD83C\uDF10", "arrow_right" to "\u27A1\uFE0F", "arrow_left" to "\u2B05\uFE0F",
        "arrow_up" to "\u2B06\uFE0F", "arrow_down" to "\u2B07\uFE0F", "information_source" to "\u2139\uFE0F",
        "eyes" to "\uD83D\uDC40", "wave" to "\uD83D\uDC4B", "clap" to "\uD83D\uDC4F", "smile" to "\uD83D\uDE04",
        "thinking" to "\uD83E\uDD14", "sweat_smile" to "\uD83D\uDE05", "partying_face" to "\uD83E\uDD73",
        "new" to "\uD83C\uDD95", "up" to "\uD83C\uDD99", "cool" to "\uD83C\uDD92", "ok" to "\uD83C\uDD97",
        "mag" to "\uD83D\uDD0D", "bell" to "\uD83D\uDD14", "bookmark" to "\uD83D\uDD16", "clock1" to "\uD83D\uDD50",
        "hourglass" to "\u231B", "trophy" to "\uD83C\uDFC6", "computer" to "\uD83D\uDCBB"
    )

    private fun renderInline(raw: String, ctx: RenderContext): String {
        val clean = raw.replace("\u0000", "")
        if (clean.length > MAX_INLINE_LINE_CHARS) return escapeHtml(clean)
        if (!clean.contains('<')) return renderInlinePlainSegment(clean, ctx)
        // First protect inline code spans so `<script>` inside backticks stays literal escaped code.
        val codeStash = ArrayList<String>()
        fun stashCode(html: String): String {
            val idx = codeStash.size
            codeStash.add(html)
            return "\u0002$idx\u0002"
        }
        var pre = clean.replace("\u0002", "")
        pre = doubleCodeRegex.replace(pre) { m -> stashCode("<code>${escapeHtml(m.groupValues[1].trim())}</code>") }
        pre = inlineCodeRegex.replace(pre) { m -> stashCode("<code>${escapeHtml(m.groupValues[1])}</code>") }
        // Unwrap Markdown angle-bracket link destinations `[text](<https://...>)` before HTML splitting.
        pre = angleLinkInMdRegex.replace(pre) { m -> "](${m.groupValues[1]})" }

        val sanitized = sanitizeHtmlFragment(pre, ctx, openStack = null)
        if (codeStash.isEmpty()) return sanitized
        return Regex("\u0002(\\d+)\u0002").replace(sanitized) { m ->
            val idx = m.groupValues[1].toIntOrNull()
            if (idx != null && idx in codeStash.indices) codeStash[idx] else ""
        }
    }

    /**
     * Linear-time scanner for `[label](url "title")` and `![alt](url "title")` supporting
     * balanced parentheses in URLs (e.g. Wikipedia links) and optional escaped quotes for titles.
     */
    private fun replaceMarkdownLinks(
        text: String,
        isImage: Boolean,
        transform: (label: String, escapedUrl: String, escapedTitle: String?) -> String
    ): String {
        val n = text.length
        val out = StringBuilder(n)
        var i = 0
        while (i < n) {
            val bracketStart = when {
                isImage && text[i] == '!' && i + 1 < n && text[i + 1] == '[' -> i + 1
                !isImage && text[i] == '[' && (i == 0 || text[i - 1] != '!') -> i
                else -> -1
            }
            if (bracketStart < 0) {
                out.append(text[i])
                i++
                continue
            }

            var j = bracketStart + 1
            var bracketDepth = 1
            var labelEnd = -1
            while (j < n) {
                val ch = text[j]
                if (ch == '\n') break
                if (ch == '[') {
                    bracketDepth++
                    if (bracketDepth > 16) break
                } else if (ch == ']') {
                    bracketDepth--
                    if (bracketDepth == 0) {
                        labelEnd = j
                        break
                    }
                }
                j++
            }
            if (labelEnd < 0 || labelEnd + 1 >= n || text[labelEnd + 1] != '(') {
                out.append(text[i])
                i++
                continue
            }

            val label = text.substring(bracketStart + 1, labelEnd)
            if (!isImage && label.isEmpty()) {
                out.append(text[i])
                i++
                continue
            }

            var p = labelEnd + 2
            while (p < n && (text[p] == ' ' || text[p] == '\t')) p++

            val urlStart = p
            var parenDepth = 0
            var invalid = false
            while (p < n) {
                val ch = text[p]
                if (ch == '\n' || ch.isWhitespace() || text.startsWith("&quot;", p) || text.startsWith("&#39;", p)) {
                    break
                }
                if (ch == '(') {
                    parenDepth++
                    if (parenDepth > 4) {
                        invalid = true
                        break
                    }
                } else if (ch == ')') {
                    if (parenDepth == 0) break
                    parenDepth--
                }
                p++
            }
            val rawUrl = text.substring(urlStart, p)
            if (invalid || parenDepth != 0 || rawUrl.isEmpty()) {
                out.append(text[i])
                i++
                continue
            }

            while (p < n && (text[p] == ' ' || text[p] == '\t')) p++
            var rawTitle: String? = null
            if (p < n && (text.startsWith("&quot;", p) || text.startsWith("&#39;", p))) {
                val delim = if (text.startsWith("&quot;", p)) "&quot;" else "&#39;"
                p += delim.length
                val tStart = p
                val tEnd = text.indexOf(delim, tStart)
                if (tEnd < 0) {
                    out.append(text[i])
                    i++
                    continue
                }
                rawTitle = text.substring(tStart, tEnd).trim().takeIf { it.isNotEmpty() }?.take(MAX_TITLE_CHARS)
                p = tEnd + delim.length
                while (p < n && (text[p] == ' ' || text[p] == '\t')) p++
            }

            if (p >= n || text[p] != ')') {
                out.append(text[i])
                i++
                continue
            }

            out.append(transform(label, rawUrl, rawTitle))
            i = p + 1
        }
        return out.toString()
    }

    private fun renderInlinePlainSegment(raw: String, ctx: RenderContext): String {
        val clean = raw.replace("\u0000", "")
        if (clean.isEmpty()) return ""
        if (clean.length > MAX_INLINE_LINE_CHARS) return escapeHtml(clean)

        val placeholders = ArrayList<String>()
        fun stash(html: String): String {
            val idx = placeholders.size
            placeholders.add(html)
            return "\u0000$idx\u0000"
        }

        var text = escapeHtml(clean)

        text = doubleCodeRegex.replace(text) { m -> stash("<code>${m.groupValues[1].trim()}</code>") }
        text = inlineCodeRegex.replace(text) { m -> stash("<code>${m.groupValues[1]}</code>") }
        text = escapedCharRegex.replace(text) { m -> stash(m.groupValues[1]) }

        text = replaceMarkdownLinks(text, isImage = true) { rawAlt, escapedUrl, escapedTitle ->
            val alt = rawAlt.ifBlank { "image" }
            val url = safeImageUrl(decodeBasicEntities(escapedUrl))
            if (url != null) {
                val titleAttr = if (escapedTitle != null) " title=\"$escapedTitle\"" else ""
                stash("""<img src="$url" alt="$alt"$titleAttr referrerpolicy="no-referrer" loading="lazy">""")
            } else {
                stash("""<span class="ext-img-badge">$alt</span>""")
            }
        }

        text = replaceMarkdownLinks(text, isImage = false) { label, escapedUrl, escapedTitle ->
            val url = safeLinkUrl(escapedUrl)
            if (url != null) {
                val titleAttr = if (escapedTitle != null) " title=\"$escapedTitle\"" else ""
                stash("""<a href="$url"$titleAttr>$label</a>""")
            } else {
                stash("""<span class="rel-link">$label</span>""")
            }
        }

        text = footnoteRefRegex.replace(text) { m ->
            val id = m.groupValues[1]
            if (id in ctx.footnotes) {
                ctx.referencedFootnotes.add(id)
                val num = ctx.referencedFootnotes.indexOf(id) + 1
                val safeId = escapeHtml(id)
                stash("""<sup id="fnref-$safeId"><a class="fn-ref" href="#fn-$safeId">$num</a></sup>""")
            } else {
                m.value
            }
        }

        if (ctx.refLinks.isNotEmpty()) {
            text = refLinkRegex.replace(text) { m ->
                val label = m.groupValues[1]
                val refKey = m.groupValues[2].ifBlank { label }.trim().lowercase()
                val rawUrl = ctx.refLinks[refKey]
                val url = rawUrl?.let { safeLinkUrl(escapeHtml(it)) }
                if (url != null) stash("""<a href="$url">$label</a>""") else m.value
            }
        }

        // GFM autolinks — stop cleanly before escaped HTML entities (&quot;, &lt;, &gt;, &#39;)
        text = autoLinkRegex.replace(text) { m ->
            var candidate = m.groupValues[1]
            var trailing = ""
            val entityCut = listOf("&quot;", "&lt;", "&gt;", "&#39;")
                .mapNotNull { ent -> candidate.indexOf(ent).takeIf { it >= 0 } }
                .minOrNull()
            if (entityCut != null) {
                trailing = candidate.substring(entityCut)
                candidate = candidate.substring(0, entityCut)
            }
            while (candidate.isNotEmpty() && candidate.last() in ".,;:!?)") {
                if (candidate.last() == ')' && candidate.count { it == '(' } >= candidate.count { it == ')' }) break
                trailing = candidate.last() + trailing
                candidate = candidate.dropLast(1)
            }
            val safe = safeLinkUrl(candidate)
            if (safe != null) stash("""<a href="$safe">$safe</a>""") + trailing else m.value
        }

        text = emojiShortcodeRegex.replace(text) { m ->
            EMOJI_SHORTCODES[m.groupValues[1]] ?: m.value
        }

        text = boldItalicRegex.replace(text) { m ->
            val inner = m.groupValues[1].ifEmpty { m.groupValues[2] }
            "<strong><em>$inner</em></strong>"
        }
        text = boldRegex.replace(text) { m ->
            val inner = m.groupValues[1].ifEmpty { m.groupValues[2] }
            "<strong>$inner</strong>"
        }
        text = strikeRegex.replace(text) { m -> "<del>${m.groupValues[1]}</del>" }
        text = italicRegex.replace(text) { m ->
            val inner = m.groupValues[1].ifEmpty { m.groupValues[2] }
            "<em>$inner</em>"
        }

        var out = text
        for (pass in 0 until 6) {
            if (!out.contains('\u0000')) break
            out = placeholderRegex.replace(out) { m ->
                val idx = m.groupValues[1].toIntOrNull()
                if (idx != null && idx in placeholders.indices) placeholders[idx] else ""
            }
        }
        return out
    }

    private fun stripMarkdownFormatting(raw: String): String =
        raw.replace(Regex("""`([^`]+)`"""), "$1")
            .replace(Regex("""\[([^]]+)]\((?:[^()]+|\([^()]*\))+\)"""), "$1")
            .replace(Regex("""[*_~]"""), "")
            .trim()

    private fun slugify(text: String): String {
        val sb = StringBuilder(text.length)
        var lastDash = false
        for (ch in text.lowercase()) {
            when {
                ch.isLetterOrDigit() -> {
                    sb.append(ch)
                    lastDash = false
                }
                ch == ' ' || ch == '-' || ch == '_' -> {
                    if (sb.isNotEmpty() && !lastDash) {
                        sb.append('-')
                        lastDash = true
                    }
                }
            }
        }
        return sb.toString().trimEnd('-').ifEmpty { "section" }
    }

    private fun safeImageUrl(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        val lower = trimmed.lowercase()
        val allowed = lower.startsWith("https://") ||
            lower.startsWith("data:image/png;base64,") ||
            lower.startsWith("data:image/jpeg;base64,") ||
            lower.startsWith("data:image/gif;base64,") ||
            lower.startsWith("data:image/webp;base64,")
        return if (allowed) escapeHtml(trimmed) else null
    }

    private fun safeLinkUrl(escapedUrl: String): String? {
        val unescaped = escapedUrl.replace("&amp;", "&").trim()
        val lower = unescaped.lowercase()
        val allowed = lower.startsWith("https://") || lower.startsWith("http://") || lower.startsWith("#")
        return if (allowed) escapeHtml(unescaped) else null
    }

    private fun appendEscapedChar(sb: StringBuilder, ch: Char) {
        when (ch) {
            '&' -> sb.append("&amp;")
            '<' -> sb.append("&lt;")
            '>' -> sb.append("&gt;")
            '"' -> sb.append("&quot;")
            '\'' -> sb.append("&#39;")
            else -> sb.append(ch)
        }
    }

    private fun escapeHtml(text: String): String = buildString(text.length) {
        for (ch in text) appendEscapedChar(this, ch)
    }

    private fun buildHtmlDocument(
        title: String,
        isDark: Boolean,
        nonce: String,
        headerHtml: String,
        frontmatterHtml: String,
        bodyHtml: String,
        footnotesHtml: String
    ): String {
        val bg = if (isDark) "#0d1117" else "#ffffff"
        val fg = if (isDark) "#e6edf3" else "#1f2328"
        val muted = if (isDark) "#8b949e" else "#656d76"
        val surface = if (isDark) "#161b22" else "#f6f8fa"
        val surfaceAlt = if (isDark) "#1c2128" else "#eef1f5"
        val border = if (isDark) "#30363d" else "#d0d7de"
        val link = if (isDark) "#58a6ff" else "#0969da"
        val accent = if (isDark) "#ff8c42" else "#d95b16"

        val noteColor = if (isDark) "#58a6ff" else "#0969da"
        val tipColor = if (isDark) "#3fb950" else "#1a7f37"
        val impColor = if (isDark) "#a371f7" else "#8250df"
        val warnColor = if (isDark) "#d29922" else "#9a6700"
        val cautColor = if (isDark) "#f85149" else "#cf222e"

        val tokKw = if (isDark) "#ff7b72" else "#cf222e"
        val tokStr = if (isDark) "#a5d6ff" else "#0a3069"
        val tokCm = if (isDark) "#8b949e" else "#6e7781"
        val tokNum = if (isDark) "#79c0ff" else "#0550ae"
        val tokTy = if (isDark) "#ffa657" else "#953800"
        val tokAn = if (isDark) "#d2a8ff" else "#8250df"
        val diffAddBg = if (isDark) "rgba(46,160,67,0.18)" else "#dafbe1"
        val diffAddFg = if (isDark) "#aff5b4" else "#116329"
        val diffDelBg = if (isDark) "rgba(248,81,73,0.18)" else "#ffebe9"
        val diffDelFg = if (isDark) "#ffdcd7" else "#82071e"

        return """<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'; img-src https: data:; script-src 'nonce-$nonce'; form-action 'none';">
<title>${escapeHtml(title)}</title>
<style>
  :root { color-scheme: ${if (isDark) "dark" else "light"}; }
  html { scroll-behavior: smooth; }
  * { box-sizing: border-box; }
  body {
    margin: 0;
    padding: 0 16px 56px;
    background: $bg;
    color: $fg;
    font: 15.5px/1.65 -apple-system, BlinkMacSystemFont, "Segoe UI", "Noto Sans", Helvetica, Arial, sans-serif;
    word-wrap: break-word;
    -webkit-font-smoothing: antialiased;
  }
  main { max-width: 820px; margin: 0 auto; }
  .align-center { text-align: center; }
  .align-right { text-align: right; }
  .align-left { text-align: left; }
  .doc-bar {
    position: sticky;
    top: 0;
    z-index: 10;
    background: $bg;
    border-bottom: 1px solid $border;
    margin: 0 -16px 20px;
    padding: 12px 16px;
  }
  .doc-meta {
    display: flex;
    align-items: baseline;
    justify-content: space-between;
    gap: 12px;
    flex-wrap: wrap;
  }
  .doc-name { font-weight: 600; font-size: 14px; color: $fg; }
  .doc-stats { font-size: 12px; color: $muted; }
  .toc { margin-top: 8px; }
  .toc > summary {
    display: inline-flex;
    align-items: center;
    gap: 6px;
    cursor: pointer;
    font-size: 13px;
    font-weight: 500;
    color: $muted;
    background: $surface;
    border: 1px solid $border;
    border-radius: 8px;
    padding: 5px 10px;
    list-style: none;
  }
  .toc > summary::-webkit-details-marker { display: none; }
  .toc-list {
    margin-top: 8px;
    max-height: 260px;
    overflow-y: auto;
    background: $surface;
    border: 1px solid $border;
    border-radius: 10px;
    padding: 6px 4px;
    display: flex;
    flex-direction: column;
  }
  .toc-list a {
    color: $fg;
    font-size: 13.5px;
    padding: 5px 10px;
    border-radius: 6px;
    text-decoration: none;
  }
  .toc-list a:hover { background: $surfaceAlt; color: $link; }
  .frontmatter {
    margin: 0 0 20px;
    border: 1px solid $border;
    border-radius: 10px;
    overflow: hidden;
    background: $surface;
  }
  .frontmatter table { margin: 0; border: 0; width: 100%; }
  .frontmatter th, .frontmatter td { font-size: 13px; padding: 6px 12px; border: 0; border-bottom: 1px solid $border; }
  .frontmatter tr:last-child th, .frontmatter tr:last-child td { border-bottom: 0; }
  .frontmatter th { color: $muted; width: 1%; white-space: nowrap; font-weight: 600; }
  h1, h2, h3, h4, h5, h6 {
    margin: 1.5em 0 0.6em;
    font-weight: 600;
    line-height: 1.28;
    scroll-margin-top: 76px;
  }
  h1 { font-size: 1.85em; padding-bottom: 0.3em; border-bottom: 1px solid $border; }
  h2 { font-size: 1.42em; padding-bottom: 0.28em; border-bottom: 1px solid $border; }
  h3 { font-size: 1.2em; }
  h4 { font-size: 1.05em; }
  h5 { font-size: 0.92em; }
  h6 { font-size: 0.85em; color: $muted; }
  .align-center h1, .align-center h2 { border-bottom: 0; padding-bottom: 0; margin-top: 0.5em; }
  .anchor {
    margin-left: 6px;
    color: $muted;
    opacity: 0.45;
    font-weight: 400;
    text-decoration: none;
    font-size: 0.85em;
  }
  .anchor:hover { opacity: 1; color: $link; }
  p { margin: 0 0 1em; }
  a { color: $link; text-decoration: none; }
  a:hover { text-decoration: underline; }
  .rel-link { color: $fg; font-weight: 500; text-decoration: underline dotted $muted; }
  code {
    font-family: ui-monospace, SFMono-Regular, "SF Mono", Menlo, Consolas, monospace;
    font-size: 0.86em;
    background: $surface;
    border: 1px solid $border;
    border-radius: 6px;
    padding: 0.14em 0.4em;
  }
  .code-block {
    position: relative;
    margin: 1em 0;
    background: $surface;
    border: 1px solid $border;
    border-radius: 10px;
    overflow: hidden;
  }
  .code-header {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 8px;
    background: $surfaceAlt;
    border-bottom: 1px solid $border;
    padding: 5px 10px 5px 12px;
  }
  .code-lang {
    font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
    font-size: 11.5px;
    color: $muted;
    text-transform: lowercase;
  }
  .copy-btn {
    display: inline-flex;
    align-items: center;
    gap: 5px;
    border: 1px solid $border;
    border-radius: 6px;
    background: $surface;
    color: $muted;
    font: 500 12px/1 -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
    padding: 5px 9px;
    cursor: pointer;
    -webkit-tap-highlight-color: transparent;
  }
  .copy-btn:active { opacity: 0.78; }
  .copy-btn .ic-check { display: none; }
  .copy-btn.copied { color: $tipColor; border-color: $tipColor; }
  .copy-btn.copied .ic-copy { display: none; }
  .copy-btn.copied .ic-check { display: inline-block; }
  pre {
    margin: 0;
    padding: 14px 16px;
    overflow-x: auto;
    line-height: 1.52;
  }
  pre code { background: none; border: 0; padding: 0; font-size: 13.5px; }
  .tok-kw { color: $tokKw; }
  .tok-str { color: $tokStr; }
  .tok-cm { color: $tokCm; font-style: italic; }
  .tok-num { color: $tokNum; }
  .tok-ty { color: $tokTy; }
  .tok-an { color: $tokAn; }
  .diff-add { display: inline-block; width: 100%; background: $diffAddBg; color: $diffAddFg; }
  .diff-del { display: inline-block; width: 100%; background: $diffDelBg; color: $diffDelFg; }
  blockquote {
    margin: 1em 0;
    padding: 0.25em 1em;
    border-left: 3.5px solid $border;
    color: $muted;
  }
  blockquote > :last-child { margin-bottom: 0; }
  .md-alert {
    margin: 1em 0;
    padding: 10px 14px;
    border-left: 4px solid $border;
    border-radius: 0 8px 8px 0;
    background: $surface;
  }
  .md-alert > :last-child { margin-bottom: 0; }
  .md-alert-title {
    display: flex;
    align-items: center;
    gap: 8px;
    font-weight: 600;
    font-size: 14px;
    margin: 0 0 6px;
  }
  .alert-note { border-left-color: $noteColor; }
  .alert-note .md-alert-title { color: $noteColor; }
  .alert-tip { border-left-color: $tipColor; }
  .alert-tip .md-alert-title { color: $tipColor; }
  .alert-important { border-left-color: $impColor; }
  .alert-important .md-alert-title { color: $impColor; }
  .alert-warning { border-left-color: $warnColor; }
  .alert-warning .md-alert-title { color: $warnColor; }
  .alert-caution { border-left-color: $cautColor; }
  .alert-caution .md-alert-title { color: $cautColor; }
  .md-details {
    margin: 1em 0;
    padding: 10px 14px;
    background: $surface;
    border: 1px solid $border;
    border-radius: 10px;
  }
  .md-details > summary { cursor: pointer; font-weight: 600; color: $fg; }
  .md-details[open] > summary { margin-bottom: 10px; padding-bottom: 8px; border-bottom: 1px solid $border; }
  ul, ol { padding-left: 1.65em; margin: 0 0 1em; }
  li { margin: 0.28em 0; }
  li > p:last-child { margin-bottom: 0; }
  li > .code-block, li > blockquote, li > .md-alert { margin: 0.55em 0; }
  li > ul, li > ol { margin-top: 0.25em; margin-bottom: 0.25em; }
  abbr[title] { text-decoration: underline dotted; cursor: help; }
  li.task { list-style: none; margin-left: -1.55em; }
  .task-row { display: flex; align-items: flex-start; gap: 8px; }
  li.task > ul, li.task > ol { padding-left: 1.75em; }
  .cb {
    flex: none;
    width: 16px;
    height: 16px;
    margin-top: 4px;
    border: 1.5px solid $border;
    border-radius: 4px;
    display: inline-flex;
    align-items: center;
    justify-content: center;
    font-size: 11px;
    line-height: 1;
  }
  .cb-on { background: $accent; border-color: $accent; color: #fff; font-weight: 700; }
  hr { border: 0; height: 2px; background: $border; margin: 1.6em 0; }
  .table-wrap { width: 100%; overflow-x: auto; margin: 1em 0; }
  table { border-collapse: collapse; width: 100%; }
  th, td { border: 1px solid $border; padding: 8px 13px; }
  th { background: $surface; font-weight: 600; }
  tbody tr:nth-child(even) { background: $surface; }
  kbd {
    display: inline-block;
    padding: 2px 6px;
    font: 12px/1.1 ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
    color: $fg;
    background: $surface;
    border: 1px solid $border;
    border-bottom-width: 2px;
    border-radius: 6px;
  }
  mark { background: rgba(255, 193, 7, 0.32); color: $fg; padding: 0 3px; border-radius: 4px; }
  img { max-width: 100%; height: auto; border-radius: 6px; vertical-align: middle; }
  .ext-img-badge {
    display: inline-block;
    font-size: 12px;
    color: $muted;
    background: $surface;
    border: 1px dashed $border;
    border-radius: 6px;
    padding: 2px 8px;
    margin: 2px;
  }
  .footnotes { margin-top: 2em; font-size: 13.5px; color: $muted; }
  .footnotes li { scroll-margin-top: 76px; }
  .fn-ref, .fn-back { color: $link; text-decoration: none; font-weight: 600; }
  @media print {
    .doc-bar, .copy-btn { display: none; }
  }
</style>
</head>
<body>
<main>
$headerHtml$frontmatterHtml$bodyHtml$footnotesHtml</main>
<script nonce="$nonce">
(function () {
  function copyText(text) {
    if (navigator.clipboard && navigator.clipboard.writeText) {
      return navigator.clipboard.writeText(text).catch(function () { return fallbackCopy(text); });
    }
    return fallbackCopy(text);
  }
  function fallbackCopy(text) {
    try {
      var ta = document.createElement("textarea");
      ta.value = text;
      ta.setAttribute("readonly", "");
      ta.style.position = "fixed";
      ta.style.opacity = "0";
      document.body.appendChild(ta);
      ta.select();
      var ok = document.execCommand("copy");
      document.body.removeChild(ta);
      return ok ? Promise.resolve() : Promise.reject();
    } catch (e) {
      return Promise.reject(e);
    }
  }
  document.addEventListener("click", function (ev) {
    var btn = ev.target && ev.target.closest ? ev.target.closest(".copy-btn") : null;
    if (!btn) return;
    var block = btn.closest(".code-block");
    var code = block && block.querySelector("pre code");
    if (!code) return;
    var label = btn.querySelector(".copy-label");
    copyText(code.textContent || "").then(function () {
      btn.classList.add("copied");
      if (label) label.textContent = "Copied";
      clearTimeout(btn._t);
      btn._t = setTimeout(function () {
        btn.classList.remove("copied");
        if (label) label.textContent = "Copy";
      }, 1800);
    }).catch(function () {});
  });
  var toc = document.querySelector(".toc");
  if (toc) {
    toc.addEventListener("click", function (ev) {
      if (ev.target && ev.target.tagName === "A") toc.removeAttribute("open");
    });
  }
})();
</script>
</body>
</html>"""
    }
}
