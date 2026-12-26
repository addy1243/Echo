package dev.echo.data.offline

import org.junit.Assert.*
import org.junit.Test

class EchoOfflineRegressionTest {
    @Test fun regression() {
        assertEquals(37, downloadPercent(37L, 100L))
        assertEquals(29, downloadPercent(29L, 100L))
        assertEquals(0, downloadPercent(0L, 100L))
        assertEquals(100, downloadPercent(100L, 100L))
        assertEquals(29, downloadPercent(299L, 1000L))
        assertEquals(100, downloadPercent(101L, 100L))
        assertNull(downloadPercent(1L, 0L))
        assertNull(downloadPercent(1L, -1L))
        assertNull(downloadPercent(1L, null))
    }
}
