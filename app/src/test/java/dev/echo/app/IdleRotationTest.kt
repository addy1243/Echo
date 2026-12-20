package dev.echo.app

import org.junit.Assert.assertEquals
import org.junit.Test

class IdleRotationTest {
    @Test fun slowFailuresReachLaterFavoritesAndFallbackBeforeRetrying() {
        val rotation = IdleRotation(5, 3)
        var now = 0L
        for (index in 0..3) {
            assertEquals(index, rotation.next(now))
            now += 60_001L
            rotation.failed(index, now)
        }
        assertEquals(4, rotation.next(now))
        assertEquals(0, rotation.next(now))
        rotation.failed(0, now)
        assertEquals(4, rotation.next(now))
    }

    @Test fun failedFavoriteGetsAnotherChanceAfterCooldown() {
        val rotation = IdleRotation(2, 1)
        assertEquals(0, rotation.next(0L))
        rotation.failed(0, 10L)
        assertEquals(1, rotation.next(500L))
        assertEquals(0, rotation.next(60_010L))
    }

    @Test fun favoritesWrapWithoutLeakingIntoFallback() {
        val rotation = IdleRotation(4, 2)
        assertEquals(0, rotation.next())
        assertEquals(1, rotation.next())
        assertEquals(0, rotation.next())
        rotation.failed(0)
        assertEquals(1, rotation.next())
        rotation.failed(1)
        assertEquals(2, rotation.next())
        assertEquals(3, rotation.next())
        assertEquals(2, rotation.next())
    }

    @Test fun noFavoritesAndNoUsableArtwork() {
        assertEquals(null, IdleRotation(0, 0).next())
        val rotation = IdleRotation(1, 0)
        assertEquals(0, rotation.next())
        rotation.failed(0)
        assertEquals(null, rotation.next())
    }
}
