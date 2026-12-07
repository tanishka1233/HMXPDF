package com.hmx.pdf.security

import android.app.KeyguardManager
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

    /**
     * Whether the device can satisfy one of the authenticators the prompt offers.
     *
     * A secure keyguard (PIN/pattern/password) counts on every API level, not only below API 30.
     * The single `BIOMETRIC_WEAK or DEVICE_CREDENTIAL` query is not used as the only signal
     * because some OEM builds report it as unavailable on PIN-only devices even though the
     * device-credential fallback works, which previously made the Settings switch unusable or let
     * the gate fail open.
     */
    fun canAuthenticate(context: Context): Boolean {
        val biometric = BiometricManager.from(context).canAuthenticate(
            BiometricManager.Authenticators.BIOMETRIC_WEAK
        ) == BiometricManager.BIOMETRIC_SUCCESS
        if (biometric) return true
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        return keyguard?.isDeviceSecure == true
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
                        UnlockTrace.authenticated(activity)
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
            UnlockTrace.prompt(activity)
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
