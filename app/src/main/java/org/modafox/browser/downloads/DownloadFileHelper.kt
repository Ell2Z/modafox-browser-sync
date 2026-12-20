package org.modafox.browser.downloads

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.webkit.MimeTypeMap
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import androidx.preference.PreferenceManager
import org.modafox.browser.BuildConfig
import org.modafox.browser.settings.downloads.DownloadSettingsKeys
import java.io.File

internal object DownloadFileHelper {

    private var contentInfoUtil: com.j256.simplemagic.ContentInfoUtil? = null

    fun isSafCustomMode(context: Context, item: DownloadItem? = null): Boolean {
        if (item != null) return item.locationMode == DownloadSettingsKeys.MODE_CUSTOM
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        val mode = prefs.getString(
            DownloadSettingsKeys.PREF_DOWNLOAD_LOCATION_MODE,
            DownloadSettingsKeys.MODE_DEFAULT
        )
        return mode == DownloadSettingsKeys.MODE_CUSTOM
    }

    fun getSafTreeUri(context: Context, item: DownloadItem? = null): Uri? {
        if (item != null && item.locationMode == DownloadSettingsKeys.MODE_CUSTOM) {
            val uriStr = item.customLocationUri ?: return null
            return Uri.parse(uriStr)
        }
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        val uriStr = prefs.getString(
            DownloadSettingsKeys.PREF_DOWNLOAD_CUSTOM_URI,
            null
        ) ?: return null
        return Uri.parse(uriStr)
    }

