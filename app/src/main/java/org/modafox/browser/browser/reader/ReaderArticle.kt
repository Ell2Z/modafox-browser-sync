package org.modafox.browser.browser.reader

import android.content.Context
import android.text.TextUtils
import org.json.JSONObject
import org.modafox.browser.R
import java.security.SecureRandom
import java.text.DateFormat
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.Base64
import java.util.Date

data class ReaderArticle(
    val pageUrl: String,
    val title: String,
    val byline: String,
    val siteName: String,
    val publishedTime: String,
    val lang: String,
    val dir: String,
    val minutes: Int,
    val content: String
) {
    companion object {
        fun parse(pageUrl: String, raw: String?): ReaderArticle? {
            val json = runCatching { JSONObject(raw ?: return null) }.getOrNull() ?: return null
            val content = json.optString("content").takeIf { it.isNotBlank() } ?: return null
            return ReaderArticle(
                pageUrl = pageUrl,
                title = json.optString("title").trim(),
                byline = json.optString("byline").trim(),
                siteName = json.optString("siteName").trim(),
                publishedTime = json.optString("publishedTime").trim(),
                lang = json.optString("lang").trim(),
                dir = json.optString("dir").trim().lowercase().takeIf { it == "rtl" || it == "ltr" }.orEmpty(),
                minutes = json.optInt("minutes", 0),
                content = content
            )
        }
    }
}

private val ReaderNonceRng = SecureRandom()

private fun generateReaderNonce(): String {
    val bytes = ByteArray(18)
    ReaderNonceRng.nextBytes(bytes)
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
}

private val READER_DROP_SUBTREE_TAGS = setOf(
    "script", "style", "iframe", "object", "embed", "applet", "noscript", "template", "svg", "math"
)

private val READER_ALLOWED_TAGS = setOf(
    "p", "br", "hr", "div", "span", "article", "section", "aside", "header", "footer", "main",
    "h1", "h2", "h3", "h4", "h5", "h6",
    "ul", "ol", "li", "dl", "dt", "dd",
    "blockquote", "pre", "code", "kbd", "samp", "var",
    "a", "strong", "b", "em", "i", "u", "s", "del", "ins", "mark", "small", "sub", "sup",
    "abbr", "cite", "dfn", "q", "time", "ruby", "rt", "rp", "wbr",
    "figure", "figcaption", "picture", "source", "img", "video", "audio",
    "table", "caption", "colgroup", "col", "thead", "tbody", "tfoot", "tr", "th", "td",
    "details", "summary"
)

private val READER_VOID_TAGS = setOf("br", "hr", "img", "source", "wbr", "col")

private val READER_SAFE_DATA_IMG = Regex("^data:image/(?:png|jpe?g|gif|webp|avif);base64,[A-Za-z0-9+/=\\s]+$", RegexOption.IGNORE_CASE)
private val READER_SAFE_ID = Regex("^[A-Za-z0-9_.:-]{1,128}$")
private val READER_SAFE_INT = Regex("^[0-9]{1,5}$")

private fun sanitizeReaderUrl(raw: String, allowDataImage: Boolean): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    val normalized = trimmed.replace(Regex("[\\u0000-\\u001F\\u007F]"), "")
    val lower = normalized.lowercase()
    return when {
        lower.startsWith("https://") || lower.startsWith("http://") -> normalized
        !allowDataImage && (lower.startsWith("#") || lower.startsWith("mailto:")) -> normalized
        allowDataImage && READER_SAFE_DATA_IMG.matches(normalized) -> normalized
        else -> null
    }
}

private fun parseReaderTagAt(input: String, start: Int): ReaderParsedTag? {
    val n = input.length
    var i = start + 1
    if (i >= n) return null
    val isClosing = input[i] == '/'
    if (isClosing) i++
    val nameStart = i
    while (i < n && (input[i].isLetterOrDigit() || input[i] == '-' || input[i] == ':')) i++
    if (i == nameStart) return null
    val name = input.substring(nameStart, i).lowercase()
    val attrs = LinkedHashMap<String, String>()
    var selfClosing = false
    while (i < n) {
        while (i < n && input[i].isWhitespace()) i++
        if (i >= n) return null
        if (input[i] == '>') return ReaderParsedTag(i + 1, isClosing, name, attrs, selfClosing)
        if (input[i] == '/' && i + 1 < n && input[i + 1] == '>') {
            return ReaderParsedTag(i + 2, isClosing, name, attrs, true)
        }
        val attrStart = i
        while (i < n && !input[i].isWhitespace() && input[i] != '=' && input[i] != '>' && input[i] != '/') i++
        if (i == attrStart) {
            i++
            continue
        }
        val attrName = input.substring(attrStart, i).lowercase()
        while (i < n && input[i].isWhitespace()) i++
        var attrVal = ""
        if (i < n && input[i] == '=') {
            i++
            while (i < n && input[i].isWhitespace()) i++
            if (i < n && (input[i] == '"' || input[i] == '\'')) {
                val quote = input[i++]
                val valStart = i
                while (i < n && input[i] != quote) i++
                attrVal = input.substring(valStart, i)
                if (i < n) i++
            } else {
                val valStart = i
                while (i < n && !input[i].isWhitespace() && input[i] != '>') i++
                attrVal = input.substring(valStart, i)
            }
        }
        if (attrs.size < 24 && attrName !in attrs) attrs[attrName] = attrVal
    }
    return null
}

