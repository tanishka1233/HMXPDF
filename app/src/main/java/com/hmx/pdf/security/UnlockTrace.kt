package com.hmx.pdf.security

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.SystemClock
import android.util.Log

/**
 * Debug-only timing for the app-lock unlock path.
 *
 * It exists to answer one question on a real device: after Android reports a successful
 * authentication, how much of the remaining wait is ours (state update + first frame) and how much
 * belongs to the system prompt's own dismissal animation? Only event names and millisecond deltas
 * are logged, never a credential, document name or any other user content, and only in a
 * debuggable build (`FLAG_DEBUGGABLE`), so a release APK stays silent.
 *
 * All calls happen on the main thread: the BiometricPrompt callback executor is the main executor,
 * and the gate applies its state there too.
 */
internal object UnlockTrace {

    private const val TAG = "HMXPDF-Unlock"

    private var promptAt = 0L
    private var callbackAt = 0L
    private var stateAt = 0L

    private fun enabled(context: Context): Boolean =
        (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

    /** The prompt is about to be shown. */
    fun prompt(context: Context) {
        if (!enabled(context)) return
        promptAt = SystemClock.elapsedRealtime()
        Log.d(TAG, "prompt requested")
    }

    /** Android's success callback arrived. */
    fun authenticated(context: Context) {
        if (!enabled(context)) return
        callbackAt = SystemClock.elapsedRealtime()
        val fromPrompt = if (promptAt > 0L) " (+${callbackAt - promptAt} ms from prompt)" else ""
        Log.d(TAG, "authentication callback$fromPrompt")
    }

    /** The gate has committed the unlocked state. */
    fun stateApplied(context: Context) {
        if (!enabled(context)) return
        stateAt = SystemClock.elapsedRealtime()
        val fromCallback = if (callbackAt > 0L) " (+${stateAt - callbackAt} ms from callback)" else ""
        Log.d(TAG, "unlocked state applied$fromCallback")
    }

    /** The first frame with the protected content has been submitted. Consumes the measurement. */
    fun firstFrame(context: Context) {
        if (!enabled(context)) return
        val state = stateAt
        if (state == 0L) return
        stateAt = 0L
        val now = SystemClock.elapsedRealtime()
        val fromCallback = if (callbackAt > 0L) ", +${now - callbackAt} ms from callback" else ""
        Log.d(TAG, "protected content first frame (+${now - state} ms from state$fromCallback)")
    }

    /** Home's first-visit stagger was skipped because the lock screen was the launch surface. */
    fun entranceSuppressed(context: Context) {
        if (!enabled(context)) return
        Log.d(TAG, "home first-visit entrance suppressed for unlock")
    }
}
