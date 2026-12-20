package org.modafox.browser.downloads

import android.content.Context
import android.util.Base64
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import org.modafox.browser.util.runQuietly

internal object DownloadBlobStore {

    private const val DIR = "modafox_blobs"
    private const val DECODE_CHUNK_CHARS = 64 * 1024
    private const val COPY_BUFFER_BYTES = 256 * 1024

    private fun newFile(context: Context): File {
        val dir = File(context.cacheDir, DIR).apply { mkdirs() }
        return File.createTempFile("blob_", ".bin", dir)
    }

    private inline fun write(context: Context, block: (FileOutputStream) -> Unit): File? {
        val file = runCatching { newFile(context) }.getOrNull() ?: return null
        return try {
            FileOutputStream(file).use(block)
            file
        } catch (_: Throwable) {
            file.delete()
            null
        }
    }

    private const val MAX_BASE64_DECODED_BYTES = 50L * 1024L * 1024L
    private const val TOKEN_TTL_MS = 120_000L
    private val pendingTokens = java.util.concurrent.ConcurrentHashMap<String, Long>()

    fun issueToken(): String {
        val now = System.currentTimeMillis()
        pendingTokens.entries.removeIf { now - it.value > TOKEN_TTL_MS }
        val token = java.util.UUID.randomUUID().toString()
        pendingTokens[token] = now
        return token
    }

    fun consumeToken(token: String?): Boolean {
        if (token.isNullOrBlank()) return false
        val issuedAt = pendingTokens.remove(token) ?: return false
        return System.currentTimeMillis() - issuedAt <= TOKEN_TTL_MS
    }

    fun fromBase64(context: Context, base64: String): File? = write(context) { out ->
        var total = 0L
        val chunk = StringBuilder(DECODE_CHUNK_CHARS)
        for (ch in base64) {
            if (ch.isWhitespace()) continue
            chunk.append(ch)
            if (chunk.length == DECODE_CHUNK_CHARS) {
                val decoded = Base64.decode(chunk.toString(), Base64.DEFAULT)
                total += decoded.size
                if (total > MAX_BASE64_DECODED_BYTES) throw java.io.IOException("Blob exceeds max size")
                out.write(decoded)
                chunk.setLength(0)
            }
        }
        if (chunk.isNotEmpty()) {
            val decoded = Base64.decode(chunk.toString(), Base64.DEFAULT)
            total += decoded.size
            if (total > MAX_BASE64_DECODED_BYTES) throw java.io.IOException("Blob exceeds max size")
            out.write(decoded)
        }
    }

    fun fromBytes(context: Context, bytes: ByteArray): File? = write(context) { it.write(bytes) }

    fun fromStream(context: Context, input: InputStream): File? = write(context) { out ->
        input.copyTo(out, COPY_BUFFER_BYTES)
    }

    private const val PAUSED_DIR = "paused_blobs"

    fun keepPaused(context: Context, source: File, id: Int): File? = runCatching {
        val dir = File(context.filesDir, PAUSED_DIR).apply { mkdirs() }
        val target = File(dir, "blob_$id.bin")
        moveTo(source, target)
        target
    }.getOrNull()

    fun isPausedBlob(context: Context, file: File): Boolean =
        file.parentFile?.absolutePath == File(context.filesDir, PAUSED_DIR).absolutePath

    fun moveTo(source: File, target: File) {
        if (source.renameTo(target)) return
        source.inputStream().use { input ->
            FileOutputStream(target).use { output -> input.copyTo(output, COPY_BUFFER_BYTES) }
        }
        source.delete()
    }

    fun sweep(context: Context, olderThan: Long) {
        File(context.cacheDir, DIR).listFiles()?.forEach { file ->
            if (file.isFile && file.lastModified() < olderThan) runQuietly { file.delete() }
        }
    }
}
