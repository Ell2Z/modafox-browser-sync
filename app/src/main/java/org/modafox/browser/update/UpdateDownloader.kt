package org.modafox.browser.update

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import org.modafox.browser.downloads.AutoConcurrencyController
import org.modafox.browser.downloads.BatchedReader
import org.modafox.browser.downloads.ContentRangeInfo
import org.modafox.browser.downloads.DownloadAutoTuner
import org.modafox.browser.downloads.DownloadDispatchers
import org.modafox.browser.downloads.DownloadFileWriter
import org.modafox.browser.downloads.PartMap
import org.modafox.browser.downloads.PartRange
import org.modafox.browser.downloads.parseRetryAfterSeconds
import org.modafox.browser.util.runQuietly
import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.random.Random

internal object UpdateDownloader {

    private const val KEY_PART_VERSION_CODE = "part_apk_version_code"
    private const val KEY_PART_TOTAL_BYTES = "part_apk_total_bytes"
    private const val KEY_PART_ETAG = "part_apk_etag"
    private const val KEY_PART_MAP = "part_apk_map"

    private const val PARALLEL_MIN_BYTES = 2L * 1024L * 1024L
    private const val IO_READ_BUFFER_BYTES = 128 * 1024
    private const val IO_WRITE_BUFFER_BYTES = 256 * 1024
    private const val MONITOR_TICK_MS = 200L
    private const val CHECKPOINT_INTERVAL_MS = 3_000L
    private const val RANGE_STALL_MS = 15_000L
    private const val STALL_RETRY_MS = 250L
    private const val NO_PROGRESS_LIMIT_MS = 90_000L
    private const val MAX_BACKOFF_MS = 20_000L
    private const val MAX_RATE_LIMIT_WAIT_SEC = 60L
    private const val GIVE_UP_FAILURES = 8
    private const val MAX_WHOLE_FILE_ANSWERS = 3
    private const val URL_REFRESH_COOLDOWN_MS = 5_000L

    private val ALLOWED_UPDATE_HOSTS = setOf(
        "raw.githubusercontent.com",
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com"
    )

    fun isAllowedUpdateHost(host: String?): Boolean {
        val h = host?.lowercase() ?: return false
        return h in ALLOWED_UPDATE_HOSTS
    }

