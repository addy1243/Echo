package dev.echo.app

import org.junit.Assert.*
import org.junit.Test

class IdleStandbyVisualTest {
    @Test fun landscapeKeepsAFullSquareAndSeparateTextColumn() {
        for ((w, h) in listOf(856 to 397, 2340 to 1080, 800 to 600, 601 to 600)) {
            val layout = IdleLayout(w, h)
            assertTrue(layout.panelSide <= h)
            assertTrue(layout.panelSide <= w / 2f)
            assertTrue(layout.panelSide >= minOf(h.toFloat(), w / 2f) * .9f)
            assertTrue(layout.panelLeft >= layout.infoX + layout.infoWidth / 2f + 2 * layout.unit)
            assertTrue(layout.infoX > layout.infoWidth / 2f + 2 * layout.unit)
            assertEquals(w.toFloat(), layout.panelLeft + layout.panelSide, .01f)
        }
    }

    @Test fun sleeveScalesDownBeforeClockOrCaptionCanClip() {
        for ((w, h) in listOf(360 to 740, 740 to 360, 320 to 320, 440 to 400, 600 to 800)) {
            val layout = IdleLayout(w, h)
            assertTrue(layout.sleeveLeft > 0 && layout.sleeveTop > 0)
            assertTrue(layout.sleeveLeft + layout.cover < w)
            assertTrue(layout.sleeveTop + layout.cover + 24 * layout.unit < h)
            assertTrue(layout.clockX > 40 * layout.unit && layout.clockTop > 0)
            if (w > h) assertTrue(layout.clockX + 40 * layout.unit < layout.sleeveLeft)
            else assertTrue(layout.clockTop + 39 * layout.unit < layout.sleeveTop)
        }
        assertEquals(71f, IdleLayout(100, 204).cover, .01f)
        assertEquals(60f, IdleLayout(204, 100).cover, .01f)
    }

    @Test fun privacyCutDropsBothFramesEvenDuringAFade() {
        for (clockOnly in listOf(true, false)) {
            val layers = IdleLayers<String>()
            layers.show(false, "first")
            layers.show(false, "second")
            assertEquals("first", layers.outgoing)
            assertEquals("second", layers.current)
            layers.show(clockOnly, if (clockOnly) "secret" else null)
            assertNull(layers.current)
            assertNull(layers.outgoing)
            layers.show(false, "new")
            assertNull(layers.outgoing)
        }
    }

    @Test fun clockMovesEveryMinuteWithinSafeMargins() {
        val offsets = (0L..60L).map { idleDrift(it) }
        assertTrue(offsets.zipWithNext().all { (a, b) -> a != b })
        assertTrue(offsets.all { (x, y) -> x in -2..2 && y in -2..2 })
    }
}
