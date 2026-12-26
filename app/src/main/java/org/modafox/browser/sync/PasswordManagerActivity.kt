package org.modafox.browser.sync

import android.app.KeyguardManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import mozilla.components.concept.storage.Login
import mozilla.components.concept.storage.LoginEntry

/**
 * Password manager backed by the same encrypted Mozilla logins store used by Firefox Sync.
 * Passwords are never displayed in the list; revealing them requires an explicit user action.
 */
class PasswordManagerActivity : AppCompatActivity() {
    private lateinit var root: LinearLayout
    private lateinit var list: LinearLayout
    private lateinit var search: EditText
    private var allLogins: List<Login> = emptyList()
    private var unlocked = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        buildUi()
        authenticate()
    }

    private fun buildUi() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipToPadding = false
            setPadding(dp(20), dp(16), dp(20), dp(16))
        }
        val initialLeft = root.paddingLeft
        val initialTop = root.paddingTop
        val initialRight = root.paddingRight
        val initialBottom = root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.setPadding(
                initialLeft + bars.left,
                initialTop + bars.top,
                initialRight + bars.right,
                initialBottom + maxOf(bars.bottom, ime.bottom)
            )
            insets
        }
        val nightMode = (resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        WindowInsetsControllerCompat(window, root).apply {
            isAppearanceLightStatusBars = !nightMode
            isAppearanceLightNavigationBars = !nightMode
        }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        header.addView(TextView(this).apply {
            text = getString(org.modafox.browser.R.string.password_manager_title)
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(Button(this).apply {
            text = getString(org.modafox.browser.R.string.password_manager_add)
            setOnClickListener { showEditor(null) }
        })
        root.addView(header)
        search = EditText(this).apply {
            hint = getString(org.modafox.browser.R.string.password_manager_search)
            setSingleLine(true)
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = renderList()
                override fun afterTextChanged(s: android.text.Editable?) = Unit
            })
        }
        root.addView(search, LinearLayout.LayoutParams(-1, -2))
        val scroll = ScrollView(this)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(list)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        ViewCompat.requestApplyInsets(root)
    }

    private fun authenticate() {
        val keyguard = getSystemService(KeyguardManager::class.java)
        val manager = BiometricManager.from(this)
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (keyguard?.isDeviceSecure != true ||
            manager.canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS
        ) {
            AlertDialog.Builder(this)
                .setTitle(getString(org.modafox.browser.R.string.password_manager_auth_title))
                .setMessage("当前设备未配置可用的屏幕锁定验证。建议先设置屏幕锁定；继续后仍可访问本机加密密码库。")
                .setNegativeButton("取消") { _, _ -> finish() }
                .setPositiveButton("继续") { _, _ -> unlockAndLoad() }
                .show()
            return
        }
        val prompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    unlockAndLoad()
                }
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (errorCode != BiometricPrompt.ERROR_USER_CANCELED &&
                        errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON
                    ) {
                        AlertDialog.Builder(this@PasswordManagerActivity)
                            .setMessage(errString)
                            .setPositiveButton("重试") { _, _ -> authenticate() }
                            .setNegativeButton("取消") { _, _ -> finish() }
                            .show()
                    } else finish()
                }
            }
        )
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle(getString(org.modafox.browser.R.string.password_manager_auth_title))
                .setSubtitle(getString(org.modafox.browser.R.string.password_manager_auth_subtitle))
                .setAllowedAuthenticators(authenticators)
                .build()
        )
    }

    private fun unlockAndLoad() {
        if (unlocked) return
        unlocked = true
        lifecycleScope.launch {
            runCatching {
                ModaFoxSync.start()
                ModaFoxSync.loginsStorage().list()
            }.onSuccess {
                allLogins = it.sortedBy { login -> login.origin.lowercase() }
                renderList()
            }.onFailure {
                AlertDialog.Builder(this@PasswordManagerActivity)
                    .setTitle("无法读取密码库")
                    .setMessage(it.message ?: it.javaClass.simpleName)
                    .setPositiveButton("重试") { _, _ -> unlocked = false; authenticate() }
                    .setNegativeButton("关闭") { _, _ -> finish() }
                    .show()
            }
        }
    }

    private fun renderList() {
        if (!::list.isInitialized || !unlocked) return
        list.removeAllViews()
        val needle = search.text?.toString()?.trim().orEmpty()
        val shown = allLogins.filter {
            needle.isEmpty() || it.origin.contains(needle, true) || it.username.contains(needle, true)
        }
        if (shown.isEmpty()) {
            list.addView(TextView(this).apply {
                text = getString(org.modafox.browser.R.string.password_manager_empty)
                textSize = 15f
                setPadding(0, dp(28), 0, dp(28))
            })
            return
        }
        shown.forEach { login ->
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                isClickable = true
                isFocusable = true
                setPadding(dp(4), dp(14), dp(4), dp(14))
                addView(TextView(this@PasswordManagerActivity).apply {
                    text = login.origin
                    textSize = 16f
                    setTypeface(typeface, Typeface.BOLD)
                })
                addView(TextView(this@PasswordManagerActivity).apply {
                    text = login.username.ifBlank { "（无用户名）" }
                    textSize = 14f
                })
                setOnClickListener { showDetails(login) }
            }
            list.addView(item, LinearLayout.LayoutParams(-1, -2))
            list.addView(View(this).apply { setBackgroundColor(0x22000000) }, LinearLayout.LayoutParams(-1, dp(1)))
        }
    }

    private fun showDetails(login: Login) {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        content.addView(TextView(this).apply { text = login.origin; textSize = 14f })
        content.addView(TextView(this).apply { text = "用户名：${login.username}"; textSize = 14f; setPadding(0, dp(8), 0, 0) })
        val password = TextView(this).apply {
            text = "密码：••••••••"
            textSize = 14f
            setPadding(0, dp(8), 0, 0)
        }
        content.addView(password)
        var revealed = false
        val dialog = AlertDialog.Builder(this)
            .setTitle("已保存的登录信息")
            .setView(content)
            .setNeutralButton("显示密码", null)
            .setNegativeButton("删除", null)
            .setPositiveButton("编辑", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                revealed = !revealed
                password.text = if (revealed) "密码：" + login.password else "密码：••••••••"
                dialog.getButton(AlertDialog.BUTTON_NEUTRAL).text = if (revealed) "隐藏密码" else "显示密码"
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                dialog.dismiss()
                showEditor(login)
            }
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener {
                AlertDialog.Builder(this)
                    .setTitle("删除密码？")
                    .setMessage("删除后会在下一次 Firefox Sync 时同步到其他设备。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("删除") { _, _ ->
                        lifecycleScope.launch {
                            runCatching { ModaFoxSync.loginsStorage().delete(login.guid) }
                                .onSuccess { refresh() }
                                .onFailure { showError(it) }
                        }
                    }.show()
                dialog.dismiss()
            }
        }
        dialog.show()
    }
    private fun showEditor(existing: Login?) {
        val fields = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        val site = EditText(this).apply {
            hint = "网站地址（https://example.com）"
            setText(existing?.origin.orEmpty())
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        val username = EditText(this).apply {
            hint = "用户名"
            setText(existing?.username.orEmpty())
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PERSON_NAME
        }
        val password = EditText(this).apply {
            hint = "密码"
            setText(existing?.password.orEmpty())
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        fields.addView(site)
        fields.addView(username)
        fields.addView(password)
        val dialog = AlertDialog.Builder(this)
            .setTitle(if (existing == null) "添加密码" else "编辑密码")
            .setView(fields)
            .setNegativeButton("取消", null)
            .setPositiveButton("保存", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val origin = normalizeOrigin(site.text.toString())
                val user = username.text.toString()
                val pass = password.text.toString()
                if (origin == null || pass.isBlank()) {
                    site.error = if (origin == null) "请输入有效的网站地址" else null
                    password.error = if (pass.isBlank()) "密码不能为空" else null
                    return@setOnClickListener
                }
                val entry = LoginEntry(
                    origin = origin,
                    formActionOrigin = existing?.formActionOrigin ?: if (existing?.httpRealm == null) origin else null,
                    httpRealm = existing?.httpRealm,
                    usernameField = existing?.usernameField.orEmpty(),
                    passwordField = existing?.passwordField.orEmpty(),
                    username = user,
                    password = pass
                )
                lifecycleScope.launch {
                    runCatching {
                        if (existing == null) ModaFoxSync.loginsStorage().addOrUpdate(entry)
                        else ModaFoxSync.loginsStorage().update(existing.guid, entry)
                    }.onSuccess {
                        dialog.dismiss()
                        refresh()
                    }.onFailure { showError(it) }
                }
            }
        }
        dialog.show()
    }

    private fun normalizeOrigin(value: String): String? = runCatching {
        val uri = Uri.parse(value.trim().let { if ("://" in it) it else "https://$it" })
        val scheme = uri.scheme?.lowercase()
        val host = uri.host?.takeIf { it.isNotBlank() }
        if ((scheme != "https" && scheme != "http") || host == null) return null
        buildString {
            append(scheme).append("://").append(host)
            if (uri.port != -1) append(":").append(uri.port)
        }
    }.getOrNull()

    private fun refresh() {
        lifecycleScope.launch {
            runCatching { ModaFoxSync.loginsStorage().list() }
                .onSuccess { allLogins = it.sortedBy { login -> login.origin.lowercase() }; renderList() }
                .onFailure { showError(it) }
        }
    }

    private fun showError(error: Throwable) {
        AlertDialog.Builder(this)
            .setTitle("操作失败")
            .setMessage(error.message ?: error.javaClass.simpleName)
            .setPositiveButton("确定", null)
            .show()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
