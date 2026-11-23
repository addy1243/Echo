package dev.echo.desktop

import dev.echo.core.PlayableSource
import dev.echo.core.Track
import dev.echo.core.connected.RepeatModeV2
import java.nio.file.Files
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class DesktopPlaybackTest {
    @Test fun transientPlaybackRetryUsesOneThreeSixThenCapsAtOneMinute() {
        assertEquals(1_000L, desktopPlaybackRetryDelayMs(1))
        assertEquals(3_000L, desktopPlaybackRetryDelayMs(2))
        assertEquals(6_000L, desktopPlaybackRetryDelayMs(3))
        assertEquals(12_000L, desktopPlaybackRetryDelayMs(4))
        assertEquals(24_000L, desktopPlaybackRetryDelayMs(5))
        assertEquals(48_000L, desktopPlaybackRetryDelayMs(6))
        assertEquals(60_000L, desktopPlaybackRetryDelayMs(7))
        assertEquals(60_000L, desktopPlaybackRetryDelayMs(20))
    }

    @Test fun retryingPlaybackKeepsPauseIntentAndItsPositionForResume() {
        val state = DesktopPlaybackState(queue = listOf(song("aaaaaaaaaaa")), index = 0,
            playing = false, positionMs = 12_345, retrying = true)
        assertTrue(desktopPlaybackIsActive(state))
        assertEquals(12_345L, state.positionMs)
        assertFalse(desktopPlaybackIsActive(state.copy(retrying = false)))
    }

    @Test fun pausedNativeQueueReloadsOnlyWhenItsPlayerWasReleased() {
        val state = DesktopPlaybackState(queue = listOf(song("aaaaaaaaaaa")), index = 0, positionMs = 12_345)
        assertTrue(desktopPlaybackNeedsReload(state, playerAvailable = false))
        assertFalse(desktopPlaybackNeedsReload(state, playerAvailable = true))
        assertFalse(desktopPlaybackNeedsReload(state.copy(playing = true), playerAvailable = false))
        assertFalse(desktopPlaybackNeedsReload(state.copy(loading = true), playerAvailable = false))
        assertFalse(desktopPlaybackNeedsReload(state.copy(error = "Playback failed"), playerAvailable = false))
        assertFalse(desktopPlaybackNeedsReload(state.copy(positionMs = 90_000, durationMs = 90_000), playerAvailable = false))
        assertFalse(desktopPlaybackNeedsReload(DesktopPlaybackState(), playerAvailable = false))
    }

    @Test fun stageTransitionPausePreservesQueuePositionAndOccurrenceWhileInvalidatingLoading() {
        val track = song("aaaaaaaaaaa")
        val state = DesktopPlaybackState(queue = listOf(track, track), index = 1, positionMs = 12_345,
            occurrence = 7, queueRevision = 4, transportRevision = 9, playing = true, loading = true, retrying = true)
        val paused = pausedForStageTransition(state)
        assertEquals(state.queue, paused.queue)
        assertEquals(state.index, paused.index)
        assertEquals(state.positionMs, paused.positionMs)
        assertEquals(state.occurrence, paused.occurrence)
        assertEquals(state.queueRevision, paused.queueRevision)
        assertEquals(10L, paused.transportRevision)
        assertFalse(paused.playing)
        assertFalse(paused.loading)
        assertFalse(paused.retrying)
        assertTrue(desktopPlaybackHasPlayIntent(state, wantsPlaying = false))
        assertFalse(desktopPlaybackHasPlayIntent(state.copy(playing = false, retrying = false), wantsPlaying = false))
        assertTrue(desktopPlaybackHasPlayIntent(state.copy(playing = false, retrying = false), wantsPlaying = true))
    }

    @Test fun abandonedRetryClearsOnlyItsCapturedOccurrence() {
        val track = song("aaaaaaaaaaa")
        val state = DesktopPlaybackState(queue = listOf(track), index = 0, positionMs = 12_345,
            occurrence = 7, retrying = true)
        val finished = finishDesktopPlaybackRetry(state, track.id, 7)
        assertFalse(finished.retrying)
        assertEquals(12_345L, finished.positionMs)
        assertTrue(finishDesktopPlaybackRetry(state, track.id, 8).retrying)
    }

    @Test fun newerRetryAttemptSupersedesTheOlderScheduledAttempt() {
        assertFalse(desktopPlaybackRetryIsCurrent(4, 5))
        assertTrue(desktopPlaybackRetryIsCurrent(5, 5))
    }

    @Test fun defaultRetryPolicyPreservesRetriesAndOptInBoundsThem() {
        assertTrue(shouldRetryDesktopPlayback(bounded = false, nextAttempt = 1, responseCode = null))
        assertTrue(shouldRetryDesktopPlayback(bounded = false, nextAttempt = DESKTOP_PLAYBACK_MAX_RETRIES + 1, responseCode = null))
        assertTrue(shouldRetryDesktopPlayback(bounded = true, nextAttempt = DESKTOP_PLAYBACK_MAX_RETRIES, responseCode = null))
        assertFalse(shouldRetryDesktopPlayback(bounded = true, nextAttempt = DESKTOP_PLAYBACK_MAX_RETRIES + 1, responseCode = null))
        assertFalse(shouldRetryDesktopPlayback(bounded = false, nextAttempt = 1, responseCode = 429))
    }

    @Test fun playNextPreservesCurrentPositionDuplicatesAndWrappedUpcoming() {
        val a = song("aaaaaaaaaaa"); val b = song("bbbbbbbbbbb"); val c = song("ccccccccccc")
        val state = DesktopPlaybackState(listOf(a, b, a), index = 1, repeatMode = DesktopRepeatMode.ALL,
            positionMs = 1234, occurrence = 9, queueRevision = 2)
        val changed = appendedDesktopQueue(state, listOf(c, c), next = true)!!
        assertEquals(listOf(b, c, c, a, a), changed.queue)
        assertEquals(1234L, changed.positionMs)
        assertEquals(9L, changed.occurrence)
        assertEquals(3L, changed.queueRevision)
        assertEquals(listOf(b, a, a, c, c), appendedDesktopQueue(state, listOf(c, c), next = false)!!.queue)
    }

    @Test fun stagePreparationWindowKeepsActualDuplicateOrderAndRepeatAllWrap() {
        val a = song("aaaaaaaaaaa"); val b = song("bbbbbbbbbbb"); val c = song("ccccccccccc")
        val d = song("ddddddddddd"); val e = song("eeeeeeeeeee")
        val five = DesktopPlaybackState(queue = listOf(a, b, c, d, e), index = 2, repeatMode = DesktopRepeatMode.ALL)
        assertEquals(listOf(b, a, c, d, e), stagePreparationWindow(five))
        assertEquals(listOf(d, e, c, b, a), stagePreparationPriority(five))
        val duplicates = DesktopPlaybackState(queue = listOf(a, a, b), index = 1)
        assertEquals(listOf(a, a, b), stagePreparationWindow(duplicates))
        val wrapped = DesktopPlaybackState(queue = listOf(a, b, c), index = 2, repeatMode = DesktopRepeatMode.ALL)
        assertEquals(listOf(b, a, c, a, b), stagePreparationWindow(wrapped))
        val noWrap = wrapped.copy(repeatMode = DesktopRepeatMode.OFF)
        assertEquals(listOf(b, a, c), stagePreparationWindow(noWrap))
        val repeatOne = DesktopPlaybackState(queue = listOf(a, b, c), index = 1, repeatMode = DesktopRepeatMode.ONE)
        assertEquals(listOf(a, b, c), stagePreparationWindow(repeatOne))
    }

    @Test fun stagePreparationFenceRejectsQueueSkipSeekAndTransportChanges() {
        val a = song("aaaaaaaaaaa"); val b = song("bbbbbbbbbbb")
        val original = DesktopPlaybackState(queue = listOf(a, b, a), index = 0, occurrence = 7,
            queueRevision = 4, transportRevision = 9)
        val fence = stagePreparationFence(original, targetEnabled = true, wantsPlaying = true)
        assertTrue(stagePreparationFenceIsCurrent(fence, original.copy(positionMs = 500)))
        assertFalse(stagePreparationFenceIsCurrent(fence, original, targetEnabled = false, wantsPlaying = true))
        assertFalse(stagePreparationFenceIsCurrent(fence, original, targetEnabled = true, wantsPlaying = false))
        assertFalse(stagePreparationFenceIsCurrent(fence, original, targetEnabled = true, wantsPlaying = true, offlineOnly = true))
        assertFalse(stagePreparationFenceIsCurrent(fence, original.copy(queueRevision = 5)))
        assertFalse(stagePreparationFenceIsCurrent(fence, original.copy(index = 1, occurrence = 8)))
        assertFalse(stagePreparationFenceIsCurrent(fence, original.copy(transportRevision = 10)))
        assertFalse(stagePreparationFenceIsCurrent(fence, original.copy(queue = listOf(b, a, a))))
    }

    @Test fun stagePreparationFlowStartsAfterForegroundAndRestartsAcrossBuffering() = runBlocking {
        val initial = DesktopPlaybackState(queue = listOf(song("aaaaaaaaaaa")), index = 0, loading = true,
            occurrence = 1, queueRevision = 1)
        val playback = MutableStateFlow(initial)
        val starts = mutableListOf<StagePreparationFlowKey>()
        val firstStarted = CompletableDeferred<Unit>()
        val secondStarted = CompletableDeferred<Unit>()
        val firstCanceled = CompletableDeferred<Unit>()
        var canceled = 0
        val collector = launch(start = CoroutineStart.UNDISPATCHED) {
            playback.distinctUntilChangedBy { stagePreparationFlowKey(it, 0, true, true, false, false) }
                .collectLatest { state ->
                    if (shouldPrepareStageMedia(state, targetEnabled = true, wantsPlaying = true,
                            offlineOnly = false, connectedGroup = false)) {
                        starts += stagePreparationFlowKey(state, 0, true, true, false, false)
                        if (starts.size == 1) firstStarted.complete(Unit)
                        if (starts.size == 2) secondStarted.complete(Unit)
                        try { awaitCancellation() } finally { canceled++; firstCanceled.complete(Unit) }
                    }
                }
        }
        playback.value = initial.copy(loading = false, playing = true)
        withTimeout(1_000) { firstStarted.await() }
        assertEquals("loading alone must not start speculation", 1, starts.size)
        playback.value = initial.copy(playing = false, loading = false)
        withTimeout(1_000) { firstCanceled.await() }
        assertEquals("buffering must cancel active preparation", 1, canceled)
        playback.value = initial.copy(loading = false, playing = true)
        withTimeout(1_000) { secondStarted.await() }
        assertEquals("playback resuming after buffering must restart preparation", 2, starts.size)
        collector.cancelAndJoin()
    }
    @Test fun validatesNativeAudioTrustBoundary() {
        assertTrue(validDesktopYouTubeSource(PlayableSource("https://r1.googlevideo.com/videoplayback", mapOf("User-Agent" to "Echo"))))
        listOf("http://r1.googlevideo.com/audio", "https://googlevideo.com.evil.test/audio", "https://user@r1.googlevideo.com/audio", "https://www.youtube.com/watch?v=x", "https://r1.googlevideo.com:444/audio").forEach {
            assertFalse(validDesktopYouTubeSource(PlayableSource(it)))
        }
        assertFalse(validDesktopYouTubeSource(PlayableSource("https://r1.googlevideo.com/audio", mapOf("Authorization" to "secret"))))
        assertFalse(validDesktopYouTubeSource(PlayableSource("https://r1.googlevideo.com/audio", mapOf("User-Agent" to "Echo\r\nX: bad"))))
    }
    @Test fun localFilesMustBeReadableAndCannotBeAndroidUrisOrNetworkShares() {
        val file = Files.createTempFile("echo-local-test", ".wav").toFile()
        try {
            assertEquals(file, localAudioFile(Track("local:test", "Local", "Test", sourceUri = file.toURI().toString())))
            listOf("content://media/external/audio/1", "https://example.com/audio.wav", "file://server/share/audio.wav", file.toURI().toString() + ".missing").forEach { uri ->
                assertTrue(runCatching { localAudioFile(Track("local:test", "Local", "Test", sourceUri = uri)) }.isFailure)
            }
        } finally { file.delete() }
    }
    @Test fun queueStatePreservesDuplicateOccurrences() {
        val track = Track("youtube:12345678901", "Song", "Artist")
        val state = DesktopPlaybackState(queue = listOf(track, track), index = 1, occurrence = 2)
        assertEquals(track, state.current)
        assertEquals(2, state.queue.size)
        assertEquals(1, state.index)
    }
    private fun song(id: String) = Track("youtube:$id", id, "Artist", provider = "youtube", sourceUri = "https://www.youtube.com/watch?v=$id")
    @Test fun smartQueueRetainsPausedCurrentPositionAndDuplicateOccurrences() {
        val current = song("aaaaaaaaaaa")
        val state = DesktopPlaybackState(listOf(current, song("bbbbbbbbbbb"), current), index = 0,
            positionMs = 12_345, durationMs = 90_000, occurrence = 4, queueRevision = 8)
        val mixed = listOf(current, current, song("ccccccccccc"))
        val changed = retainedDesktopQueue(state, mixed, 4, current.id, 8)!!
        assertEquals(mixed, changed.queue)
        assertEquals(12_345L, changed.positionMs)
        assertFalse(changed.playing)
        assertEquals(4L, changed.occurrence)
        assertEquals(9L, changed.queueRevision)
    }
    @Test fun smartQueueRejectsChangedPlaybackQueueAndEndedAnchors() {
        val current = song("aaaaaaaaaaa")
        val state = DesktopPlaybackState(listOf(current), index = 0, occurrence = 4, queueRevision = 8)
        assertNull(retainedDesktopQueue(state, listOf(current), 3, current.id, 8))
        assertNull(retainedDesktopQueue(state, listOf(current), 4, current.id, 7))
        assertNull(retainedDesktopQueue(state.copy(ended = true), listOf(current), 4, current.id, 8))
        assertNull(retainedDesktopQueue(state.copy(loading = true), listOf(current), 4, current.id, 8))
        assertNull(retainedDesktopQueue(state, listOf(song("bbbbbbbbbbb")), 4, current.id, 8))
        assertNotNull(retainedDesktopQueue(state.copy(ended = true), listOf(current), 4, null, 8))
    }
    @Test fun repeatAllUpcomingWrapIncludesEveryOtherOccurrenceInOrder() {
        val a = song("aaaaaaaaaaa"); val b = song("bbbbbbbbbbb"); val c = song("ccccccccccc")
        val state = DesktopPlaybackState(listOf(a, b, a, c), index = 2, repeatMode = DesktopRepeatMode.ALL)
        assertEquals(listOf(c, a, b), upcomingDesktopTracks(state))
        assertEquals(listOf(c), upcomingDesktopTracks(state.copy(repeatMode = DesktopRepeatMode.OFF)))
    }
    @Test fun transferCaptureUsesCurrentFirstRepeatWrapAndDistinctDuplicateOccurrences() {
        val a = song("aaaaaaaaaaa"); val b = song("bbbbbbbbbbb")
        val state = DesktopPlaybackState(listOf(a, b, a), index = 1, repeatMode = DesktopRepeatMode.ALL)
        val transfer = transferQueueForDesktop(state)
        assertEquals(listOf(b.id, a.id, a.id), transfer.entries.map { it.recording.id })
        assertEquals(RepeatModeV2.ALL, transfer.repeatMode)
        assertEquals(3, transfer.entries.map { it.id }.toSet().size)
    }
    @Test fun transferCaptureRejectsTheSpecificUnportableQueuePosition() {
        val youtube = song("aaaaaaaaaaa")
        val local = Track("local:secret", "Private recording", "Artist", durationMs = 10_000,
            sourceUri = "file:///private/song.wav", provider = "local")
        val error = runCatching { transferQueueForDesktop(DesktopPlaybackState(listOf(youtube, local), index = 0)) }.exceptionOrNull()
        assertTrue(error?.message.orEmpty().contains("Queue position 2 (Private recording)"))
    }
    @Test fun queueEditsGuardCurrentAndStaleDuplicateRows() {
        val a = song("aaaaaaaaaaa"); val b = song("bbbbbbbbbbb"); val c = song("ccccccccccc")
        val state = DesktopPlaybackState(listOf(a, b, b, c), index = 0, occurrence = 4, queueRevision = 8)
        assertEquals(listOf(a, b, c), editDesktopUpcoming(state, 2, null, 4, 8)!!.queue)
        assertEquals(listOf(a, b, c, b), editDesktopUpcoming(state, 1, 3, 4, 8)!!.queue)
        assertNull(editDesktopUpcoming(state, 0, 1, 4, 8))
        assertNull(editDesktopUpcoming(state, 1, 0, 4, 8))
        assertNull(editDesktopUpcoming(state, 1, 2, 5, 8))
        assertNull(editDesktopUpcoming(state, 1, 2, 4, 9))
    }
    @Test fun repeatAllEditsWrappedPhysicalOccurrencesWithoutRestartingCurrent() {
        val firstA = song("aaaaaaaaaaa"); val b = song("bbbbbbbbbbb")
        val currentA = firstA.copy(); val c = song("ccccccccccc")
        val state = DesktopPlaybackState(listOf(firstA, b, currentA, c), index = 2, occurrence = 4,
            queueRevision = 8, repeatMode = DesktopRepeatMode.ALL, positionMs = 12_345, durationMs = 90_000)
        val removed = editDesktopUpcoming(state, 0, null, 4, 8)!!
        assertEquals(listOf(currentA, c, b), removed.queue)
        assertSame(currentA, removed.current)
        assertEquals(0, removed.index)
        val moved = editDesktopUpcoming(state, 0, 1, 4, 8)!!
        assertEquals(listOf(currentA, c, b, firstA), moved.queue)
        assertSame(currentA, moved.current)
        assertSame(firstA, moved.queue.last())
        assertEquals(4L, moved.occurrence)
        assertEquals(12_345L, moved.positionMs)
        assertFalse(moved.playing)
        assertEquals(9L, moved.queueRevision)
        assertNull(editDesktopUpcoming(state, 2, 0, 4, 8))
        assertNull(editDesktopUpcoming(state, 0, 2, 4, 8))
        assertNull(editDesktopUpcoming(state, 0, 1, 4, 7))
        assertNull(editDesktopUpcoming(state, 0, 1, 3, 8))
    }
}
