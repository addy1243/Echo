package dev.echo.app

import org.junit.Assert.assertEquals
import org.junit.Test

class StageStandbySettingsTest {
    @Test fun photoLayoutIsIndependentAndRemovingPhotoPreservesOtherLayouts() {
        val saved = readStandbySettings(mapOf("portrait" to "WALLPAPER", "landscape" to "SLEEVE"))
        assertEquals("WALLPAPER", saved.portrait.name)
        assertEquals(saved.copy(portrait = IdleStyle.CLOCK), saved.withoutWallpaper())
    }

    @Test fun savedChoicesAreIndependentAndPreserveLegacySettings() {
        val saved = mapOf(
            "automatic_enabled" to true, "charging_only" to true, "idle_timeout_ms" to 60_000L,
            "cinema" to false, "portrait" to "MURAL", "landscape" to "CLOCK",
            "source" to "MOST_LISTENED", "rotation_seconds" to 30, "night_mode" to true,
        )
        assertEquals(
            StageStandbySettings(
                automaticEnabled = true, chargingOnly = true, idleTimeoutMs = 60_000L, cinema = false,
                portrait = IdleStyle.MURAL, landscape = IdleStyle.CLOCK, source = IdleSource.MOST_LISTENED,
                rotationSeconds = 30, nightMode = true,
            ),
            readStandbySettings(saved),
        )
    }

    @Test fun corruptValuesFallBackWithoutDiscardingValidChoices() {
        val saved = mapOf(
            "automatic_enabled" to "true", "idle_timeout_ms" to -1L, "portrait" to "UNKNOWN",
            "landscape" to "SLEEVE", "source" to 5, "rotation_seconds" to 3, "night_mode" to true,
        )
        val expected = StageStandbySettings(landscape = IdleStyle.SLEEVE, nightMode = true)
        assertEquals(expected, readStandbySettings(saved))
        assertEquals(expected, readStandbySettings(saved - "idle_timeout_ms"))
    }

    @Test fun idleDefaultsKeepAutomaticEntryOff() {
        val settings = StageStandbySettings()
        assertEquals(false, settings.automaticEnabled)
        assertEquals(IdleStyle.SLEEVE, settings.portrait)
        assertEquals(IdleStyle.MURAL, settings.landscape)
        assertEquals(IdleSource.FAVORITES, settings.source)
        assertEquals(2, settings.rotationSeconds)
        assertEquals(false, settings.nightMode)
        assertEquals(listOf(2, 5, 10, 30), StageStandbySettings.rotationOptions)
    }
}