    fun isAllowedUpdateUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val parsed = url.toHttpUrlOrNull() ?: return false
        return parsed.isHttps && isAllowedUpdateHost(parsed.host)
    }

    val client: OkHttpClient = OkHttpClient.Builder()
        .dispatcher(Dispatcher().apply { maxRequestsPerHost = 24 })
        .connectionPool(ConnectionPool(24, 5, TimeUnit.MINUTES))
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followSslRedirects(false)
        .addNetworkInterceptor { chain ->
            val reqUrl = chain.request().url
            if (!reqUrl.isHttps || !isAllowedUpdateHost(reqUrl.host)) {
                throw IOException("Blocked untrusted update host: ${reqUrl.host}")
            }
            chain.proceed(chain.request())
        }
        .build()

    // Force HTTP/1.1 for ranged transfers so every parallel worker gets its own TCP socket
    // instead of OkHttp coalescing all range requests onto a single HTTP/2 connection.
    private val rangedClient: OkHttpClient by lazy {
        client.newBuilder()
            .protocols(listOf(Protocol.HTTP_1_1))
            .build()
    }

    data class RangeProbe(
        val resolvedUrl: String,
        val totalBytes: Long,
        val validator: String?
    )

    private sealed interface SliceResult {
        data object Done : SliceResult
        data object Ended : SliceResult
        data object Stopped : SliceResult
        data object Stalled : SliceResult
        data object NoRangeSupport : SliceResult
        data object RefreshUrl : SliceResult
        class RateLimited(val retryAfterSeconds: Long?, val code: Int) : SliceResult
        class Failed(val message: String) : SliceResult
    }

    fun clearPartialState(prefs: SharedPreferences, partFile: File) {
        runQuietly { if (partFile.exists()) partFile.delete() }
        prefs.edit()
            .remove(KEY_PART_VERSION_CODE)
            .remove(KEY_PART_TOTAL_BYTES)
            .remove(KEY_PART_ETAG)
            .remove(KEY_PART_MAP)
            .apply()
    }

    fun cleanStalePartial(prefs: SharedPreferences, partFile: File, currentVersionCode: Long) {
        val partVersionCode = prefs.getLong(KEY_PART_VERSION_CODE, -1L)
        if (partVersionCode in 1..currentVersionCode) {
            clearPartialState(prefs, partFile)
        }
    }

    suspend fun downloadToPartFile(
        appContext: Context?,
        prefs: SharedPreferences,
        downloadUrl: String,
        versionCode: Long,
        partFile: File,
        downloadedBytes: AtomicLong,
        sessionBytes: AtomicLong,
        totalBytes: AtomicLong,
        rangedHttpClient: OkHttpClient = rangedClient,
        singleHttpClient: OkHttpClient = client,
        urlAllowed: (String?) -> Boolean = ::isAllowedUpdateUrl
    ) {
        val probe = probeRangeSupport(downloadUrl, rangedHttpClient, urlAllowed)
        if (probe != null && probe.totalBytes > 0L) {
            totalBytes.set(probe.totalBytes)
        }

        if (probe != null && probe.totalBytes >= PARALLEL_MIN_BYTES) {
            val useSingle = downloadParallel(
                appContext = appContext,
                prefs = prefs,
                originalUrl = downloadUrl,
                probe = probe,
                versionCode = versionCode,
                partFile = partFile,
                downloadedBytes = downloadedBytes,
                sessionBytes = sessionBytes,
                rangedHttpClient = rangedHttpClient,
                urlAllowed = urlAllowed
            )
            if (!useSingle) return
            // Server refused ranges; clean partial state and fall back to a single stream.
            clearPartialState(prefs, partFile)
            downloadedBytes.set(0L)
        } else {
            clearPartialState(prefs, partFile)
        }

        downloadSingleStream(
            url = probe?.resolvedUrl ?: downloadUrl,
            partFile = partFile,
            downloadedBytes = downloadedBytes,
            sessionBytes = sessionBytes,
            totalBytes = totalBytes,
            singleHttpClient = singleHttpClient
        )
    }

    private suspend fun probeRangeSupport(
        downloadUrl: String,
        rangedHttpClient: OkHttpClient,
        urlAllowed: (String?) -> Boolean
    ): RangeProbe? = runCatching {
        val request = Request.Builder()
            .url(downloadUrl)
            .header("Accept", "*/*")
            .header("Accept-Encoding", "identity")
            .header("Range", "bytes=0-0")
            .build()
        val call = rangedHttpClient.newCall(request)
        currentCoroutineContext()[Job]?.invokeOnCompletion { call.cancel() }
        withContext(DownloadDispatchers.network) {
            runInterruptible {
                call.execute().use { response ->
                    val resolvedUrl = response.request.url.toString()
                    if (response.code != 206 || !urlAllowed(resolvedUrl)) return@runInterruptible null
                    val rangeInfo = ContentRangeInfo.parse(response.header("Content-Range")) ?: return@runInterruptible null
                    val total = rangeInfo.total ?: return@runInterruptible null
                    if (total <= 0L) return@runInterruptible null
                    val etag = response.header("ETag")?.trim()?.takeIf { it.isNotEmpty() && !it.startsWith("W/") }
                    val lastModified = response.header("Last-Modified")?.trim()?.takeIf { it.isNotEmpty() }
                    RangeProbe(resolvedUrl = resolvedUrl, totalBytes = total, validator = etag ?: lastModified)
                }
            }
        }
    }.getOrNull()

    /**
     * Returns `true` only if the server stopped supporting byte ranges and we should fall back
     * to a single-stream download. Throws [IOException] on unrecoverable transfer failure while
     * preserving the `.part` file and saved range progress for instant retry/resume.
     */
    private suspend fun downloadParallel(
        appContext: Context?,
        prefs: SharedPreferences,
        originalUrl: String,
        probe: RangeProbe,
        versionCode: Long,
        partFile: File,
        downloadedBytes: AtomicLong,
        sessionBytes: AtomicLong,
        rangedHttpClient: OkHttpClient,
        urlAllowed: (String?) -> Boolean
    ): Boolean {
        val totalBytes = probe.totalBytes
        val host = probe.resolvedUrl.toHttpUrlOrNull()?.host.orEmpty()
        val connectionCap = DownloadAutoTuner.connectionCeiling(appContext)
        val startConnections = DownloadAutoTuner.startingConnections(appContext, host, connectionCap)
        val minSplitBytes = DownloadAutoTuner.MIN_AUTO_PART_BYTES

        val restoredRanges = loadResumableRanges(prefs, partFile, versionCode, totalBytes, probe.validator)
        val ranges: MutableList<PartRange> = if (restoredRanges != null) {
            restoredRanges
        } else {
            clearPartialState(prefs, partFile)
            partFile.parentFile?.mkdirs()
            RandomAccessFile(partFile, "rw").use { it.setLength(totalBytes) }
            val bySize = (totalBytes / minSplitBytes).coerceAtMost(DownloadAutoTuner.MAX_AUTO_PARTS.toLong()).toInt()
            val initialParts = maxOf(1, minOf(maxOf(startConnections, 8), bySize))
            PartMap.equal(totalBytes, initialParts, 0L, "")
        }

        downloadedBytes.set(ranges.sumOf { it.done.get() })
        if (ranges.all { it.complete }) return false

        val lock = Any()
        val activeUrl = AtomicReference(probe.resolvedUrl)
        val lastUrlRefreshAt = AtomicLong(0L)
        val ceiling = AtomicInteger(startConnections)
        val maxSafe = AtomicInteger(connectionCap)
        val refused = AtomicInteger(0)
        val wholeFileAnswers = AtomicInteger(0)
        val rateLimitUntil = AtomicLong(0L)
        val activeWorkers = AtomicInteger(0)
        val stopped = AtomicBoolean(false)
        val fallbackSingle = AtomicBoolean(false)
        val lastError = AtomicReference<String?>(null)
        val autoController = AutoConcurrencyController(ceiling, { maxSafe.get() }) { 0L }

        val writer = DownloadFileWriter(RandomAccessFile(partFile, "rw").channel, IO_WRITE_BUFFER_BYTES)

        fun allowedWorkers(): Int = (ceiling.get() - refused.get()).coerceAtLeast(1)
        fun streamingConnections(): Int = synchronized(lock) { ranges.count { it.call != null && it.lastDataAt > 0L } }
        fun snapshot(): List<PartRange> = synchronized(lock) { ranges.toList() }
        fun cancelLiveCalls() = snapshot().forEach { it.call?.cancel() }
        fun allComplete(): Boolean = synchronized(lock) { ranges.all { it.complete } }
        fun hasWaitingRanges(): Boolean = synchronized(lock) { ranges.any { !it.active && !it.complete } }
        fun canSplitMore(): Boolean = ranges.size < DownloadAutoTuner.MAX_AUTO_PARTS

        fun saveCheckpoint() {
            val encoded = synchronized(lock) { PartMap.encode(ranges) }
            prefs.edit()
                .putLong(KEY_PART_VERSION_CODE, versionCode)
                .putLong(KEY_PART_TOTAL_BYTES, totalBytes)
                .putString(KEY_PART_ETAG, probe.validator.orEmpty())
                .putString(KEY_PART_MAP, encoded)
                .apply()
        }

        fun splitRange(victim: PartRange): PartRange? = synchronized(victim) {
            val position = victim.position
            val remaining = victim.end - position + 1
            if (remaining < minSplitBytes * 2 || !canSplitMore()) null else {
                val middle = position + remaining / 2
                val piece = PartRange(middle, victim.end, 0L).also { it.active = true }
                victim.end = middle - 1
                ranges.add(ranges.indexOf(victim) + 1, piece)
                piece
            }
        }

        fun claim(): PartRange? = synchronized(lock) {
            val now = System.currentTimeMillis()
            val free = ranges.firstOrNull { !it.active && !it.complete && it.retryAt <= now }
            if (free != null) {
                free.active = true
                free
            } else {
                val victim = if (canSplitMore()) {
                    ranges.filter { it.active && it.remaining >= minSplitBytes * 2 }.maxByOrNull { it.remaining }
                } else null
                if (victim == null) null else splitRange(victim)
            }
        }

        fun absorbNext(range: PartRange): Boolean = synchronized(lock) {
            val next = ranges.getOrNull(ranges.indexOf(range) + 1)
            if (next == null || next.active || next.done.get() != 0L) false else {
                synchronized(range) { range.end = next.end }
                ranges.remove(next)
                true
            }
        }

        fun hasWork(): Boolean = synchronized(lock) {
            val splittable = canSplitMore()
            ranges.any { !it.complete && (!it.active || (splittable && it.remaining >= minSplitBytes * 2)) }
        }

        fun receive(range: PartRange, call: Call): SliceResult {
            val startDone = range.done.get()
            call.execute().use { response ->
                val retryAfter = parseRetryAfterSeconds(response.header("Retry-After"))
                when {
                    response.code == 429 || response.code == 503 ->
                        return SliceResult.RateLimited(retryAfter, response.code)
                    response.code == 403 || response.code == 410 ->
                        return SliceResult.RefreshUrl
                    response.code == 200 ->
                        return if (wholeFileAnswers.incrementAndGet() >= MAX_WHOLE_FILE_ANSWERS) {
                            SliceResult.NoRangeSupport
                        } else {
                            SliceResult.Failed("Server sent HTTP 200 instead of 206")
                        }
                    response.code != 206 ->
                        return SliceResult.Failed("HTTP ${response.code}")
                    else -> wholeFileAnswers.set(0)
                }

                val contentRange = ContentRangeInfo.parse(response.header("Content-Range"))
                if (contentRange != null) {
                    if (contentRange.total != null && contentRange.total != totalBytes) {
                        return SliceResult.Failed("Remote file size changed")
                    }
                    if (contentRange.start != range.position) {
                        return SliceResult.Failed("Unexpected range start ${contentRange.start} != ${range.position}")
                    }
                }

                val reader = BatchedReader(response.body.byteStream(), ByteArray(IO_READ_BUFFER_BYTES))
                range.lastDataAt = System.currentTimeMillis()
                while (true) {
                    if (stopped.get() || Thread.currentThread().isInterrupted) return SliceResult.Stopped
                    if (range.remaining == 0L && !absorbNext(range)) break
                    val wanted = minOf(range.remaining, IO_READ_BUFFER_BYTES.toLong()).toInt()
                    if (wanted <= 0) break
                    val read = reader.fill(wanted)
                    if (read == -1) break
                    val written = synchronized(range) {
                        val allowed = range.end - range.position + 1
                        if (allowed <= 0L) 0 else {
                            val count = minOf(read.toLong(), allowed).toInt()
                            writer.write(range.position, reader.buffer, 0, count)
                            range.done.addAndGet(count.toLong())
                            count
                        }
                    }
                    if (written > 0) {
                        range.lastDataAt = System.currentTimeMillis()
                        downloadedBytes.addAndGet(written.toLong())
                        sessionBytes.addAndGet(written.toLong())
                    }
                    if (written < read) break
                }
            }
            return when {
                range.complete -> SliceResult.Done
                range.done.get() > startDone -> SliceResult.Ended
                else -> SliceResult.Failed("Connection closed early at ${range.position}")
            }
        }

        suspend fun refreshSignedUrlIfNeeded(): Boolean {
            val now = System.currentTimeMillis()
            val prev = lastUrlRefreshAt.get()
            if (now - prev < URL_REFRESH_COOLDOWN_MS) return true
            if (!lastUrlRefreshAt.compareAndSet(prev, now)) return true
            val refreshed = probeRangeSupport(originalUrl, rangedHttpClient, urlAllowed) ?: return false
            if (refreshed.totalBytes != totalBytes) return false
            activeUrl.set(refreshed.resolvedUrl)
            return true
        }

        suspend fun fetchSlice(range: PartRange): SliceResult {
            val startPos = range.position
            val endPos = range.end
            if (startPos > endPos) return SliceResult.Done
            val request = Request.Builder()
                .url(activeUrl.get())
                .header("Accept", "*/*")
                .header("Accept-Encoding", "identity")
                .header("Range", "bytes=$startPos-$endPos")
                .apply {
                    if (probe.validator != null) header("If-Range", probe.validator)
                }
                .build()
            val call = rangedHttpClient.newCall(request)
            range.call = call
            return try {
                if (stopped.get()) return SliceResult.Stopped
                withContext(DownloadDispatchers.network) {
                    runInterruptible { receive(range, call) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                when {
                    stopped.get() -> SliceResult.Stopped
                    range.stalled -> SliceResult.Stalled
                    else -> SliceResult.Failed(e.message ?: e.javaClass.simpleName)
                }
            } finally {
                range.lastDataAt = 0L
                range.call = null
            }
        }

        val lastProgressAt = AtomicLong(System.currentTimeMillis())
        val previousTotal = AtomicLong(downloadedBytes.get())
        var writeError: IOException? = null

        try {
            coroutineScope {
                val jobs = CopyOnWriteArrayList<Job>()

                fun spawnWorker() {
                    activeWorkers.incrementAndGet()
                    jobs += launch(DownloadDispatchers.network) {
                        try {
                            while (isActive && !stopped.get()) {
                                if (activeWorkers.get() > allowedWorkers()) break
                                val wait = rateLimitUntil.get() - System.currentTimeMillis()
                                if (wait > 0L) {
                                    delay(wait)
                                    continue
                                }
                                val range = claim()
                                if (range == null) {
                                    if (hasWaitingRanges()) {
                                        delay(250L)
                                        continue
                                    }
                                    break
                                }
                                val startDone = range.done.get()
                                range.stalled = false
                                val result = fetchSlice(range)
                                val now = System.currentTimeMillis()
                                when (result) {
                                    SliceResult.Done, SliceResult.Ended -> {
                                        range.failures = 0
                                    }
                                    SliceResult.Stopped -> Unit
                                    SliceResult.Stalled -> {
                                        range.failures++
                                        lastError.set("Slice stalled at ${range.position}")
                                        range.retryAt = now + STALL_RETRY_MS
                                    }
                                    SliceResult.NoRangeSupport -> {
                                        fallbackSingle.set(true)
                                        stopped.set(true)
                                    }
                                    SliceResult.RefreshUrl -> {
                                        range.failures++
                                        val ok = refreshSignedUrlIfNeeded()
                                        if (!ok) {
                                            lastError.set("Failed to refresh expired download URL")
                                            range.retryAt = now + minOf(MAX_BACKOFF_MS, 1000L shl (range.failures - 1).coerceIn(0, 4))
                                        } else {
                                            range.retryAt = now + 250L
                                        }
                                    }
                                    is SliceResult.RateLimited -> {
                                        val waitSec = (result.retryAfterSeconds ?: (3L shl range.failures.coerceAtMost(4)))
                                            .coerceIn(1L, MAX_RATE_LIMIT_WAIT_SEC)
                                        rateLimitUntil.updateAndGet { maxOf(it, now + waitSec * 1000L) }
                                        range.failures++
                                        range.retryAt = now + waitSec * 1000L
                                        lastError.set("HTTP ${result.code}")
                                        if (ceiling.get() > 1) {
                                            val shrunk = ceiling.updateAndGet { (it - 1).coerceAtLeast(1) }
                                            maxSafe.updateAndGet { minOf(it, shrunk) }
                                        }
                                    }
                                    is SliceResult.Failed -> {
                                        range.failures++
                                        lastError.set(result.message)
                                        val backoff = minOf(MAX_BACKOFF_MS, 1000L shl (range.failures - 1).coerceIn(0, 4)) +
                                            Random.nextLong(0L, 500L)
                                        range.retryAt = now + backoff
                                        val turnedAway = range.done.get() == startDone && streamingConnections() > 0
                                        if (turnedAway) {
                                            refused.updateAndGet { minOf(it + 1, ceiling.get() - 1).coerceAtLeast(0) }
                                        }
                                    }
                                }
                                synchronized(lock) { range.active = false }
                                if (range.failures >= GIVE_UP_FAILURES) {
                                    stopped.set(true)
                                    cancelLiveCalls()
                                    break
                                }
                            }
                        } finally {
                            activeWorkers.decrementAndGet()
                        }
                    }
                }

                val monitor = launch(Dispatchers.Default) {
                    var lastCheckpoint = System.currentTimeMillis()
                    while (isActive && !stopped.get()) {
                        delay(MONITOR_TICK_MS)
                        val now = System.currentTimeMillis()
                        val done = downloadedBytes.get()
                        if (done > previousTotal.get()) {
                            previousTotal.set(done)
                            lastProgressAt.set(now)
                        }

                        // Cancel any individually stalled slice so it reconnects without affecting others.
                        snapshot().forEach { r ->
                            val lastAt = r.lastDataAt
                            if (r.active && !r.stalled && lastAt > 0L && now - lastAt >= RANGE_STALL_MS) {
                                r.stalled = true
                                r.call?.cancel()
                            }
                        }

                        val blocked = rateLimitUntil.get() > now || refused.get() > 0
                        autoController.onTick(now, done, canGrow = hasWork(), blocked = blocked)

                        while (activeWorkers.get() < allowedWorkers() && hasWork() && !stopped.get()) {
                            spawnWorker()
                        }

                        if (now - lastCheckpoint >= CHECKPOINT_INTERVAL_MS) {
                            lastCheckpoint = now
                            withContext(Dispatchers.IO) {
                                runQuietly { writer.flush() }
                                saveCheckpoint()
                            }
                        }

                        if (writer.failure != null) {
                            stopped.set(true)
                            cancelLiveCalls()
                            break
                        }

                        if (now - lastProgressAt.get() >= NO_PROGRESS_LIMIT_MS && !allComplete()) {
                            lastError.set("Update download stalled with no progress")
                            stopped.set(true)
                            cancelLiveCalls()
                            break
                        }

                        if (allComplete() && activeWorkers.get() == 0) break
                    }
                }

                repeat(allowedWorkers().coerceAtMost(ranges.size)) { spawnWorker() }
                while (jobs.any { it.isActive }) {
                    jobs.toList().forEach { it.join() }
                }
                monitor.cancel()
            }
        } catch (e: CancellationException) {
            stopped.set(true)
            cancelLiveCalls()
            throw e
        } finally {
            writeError = runCatching { writer.finish() }.getOrElse { it as? IOException ?: IOException(it) }
            if (!allComplete() && !fallbackSingle.get()) {
                runQuietly { saveCheckpoint() }
            }
        }

        if (fallbackSingle.get()) return true
        writeError?.let { throw it }
        if (!allComplete()) {
            throw IOException(lastError.get() ?: "Incomplete parallel update download")
        }

        DownloadAutoTuner.rememberConnections(appContext, host, ceiling.get())
        return false
    }

    private fun loadResumableRanges(
        prefs: SharedPreferences,
        partFile: File,
        versionCode: Long,
        totalBytes: Long,
        validator: String?
    ): MutableList<PartRange>? {
        if (!partFile.exists() || partFile.length() != totalBytes) return null
        if (prefs.getLong(KEY_PART_VERSION_CODE, -1L) != versionCode) return null
        if (prefs.getLong(KEY_PART_TOTAL_BYTES, -1L) != totalBytes) return null
        val savedValidator = prefs.getString(KEY_PART_ETAG, "").orEmpty()
        if (validator != null && savedValidator.isNotEmpty() && savedValidator != validator) return null
        val encoded = prefs.getString(KEY_PART_MAP, null) ?: return null
        return PartMap.decode(encoded, totalBytes)
    }

    private suspend fun downloadSingleStream(
        url: String,
        partFile: File,
        downloadedBytes: AtomicLong,
        sessionBytes: AtomicLong,
        totalBytes: AtomicLong,
        singleHttpClient: OkHttpClient
    ) {
        val request = Request.Builder()
            .url(url)
            .header("Accept-Encoding", "identity")
            .build()
        val call = singleHttpClient.newCall(request)
        currentCoroutineContext()[Job]?.invokeOnCompletion { call.cancel() }
        withContext(DownloadDispatchers.network) {
            runInterruptible {
                call.execute().use { response ->
                    if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                    val body = response.body
                    val contentLength = body.contentLength()
                    if (contentLength > 0L) totalBytes.set(contentLength)
                    partFile.parentFile?.mkdirs()
                    body.byteStream().use { input ->
                        BufferedOutputStream(partFile.outputStream(), IO_WRITE_BUFFER_BYTES).use { output ->
                            val buffer = ByteArray(IO_READ_BUFFER_BYTES)
                            var bytes: Int
                            while (input.read(buffer).also { bytes = it } != -1) {
                                output.write(buffer, 0, bytes)
                                downloadedBytes.addAndGet(bytes.toLong())
                                sessionBytes.addAndGet(bytes.toLong())
                            }
                            output.flush()
                        }
                    }
                }
            }
        }
    }
}
