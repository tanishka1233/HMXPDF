package com.hmx.pdf.security

/**
 * Process-wide lock state for the optional app lock.
 *
 * The app starts locked. Unlocking is remembered for the life of the process, but leaving the app
 * for longer than [graceMs] locks it again. The grace period keeps a quick trip to the notification
 * shade, a permission dialog or another app's file picker from forcing a second authentication.
 *
 * A small started-activity counter means moving from Quick Preview to the full document window (or
 * from the launcher to a document window) does not look like the app went to the background.
 *
 * Pure JVM so the state machine is covered by ordinary unit tests; [AppLockSession] is the process
 * singleton the Activities use.
 */
class AppLockSessionState(
    private val graceMs: Long = DEFAULT_GRACE_MS,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private var startedActivities = 0
    private var unlocked = false
    private var backgroundedAt = 0L

    /** Called when an Activity reaches `onStart`. Returns whether the app is still unlocked. */
    @Synchronized
    fun onActivityStarted(): Boolean {
        startedActivities++
        if (startedActivities == 1) {
            if (backgroundedAt != 0L && clock() - backgroundedAt > graceMs) {
                unlocked = false
            }
            backgroundedAt = 0L
        }
        return unlocked
    }

    /** Called when an Activity reaches `onStop`. The last one records when the app left. */
    @Synchronized
    fun onActivityStopped() {
        startedActivities = (startedActivities - 1).coerceAtLeast(0)
        if (startedActivities == 0) {
            backgroundedAt = clock()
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

    companion object {
        /** Long enough for a quick system dialog, short enough that a real absence re-locks. */
        const val DEFAULT_GRACE_MS = 30_000L
    }
}

/** The one process-wide instance. A new process always starts locked. */
object AppLockSession {
    private val state = AppLockSessionState()

    fun onActivityStarted(): Boolean = state.onActivityStarted()
    fun onActivityStopped() = state.onActivityStopped()
    fun isUnlocked(): Boolean = state.isUnlocked()
    fun markUnlocked() = state.unlock()
    fun lockNow() = state.lock()
}
