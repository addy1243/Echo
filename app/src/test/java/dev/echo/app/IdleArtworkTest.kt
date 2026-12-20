package dev.echo.app

import dev.echo.core.Track
import dev.echo.data.library.ListeningEvent
import dev.echo.data.library.ListeningEventType
import org.junit.Assert.assertEquals
import org.junit.Test

class IdleArtworkTest {
    private val a = Track("a", "A", "Artist", artworkUri = "https://example.org/a.jpg")
    private val b = a.copy(id = "b", artworkUri = "https://example.org/b.jpg")
    private fun listen(track: Track, ms: Long) =
        ListeningEvent(ms, track, ListeningEventType.COMPLETED, ms, ms, ms)

    @Test fun ranksDistinctLibraryTracksByTotalPositiveListeningTime() {
        val history = listOf(listen(b, 90), listen(a.copy(title = "Old"), 60), listen(a, 40),
            listen(a.copy(id = "removed"), 200), listen(a.copy(id = "zero"), 0))
        assertEquals(listOf(a, b), mostListenedTracks(listOf(b, a, a.copy(id = "zero")), history))
    }

    @Test fun favoritesLeadWithoutDuplicatingRankedFallbacks() {
        val tracks = listOf(a, b, a)
        val history = listOf(listen(b, 90), listen(a, 30))
        val favorites = setOf(a.id, "missing")
        val top = IdleCover(b, IdleSource.MOST_LISTENED)
        assertEquals(listOf(IdleCover(a, IdleSource.FAVORITES), top),
            idleCandidates(tracks, favorites, history, IdleSource.FAVORITES))
        assertEquals(listOf(top, IdleCover(a, IdleSource.MOST_LISTENED)),
            idleCandidates(tracks, favorites, history, IdleSource.MOST_LISTENED))
    }

    @Test fun onlyArtworkIsEligibleForDecode() {
        val audio = "content://media/external/audio/media/42"
        val track = a.copy(sourceUri = audio)
        val albumArt = "content://media/external/audio/albumart/7"
        assertEquals(null, idleArtworkUri(track.copy(artworkUri = null)))
        assertEquals(null, idleArtworkUri(track.copy(artworkUri = "  ")))
        assertEquals(null, idleArtworkUri(track.copy(artworkUri = audio)))
        assertEquals(albumArt, idleArtworkUri(track.copy(artworkUri = albumArt)))
        assertEquals(a.artworkUri, idleArtworkUri(track))
    }
}
