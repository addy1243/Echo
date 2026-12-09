package dev.echo.desktop

object StageInstaller {
    @JvmStatic fun main(args: Array<String>) = launchDesktop(stagingMode = false, liveStage = true)
}
