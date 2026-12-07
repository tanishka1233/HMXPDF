package com.hmx.pdf.security

/**
 * Process-wide lock state for the optional app lock.
 *
 * The app starts locked and locks again as soon as the **last** HMXPDF Activity stops. That is the
 * important rule: a process that survives in the background must not keep a "recently unlocked"
 * grant, otherwise reopening HMXPDF from Recents — or opening another document from a file manager
 * while the process is warm — would show content without asking again.
 *
 * A small started-activity counter keeps a move between the app's own Activities (for example
 * Quick Preview handing a file to the full document window) from looking like the app went to the
 * background. Configuration changes are reported separately so rotating the device does not demand
 * authentication again.
 *
 * Pure JVM so the state machine is covered by ordinary unit tests; [AppLockSession] is the process
 * singleton the Activities use.
 */
class AppLockSessionState {

    private var startedActivities = 0
    private var unlocked = false

    /** Called when an Activity reaches `onStart`. Returns whether the app is still unlocked. */
    @Synchronized
    fun onActivityStarted(): Boolean {
        startedActivities++
        return unlocked
    }

    /**
     * Called when an Activity reaches `onStop` (or its composition is disposed).
     *
     * @param lockWhenLast `false` only for a configuration change: the Activity is being recreated,
     *   not backgrounded, so the unlock grant must survive the rotation. Everything else locks the
     *   session once no HMXPDF Activity is started any more.
     */
    @Synchronized
    fun onActivityStopped(lockWhenLast: Boolean = true) {
        startedActivities = (startedActivities - 1).coerceAtLeast(0)
        if (lockWhenLast && startedActivities == 0) {
            unlocked = false
        }
    }

    @Synchronized
    fun unlock() {
        unlocked = true
    }

    @Synchronized
    fun lock() {
        unlocked = false
    }

    @Synchronized
    fun isUnlocked(): Boolean = unlocked
}

/** The one process-wide instance. A new process always starts locked. */
object AppLockSession {
    private val state = AppLockSessionState()

    fun onActivityStarted(): Boolean = state.onActivityStarted()
    fun onActivityStopped(lockWhenLast: Boolean = true) = state.onActivityStopped(lockWhenLast)
    fun isUnlocked(): Boolean = state.isUnlocked()
    fun markUnlocked() = state.unlock()
    fun lockNow() = state.lock()
}
