package dev.echo.desktop

import org.junit.Assert.assertEquals
import org.junit.Test

class DesktopVolumeScrollTest {
    @Test fun scrollAdjustsAndClampsVolume() {
        assertEquals(0.55f, volumeAfterScroll(0.5f, -1f), 0.0001f)
        assertEquals(0.45f, volumeAfterScroll(0.5f, 1f), 0.0001f)
        assertEquals(1f, volumeAfterScroll(1f, -1f), 0f)
        assertEquals(0f, volumeAfterScroll(0f, 1f), 0f)
        assertEquals(0.5f, volumeAfterScroll(0.5f, 0f), 0f)
    }
}
