package org.modafox.browser.app

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.StrictMode
import androidx.appcompat.app.AppCompatDelegate
import androidx.preference.PreferenceManager
import androidx.work.Configuration
import org.modafox.browser.BuildConfig
import org.modafox.browser.browser.webview.ModaFoxGecko
import org.modafox.browser.media.MediaPlaybackController
import org.modafox.browser.shortcuts.ShortcutStore
import org.modafox.browser.tabs.TabSessionManager
import org.modafox.browser.util.LocaleHelper
import org.modafox.browser.ui.theme.SystemDarkState
import java.lang.ref.WeakReference
import org.modafox.browser.util.runQuietly

class ModaFoxApplication : Application(), Configuration.Provider {

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()

    private var _currentActivity: WeakReference<Activity>? = null
    private var mainProcess = true
    val currentActivity: Activity? get() = _currentActivity?.get()

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(LocaleHelper.wrapContext(base))
    }

    override fun onCreate() {
        super.onCreate()
        mainProcess = isMainProcess()
        if (!mainProcess) return
        org.modafox.browser.sync.ModaFoxSync.initialize(this)
        if (BuildConfig.DEBUG) enableDebugStrictMode()
        applyNightMode()
        SystemDarkState.install(this)
        org.modafox.browser.privacy.PrivacyGuard.install(this)
        MediaPlaybackController.init(this)
        val foregroundLaunch = isForegroundLaunch()
        if (foregroundLaunch) {
            TabSessionManager.prewarmAsync(this)
            ShortcutStore.prewarmFramelessIds(this)
            if (PreferenceManager.getDefaultSharedPreferences(this).getBoolean("setup_complete", false)) {
                runQuietly { ModaFoxGecko.init(this) }
            }
        }
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            org.modafox.browser.browser.delegates.KnownPublicTlds.prewarm(this)
            org.modafox.browser.downloads.ModaFoxDownloadManager.init(this)
        }, 1200L)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {
                MediaPlaybackController.onActivityStarted()
            }
            override fun onActivityResumed(activity: Activity) {
                _currentActivity = WeakReference(activity)
            }
            override fun onActivityPaused(activity: Activity) {
                if (_currentActivity?.get() === activity) _currentActivity = null
            }
            override fun onActivityStopped(activity: Activity) {
                MediaPlaybackController.onActivityStopped(activity.isChangingConfigurations)
            }
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {
                if (_currentActivity?.get() === activity) _currentActivity = null
            }
        })
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (mainProcess) {
            org.modafox.browser.browser.delegates.trimAppBitmapCaches(level)
            ModaFoxGecko.trimMemory(level)
        }
    }

    @Suppress("DEPRECATION")
    override fun onLowMemory() {
        super.onLowMemory()
        if (mainProcess) {
            org.modafox.browser.browser.delegates.trimAppBitmapCaches(TRIM_MEMORY_COMPLETE)
            ModaFoxGecko.trimMemory(TRIM_MEMORY_COMPLETE)
        }
    }

    private fun enableDebugStrictMode() {
        StrictMode.setThreadPolicy(
            StrictMode.ThreadPolicy.Builder()
                .detectDiskReads()
                .detectDiskWrites()
                .detectNetwork()
                .penaltyLog()
                .build()
        )
        StrictMode.setVmPolicy(
            StrictMode.VmPolicy.Builder()
                .detectLeakedClosableObjects()
                .detectLeakedSqlLiteObjects()
                .detectActivityLeaks()
                .penaltyLog()
                .build()
        )
    }

    private fun isForegroundLaunch(): Boolean = runCatching {
        ActivityManager.RunningAppProcessInfo().also { ActivityManager.getMyMemoryState(it) }.importance ==
            ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    }.getOrDefault(false)

    private fun isMainProcess(): Boolean {
        val name = if (Build.VERSION.SDK_INT >= 28) {
            Application.getProcessName()
        } else {
            val pid = android.os.Process.myPid()
            (getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)
                ?.runningAppProcesses
                ?.firstOrNull { it.pid == pid }
                ?.processName
        }
        return name == null || name == packageName
    }

    fun applyNightMode() {
        val prefs = PreferenceManager.getDefaultSharedPreferences(this)
        val theme = prefs.getString("app_theme", "system") ?: "system"
        AppCompatDelegate.setDefaultNightMode(
            when (theme) {
                "dark" -> AppCompatDelegate.MODE_NIGHT_YES
                "light" -> AppCompatDelegate.MODE_NIGHT_NO
                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
        )
    }
}
