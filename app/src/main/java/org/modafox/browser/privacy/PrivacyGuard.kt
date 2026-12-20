package org.modafox.browser.privacy

import android.app.Activity
import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.WindowManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.preference.PreferenceManager
import org.modafox.browser.browser.webview.ModaFoxGecko
import org.modafox.browser.history.SearchHistoryManager
import org.modafox.browser.tabs.TabSessionManager
import org.mozilla.geckoview.StorageController
import java.util.concurrent.atomic.AtomicInteger
import org.modafox.browser.util.runQuietly

object PrivacyGuard {

    private val main = Handler(Looper.getMainLooper())
    private var application: Application? = null
    private var startedCount = 0
    private var aliveCount = 0
    private var launches = 0
    private var inBackground = true
    private var backgroundAt = 0L
    private var locked = false
    private var lockForeground = false
    private var activeLockActivity: java.lang.ref.WeakReference<AppLockActivity>? = null
    private var authDepth = 0
    private var pendingForegroundPrompt = false
    private var clearRunning = false
    private var clipboardTask: Runnable? = null
    private var clipboardStamp = 0L
    private var ignoreClipUntil = 0L

    var lockMode by mutableStateOf(PrivacyPrefs.DEFAULT_APP_LOCK_MODE)
        private set

    var incognitoUnlocked by mutableStateOf(false)
        private set

    var foregroundPromptTick by mutableIntStateOf(0)
        private set

    fun install(app: Application) {
        if (application != null) return
        application = app
        lockMode = PrivacyPrefs.appLockMode(prefs(app))
        locked = lockMode == PrivacyPrefs.APP_LOCK_MODE_APP
        incognitoUnlocked = false
        app.registerActivityLifecycleCallbacks(callbacks)
        clipboard(app).addPrimaryClipChangedListener { onClipChanged() }
    }

    fun unlock() {
        locked = false
    }

    fun beginAuth() {
        authDepth++
    }

    fun endAuth() {
        if (authDepth > 0) authDepth--
    }

    fun refreshLockMode(context: Context) {
        val mode = PrivacyPrefs.appLockMode(prefs(context))
        lockMode = mode
        if (mode != PrivacyPrefs.APP_LOCK_MODE_APP) locked = false
        if (mode != PrivacyPrefs.APP_LOCK_MODE_INCOGNITO) {
            incognitoUnlocked = false
            org.modafox.browser.browser.devtools.DevToolsController.closeIncognitoSessions()
        }
    }

    fun isIncognitoLocked(hasIncognitoTabs: Boolean): Boolean =
        lockMode == PrivacyPrefs.APP_LOCK_MODE_INCOGNITO && hasIncognitoTabs && !incognitoUnlocked

    fun unlockIncognito() {
        incognitoUnlocked = true
    }

    fun onIncognitoTabsCleared() {
        incognitoUnlocked = false
        org.modafox.browser.browser.devtools.DevToolsController.closeIncognitoSessions()
        application?.let { app ->
            Thread {
                runQuietly { java.io.File(app.cacheDir, "image_cache").deleteRecursively() }
            }.start()
        }
    }

    fun refreshScreenGuard(activity: Activity) {
        applyScreenGuard(activity)
    }

    fun onRuntimeReady(context: Context) {
        runExitClear(context.applicationContext)
    }

    private fun prefs(context: Context) = PreferenceManager.getDefaultSharedPreferences(context)

    private fun clipboard(context: Context) = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

