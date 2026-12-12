package dev.echo.app.account

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectedPlaybackLabelTest {
    @Test fun stageIsIdentifiableAndProductionLabelRemainsUnchanged() {
        val model = "A".repeat(100)
        assertEquals("Android · ${"A".repeat(32)}", connectedPlaybackDeviceLabel(model, false))
        assertEquals("Android Stage · ${"A".repeat(28)}", connectedPlaybackDeviceLabel(model, true))
        assertTrue(connectedPlaybackDeviceLabel(model, true).length <= 48)
    }
}
