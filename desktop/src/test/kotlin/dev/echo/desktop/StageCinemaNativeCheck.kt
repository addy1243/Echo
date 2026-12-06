package dev.echo.desktop

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import dev.echo.data.provider.YouTubeProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import uk.co.caprica.vlcj.player.base.MediaPlayer
import java.awt.Canvas
import java.awt.KeyEventDispatcher
import java.awt.KeyboardFocusManager
import java.awt.event.KeyEvent
import java.nio.file.Files

/** Interactive Windows check. Open the Cinema window, observe the video, then press Escape. */
fun main(args: Array<String>) {
    val id = args.single()
    require(id.matches(Regex("[A-Za-z0-9_-]{11}")))
    val restoreVideo = System.getenv("ECHO_NATIVE_SCREENSAVER_EXISTING_VIDEO") == "true"
    val root = Files.createTempDirectory("echo-stage-cinema-native-")
    var result = Result.failure<Unit>(IllegalStateException("Native Cinema check did not finish"))
    val provider = YouTubeProvider()
    val playback = DesktopPlayback(provider, recoveryFile = root.resolve("recovery.json").toFile())
    try {
        application(exitProcessOnExit = false) {
            val state by playback.state.collectAsState()
            val saverCanvas = remember { Canvas() }
            val motion = remember { StageVideoMotionDetector() }
            var active by remember { mutableStateOf(false) }
            var readyForInput by remember { mutableStateOf(false) }
            var bound by remember { mutableStateOf(false) }
            var returned by remember { mutableStateOf(false) }
            DisposableEffect(Unit) {
                val keyboard = KeyboardFocusManager.getCurrentKeyboardFocusManager()
                val escape = KeyEventDispatcher { event ->
                    if (readyForInput && event.id == KeyEvent.KEY_PRESSED && event.keyCode == KeyEvent.VK_ESCAPE) {
                        active = false
                        true
                    } else false
                }
                keyboard.addKeyEventDispatcher(escape)
                onDispose { keyboard.removeKeyEventDispatcher(escape) }
            }
            Window(onCloseRequest = ::exitApplication, title = "Echo native Cinema check",
                state = rememberWindowState(width = 800.dp, height = 500.dp)) {
                SwingPanel(factory = { playback.videoCanvas }, modifier = Modifier.fillMaxSize())
            }
            MaterialTheme {
                StageCinemaWindow(
                    active = active,
                    track = state.current,
                    title = state.current?.title,
                    artist = state.current?.artist,
                    playing = state.playing,
                    positionMs = state.positionMs,
                    durationMs = state.durationMs,
                    videoMode = state.videoMode,
                    videoLoading = state.videoLoading,
                    videoOccurrence = state.current?.let { state.occurrence },
                    videoError = state.videoError,
                    saverCanvas = saverCanvas,
                    bindCanvas = active && state.playing && !state.videoLoading,
                    rebindToSaver = { occurrence ->
                        println("BIND native Cinema canvas")
                        playback.bindVideoCanvas(saverCanvas, enableIfNeeded = true, expectedOccurrence = occurrence).also {
                            bound = it
                            println("BIND complete: $it")
                        }
                    },
                    rebindToMain = { playback.returnVideoCanvas(saverCanvas, restoreVideo) },
                    hasSaverFrame = { playback.hasDecodedVideoFrame(saverCanvas) },
                    onSaverFrameTimeout = { occurrence -> playback.recoverMissingVideoFrame(saverCanvas, occurrence) },
                    onSaverCanvasReturned = { if (bound) returned = true },
                    onInteraction = {
                        if (readyForInput) active = false
                    },
                )
            }
            LaunchedEffect(active, bound) {
                while (active && bound) {
                    if (playback.hasDecodedVideoFrame(saverCanvas)) {
                        motion.sample(playback.state.value.occurrence.toString(), playback.sampleVideoFramePixels())
                    }
                    delay(500)
                }
            }
            LaunchedEffect(Unit) {
                result = runCatching {
                    println("START native Cinema check: YouTube $id, existing video=$restoreVideo")
                    val recording = withTimeout(45_000) {
                        provider.search("https://www.youtube.com/watch?v=$id").single()
                    }
                    check(recording.durationMs > 30_000)
                    playback.setVolume(.12f)
                    playback.play(listOf(recording, recording))
                    val audio = playback.awaitNativeCheckState { it.playing && it.positionMs > 1000 }
                    val native = nativeCheckPlayerField.get(playback) as MediaPlayer
                    val startPosition = recording.durationMs / 2
                    playback.seek(startPosition)
                    withTimeout(10_000) {
                        while (!native.status().isPlaying || native.status().time() < startPosition) delay(50)
                    }
                    println("PASS the original audio played and sought to $startPosition ms through VLC")
                    if (restoreVideo) {
                        println("BIND main video canvas")
                        playback.setVideoMode(true)
                        val video = playback.awaitNativeCheckState { it.playing && it.videoMode && !it.videoLoading }
                        checkNativeCinemaPlayback(playback, native, audio, video, minimumPosition = startPosition)
                    }
                    println("OPEN native Cinema window")
                    active = true
                    withTimeout(45_000) {
                        while (!bound || !motion.moving) {
                            check(active) { "The Cinema window was dismissed before moving video was verified" }
                            val current = playback.state.value
                            check(current.error == null && current.videoError == null) { current.error ?: current.videoError.orEmpty() }
                            delay(100)
                        }
                    }
                    val cinema = playback.awaitNativeCheckState {
                        it.playing && it.videoMode && !it.videoLoading && it.positionMs >= startPosition + 500
                    }
                    checkNativeCinemaPlayback(playback, native, audio, cinema, minimumPosition = startPosition)
                    val dimensions = native.media().info().videoTracks().map { "${it.width()}x${it.height()}" }
                    readyForInput = true
                    println("READY Cinema decoded moving video $dimensions with playing audio. Observe the window, then press Escape.")
                    withTimeout(120_000) { while (!returned) delay(100) }
                    val restored = playback.awaitNativeCheckState { it.playing && it.videoMode == restoreVideo && !it.videoLoading }
                    checkNativeCinemaPlayback(playback, native, audio, restored, minimumPosition = cinema.positionMs)
                    println("PASS Escape restored the original ${if (restoreVideo) "video" else "audio"} presentation")
                    if (restoreVideo) playback.setVideoMode(false)
                    val resumedAudio = playback.awaitNativeCheckState {
                        !it.videoMode && !it.videoLoading && it.playing && it.positionMs >= restored.positionMs + 500
                    }
                    checkNativeCinemaPlayback(playback, native, audio, resumedAudio, minimumPosition = restored.positionMs)
                    println("PASS the restored audio advanced with the same VLC player, recording and queue occurrence")
                }
                exitApplication()
            }
        }
        result.getOrThrow()
    } finally {
        playback.close()
        Files.deleteIfExists(root.resolve("recovery.json"))
        Files.deleteIfExists(root)
    }
}

