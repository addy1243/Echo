package dev.echo.app.update

import java.util.concurrent.TimeUnit
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForegroundUpdatePolicyTest {
    @Test fun foregroundCheckUsesShortCooldownAndAutomaticDailyCooldown() {
        val withinDay = TimeUnit.HOURS.toMillis(1)
        assertTrue(shouldSkipAutomaticCheck(withinDay, bypassAutomaticCooldown = false))
        assertFalse(shouldSkipAutomaticCheck(TimeUnit.MINUTES.toMillis(6), bypassAutomaticCooldown = true))
        assertTrue(shouldSkipAutomaticCheck(TimeUnit.MINUTES.toMillis(1), bypassAutomaticCooldown = true))
        assertFalse(shouldSkipAutomaticCheck(TimeUnit.HOURS.toMillis(25), bypassAutomaticCooldown = false))
    }
}
