package com.hmx.pdf.security

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The optional app-lock state machine, tested as pure JVM code. R8 requires the app to start
 * locked, stay unlocked while moving between its own Activities, lock as soon as the last Activity
 * stops, and keep the grant across a configuration change.
 */
class AppLockSessionTest {

    private fun state(): AppLockSessionState = AppLockSessionState()

    @Test
    fun aNewProcessStartsLocked() {
        assertFalse(state().isUnlocked())
    }

    @Test
    fun unlockingSurvivesMovingBetweenOwnActivities() {
        val session = state()
        assertFalse(session.onActivityStarted()) // MainActivity

        session.unlock()
        assertTrue(session.isUnlocked())

        assertTrue(session.onActivityStarted()) // DocumentActivity / Quick Preview
        session.onActivityStopped() // MainActivity stops behind it
        assertTrue("Moving between the app's own Activities is not backgrounding", session.isUnlocked())

        assertTrue(session.onActivityStarted()) // MainActivity returns
    }

    @Test
    fun leavingTheAppLocksImmediatelyEvenForAShortTrip() {
        val session = state()
        session.onActivityStarted()
        session.unlock()

        session.onActivityStopped() // the last Activity stopped: Home / Recents / external app

        assertFalse("Any return to the foreground must authenticate", session.isUnlocked())
        assertFalse(session.onActivityStarted())
    }

    @Test
    fun aWarmProcessCannotReopenWithoutAuthenticating() {
        val session = state()
        session.onActivityStarted()
        session.unlock()
        session.onActivityStopped()
        session.onActivityStarted() // reopen from Recents or via an external document intent
        assertFalse(session.isUnlocked())
    }

    @Test
    fun theLastOfTwoActivitiesLocksTheSession() {
        val session = state()
        session.onActivityStarted()
        session.unlock()
        session.onActivityStarted()

        session.onActivityStopped()
        assertTrue(session.isUnlocked())

        session.onActivityStopped()
        assertFalse(session.isUnlocked())
    }

    @Test
    fun configurationChangeDoesNotForceAuthentication() {
        val session = state()
        session.onActivityStarted()
        session.unlock()

        // A rotation tears down the old Activity and recreates it; it is not a background trip.
        session.onActivityStopped(lockWhenLast = false)
        assertTrue(session.isUnlocked())

        assertTrue(session.onActivityStarted())
    }

    @Test
    fun explicitLockTakesEffectImmediately() {
        val session = state()
        session.unlock()
        session.lock()
        assertFalse(session.isUnlocked())
    }
}