private val nativeCheckPlayerField = DesktopPlayback::class.java.getDeclaredField("player").apply { isAccessible = true }

private suspend fun DesktopPlayback.awaitNativeCheckState(ready: (DesktopPlaybackState) -> Boolean): DesktopPlaybackState =
    withTimeout(60_000) {
        state.first { ready(it) || it.error != null || it.videoError != null }.also {
            check(it.error == null && it.videoError == null) { it.error ?: it.videoError.orEmpty() }
        }
    }

private suspend fun checkNativeCinemaPlayback(
    playback: DesktopPlayback,
    native: MediaPlayer,
    original: DesktopPlaybackState,
    current: DesktopPlaybackState,
    minimumPosition: Long,
) {
    check(nativeCheckPlayerField.get(playback) === native) { "Cinema replaced the VLC player" }
    check(current.queue == original.queue && current.occurrence == original.occurrence &&
        current.queueRevision == original.queueRevision && current.index == original.index) { "Cinema changed the queue" }
    check(current.playing)
    val start = native.status().time()
    val startBuffers = native.media().info().statistics().audioBuffersPlayed()
    val advanced = withTimeoutOrNull(15_000) {
        do {
            delay(50)
            val position = native.status().time()
            val audioAdvanced = native.status().isPlaying && native.media().info().statistics().audioBuffersPlayed() > startBuffers
            if (audioAdvanced) {
                check(position >= minimumPosition - 1_000) { "VLC played audio at $position ms after switching at $minimumPosition ms" }
            }
        } while (!audioAdvanced || position < maxOf(start, minimumPosition) + 500 || native.audio().isMute ||
            !desktopHasSelectedAudioTrack(native.audio().track(), native.audio().trackDescriptions()))
        true
    }
    check(advanced == true) {
        "VLC audio did not advance (video=${current.videoMode}, status=${native.status().state()}, " +
            "time=$start to ${native.status().time()}, muted=${native.audio().isMute}, track=${native.audio().track()}, " +
            "audioBuffers=$startBuffers to ${native.media().info().statistics().audioBuffersPlayed()})"
    }
}
