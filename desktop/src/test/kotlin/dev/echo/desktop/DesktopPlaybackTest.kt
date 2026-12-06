package dev.echo.desktop

import dev.echo.core.PlayableSource
import dev.echo.core.Track
import dev.echo.core.connected.RepeatModeV2
import java.nio.file.Files
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.MutableStateFlow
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

    @Test fun staleRetryClearsItsJobAfterQueueRevisionChanges() = runBlocking {
        val playback = DesktopPlayback(recoveryFile = Files.createTempDirectory("echo-retry").resolve("recovery.json").toFile())
        fun field(name: String) = DesktopPlayback::class.java.getDeclaredField(name).apply { isAccessible = true }
        try {
            @Suppress("UNCHECKED_CAST")
            val state = field("mutableState").get(playback) as MutableStateFlow<DesktopPlaybackState>
            state.value = DesktopPlaybackState(listOf(song("aaaaaaaaaaa")), index = 0, occurrence = 1)
            field("generation").setLong(playback, 1L)
            field("wantsPlaying").setBoolean(playback, true)
            field("remoteActive").setBoolean(playback, true)
            val schedule = DesktopPlayback::class.java.getDeclaredMethod("schedulePlaybackRetry", java.lang.Long.TYPE, Integer::class.java)
                .apply { isAccessible = true }
            assertEquals(true, schedule.invoke(playback, 1L, null))
            val job = field("retryJob").get(playback) as Job
            state.value = state.value.copy(queueRevision = 1)
            withTimeout(3_000) { job.join() }
            assertNull(field("retryJob").get(playback))
        } finally { playback.close() }
    }
    @Test fun refreshRestrictionStopsRetriesWhileTransientFailureDoesNot() {
        listOf(false, true).forEach { retryable ->
            val source = DesktopAudioSource(PlayableSource("https://r1.googlevideo.com/audio")) {
                throw dev.echo.data.provider.YouTubeRequestException("failure", retryable)
            }
            try {
                val refresh = DesktopAudioSource::class.java.getDeclaredMethod("refreshOnce").apply { isAccessible = true }
                assertTrue(runCatching { refresh.invoke(source) }.isFailure)
                assertEquals(if (retryable) null else 403, source.terminalResponseCode)
            } finally { source.close() }
        }
    }
    @Test fun successfulSourceRefreshClearsExpiredResponseAndKeepsRepresentationIdentity() {
        val initial = PlayableSource("https://r1.googlevideo.com/videoplayback?itag=140&expire=1", mimeType = "audio/mp4")
        val refreshed = PlayableSource("https://r2.googlevideo.com/videoplayback?itag=140&expire=2", mimeType = "audio/mp4")
        val source = DesktopAudioSource(initial) { refreshed }
        try {
            val terminal = DesktopAudioSource::class.java.getDeclaredField("terminalResponseCode").apply { isAccessible = true }
            terminal.set(source, 403)
            DesktopAudioSource::class.java.getDeclaredMethod("refreshOnce").apply { isAccessible = true }.invoke(source)
            assertNull(terminal.get(source))
            val current = DesktopAudioSource::class.java.getDeclaredField("source").apply { isAccessible = true }.get(source) as PlayableSource
            assertEquals(refreshed, current)
            assertTrue(sameDesktopYouTubeRepresentation(initial, refreshed))
            assertFalse(sameDesktopYouTubeRepresentation(initial,
                refreshed.copy(uri = refreshed.uri.replace("itag=140", "itag=251"))))
            assertFalse(sameDesktopYouTubeRepresentation(initial, refreshed.copy(mimeType = "audio/webm")))
        } finally { source.close() }
    }
    @Test fun onlyAnExplicitlySelectedVlcTrackCountsAsAudible() {
        val track = uk.co.caprica.vlcj.player.base.TrackDescription(2, "Original audio")
        assertTrue(desktopHasSelectedAudioTrack(2, listOf(track)))
        assertFalse(desktopHasSelectedAudioTrack(-1, listOf(track)))
        assertFalse(desktopHasSelectedAudioTrack(1, listOf(track)))
    }
    @Test fun playbackFailuresSkipOccurrencesButStopAtLimitAndRespectRateLimits() {
        val a = song("aaaaaaaaaaa"); val b = song("bbbbbbbbbbb")
        val state = DesktopPlaybackState(listOf(a, a, b), index = 0, repeatMode = DesktopRepeatMode.ONE)
        assertEquals(1, desktopFailureNextIndex(state, 1, null, false))
        assertNull(desktopFailureNextIndex(state, 3, null, false))
        assertNull(desktopFailureNextIndex(state, 1, 429, false))
        assertNull(desktopFailureNextIndex(state, 1, 403, false))
        assertNull(desktopFailureNextIndex(state, 1, null, true))
        assertNull(desktopFailureNextIndex(state.copy(index = 2), 1, null, false))
        assertEquals(0, desktopFailureNextIndex(state.copy(index = 2, repeatMode = DesktopRepeatMode.ALL), 1, null, false))
    }
    @Test fun videoSwitchRejectsChangedOccurrenceOrTransportSnapshot() {
        val track = song("aaaaaaaaaaa")
        val captured = DesktopPlaybackState(listOf(track, track), index = 0, occurrence = 4, transportRevision = 7)
        assertTrue(desktopVideoSwitchSnapshotMatches(captured, track.id, 4, 7))
        assertFalse(desktopVideoSwitchSnapshotMatches(captured.copy(occurrence = 5), track.id, 4, 7))
        assertFalse(desktopVideoSwitchSnapshotMatches(captured.copy(index = 1, occurrence = 5), track.id, 4, 7))
        assertFalse(desktopVideoSwitchSnapshotMatches(captured.copy(transportRevision = 8), track.id, 4, 7))
        assertTrue(desktopVideoSwitchSnapshotMatches(captured.copy(transportRevision = 8), track.id, 4))
    }
    @Test fun videoFailureErrorSurvivesAutomaticAudioRestore() {
        assertEquals("Video stopped; restoring audio", desktopVideoSwitchError("Video stopped; restoring audio", true))
        assertNull(desktopVideoSwitchError("Old switch error", false))
    }
    @Test fun focusedVideoAttemptsOncePerReadyYouTubeOccurrence() {
        val track = song("aaaaaaaaaaa")
        val first = DesktopPlaybackState(listOf(track, track, track.copy(provider = "local")), index = 0, occurrence = 4)
        val second = first.copy(index = 1, occurrence = 5)
        assertTrue(first.canEnableFocusedVideo(expectedOccurrence = 4))
        assertFalse(first.copy(loading = true).canEnableFocusedVideo(expectedOccurrence = 4))
        assertFalse(first.copy(videoError = "No compatible video").canEnableFocusedVideo(4, attemptedOccurrence = 4))
        assertFalse(second.canEnableFocusedVideo(expectedOccurrence = 4))
        assertTrue(second.canEnableFocusedVideo(5, attemptedOccurrence = 4))
        assertFalse(second.copy(index = 2, occurrence = 6).canEnableFocusedVideo(6, attemptedOccurrence = 5))
    }
    @Test fun moveCaptureWaitsForVideoSwitchToFinish() = runBlocking {
        val playback = DesktopPlayback(recoveryFile = Files.createTempDirectory("echo-video-capture").resolve("recovery.json").toFile())
        try {
            val capturedFence = playback.fence()
            val field = DesktopPlayback::class.java.getDeclaredField("mutableState").apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST")
            val state = field.get(playback) as MutableStateFlow<DesktopPlaybackState>
            state.value = DesktopPlaybackState(listOf(song("aaaaaaaaaaa")), index = 0, durationMs = 90_000,
                occurrence = 2, videoLoading = true)
            assertTrue(runCatching { playback.fence() }.isFailure)
            val checkFence = DesktopPlayback::class.java.getDeclaredMethod("checkFence", capturedFence.javaClass)
                .apply { isAccessible = true }
            assertTrue(runCatching { checkFence.invoke(playback, capturedFence) }.isFailure)
            val error = runCatching { playback.capture() }.exceptionOrNull()
            assertEquals("Wait for the video switch to finish before moving this queue.", error?.message)
        } finally { playback.close() }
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