private data class ReaderParsedTag(
    val nextIndex: Int,
    val isClosing: Boolean,
    val name: String,
    val attrs: Map<String, String>,
    val selfClosing: Boolean
)

/**
 * Strict linear-time allowlist HTML sanitizer for Readability output.
 * Strips script/style/iframe/object/embed/form/meta/base tags and rebuilds
 * only allowlisted content elements with validated attributes.
 */
internal fun sanitizeReaderHtml(input: String): String {
    val out = StringBuilder(input.length + 64)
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
            out.append(input, start, i)
            continue
        }
        val parsed = parseReaderTagAt(input, i)
        if (parsed == null) {
            out.append("&lt;")
            i++
            continue
        }
        val tag = parsed.name
        if (!parsed.isClosing && tag in READER_DROP_SUBTREE_TAGS) {
            if (parsed.selfClosing) {
                i = parsed.nextIndex
            } else {
                val closeToken = "</$tag"
                val closePos = input.indexOf(closeToken, parsed.nextIndex, ignoreCase = true)
                i = if (closePos >= 0) {
                    val gt = input.indexOf('>', closePos + closeToken.length)
                    if (gt >= 0) gt + 1 else n
                } else {
                    n
                }
            }
            continue
        }
        if (tag !in READER_ALLOWED_TAGS) {
            i = parsed.nextIndex
            continue
        }
        if (parsed.isClosing) {
            if (tag !in READER_VOID_TAGS) out.append("</").append(tag).append('>')
            i = parsed.nextIndex
            continue
        }
        out.append('<').append(tag)
        val attrs = parsed.attrs
        attrs["id"]?.trim()?.takeIf { READER_SAFE_ID.matches(it) }?.let {
            out.append(" id=\"").append(TextUtils.htmlEncode(it)).append('"')
        }
        attrs["dir"]?.trim()?.lowercase()?.takeIf { it == "ltr" || it == "rtl" || it == "auto" }?.let {
            out.append(" dir=\"").append(it).append('"')
        }
        attrs["lang"]?.trim()?.takeIf { it.length <= 32 && it.all { ch -> ch.isLetterOrDigit() || ch == '-' } }?.let {
            out.append(" lang=\"").append(it).append('"')
        }
        attrs["title"]?.trim()?.takeIf { it.isNotEmpty() }?.let {
            out.append(" title=\"").append(TextUtils.htmlEncode(it.take(240))).append('"')
        }
        when (tag) {
            "a" -> {
                attrs["href"]?.let { sanitizeReaderUrl(it, allowDataImage = false) }?.let {
                    out.append(" href=\"").append(TextUtils.htmlEncode(it)).append('"')
                }
            }
            "img" -> {
                attrs["src"]?.let { sanitizeReaderUrl(it, allowDataImage = true) }?.let {
                    out.append(" src=\"").append(TextUtils.htmlEncode(it)).append('"')
                }
                attrs["alt"]?.let { out.append(" alt=\"").append(TextUtils.htmlEncode(it.take(240))).append('"') }
                attrs["width"]?.trim()?.takeIf { READER_SAFE_INT.matches(it) }?.let { out.append(" width=\"").append(it).append('"') }
                attrs["height"]?.trim()?.takeIf { READER_SAFE_INT.matches(it) }?.let { out.append(" height=\"").append(it).append('"') }
                out.append(" loading=\"lazy\" referrerpolicy=\"no-referrer\"")
            }
            "video", "audio" -> {
                attrs["src"]?.let { sanitizeReaderUrl(it, allowDataImage = false) }?.let {
                    out.append(" src=\"").append(TextUtils.htmlEncode(it)).append('"')
                }
                if (tag == "video") {
                    attrs["poster"]?.let { sanitizeReaderUrl(it, allowDataImage = true) }?.let {
                        out.append(" poster=\"").append(TextUtils.htmlEncode(it)).append('"')
                    }
                }
                out.append(" controls")
            }
            "source" -> {
                attrs["src"]?.let { sanitizeReaderUrl(it, allowDataImage = true) }?.let {
                    out.append(" src=\"").append(TextUtils.htmlEncode(it)).append('"')
                }
                attrs["type"]?.trim()?.takeIf { it.length <= 64 && !it.contains('<') && !it.contains('"') }?.let {
                    out.append(" type=\"").append(TextUtils.htmlEncode(it)).append('"')
                }
            }
            "td", "th" -> {
                attrs["colspan"]?.trim()?.takeIf { READER_SAFE_INT.matches(it) }?.let { out.append(" colspan=\"").append(it).append('"') }
                attrs["rowspan"]?.trim()?.takeIf { READER_SAFE_INT.matches(it) }?.let { out.append(" rowspan=\"").append(it).append('"') }
            }
            "ol" -> {
                attrs["start"]?.trim()?.takeIf { READER_SAFE_INT.matches(it) }?.let { out.append(" start=\"").append(it).append('"') }
            }
            "details" -> {
                if ("open" in attrs) out.append(" open")
            }
            "time" -> {
                attrs["datetime"]?.trim()?.takeIf { it.length <= 64 }?.let {
                    out.append(" datetime=\"").append(TextUtils.htmlEncode(it)).append('"')
                }
            }
            "blockquote", "q" -> {
                attrs["cite"]?.let { sanitizeReaderUrl(it, allowDataImage = false) }?.let {
                    out.append(" cite=\"").append(TextUtils.htmlEncode(it)).append('"')
                }
            }
        }
        out.append('>')
        i = parsed.nextIndex
    }
    return out.toString()
}

