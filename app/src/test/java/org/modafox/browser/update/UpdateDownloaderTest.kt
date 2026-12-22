package org.modafox.browser.update

import android.content.SharedPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Protocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.Random
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class UpdateDownloaderTest {

    @Test
    fun validatesAllowedUpdateHostsAndUrls() {
        assertTrue(UpdateDownloader.isAllowedUpdateUrl("https://github.com/abidhasansojib/modafox-browser/releases/download/v1.7.1/ModaFox.apk"))
        assertTrue(UpdateDownloader.isAllowedUpdateUrl("https://release-assets.githubusercontent.com/asset/123"))
        assertTrue(UpdateDownloader.isAllowedUpdateUrl("https://raw.githubusercontent.com/abidhasansojib/modafox-browser/main/Update/Stable.json"))
        assertTrue(UpdateDownloader.isAllowedUpdateUrl("https://objects.githubusercontent.com/foo"))

        assertFalse(UpdateDownloader.isAllowedUpdateUrl("http://github.com/abidhasansojib/modafox-browser/releases/download/v1.7.1/ModaFox.apk"))
        assertFalse(UpdateDownloader.isAllowedUpdateUrl("https://github.com.evil.com/ModaFox.apk"))
        assertFalse(UpdateDownloader.isAllowedUpdateUrl("https://example.com/ModaFox.apk"))
        assertFalse(UpdateDownloader.isAllowedUpdateUrl(""))
        assertFalse(UpdateDownloader.isAllowedUpdateUrl(null))
    }

    @Test
    fun parallelDownloadMatchesExactSha256AcrossMultipleHttp11Sockets() {
        val payload = ByteArray(12 * 1024 * 1024).also { Random(42L).nextBytes(it) }
        val expectedSha256 = sha256(payload)
        val server = LocalRangeServer(payload, etag = "\"v171-etag\"", slowFirstByteThreshold = 2 * 1024 * 1024)
        val partFile = File.createTempFile("update-parallel-", ".part")
        partFile.delete()
        val prefs = InMemoryPrefs()
        val client = OkHttpClient.Builder()
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectionPool(ConnectionPool(24, 1, TimeUnit.MINUTES))
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()

        try {
            val downloaded = AtomicLong(0L)
            val session = AtomicLong(0L)
            val total = AtomicLong(-1L)
            runBlocking {
                UpdateDownloader.downloadToPartFile(
                    appContext = null,
                    prefs = prefs,
                    downloadUrl = server.url,
                    versionCode = 1070199L,
                    partFile = partFile,
                    downloadedBytes = downloaded,
                    sessionBytes = session,
                    totalBytes = total,
                    rangedHttpClient = client,
                    singleHttpClient = client,
                    urlAllowed = { true }
                )
            }

            assertEquals(payload.size.toLong(), total.get())
            assertEquals(payload.size.toLong(), downloaded.get())
            assertEquals(payload.size.toLong(), partFile.length())
            assertEquals(expectedSha256, sha256(partFile))
            assertTrue("Expected >= 4 concurrent HTTP/1.1 range connections, got ${server.peakConcurrent.get()}", server.peakConcurrent.get() >= 4)
            assertTrue("Expected range requests >= 8, got ${server.rangeRequests.get()}", server.rangeRequests.get() >= 8)
        } finally {
            server.close()
            partFile.delete()
            client.dispatcher.executorService.shutdown()
            client.connectionPool.evictAll()
        }
    }

    @Test
    fun resumesFromSavedCheckpointAndMatchesExactSha256() {
        val payload = ByteArray(10 * 1024 * 1024).also { Random(99L).nextBytes(it) }
        val expectedSha256 = sha256(payload)
        val server = LocalRangeServer(payload, etag = "\"resume-etag\"", slowFirstByteThreshold = payload.size.toLong())
        val partFile = File.createTempFile("update-resume-", ".part")
        partFile.delete()
        val prefs = InMemoryPrefs()
        val client = OkHttpClient.Builder()
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectionPool(ConnectionPool(24, 1, TimeUnit.MINUTES))
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()

        try {
            val firstDownloaded = AtomicLong(0L)
            val firstSession = AtomicLong(0L)
            val firstTotal = AtomicLong(-1L)
            runBlocking {
                val job = launch(Dispatchers.IO) {
                    try {
                        UpdateDownloader.downloadToPartFile(
                            appContext = null,
                            prefs = prefs,
                            downloadUrl = server.url,
                            versionCode = 1070199L,
                            partFile = partFile,
                            downloadedBytes = firstDownloaded,
                            sessionBytes = firstSession,
                            totalBytes = firstTotal,
                            rangedHttpClient = client,
                            singleHttpClient = client,
                            urlAllowed = { true }
                        )
                    } catch (_: CancellationException) {
                        // Expected mid-transfer interruption.
                    }
                }
                while (firstDownloaded.get() < 3L * 1024L * 1024L && job.isActive) {
                    delay(20L)
                }
                job.cancel()
                job.join()
            }
            assertTrue("Partial file should remain on disk for resume", partFile.exists())
            assertTrue("Should have saved partial progress > 0", firstDownloaded.get() > 0L)

            // Resume using the saved checkpoint in prefs + partFile.
            val resumedDownloaded = AtomicLong(0L)
            val resumedSession = AtomicLong(0L)
            val resumedTotal = AtomicLong(-1L)
            runBlocking {
                UpdateDownloader.downloadToPartFile(
                    appContext = null,
                    prefs = prefs,
                    downloadUrl = server.url,
                    versionCode = 1070199L,
                    partFile = partFile,
                    downloadedBytes = resumedDownloaded,
                    sessionBytes = resumedSession,
                    totalBytes = resumedTotal,
                    rangedHttpClient = client,
                    singleHttpClient = client,
                    urlAllowed = { true }
                )
            }

            assertEquals(payload.size.toLong(), resumedDownloaded.get())
            assertTrue(
                "Resumed session (${resumedSession.get()}) should transfer fewer bytes than full file (${payload.size})",
                resumedSession.get() < payload.size.toLong()
            )
            assertEquals(expectedSha256, sha256(partFile))
        } finally {
            server.close()
            partFile.delete()
            client.dispatcher.executorService.shutdown()
            client.connectionPool.evictAll()
        }
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(128 * 1024)
            var n: Int
            while (input.read(buf).also { n = it } != -1) md.update(buf, 0, n)
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private class LocalRangeServer(
        private val payload: ByteArray,
        private val etag: String,
        private val slowFirstByteThreshold: Long = -1L
    ) : AutoCloseable {
        private val socket = ServerSocket(0, 64, InetAddress.getByName("127.0.0.1"))
        private val pool = Executors.newCachedThreadPool()
        private val closed = AtomicBoolean(false)
        private val active = AtomicInteger(0)
        val peakConcurrent = AtomicInteger(0)
        val rangeRequests = AtomicInteger(0)

        val url: String = "http://127.0.0.1:${socket.localPort}/ModaFox-test.apk"

        init {
            pool.execute {
                while (!closed.get()) {
                    val conn = try { socket.accept() } catch (_: Exception) { break }
                    pool.execute { handle(conn) }
                }
            }
        }

        private fun handle(conn: Socket) {
            conn.use { s ->
                val cur = active.incrementAndGet()
                peakConcurrent.updateAndGet { maxOf(it, cur) }
                try {
                    val reader = BufferedReader(InputStreamReader(s.getInputStream()))
                    val requestLine = reader.readLine() ?: return
                    if (!requestLine.startsWith("GET ")) return
                    var rangeHeader: String? = null
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                        if (line.startsWith("Range:", ignoreCase = true)) {
                            rangeHeader = line.substringAfter(':').trim()
                        }
                    }

                    val out = s.getOutputStream()
                    if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
                        val spec = rangeHeader.removePrefix("bytes=")
                        val start = spec.substringBefore('-').toLong()
                        val end = spec.substringAfter('-').toLongOrNull() ?: (payload.size - 1L)
                        if (start > 0L || end > 0L) rangeRequests.incrementAndGet()

                        val len = (end - start + 1).toInt()
                        val headers = buildString {
                            append("HTTP/1.1 206 Partial Content\r\n")
                            append("Accept-Ranges: bytes\r\n")
                            append("ETag: $etag\r\n")
                            append("Content-Range: bytes $start-$end/${payload.size}\r\n")
                            append("Content-Length: $len\r\n")
                            append("Connection: close\r\n\r\n")
                        }
                        out.write(headers.toByteArray())
                        var pos = start.toInt()
                        val limit = end.toInt() + 1
                        while (pos < limit) {
                            val chunk = minOf(64 * 1024, limit - pos)
                            out.write(payload, pos, chunk)
                            pos += chunk
                            if (slowFirstByteThreshold > 0 && start < slowFirstByteThreshold && len > 1) {
                                Thread.sleep(15)
                            } else if (len > 1) {
                                Thread.sleep(2)
                            }
                        }
                        out.flush()
                    } else {
                        val headers = "HTTP/1.1 200 OK\r\nContent-Length: ${payload.size}\r\nConnection: close\r\n\r\n"
                        out.write(headers.toByteArray())
                        out.write(payload)
                        out.flush()
                    }
                } catch (_: Exception) {
                    // Expected on aborted sockets during cutoff/split tests.
                } finally {
                    active.decrementAndGet()
                }
            }
        }

        override fun close() {
            closed.set(true)
            try { socket.close() } catch (_: Exception) {}
            pool.shutdownNow()
        }
    }

    private class InMemoryPrefs : SharedPreferences {
        private val map = ConcurrentHashMap<String, Any>()
        override fun getAll(): MutableMap<String, *> = HashMap(map)
        override fun getString(key: String, defValue: String?): String? = map[key] as? String ?: defValue
        override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? = defValues
        override fun getInt(key: String, defValue: Int): Int = map[key] as? Int ?: defValue
        override fun getLong(key: String, defValue: Long): Long = map[key] as? Long ?: defValue
        override fun getFloat(key: String, defValue: Float): Float = map[key] as? Float ?: defValue
        override fun getBoolean(key: String, defValue: Boolean): Boolean = map[key] as? Boolean ?: defValue
        override fun contains(key: String): Boolean = map.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = HashMap<String, Any?>()
            private var clear = false
            override fun putString(key: String, value: String?) = apply { pending[key] = value }
            override fun putStringSet(key: String, values: MutableSet<String>?) = apply { pending[key] = values }
            override fun putInt(key: String, value: Int) = apply { pending[key] = value }
            override fun putLong(key: String, value: Long) = apply { pending[key] = value }
            override fun putFloat(key: String, value: Float) = apply { pending[key] = value }
            override fun putBoolean(key: String, value: Boolean) = apply { pending[key] = value }
            override fun remove(key: String) = apply { pending[key] = null }
            override fun clear() = apply { clear = true }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() {
                if (clear) map.clear()
                for ((k, v) in pending) {
                    if (v == null) map.remove(k) else map[k] = v
                }
            }
        }
    }
}
