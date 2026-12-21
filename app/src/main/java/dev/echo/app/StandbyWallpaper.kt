package dev.echo.app

import dev.echo.core.Area
import dev.echo.core.Diagnostics

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import coil.Coil
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Scale
import kotlinx.coroutines.*
import java.io.File

private val formats = arrayOf("image/jpeg", "image/png", "image/webp")
private val Context.wallpaperFile get() = File(noBackupFilesDir, "standby-photo.jpg")

internal suspend fun loadWallpaper(context: Context): Bitmap? = withContext(Dispatchers.IO) {
    val file = context.wallpaperFile
    if (file.isFile) BitmapFactory.decodeFile(file.path) else null
}

// Only a bounded, re-encoded still survives import. No permanent URI grant or EXIF data.
private suspend fun importWallpaper(context: Context, uri: Uri) = withContext(Dispatchers.IO) {
    require(uri.scheme == "content")
    val input = File.createTempFile("photo-", null, context.cacheDir)
    try {
        context.contentResolver.openInputStream(uri)!!.use { source ->
            input.outputStream().use { out ->
                val buffer = ByteArray(32768)
                var total = 0L
                while (true) {
                    ensureActive()
                    val count = source.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= 24L * 1024 * 1024)
                    out.write(buffer, 0, count)
                }
            }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(input.path, bounds)
        require(bounds.outMimeType in formats && bounds.outWidth in 1..16384 && bounds.outHeight in 1..16384)
        require(bounds.outWidth.toLong() * bounds.outHeight <= 64_000_000L)
        val request = ImageRequest.Builder(context).data(input).size(1920, 1920).scale(Scale.FIT)
            .allowHardware(false).memoryCachePolicy(CachePolicy.DISABLED).diskCachePolicy(CachePolicy.DISABLED)
            .networkCachePolicy(CachePolicy.DISABLED).build()
        val bitmap = (Coil.imageLoader(context).execute(request).drawable as? BitmapDrawable)?.bitmap
            ?: error("Not a still image")
        val output = File.createTempFile("wall-", null, context.noBackupFilesDir)
        try {
            output.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it)) }
            ensureActive()
            check(output.renameTo(context.wallpaperFile))
        } finally { output.delete() }
    } finally { input.delete() }
}

internal class WallpaperActions(val available: Boolean, val busy: Boolean, val message: String?,
    val choose: () -> Unit, val remove: () -> Unit)

@Composable
internal fun rememberWallpaperActions(onRemoved: () -> Unit): WallpaperActions {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val removed by rememberUpdatedState(onRemoved)
    var available by remember { mutableStateOf(context.wallpaperFile.isFile) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            try {
                importWallpaper(context, uri)
                available = true
                message = "Photo saved. Select Photo under Portrait or Landscape to use it."
            } catch (e: CancellationException) {
                throw e
            } catch (error: Exception) {
                Diagnostics.error(Area.IMPORT, error)
                message = "Could not import that photo. Choose a JPG, PNG or WebP up to 24 MB and 64 megapixels."
            } finally { busy = false }
        }
    }
    return WallpaperActions(available, busy, message, { picker.launch(formats) }, {
        if (context.wallpaperFile.delete() || !context.wallpaperFile.exists()) {
            available = false
            removed()
            message = "Photo removed from Echo. Your original is unchanged."
        } else {
            Diagnostics.error(Area.UI)
            message = "Could not remove the photo."
        }
    })
}
