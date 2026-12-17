package org.modafox.browser.privacy

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.withResumed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import org.modafox.browser.util.runQuietly

private const val ALLOWED_AUTHENTICATORS =
    BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL

sealed class AuthGateResult {
    object Success : AuthGateResult()
    object Failed : AuthGateResult()
    object NotAvailable : AuthGateResult()
    data class Error(val message: String?) : AuthGateResult()
}

object DeviceAuthGate {

    fun isAuthenticationAvailable(context: Context): Boolean {
        val manager = BiometricManager.from(context)
        return manager.canAuthenticate(ALLOWED_AUTHENTICATORS) == BiometricManager.BIOMETRIC_SUCCESS
    }

    suspend fun authenticate(activity: FragmentActivity, title: String, subtitle: String): AuthGateResult {
        if (!isAuthenticationAvailable(activity)) return AuthGateResult.NotAvailable
        if (activity.isFinishing || activity.isDestroyed) return AuthGateResult.Failed

        PrivacyGuard.beginAuth()
        try {
            return withContext(Dispatchers.Main.immediate) {
                // Ensure the host Activity is RESUMED so BiometricPrompt never drops or fails in onStart.
                activity.lifecycle.withResumed {}
                if (activity.isFinishing || activity.isDestroyed) return@withContext AuthGateResult.Failed

                suspendCancellableCoroutine<AuthGateResult> { continuation ->
                    val executor = androidx.core.content.ContextCompat.getMainExecutor(activity)
                    val callback = object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                            if (continuation.isActive) continuation.resume(AuthGateResult.Success)
                        }

                        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                            if (continuation.isActive) {
                                val result = when (errorCode) {
                                    BiometricPrompt.ERROR_USER_CANCELED,
                                    BiometricPrompt.ERROR_CANCELED,
                                    BiometricPrompt.ERROR_NEGATIVE_BUTTON -> AuthGateResult.Failed
                                    else -> AuthGateResult.Error(errString.toString())
                                }
                                continuation.resume(result)
                            }
                        }

                        override fun onAuthenticationFailed() {}
                    }

                    runCatching {
                        val prompt = BiometricPrompt(activity, executor, callback)
                        val promptInfo = BiometricPrompt.PromptInfo.Builder()
                            .setTitle(title)
                            .setSubtitle(subtitle)
                            .setAllowedAuthenticators(ALLOWED_AUTHENTICATORS)
                            .build()

                        continuation.invokeOnCancellation { runQuietly { prompt.cancelAuthentication() } }
                        prompt.authenticate(promptInfo)
                    }.onFailure { err ->
                        if (continuation.isActive) continuation.resume(AuthGateResult.Error(err.message))
                    }
                }
            }
        } finally {
            PrivacyGuard.endAuth()
        }
    }
}
