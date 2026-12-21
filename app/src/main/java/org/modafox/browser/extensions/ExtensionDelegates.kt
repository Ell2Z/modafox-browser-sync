package org.modafox.browser.extensions

import android.content.Context
import android.webkit.MimeTypeMap
import androidx.preference.PreferenceManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.modafox.browser.browser.webview.ModaFoxGecko
import org.modafox.browser.downloads.DownloadBlobStore
import org.modafox.browser.downloads.DownloadCategories
import org.modafox.browser.downloads.DownloadFilenameResolver
import org.modafox.browser.downloads.DownloadItem
import org.modafox.browser.downloads.DownloadStatus
import org.modafox.browser.downloads.ModaFoxDownloadManager
import org.modafox.browser.downloads.ResponseDownloads
import org.modafox.browser.history.SearchHistoryManager
import org.modafox.browser.privacy.BrowsingDataCleaner
import org.modafox.browser.privacy.BrowsingDataType
import org.modafox.browser.settings.downloads.DownloadSettingsKeys
import org.modafox.browser.tabs.TabSessionManager
import org.modafox.browser.util.runQuietly
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoWebExecutor
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtension.BrowsingDataDelegate
import org.mozilla.geckoview.WebExtension.Download
import org.mozilla.geckoview.WebExtensionController
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

internal object ExtensionDownloadBridge {

    private val nextExtId = AtomicInteger(1000)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val tracked = ConcurrentHashMap<Int, TrackedDownload>()
    @Volatile private var observerJob: Job? = null
    @Volatile private var executor: GeckoWebExecutor? = null

    private data class TrackedDownload(
        val download: Download,
        val startTime: Long,
        val mime: String?,
        val referrer: String?,
        @Volatile var lastBytes: Long = -1L,
        @Volatile var lastStatus: DownloadStatus? = null,
        @Volatile var lastUpdateAt: Long = 0L
    )

    private fun webExecutor(): GeckoWebExecutor =
        executor ?: synchronized(this) {
            executor ?: GeckoWebExecutor(ModaFoxGecko.runtime).also { executor = it }
        }

    private fun sanitizeRequestedFilename(raw: String?): String? {
        val trimmed = raw?.trim()?.replace('\\', '/') ?: return null
        if (trimmed.isEmpty()) return null
        val leaf = trimmed.substringAfterLast('/').trim()
        if (leaf.isEmpty() || leaf == "." || leaf == "..") return null
        val clean = leaf.replace(Regex("[\\x00-\\x1F:*?\"<>|]"), "_").trim()
        return clean.takeIf { it.isNotEmpty() && it != "." && it != ".." }
    }

