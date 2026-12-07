package com.hmx.pdf.security

import android.content.SharedPreferences
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.hmx.pdf.R
import com.hmx.pdf.data.repository.AppSettingsManager
import com.hmx.pdf.ui.theme.LiquidGlassColors

/**
 * Optional app lock. Wrap the real content of every entry Activity with this gate:
 * MainActivity (and therefore DocumentActivity) and QuickPreviewActivity.
 *
 * When the setting is off, or the process has been unlocked, [content] composes normally. When the
 * app is locked, an opaque lock screen replaces the content, so an external document intent can
 * never draw a document behind a translucent prompt.
 *
 * Authentication is delegated to [AppLockAuthenticator] (AndroidX BiometricPrompt). Nothing about
 * a fingerprint, face or device credential is stored by HMXPDF.
 */
@Composable
fun AppLockGate(
    activity: FragmentActivity,
    content: @Composable () -> Unit
) {
    val context = activity
    var enabled by remember { mutableStateOf(AppSettingsManager.getAppLockEnabled(context)) }
    var unlocked by remember { mutableStateOf(AppLockSession.isUnlocked()) }
    var message by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    val themeMode = remember { AppSettingsManager.getThemeMode(context) }
    val systemDark = isSystemInDarkTheme()
    val isDark = when (themeMode) {
        1 -> false
        2 -> true
        else -> systemDark
    }

    // Keep the process-level session in step with every Activity's lifecycle. The setting is
    // re-read on each ON_START and watched live, so turning the lock on takes effect immediately
    // (and prompts over the current screen) instead of only after a restart.
    //
    // Locking happens when the *last* HMXPDF Activity stops. A configuration change is the one
    // exception: the Activity is recreated, not backgrounded, so the rotation must not force a
    // second authentication.
    DisposableEffect(lifecycleOwner, context) {
        var started = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    val nowEnabled = AppSettingsManager.getAppLockEnabled(context)
                    enabled = nowEnabled
                    // Track the Activity even while the setting is off. Otherwise enabling the
                    // lock mid-session would not be paired with a later ON_STOP, the session would
                    // stay "unlocked" for the rest of the process, and the very next return would
                    // bypass the prompt.
                    if (!started) {
                        started = true
                        AppLockSession.onActivityStarted()
                    }
                    if (nowEnabled) {
                        unlocked = AppLockSession.isUnlocked()
                    } else {
                        // Turning the lock off must not leave a stale "unlocked" grant behind if
                        // it is turned on again in the same process.
                        AppLockSession.lockNow()
                    }
                }

                Lifecycle.Event.ON_STOP -> if (started) {
                    started = false
                    AppLockSession.onActivityStopped(
                        lockWhenLast = !activity.isChangingConfigurations
                    )
                }

                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)

        val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == AppSettingsManager.KEY_APP_LOCK) {
                val nowEnabled = AppSettingsManager.getAppLockEnabled(context)
                enabled = nowEnabled
                if (nowEnabled) {
                    // Lock what is on screen now. The effect below asks for authentication, which
                    // makes the switch verifiable at once instead of on the next cold start.
                    AppLockSession.lockNow()
                    unlocked = false
                }
            }
        }
        AppSettingsManager.registerAppLockListener(context, preferenceListener)

        onDispose {
            AppSettingsManager.unregisterAppLockListener(context, preferenceListener)
            if (started) {
                AppLockSession.onActivityStopped(
                    lockWhenLast = !activity.isChangingConfigurations
                )
            }
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // The session is the source of truth: a stale local `unlocked` must never outlive a relock.
    if (!enabled || (unlocked && AppLockSession.isUnlocked())) {
        content()
        return
    }

    LockScreen(
        isDark = isDark,
        message = message,
        onUnlock = { attempt++ }
    )

    LaunchedEffect(enabled, unlocked, attempt) {
        if (!enabled || (unlocked && AppLockSession.isUnlocked())) return@LaunchedEffect
        if (!AppLockAuthenticator.canAuthenticate(context)) {
            // Never trap the person behind a lock the device can no longer satisfy. This also
            // covers biometrics being removed after the setting was enabled.
            AppLockSession.markUnlocked()
            unlocked = true
            Toast.makeText(context, R.string.app_lock_unavailable, Toast.LENGTH_LONG).show()
            return@LaunchedEffect
        }
        when (val result = AppLockAuthenticator.authenticate(activity)) {
            AppLockAuthResult.Success -> {
                AppLockSession.markUnlocked()
                unlocked = true
                message = null
            }

            AppLockAuthResult.Cancelled -> Unit

            is AppLockAuthResult.Error -> message = result.message
        }
    }
}

@Composable
private fun LockScreen(
    isDark: Boolean,
    message: String?,
    onUnlock: () -> Unit
) {
    // Back closes the window without revealing anything; it never dismisses the lock in place.
    val background = if (isDark) Color(0xFF0B0B0F) else Color(0xFFF2F2F7)
    val ink = LiquidGlassColors.text(isDark)
    val sub = LiquidGlassColors.secondary(isDark)
    Box(
        Modifier
            .fillMaxSize()
            .background(background)
            .systemBarsPadding(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier.padding(horizontal = 32.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(LiquidGlassColors.Blue.copy(alpha = if (isDark) 0.22f else 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.Lock,
                    contentDescription = null,
                    modifier = Modifier.size(32.dp),
                    tint = LiquidGlassColors.Blue
                )
            }
            BasicText(
                stringResource(R.string.app_lock_title),
                style = TextStyle(ink, 22.sp, FontWeight.Bold, textAlign = TextAlign.Center)
            )
            BasicText(
                stringResource(R.string.app_lock_body),
                style = TextStyle(sub, 14.sp, textAlign = TextAlign.Center)
            )
            if (!message.isNullOrBlank()) {
                BasicText(
                    message,
                    style = TextStyle(LiquidGlassColors.Red, 13.sp, textAlign = TextAlign.Center)
                )
            }
            Box(
                Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(LiquidGlassColors.Blue)
                    .clickable(role = Role.Button) { onUnlock() }
                    .padding(horizontal = 30.dp, vertical = 14.dp)
            ) {
                BasicText(
                    stringResource(R.string.app_lock_unlock),
                    style = TextStyle(Color.White, 16.sp, FontWeight.SemiBold)
                )
            }
        }
    }
}
