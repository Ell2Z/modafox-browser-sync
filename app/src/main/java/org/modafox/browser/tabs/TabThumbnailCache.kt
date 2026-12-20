package org.modafox.browser.tabs

import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Build
import android.util.LruCache
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.modafox.browser.browser.webview.ModaFoxWebView
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import org.modafox.browser.util.runQuietly

object TabThumbnailCache {
    private const val MAX_DIMENSION_PX = 512
    const val DIR_NAME = "tab_thumbnails"
    const val HOME_FALLBACK_KEY = "__home_default__"
    private const val WEBP_QUALITY = 82
    private const val MIN_CACHE_BYTES = 6 * 1024 * 1024
    private const val MAX_CACHE_BYTES = 20 * 1024 * 1024
    private const val MAX_INCOGNITO_BYTES = 8 * 1024 * 1024

    private val ioExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "tab-thumbnail-io").apply { priority = Thread.MIN_PRIORITY }
    }

    private val cache = object : LruCache<String, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 16L)
            .coerceIn(MIN_CACHE_BYTES.toLong(), MAX_CACHE_BYTES.toLong())
            .toInt()
    ) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount.coerceAtLeast(1)
    }

    private val revisionCounter = AtomicLong(0L)
    private val _revision = MutableStateFlow(0L)
    val revision: StateFlow<Long> = _revision.asStateFlow()
    private val tabVersions = ConcurrentHashMap<String, AtomicLong>()

    private fun bumpRevision() {
        _revision.value = revisionCounter.incrementAndGet()
    }

    private fun nextTabVersion(tabId: String): Long =
        tabVersions.computeIfAbsent(tabId) { AtomicLong(0L) }.incrementAndGet()

    private fun currentTabVersion(tabId: String): Long =
        tabVersions[tabId]?.get() ?: 0L

    private val incognitoCache = object : LruCache<String, Bitmap>(MAX_INCOGNITO_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount.coerceAtLeast(1)
    }

    fun capture(tabId: String, webView: ModaFoxWebView, isIncognito: Boolean = false) {
        if (webView.width <= 0 || webView.height <= 0) return
        val context = webView.context.applicationContext
        webView.captureBitmap { bitmap ->
            if (bitmap != null) ioExecutor.execute { put(context, tabId, bitmap, isIncognito) }
        }
    }

    fun put(context: Context, tabId: String, source: Bitmap, isIncognito: Boolean = false) {
        val width = source.width
        val height = source.height
        if (width <= 0 || height <= 0) return
        val scale = (MAX_DIMENSION_PX.toFloat() / maxOf(width, height)).coerceAtMost(1f)
        val targetW = (width * scale).toInt().coerceAtLeast(1)
        val targetH = (height * scale).toInt().coerceAtLeast(1)
        val drawableSource = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && source.config == Bitmap.Config.HARDWARE) {
            source.copy(Bitmap.Config.ARGB_8888, false) ?: return
        } else {
            source
        }
        try {
            runQuietly {
                val bitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.RGB_565)
                val canvas = Canvas(bitmap)
                canvas.drawBitmap(
                    drawableSource,
                    Rect(0, 0, width, height),
                    Rect(0, 0, targetW, targetH),
                    Paint(Paint.FILTER_BITMAP_FLAG)
                )
                store(context.applicationContext, tabId, bitmap, isIncognito)
            }
        } finally {
            if (drawableSource !== source) drawableSource.recycle()
        }
    }

    fun peek(tabId: String): Bitmap? = incognitoCache.get(tabId) ?: cache.get(tabId)

    fun get(context: Context, tabId: String): Bitmap? {
        peek(tabId)?.let { return it }
        val fromDisk = readFromDisk(context.applicationContext, tabId) ?: return null
        cache.put(tabId, fromDisk)
        return fromDisk
    }

    fun evict(context: Context, tabId: String) {
        val evictVersion = nextTabVersion(tabId)
        cache.remove(tabId)
        incognitoCache.remove(tabId)
        bumpRevision()
        val appContext = context.applicationContext
        ioExecutor.execute {
            if (currentTabVersion(tabId) != evictVersion) return@execute
            cache.remove(tabId)
            incognitoCache.remove(tabId)
            diskFiles(appContext, tabId).forEach { it.delete() }
        }
    }

    fun clear() {
        cache.evictAll()
        incognitoCache.evictAll()
        bumpRevision()
    }

    @Suppress("DEPRECATION")
    fun trimMemory(level: Int) {
        when {
            level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE ||
                level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> {
                cache.evictAll()
                incognitoCache.trimToSize(incognitoCache.maxSize() / 4)
            }
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ||
                level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> {
                cache.evictAll()
                incognitoCache.trimToSize(incognitoCache.maxSize() / 2)
            }
            level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> {
                cache.trimToSize(cache.maxSize() / 2)
            }
        }
    }

    fun pruneDisk(context: Context, keepTabIds: Set<String>) {
        val appContext = context.applicationContext
        ioExecutor.execute {
            runQuietly {
                diskDir(appContext).listFiles()?.forEach { file ->
                    val stem = file.nameWithoutExtension
                    if (stem !in keepTabIds && stem != HOME_FALLBACK_KEY) file.delete()
                }
            }
        }
    }

    private fun store(context: Context, tabId: String, bitmap: Bitmap, isIncognito: Boolean) {
        val storeVersion = nextTabVersion(tabId)
        if (isIncognito) {
            incognitoCache.put(tabId, bitmap)
            bumpRevision()
            return
        }
        cache.put(tabId, bitmap)
        bumpRevision()
        ioExecutor.execute {
            if (currentTabVersion(tabId) != storeVersion) return@execute
            writeToDisk(context, tabId, bitmap)
        }
    }

    private fun diskDir(context: Context): File =
        File(context.filesDir, DIR_NAME).apply { mkdirs() }

    private fun webpFile(context: Context, tabId: String): File =
        File(diskDir(context), "$tabId.webp")

    private fun legacyFile(context: Context, tabId: String): File =
        File(diskDir(context), "$tabId.png")

    private fun diskFiles(context: Context, tabId: String): List<File> =
        listOf(webpFile(context, tabId), legacyFile(context, tabId))

    @Suppress("DEPRECATION")
    private fun writeToDisk(context: Context, tabId: String, bitmap: Bitmap) {
        runQuietly {
            val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                Bitmap.CompressFormat.WEBP
            }
            FileOutputStream(webpFile(context, tabId)).use { out ->
                bitmap.compress(format, WEBP_QUALITY, out)
            }
            legacyFile(context, tabId).delete()
        }
    }

    private fun readFromDisk(context: Context, tabId: String): Bitmap? {
        val file = diskFiles(context, tabId).firstOrNull { it.exists() } ?: return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            var sample = 1
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
            while (maxDim / sample > MAX_DIMENSION_PX * 2) sample *= 2
            val opts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.RGB_565
                inSampleSize = sample
            }
            BitmapFactory.decodeFile(file.absolutePath, opts)
        }.getOrNull()
    }
}