    private fun inferMime(filename: String?, fallback: String? = null): String {
        val ext = filename?.substringAfterLast('.', "")?.lowercase().orEmpty()
        if (ext.isNotEmpty()) {
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)?.let { return it }
        }
        return fallback?.takeIf { it.isNotBlank() } ?: "application/octet-stream"
    }

    private fun infoOf(
        filename: String,
        mime: String?,
        referrer: String?,
        startTime: Long,
        state: Int,
        bytesReceived: Long = 0L,
        totalBytes: Long = -1L,
        fileSize: Long = -1L,
        fileExists: Boolean = false,
        paused: Boolean = false,
        canResume: Boolean = false,
        endTime: Long? = null,
        error: Int? = null
    ): Download.Info = object : Download.Info {
        override fun bytesReceived(): Long = bytesReceived
        override fun canResume(): Boolean = canResume
        override fun endTime(): Long? = endTime
        override fun error(): Int? = error
        override fun estimatedEndTime(): Long? = null
        override fun fileExists(): Boolean = fileExists
        override fun filename(): String = filename
        override fun fileSize(): Long = fileSize
        override fun mime(): String = mime.orEmpty()
        override fun paused(): Boolean = paused
        override fun referrer(): String = referrer.orEmpty()
        override fun startTime(): Long = startTime
        override fun state(): Int = state
        override fun totalBytes(): Long = totalBytes
    }

    private fun pushUpdate(download: Download, info: Download.Info) {
        ModaFoxGecko.main.post {
            runQuietly { download.update(info) }
        }
    }

    private fun ensureObserver() {
        if (observerJob?.isActive == true) return
        synchronized(this) {
            if (observerJob?.isActive == true) return
            observerJob = scope.launch {
                ModaFoxDownloadManager.downloadsFlow.collect { items ->
                    if (tracked.isEmpty()) return@collect
                    val byId = HashMap<Int, DownloadItem>(items.size)
                    for (item in items) byId[item.id] = item
                    val now = System.currentTimeMillis()
                    val finishedIds = ArrayList<Int>()
                    for ((itemId, entry) in tracked) {
                        val item = byId[itemId]
                        if (item == null) {
                            pushUpdate(
                                entry.download,
                                infoOf(
                                    filename = "",
                                    mime = entry.mime,
                                    referrer = entry.referrer,
                                    startTime = entry.startTime,
                                    state = Download.STATE_INTERRUPTED,
                                    endTime = now,
                                    error = Download.INTERRUPT_REASON_USER_CANCELED
                                )
                            )
                            finishedIds.add(itemId)
                            continue
                        }
                        val statusChanged = item.status != entry.lastStatus
                        val bytesChanged = item.bytesDownloaded != entry.lastBytes
                        val terminal = item.status == DownloadStatus.COMPLETE || item.status == DownloadStatus.FAILED
                        if (!terminal && !statusChanged && (!bytesChanged || now - entry.lastUpdateAt < 400L)) {
                            continue
                        }
                        entry.lastStatus = item.status
                        entry.lastBytes = item.bytesDownloaded
                        entry.lastUpdateAt = now

                        val state = when (item.status) {
                            DownloadStatus.COMPLETE -> Download.STATE_COMPLETE
                            DownloadStatus.FAILED -> Download.STATE_INTERRUPTED
                            else -> Download.STATE_IN_PROGRESS
                        }
                        val size = when {
                            item.totalBytes > 0L -> item.totalBytes
                            item.file?.isFile == true -> item.file.length()
                            item.bytesDownloaded > 0L -> item.bytesDownloaded
                            else -> -1L
                        }
                        val resolvedPath = item.file?.absolutePath ?: item.filename
                        val exists = item.status == DownloadStatus.COMPLETE &&
                            (item.file?.exists() == true || !item.contentUri.isNullOrBlank())
                        pushUpdate(
                            entry.download,
                            infoOf(
                                filename = resolvedPath,
                                mime = entry.mime ?: inferMime(item.filename),
                                referrer = entry.referrer ?: item.referer.takeIf { it.isNotBlank() },
                                startTime = entry.startTime,
                                state = state,
                                bytesReceived = item.bytesDownloaded,
                                totalBytes = item.totalBytes,
                                fileSize = size,
                                fileExists = exists,
                                paused = item.status == DownloadStatus.PAUSED,
                                canResume = item.status == DownloadStatus.PAUSED && item.resumable,
                                endTime = if (terminal) item.completedAt.takeIf { it > 0L } ?: now else null,
                                error = if (item.status == DownloadStatus.FAILED) Download.INTERRUPT_REASON_NETWORK_FAILED else null
                            )
                        )
                        if (terminal) finishedIds.add(itemId)
                    }
                    finishedIds.forEach { tracked.remove(it) }
                }
            }
        }
    }

    private fun track(itemId: Int, download: Download, startTime: Long, mime: String?, referrer: String?) {
        tracked[itemId] = TrackedDownload(download, startTime, mime, referrer)
        ensureObserver()
    }

    fun createDelegate(appContext: Context, controller: WebExtensionController): WebExtension.DownloadDelegate =
        object : WebExtension.DownloadDelegate {
            override fun onDownload(
                source: WebExtension,
                request: WebExtension.DownloadRequest
            ): GeckoResult<WebExtension.DownloadInitData> {
                val req = request.request
                val uri = req.uri
                val allowedScheme = uri.startsWith("http://", true) ||
                    uri.startsWith("https://", true) ||
                    uri.startsWith("blob:", true) ||
                    uri.startsWith("data:", true) ||
                    uri.startsWith("moz-extension:", true)
                if (!allowedScheme) {
                    return GeckoResult.fromException(IllegalArgumentException("Unsupported download URI scheme"))
                }
                val startTime = System.currentTimeMillis()
                val requestedName = sanitizeRequestedFilename(request.filename)
                val initialName = requestedName ?: DownloadFilenameResolver.resolve(
                    if (ResponseDownloads.isInline(uri)) "" else uri,
                    null,
                    null
                )
                val initialMime = inferMime(initialName)
                val gvDownload = controller.createDownload(nextExtId.incrementAndGet())
                    ?: return GeckoResult.fromException(IllegalStateException("Unable to create extension download"))
                val initInfo = infoOf(
                    filename = initialName,
                    mime = initialMime,
                    referrer = req.referrer,
                    startTime = startTime,
                    state = Download.STATE_IN_PROGRESS
                )

                val useGeckoFetch = ResponseDownloads.isInline(uri) ||
                    uri.startsWith("moz-extension:", true) ||
                    !req.method.equals("GET", true) ||
                    req.body != null ||
                    req.headers.isNotEmpty() ||
                    (request.downloadFlags and GeckoWebExecutor.FETCH_FLAGS_PRIVATE) != 0

                if (useGeckoFetch) {
                    fetchAndEnqueueBlob(appContext, request, gvDownload, requestedName, initialName, startTime)
                } else {
                    enqueueHttpDownload(appContext, request, gvDownload, initialName, initialMime, startTime)
                }
                return GeckoResult.fromValue(WebExtension.DownloadInitData(gvDownload, initInfo))
            }
        }

    private fun fetchAndEnqueueBlob(
        appContext: Context,
        request: WebExtension.DownloadRequest,
        gvDownload: Download,
        requestedName: String?,
        fallbackName: String,
        startTime: Long
    ) {
        val req = request.request
        fun fail(reason: Int) {
            pushUpdate(
                gvDownload,
                infoOf(
                    filename = fallbackName,
                    mime = inferMime(fallbackName),
                    referrer = req.referrer,
                    startTime = startTime,
                    state = Download.STATE_INTERRUPTED,
                    endTime = System.currentTimeMillis(),
                    error = reason
                )
            )
        }

        webExecutor().fetch(req, request.downloadFlags).accept(
            { response ->
                if (response == null) {
                    fail(Download.INTERRUPT_REASON_NETWORK_FAILED)
                    return@accept
                }
                val status = response.statusCode
                if (!request.allowHttpErrors && status >= 400) {
                    runQuietly { response.body?.close() }
                    val reason = when (status) {
                        401 -> Download.INTERRUPT_REASON_SERVER_UNAUTHORIZED
                        403 -> Download.INTERRUPT_REASON_SERVER_FORBIDDEN
                        else -> Download.INTERRUPT_REASON_SERVER_FAILED
                    }
                    fail(reason)
                    return@accept
                }
                val body = response.body
                if (body == null) {
                    fail(Download.INTERRUPT_REASON_NETWORK_FAILED)
                    return@accept
                }
                fun header(name: String): String? =
                    response.headers.entries.firstOrNull { it.key.equals(name, true) }?.value
                val mime = header("Content-Type")?.substringBefore(';')?.trim()?.takeIf { it.isNotEmpty() }
                    ?: req.uri.takeIf { it.startsWith("data:", true) }
                        ?.substringAfter(':')?.substringBefore(',')?.substringBefore(';')?.trim()?.takeIf { it.contains('/') }
                    ?: inferMime(requestedName ?: fallbackName)
                val finalName = requestedName ?: DownloadFilenameResolver.resolve(
                    if (ResponseDownloads.isInline(response.uri)) "" else response.uri,
                    header("Content-Disposition"),
                    mime
                )
                ModaFoxGecko.io.execute {
                    val blob = runCatching { body.use { DownloadBlobStore.fromStream(appContext, it) } }.getOrNull()
                    if (blob == null) {
                        fail(Download.INTERRUPT_REASON_FILE_FAILED)
                        return@execute
                    }
                    ModaFoxGecko.main.post {
                        val host = ModaFoxExtensions.currentActivityContext()
                        ModaFoxDownloadManager.enqueueBlob(
                            context = host,
                            blob = blob,
                            filename = finalName,
                            mimeType = mime,
                            onEnqueued = { itemId -> track(itemId, gvDownload, startTime, mime, req.referrer) }
                        )
                    }
                }
            },
            {
                fail(Download.INTERRUPT_REASON_NETWORK_FAILED)
            }
        )
    }

    private fun enqueueHttpDownload(
        appContext: Context,
        request: WebExtension.DownloadRequest,
        gvDownload: Download,
        filename: String,
        mime: String,
        startTime: Long
    ) {
        val req = request.request
        val anonymous = (request.downloadFlags and GeckoWebExecutor.FETCH_FLAGS_ANONYMOUS) != 0
        fun dispatch(cookies: String) {
            ModaFoxGecko.main.post {
                val host = ModaFoxExtensions.currentActivityContext()
                val prefs = PreferenceManager.getDefaultSharedPreferences(appContext)
                val locationMode = prefs.getString(DownloadSettingsKeys.PREF_DOWNLOAD_LOCATION_MODE, DownloadSettingsKeys.MODE_DEFAULT)
                    ?: DownloadSettingsKeys.MODE_DEFAULT
                val customUri = prefs.getString(DownloadSettingsKeys.PREF_DOWNLOAD_CUSTOM_URI, null)
                ModaFoxDownloadManager.enqueue(
                    context = host,
                    url = req.uri,
                    filename = filename,
                    userAgent = ModaFoxGecko.defaultUserAgent(),
                    referer = req.referrer.orEmpty(),
                    cookies = cookies,
                    locationMode = locationMode,
                    customLocationUri = customUri,
                    categorizeEnabled = DownloadCategories.isEnabled(appContext),
                    onEnqueued = { itemId -> track(itemId, gvDownload, startTime, mime, req.referrer) }
                )
            }
        }
        if (anonymous) {
            dispatch("")
        } else {
            val storeId = ModaFoxGecko.cookieStoreFor(org.modafox.browser.profiles.ActiveProfile.id(appContext))
            ModaFoxGecko.cookiesAsync(req.uri, storeId) { cookies -> dispatch(cookies) }
        }
    }
}

