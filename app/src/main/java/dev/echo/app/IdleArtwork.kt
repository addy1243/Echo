package dev.echo.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import coil.Coil
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Precision
import coil.size.Scale
import dev.echo.core.Track
import dev.echo.data.library.LibraryRepository
import dev.echo.data.library.ListeningEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

internal data class IdleCover(val track: Track, val source: IdleSource)

internal fun idleCovers(library: LibraryRepository, source: IdleSource): Flow<List<IdleCover>> =
    combine(library.tracks, library.favorites, library.listeningHistory) { tracks, favorites, history ->
        idleCandidates(tracks, favorites, history, source).filter { idleArtworkUri(it.track) != null }
    }.distinctUntilChanged().flowOn(Dispatchers.Default)

internal fun idleCandidates(
    tracks: List<Track>,
    favorites: Set<String>,
    history: List<ListeningEvent>,
    source: IdleSource,
): List<IdleCover> = buildList {
    if (source == IdleSource.FAVORITES) {
        tracks.filter { it.id in favorites }.distinctBy { it.id }.forEach {
            add(IdleCover(it, IdleSource.FAVORITES))
        }
    }
    for (track in mostListenedTracks(tracks, history)) {
        if (source == IdleSource.MOST_LISTENED || track.id !in favorites) {
            add(IdleCover(track, IdleSource.MOST_LISTENED))
        }
    }
}

internal fun mostListenedTracks(tracks: List<Track>, history: List<ListeningEvent>): List<Track> {
    val byId = tracks.associateBy { it.id }
    return history.filter { it.listenedMs > 0 }
        .groupBy { it.track.id }
        .entries.sortedByDescending { (_, events) -> events.sumOf { it.listenedMs } }
        .mapNotNull { byId[it.key] }
}

internal fun idleArtworkUri(track: Track): String? =
    track.artworkUri?.trim()?.takeIf { it.isNotEmpty() && it != track.sourceUri?.trim() }

internal suspend fun loadIdleCover(context: Context, cover: IdleCover, offlineOnly: Boolean): Bitmap? = withContext(Dispatchers.IO) {
    val uri = idleArtworkUri(cover.track) ?: return@withContext null
    try {
        val request = ImageRequest.Builder(context)
            .data(uri)
            .networkCachePolicy(if (offlineOnly) coil.request.CachePolicy.DISABLED else coil.request.CachePolicy.ENABLED)
            .size(1024, 1024)
            .scale(Scale.FIT)
            .precision(Precision.EXACT)
            .allowHardware(false)
            .build()
        val result = Coil.imageLoader(context).execute(request) as? SuccessResult
        (result?.drawable as? BitmapDrawable)?.bitmap
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
}
