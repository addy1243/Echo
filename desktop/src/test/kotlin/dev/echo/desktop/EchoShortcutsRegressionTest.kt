package dev.echo.desktop

import org.junit.Assert.*
import org.junit.Test
import androidx.compose.ui.input.key.Key

class EchoShortcutsRegressionTest {
    @Test fun regression() {
        assertEquals(DesktopShortcutAction.MUTE, desktopShortcutAction(Key.M, ctrl = true, shift = false, alt = false))
        assertNull(desktopShortcutAction(Key.M, ctrl = true, shift = false, alt = true))
    }
}