internal object ExtensionBrowsingDataBridge {

    fun createDelegate(appContext: Context): BrowsingDataDelegate =
        object : BrowsingDataDelegate {
            override fun onGetSettings(): GeckoResult<BrowsingDataDelegate.Settings> {
                val range = BrowsingDataCleaner.savedRange(appContext)
                val selection = BrowsingDataCleaner.savedSelection(appContext)
                val sinceSeconds = (range.since() / 1000L).coerceAtLeast(0L).toInt()
                val toggleable = BrowsingDataDelegate.Type.HISTORY or
                    BrowsingDataDelegate.Type.DOWNLOADS or
                    BrowsingDataDelegate.Type.COOKIES or
                    BrowsingDataDelegate.Type.CACHE or
                    BrowsingDataDelegate.Type.LOCAL_STORAGE or
                    BrowsingDataDelegate.Type.FORM_DATA or
                    BrowsingDataDelegate.Type.PASSWORDS
                var selected = 0L
                if (BrowsingDataType.HISTORY in selection) selected = selected or BrowsingDataDelegate.Type.HISTORY
                if (BrowsingDataType.COOKIES in selection) {
                    selected = selected or BrowsingDataDelegate.Type.COOKIES or BrowsingDataDelegate.Type.LOCAL_STORAGE
                }
                if (BrowsingDataType.CACHE in selection) selected = selected or BrowsingDataDelegate.Type.CACHE
                return GeckoResult.fromValue(BrowsingDataDelegate.Settings(sinceSeconds, toggleable, selected))
            }

