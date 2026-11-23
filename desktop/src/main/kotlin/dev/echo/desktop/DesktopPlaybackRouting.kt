package dev.echo.desktop

import dev.echo.core.Track

internal enum class DesktopFocusedPlaybackRoute { LOCAL, REMOTE, GROUP, STAGE, UNAVAILABLE }

internal fun isStageSilentDemoTrack(track: Track): Boolean = track.provider == "youtube" &&
    track.sourceUri == null && track.id in setOf(
        "youtube:stage000001", "youtube:stage000002", "youtube:stage000003",
    )

internal inline fun whenDesktopStageIdle(stageTransition: Boolean, action: () -> Unit) {
    if (!stageTransition) action()
}

internal fun desktopFocusedPlaybackRoute(
    remoteFocused: Boolean,
    remoteAvailable: Boolean,
    groupFocused: Boolean,
    stagingMode: Boolean,
    stageNativePlayback: Boolean = false,
    stageTransition: Boolean = false,
): DesktopFocusedPlaybackRoute = when {
    stageTransition -> DesktopFocusedPlaybackRoute.UNAVAILABLE
    groupFocused -> DesktopFocusedPlaybackRoute.GROUP
    remoteFocused -> if (remoteAvailable) DesktopFocusedPlaybackRoute.REMOTE else DesktopFocusedPlaybackRoute.UNAVAILABLE
    stagingMode && !stageNativePlayback -> DesktopFocusedPlaybackRoute.STAGE
    else -> DesktopFocusedPlaybackRoute.LOCAL
}
