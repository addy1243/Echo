package dev.echo.desktop

import dev.echo.core.PlayableSource
import dev.echo.core.Track
import dev.echo.data.offline.offlineFileName
import dev.echo.data.provider.YouTubeProvider
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request

/** Per-process transient media bytes for explicitly requested personal Stage playback. */
class DesktopStageMediaCache internal constructor(
    private val resolve: suspend (Track) -> PlayableSource?,
    private val client: OkHttpClient,
    tempBase: Path = Path.of(System.getProperty("java.io.tmpdir")),
    private val transferRateBytesPerSecond: Long = DEFAULT_RATE_BYTES_PER_SECOND,
    private val monotonicNanos: () -> Long = System::nanoTime,
    private val waitNanos: suspend (Long) -> Unit = { nanos -> delay((nanos + 999_999L) / 1_000_000L) },
) : Closeable {
    constructor(provider: YouTubeProvider) : this(
        provider::resolveSpeculative,
        OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
            .connectTimeout(20, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).callTimeout(10, TimeUnit.MINUTES).build(),
    )

    private val root = Files.createTempDirectory(Files.createDirectories(tempBase), "echo-stage-")
    private val transferGate = Mutex()
    private val lock = Any()
    private val pins = mutableMapOf<String, Int>()
    private val keysByFile = mutableMapOf<String, String>()
    private val calls = mutableMapOf<String, okhttp3.Call>()
    @Volatile private var closed = false

    init { require(transferRateBytesPerSecond > 0) }

    @OptIn(InternalCoroutinesApi::class)
    suspend fun prepare(track: Track): CachedStageFile = transferGate.withLock {
        check(!closed) { "Stage cache is closed" }
        require(track.provider == "youtube" && track.id.matches(Regex("youtube:[A-Za-z0-9_-]{11}"))) { "Unsupported Stage recording" }
        val target = file(track.id)
        synchronized(lock) { if (target.isFile) { keysByFile[target.name] = track.id; return@withLock pinLocked(track.id, target) } }
        val source = resolve(track) ?: error("No audio source")
        currentCoroutineContext().ensureActive()
        require(validDesktopYouTubeSource(source)) { "Unsupported audio source" }
        val request = Request.Builder().url(source.uri).apply { source.headers.forEach { (key, value) -> header(key, value) } }.build()
        val call = client.newCall(request)
        synchronized(lock) { check(!closed); calls[track.id] = call }
        val cancellation = currentCoroutineContext()[Job]?.invokeOnCompletion(onCancelling = true, invokeImmediately = true) { cause ->
            if (cause is CancellationException) call.cancel()
        }
        val partial = File(target.path + ".part")
        try {
            call.execute().use { response ->
                require(response.code == 200) { "Stage media request failed" }
                val body = response.body ?: error("Missing audio")
                val mime = body.contentType()?.let { "${it.type}/${it.subtype}" }
                require(mime in ALLOWED_AUDIO_MIME) { "Unsupported audio format" }
                val declared = body.contentLength()
                require(declared < 0 || declared in 1..MAX_BYTES) { "Stage buffer size limit exceeded" }
                val usedBefore = synchronized(lock) { bytesOnDisk() }
                require(usedBefore + declared.coerceAtLeast(0) <= MAX_BYTES || declared < 0) { "Stage buffer is full; remove unused Stage items first" }
                FileOutputStream(partial).use { output -> body.byteStream().use { input ->
                    val buffer = ByteArray(64 * 1024); var received = 0L
                    val startedAt = monotonicNanos()
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer); if (count < 0) break
                        received += count
                        require(usedBefore + received <= MAX_BYTES && received <= MAX_BYTES) { "Stage buffer is full; remove unused Stage items first" }
                        output.write(buffer, 0, count)
                        paceTransfer(received, startedAt)
                    }
                    output.fd.sync()
                    require(received > 0 && (declared < 0 || declared == received)) { "Incomplete Stage media response" }
                } }
            }
            currentCoroutineContext().ensureActive()
            synchronized(lock) {
                check(!closed)
                Files.move(partial.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
                keysByFile[target.name] = track.id
                pinLocked(track.id, target)
            }
        } finally {
            cancellation?.dispose()
            synchronized(lock) { calls.remove(track.id, call) }
            partial.delete()
            synchronized(lock) { removeRootIfEmpty() }
        }
    }

    /** Pins a prepared recording until the returned handle is closed. */
    fun pin(id: String): CachedStageFile = synchronized(lock) {
        check(!closed && file(id).isFile) { "Stage media is not prepared" }
        keysByFile[file(id).name] = id
        pinLocked(id, file(id))
    }

    private fun pinLocked(id: String, file: File): CachedStageFile {
        pins[id] = (pins[id] ?: 0) + 1
        return CachedStageFile(file) { synchronized(lock) {
            val remaining = (pins[id] ?: error("Stage pin was already released")) - 1
            if (remaining == 0) pins.remove(id) else pins[id] = remaining
            if (closed && remaining == 0) { file.delete(); keysByFile.remove(file.name) }
            removeRootIfEmpty()
        } }
    }

    /** Caller reconciles desired recordings under the same lock used by pins and transfers. */
    fun reconcile(desiredIds: Set<String>) = synchronized(lock) {
        check(!closed) { "Stage cache is closed" }
        require(desiredIds.all { it.matches(Regex("youtube:[A-Za-z0-9_-]{11}")) })
        root.toFile().listFiles()?.filter { it.isFile && !it.name.endsWith(".part") }?.forEach { candidate ->
            val id = keysByFile[candidate.name]
            if (id != null && id !in desiredIds && (pins[id] ?: 0) == 0) {
                candidate.delete(); keysByFile.remove(candidate.name)
            }
        }
    }

    fun cancel(id: String) = synchronized(lock) { calls[id]?.cancel() }

    private fun file(id: String) = root.resolve(offlineFileName(id).removeSuffix(".audio") + ".audio").toFile()
    private suspend fun paceTransfer(received: Long, startedAtNanos: Long) {
        val targetElapsedNanos = received * NANOS_PER_SECOND / transferRateBytesPerSecond
        val actualElapsedNanos = (monotonicNanos() - startedAtNanos).coerceAtLeast(0)
        val wait = targetElapsedNanos - actualElapsedNanos
        if (wait > 0) waitNanos(wait)
    }

    private fun bytesOnDisk(): Long = root.toFile().listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L
    private fun removeRootIfEmpty() {
        if (closed && root.toFile().listFiles().isNullOrEmpty()) runCatching { Files.deleteIfExists(root) }
    }

    override fun close() = synchronized(lock) {
        if (closed) return@synchronized
        closed = true
        calls.values.forEach { it.cancel() }
        root.toFile().listFiles()?.forEach { entry ->
            val id = keysByFile[entry.name.removeSuffix(".part")]
            if (!entry.name.endsWith(".part") && (id == null || (pins[id] ?: 0) == 0)) {
                entry.delete(); keysByFile.remove(entry.name)
            }
        }
        removeRootIfEmpty()
        client.connectionPool.evictAll()
    }

    private companion object {
        const val MAX_BYTES = 100L * 1024 * 1024
        const val DEFAULT_RATE_BYTES_PER_SECOND = 128L * 1024
        const val NANOS_PER_SECOND = 1_000_000_000L
        val ALLOWED_AUDIO_MIME = setOf("audio/webm", "audio/mp4", "audio/mpeg", "audio/ogg", "audio/aac", "audio/x-m4a")
    }
}

class CachedStageFile internal constructor(val file: File, private val release: Closeable) : Closeable {
    private val released = AtomicBoolean(false)
    override fun close() { if (released.compareAndSet(false, true)) release.close() }
}
