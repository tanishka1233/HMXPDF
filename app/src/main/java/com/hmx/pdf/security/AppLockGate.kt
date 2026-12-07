package com.hmx.pdf.security

import android.content.SharedPreferences
import android.widget.Toast
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.hmx.pdf.R
import com.hmx.pdf.data.repository.AppSettingsManager
import com.hmx.pdf.ui.components.GlassSettings
import com.hmx.pdf.ui.components.LiquidButton
import com.hmx.pdf.ui.components.liquidGlassPanel
import com.hmx.pdf.ui.theme.LiquidGlassColors
import com.hmx.pdf.ui.theme.LocalIsDarkMode
import com.hmx.pdf.ui.theme.LocalReducedGlassMotion
import com.hmx.pdf.ui.utils.TabEntranceState
import com.hmx.pdf.ui.utils.rememberUISensor
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop

/** The Home hero's display face, reused for the lock screen's small brand wordmark. */
private val LockBrandFont = FontFamily(
    Font(R.font.sour_gummy_regular, FontWeight.Normal),
    Font(R.font.sour_gummy_bold, FontWeight.Bold)
)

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
    // The system prompt is already showing. Keeps the button from starting a second prompt and
    // gives the person feedback while the fingerprint/PIN dialog owns the screen.
    var authenticating by remember { mutableStateOf(false) }
    val lifecycleOwner = LocalLifecycleOwner.current
    val reduceGlassMotion = remember { AppSettingsManager.getReduceGlassMotion(context) }
    // The lock screen itself is always dark, but when it is dismissed the status-bar icons must go
    // back to the content's own theme, not stay white over a light Home screen.
    val themeMode = remember { AppSettingsManager.getThemeMode(context) }
    val contentIsDark = when (themeMode) {
        1 -> false
        2 -> true
        else -> isSystemInDarkTheme()
    }

    // DocsApp normally loads the user's Liquid Glass tuning, but it is not composed while locked.
    // Loading it here lets the lock screen honour the same blur/tint/highlight settings. The call is
    // idempotent and only reads a handful of floats on the main thread.
    remember(context) {
        GlassSettings.load(context)
        true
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
        if (enabled) {
            ProtectedContent(context) { content() }
        } else {
            content()
        }
        return
    }

    LockScreen(
        activity = activity,
        contentIsDark = contentIsDark,
        authenticating = authenticating,
        reduceGlassMotion = reduceGlassMotion,
        message = message,
        onUnlock = { if (!authenticating) attempt++ }
    )

    LaunchedEffect(enabled, unlocked, attempt) {
        if (!enabled || (unlocked && AppLockSession.isUnlocked())) return@LaunchedEffect
        // A retry starts from a clean slate; a previous system error should not linger over the
        // fresh prompt.
        message = null
        if (!AppLockAuthenticator.canAuthenticate(context)) {
            // Never trap the person behind a lock the device can no longer satisfy. This also
            // covers biometrics being removed after the setting was enabled.
            AppLockSession.markUnlocked()
            UnlockTrace.stateApplied(context)
            TabEntranceState.homeShown = true
            UnlockTrace.entranceSuppressed(context)
            unlocked = true
            Toast.makeText(context, R.string.app_lock_unavailable, Toast.LENGTH_LONG).show()
            return@LaunchedEffect
        }
        authenticating = true
        try {
            when (val result = AppLockAuthenticator.authenticate(activity)) {
                AppLockAuthResult.Success -> {
                    AppLockSession.markUnlocked()
                    UnlockTrace.stateApplied(context)
                    // The lock screen was the launch surface, so Home's first-visit stagger would
                    // otherwise replay as a ~0.6 s fade from a blank screen after a successful
                    // unlock. Draw the protected content at full opacity on its very first frame.
                    TabEntranceState.homeShown = true
                    UnlockTrace.entranceSuppressed(context)
                    unlocked = true
                    message = null
                }

                AppLockAuthResult.Cancelled -> Unit

                is AppLockAuthResult.Error -> message = result.message
            }
        } finally {
            authenticating = false
        }
    }
}

