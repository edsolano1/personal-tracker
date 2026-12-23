package com.edsolano.tracker.lock

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLockTest {
    private val min = AppLock.GRACE

    @Test fun startsLocked() = assertTrue(AppLock.locked)
    @Test fun staysLockedHoweverQuickTheReturn() = assertTrue(AppLock.shouldLock(true, null, 5))
    @Test fun quickTripStaysOpen() = assertFalse(AppLock.shouldLock(false, 1_000, 1_000 + min - 1))
    @Test fun aMinuteAwayLocks() = assertTrue(AppLock.shouldLock(false, 1_000, 1_000 + min))
    @Test fun foldingThePhoneStaysOpen() = assertFalse(AppLock.shouldLock(false, null, 9_999_999))
}