    fun tempDownloadDir(context: Context?): File {
        return context?.getExternalFilesDir("modafox_downloads_temp")
            ?: File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                ".modafox_temp"
            )
    }

    fun isInTempDir(context: Context, file: File?): Boolean {
        if (file == null) return false
        return file.absolutePath.startsWith(tempDownloadDir(context).absolutePath + File.separator)
    }

    fun hasAllFilesAccess(): Boolean =
        !BuildConfig.IS_FOSS &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            Environment.isExternalStorageManager()

    private fun hasLegacyStoragePermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED

    fun needsLegacyStoragePermission(context: Context): Boolean =
        Build.VERSION.SDK_INT <= Build.VERSION_CODES.Q && !hasLegacyStoragePermission(context)

    fun canWriteSharedStorageDirectly(context: Context): Boolean = when {
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q -> hasLegacyStoragePermission(context)
        Build.VERSION.SDK_INT == Build.VERSION_CODES.Q ->
            hasLegacyStoragePermission(context) && Environment.isExternalStorageLegacy()
        else -> hasAllFilesAccess()
    }

    fun safTreeUriToFile(uri: Uri): File? {
        val docId = uri.lastPathSegment ?: return null
        val separator = docId.indexOf(':')
        if (separator < 0) return null
        val volume = docId.substring(0, separator)
        val relativePath = docId.substring(separator + 1)
        val root = if (volume == "primary") Environment.getExternalStorageDirectory() else File("/storage/$volume")
        return File(root, relativePath)
    }

    fun isCustomLocationAccessible(context: Context, locationMode: String, customLocationUri: String?): Boolean {
        if (locationMode != DownloadSettingsKeys.MODE_CUSTOM) return true
        val uriStr = customLocationUri ?: return false
        return try {
            val treeUri = Uri.parse(uriStr)
            val hasGrant = context.contentResolver.persistedUriPermissions.any {
                it.uri == treeUri && it.isWritePermission
            }
            if (!hasGrant) return false
            val docDir = DocumentFile.fromTreeUri(context, treeUri) ?: return false
            docDir.exists() && docDir.canWrite()
        } catch (_: Exception) {
            false
        }
    }

    fun resolveDirectCustomDir(context: Context, item: DownloadItem? = null): File? {
        if (!canWriteSharedStorageDirectly(context) || !isSafCustomMode(context, item)) return null
        val treeUri = getSafTreeUri(context, item) ?: return null
        return safTreeUriToFile(treeUri)
    }

    fun moveFileDirect(source: File, target: File): Boolean =
        runCatching { source.renameTo(target) }.getOrDefault(false)

    fun resolveDownloadDir(): File {
        return Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
    }

    private val SANITIZE_BAD_CHARS_REGEX = Regex("[\\\\/:*?\"<>|\\x00-\\x1F\\x7F]")
    private val BIDI_AND_INVISIBLE_REGEX = Regex("[\\u200B-\\u200F\\u202A-\\u202E\\u2066-\\u2069\\u061C\\uFEFF]")

    internal fun sanitizeFileName(name: String): String {
        var cleaned = name.substringAfterLast('/').substringAfterLast('\\')
            .replace(BIDI_AND_INVISIBLE_REGEX, "")
            .trim()
        cleaned = cleaned.replace(SANITIZE_BAD_CHARS_REGEX, "_")
        if (cleaned.isBlank() || cleaned.all { it == '.' }) cleaned = "download"
        return cleaned.take(200)
    }

    private val INDEXED_STEM_REGEX = Regex("""^(.*)\((\d+)\)$""")

    internal data class IndexedNameParts(
        val stem: String,
        val startIndex: Int,
        val ext: String
    )

    internal fun splitIndexedName(name: String): IndexedNameParts {
        val safeName = sanitizeFileName(name)
        val dot = safeName.lastIndexOf('.')
        val rawBase = if (dot > 0) safeName.substring(0, dot) else safeName
        val ext = if (dot > 0) safeName.substring(dot) else ""
        val match = INDEXED_STEM_REGEX.matchEntire(rawBase)
        if (match != null) {
            val stripped = match.groupValues[1]
            val index = match.groupValues[2].toIntOrNull()
            if (stripped.isNotEmpty() && index != null && index in 1 until 100_000) {
                return IndexedNameParts(stripped, index, ext)
            }
        }
        return IndexedNameParts(rawBase, 0, ext)
    }

    internal fun candidateName(parts: IndexedNameParts, index: Int): String =
        if (index == 0) "${parts.stem}${parts.ext}" else "${parts.stem}($index)${parts.ext}"

    fun targetExists(
        context: Context,
        filename: String,
        locationMode: String,
        customLocationUri: String?,
        categorizeEnabled: Boolean
    ): Boolean {
        val safeName = sanitizeFileName(filename)
        val directDir = resolveTargetBaseDir(context, locationMode, customLocationUri)
        if (directDir != null) {
            val dir = DownloadCategories.resolveDir(categorizeEnabled, directDir, safeName)
            return File(dir, safeName).exists()
        }
        val treeUri = customLocationUri?.let { Uri.parse(it) } ?: getSafTreeUri(context)
        val docDir = treeUri?.let { DocumentFile.fromTreeUri(context, it) } ?: return false
        val targetDir = DownloadCategories.findExistingSafDir(categorizeEnabled, docDir, safeName)
        return targetDir.findFile(safeName) != null
    }

    fun deleteTargetFile(
        context: Context,
        filename: String,
        locationMode: String,
        customLocationUri: String?,
        categorizeEnabled: Boolean
    ) {
        val safeName = sanitizeFileName(filename)
        val directDir = resolveTargetBaseDir(context, locationMode, customLocationUri)
        if (directDir != null) {
            val dir = DownloadCategories.resolveDir(categorizeEnabled, directDir, safeName)
            File(dir, safeName).delete()
            return
        }
        val treeUri = customLocationUri?.let { Uri.parse(it) } ?: getSafTreeUri(context)
        val docDir = treeUri?.let { DocumentFile.fromTreeUri(context, it) } ?: return
        val targetDir = DownloadCategories.findExistingSafDir(categorizeEnabled, docDir, safeName)
        targetDir.findFile(safeName)?.delete()
    }

    private fun resolveTargetBaseDir(
        context: Context,
        locationMode: String,
        customLocationUri: String?
    ): File? {
        if (locationMode != DownloadSettingsKeys.MODE_CUSTOM) return resolveDownloadDir()
        if (!canWriteSharedStorageDirectly(context)) return null
        val treeUri = customLocationUri?.let { Uri.parse(it) } ?: getSafTreeUri(context) ?: return null
        return safTreeUriToFile(treeUri)
    }

    fun uniqueFile(dir: File, name: String): File {
        val parts = splitIndexedName(name)
        var i = parts.startIndex
        val limit = parts.startIndex + 1000
        while (i <= limit) {
            val candidate = File(dir, candidateName(parts, i))
            try {
                if (candidate.createNewFile()) return candidate
            } catch (_: java.io.IOException) {
            }
            i++
        }
        return File(dir, "${parts.stem}(${System.nanoTime()})${parts.ext}")
    }

    const val PART_SUFFIX = ".part"

    fun isPartFile(file: File): Boolean = file.name.endsWith(PART_SUFFIX)

    fun finalNameOf(file: File): String = file.name.removeSuffix(PART_SUFFIX)

    fun uniquePartFile(dir: File, name: String): File {
        val parts = splitIndexedName(name)
        var i = parts.startIndex
        val limit = parts.startIndex + 1000
        while (i <= limit) {
            val candidate = candidateName(parts, i)
            if (!File(dir, candidate).exists()) {
                val part = File(dir, candidate + PART_SUFFIX)
                try {
                    if (part.createNewFile()) return part
                } catch (_: java.io.IOException) {
                }
            }
            i++
        }
        return File(dir, "${parts.stem}(${System.nanoTime()})${parts.ext}$PART_SUFFIX")
    }

    fun promotePartFile(part: File): File? {
        if (!isPartFile(part)) return part
        val dir = part.parentFile ?: return null
        val parts = splitIndexedName(finalNameOf(part))
        var i = parts.startIndex
        val limit = parts.startIndex + 1000
        while (i <= limit) {
            val target = File(dir, candidateName(parts, i))
            if (!target.exists()) return if (part.renameTo(target)) target else null
            i++
        }
        return null
    }

    fun previewUniqueName(dir: File, name: String, reservedNames: Set<String> = emptySet()): String {
        val parts = splitIndexedName(name)
        var i = parts.startIndex
        val limit = parts.startIndex + 1000
        while (i <= limit) {
            val candidate = candidateName(parts, i)
            if (candidate !in reservedNames &&
                !File(dir, candidate).exists() &&
                !File(dir, candidate + PART_SUFFIX).exists()
            ) {
                return candidate
            }
            i++
        }
        return "${parts.stem}(${System.nanoTime()})${parts.ext}"
    }

    fun uniqueSafName(docDir: DocumentFile, name: String): String {
        val parts = splitIndexedName(name)
        val taken = docDir.listFiles().mapNotNullTo(HashSet()) { it.name }
        var i = parts.startIndex
        while (true) {
            val candidate = candidateName(parts, i)
            if (candidate !in taken) return candidate
            i++
        }
    }

    fun extractFilenameFromContentDisposition(cd: String): String? {
        if (cd.isBlank()) return null
        val fnStar = Regex("""filename\*\s*=\s*(?:[^']*'[^']*')?([^;\r\n]+)""", RegexOption.IGNORE_CASE)
            .find(cd)?.groupValues?.get(1)?.trim()?.let { raw ->
                runCatching { java.net.URLDecoder.decode(raw.trim('"', '\''), "UTF-8") }.getOrNull()
            }
        if (!fnStar.isNullOrBlank()) return fnStar
        val fn = Regex("""filename\s*=\s*["']?([^"';\r\n]+)["']?""", RegexOption.IGNORE_CASE)
            .find(cd)?.groupValues?.get(1)?.trim()
        return fn?.ifBlank { null }
    }

    fun detectExtFromMagicBytes(b: ByteArray): String? {
        if (b.size < 4) return null

        fun at(i: Int) = b.getOrElse(i) { 0 }.toInt() and 0xFF

        if (b.size >= 8
            && at(4) == 0x66 && at(5) == 0x74 && at(6) == 0x79 && at(7) == 0x70) {
            if (b.size >= 12) {
                val brand = String(b, 8, 4, Charsets.ISO_8859_1)
                return when {
                    brand.startsWith("M4A") || brand.startsWith("m4a") -> "m4a"
                    brand.startsWith("M4V") || brand.startsWith("m4v") -> "m4v"
                    brand.startsWith("qt") || brand.startsWith("QT") -> "mov"
                    brand.startsWith("3gp") || brand.startsWith("3GP") -> "3gp"
                    brand.startsWith("3g2") || brand.startsWith("3G2") -> "3g2"
                    brand.startsWith("f4v") || brand.startsWith("F4V") -> "f4v"
                    else -> "mp4"
                }
            }
            return "mp4"
        }

        if (at(0) == 0x1A && at(1) == 0x45 && at(2) == 0xDF && at(3) == 0xA3) {
            val header = String(b, 0, minOf(b.size, 64), Charsets.ISO_8859_1)
            return if (header.contains("webm", ignoreCase = true)) "webm" else "mkv"
        }

        if (at(0) == 0x52 && at(1) == 0x49 && at(2) == 0x46 && at(3) == 0x46 && b.size >= 12) {
            return when {
                at(8) == 0x41 && at(9) == 0x56 && at(10) == 0x49 -> "avi"
                at(8) == 0x57 && at(9) == 0x41 && at(10) == 0x56 && at(11) == 0x45 -> "wav"
                at(8) == 0x57 && at(9) == 0x45 && at(10) == 0x42 && at(11) == 0x50 -> "webp"
                else -> null
            }
        }

        if (at(0) == 0x46 && at(1) == 0x4C && at(2) == 0x56) return "flv"
        if (at(0) == 0x47 && b.size >= 189 && at(188) == 0x47) return "ts"

        if (at(0) == 0x00 && at(1) == 0x00 && at(2) == 0x01) {
            return when (at(3)) {
                0xBA -> "mpg"
                0xB3 -> "mpg"
                else -> null
            }
        }

        if (at(0) == 0x4F && at(1) == 0x67 && at(2) == 0x67 && at(3) == 0x53) return "ogg"
        if (at(0) == 0x49 && at(1) == 0x44 && at(2) == 0x33) return "mp3"

        if (at(0) == 0xFF && (at(1) and 0xE0) == 0xE0) {
            val layer = (at(1) shr 1) and 0x03
            if (layer == 1) return "mp3"
        }

        if (at(0) == 0xFF && (at(1) == 0xF1 || at(1) == 0xF9)) return "aac"
        if (at(0) == 0x66 && at(1) == 0x4C && at(2) == 0x61 && at(3) == 0x43) return "flac"
        if (at(0) == 0xFF && at(1) == 0xD8 && at(2) == 0xFF) return "jpg"
        if (at(0) == 0x89 && at(1) == 0x50 && at(2) == 0x4E && at(3) == 0x47) return "png"
        if (at(0) == 0x47 && at(1) == 0x49 && at(2) == 0x46) return "gif"
        if (at(0) == 0x42 && at(1) == 0x4D) return "bmp"
        if (at(0) == 0x25 && at(1) == 0x50 && at(2) == 0x44 && at(3) == 0x46) return "pdf"

        if (at(0) == 0x50 && at(1) == 0x4B && at(2) == 0x03 && at(3) == 0x04) {
            return try {
                if (contentInfoUtil == null) contentInfoUtil = com.j256.simplemagic.ContentInfoUtil()
                contentInfoUtil?.findMatch(b)?.mimeType?.let { mime ->
                    MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
                } ?: "zip"
            } catch (_: Throwable) { "zip" }
        }

        if (at(0) == 0x52 && at(1) == 0x61 && at(2) == 0x72 && at(3) == 0x21) return "rar"
        if (at(0) == 0x37 && at(1) == 0x7A && at(2) == 0xBC && at(3) == 0xAF) return "7z"
        if (at(0) == 0x1F && at(1) == 0x8B) return "gz"

        return try {
            if (contentInfoUtil == null) contentInfoUtil = com.j256.simplemagic.ContentInfoUtil()
            val info = contentInfoUtil?.findMatch(b) ?: return null
            val mime = info.mimeType ?: return null
            MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
                ?: mime.substringAfterLast('/').takeIf { it.isNotEmpty() && !it.contains('+') }
        } catch (_: Throwable) { null }
    }
}