    private val callbacks = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
            aliveCount++
            if (activity is AppLockActivity) {
                activeLockActivity = java.lang.ref.WeakReference(activity)
            }
            applyScreenGuard(activity)
        }

        override fun onActivityStarted(activity: Activity) {
            startedCount++
            if (activity is AppLockActivity) {
                lockForeground = true
                activeLockActivity = java.lang.ref.WeakReference(activity)
            }
            if (startedCount == 1) onForeground(activity)
            if (locked && activity !is AppLockActivity) showLock(activity)
        }

        override fun onActivityResumed(activity: Activity) {
            applyScreenGuard(activity)
            if (locked && activity !is AppLockActivity) {
                showLock(activity)
                return
            }
            if (pendingForegroundPrompt && activity !is AppLockActivity) {
                pendingForegroundPrompt = false
                if (lockMode == PrivacyPrefs.APP_LOCK_MODE_INCOGNITO && !incognitoUnlocked && authDepth == 0) {
                    foregroundPromptTick++
                }
            }
        }

        override fun onActivityPaused(activity: Activity) {}

        override fun onActivityStopped(activity: Activity) {
            if (activity is AppLockActivity && activeLockActivity?.get() === activity) {
                lockForeground = false
            }
            startedCount--
            if (startedCount <= 0) {
                startedCount = 0
                if (!activity.isChangingConfigurations) onBackground(activity)
            }
        }

        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}

        override fun onActivityDestroyed(activity: Activity) {
            aliveCount--
            if (activity is AppLockActivity && activeLockActivity?.get() === activity) {
                lockForeground = false
                activeLockActivity = null
            }
            if (aliveCount <= 0) {
                aliveCount = 0
                if (activity.isFinishing) onExit(activity)
            }
        }
    }

    private fun onForeground(activity: Activity) {
        if (!inBackground) return
        inBackground = false
        launches++
        val prefs = prefs(activity)
        val mode = PrivacyPrefs.appLockMode(prefs)
        lockMode = mode
        val appLockEnabled = mode == PrivacyPrefs.APP_LOCK_MODE_APP
        val incognitoLockEnabled = mode == PrivacyPrefs.APP_LOCK_MODE_INCOGNITO
        val timeout = prefs.getInt(PrivacyPrefs.APP_LOCK_TIMEOUT, PrivacyPrefs.DEFAULT_APP_LOCK_TIMEOUT)
        val elapsedExceeded = SystemClock.elapsedRealtime() - backgroundAt >= timeout * 1000L
        if (launches == 1) {
            locked = appLockEnabled
            incognitoUnlocked = false
            runExitClear(activity.applicationContext)
        } else {
            if (!clearRunning) prefs.edit().putBoolean(PrivacyPrefs.EXIT_CLEAR_PENDING, false).apply()
            if (authDepth == 0 && elapsedExceeded) {
                if (appLockEnabled && !locked) locked = true
                if (incognitoLockEnabled && incognitoUnlocked) {
                    incognitoUnlocked = false
                    org.modafox.browser.browser.devtools.DevToolsController.closeIncognitoSessions()
                }
            }
        }
        if (!appLockEnabled) locked = false
        if (!incognitoLockEnabled) {
            incognitoUnlocked = false
            org.modafox.browser.browser.devtools.DevToolsController.closeIncognitoSessions()
        }
        pendingForegroundPrompt = incognitoLockEnabled && !incognitoUnlocked && authDepth == 0
        if (locked) showLock(activity)
    }

    private fun onBackground(activity: Activity) {
        inBackground = true
        backgroundAt = SystemClock.elapsedRealtime()
        val prefs = prefs(activity)
        if (authDepth == 0 &&
            lockMode == PrivacyPrefs.APP_LOCK_MODE_INCOGNITO &&
            prefs.getInt(PrivacyPrefs.APP_LOCK_TIMEOUT, PrivacyPrefs.DEFAULT_APP_LOCK_TIMEOUT) == 0
        ) {
            incognitoUnlocked = false
            org.modafox.browser.browser.devtools.DevToolsController.closeIncognitoSessions()
        }
        if (prefs.getBoolean(PrivacyPrefs.CLEAR_ON_EXIT, PrivacyPrefs.DEFAULT_CLEAR_ON_EXIT)) {
            prefs.edit().putBoolean(PrivacyPrefs.EXIT_CLEAR_PENDING, true).apply()
        }
    }

    private fun onExit(activity: Activity) {
        val prefs = prefs(activity)
        if (!prefs.getBoolean(PrivacyPrefs.CLEAR_ON_EXIT, PrivacyPrefs.DEFAULT_CLEAR_ON_EXIT)) return
        prefs.edit().putBoolean(PrivacyPrefs.EXIT_CLEAR_PENDING, true).commit()
        runExitClear(activity.applicationContext)
    }

    private fun showLock(activity: Activity) {
        if (activity is AppLockActivity) return
        val existing = activeLockActivity?.get()
        if (lockForeground && existing != null && !existing.isFinishing && existing.taskId == activity.taskId) {
            return
        }
        if (existing != null && !existing.isFinishing && existing.taskId != activity.taskId) {
            existing.finish()
            activeLockActivity = null
        }
        lockForeground = true
        activity.startActivity(
            Intent(activity, AppLockActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        )
    }

    private fun applyScreenGuard(activity: Activity) {
        val blockSetting = prefs(activity).getBoolean(PrivacyPrefs.SCREENSHOT_BLOCKING, PrivacyPrefs.DEFAULT_SCREENSHOT_BLOCKING)
        val isIncognitoVisible = (activity as? org.modafox.browser.browser.MainActivity)?.uiState?.isIncognito == true
        if (blockSetting || isIncognitoVisible) activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    private fun runExitClear(context: Context) {
        val prefs = prefs(context)
        if (clearRunning) return
        if (!prefs.getBoolean(PrivacyPrefs.CLEAR_ON_EXIT, PrivacyPrefs.DEFAULT_CLEAR_ON_EXIT)) return
        if (!prefs.getBoolean(PrivacyPrefs.EXIT_CLEAR_PENDING, false)) return
        val history = prefs.getBoolean(PrivacyPrefs.CLEAR_ON_EXIT_HISTORY, PrivacyPrefs.DEFAULT_CLEAR_ON_EXIT_HISTORY)
        val cookies = prefs.getBoolean(PrivacyPrefs.CLEAR_ON_EXIT_COOKIES, PrivacyPrefs.DEFAULT_CLEAR_ON_EXIT_COOKIES)
        val cache = prefs.getBoolean(PrivacyPrefs.CLEAR_ON_EXIT_CACHE, PrivacyPrefs.DEFAULT_CLEAR_ON_EXIT_CACHE)
        val tabs = prefs.getBoolean(PrivacyPrefs.CLEAR_ON_EXIT_TABS, PrivacyPrefs.DEFAULT_CLEAR_ON_EXIT_TABS)
        if ((cookies || cache) && !ModaFoxGecko.isRuntimeReady()) {
            if (history || tabs) {
                Thread {
                    if (history) runQuietly { SearchHistoryManager.clearAllProfiles(context) }
                    if (history || tabs) runQuietly { TabSessionManager.clearClosed(context) }
                }.start()
            }
            return
        }
        clearRunning = true
        val remaining = AtomicInteger(1 + (if (cookies) 1 else 0) + (if (cache) 1 else 0))
        val finished: () -> Unit = {
            if (remaining.decrementAndGet() == 0) {
                main.post {
                    prefs.edit().putBoolean(PrivacyPrefs.EXIT_CLEAR_PENDING, false).apply()
                    clearRunning = false
                }
            }
        }
        Thread {
            if (history) runQuietly { SearchHistoryManager.clearAllProfiles(context) }
            if (history || tabs) runQuietly { TabSessionManager.clearClosed(context) }
            finished()
        }.start()
        if (cookies) {
            ModaFoxGecko.clearData(StorageController.ClearFlags.COOKIES or StorageController.ClearFlags.DOM_STORAGES, finished)
        }
        if (cache) {
            ModaFoxGecko.clearData(StorageController.ClearFlags.ALL_CACHES, finished)
        }
    }

    private fun onClipChanged() {
        val app = application ?: return
        clipboardTask?.let { main.removeCallbacks(it) }
        clipboardTask = null
        val seconds = prefs(app).getInt(PrivacyPrefs.CLIPBOARD_CLEAR_SECONDS, PrivacyPrefs.DEFAULT_CLIPBOARD_CLEAR_SECONDS)
        if (seconds <= 0 || startedCount <= 0) return
        if (SystemClock.elapsedRealtime() < ignoreClipUntil) return
        val stamp = runCatching { clipboard(app).primaryClipDescription?.timestamp }.getOrNull() ?: return
        clipboardStamp = stamp
        val task = Runnable { clearClipboardIfUnchanged(app) }
        clipboardTask = task
        main.postDelayed(task, seconds * 1000L)
    }

    private fun clearClipboardIfUnchanged(app: Application) {
        clipboardTask = null
        runQuietly {
            val manager = clipboard(app)
            if (manager.primaryClipDescription?.timestamp == clipboardStamp) {
                ignoreClipUntil = SystemClock.elapsedRealtime() + 2000L
                if (Build.VERSION.SDK_INT >= 28) manager.clearPrimaryClip()
                else manager.setPrimaryClip(ClipData.newPlainText("", ""))
            }
        }
    }
}