            override fun onClearHistory(sinceUnixTimestamp: Long): GeckoResult<Void> {
                val result = GeckoResult<Void>()
                val sinceMillis = if (sinceUnixTimestamp <= 0L) 0L else sinceUnixTimestamp * 1000L
                ModaFoxGecko.io.execute {
                    runQuietly {
                        if (sinceMillis <= 0L) {
                            SearchHistoryManager.clear(appContext)
                            TabSessionManager.clearClosed(appContext)
                        } else {
                            SearchHistoryManager.deleteSince(appContext, sinceMillis)
                            TabSessionManager.deleteClosedSince(appContext, sinceMillis)
                        }
                        BrowsingDataCleaner.markDataCleared()
                    }
                    ModaFoxGecko.main.post { result.complete(null) }
                }
                return result
            }

            override fun onClearDownloads(sinceUnixTimestamp: Long): GeckoResult<Void> {
                val sinceMillis = if (sinceUnixTimestamp <= 0L) 0L else sinceUnixTimestamp * 1000L
                runQuietly { ModaFoxDownloadManager.removeDownloadsSince(appContext, sinceMillis) }
                return GeckoResult.fromValue(null)
            }

            override fun onClearFormData(sinceUnixTimestamp: Long): GeckoResult<Void> =
                GeckoResult.fromValue(null)

            override fun onClearPasswords(sinceUnixTimestamp: Long): GeckoResult<Void> =
                GeckoResult.fromValue(null)
        }
}
