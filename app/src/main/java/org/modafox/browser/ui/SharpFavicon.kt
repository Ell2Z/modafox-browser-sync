package org.modafox.browser.ui

import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import org.modafox.browser.browser.home.HomeTileIconFetcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

object SharpFavicon {
    private const val TARGET_SIDE = 96
    private const val MAX_PARALLEL = 4

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gate = Semaphore(MAX_PARALLEL)
    private val memory = LruCache<String, Bitmap>(160)
    private val privateMemory = LruCache<String, Bitmap>(48)
    private val inFlight = HashMap<String, Deferred<Bitmap?>>()

    fun cached(pageUrl: String, incognito: Boolean = false): Bitmap? {
        val iconKey = HomeTileIconFetcher.resolvedIconKey(pageUrl, incognito) ?: return null
        if (incognito) {
            privateMemory.get(iconKey)?.let { return it }
        }
        memory.get(iconKey)?.let { return it }
        val full = HomeTileIconFetcher.cached(pageUrl, incognito) ?: return null
        return shrink(full).also { shrunk ->
            if (incognito) privateMemory.put(iconKey, shrunk) else memory.put(iconKey, shrunk)
        }
    }

    fun clearPrivate() {
        privateMemory.evictAll()
    }

    @Suppress("DEPRECATION")
    fun trimMemory(level: Int) {
        when {
            level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE ||
                level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
                level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> {
                memory.evictAll()
                privateMemory.evictAll()
            }
            level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> {
                memory.trimToSize(memory.maxSize() / 2)
                privateMemory.trimToSize(privateMemory.maxSize() / 2)
            }
        }
    }

    suspend fun load(context: Context, pageUrl: String, incognito: Boolean = false): Bitmap? {
        val scopeKey = HomeTileIconFetcher.scopeKeyFor(pageUrl) ?: return null
        cached(pageUrl, incognito)?.let { return it }
        val appContext = context.applicationContext
        val flightKey = if (incognito) "p|$scopeKey" else scopeKey
        val job = synchronized(inFlight) {
            inFlight.getOrPut(flightKey) {
                scope.async {
                    try {
                        val full = gate.withPermit { HomeTileIconFetcher.load(appContext, pageUrl, incognito) }
                        full?.let { shrink(it) }?.also { shrunk ->
                            val iconKey = HomeTileIconFetcher.resolvedIconKey(pageUrl, incognito) ?: scopeKey
                            if (incognito) privateMemory.put(iconKey, shrunk) else memory.put(iconKey, shrunk)
                        }
                    } finally {
                        synchronized(inFlight) { inFlight.remove(flightKey) }
                    }
                }
            }
        }
        return job.await()
    }

    fun pick(regular: Bitmap?, sharp: Bitmap?): Bitmap? {
        if (sharp == null) return regular
        if (regular == null) return sharp
        return if (minOf(sharp.width, sharp.height) >= minOf(regular.width, regular.height)) sharp else regular
    }

    private fun shrink(source: Bitmap): Bitmap {
        var current = source
        while (minOf(current.width, current.height) >= TARGET_SIDE * 2) {
            current = Bitmap.createScaledBitmap(current, current.width / 2, current.height / 2, true)
        }
        val side = minOf(current.width, current.height)
        if (side > TARGET_SIDE) {
            val scale = TARGET_SIDE.toFloat() / side
            current = Bitmap.createScaledBitmap(
                current,
                (current.width * scale).toInt().coerceAtLeast(1),
                (current.height * scale).toInt().coerceAtLeast(1),
                true
            )
        }
        return current
    }
}
