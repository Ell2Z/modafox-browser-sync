package org.modafox.browser.update

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.preference.PreferenceManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.CacheControl
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.modafox.browser.BrandConfig
import org.modafox.browser.BuildConfig
import org.modafox.browser.R
import org.modafox.browser.ui.OverlayHostActivity
import org.modafox.browser.ui.theme.ModaFoxComposeTheme
import org.modafox.browser.util.formatFileSize
import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.ZipFile
import org.modafox.browser.util.runQuietly

object UpdateChecker {

    private val MANIFEST_URL: String
        get() = if (BuildConfig.UPDATE_CHANNEL == "beta") BrandConfig.UPDATE_BETA_URL else BrandConfig.UPDATE_STABLE_URL

    private const val PREFS_NAME = "update_prefs"
    private const val KEY_SKIPPED_VERSION_CODE = "skipped_version_code"
    private const val KEY_SKIPPED_VERSION_NAME = "skipped_version_name"
    private const val KEY_CACHED_APK_VERSION_CODE = "cached_apk_version_code"
    private const val KEY_LAST_CHECKED_AT = "last_checked_at"
    private const val ARCH_UNIVERSAL = "universal"

    private const val SILENT_CHECK_COOLDOWN_MS = 3L * 60L * 60L * 1000L
    private const val PROGRESS_TICK_MS = 200L
    private const val PARALLEL_CONNECTIONS = 4
    private const val PARALLEL_MIN_BYTES = 4L * 1024L * 1024L
    private const val IO_READ_BUFFER_BYTES = 128 * 1024
    private const val IO_WRITE_BUFFER_BYTES = 256 * 1024
    private val KNOWN_ABIS = setOf("arm64-v8a", "armeabi-v7a", "x86_64")

    private val checking = AtomicBoolean(false)
    @Volatile private var cachedArchInfo: Pair<String, Boolean>? = null

    private val ALLOWED_UPDATE_HOSTS = setOf(
        "raw.githubusercontent.com",
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com"
    )

    private fun isAllowedUpdateHost(host: String?): Boolean {
        val h = host?.lowercase() ?: return false
        return h in ALLOWED_UPDATE_HOSTS
    }

    private fun isAllowedUpdateUrl(url: String?): Boolean {
        if (url.isNullOrBlank() || !url.startsWith("https://", ignoreCase = true)) return false
        val host = runCatching { Uri.parse(url).host }.getOrNull()
        return isAllowedUpdateHost(host)
    }

    private val client = OkHttpClient.Builder()
        .dispatcher(Dispatcher().apply { maxRequestsPerHost = 8 })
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

    private class ChecksumMismatchException : IOException("APK SHA-256 verification failed")

    private fun scopeFor(activity: Activity): CoroutineScope =
        (activity as? LifecycleOwner)?.lifecycleScope ?: CoroutineScope(Dispatchers.Main.immediate)

    private fun isActivityAlive(activity: Activity): Boolean =
        !activity.isFinishing && !activity.isDestroyed

    fun installedArchLabel(context: Context): String = getInstalledAppArch(context).first

