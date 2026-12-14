package org.modafox.browser.browser.localfile

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream

internal enum class LocalFileKind(val defaultMimeType: String) {
    PDF("application/pdf"),
    HTML("text/html"),
    XHTML("application/xhtml+xml"),
    MARKDOWN("text/markdown"),
    SVG("image/svg+xml"),
    XML("application/xml"),
    JSON("application/json")
}

internal data class LocalFileRequest(
    val uri: Uri,
    val kind: LocalFileKind,
    val displayName: String,
    val mimeType: String
)

sealed class LocalFilePayload {
    abstract val displayName: String

    data class DirectUri(
        val uri: String,
        override val displayName: String,
        val isContentUri: Boolean
    ) : LocalFilePayload()

    data class SandboxedData(
        val bytes: ByteArray,
        val mimeType: String,
        override val displayName: String
    ) : LocalFilePayload()
}

internal object LocalFileViewer {
    private const val MAX_DOCUMENT_BYTES = 5 * 1024 * 1024 // 5 MB (safe Base64 IPC cap)
    private const val MAX_MARKDOWN_BYTES = 2 * 1024 * 1024 // 2 MB
    private const val MAX_DISPLAY_NAME_CHARS = 80

    fun extractRequest(context: Context, intent: Intent?, trustedInternal: Boolean = false): LocalFileRequest? {
        if (intent?.action != Intent.ACTION_VIEW) return null
        val uri = intent.data ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "content" && scheme != "file") return null
        if (isBlockedUri(context, uri, scheme, trustedInternal)) return null

