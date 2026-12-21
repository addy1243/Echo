package dev.echo.desktop

import java.nio.file.Path
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class DesktopStageIsolationTest {
    @Test fun diagnosticsRequirePackagedProductionWindows() {
        val launcher = "C:\\Apps\\EchoMusic\\EchoMusic.exe"
        assertTrue(desktopDiagnosticsAllowed(false, false, "Windows 11", launcher))
        assertFalse(desktopDiagnosticsAllowed(true, false, "Windows 11", launcher))
        assertFalse(desktopDiagnosticsAllowed(false, true, "Windows 11", launcher))
        assertFalse(desktopDiagnosticsAllowed(false, false, "Linux", launcher))
        assertFalse(desktopDiagnosticsAllowed(false, false, "Windows 11", null))
        assertFalse(desktopDiagnosticsAllowed(false, false, "Windows 11", "C:/Apps/EchoMusicStageLive.exe"))
    }

    @Test fun stageUsesSeparateStorageForLibraryOfflineFilesAndCredentials() {
        val appData = "C:/Users/test/AppData/Local"
        val production = desktopDataDirectory(false, appData, "C:/Users/test")
        val stage = desktopDataDirectory(true, appData, "C:/Users/test")

        assertEquals(Path.of(appData, "EchoMusic"), production)
        assertEquals(Path.of(appData, "EchoMusicStage"), stage)
        assertNotEquals(production, stage)
        assertEquals(Path.of("D:/EchoStage"), desktopDataDirectory(true, appData, "C:/Users/test", "D:/EchoStage"))
    }
    @Test fun liveStageUsesProductionBackendWithIsolatedDataAndNoUpdater() {
        val appData = "C:/Users/test/AppData/Local"
        val production = desktopDataDirectory(false, appData, "C:/Users/test")
        val simulator = desktopDataDirectory(true, appData, "C:/Users/test")
        val liveStage = desktopDataDirectory(false, appData, "C:/Users/test", "D:/ignored", liveStage = true)
        assertEquals(Path.of(appData, "EchoMusicStageLive"), liveStage)
        assertNotEquals(production, liveStage)
        assertNotEquals(simulator, liveStage)
        assertEquals(liveStage.resolve("library.json"), desktopLibraryPath(liveStage, false, true, "C:/production/library.json"))
        assertEquals(Path.of("C:/production/library.json"), desktopLibraryPath(production, false, false, "C:/production/library.json"))
        assertEquals(simulator.resolve("library.json"), desktopLibraryPath(simulator, true, false, "C:/production/library.json"))
        assertNotEquals(production.resolve("google-account.dpapi"), liveStage.resolve("google-account.dpapi"))
        assertFalse(desktopUpdatesEnabled(false, true))
        assertFalse(desktopUpdatesEnabled(true, false))
        assertTrue(desktopUpdatesEnabled(false, false))
        assertEquals("Echo for Windows", desktopConnectedPlaybackDeviceLabel(false))
        assertEquals("Echo Stage for Windows", desktopConnectedPlaybackDeviceLabel(true))
    }
}