private fun formatPublished(raw: String): String {
    if (raw.isBlank()) return ""
    val date = runCatching { Date.from(OffsetDateTime.parse(raw).toInstant()) }.getOrNull()
        ?: runCatching { Date.from(LocalDate.parse(raw.take(10)).atStartOfDay(ZoneId.systemDefault()).toInstant()) }.getOrNull()
        ?: return ""
    return DateFormat.getDateInstance(DateFormat.MEDIUM).format(date)
}

internal fun ReaderArticle.toHtml(context: Context, settings: ReaderSettings, appTheme: String): String {
    val nonce = generateReaderNonce()
    val host = runCatching { java.net.URL(pageUrl).host.removePrefix("www.") }.getOrDefault("")
    val site = TextUtils.htmlEncode(siteName.ifBlank { host })
    val meta = listOfNotNull(
        byline.takeIf { it.isNotBlank() && it != siteName },
        formatPublished(publishedTime).takeIf { it.isNotBlank() },
        minutes.takeIf { it > 0 }?.let { context.resources.getQuantityString(R.plurals.reader_minutes_read, it, it) }
    ).joinToString(" · ") { TextUtils.htmlEncode(it) }
    val langAttr = if (lang.isNotBlank()) " lang=\"${TextUtils.htmlEncode(lang)}\"" else ""
    val dirAttr = if (dir.isNotBlank()) " dir=\"$dir\"" else ""
    val s = settings.resolved(appTheme)
    val safeBaseUrl = JSONObject.quote(pageUrl.substringBefore('#')).replace("<", "\\u003c")
    val safeContent = sanitizeReaderHtml(content)
    return """<!DOCTYPE html>
<html$langAttr$dirAttr data-theme="${s.theme}" data-font="${s.font}" data-lh="${s.lineSpacing}" data-width="${s.width}">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src https: http: data: blob:; media-src https: http: data: blob:; style-src 'nonce-$nonce'; script-src 'nonce-$nonce'; frame-src 'none'; object-src 'none'; base-uri 'none'; form-action 'none'">
<style nonce="$nonce">
html{--bg:#ffffff;--fg:#1a1a1a;--muted:#5f6368;--link:#1a73e8;--rule:#dadce0;--code:#f1f3f4;--lh:1.7;--maxw:40em;--pad:20px;--fs:${s.fontSize}px;-webkit-text-size-adjust:100%;}
html[data-theme=sepia]{--bg:#f4ecd8;--fg:#5b4636;--muted:#8a7560;--link:#9a5b1e;--rule:#dccfb4;--code:#ebe0c8;}
html[data-theme=dark]{--bg:#121212;--fg:#e3e3e3;--muted:#a0a0a0;--link:#8ab4f8;--rule:#3a3a3a;--code:#1e1e1e;}
html[data-lh=compact]{--lh:1.45;}
html[data-lh=relaxed]{--lh:2;}
html[data-width=narrow]{--maxw:34em;--pad:32px;}
html[data-width=wide]{--maxw:none;--pad:12px;}
html,body{background:var(--bg);color:var(--fg);}
body{margin:0 auto;max-width:var(--maxw);padding:20px var(--pad) 48px;font-size:var(--fs);line-height:var(--lh);font-family:Georgia,'Noto Serif',serif;overflow-wrap:break-word;transition:background-color .2s,color .2s;}
html[data-font=sans] body{font-family:-apple-system,Roboto,'Noto Sans',sans-serif;}
.mf-site{font:600 .72em/1.4 -apple-system,Roboto,sans-serif;letter-spacing:.06em;text-transform:uppercase;color:var(--muted);margin:0 0 8px;}
.mf-title{font:700 1.55em/1.25 -apple-system,Roboto,sans-serif;margin:0 0 10px;}
.mf-meta{font:400 .8em/1.5 -apple-system,Roboto,sans-serif;color:var(--muted);margin:0 0 20px;padding-bottom:16px;border-bottom:1px solid var(--rule);}
h1,h2,h3,h4,h5,h6{font-family:-apple-system,Roboto,sans-serif;line-height:1.3;}
a{color:var(--link);}
img,video{max-width:100%;height:auto;}
img{display:block;margin:16px auto;border-radius:6px;}
pre,code{background:var(--code);border-radius:4px;font-size:.85em;}
pre{padding:12px;overflow-x:auto;}
code{padding:1px 4px;}
pre code{padding:0;}
blockquote{border-inline-start:3px solid var(--rule);margin:16px 0;padding:2px 16px;color:var(--muted);}
figure{margin:16px 0;}
figcaption{font-size:.75em;color:var(--muted);text-align:center;margin-top:4px;}
table{border-collapse:collapse;display:block;overflow-x:auto;max-width:100%;}
td,th{border:1px solid var(--rule);padding:6px 8px;}
hr{border:0;border-top:1px solid var(--rule);}
</style>
<script nonce="$nonce">
(function(){
  var d=document.documentElement;
  var baseUrl=$safeBaseUrl;
  var allowed={font:1,theme:1,lh:1,width:1};
  function apply(){
    var h=location.hash.slice(1);
    if(!h||h.indexOf('=')===-1)return;
    var y=window.scrollY,max=Math.max(1,d.scrollHeight-innerHeight),ratio=y/max;
    h.split('&').forEach(function(p){
      var kv=p.split('=');if(kv.length!==2)return;
      var k=kv[0],v=decodeURIComponent(kv[1]);
      if(k==='fs')d.style.setProperty('--fs',v+'px');
      else if(allowed[k])d.setAttribute('data-'+k,v);
    });
    if(y>0)scrollTo(0,ratio*Math.max(1,d.scrollHeight-innerHeight));
  }
  apply();
  addEventListener('hashchange',apply);
  addEventListener('DOMContentLoaded',function(){
    var t=document.querySelector('.mf-title'),h1=document.querySelector('article h1');
    if(t&&h1&&t.textContent.trim().toLowerCase()===h1.textContent.trim().toLowerCase())h1.remove();
    document.querySelectorAll('article a[target]').forEach(function(a){a.removeAttribute('target');});
    document.addEventListener('click',function(e){
      var a=e.target&&e.target.closest?e.target.closest('article a[href]'):null;
      if(!a)return;
      var href=a.getAttribute('href')||'';
      var hashIdx=href.indexOf('#');
      if(hashIdx!==-1){
        var before=href.slice(0,hashIdx),id=href.slice(hashIdx+1);
        if((!before||before===baseUrl)&&id){
          var el=document.getElementById(id)||document.getElementsByName(id)[0];
          if(el){e.preventDefault();el.scrollIntoView({behavior:'smooth'});}
        }
      }
    });
  });
})();
</script>
</head>
<body>
<header>
${if (site.isNotBlank()) "<p class=\"mf-site\">$site</p>" else ""}
${if (title.isNotBlank()) "<h1 class=\"mf-title\">${TextUtils.htmlEncode(title)}</h1>" else ""}
${if (meta.isNotBlank()) "<p class=\"mf-meta\">$meta</p>" else ""}
</header>
<article>$safeContent</article>
</body>
</html>"""
}
