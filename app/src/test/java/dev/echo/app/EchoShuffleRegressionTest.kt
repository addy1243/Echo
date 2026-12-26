package dev.echo.app

import org.junit.Assert.*
import org.junit.Test
import dev.echo.core.Track

class EchoShuffleRegressionTest {
    @Test fun regression() {
        val entry = Track(id = "id", title = "title", artist = "artist", provider = "local", sourceUri = "")
        val items = listOf(entry)
        val noSource = listOf(entry.copy(sourceUri = null))
        assertEquals(-1, randomPlayableIndex(noSource))
        assertSame(entry, items[0])
        assertEquals(-1, randomPlayableIndex(items))
        assertSame(entry, items[0])
    }
}
