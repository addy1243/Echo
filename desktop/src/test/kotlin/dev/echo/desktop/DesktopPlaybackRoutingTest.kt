package dev.echo.desktop

import dev.echo.core.Track
import org.junit.Assert.assertEquals
import org.junit.Test

class DesktopPlaybackRoutingTest {
    @Test fun onlyTheUriFreeStageFixturesUseTheSilentDemoPlayer() {
        val demo = Track("youtube:stage000001", "Stage Signal", "Echo Demo", provider = "youtube")
        assertEquals(true, isStageSilentDemoTrack(demo))
        assertEquals(false, isStageSilentDemoTrack(demo.copy(sourceUri = "https://www.youtube.com/watch?v=stage000001")))
        assertEquals(false, isStageSilentDemoTrack(Track("local:real", "Real local", "Artist",
            provider = "local", sourceUri = "file:///music/song.wav")))
    }

    @Test fun routesFocusedRemoteShortcutsToRemoteOnlyWhenAvailable() {
        assertEquals(DesktopFocusedPlaybackRoute.REMOTE, desktopFocusedPlaybackRoute(
            remoteFocused = true, remoteAvailable = true, groupFocused = false, stagingMode = false))
        assertEquals(DesktopFocusedPlaybackRoute.UNAVAILABLE, desktopFocusedPlaybackRoute(
            remoteFocused = true, remoteAvailable = false, groupFocused = false, stagingMode = false))
    }

    @Test fun groupAndStageTakeTheirIntendedRoutesBeforeLocalPlayback() {
        assertEquals(DesktopFocusedPlaybackRoute.GROUP, desktopFocusedPlaybackRoute(
            remoteFocused = false, remoteAvailable = false, groupFocused = true, stagingMode = false))
        assertEquals(DesktopFocusedPlaybackRoute.STAGE, desktopFocusedPlaybackRoute(
            remoteFocused = false, remoteAvailable = false, groupFocused = false, stagingMode = true))
        assertEquals(DesktopFocusedPlaybackRoute.LOCAL, desktopFocusedPlaybackRoute(
            remoteFocused = false, remoteAvailable = false, groupFocused = false, stagingMode = true,
            stageNativePlayback = true))
        assertEquals(DesktopFocusedPlaybackRoute.UNAVAILABLE, desktopFocusedPlaybackRoute(
            remoteFocused = false, remoteAvailable = false, groupFocused = false, stagingMode = true,
            stageTransition = true))
        assertEquals(DesktopFocusedPlaybackRoute.LOCAL, desktopFocusedPlaybackRoute(
            remoteFocused = false, remoteAvailable = false, groupFocused = false, stagingMode = false))
    }

    @Test fun stageLocalControlsAreIgnoredDuringTransitions() {
        var invoked = false
        whenDesktopStageIdle(stageTransition = true) { invoked = true }
        assertEquals(false, invoked)
        whenDesktopStageIdle(stageTransition = false) { invoked = true }
        assertEquals(true, invoked)
    }
}
