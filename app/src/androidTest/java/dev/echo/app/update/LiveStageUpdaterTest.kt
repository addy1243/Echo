package dev.echo.app.update

import androidx.test.core.app.ApplicationProvider
import dev.echo.app.BuildConfig
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class LiveStageUpdaterTest {
    @Test fun liveStageNeverOffersOrInstallsProductionApk() = runBlocking {
        assumeTrue("Live Stage build only", BuildConfig.LIVE_STAGE)
        val updater = AppUpdater(ApplicationProvider.getApplicationContext())
        val message = "Updates are unavailable in this test build."
        assertEquals(message, updater.check(manual = true))
        assertTrue(updater.status.value is UpdateStatus.Idle)
        updater.download(UpdateRelease(999, "test", "https://github.com/addy1243/Echo/releases/download/test/EchoMusic-999.apk", 1, "a".repeat(64), ""))
        assertEquals(message, (updater.status.value as UpdateStatus.Failed).message)
        val error = runCatching { updater.installationIntent() }.exceptionOrNull()
        assertTrue(error is IllegalStateException)
        assertEquals(message, error?.message)
    }
}
