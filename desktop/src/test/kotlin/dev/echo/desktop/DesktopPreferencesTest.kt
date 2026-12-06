package dev.echo.desktop

import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DesktopPreferencesTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun tutorialCompletionPersistsWithoutDroppingExistingPreferences() {
        val file = temporary.root.toPath().resolve("preferences.json")
        val preferences = DesktopPreferences(file)
        assertFalse(preferences.tutorialCompleted)
        preferences.setAccent("#83E5CB")
        preferences.completeTutorial()

        val reopened = DesktopPreferences(file)
        assertTrue(reopened.tutorialCompleted)
        assertEquals("#83E5CB", reopened.customAccent)
    }

    @Test fun completionMarkerDoesNotRewritePreferencesAndSurvivesRestart() {
        val file = temporary.root.toPath().resolve("preferences.json")
        Files.writeString(file, "{broken")
        val preferences = DesktopPreferences(file)

        preferences.completeTutorial()
        assertEquals("{broken", Files.readString(file))
        assertTrue(preferences.tutorialCompleted)
        assertTrue(DesktopPreferences(file).tutorialCompleted)
    }

    @Test fun dedicatedAppearanceReadsLegacyChoicesWithoutWritingLegacyPreferences() {
        val directory = temporary.root.toPath()
        val legacy = directory.resolve("preferences.json")
        val appearance = directory.resolve("appearance.json")
        val original = """{"theme":"LIGHT","accent":"#62B5F5","closeToTray":false,"lastCheck":123}"""
        Files.writeString(legacy, original)

        val settings = DesktopPreferences(appearance, legacy)
        assertEquals(DesktopThemeMode.LIGHT, settings.themeMode)
        assertEquals("#62B5F5", settings.customAccent)
        assertFalse(settings.closeToTray)
        settings.setAccent("#83E5CB")

        assertEquals(original, Files.readString(legacy))
        assertEquals("#83E5CB", DesktopPreferences(appearance, legacy).customAccent)
    }

    @Test fun malformedAppearanceAndLegacyFilesArePreservedAndReported() {
        val directory = temporary.root.toPath()
        val legacy = directory.resolve("preferences.json")
        val appearance = directory.resolve("appearance.json")
        Files.writeString(legacy, "{broken legacy")
        val fromLegacy = DesktopPreferences(appearance, legacy)
        assertNotNull(fromLegacy.error)
        fromLegacy.setTheme(DesktopThemeMode.LIGHT)
        assertEquals("{broken legacy", Files.readString(legacy))

        Files.writeString(appearance, "{broken appearance")
        val malformed = DesktopPreferences(appearance, legacy)
        assertNotNull(malformed.error)
        malformed.setTheme(DesktopThemeMode.LIGHT)
        assertEquals("{broken appearance", Files.readString(appearance))
        assertEquals(DesktopThemeMode.DARK, malformed.themeMode)
    }

    @Test fun stageStartupChoicePersistsAndOnlySimulatesWhenExplicitlyRequested() {
        val file = temporary.root.toPath().resolve("appearance.json")
        val settings = DesktopPreferences(file)
        assertFalse(settings.stageStartupEnabled)
        assertEquals(StageStartupBehavior.OPEN_WINDOW, settings.stageStartupBehavior)
        settings.updateStageStartupEnabled(true)
        settings.updateStageStartupBehavior(StageStartupBehavior.MINIMIZED_TO_TRAY)

        val reopened = DesktopPreferences(file)
        assertTrue(reopened.stageStartupEnabled)
        assertEquals(StageStartupBehavior.MINIMIZED_TO_TRAY, reopened.stageStartupBehavior)
        assertNull(simulatedStageStartupBehavior(enabled = false, behavior = StageStartupBehavior.OPEN_WINDOW,
            simulateStartup = true, trayAvailable = true))
        assertNull(simulatedStageStartupBehavior(enabled = true, behavior = StageStartupBehavior.MINIMIZED_TO_TRAY,
            simulateStartup = false, trayAvailable = true))
        assertEquals(StageStartupBehavior.MINIMIZED_TO_TRAY, simulatedStageStartupBehavior(
            enabled = true, behavior = StageStartupBehavior.MINIMIZED_TO_TRAY, simulateStartup = true, trayAvailable = true))
        assertEquals(StageStartupBehavior.OPEN_WINDOW, simulatedStageStartupBehavior(
            enabled = true, behavior = StageStartupBehavior.MINIMIZED_TO_TRAY, simulateStartup = true, trayAvailable = false))
    }
}
