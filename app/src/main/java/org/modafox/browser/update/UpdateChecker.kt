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
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.modafox.browser.BrandConfig
import org.modafox.browser.R
import org.modafox.browser.ui.OverlayHostActivity
import org.modafox.browser.ui.theme.ModaFoxComposeTheme
import org.modafox.browser.util.formatFileSize
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipFile
import org.modafox.browser.util.runQuietly

object UpdateChecker {

    private const val STABLE_URL = BrandConfig.UPDATE_STABLE_URL

    private const val PREFS_NAME = "update_prefs"
    private const val KEY_SKIPPED_VERSION_CODE = "skipped_version_code"
    private const val KEY_SKIPPED_VERSION_NAME = "skipped_version_name"
    private const val KEY_CACHED_APK_VERSION_CODE = "cached_apk_version_code"
    private const val KEY_LAST_CHECKED_AT = "last_checked_at"
    private const val ARCH_UNIVERSAL = "universal"

    private const val SILENT_CHECK_COOLDOWN_MS = 3L * 60L * 60L * 1000L
    private const val PROGRESS_UI_THROTTLE_BYTES = 65536L
    private const val SPEED_SAMPLE_INTERVAL_MS = 400L

    private val checking = AtomicBoolean(false)
    @Volatile private var cachedArchInfo: Pair<String, Boolean>? = null

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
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
                val json = withContext(Dispatchers.IO) { fetchJson(STABLE_URL) }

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
                    ?.takeIf { it.startsWith("https://", ignoreCase = true) && expectedSha256 != null }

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
                        downloadUrl = downloadUrl,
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
        if (!downloadUrl.startsWith("https://", ignoreCase = true) || expectedSha256Valid == null) {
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
                        sha256OfFile(apkFile).equals(expectedSha256Valid, ignoreCase = true)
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
                    val request = Request.Builder().url(downloadUrl).build()
                    val call = client.newCall(request)
                    currentCoroutineContext()[Job]?.invokeOnCompletion { call.cancel() }

                    call.execute().use { response ->
                        if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                        val body = response.body
                        val contentLength = body.contentLength()

                        withContext(Dispatchers.Main) {
                            state.download.statusText = activity.getString(R.string.update_download_in_progress)
                            state.download.isIndeterminate = contentLength <= 0L
                        }

                        val digest = MessageDigest.getInstance("SHA-256")
                        var downloaded = 0L
                        var lastUiBytes = 0L
                        var lastSpeedBytes = 0L
                        var lastSpeedTime = System.currentTimeMillis()
                        var speedBps = 0L

                        body.byteStream().use { input ->
                            apkFile.outputStream().use { output ->
                                val buffer = ByteArray(65536)
                                var bytes: Int
                                while (input.read(buffer).also { bytes = it } != -1) {
                                    output.write(buffer, 0, bytes)
                                    digest.update(buffer, 0, bytes)
                                    downloaded += bytes
                                    val isLastChunk = contentLength in 1..downloaded
                                    if (downloaded - lastUiBytes >= PROGRESS_UI_THROTTLE_BYTES || isLastChunk) {
                                        lastUiBytes = downloaded
                                        val now = System.currentTimeMillis()
                                        val elapsed = now - lastSpeedTime
                                        if (elapsed >= SPEED_SAMPLE_INTERVAL_MS || isLastChunk) {
                                            val delta = downloaded - lastSpeedBytes
                                            speedBps = if (elapsed > 0) delta * 1000L / elapsed else speedBps
                                            lastSpeedBytes = downloaded
                                            lastSpeedTime = now
                                        }
                                        updateDownloadProgress(activity, state.download, downloaded, contentLength, speedBps)
                                    }
                                }
                            }
                        }

                        if (contentLength > 0 && downloaded < contentLength) {
                            throw IOException("Incomplete download ($downloaded / $contentLength)")
                        }

                        withContext(Dispatchers.Main) {
                            state.download.isVerifying = true
                            state.download.statusText = activity.getString(R.string.update_download_verifying)
                        }
                        val actualSha256 = digest.digest().joinToString("") { "%02x".format(it) }
                        if (!actualSha256.equals(expectedSha256Valid, ignoreCase = true)) {
                            throw ChecksumMismatchException()
                        }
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

    private fun sha256OfFile(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(65536)
            var bytes: Int
            while (input.read(buffer).also { bytes = it } != -1) {
                digest.update(buffer, 0, bytes)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private suspend fun updateDownloadProgress(
        activity: Activity,
        progress: DownloadProgressState,
        downloaded: Long,
        contentLength: Long,
        speedBps: Long
    ) = withContext(Dispatchers.Main) {
        if (contentLength > 0) {
            val pct = (downloaded * 100 / contentLength).toInt().coerceIn(0, 100)
            progress.progressFraction = pct / 100f
            progress.percentage = pct
            progress.sizeText = "${formatFileSize(downloaded)} / ${formatFileSize(contentLength)}"
        } else {
            progress.sizeText = activity.getString(
                R.string.update_download_progress_size_unknown, formatFileSize(downloaded)
            )
        }
        progress.speedText = if (speedBps > 0) activity.getString(R.string.download_speed_only, formatFileSize(speedBps)) else ""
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