        val displayName = resolveDisplayName(context, uri, scheme)
        val intentMime = intent.type?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        val resolverMime = if (scheme == "content") {
            runCatching { context.contentResolver.getType(uri) }.getOrNull()
                ?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        } else ""
        val kind = resolveKind(displayName, intentMime, resolverMime) ?: return null
        return LocalFileRequest(
            uri = uri,
            kind = kind,
            displayName = displayName.ifBlank { defaultNameFor(kind) },
            mimeType = kind.defaultMimeType
        )
    }

    fun prepare(context: Context, request: LocalFileRequest, isDark: Boolean): LocalFilePayload? {
        val scheme = request.uri.scheme?.lowercase() ?: return null
        if (request.kind == LocalFileKind.PDF) {
            if (scheme == "content") {
                // Rely on transient FLAG_GRANT_READ_URI_PERMISSION; do not persist to avoid exhausting SAF quota.
                return LocalFilePayload.DirectUri(
                    uri = request.uri.toString(),
                    displayName = request.displayName,
                    isContentUri = true
                )
            }
            val canonicalFile = resolveAllowedPublicFile(context, request.uri.path) ?: return null
            if (!canonicalFile.isFile || !canonicalFile.canRead()) return null
            return LocalFilePayload.DirectUri(
                uri = Uri.fromFile(canonicalFile).toString(),
                displayName = request.displayName,
                isContentUri = false
            )
        }

        val limit = if (request.kind == LocalFileKind.MARKDOWN) MAX_MARKDOWN_BYTES else MAX_DOCUMENT_BYTES
        val bytes = readBytes(context, request.uri, scheme, limit) ?: return null

        return when (request.kind) {
            LocalFileKind.MARKDOWN -> {
                val text = bytes.toString(Charsets.UTF_8)
                val html = MarkdownRenderer.render(request.displayName, text, isDark)
                LocalFilePayload.SandboxedData(
                    bytes = html.toByteArray(Charsets.UTF_8),
                    mimeType = "text/html",
                    displayName = request.displayName
                )
            }
            else -> LocalFilePayload.SandboxedData(
                bytes = bytes,
                mimeType = request.mimeType,
                displayName = request.displayName
            )
        }
    }

    private fun isBlockedUri(context: Context, uri: Uri, scheme: String, trustedInternal: Boolean): Boolean {
        if (scheme == "file") {
            return resolveAllowedPublicFile(context, uri.path) == null
        }
        val ownAuthority = "${context.packageName}.fileprovider"
        if (uri.authority.equals(ownAuthority, ignoreCase = true)) {
            val decodedPath = Uri.decode(uri.path.orEmpty()).lowercase()
            if (decodedPath.contains("..") ||
                decodedPath.contains("/data/data/") ||
                decodedPath.contains("/data/user/") ||
                decodedPath.contains("/data_mirror/")
            ) {
                return true
            }
            // Only allow own FileProvider URIs for the public /downloads/ alias (or trusted internal intents).
            val isPublicDownloadAlias = decodedPath.startsWith("/downloads/")
            if (!trustedInternal && !isPublicDownloadAlias) return true
            if (decodedPath.startsWith("/download_logs/") ||
                decodedPath.startsWith("/apk_updates/") ||
                decodedPath.startsWith("/camera_uploads/")
            ) {
                return true
            }
        }
        return false
    }

    private fun resolveAllowedPublicFile(context: Context, rawPath: String?): File? {
        if (rawPath.isNullOrBlank()) return null
        val canonicalFile = runCatching { File(rawPath).canonicalFile }.getOrNull() ?: return null
        val canonical = canonicalFile.path
        val pkg = context.packageName

        // Strict allowlist: only files inside public shared external storage.
        val allowedRoots = buildList {
            runCatching { Environment.getExternalStorageDirectory().canonicalPath }.getOrNull()?.let(::add)
            add("/storage/emulated")
        }.distinct()
        val inAllowedRoot = allowedRoots.any { root -> canonical.startsWith("$root/") }
        if (!inAllowedRoot) return null

        // Exclude app-private external directories and private data roots even if symlinked.
        val blockedFragments = listOf(
            "/android/data/$pkg",
            "/android/obb/$pkg",
            "/android/media/$pkg"
        )
        val lower = canonical.lowercase()
        if (blockedFragments.any { lower.contains(it) }) return null
        val privateRoots = listOfNotNull(
            runCatching { File(context.applicationInfo.dataDir).canonicalPath }.getOrNull(),
            runCatching { context.filesDir.canonicalPath }.getOrNull(),
            runCatching { context.cacheDir.canonicalPath }.getOrNull()
        )
        if (privateRoots.any { root -> canonical == root || canonical.startsWith("$root/") }) return null
        return canonicalFile
    }

    private fun resolveDisplayName(context: Context, uri: Uri, scheme: String): String {
        if (scheme == "content") {
            val queried = runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }.getOrNull()?.trim()
            if (!queried.isNullOrEmpty()) return sanitizeFileName(queried)
        }
        val segment = uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':')?.trim().orEmpty()
        return sanitizeFileName(segment)
    }

    private fun sanitizeFileName(name: String): String {
        val cleaned = buildString(name.length) {
            var prevSpace = false
            for (ch in name) {
                val isBidiOrInvisible = ch in '\u200B'..'\u200F' ||
                    ch in '\u202A'..'\u202E' ||
                    ch in '\u2066'..'\u2069' ||
                    ch == '\u061C' ||
                    ch == '\uFEFF'
                if (ch.isISOControl() || isBidiOrInvisible) continue
                val mapped = when (ch) {
                    '/', '\\' -> '_'
                    else -> if (ch.isWhitespace()) ' ' else ch
                }
                if (mapped == ' ') {
                    if (!prevSpace && isNotEmpty()) append(' ')
                    prevSpace = true
                } else {
                    append(mapped)
                    prevSpace = false
                }
                if (length >= MAX_DISPLAY_NAME_CHARS) break
            }
        }.trim()
        return cleaned
    }

    private fun defaultNameFor(kind: LocalFileKind): String = when (kind) {
        LocalFileKind.PDF -> "document.pdf"
        LocalFileKind.HTML -> "page.html"
        LocalFileKind.XHTML -> "page.xhtml"
        LocalFileKind.MARKDOWN -> "document.md"
        LocalFileKind.SVG -> "image.svg"
        LocalFileKind.XML -> "document.xml"
        LocalFileKind.JSON -> "document.json"
    }

    private fun resolveKind(displayName: String, intentMime: String, resolverMime: String): LocalFileKind? {
        val ext = displayName.substringAfterLast('.', "").lowercase()
        // Check Markdown extension first so file managers labeling .md as text/plain or octet-stream render nicely.
        if (ext == "md" || ext == "markdown") return LocalFileKind.MARKDOWN

        fun kindForMime(mime: String): LocalFileKind? = when (mime) {
            "application/pdf" -> LocalFileKind.PDF
            "text/html" -> LocalFileKind.HTML
            "application/xhtml+xml" -> LocalFileKind.XHTML
            "text/markdown", "text/x-markdown" -> LocalFileKind.MARKDOWN
            "image/svg+xml" -> LocalFileKind.SVG
            "application/xml", "text/xml" -> LocalFileKind.XML
            "application/json", "text/json" -> LocalFileKind.JSON
            else -> null
        }

        kindForMime(intentMime)?.let { return it }
        kindForMime(resolverMime)?.let { return it }

        return when (ext) {
            "pdf" -> LocalFileKind.PDF
            "html", "htm" -> LocalFileKind.HTML
            "xhtml" -> LocalFileKind.XHTML
            "svg" -> LocalFileKind.SVG
            "xml" -> LocalFileKind.XML
            "json" -> LocalFileKind.JSON
            else -> null
        }
    }

    private fun readBytes(context: Context, uri: Uri, scheme: String, maxBytes: Int): ByteArray? = runCatching {
        val stream: InputStream = if (scheme == "content") {
            context.contentResolver.openInputStream(uri) ?: return@runCatching null
        } else {
            val file = resolveAllowedPublicFile(context, uri.path) ?: return@runCatching null
            if (!file.isFile || !file.canRead()) return@runCatching null
            file.inputStream()
        }
        stream.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                total += read
                if (total > maxBytes) return@runCatching null
                out.write(buf, 0, read)
            }
            out.toByteArray()
        }
    }.getOrNull()
}
