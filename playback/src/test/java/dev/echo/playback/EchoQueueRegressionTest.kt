package dev.echo.playback

import org.junit.Assert.*
import org.junit.Test

class EchoQueueRegressionTest {
    @Test fun control() {
        val surviving = restoreQueue(listOf("a", "x", "a"), 2, 9000L, setOf("a"))
        assertNotNull(surviving)
        assertEquals(listOf("a", "a"), surviving!!.ids)
        assertEquals(1, surviving.index)
        assertEquals(listOf(0, 2), surviving.originalIndices)
        assertEquals(9000L, surviving.positionMs)
    }

    @Test fun regression() {
        val truncated = restoreQueue(listOf("a", "b"), 2, 9000L, setOf("a", "b"))
        assertNotNull(truncated)
        assertEquals(listOf("a", "b"), truncated!!.ids)
        assertEquals(1, truncated.index)
        assertEquals(listOf(0, 1), truncated.originalIndices)
        assertEquals(0L, truncated.positionMs)
    }
}
