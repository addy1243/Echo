package dev.echo.app

internal enum class IdleStyle { SLEEVE, MURAL, CLOCK, WALLPAPER, CANVAS }
internal enum class IdleSource { FAVORITES, MOST_LISTENED }

/** Automatic Standby settings default to off. */
internal data class StageStandbySettings(
    val automaticEnabled: Boolean = false,
    val chargingOnly: Boolean = false,
    val idleTimeoutMs: Long = DEFAULT_IDLE_TIMEOUT_MS,
    val cinema: Boolean = true, // Keep the saved style value for compatibility.
    val portrait: IdleStyle = IdleStyle.SLEEVE,
    val landscape: IdleStyle = IdleStyle.MURAL,
    val source: IdleSource = IdleSource.FAVORITES,
    val rotationSeconds: Int = 2,
    val nightMode: Boolean = false,
) {
    init { require(idleTimeoutMs > 0) }

    fun withoutWallpaper() = copy(
        portrait = if (portrait == IdleStyle.WALLPAPER) IdleStyle.CLOCK else portrait,
        landscape = if (landscape == IdleStyle.WALLPAPER) IdleStyle.CLOCK else landscape,
    )

    companion object {
        val rotationOptions = listOf(2, 5, 10, 30)
        const val SHORT_IDLE_MS = 20_000L
        const val DEFAULT_IDLE_TIMEOUT_MS = 5 * 60 * 1000L
    }
}

/** Unknown charging state fails closed when charging-only mode is selected. */
internal fun shouldEnterStageStandby(
    settings: StageStandbySettings,
    idleForMs: Long,
    appForeground: Boolean,
    charging: Boolean?,
): Boolean = settings.automaticEnabled && appForeground && idleForMs >= settings.idleTimeoutMs &&
    (!settings.chargingOnly || charging == true)

internal fun shouldShowStageStandby(hasCurrentSong: Boolean, activelyPlaying: Boolean): Boolean =
    hasCurrentSong && activelyPlaying

/** Keep the idle clock monotonic and restart it when the app resumes or receives input. */
internal class StageStandbyIdleClock(startedAtMs: Long) {
    private var lastActivityMs = startedAtMs
    private var foreground = false

    fun recordInteraction(nowMs: Long) { lastActivityMs = nowMs }

    fun setForeground(value: Boolean, nowMs: Long) {
        if (foreground != value) lastActivityMs = nowMs
        foreground = value
    }

    fun idleFor(nowMs: Long): Long = (nowMs - lastActivityMs).coerceAtLeast(0)

    fun shouldEnter(settings: StageStandbySettings, nowMs: Long, charging: Boolean?): Boolean =
        shouldEnterStageStandby(settings, idleFor(nowMs), foreground, charging)
}
