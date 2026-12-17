package org.modafox.browser.ui

import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.LruCache
import android.os.Handler
import android.os.Looper
import java.io.File
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import org.modafox.browser.util.runQuietly

object FaviconCache {

    private const val MAX_MEMORY_BYTES = 4 * 1024 * 1024
    private const val MAX_PRIVATE_MEMORY_BYTES = 1024 * 1024

    private val memoryCache = object : LruCache<String, Bitmap>(MAX_MEMORY_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount.coerceAtLeast(1)
    }
    private val privateMemoryCache = object : LruCache<String, Bitmap>(MAX_PRIVATE_MEMORY_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount.coerceAtLeast(1)
    }
    private val executor = ThreadPoolExecutor(4, 4, 30L, TimeUnit.SECONDS, LinkedBlockingQueue()) { runnable ->
        Thread(runnable, "favicon-io").apply { priority = Thread.MIN_PRIORITY }
    }.apply { allowCoreThreadTimeOut(true) }
    private val mainHandler = Handler(Looper.getMainLooper())

    fun faviconUrlFor(pageUrl: String): String {
        if (org.modafox.browser.browser.home.HomeTileIconFetcher.isMultiSiteSubPath(pageUrl)) return ""
        return runCatching {
            val url = URL(pageUrl)
            val proto = url.protocol.lowercase()
            if (proto != "http" && proto != "https") return@runCatching ""
            val host = url.host
            if (host.isEmpty()) return@runCatching ""
            if (url.port == -1) "$proto://$host/favicon.ico" else "$proto://$host:${url.port}/favicon.ico"
        }.getOrDefault("")
    }

    fun load(context: Context, faviconUrl: String, cacheOnly: Boolean = false, onResult: (Bitmap?) -> Unit) {
        if (faviconUrl.isEmpty()) {
            onResult(null)
            return
        }
        val key = keyFor(faviconUrl)
        memoryCache.get(key)?.let { onResult(it); return }
        val appContext = context.applicationContext
        executor.execute {
            val file = diskFile(appContext, key)
            val cached = if (file.exists()) BitmapFactory.decodeFile(file.absolutePath) else null
            if (cached != null) {
                memoryCache.put(key, cached)
                mainHandler.post { onResult(cached) }
                return@execute
            }
            if (cacheOnly) {
                mainHandler.post { onResult(null) }
                return@execute
            }
            val bmp = tryFetch(faviconUrl) ?: tryFetch(fallbackUrlFor(faviconUrl))
            if (bmp != null) {
                memoryCache.put(key, bmp)
                runQuietly {
                    file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                }
            }
            mainHandler.post { onResult(bmp) }
        }
    }

    fun loadMemoryOnly(context: Context, faviconUrl: String, onResult: (Bitmap?) -> Unit) {
        if (faviconUrl.isEmpty()) {
            onResult(null)
            return
        }
        val key = keyFor(faviconUrl)
        (privateMemoryCache.get(key) ?: memoryCache.get(key))?.let { onResult(it); return }
        executor.execute {
            val bmp = tryFetch(faviconUrl)
            if (bmp != null) privateMemoryCache.put(key, bmp)
            mainHandler.post { onResult(bmp) }
        }
    }

    fun clearPrivate() {
        privateMemoryCache.evictAll()
    }

    fun evict(context: Context, pageUrl: String) {
        val faviconUrl = faviconUrlFor(pageUrl)
        if (faviconUrl.isEmpty()) return
        val key = keyFor(faviconUrl)
        memoryCache.remove(key)
        val appContext = context.applicationContext
        executor.execute { runQuietly { diskFile(appContext, key).delete() } }
    }

    @Suppress("DEPRECATION")
    fun trimMemory(level: Int) {
        when {
            level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE ||
                level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
                level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> {
                memoryCache.evictAll()
                privateMemoryCache.evictAll()
            }
            level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> {
                memoryCache.trimToSize(memoryCache.maxSize() / 2)
                privateMemoryCache.trimToSize(privateMemoryCache.maxSize() / 2)
            }
        }
    }

    private fun tryFetch(url: String): Bitmap? {
        if (url.isEmpty()) return null
        if (url.startsWith("data:", ignoreCase = true)) return decodeDataUri(url)
        return runCatching {
            val conn = URL(url).openConnection()
            conn.connectTimeout = 5000
            conn.readTimeout = 5000
            BitmapFactory.decodeStream(conn.getInputStream())
        }.getOrNull()
    }

    private fun decodeDataUri(uri: String): Bitmap? {
        return runCatching {
            val comma = uri.indexOf(',')
            if (comma < 0) return@runCatching null
            val header = uri.substring(0, comma)
            val payload = uri.substring(comma + 1)
            val bytes = if (header.contains(";base64", ignoreCase = true)) {
                Base64.decode(payload, Base64.DEFAULT)
            } else {
                java.net.URLDecoder.decode(payload, "UTF-8").toByteArray()
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }.getOrNull()
    }

    private fun fallbackUrlFor(faviconUrl: String): String {
        return runCatching {
            val host = URL(faviconUrl).host
            "https://icons.duckduckgo.com/ip3/$host.ico"
        }.getOrDefault("")
    }

    private fun keyFor(url: String): String {
        return MessageDigest.getInstance("MD5")
            .digest(url.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }

    private fun diskFile(context: Context, key: String): File {
        val dir = File(context.cacheDir, "favicons")
        dir.mkdirs()
        return File(dir, "$key.png")
    }
}