    private fun mountFlow(activity: Activity): UpdateFlowState {
        val host = activity as? OverlayHostActivity
            ?: return UpdateFlowState(hideStatusBar = false, hideSystemNavigation = false)
        val prefs = PreferenceManager.getDefaultSharedPreferences(activity)
        val theme = prefs.getString("app_theme", "system") ?: "system"
        val state = UpdateFlowState(
            hideStatusBar = prefs.getBoolean("hide_status_bar", false),
            hideSystemNavigation = prefs.getBoolean("hide_system_navigation", false)
        )

        val dismiss: () -> Unit = {
            state.checkJob?.cancel()
            state.downloadJob?.cancel()
            state.step = UpdateFlowStep.None
            if (isActivityAlive(activity)) host.overlayContent = null
        }

        host.overlayContent = {
            ModaFoxComposeTheme(theme = theme) {
                UpdateFlowHost(
                    state = state,
                    onDismiss = dismiss,
                    onSkip = { versionCode, versionName ->
                        activity.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                            .edit()
                            .putLong(KEY_SKIPPED_VERSION_CODE, versionCode)
                            .putString(KEY_SKIPPED_VERSION_NAME, versionName)
                            .apply()
                        dismiss()
                    },
                    onDownload = { version, url, versionCode, expectedSha256 ->
                        startDownload(activity, version, url, versionCode, expectedSha256, state, dismiss)
                    },
                    onViewGithub = {
                        runQuietly {
                            activity.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(BrandConfig.GITHUB_RELEASES_URL))
                            )
                        }
                        dismiss()
                    },
                    onCancelCheck = { dismiss() },
                    onCancelDownload = {
                        state.downloadJob?.cancel()
                        dismiss()
                    },
                    onOpenInstallSettings = {
                        openUnknownSourcesSettings(activity)
                    },
                    onRetryInstall = { apkFile ->
                        tryInstallApk(activity, apkFile, state, dismiss)
                    }
                )
            }
        }
        return state
    }

    fun check(
        activity: Activity,
        silent: Boolean
    ) {
        val updatePrefs = activity.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (silent) {
            val elapsed = System.currentTimeMillis() - updatePrefs.getLong(KEY_LAST_CHECKED_AT, 0L)
            if (elapsed in 0 until SILENT_CHECK_COOLDOWN_MS) {
                return
            }
        }

        if (!checking.compareAndSet(false, true)) {
            return
        }

        val flowState = if (!silent && isActivityAlive(activity)) {
            mountFlow(activity).apply { step = UpdateFlowStep.Checking }
        } else {
            null
        }

        val job = scopeFor(activity).launch {
            try {
                val json = withContext(Dispatchers.IO) { fetchJson(MANIFEST_URL) }

                updatePrefs.edit().putLong(KEY_LAST_CHECKED_AT, System.currentTimeMillis()).apply()

                val remoteVersion = json.getString("version")
                val remoteVersionCode = json.getLong("versionCode")
                val changelog = json.optString("changelog", "")
                val downloads = json.getJSONObject("downloads")
                val checksums = json.optJSONObject("sha256")

                val (installedArch, isUniversalInstall) = withContext(Dispatchers.IO) {
                    getInstalledAppArch(activity)
                }
                val (resolvedArchKey, downloadUrl) = resolveDownloadTarget(downloads, installedArch, isUniversalInstall)
                val expectedSha256 = resolvedArchKey
                    ?.let { checksums?.optString(it) }
                    ?.trim()
                    ?.takeIf { it.length == 64 && it.all { ch -> ch in '0'..'9' || ch in 'a'..'f' || ch in 'A'..'F' } }
                val safeDownloadUrl = downloadUrl
                    ?.takeIf { isAllowedUpdateUrl(it) && expectedSha256 != null }

                val packageInfo = activity.packageManager.getPackageInfo(activity.packageName, 0)
                val currentVersionName = packageInfo.versionName.orEmpty().ifEmpty { "1.0.0" }
                val currentVersionCode = PackageInfoCompat.getLongVersionCode(packageInfo)

                val skippedVersionCode = updatePrefs.getLong(KEY_SKIPPED_VERSION_CODE, -1L)
                withContext(Dispatchers.IO) { cleanStaleApk(activity, currentVersionCode) }

                val hasUpdate = remoteVersionCode > currentVersionCode
                val isSkipped = silent && remoteVersionCode == skippedVersionCode

                if (!isActivityAlive(activity)) return@launch

                if (hasUpdate && !isSkipped) {
                    if (silent && (activity as? OverlayHostActivity)?.overlayContent != null) return@launch
                    val available = UpdateFlowStep.Available(
                        version = remoteVersion,
                        currentVersion = currentVersionName,
                        versionCode = remoteVersionCode,
                        changelog = changelog.trim(),
                        downloadUrl = safeDownloadUrl,
                        expectedSha256 = expectedSha256
                    )
                    val state = flowState ?: mountFlow(activity)
                    state.step = available
                } else if (!silent) {
                    val state = flowState ?: mountFlow(activity)
                    state.step = UpdateFlowStep.NoUpdate
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                if (isActivityAlive(activity) && !silent) {
                    val state = flowState ?: mountFlow(activity)
                    state.step = UpdateFlowStep.CheckFailed
                }
            } finally {
                checking.set(false)
            }
        }
        flowState?.checkJob = job
    }

    private fun fetchJson(url: String): JSONObject {
        val request = Request.Builder()
            .url(url)
            .cacheControl(CacheControl.FORCE_NETWORK)
            .header("Cache-Control", "no-cache")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val body = response.body.string()
            return JSONObject(body)
        }
    }

    private fun resolveDownloadTarget(
        downloads: JSONObject,
        arch: String,
        isUniversal: Boolean
    ): Pair<String?, String?> {
        if (isUniversal) {
            for (abi in Build.SUPPORTED_ABIS) {
                if (abi in KNOWN_ABIS) {
                    val nativeUrl = downloads.optString(abi).takeIf { it.isNotEmpty() }
                    if (nativeUrl != null) return Pair(abi, nativeUrl)
                }
            }
        }
        val primaryKey = if (isUniversal) ARCH_UNIVERSAL else arch
        val fallbackKey = if (isUniversal) arch else ARCH_UNIVERSAL
        val primaryUrl = downloads.optString(primaryKey).takeIf { it.isNotEmpty() }
        if (primaryUrl != null) return Pair(primaryKey, primaryUrl)
        val fallbackUrl = downloads.optString(fallbackKey).takeIf { it.isNotEmpty() }
        if (fallbackUrl != null) return Pair(fallbackKey, fallbackUrl)
        return Pair(null, null)
    }

    private fun getInstalledAppArch(context: Context): Pair<String, Boolean> {
        cachedArchInfo?.let { return it }
        val appInfo = context.applicationInfo
        val apkPaths = mutableListOf(appInfo.sourceDir)
        appInfo.splitSourceDirs?.let { apkPaths.addAll(it) }

        val foundAbis = mutableSetOf<String>()
        for (path in apkPaths) {
            if (path.isNullOrEmpty()) continue
            runQuietly {
                ZipFile(path).use { zip ->
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        val name = entries.nextElement().name
                        if (name.startsWith("lib/") && name.endsWith(".so")) {
                            val abi = name.removePrefix("lib/").substringBefore('/')
                            if (abi.isNotEmpty()) foundAbis.add(abi)
                        }
                    }
                }
            }
        }

        val isUniversal = foundAbis.size > 1
        val arch = when {
            isUniversal || foundAbis.isEmpty() -> ARCH_UNIVERSAL
            foundAbis.contains("arm64-v8a") -> "arm64-v8a"
            foundAbis.contains("armeabi-v7a") -> "armeabi-v7a"
            foundAbis.contains("x86_64") -> "x86_64"
            else -> ARCH_UNIVERSAL
        }
        return Pair(arch, isUniversal).also { cachedArchInfo = it }
    }

    private fun cleanStaleApk(activity: Activity, currentVersionCode: Long) {
        val prefs = activity.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val cachedVersionCode = prefs.getLong(KEY_CACHED_APK_VERSION_CODE, -1L)
        if (cachedVersionCode <= currentVersionCode) {
            val apkFile = File(activity.cacheDir, "updates/update.apk")
            if (apkFile.exists()) apkFile.delete()
            prefs.edit().remove(KEY_CACHED_APK_VERSION_CODE).apply()
        }
    }

    private fun startDownload(
        activity: Activity,
        version: String,
        downloadUrl: String,
        remoteVersionCode: Long,
        expectedSha256: String?,
        state: UpdateFlowState,
        dismiss: () -> Unit
    ) {
        val expectedSha256Valid = expectedSha256?.takeIf {
            it.length == 64 && it.all { ch -> ch in '0'..'9' || ch in 'a'..'f' || ch in 'A'..'F' }
        }
        if (!isAllowedUpdateUrl(downloadUrl) || expectedSha256Valid == null) {
            state.step = UpdateFlowStep.DownloadFailed(
                version = version,
                versionCode = remoteVersionCode,
                downloadUrl = downloadUrl,
                expectedSha256 = expectedSha256,
                checksumMismatch = false
            )
            return
        }

        val apkFile = File(activity.cacheDir, "updates/update.apk").also {
            it.parentFile?.mkdirs()
        }

        val prefs = activity.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val cachedVersionCode = prefs.getLong(KEY_CACHED_APK_VERSION_CODE, -1L)

        state.download.statusText = activity.getString(R.string.update_download_preparing)
        state.download.isIndeterminate = true
        state.download.isVerifying = false
        state.download.hasChecksum = true
        state.download.progressFraction = 0f
        state.download.percentage = 0
        state.download.sizeText = ""
        state.download.speedText = ""
        state.step = UpdateFlowStep.Downloading

        state.downloadJob = scopeFor(activity).launch {
            try {
                val cachedValid = withContext(Dispatchers.IO) {
                    if (apkFile.exists() && apkFile.length() > 0 && cachedVersionCode == remoteVersionCode) {
                        sha256OfFile(apkFile).equals(expectedSha256Valid, ignoreCase = true) &&
                            verifyApkPackageAndSignature(activity, apkFile, remoteVersionCode)
                    } else {
                        false
                    }
                }
                if (cachedValid) {
                    if (isActivityAlive(activity)) tryInstallApk(activity, apkFile, state, dismiss)
                    return@launch
                }

                withContext(Dispatchers.IO) {
                    apkFile.delete()
                    val downloadedBytes = AtomicLong(0L)
                    val totalBytes = AtomicLong(-1L)

                    val probe = probeRangeSupport(downloadUrl)
                    if (probe != null && probe.totalBytes > 0L) {
                        totalBytes.set(probe.totalBytes)
                    }

                    withContext(Dispatchers.Main) {
                        state.download.statusText = activity.getString(R.string.update_download_in_progress)
                        state.download.isIndeterminate = totalBytes.get() <= 0L
                    }

                    val progressJob = launch(Dispatchers.Main) {
                        var lastBytes = 0L
                        var lastTime = System.currentTimeMillis()
                        var smoothedBps = 0L
                        while (isActive) {
                            delay(PROGRESS_TICK_MS)
                            val now = System.currentTimeMillis()
                            val current = downloadedBytes.get()
                            val total = totalBytes.get()
                            val elapsed = now - lastTime
                            if (elapsed > 0L) {
                                val instantBps = ((current - lastBytes).coerceAtLeast(0L) * 1000L) / elapsed
                                smoothedBps = if (smoothedBps == 0L) instantBps
                                else (smoothedBps * 3L + instantBps * 2L) / 5L
                                lastBytes = current
                                lastTime = now
                            }
                            applyDownloadProgress(activity, state.download, current, total, smoothedBps)
                        }
                    }

                    try {
                        var parallelDone = false
                        if (probe != null && probe.totalBytes >= PARALLEL_MIN_BYTES) {
                            try {
                                downloadParallel(probe.resolvedUrl, probe.totalBytes, apkFile, downloadedBytes)
                                parallelDone = true
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: IOException) {
                                apkFile.delete()
                                downloadedBytes.set(0L)
                            }
                        }
                        if (!parallelDone) {
                            downloadSingleStream(
                                url = downloadUrl,
                                apkFile = apkFile,
                                downloadedBytes = downloadedBytes,
                                totalBytes = totalBytes
                            )
                        }
                    } finally {
                        progressJob.cancel()
                    }

                    val finalTotal = totalBytes.get()
                    val finalDownloaded = downloadedBytes.get()
                    if (finalTotal > 0L && finalDownloaded < finalTotal) {
                        throw IOException("Incomplete download ($finalDownloaded / $finalTotal)")
                    }

                    withContext(Dispatchers.Main) {
                        applyDownloadProgress(activity, state.download, finalDownloaded, finalTotal, 0L)
                        state.download.isVerifying = true
                        state.download.statusText = activity.getString(R.string.update_download_verifying)
                    }
                    val actualSha256 = sha256OfFile(apkFile)
                    if (!actualSha256.equals(expectedSha256Valid, ignoreCase = true)) {
                        throw ChecksumMismatchException()
                    }
                    if (!verifyApkPackageAndSignature(activity, apkFile, remoteVersionCode)) {
                        throw ChecksumMismatchException()
                    }
                }

                prefs.edit().putLong(KEY_CACHED_APK_VERSION_CODE, remoteVersionCode).apply()
                if (isActivityAlive(activity)) {
                    tryInstallApk(activity, apkFile, state, dismiss)
                }
            } catch (e: CancellationException) {
                withContext(Dispatchers.IO) { apkFile.delete() }
                throw e
            } catch (e: Exception) {
                withContext(Dispatchers.IO) { apkFile.delete() }
                if (isActivityAlive(activity)) {
                    state.step = UpdateFlowStep.DownloadFailed(
                        version = version,
                        versionCode = remoteVersionCode,
                        downloadUrl = downloadUrl,
                        expectedSha256 = expectedSha256,
                        checksumMismatch = e is ChecksumMismatchException
                    )
                }
            }
        }
    }

    private data class RangeProbe(val resolvedUrl: String, val totalBytes: Long)

    private suspend fun probeRangeSupport(downloadUrl: String): RangeProbe? = runCatching {
        val request = Request.Builder()
            .url(downloadUrl)
            .header("Range", "bytes=0-0")
            .build()
        val call = client.newCall(request)
        currentCoroutineContext()[Job]?.invokeOnCompletion { call.cancel() }
        call.execute().use { response ->
            val resolvedUrl = response.request.url.toString()
            if (response.code != 206) return@runCatching null
            val contentRange = response.header("Content-Range") ?: return@runCatching null
            val total = contentRange.substringAfter('/', "").trim().toLongOrNull() ?: return@runCatching null
            if (total <= 0L) return@runCatching null
            RangeProbe(resolvedUrl = resolvedUrl, totalBytes = total)
        }
    }.getOrNull()

    private suspend fun downloadParallel(
        resolvedUrl: String,
        totalBytes: Long,
        apkFile: File,
        downloadedBytes: AtomicLong
    ) = coroutineScope {
        RandomAccessFile(apkFile, "rw").use { it.setLength(totalBytes) }
        val chunkSize = totalBytes / PARALLEL_CONNECTIONS
        val jobs = (0 until PARALLEL_CONNECTIONS).map { index ->
            val start = index * chunkSize
            val end = if (index == PARALLEL_CONNECTIONS - 1) totalBytes - 1 else (start + chunkSize - 1)
            async(Dispatchers.IO) {
                downloadRangeSlice(resolvedUrl, start, end, apkFile, downloadedBytes)
            }
        }
        jobs.awaitAll()
    }

    private suspend fun downloadRangeSlice(
        url: String,
        start: Long,
        end: Long,
        apkFile: File,
        downloadedBytes: AtomicLong
    ) {
        val expected = end - start + 1L
        val request = Request.Builder()
            .url(url)
            .header("Range", "bytes=$start-$end")
            .build()
        val call = client.newCall(request)
        currentCoroutineContext()[Job]?.invokeOnCompletion { call.cancel() }
        call.execute().use { response ->
            if (response.code != 206) throw IOException("Expected HTTP 206, got ${response.code}")
            var written = 0L
            response.body.byteStream().use { input ->
                RandomAccessFile(apkFile, "rw").use { raf ->
                    raf.seek(start)
                    val readBuf = ByteArray(IO_READ_BUFFER_BYTES)
                    val writeBuf = ByteArray(IO_WRITE_BUFFER_BYTES)
                    var buffered = 0
                    var bytes: Int
                    while (input.read(readBuf).also { bytes = it } != -1) {
                        var offset = 0
                        var remaining = bytes
                        while (remaining > 0) {
                            val space = writeBuf.size - buffered
                            val copyLen = minOf(space, remaining)
                            System.arraycopy(readBuf, offset, writeBuf, buffered, copyLen)
                            buffered += copyLen
                            offset += copyLen
                            remaining -= copyLen
                            if (buffered == writeBuf.size) {
                                raf.write(writeBuf, 0, buffered)
                                buffered = 0
                            }
                        }
                        written += bytes
                        downloadedBytes.addAndGet(bytes.toLong())
                    }
                    if (buffered > 0) raf.write(writeBuf, 0, buffered)
                }
            }
            if (written != expected) {
                throw IOException("Incomplete range slice ($written / $expected)")
            }
        }
    }

    private suspend fun downloadSingleStream(
        url: String,
        apkFile: File,
        downloadedBytes: AtomicLong,
        totalBytes: AtomicLong
    ) {
        val request = Request.Builder().url(url).build()
        val call = client.newCall(request)
        currentCoroutineContext()[Job]?.invokeOnCompletion { call.cancel() }
        call.execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val body = response.body
            val contentLength = body.contentLength()
            if (contentLength > 0L) totalBytes.set(contentLength)
            body.byteStream().use { input ->
                BufferedOutputStream(apkFile.outputStream(), IO_WRITE_BUFFER_BYTES).use { output ->
                    val buffer = ByteArray(IO_READ_BUFFER_BYTES)
                    var bytes: Int
                    while (input.read(buffer).also { bytes = it } != -1) {
                        output.write(buffer, 0, bytes)
                        downloadedBytes.addAndGet(bytes.toLong())
                    }
                    output.flush()
                }
            }
        }
    }

    private fun sha256OfFile(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(IO_READ_BUFFER_BYTES)
            var bytes: Int
            while (input.read(buffer).also { bytes = it } != -1) {
                digest.update(buffer, 0, bytes)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun applyDownloadProgress(
        activity: Activity,
        progress: DownloadProgressState,
        downloaded: Long,
        contentLength: Long,
        speedBps: Long
    ) {
        if (contentLength > 0L) {
            progress.isIndeterminate = false
            val pct = (downloaded * 100 / contentLength).toInt().coerceIn(0, 100)
            progress.progressFraction = pct / 100f
            progress.percentage = pct
            progress.sizeText = "${formatFileSize(downloaded)} / ${formatFileSize(contentLength)}"
        } else {
            progress.sizeText = activity.getString(
                R.string.update_download_progress_size_unknown, formatFileSize(downloaded)
            )
        }
        progress.speedText = if (speedBps > 0L) activity.getString(R.string.download_speed_only, formatFileSize(speedBps)) else ""
    }

    private fun tryInstallApk(
        activity: Activity,
        apkFile: File,
        state: UpdateFlowState,
        dismiss: () -> Unit
    ) {
        if (!apkFile.exists()) {
            dismiss()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !activity.packageManager.canRequestPackageInstalls()) {
            state.step = UpdateFlowStep.InstallPermissionRequired(apkFile)
            return
        }
        dismiss()
        installApk(activity, apkFile)
    }

    private fun openUnknownSourcesSettings(activity: Activity) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        runQuietly {
            activity.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${activity.packageName}")
                )
            )
        }
    }

    private fun signingCertDigests(pkgInfo: android.content.pm.PackageInfo?): Set<String> {
        if (pkgInfo == null) return emptySet()
        val sigs: Array<android.content.pm.Signature>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val info = pkgInfo.signingInfo ?: return emptySet()
            if (info.hasMultipleSigners()) info.apkContentsSigners else info.signingCertificateHistory
        } else {
            @Suppress("DEPRECATION")
            pkgInfo.signatures
        }
        if (sigs.isNullOrEmpty()) return emptySet()
        val md = MessageDigest.getInstance("SHA-256")
        return sigs.map { sig ->
            md.reset()
            md.digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
        }.toSet()
    }

    private fun verifyApkPackageAndSignature(activity: Activity, apkFile: File, expectedMinVersionCode: Long): Boolean = runCatching {
        val pm = activity.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            android.content.pm.PackageManager.GET_SIGNATURES
        }
        val installedInfo = pm.getPackageInfo(activity.packageName, flags)
        @Suppress("DEPRECATION")
        val archiveInfo = pm.getPackageArchiveInfo(apkFile.absolutePath, flags) ?: return@runCatching false
        if (archiveInfo.packageName != activity.packageName) return@runCatching false
        if (PackageInfoCompat.getLongVersionCode(archiveInfo) < expectedMinVersionCode) return@runCatching false
        val installedDigests = signingCertDigests(installedInfo)
        val archiveDigests = signingCertDigests(archiveInfo)
        installedDigests.isNotEmpty() && installedDigests.intersect(archiveDigests).isNotEmpty()
    }.getOrDefault(false)

    private fun installApk(activity: Activity, apkFile: File) {
        val uri = FileProvider.getUriForFile(
            activity, "${activity.packageName}.fileprovider", apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
        }
        runQuietly { activity.startActivity(intent) }
    }
}
