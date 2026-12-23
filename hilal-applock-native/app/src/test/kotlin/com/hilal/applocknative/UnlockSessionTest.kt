package com.hilal.applocknative

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UnlockSessionTest {
    @Test
    fun biometricUnlockSurvivesAuthenticationActivityThenAppliesOnlyToOneVisit() {
        val session = UnlockSession()

        session.allow("com.example.mail")
        session.onForegroundChanged("com.hilal.applocknative")
        assertTrue(session.isAllowed("com.example.mail"))

        session.onForegroundChanged("com.example.mail")
        assertTrue(session.isAllowed("com.example.mail"))

        session.onForegroundChanged("com.example.browser")
        assertFalse(session.isAllowed("com.example.mail"))

        session.onForegroundChanged("com.example.mail")
        assertFalse(session.isAllowed("com.example.mail"))
    }

    @Test
    fun remainingInTheUnlockedAppKeepsTheCurrentVisitOpen() {
        val session = UnlockSession()
        session.allow("com.example.mail", alreadyForeground = true)

        session.onForegroundChanged("com.example.mail")

        assertTrue(session.isAllowed("com.example.mail"))
    }

    @Test
    fun authenticationGrantExpiresIfTheTargetAppDoesNotReturn() {
        var now = 1_000L
        val session = UnlockSession { now }
        session.allow("com.example.mail")

        now += 15_001L
        session.onForegroundChanged("com.example.browser")

        assertFalse(session.isAllowed("com.example.mail"))
    }
}
