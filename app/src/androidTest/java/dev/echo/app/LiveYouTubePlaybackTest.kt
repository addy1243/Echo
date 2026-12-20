package dev.echo.app

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.app.ActivityManager
import android.database.sqlite.SQLiteDatabase
import android.os.PowerManager
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.media3.session.SessionError
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.echo.core.Track
import dev.echo.data.library.LibraryRepository
import dev.echo.data.provider.YouTubeProvider
import dev.echo.playback.EchoPlaybackService
import dev.echo.playback.PLAYBACK_NOTICE
import dev.echo.playback.PLAYBACK_RETRYING
import dev.echo.playback.toMediaItem
import java.util.concurrent.Callable
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Opt-in live test of the Blender Foundation's openly licensed Big Buck Bunny upload. */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class LiveYouTubePlaybackTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context get() = instrumentation.targetContext
    private val fixtureId = "youtube:aqz-KE-bpKQ"
    private var controller: MediaController? = null
    private var inserted = false
    @Volatile private var sourceError: String? = null
    private val sessionListener = object : MediaController.Listener {
        override fun onError(controller: MediaController, sessionError: SessionError) { sourceError = sessionError.message }
    }

    private fun <T> main(action: () -> T): T {
        val task = FutureTask(Callable(action))
        instrumentation.runOnMainSync(task)
        return task.get(10, TimeUnit.SECONDS)
    }

    @Test fun keyFreeMusicSearchReturnsStableSongIdentities() {
        assumeTrue("Opt in with -e runLiveYouTube true; requires live YouTube access",
            InstrumentationRegistry.getArguments().getString("runLiveYouTube") == "true")
        val songs = runBlocking { YouTubeProvider().search("Kevin MacLeod Sneaky Snitch") }
        assertTrue("Live YouTube Music search must return song metadata without a Data API key", songs.isNotEmpty())
        assertTrue(songs.all { song -> song.provider == "youtube" && song.durationMs > 0 &&
            song.sourceUri == "https://www.youtube.com/watch?v=${song.id.removePrefix("youtube:")}" })
    }

    private fun fixturePlayer(): Pair<MediaController, Track> {
        val repository = LibraryRepository(context)
        assumeTrue("Use an emulator without this recording already saved",
            runBlocking { repository.tracks.first().none { it.id == fixtureId } })
        val track = Track(fixtureId, "Big Buck Bunny", "Blender Foundation",
            sourceUri = "https://www.youtube.com/watch?v=aqz-KE-bpKQ", provider = "youtube",
            sourcePage = "https://www.youtube.com/watch?v=aqz-KE-bpKQ")
        runBlocking { repository.upsertTracks(listOf(track)) }
        inserted = true
        val player = main {
            MediaController.Builder(context, SessionToken(context,
                ComponentName(context, EchoPlaybackService::class.java))).setListener(sessionListener).buildAsync()
        }.get(20, TimeUnit.SECONDS)
        controller = player
        return player to track
    }

    private var foreground: ActivityScenario<MainActivity>? = null

    private fun disconnectedPlayer(): Pair<MediaController, Track> {
        assumeTrue("Requires a disposable emulator with networking disabled",
            InstrumentationRegistry.getArguments().getString("runDisconnectedPlayback") == "true")
        // Android 15 requires a foreground client to obtain audio focus.
        foreground = ActivityScenario.launch(MainActivity::class.java)
        return fixturePlayer()
    }

    private var sleeping: PowerManager? = null

    /** The disposable emulator host controls the display and routes in response to status markers. */
    @Test fun networkReturnResumesWithoutAnotherPlay() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue("Requires host-controlled connectivity on a disposable emulator",
            args.getString("runNetworkReturn") == "true")
        val midStream = args.getString("midStream") == "true"
        val drainBuffer = midStream && args.getString("drainBuffer") == "true"
        val screenOff = args.getString("screenOff") == "true"
        require(!screenOff || midStream) { "Screen-off verification needs an advancing live stream" }
        val connectivity = context.getSystemService(android.net.ConnectivityManager::class.java)
        val (player, track) = if (midStream) {
            foreground = ActivityScenario.launch(MainActivity::class.java)
            fixturePlayer()
        } else disconnectedPlayer()
        main {
            player.setMediaItems(listOf(track.toMediaItem(), track.toMediaItem()), 1, 10_000L)
            player.prepare()
            player.play()
        }
        if (midStream) {
            await("Initial stream must advance") { player.isPlaying && player.currentPosition >= 12_000 }
            if (screenOff) {
                val power = context.getSystemService(PowerManager::class.java)
                assertTrue("Start the fixture with the screen on", power.isInteractive)
                instrumentation.sendStatus(2, android.os.Bundle().apply { putString("stream", "Sleep display now\n") })
                await("Host must turn off the screen") { !power.isInteractive }
                sleeping = power
                val atSleep = main { player.currentPosition }
                await("Stream must advance with screen off before disconnect") {
                    player.isPlaying && player.currentPosition >= atSleep + 2_000
                }
            }
            instrumentation.sendStatus(2, android.os.Bundle().apply { putString("stream", "Disconnect network now\n") })
            await("Host must remove the active route") { connectivity.activeNetwork == null }
            // Exercise either a natural buffer drain or an immediate unbuffered read.
            if (!drainBuffer) main { player.seekTo(300_000L) }
        }
        // An existing connection can feed several minutes of audio after the default route disappears.
        await("Expected a retry while offline", timeoutSeconds = if (drainBuffer) 480 else 150) {
            assertNull("Route returned before retry", connectivity.activeNetwork)
            player.currentMediaItemIndex == 1 && player.sessionExtras.getBoolean(PLAYBACK_RETRYING)
        }
        if (args.getString("background") == "true") {
            foreground!!.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        }
        await("Expected continued retry while offline") {
            assertNull("Route returned before the restore request", connectivity.activeNetwork)
            player.sessionExtras.getString(PLAYBACK_NOTICE)?.contains("6s") == true
        }
        val stalled = main { player.currentPosition }
        assertTrue(stalled >= when {
            !midStream -> 10_000L
            drainBuffer -> 12_000L
            else -> 300_000L
        })
        instrumentation.sendStatus(2, android.os.Bundle().apply { putString("stream", "Restore network now at ${stalled}ms\n") })
        await("Network return must resume the selected duplicate without another Play") {
            connectivity.activeNetwork != null && player.isPlaying && player.currentMediaItemIndex == 1 &&
                player.currentPosition >= stalled + 1_000 &&
                player.sessionExtras.getString(PLAYBACK_NOTICE) == null
        }
        val resumed = main { player.currentPosition }
        await("Playback must continue after recovery") {
            player.isPlaying && player.currentMediaItemIndex == 1 && player.currentMediaItem?.mediaId == fixtureId &&
                player.currentPosition >= resumed + 3_000
        }
        instrumentation.sendStatus(2, android.os.Bundle().apply {
            putString("stream", "Recovered at ${main { player.currentPosition }}ms; screenOff=${sleeping?.isInteractive == false}\n")
        })
    }

    @Test fun disconnectedRetriesKeepDuplicateAndPositionUntilPause() {
        val (player, track) = disconnectedPlayer()
        main {
            player.setMediaItems(listOf(track.toMediaItem(), track.toMediaItem()), 1, 10_000L)
            player.prepare()
            player.play()
        }
        await("A third retry should be visible after the old two-attempt cutoff") {
            player.sessionExtras.getBoolean(PLAYBACK_RETRYING) &&
                player.sessionExtras.getString(PLAYBACK_NOTICE)?.contains("6s") == true
        }
        main {
            assertEquals(1, player.currentMediaItemIndex)
            assertEquals(10_000L, player.currentPosition)
            player.pause()
        }
        await("Pause should cancel recovery") { !player.sessionExtras.getBoolean(PLAYBACK_RETRYING) }
        Thread.sleep(6_500)
        main {
            assertFalse(player.playWhenReady)
            assertNull(player.sessionExtras.getString(PLAYBACK_NOTICE))
            assertEquals(1, player.currentMediaItemIndex)
        }
    }

    @Test fun appendingDuringBackoffKeepsRecoveryAndNextPreparesTheDuplicate() {
        val (player, track) = disconnectedPlayer()
        main {
            player.setMediaItem(track.toMediaItem())
            player.prepare()
            player.play()
        }
        await("Expected backoff before adding the duplicate") {
            player.sessionExtras.getString(PLAYBACK_NOTICE)?.contains("3s") == true
        }
        main { player.addMediaItem(track.toMediaItem()) }
        await("Append should leave the current occurrence retrying") {
            player.mediaItemCount == 2 && player.sessionExtras.getString(PLAYBACK_NOTICE)?.contains("6s") == true
        }
        main { player.seekToNextMediaItem() }
        await("The new occurrence should start its own retry sequence") {
            player.currentMediaItemIndex == 1 && player.sessionExtras.getString(PLAYBACK_NOTICE)?.contains("1s") == true
        }
        main { player.pause() }
    }

    @Suppress("DEPRECATION")
    @Test fun onlineAudioAdvancesSeeksAndLoadsTheNextQueueEntry() {
        assumeTrue("Opt in with -e runLiveYouTube true; requires live YouTube access",
            InstrumentationRegistry.getArguments().getString("runLiveYouTube") == "true")
        val (player, track) = fixturePlayer()
        main {
            player.setMediaItems(listOf(track.toMediaItem(), track.toMediaItem()))
            player.prepare()
            player.play()
        }
        await("Online audio must advance") { player.isPlaying && player.currentPosition >= 1_000 }
        main { player.pause() }
        await("Online playback must pause") { !player.isPlaying && !player.playWhenReady }
        main { player.play() }
        await("Online playback must resume") { player.isPlaying }
        main { player.seekTo(0, 10_000) }
        await("Online source must support seeking") { player.isPlaying && player.currentPosition >= 10_500 }
        main { player.seekToNextMediaItem() }
        await("Next entry must resolve and play") {
            player.currentMediaItemIndex == 1 && player.isPlaying && player.currentPosition >= 1_000
        }
        // A new queue prepares a new source, which must resolve its own fresh stream URL.
        main { player.setMediaItem(track.toMediaItem()); player.prepare(); player.play() }
        await("A newly prepared online source must play again") {
            player.currentMediaItemIndex == 0 && player.isPlaying && player.currentPosition >= 1_000
        }
        main { player.pause(); player.seekTo(0, 2_000) }
        await("Online saved position must be established") { !player.isPlaying && player.currentPosition >= 1_900 }
        main {
            player.release()
            context.stopService(Intent(context, EchoPlaybackService::class.java))
        }
        controller = null
        val manager = context.getSystemService(ActivityManager::class.java)
        await("Online service must stop before testing persisted queue restoration") {
            manager.getRunningServices(Int.MAX_VALUE).none { it.service.className == EchoPlaybackService::class.java.name }
        }
        val restored = main {
            MediaController.Builder(context, SessionToken(context,
                ComponentName(context, EchoPlaybackService::class.java))).setListener(sessionListener).buildAsync()
        }.get(20, TimeUnit.SECONDS)
        controller = restored
        main { assertNull(restored.currentMediaItem); restored.play() }
        await("A recreated service must freshly resolve and resume the saved YouTube track") {
            restored.isPlaying && restored.currentMediaItem?.mediaId == fixtureId && restored.currentPosition >= 1_900
        }
    }

    @After fun removeOnlyThisFixture() {
        controller?.let { player -> main {
            if (player.isConnected) { player.stop(); player.clearMediaItems() }
            player.release()
        } }
        foreground?.close()
        if (inserted) SQLiteDatabase.openDatabase(context.getDatabasePath("echo-library.db").path,
            null, SQLiteDatabase.OPEN_READWRITE).use { database ->
            database.setForeignKeyConstraintsEnabled(true)
            database.delete("tracks", "id = ?", arrayOf(fixtureId))
            database.delete("albums", "name = '' AND artist = ? AND NOT EXISTS (SELECT 1 FROM tracks WHERE album = '' AND artist = ?)",
                arrayOf("Blender Foundation", "Blender Foundation"))
            database.delete("artists", "name = ? AND NOT EXISTS (SELECT 1 FROM tracks WHERE artist = ?)",
                arrayOf("Blender Foundation", "Blender Foundation"))
        }
    }

    private fun await(message: String, timeoutSeconds: Long = 60, predicate: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds)
        while (System.nanoTime() < deadline) {
            sleeping?.let { assertFalse("Screen woke during recovery", it.isInteractive) }
            if (main {
                // A transient player error may still be undergoing the service's bounded URL refresh.
                sourceError?.let { fail("Online playback failed: $it") }
                predicate()
            }) return
            Thread.sleep(100)
        }
        fail(message + main { controller?.let { " (state=${it.playbackState}, play=${it.playWhenReady}, retry=${it.sessionExtras.getBoolean(PLAYBACK_RETRYING)}, index=${it.currentMediaItemIndex})" }.orEmpty() })
    }
}
