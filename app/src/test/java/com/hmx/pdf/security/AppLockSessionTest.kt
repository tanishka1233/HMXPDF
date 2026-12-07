package com.hmx.pdf.security

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The optional app-lock state machine, tested as pure JVM code. R8 requires the app to start
 * locked, stay unlocked while moving between its own Activities, and lock again after a real
 * absence longer than the grace period.
 */
class AppLockSessionTest {

    private var now = 1_000_000L

    private fun state(graceMs: Long = 1_000L): AppLockSessionState =
        AppLockSessionState(graceMs = graceMs, clock = { now })

    @Test
    fun aNewProcessStartsLocked() {
        assertFalse(state().isUnlocked())
    }

    @Test
    fun unlockingSurvivesAShortTripToTheBackground() {
        val session = state(graceMs = 1_000L)
        assertFalse(session.onActivityStarted())

        session.unlock()
        assertTrue(session.isUnlocked())

        session.onActivityStopped()
        now += 500L
        assertTrue(session.onActivityStarted())
    }

    @Test
    fun aLongAbsenceLocksAgain() {
        val session = state(graceMs = 1_000L)
        session.onActivityStarted()
        session.unlock()

        session.onActivityStopped()
        now += 1_500L

        assertFalse(session.onActivityStarted())
    }

    @Test
    fun movingBetweenTwoActivitiesIsNotBackgroundingTheApp() {
        val session = state(graceMs = 1_000L)
        session.onActivityStarted() // MainActivity
        session.unlock()
        session.onActivityStarted() // DocumentActivity / Quick Preview
        session.onActivityStopped() // MainActivity stops behind it

        now += 5_000L
        assertTrue(session.onActivityStarted()) // MainActivity returns while the document is open

        session.onActivityStopped()
        session.onActivityStopped()
        now += 5_000L
        assertFalse(session.onActivityStarted())
    }

    @Test
    fun explicitLockTakesEffectImmediately() {
        val session = state()
        session.unlock()
        session.lock()
        assertFalse(session.isUnlocked())
    }
}
