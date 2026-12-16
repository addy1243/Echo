package dev.echo.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.loadImageBitmap
import dev.echo.core.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO
import kotlin.time.TimeSource

internal const val MAX_ARTWORK_BYTES = 4 * 1024 * 1024
private val artworkClient = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
    .connectTimeout(5, TimeUnit.SECONDS).callTimeout(10, TimeUnit.SECONDS).retryOnConnectionFailure(false).build()

private val coverSize = Regex("""=(?:w[0-9]+-h[0-9]+|s[0-9]+)(?=-|$)""")

private fun videoThumbnail(id: String) = "https://i.ytimg.com/vi/$id/hqdefault.jpg"

internal fun youtubeArtworkPreview(track: Track): String? {
    if (!stageCacheableTrack(track)) return track.artworkUri
    val id = track.id.removePrefix("youtube:")
    val url = track.artworkUri?.toHttpUrlOrNull()
    if (url == null || !trustedDesktopArtworkUrl(track.artworkUri)) return videoThumbnail(id)
    if (url.host == "ytimg.com" || url.host.endsWith(".ytimg.com")) {
        // The JDK image reader may not support WebP thumbnails.
        if (!url.encodedPath.startsWith("/vi/$id/") || !url.encodedPath.endsWith(".jpg")) return videoThumbnail(id)
    }
    return track.artworkUri
}

internal fun upgradedArtworkUrl(preview: String, elapsedMs: Long): String? {
    if (elapsedMs >= 1500 || !trustedDesktopArtworkUrl(preview)) return null
    val url = preview.toHttpUrlOrNull() ?: return null
    if (url.host == "ytimg.com" || url.host.endsWith(".ytimg.com")) {
        val path = url.pathSegments
        if (path.size != 3 || path.first() != "vi" ||
            !path[1].matches(Regex("[A-Za-z0-9_-]{11}"))) return null
        return "https://i.ytimg.com/vi/${path[1]}/maxresdefault.jpg".takeUnless { it == preview }
    }
    val size = if (elapsedMs < 500) 3840 else 1024
    val path = coverSize.replaceFirst(url.encodedPath, "=w$size-h$size")
    return url.newBuilder().encodedPath(path).build().toString().takeUnless { path == url.encodedPath }
}

@Composable
internal fun rememberDesktopArtwork(track: Track?, large: Boolean): ImageBitmap? {
    val preview = remember(track) { track?.let(::youtubeArtworkPreview) }
    return key(track?.id, preview, large) {
        produceState<ImageBitmap?>(null) {
            if (track == null || preview == null) return@produceState
            // Keep the first image visible while probing for a higher resolution.
            val start = TimeSource.Monotonic.markNow()
            val first = loadDesktopArtwork(preview)
            value = first
            if (!stageCacheableTrack(track)) return@produceState
            if (first == null) {
                val fallback = videoThumbnail(track.id.removePrefix("youtube:"))
                if (fallback != preview) value = loadDesktopArtwork(fallback)
                return@produceState
            }
            if (!large) return@produceState
            val upgrade = upgradedArtworkUrl(preview, start.elapsedNow().inWholeMilliseconds) ?: return@produceState
            val better = loadDesktopArtwork(upgrade) ?: return@produceState
            if (better.width > first.width && better.height >= first.height) value = better
        }.value
    }
}

suspend fun loadDesktopArtwork(uri: String?): ImageBitmap? = withContext(Dispatchers.IO) {
    if (!trustedDesktopArtworkUrl(uri)) return@withContext null
    try {
        artworkClient.newCall(Request.Builder().url(uri!!).build()).execute().use { response ->
            val body = response.body ?: return@withContext null
            if (!response.isSuccessful || body.contentLength() > MAX_ARTWORK_BYTES) return@withContext null
            val bytes = body.byteStream().use(::readDesktopArtworkBytes)
            ImageIO.createImageInputStream(ByteArrayInputStream(bytes)).use { input ->
                if (input == null) return@withContext null
                val readers = ImageIO.getImageReaders(input)
                if (!readers.hasNext()) return@withContext null
                val reader = readers.next()
                try {
                    reader.input = input
                    if (!validDesktopArtworkDimensions(reader.getWidth(0), reader.getHeight(0))) return@withContext null
                } finally { reader.dispose() }
            }
            loadImageBitmap(ByteArrayInputStream(bytes))
        }
    } catch (cancelled: CancellationException) { throw cancelled }
    catch (_: Exception) { null }
}

internal suspend fun desktopArtworkAccent(uri: String?): Color? {
    val bitmap = loadDesktopArtwork(uri) ?: return null
    return withContext(Dispatchers.IO) {
        val pixel = IntArray(1)
        var red = 0L; var green = 0L; var blue = 0L
        for (y in 0 until 8) for (x in 0 until 8) {
            bitmap.readPixels(pixel, x * (bitmap.width - 1) / 7, y * (bitmap.height - 1) / 7, 1, 1)
            red += pixel[0] shr 16 and 255; green += pixel[0] shr 8 and 255; blue += pixel[0] and 255
        }
        Color((red / 64).toInt(), (green / 64).toInt(), (blue / 64).toInt())
    }
}

internal fun desktopVideoFrameAccent(image: BufferedImage): Int {
    var red = 0L; var green = 0L; var blue = 0L
    for (y in 0 until 8) for (x in 0 until 8) {
        val pixel = image.getRGB(x * (image.width - 1) / 7, y * (image.height - 1) / 7)
        red += pixel shr 16 and 255; green += pixel shr 8 and 255; blue += pixel and 255
    }
    return (0xFF shl 24) or ((red / 64).toInt() shl 16) or ((green / 64).toInt() shl 8) or (blue / 64).toInt()
}

internal fun trustedDesktopArtworkUrl(uri: String?): Boolean {
    val url = uri?.toHttpUrlOrNull() ?: return false
    return url.scheme == "https" && url.port == 443 && url.username.isEmpty() && url.password.isEmpty() &&
        listOf("ytimg.com", "ggpht.com", "googleusercontent.com").any { url.host == it || url.host.endsWith(".$it") }
}

internal fun validDesktopArtworkDimensions(width: Int, height: Int): Boolean =
    width in 1..4096 && height in 1..4096 && width.toLong() * height <= 16_777_216L

internal fun readDesktopArtworkBytes(input: InputStream): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        require(output.size() + count <= MAX_ARTWORK_BYTES) { "Artwork exceeds size limit" }
        output.write(buffer, 0, count)
    }
    return output.toByteArray()
}
