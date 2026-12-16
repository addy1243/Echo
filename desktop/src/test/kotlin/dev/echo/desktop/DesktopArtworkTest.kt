package dev.echo.desktop

import dev.echo.core.Track
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream

class DesktopArtworkTest {
    @Test fun musicCoversScaleByPreviewLatencyWithoutChangingImageIdentity() {
        val base = "https://lh3.googleusercontent.com/cover"
        val uri = "$base=w226-h226-l90-rj?x=1"
        assertEquals("$base=w3840-h3840-l90-rj?x=1", upgradedArtworkUrl(uri, 120))
        assertEquals("$base=w1024-h1024-l90-rj?x=1", upgradedArtworkUrl(uri, 800))
        assertNull(upgradedArtworkUrl(uri, 1600))
        assertNull(upgradedArtworkUrl("$base?x==w200-h200", 120))
        assertNull(upgradedArtworkUrl("https://untrusted.example/a=w200-h200", 120))
    }

    @Test fun videoArtworkStaysOnTheCurrentRecording() {
        val track = Track("youtube:abcdefghijk", "Song", "Artist", provider = "youtube")
        val preview = "https://i.ytimg.com/vi/abcdefghijk/hqdefault.jpg"
        val max = "https://i.ytimg.com/vi/abcdefghijk/maxresdefault.jpg"
        assertEquals(preview, youtubeArtworkPreview(track))
        assertEquals(preview, youtubeArtworkPreview(track.copy(artworkUri = preview.replace("abcdefghijk", "12345678901"))))
        assertEquals(max, upgradedArtworkUrl(preview, 300))
        assertNull(upgradedArtworkUrl(max, 300))
        assertNull(youtubeArtworkPreview(track.copy(id = "youtube:invalid")))
    }

    @Test fun onlyTrustedHttpsArtworkHostsAreAllowed() {
        assertTrue(trustedDesktopArtworkUrl("https://i.ytimg.com/vi/abcdefghijk/hqdefault.jpg"))
        assertTrue(trustedDesktopArtworkUrl("https://lh3.googleusercontent.com/image"))
        assertTrue(trustedDesktopArtworkUrl("https://yt3.ggpht.com/image"))
        listOf(null, "file:///photo.jpg", "http://i.ytimg.com/a", "https://ytimg.com.evil.test/a",
            "https://evilytimg.com/a", "https://user:secret@i.ytimg.com/a", "https://i.ytimg.com:8443/a").forEach {
            assertFalse(it, trustedDesktopArtworkUrl(it))
        }
    }

    @Test fun advertisedSizeCannotBypassStreamBound() {
        assertEquals(MAX_ARTWORK_BYTES, readDesktopArtworkBytes(ByteArrayInputStream(ByteArray(MAX_ARTWORK_BYTES))).size)
        try {
            readDesktopArtworkBytes(ByteArrayInputStream(ByteArray(MAX_ARTWORK_BYTES + 1)))
            fail("Expected oversized artwork rejection")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun imageDimensionsAreBoundedBeforeDecode() {
        assertTrue(validDesktopArtworkDimensions(1200, 1200))
        assertFalse(validDesktopArtworkDimensions(0, 1200))
        assertFalse(validDesktopArtworkDimensions(100_000, 100_000))
        assertFalse(validDesktopArtworkDimensions(Int.MAX_VALUE, Int.MAX_VALUE))
    }
}
