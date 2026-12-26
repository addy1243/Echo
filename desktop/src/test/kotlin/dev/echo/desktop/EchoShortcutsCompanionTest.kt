@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.ui.InternalComposeUiApi::class)
package dev.echo.desktop

import org.junit.Assert.*
import org.junit.Test
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.input.key.*
import java.awt.event.KeyEvent as Awt

class EchoShortcutsCompanionTest {
    @Test fun regression() {
        val guard = SpaceShortcutRepeatGuard()
        val mode = SpaceShortcutInputMode()
        val focus = FocusRequester()
        var focused = false
        var downs = 0
        var mutes = 0
        var value = ""
        val scene = ImageComposeScene(320, 100) {
            Box(Modifier.fillMaxSize().onKeyEvent {
                desktopShortcutBubble(it, guard, mode, focused, {}, {}, {}, { 0L }, { 0L }, {}, { .5f }, { if (it == 0f) mutes++ })
            }.onPreviewKeyEvent {
                desktopShortcutPreview(it, false, focused, mode, guard, {}, {})
            }) {
                BasicTextField(value = value, onValueChange = { value = it }, modifier = Modifier.focusRequester(focus).onFocusChanged { focused = it.isFocused }.onPreviewKeyEvent {
                    if (it.type == KeyEventType.KeyDown && it.key == Key.M && it.isCtrlPressed && it.isAltPressed) downs++
                    false
                })
            }
        }
        scene.render().close()
        focus.requestFocus()
        scene.render().close()
        assertTrue(focused)
        val plain = scene.sendKeyEvent(KeyEvent(Key.M, KeyEventType.KeyDown, isCtrlPressed = true))
        assertTrue(plain)
        assertEquals(1, mutes)
        val both = scene.sendKeyEvent(KeyEvent(Key.M, KeyEventType.KeyDown, isCtrlPressed = true, isAltPressed = true))
        assertEquals(1, downs)
        assertFalse(both)
        assertEquals(1, mutes)
        scene.close()
    }
}
