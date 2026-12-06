package dev.echo.desktop

import dev.echo.core.Track
import dev.echo.data.spotify.SpotifyLinkPreview
import java.nio.file.Files
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DesktopSpotifyTest {
    @get:Rule val temporary = TemporaryFolder()
    private val imported = Track("spotify:abcdefghijklmnopqrstuv", "Song", "Artist", durationMs = 60_000, provider = "spotify")
    private val recording = Track("youtube:abcdefghijk", "Song", "Artist", durationMs = 60_000,
        provider = "youtube", sourceUri = "https://www.youtube.com/watch?v=abcdefghijk")
    private fun library() = DesktopLibrary(temporary.root.toPath().resolve("library.json"))

    @Test fun spotifySavedLibraryImportsAsOrderedSnapshot() {
        val json = """{"tracks":[{"artist":"Artist","album":"Album","track":"Song","uri":"spotify:track:abcdefghijklmnopqrstuv"},{"artist":"Artist","album":"Album","track":"Song","uri":"spotify:track:abcdefghijklmnopqrstuv"},{}],"albums":[]}"""
        val parsed = parseDesktopPlaylistImport(json, "YourLibrary.json")
        assertEquals("Spotify Liked Songs", parsed.playlists.single().name)
        assertEquals(listOf(imported.id, imported.id), parsed.playlists.single().tracks.map { it.id })
        assertEquals(1, parsed.skipped)
    }

    @Test fun spotifyArchiveIsEncryptedAndDistinctExportsAreRetained() {
        val folder = temporary.root.toPath().resolve("archives")
        val first = "private synthetic spotify export".toByteArray()
        val second = "another synthetic export".toByteArray()
        saveDesktopSpotifyArchive(first, folder)
        saveDesktopSpotifyArchive(first, folder)
        saveDesktopSpotifyArchive(second, folder)
        val files = Files.list(folder).use { it.toList() }
        assertEquals(2, files.size)
        val decrypted = files.map { com.sun.jna.platform.win32.Crypt32Util.cryptUnprotectData(Files.readAllBytes(it)).toList() }
        assertTrue(first.toList() in decrypted)
        assertTrue(second.toList() in decrypted)
        assertTrue(files.all { !Files.readAllBytes(it).contentEquals(first) })
    }

    @Test fun savedArchiveBrowserListsOnlyVerifiedNamedCopies() {
        val folder = temporary.root.toPath().resolve("archives")
        val bytes = "synthetic archive bytes".toByteArray()
        saveDesktopSpotifyArchive(bytes, folder)
        Files.writeString(folder.resolve("not-an-archive.dpapi"), "ignore")
        val archive = listDesktopSpotifyArchives(folder).single()
        assertArrayEquals(bytes, readDesktopSpotifyArchive(folder, archive.id))
        assertThrows(IllegalArgumentException::class.java) { readDesktopSpotifyArchive(folder, "../other") }
    }

    @Test fun corruptExistingSpotifyArchiveIsNotOverwritten() {
        val folder = temporary.root.toPath().resolve("archives")
        val zip = "synthetic export".toByteArray()
        saveDesktopSpotifyArchive(zip, folder)
        val file = Files.list(folder).use { it.findFirst().orElseThrow() }
        val damaged = byteArrayOf(1, 2, 3)
        Files.write(file, damaged)
        assertThrows(IllegalStateException::class.java) { saveDesktopSpotifyArchive(zip, folder) }
        assertArrayEquals(damaged, Files.readAllBytes(file))
    }

    @Test fun deletingSpotifyArchivesKeepsUnrelatedFiles() {
        val folder = temporary.root.toPath().resolve("archives")
        saveDesktopSpotifyArchive("synthetic export".toByteArray(), folder)
        val other = folder.resolve("other.txt")
        Files.writeString(other, "keep")
        deleteDesktopSpotifyArchives(folder)
        assertTrue(Files.exists(other))
        assertEquals(1, Files.list(folder).use { it.count() }.toInt())
    }

    @Test fun spotifyZipPreviewKeepsExactArchiveAndReadsSongs() = runBlocking {
        val file = temporary.newFile("spotify.zip")
        java.util.zip.ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(java.util.zip.ZipEntry("YourLibrary.json"))
            zip.write("""{"tracks":[{"artist":"Artist","album":"Album","track":"Song","uri":"spotify:track:abcdefghijklmnopqrstuv"}],"artists":[{"name":"Artist","uri":"spotify:artist:abcdefghijklmnopqrstuv"}],"albums":[{"artist":"Artist","album":"Album","uri":"spotify:album:abcdefghijklmnopqrstuv"}]}""".toByteArray())
            zip.closeEntry()
            zip.putNextEntry(java.util.zip.ZipEntry("StreamingHistory0.json"))
            zip.write("""[{"ts":"2026-01-01T12:00:00Z","master_metadata_track_name":"Song","master_metadata_album_artist_name":"Artist","ms_played":65000}]""".toByteArray())
            zip.closeEntry()
            zip.putNextEntry(java.util.zip.ZipEntry("PrivateAccount.json"))
            zip.write("""{"example":"private"}""".toByteArray())
            zip.closeEntry()
        }
        val preview = readDesktopPlaylistImport(file)
        assertEquals("Spotify Liked Songs", preview.playlists.single().name)
        assertEquals(imported.id, preview.playlists.single().tracks.single().id)
        assertEquals(1, preview.historyCount)
        assertEquals(1, preview.savedArtistCount)
        assertEquals(1, preview.savedAlbumCount)
        assertArrayEquals(file.readBytes(), preview.archive)
    }

    @Test fun liveYouTubeMixPreview() = runBlocking {
        org.junit.Assume.assumeTrue(System.getenv("ECHO_LIVE_MIX") == "1")
        val preview = dev.echo.data.provider.YouTubeProvider().playlist("https://www.youtube.com/watch?v=A_rDJ-ckxqA&list=RDA_rDJ-ckxqA&start_radio=1")
        assertTrue(preview.tracks.isNotEmpty())
        assertNull(preview.total)
        assertFalse(preview.complete)
    }

    @Test fun csvImportPreservesDuplicateOccurrencesAndCreatesNewSnapshots() {
        val csv = "Track URI,Track Name,Artist Name(s),Track Duration (ms)\n" +
            "spotify:track:abcdefghijklmnopqrstuv,Song,Artist,60000\n".repeat(2)
        val parsed = parseDesktopPlaylistImport(csv, "Favorites.csv")
        val store = library()
        val first = store.importParsedPlaylists(parsed).single()
        val second = store.importParsedPlaylists(parsed).single()
        assertNotEquals(first.id, second.id)
        assertEquals(listOf(imported.id, imported.id), first.trackIds)
        assertEquals(1, store.snapshot().tracks.size)
    }

    @Test fun recordingMatchesAreAtomicPreserveLikesAndRejectStaleSnapshots() {
        val store = library()
        val list = store.importParsedPlaylists(DesktopPlaylistImport(listOf(DesktopImportPlaylist("Imported", listOf(imported, imported))))).single()
        store.toggleFavorite(imported)
        store.applyRecordingMatches(list.id, list.trackIds, mapOf(imported.id to recording))
        assertEquals(listOf(recording.id, recording.id), store.snapshot().playlists.single().trackIds)
        assertEquals(setOf(imported.id, recording.id), store.snapshot().favorites)
        val disk = Files.readString(store.file)
        assertThrows(IllegalArgumentException::class.java) { store.applyRecordingMatches(list.id, list.trackIds, emptyMap()) }
        assertEquals(disk, Files.readString(store.file))
    }

    @Test fun manualRecordingReplacesOnlyTheSelectedOccurrence() {
        val store = library()
        val list = store.importParsedPlaylists(DesktopPlaylistImport(listOf(DesktopImportPlaylist("Imported", listOf(imported, imported))))).single()
        store.replacePlaylistRecording(list.id, 1, list.trackIds, recording)
        assertEquals(listOf(imported.id, recording.id), store.snapshot().playlists.single().trackIds)
    }

    @Test fun invalidImportDoesNotPartiallySave() {
        val store = library()
        store.saveTrack(recording)
        val disk = Files.readString(store.file)
        assertThrows(IllegalArgumentException::class.java) {
            store.importParsedPlaylists(DesktopPlaylistImport(listOf(DesktopImportPlaylist("Valid", listOf(imported)), DesktopImportPlaylist("", listOf(imported)))))
        }
        assertEquals(disk, Files.readString(store.file))
    }

    @Test fun publicPreviewRetainsSpotifyIdentityAndPartialCount() {
        val preview = SpotifyLinkPreview("Partial", listOf(imported), 80)
        val result = desktopSpotifyImport(preview, "https://open.spotify.com/playlist/abcdefghijklmnopqrstuv?si=ignored")
        assertEquals("abcdefghijklmnopqrstuv", result.playlists.single().spotifyId)
        assertFalse(preview.complete)
        assertThrows(IllegalArgumentException::class.java) { desktopSpotifyImport(preview, "https://evil.example/playlist/abcdefghijklmnopqrstuv") }
    }

    @Test fun automaticMatchingSearchesEachUniqueMissingSongAndKeepsAmbiguity() = runBlocking {
        var searches = 0
        val progress = mutableListOf<Pair<Int, Int>>()
        val matches = automaticDesktopMatches(listOf(imported, imported), emptyList(), {
            searches++; listOf(recording)
        }, { done, total -> progress.add(done to total) })
        assertEquals(1, searches)
        assertEquals(recording, matches[imported.id])
        assertEquals(1 to 1, progress.last())
        val ambiguous = automaticDesktopMatches(listOf(imported), emptyList(), {
            listOf(recording, recording.copy(id = "youtube:lmnopqrstuv", durationMs = 64_000))
        })
        assertTrue(ambiguous.isEmpty())
    }

    @Test fun matchingPrefersUniqueLocalRecordingAndPropagatesCancellation() = runBlocking {
        val local = DesktopLibrary.localTrack(temporary.newFile("song.wav")).copy(title = "Song", artist = "Artist", durationMs = 60_000)
        val matches = automaticDesktopMatches(listOf(imported), listOf(local), { error("Search should not run") })
        assertEquals(local, matches[imported.id])
        try {
            automaticDesktopMatches(listOf(imported), emptyList(), { throw CancellationException("cancel") })
            fail("Cancellation should escape without applying matches")
        } catch (_: CancellationException) { }
    }
}
