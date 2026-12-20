package dev.echo.playback

import dev.echo.core.PlayableSource
import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class PlaybackSourceCacheTest {
    @Test fun rejectedStreamIsNotReusedWhenPreparingSameOccurrence() {
        var calls = 0
        val cache = PlaybackSourceCache { PlayableSource("https://audio.example/${++calls}") }
        val rejected = cache.get(0)
        cache.invalidate()
        assertNotEquals(rejected, cache.get(1))
    }
    @Test fun resolvesOnlyOnUseAndRefreshesBeforeExpiry() {
        var calls = 0
        val cache = PlaybackSourceCache {
            calls++
            PlayableSource("https://audio.example/$calls", expiresAt = calls * 100_000L)
        }
        assertEquals(0, calls)
        assertEquals("https://audio.example/1", cache.get(0).uri)
        assertEquals("https://audio.example/1", cache.get(69_999).uri)
        assertEquals(1, calls)
        assertEquals("https://audio.example/2", cache.get(70_000).uri)
        assertEquals(2, calls)
    }

    @Test fun aNewPreparedSourceResolvesAgain() {
        var calls = 0
        val resolve = { calls++; PlayableSource("https://audio.example/$calls") }
        val first = PlaybackSourceCache(resolve)
        assertEquals(first.get(0), first.get(500_000))
        assertNotEquals(first.get(0), PlaybackSourceCache(resolve).get(0))
        assertEquals(2, calls)
    }

    @Test(expected = IOException::class) fun missingSourceFailsExplicitly() {
        PlaybackSourceCache { null }.get(0)
    }

    @Test fun disconnectedRetriesDoNotConsumeTheSingleForbiddenStreamRefresh() {
        val recovery = StreamRecovery()
        repeat(3) { recovery.scheduled(refresh = false) }
        assertTrue(recovery.canRefresh("youtube", 403))
        recovery.scheduled(refresh = true)
        recovery.scheduled(refresh = false)
        assertFalse(recovery.canRefresh("youtube", 403))
    }

    @Test fun refreshesForbiddenOnlineUrlOnlyOnceAndNeverRateLimits() {
        val recovery = StreamRecovery()
        assertFalse(recovery.canRefresh("youtube", 429))
        assertFalse(recovery.canRefresh("commons", 403))
        assertFalse(recovery.canRefresh(null, null))
        assertTrue(recovery.canRefresh("youtube", 403))
        recovery.scheduled(refresh = true)
        assertFalse(recovery.canRefresh("youtube", 403))
    }
}
