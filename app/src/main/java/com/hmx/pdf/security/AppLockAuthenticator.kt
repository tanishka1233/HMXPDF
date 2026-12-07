package com.hmx.pdf.security

import android.content.Context
import android.os.Build
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.hmx.pdf.R
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

internal sealed interface AppLockAuthResult {
    data object Success : AppLockAuthResult
    data object Cancelled : AppLockAuthResult
    data class Error(val message: String?) : AppLockAuthResult
}

/**
 * Thin wrapper around AndroidX [BiometricPrompt]. The app never sees or stores a biometric or a
 * device credential: Android owns the prompt and only tells us whether authentication succeeded.
 *
 * Device-credential fallback is offered where the platform supports it. On API 30+ both weak
 * biometrics and the device credential are allowed together; on API 23–29 the library's
 * `setDeviceCredentialAllowed` fallback is used.
 */
internal object AppLockAuthenticator {

    fun canAuthenticate(context: Context): Boolean {
        val manager = BiometricManager.from(context)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            manager.canAuthenticate(
                BiometricManager.Authenticators.BIOMETRIC_WEAK or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            ) == BiometricManager.BIOMETRIC_SUCCESS
        } else {
            val biometric = manager.canAuthenticate(
                BiometricManager.Authenticators.BIOMETRIC_WEAK
            ) == BiometricManager.BIOMETRIC_SUCCESS
            val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE)
                as? android.app.KeyguardManager
            biometric || keyguard?.isDeviceSecure == true
        }
    }

    suspend fun authenticate(activity: FragmentActivity): AppLockAuthResult =
        suspendCancellableCoroutine { continuation ->
            val prompt = BiometricPrompt(
                activity,
                ContextCompat.getMainExecutor(activity),
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(
                        result: BiometricPrompt.AuthenticationResult
                    ) {
                        if (continuation.isActive) continuation.resume(AppLockAuthResult.Success)
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        if (!continuation.isActive) return
                        val result = when (errorCode) {
                            BiometricPrompt.ERROR_NEGATIVE_BUTTON,
                            BiometricPrompt.ERROR_USER_CANCELED,
                            BiometricPrompt.ERROR_CANCELED -> AppLockAuthResult.Cancelled

                            else -> AppLockAuthResult.Error(errString.toString().ifBlank { null })
                        }
                        continuation.resume(result)
                    }

                    // A single non-matching finger does not end the prompt; Android lets the person
                    // try again. Do not resolve here.
                    override fun onAuthenticationFailed() = Unit
                }
            )
            continuation.invokeOnCancellation { runCatching { prompt.cancelAuthentication() } }
            runCatching { prompt.authenticate(promptInfo(activity)) }
                .onFailure { failure ->
                    if (continuation.isActive) {
                        continuation.resume(AppLockAuthResult.Error(failure.message))
                    }
                }
        }

    private fun promptInfo(activity: FragmentActivity): BiometricPrompt.PromptInfo {
        val builder = BiometricPrompt.PromptInfo.Builder()
            .setTitle(activity.getString(R.string.app_lock_prompt_title))
            .setSubtitle(activity.getString(R.string.app_lock_prompt_subtitle))
            .setConfirmationRequired(false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_WEAK or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
        } else {
            @Suppress("DEPRECATION")
            builder.setDeviceCredentialAllowed(true)
        }
        return builder.build()
    }
}
