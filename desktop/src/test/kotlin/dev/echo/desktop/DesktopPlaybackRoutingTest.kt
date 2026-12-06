package dev.echo.desktop

import org.junit.Assert.assertEquals
import org.junit.Test

class DesktopPlaybackRoutingTest {
    @Test fun focusedRemoteDoesNotFallBackToLocalWhenUnavailable() {
        assertEquals(DesktopFocusedPlaybackRoute.REMOTE, desktopFocusedPlaybackRoute(true, true, false, false))
        assertEquals(DesktopFocusedPlaybackRoute.UNAVAILABLE, desktopFocusedPlaybackRoute(true, false, false, false))
    }

    @Test fun groupStageAndLocalFocusAreResolvedExplicitly() {
        assertEquals(DesktopFocusedPlaybackRoute.GROUP, desktopFocusedPlaybackRoute(false, false, true, false))
        assertEquals(DesktopFocusedPlaybackRoute.STAGE, desktopFocusedPlaybackRoute(false, false, false, true))
        assertEquals(DesktopFocusedPlaybackRoute.LOCAL, desktopFocusedPlaybackRoute(false, false, false, false))
    }
}
