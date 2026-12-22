package org.modafox.browser.update

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.preference.PreferenceManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.CacheControl
import okhttp3.Request
import org.json.JSONObject
import org.modafox.browser.BrandConfig
import org.modafox.browser.BuildConfig
import org.modafox.browser.R
import org.modafox.browser.ui.OverlayHostActivity
import org.modafox.browser.ui.theme.ModaFoxComposeTheme
import org.modafox.browser.util.formatFileSize
import org.modafox.browser.util.runQuietly
import java.io.File
import java.io.IOException
import java.lang.ref.WeakReference
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.ZipFile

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
    private const val NOTIFICATION_TICK_MS = 1_000L
    private const val HASH_BUFFER_BYTES = 128 * 1024
    private val KNOWN_ABIS = setOf("arm64-v8a", "armeabi-v7a", "x86_64")

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val checking = AtomicBoolean(false)
    @Volatile private var cachedArchInfo: Pair<String, Boolean>? = null

    private val activeProgress = DownloadProgressState()
    @Volatile private var activeDownloadJob: Job? = null
    @Volatile private var activeVersion: String = ""
    @Volatile private var lastFailedStep: UpdateFlowStep.DownloadFailed? = null

    @Volatile private var attachedActivityRef: WeakReference<Activity>? = null
    @Volatile private var attachedState: UpdateFlowState? = null
    @Volatile private var attachedDismiss: (() -> Unit)? = null

    internal data class NotificationSnapshot(
        val version: String,
        val statusText: String,
        val subText: String,
        val percentage: Int,
        val indeterminate: Boolean
    )

    @Volatile
    private var notificationSnapshot = NotificationSnapshot(
        version = "",
        statusText = "",
        subText = "",
        percentage = 0,
        indeterminate = true
    )

    private class ChecksumMismatchException : IOException("APK SHA-256 verification failed")

    internal fun isDownloadActive(): Boolean = activeDownloadJob?.isActive == true

    internal fun activeNotificationSnapshot(context: Context): NotificationSnapshot {
        val snap = notificationSnapshot
        return if (snap.statusText.isNotEmpty()) snap else snap.copy(
            statusText = context.getString(R.string.update_download_preparing)
        )
    }

    private fun scopeFor(activity: Activity): CoroutineScope =
        (activity as? LifecycleOwner)?.lifecycleScope ?: CoroutineScope(Dispatchers.Main.immediate)

    private fun isActivityAlive(activity: Activity): Boolean =
        !activity.isFinishing && !activity.isDestroyed

    private fun apkFileFor(context: Context): File =
        File(context.applicationContext.cacheDir, "updates/update.apk")

    private fun partFileFor(context: Context): File =
        File(context.applicationContext.cacheDir, "updates/update.apk.part")

    fun installedArchLabel(context: Context): String = getInstalledAppArch(context).first

    private fun mountFlow(activity: Activity): UpdateFlowState {
        val host = activity as? OverlayHostActivity
            ?: return UpdateFlowState(hideStatusBar = false, hideSystemNavigation = false, download = activeProgress)
        val prefs = PreferenceManager.getDefaultSharedPreferences(activity)
        val theme = prefs.getString("app_theme", "system") ?: "system"
        val state = UpdateFlowState(
            hideStatusBar = prefs.getBoolean("hide_status_bar", false),
            hideSystemNavigation = prefs.getBoolean("hide_system_navigation", false),
            download = activeProgress
        )

        val detach: () -> Unit = {
            state.checkJob?.cancel()
            state.step = UpdateFlowStep.None
            if (attachedState === state) {
                attachedState = null
                attachedActivityRef = null
                attachedDismiss = null
            }
            if (isActivityAlive(activity)) host.overlayContent = null
        }

        attachedActivityRef = WeakReference(activity)
        attachedState = state
        attachedDismiss = detach

        host.overlayContent = {
            ModaFoxComposeTheme(theme = theme) {
                UpdateFlowHost(
                    state = state,
                    onDismiss = detach,
                    onSkip = { versionCode, versionName ->
                        activity.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                            .edit()
                            .putLong(KEY_SKIPPED_VERSION_CODE, versionCode)
                            .putString(KEY_SKIPPED_VERSION_NAME, versionName)
                            .apply()
                        detach()
                    },
                    onDownload = { version, url, versionCode, expectedSha256 ->
                        startDownload(activity, version, url, versionCode, expectedSha256, state)
                    },
                    onViewGithub = {
                        runQuietly {
                            activity.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(BrandConfig.GITHUB_RELEASES_URL))
                            )
                        }
                        detach()
                    },
                    onCancelCheck = { detach() },
                    onHideDownload = { detach() },
                    onCancelDownload = {
                        cancelActiveDownload(activity)
                        detach()
                    },
                    onOpenInstallSettings = {
                        openUnknownSourcesSettings(activity)
                    },
                    onRetryInstall = { apkFile ->
                        tryInstallApk(activity, apkFile, state, detach)
                    }
                )
            }
        }
        return state
    }

    fun cancelActiveDownload(context: Context) {
        val appCtx = context.applicationContext
        val job = activeDownloadJob
        activeDownloadJob = null
        activeVersion = ""
        lastFailedStep = null
        job?.cancel()
        UpdateDownloadService.stop(appCtx)
        UpdateDownloadService.cancelResultNotification(appCtx)
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        UpdateDownloader.clearPartialState(prefs, partFileFor(appCtx))
        appScope.launch(Dispatchers.Main) {
            if (attachedState?.step == UpdateFlowStep.Downloading) {
                attachedDismiss?.invoke()
            }
        }
    }

    fun openActiveOrReadyUpdate(activity: Activity) {
        if (!isActivityAlive(activity)) return
        val appCtx = activity.applicationContext
        UpdateDownloadService.cancelResultNotification(appCtx)

        if (isDownloadActive()) {
            val state = mountFlow(activity)
            state.step = UpdateFlowStep.Downloading
            return
        }

        val failed = lastFailedStep
        if (failed != null) {
            lastFailedStep = null
            val state = mountFlow(activity)
            state.step = failed
            return
        }

        scopeFor(activity).launch {
            val apkFile = apkFileFor(appCtx)
            val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val cachedVersionCode = prefs.getLong(KEY_CACHED_APK_VERSION_CODE, -1L)
            val currentVersionCode = runCatching {
                PackageInfoCompat.getLongVersionCode(appCtx.packageManager.getPackageInfo(appCtx.packageName, 0))
            }.getOrDefault(Long.MAX_VALUE)

            val ready = withContext(Dispatchers.IO) {
                apkFile.exists() &&
                    apkFile.length() > 0L &&
                    cachedVersionCode > currentVersionCode &&
                    verifyApkPackageAndSignature(appCtx, apkFile, cachedVersionCode)
            }
            if (ready && isActivityAlive(activity)) {
                val state = mountFlow(activity)
                val dismiss = attachedDismiss ?: {}
                tryInstallApk(activity, apkFile, state, dismiss)
            }
        }
    }

    fun check(
        activity: Activity,
        silent: Boolean
    ) {
        if (isDownloadActive()) {
            if (!silent && isActivityAlive(activity)) {
                val state = mountFlow(activity)
                state.step = UpdateFlowStep.Downloading
            }
            return
        }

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
                    ?.takeIf { UpdateDownloader.isAllowedUpdateUrl(it) && expectedSha256 != null }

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
        UpdateDownloader.client.newCall(request).execute().use { response ->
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

    private fun cleanStaleApk(context: Context, currentVersionCode: Long) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val cachedVersionCode = prefs.getLong(KEY_CACHED_APK_VERSION_CODE, -1L)
        if (cachedVersionCode <= currentVersionCode) {
            val apkFile = apkFileFor(context)
            if (apkFile.exists()) apkFile.delete()
            prefs.edit().remove(KEY_CACHED_APK_VERSION_CODE).apply()
        }
        UpdateDownloader.cleanStalePartial(prefs, partFileFor(context), currentVersionCode)
    }

    private fun startDownload(
        activity: Activity,
        version: String,
        downloadUrl: String,
        remoteVersionCode: Long,
        expectedSha256: String?,
        state: UpdateFlowState
    ) {
        if (isDownloadActive()) {
            state.step = UpdateFlowStep.Downloading
            return
        }

        val expectedSha256Valid = expectedSha256?.takeIf {
            it.length == 64 && it.all { ch -> ch in '0'..'9' || ch in 'a'..'f' || ch in 'A'..'F' }
        }
        if (!UpdateDownloader.isAllowedUpdateUrl(downloadUrl) || expectedSha256Valid == null) {
            state.step = UpdateFlowStep.DownloadFailed(
                version = version,
                versionCode = remoteVersionCode,
                downloadUrl = downloadUrl,
                expectedSha256 = expectedSha256,
                checksumMismatch = false
            )
            return
        }

        val appCtx = activity.applicationContext
        val apkFile = apkFileFor(appCtx).also { it.parentFile?.mkdirs() }
        val partFile = partFileFor(appCtx).also { it.parentFile?.mkdirs() }
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val cachedVersionCode = prefs.getLong(KEY_CACHED_APK_VERSION_CODE, -1L)

        lastFailedStep = null
        activeVersion = version
        UpdateDownloadService.cancelResultNotification(appCtx)

        val preparingText = appCtx.getString(R.string.update_download_preparing)
        activeProgress.statusText = preparingText
        activeProgress.isIndeterminate = true
        activeProgress.isVerifying = false
        activeProgress.hasChecksum = true
        activeProgress.progressFraction = 0f
        activeProgress.percentage = 0
        activeProgress.sizeText = ""
        activeProgress.speedText = ""
        notificationSnapshot = NotificationSnapshot(
            version = version,
            statusText = preparingText,
            subText = "",
            percentage = 0,
            indeterminate = true
        )
        state.step = UpdateFlowStep.Downloading

        activeDownloadJob = appScope.launch {
            var startedService = false
            try {
                val cachedValid = apkFile.exists() &&
                    apkFile.length() > 0L &&
                    cachedVersionCode == remoteVersionCode &&
                    sha256OfFile(apkFile).equals(expectedSha256Valid, ignoreCase = true) &&
                    verifyApkPackageAndSignature(appCtx, apkFile, remoteVersionCode)

                if (cachedValid) {
                    activeDownloadJob = null
                    activeVersion = ""
                    withContext(Dispatchers.Main) {
                        val liveAct = attachedActivityRef?.get()?.takeIf { isActivityAlive(it) }
                        val liveState = attachedState
                        val liveDismiss = attachedDismiss
                        if (liveAct != null && liveState != null && liveDismiss != null) {
                            tryInstallApk(liveAct, apkFile, liveState, liveDismiss)
                        } else {
                            UpdateDownloadService.showReadyToInstallNotification(appCtx, version)
                        }
                    }
                    return@launch
                }

                apkFile.delete()
                UpdateDownloadService.start(appCtx)
                startedService = true

                val downloadedBytes = AtomicLong(0L)
                val sessionBytes = AtomicLong(0L)
                val totalBytes = AtomicLong(-1L)

                val progressJob = launch(Dispatchers.Main) {
                    val downloadingText = appCtx.getString(R.string.update_download_in_progress)
                    var lastSessionBytes = 0L
                    var lastTime = SystemClock.elapsedRealtime()
                    var lastNotifTime = 0L
                    var smoothedBps = 0L
                    var switchedToDownloading = false
                    while (isActive) {
                        delay(PROGRESS_TICK_MS)
                        val now = SystemClock.elapsedRealtime()
                        val current = downloadedBytes.get()
                        val currentSession = sessionBytes.get()
                        val total = totalBytes.get()
                        if (!switchedToDownloading && (current > 0L || total > 0L)) {
                            switchedToDownloading = true
                            activeProgress.statusText = downloadingText
                        }
                        val elapsed = now - lastTime
                        if (elapsed > 0L) {
                            val delta = (currentSession - lastSessionBytes).coerceAtLeast(0L)
                            val instantBps = (delta * 1000L) / elapsed
                            smoothedBps = if (smoothedBps == 0L) instantBps
                            else (smoothedBps * 3L + instantBps * 2L) / 5L
                            lastSessionBytes = currentSession
                            lastTime = now
                        }
                        applyDownloadProgress(appCtx, activeProgress, current, total, smoothedBps)
                        if (now - lastNotifTime >= NOTIFICATION_TICK_MS) {
                            lastNotifTime = now
                            val subText = buildNotificationSubText(activeProgress.sizeText, activeProgress.speedText)
                            val snap = NotificationSnapshot(
                                version = version,
                                statusText = activeProgress.statusText,
                                subText = subText,
                                percentage = activeProgress.percentage,
                                indeterminate = activeProgress.isIndeterminate
                            )
                            notificationSnapshot = snap
                            UpdateDownloadService.updateProgressNotification(
                                context = appCtx,
                                version = snap.version,
                                statusText = snap.statusText,
                                subText = snap.subText,
                                percentage = snap.percentage,
                                indeterminate = snap.indeterminate
                            )
                        }
                    }
                }

                try {
                    UpdateDownloader.downloadToPartFile(
                        appContext = appCtx,
                        prefs = prefs,
                        downloadUrl = downloadUrl,
                        versionCode = remoteVersionCode,
                        partFile = partFile,
                        downloadedBytes = downloadedBytes,
                        sessionBytes = sessionBytes,
                        totalBytes = totalBytes
                    )
                } finally {
                    progressJob.cancel()
                }

                val finalTotal = totalBytes.get()
                val finalDownloaded = downloadedBytes.get()
                if (finalTotal > 0L && finalDownloaded < finalTotal) {
                    throw IOException("Incomplete download ($finalDownloaded / $finalTotal)")
                }

                val verifyingText = appCtx.getString(R.string.update_download_verifying)
                withContext(Dispatchers.Main) {
                    applyDownloadProgress(appCtx, activeProgress, finalDownloaded, finalTotal, 0L)
                    activeProgress.isVerifying = true
                    activeProgress.statusText = verifyingText
                }
                notificationSnapshot = NotificationSnapshot(
                    version = version,
                    statusText = verifyingText,
                    subText = "",
                    percentage = 100,
                    indeterminate = true
                )
                UpdateDownloadService.updateProgressNotification(
                    context = appCtx,
                    version = version,
                    statusText = verifyingText,
                    subText = "",
                    percentage = 100,
                    indeterminate = true
                )

                val actualSha256 = sha256OfFile(partFile)
                if (!actualSha256.equals(expectedSha256Valid, ignoreCase = true)) {
                    Log.w("UpdateChecker", "APK SHA-256 mismatch: expected=$expectedSha256Valid actual=$actualSha256")
                    throw ChecksumMismatchException()
                }
                Log.i("UpdateChecker", "APK SHA-256 verified ($actualSha256)")
                if (!verifyApkPackageAndSignature(appCtx, partFile, remoteVersionCode)) {
                    Log.w("UpdateChecker", "APK package/signature mismatch for ${appCtx.packageName}")
                    throw ChecksumMismatchException()
                }

                promotePartToApk(partFile, apkFile)
                UpdateDownloader.clearPartialState(prefs, partFile)
                prefs.edit().putLong(KEY_CACHED_APK_VERSION_CODE, remoteVersionCode).apply()

                activeDownloadJob = null
                activeVersion = ""
                if (startedService) {
                    UpdateDownloadService.stop(appCtx)
                    startedService = false
                }

                withContext(Dispatchers.Main) {
                    val liveAct = attachedActivityRef?.get()?.takeIf { isActivityAlive(it) }
                    val liveState = attachedState
                    val liveDismiss = attachedDismiss
                    if (liveAct != null && liveState != null && liveDismiss != null &&
                        liveState.step == UpdateFlowStep.Downloading
                    ) {
                        tryInstallApk(liveAct, apkFile, liveState, liveDismiss)
                    } else {
                        UpdateDownloadService.showReadyToInstallNotification(appCtx, version)
                    }
                }
            } catch (e: CancellationException) {
                activeDownloadJob = null
                activeVersion = ""
                if (startedService) UpdateDownloadService.stop(appCtx)
                throw e
            } catch (e: Exception) {
                activeDownloadJob = null
                activeVersion = ""
                if (startedService) UpdateDownloadService.stop(appCtx)
                val isChecksumError = e is ChecksumMismatchException
                if (isChecksumError) {
                    UpdateDownloader.clearPartialState(prefs, partFile)
                }
                val failedStep = UpdateFlowStep.DownloadFailed(
                    version = version,
                    versionCode = remoteVersionCode,
                    downloadUrl = downloadUrl,
                    expectedSha256 = expectedSha256,
                    checksumMismatch = isChecksumError
                )
                withContext(Dispatchers.Main) {
                    val liveAct = attachedActivityRef?.get()?.takeIf { isActivityAlive(it) }
                    val liveState = attachedState
                    if (liveAct != null && liveState != null && liveState.step == UpdateFlowStep.Downloading) {
                        lastFailedStep = null
                        liveState.step = failedStep
                    } else {
                        lastFailedStep = failedStep
                        UpdateDownloadService.showFailedNotification(appCtx, isChecksumError)
                    }
                }
            }
        }
    }

    private fun promotePartToApk(partFile: File, apkFile: File) {
        if (apkFile.exists()) apkFile.delete()
        if (!partFile.renameTo(apkFile)) {
            partFile.copyTo(apkFile, overwrite = true)
            partFile.delete()
        }
    }

    private fun buildNotificationSubText(sizeText: String, speedText: String): String = when {
        sizeText.isNotEmpty() && speedText.isNotEmpty() -> "$sizeText \u00B7 $speedText"
        sizeText.isNotEmpty() -> sizeText
        speedText.isNotEmpty() -> speedText
        else -> ""
    }

    private fun sha256OfFile(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(HASH_BUFFER_BYTES)
            var bytes: Int
            while (input.read(buffer).also { bytes = it } != -1) {
                digest.update(buffer, 0, bytes)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun applyDownloadProgress(
        context: Context,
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
        } else if (downloaded > 0L) {
            progress.sizeText = context.getString(
                R.string.update_download_progress_size_unknown, formatFileSize(downloaded)
            )
        }
        progress.speedText = if (speedBps > 0L) context.getString(R.string.download_speed_only, formatFileSize(speedBps)) else ""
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

    private fun verifyApkPackageAndSignature(context: Context, apkFile: File, expectedMinVersionCode: Long): Boolean = runCatching {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            android.content.pm.PackageManager.GET_SIGNATURES
        }
        val installedInfo = pm.getPackageInfo(context.packageName, flags)
        @Suppress("DEPRECATION")
        val archiveInfo = pm.getPackageArchiveInfo(apkFile.absolutePath, flags) ?: return@runCatching false
        if (archiveInfo.packageName != context.packageName) return@runCatching false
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