/**
 * Wraps the protected content only to mark the first frame it is actually drawn, so the debug log
 * can report authentication-callback → content-visible without touching the UI tree. The wrapper
 * is a plain fill-size Box; it changes nothing about layout or drawing.
 */
@Composable
private fun ProtectedContent(
    context: android.content.Context,
    content: @Composable () -> Unit
) {
    val reported = remember { booleanArrayOf(false) }
    Box(
        Modifier
            .fillMaxSize()
            .drawWithContent {
                drawContent()
                if (!reported[0]) {
                    reported[0] = true
                    UnlockTrace.firstFrame(context)
                }
            }
    ) {
        content()
    }
}

/**
 * The locked surface: an opaque, layered deep-dark gradient (never the protected content) with a
 * frosted glass card floating on it. The glass samples only this screen's own gradient through a
 * local backdrop layer, so there is nothing to reveal behind it even if a prompt or screenshot
 * catches the window mid-transition.
 *
 * A security screen stays dark on purpose: it reads as a deliberate boundary rather than another
 * page of the document UI, and it keeps the white title/Unlock label at a reliable contrast no
 * matter which app theme the person chose.
 */
@Composable
private fun LockScreen(
    activity: FragmentActivity,
    contentIsDark: Boolean,
    authenticating: Boolean,
    reduceGlassMotion: Boolean,
    message: String?,
    onUnlock: () -> Unit
) {
    // enableEdgeToEdge() picks bar icons from the *system* night mode. This surface is always dark,
    // so force light (white) status/navigation icons over it; on dismissal put the content's own
    // theme back.
    val view = LocalView.current
    DisposableEffect(activity, view, contentIsDark) {
        val controller = WindowCompat.getInsetsController(activity.window, view)
        controller.isAppearanceLightStatusBars = false
        controller.isAppearanceLightNavigationBars = false
        onDispose {
            controller.isAppearanceLightStatusBars = !contentIsDark
            controller.isAppearanceLightNavigationBars = !contentIsDark
        }
    }

    CompositionLocalProvider(
        LocalIsDarkMode provides true,
        LocalReducedGlassMotion provides reduceGlassMotion
    ) {
        val backdrop = rememberLayerBackdrop()
        val uiSensor = rememberUISensor()
        val accent = LiquidGlassColors.Blue
        val text = LiquidGlassColors.text(true)
        val sub = LiquidGlassColors.secondary(true)
        val danger = LiquidGlassColors.danger(true)

        val glowTransition = rememberInfiniteTransition(label = "lockGlow")
        val animatedGlow by glowTransition.animateFloat(
            initialValue = 0.16f,
            targetValue = 0.30f,
            animationSpec = infiniteRepeatable(
                animation = tween(2200, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "lockGlowAlpha"
        )
        val glow = if (reduceGlassMotion) 0.22f else animatedGlow

        val baseColors = listOf(Color(0xFF04050A), Color(0xFF0A0D18), Color(0xFF05060C))
        val glowTop = Color(0xFF5E5CE6).copy(alpha = 0.30f)
        val glowBottom = Color(0xFF0A84FF).copy(alpha = 0.20f)
        val sheen = Color.White.copy(alpha = 0.05f)

        Box(Modifier.fillMaxSize()) {
            // The only thing the glass samples: the lock screen's own gradient, never app content.
            Box(
                Modifier
                    .fillMaxSize()
                    .layerBackdrop(backdrop)
                    .drawBehind {
                        drawRect(Brush.verticalGradient(baseColors))
                        drawRect(
                            Brush.radialGradient(
                                colors = listOf(glowTop, Color.Transparent),
                                center = Offset(size.width * 0.16f, size.height * 0.06f),
                                radius = size.maxDimension * 0.9f
                            )
                        )
                        drawRect(
                            Brush.radialGradient(
                                colors = listOf(glowBottom, Color.Transparent),
                                center = Offset(size.width * 0.90f, size.height),
                                radius = size.maxDimension * 0.8f
                            )
                        )
                        drawRect(
                            Brush.verticalGradient(
                                colors = listOf(sheen, Color.Transparent),
                                startY = 0f,
                                endY = size.height * 0.42f
                            )
                        )
                    }
            )

            Box(
                Modifier
                    .fillMaxSize()
                    .systemBarsPadding(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    Modifier
                        .widthIn(max = 420.dp)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp, vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    BasicText(
                        stringResource(R.string.app_name),
                        style = TextStyle(
                            color = sub,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 3.sp,
                            fontFamily = LockBrandFont,
                            textAlign = TextAlign.Center
                        )
                    )
                    Spacer(Modifier.height(24.dp))
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .liquidGlassPanel(
                                backdrop = backdrop,
                                uiSensor = uiSensor,
                                containerColorOverride = Color(0xFF12162A).copy(alpha = 0.55f),
                                withShadow = true
                            )
                            .padding(horizontal = 28.dp, vertical = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        LockBadge(accent = accent, glow = glow)
                        Spacer(Modifier.height(20.dp))
                        BasicText(
                            stringResource(R.string.app_lock_title),
                            modifier = Modifier.fillMaxWidth(),
                            style = TextStyle(
                                color = text,
                                fontSize = 24.sp,
                                lineHeight = 30.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )
                        )
                        Spacer(Modifier.height(8.dp))
                        BasicText(
                            stringResource(R.string.app_lock_body),
                            modifier = Modifier.fillMaxWidth(),
                            style = TextStyle(
                                color = sub,
                                fontSize = 14.sp,
                                lineHeight = 20.sp,
                                textAlign = TextAlign.Center
                            )
                        )
                        if (!message.isNullOrBlank()) {
                            Spacer(Modifier.height(14.dp))
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(danger.copy(alpha = 0.12f))
                                    .padding(horizontal = 14.dp, vertical = 10.dp)
                                    .semantics { liveRegion = LiveRegionMode.Polite },
                                contentAlignment = Alignment.Center
                            ) {
                                BasicText(
                                    message,
                                    style = TextStyle(
                                        color = danger,
                                        fontSize = 13.sp,
                                        lineHeight = 18.sp,
                                        textAlign = TextAlign.Center
                                    )
                                )
                            }
                        }
                        Spacer(Modifier.height(26.dp))
                        LiquidButton(
                            onClick = { if (!authenticating) onUnlock() },
                            backdrop = backdrop,
                            tint = accent,
                            isInteractive = !authenticating,
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer { alpha = if (authenticating) 0.75f else 1f }
                        ) {
                            if (authenticating) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    color = Color.White,
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(
                                    Icons.Rounded.LockOpen,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                    tint = Color.White
                                )
                            }
                            BasicText(
                                stringResource(R.string.app_lock_unlock),
                                style = TextStyle(
                                    color = Color.White,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            )
                        }
                    }
                }
            }
        }
    }
}

/** The illuminated lock mark: a soft accent halo behind a glass tile with a specular rim. */
@Composable
private fun LockBadge(accent: Color, glow: Float) {
    val shape = RoundedCornerShape(22.dp)
    val badgeBrush = Brush.linearGradient(
        listOf(Color.White.copy(alpha = 0.16f), Color.White.copy(alpha = 0.04f))
    )
    val borderBrush = Brush.linearGradient(
        listOf(Color.White.copy(alpha = 0.34f), Color.White.copy(alpha = 0.06f))
    )
    Box(
        Modifier
            .size(96.dp)
            .drawBehind {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(accent.copy(alpha = glow), Color.Transparent)
                    )
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier
                .size(64.dp)
                .clip(shape)
                .background(badgeBrush)
                .border(1.dp, borderBrush, shape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Rounded.Lock,
                contentDescription = null,
                modifier = Modifier.size(30.dp),
                tint = accent
            )
        }
    }
}
