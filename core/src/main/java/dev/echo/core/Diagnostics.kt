package dev.echo.core

import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.Executors
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

enum class Area { PLAYBACK, DOWNLOAD, ACCOUNT, SYNC, CONNECTED, UPDATE, SEARCH, LIBRARY, IMPORT, CANVAS, UI, CRASH }
enum class Step { START, FOREGROUND, BACKGROUND, SCREEN_OFF, SCREEN_ON, WIFI, CELLULAR, OFFLINE, ONLINE, PLAY, PAUSE, SEEK, BUFFERING, RETRY, READY, ENDED, DOWNLOAD, LOGIN, SYNC, CONNECT, UPDATE, SEARCH, IMPORT, ERROR }

private val knownTypes = setOf("PlaybackException", "IOException", "SocketTimeoutException", "UnknownHostException",
    "ConnectException", "SocketException", "SSLException", "FileNotFoundException", "SecurityException",
    "IllegalStateException", "IllegalArgumentException", "NullPointerException", "IndexOutOfBoundsException",
    "ArithmeticException", "OutOfMemoryError", "StackOverflowError", "RuntimeException", "Exception", "Error",
    "TimeoutException", "ClassCastException", "UnsupportedOperationException", "InvalidResponseCodeException",
    "SourceResolutionException", "YouTubeRequestException", "SQLException", "JSONException")
private val sourceNames by lazy {
    runCatching {
        ErrorReports::class.java.getResourceAsStream("/echo-sources.txt")?.bufferedReader()?.useLines { it.toSet() }
    }.getOrNull().orEmpty()
}
private val appVersion = Regex("[0-9]{1,3}\\.[0-9]{1,3}\\.[0-9]{1,3}")

class DeviceContext(manufacturer: String, model: String, totalBytes: Long?, ignoresOptimizations: Boolean?) {
    private val device = DeviceCatalog.lookup(manufacturer, model)
    private val ram = when {
        totalBytes == null || totalBytes <= 0 -> "UNKNOWN"
        totalBytes < (4L shl 30) -> "UNDER_4_GIB"
        totalBytes < (8L shl 30) -> "4_TO_8_GIB"
        else -> "8_PLUS_GIB"
    }
    private val battery = when (ignoresOptimizations) {
        true -> "EXEMPT"
        false -> "NOT_EXEMPT"
        null -> "UNKNOWN"
    }
    internal val fields = "${device.first}|${device.second}|$ram|$battery"

    internal companion object {
        val unknown = DeviceContext("", "", null, null)
        fun valid(f: List<String>) = DeviceCatalog.lookup(f[10], f[11]) == (f[10] to f[11]) &&
            f[12] in setOf("UNKNOWN", "UNDER_4_GIB", "4_TO_8_GIB", "8_PLUS_GIB") &&
            f[13] in setOf("UNKNOWN", "EXEMPT", "NOT_EXEMPT")
    }
}

/** No message, free-form log, exception text, thread name or user-supplied identifier crosses this boundary. */
internal class ErrorReports(private val dir: File, private val platform: String, version: String, os: Int,
                            private val endpoint: String, private val device: () -> DeviceContext = { DeviceContext.unknown },
                            private val client: () -> Call.Factory) {
    private var upload: Call? = null
    private val android = platform == "android"
    private val schema = if (android) "2" else "1"
    private val prefix = "$schema|$platform|$version|$os"
    // Reuse the marker path so an older client cannot reuse the new consent or vice versa.
    private val consentScope = if (android) "v2|$endpoint" else endpoint
    private val marker = File(dir, "opt-in-v1")
    private val queue = File(dir, "pending")
    private val temp = File(dir, "writing")
    private val steps = ArrayDeque<Step>()
    private var generation = 0L
    private fun optedIn() = runCatching {
        marker.isFile && marker.length() in 1L..2048L && marker.readText() == consentScope
    }.getOrDefault(false)

    // Library overrides can open multiple Windows processes. Only one may read consent or
    // touch this shared queue. The reporter and its lock live until the process exits.
    private val owner = if (platform == "windows") {
        Files.createDirectories(dir.toPath())
        val channel = FileChannel.open(dir.toPath().resolve("owner.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE)
        try {
            checkNotNull(channel.tryLock()) { "Diagnostics already in use" }
        } catch (failure: Throwable) {
            channel.close()
            throw failure
        }
    } else null

    @Volatile var enabled = optedIn()
        private set

    @Volatile var cleanupPending = false
        private set

    init {
        require(platform in setOf("android", "windows") && appVersion.matches(version) && os in 0..999)
        if (!enabled) clearQueue()
    }

    private fun clearQueue() {
        cleanupPending = listOf(queue, temp).map { file ->
            runCatching { file.delete() || !file.exists() }.getOrDefault(false)
        }.any { !it }
        if (!enabled && android && !runCatching { !marker.exists() || marker.delete() }.getOrDefault(false)) {
            cleanupPending = true
        }
    }

    @Synchronized fun consent(value: Boolean): Boolean {
        if (enabled == value && !cleanupPending) return enabled
        generation++
        steps.clear()
        if (!value) {
            // Never claim that consent was revoked if the on-disk marker survived.
            if (marker.exists() && !marker.delete()) return enabled
            enabled = false
            upload?.cancel()
            clearQueue()
        } else {
            dir.mkdirs()
            clearQueue()
            if (!cleanupPending) {
                marker.writeText(consentScope)
                enabled = optedIn()
            }
        }
        return enabled
    }

    @Synchronized fun event(step: Step) {
        if (!enabled) return
        if (steps.size == 16) steps.removeFirst()
        steps.addLast(step)
    }

    @Synchronized fun snapshot(area: Area, cause: Throwable?, code: Int, http: Int?): Pair<Long, String>? {
        if (!enabled || owner?.isValid == false || cause is java.util.concurrent.CancellationException) return null
        event(Step.ERROR)
        val chain = generateSequence(cause) { it.cause }.take(3).toList()
        val types = chain.joinToString(",") { it.javaClass.simpleName.takeIf(knownTypes::contains) ?: "Unknown" }
        val frames = chain.asReversed().asSequence().flatMap { it.stackTrace.asSequence() }
            .filter { it.className.startsWith("dev.echo.") && it.fileName in sourceNames }
            .take(5).joinToString(",") { "${it.fileName!!.removeSuffix(".kt")}:${it.lineNumber.coerceIn(0, 99999)}" }
        val line = listOf(prefix, area, code.takeIf { it in -99999..99999 } ?: 0, http?.takeIf { it in 100..599 } ?: 0,
            types.ifEmpty { "Unknown" }, frames.ifEmpty { "-" }, steps.joinToString(",")).joinToString("|")
        val suffix = if (android) "|" + runCatching(device).getOrDefault(DeviceContext.unknown).fields else ""
        return generation to line + suffix
    }

    fun capture(area: Area, cause: Throwable? = null, code: Int = 0, http: Int? = null) {
        snapshot(area, cause, code, http)?.let(::store)
    }

    private fun valid(line: String): Boolean {
        if (line.length > 1024) return false
        val f = line.split('|')
        if (android) {
            if (f.size != 14 || !DeviceContext.valid(f)) return false
        } else if (f.size != 10) return false
        return f[0] == schema && f[1] == platform && appVersion.matches(f[2]) &&
            f[3].matches(Regex("[0-9]{1,3}")) && Area.entries.any { it.name == f[4] } &&
            f[5].matches(Regex("-?[0-9]{1,5}")) && f[6].matches(Regex("0|[1-5][0-9]{2}")) &&
            f[7].split(',').let { it.size <= 3 && it.all { name -> name == "Unknown" || name in knownTypes } } &&
            (f[8] == "-" || f[8].split(',').let { it.size <= 5 && it.all { frame ->
                frame.substringBefore(':') + ".kt" in sourceNames &&
                    frame.substringAfter(':', "").matches(Regex("[0-9]{1,5}")) } }) &&
            f[9].split(',').let { it.size <= 16 && it.all { name -> Step.entries.any { step -> step.name == name } } }
    }

    private fun pending() = if (queue.isFile && queue.length() <= 32 * 1025) queue.readLines().filter(::valid) else emptyList()
    private fun save(lines: List<String>) {
        temp.writeText(lines.joinToString("\n"))
        Files.move(temp.toPath(), queue.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    @Synchronized fun store(report: Pair<Long, String>) {
        if (enabled && generation == report.first) save(pending().takeLast(31) + report.second)
    }

    // Never hold the queue lock across network I/O: revocation and crash capture must not wait for HTTP.
    fun flush() {
        val (epoch, line, call) = synchronized(this) {
            if (!enabled || owner?.isValid == false || upload != null) return
            val body = pending().firstOrNull() ?: return
            val request = Request.Builder().url(endpoint).post(body.toRequestBody("text/plain".toMediaType())).build()
            val next = client().newCall(request)
            upload = next
            Triple(generation, body, next)
        }
        val status = try {
            call.execute().use { it.code }
        } finally {
            synchronized(this) { upload = null }
        }
        if (status !in 200..299 && status !in setOf(400, 413, 422)) return
        synchronized(this) {
            if (!enabled || epoch != generation) return
            val remaining = pending()
            if (remaining.firstOrNull() == line) save(remaining.drop(1))
        }
    }
}

object Diagnostics {
    private val disk = ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, ArrayBlockingQueue(32),
        { task -> Thread(task, "echo-report-disk").apply { isDaemon = true } }, ThreadPoolExecutor.DiscardOldestPolicy())
    @Volatile private var reports: ErrorReports? = null
    val available get() = reports != null
    val enabled get() = reports?.enabled == true
    val cleanupPending get() = reports?.cleanupPending == true

    @Synchronized fun install(directory: File, platform: String, version: String, os: Int, endpoint: String,
                              device: () -> DeviceContext = { DeviceContext.unknown }) {
        if (available) return
        val url = endpoint.toHttpUrlOrNull() ?: return
        if (!url.isHttps || url.port != 443 || url.username.isNotEmpty() || url.password.isNotEmpty() || url.query != null ||
            url.fragment != null || url.encodedPath != "/v1/errors") return
        val client by lazy {
            OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
                .callTimeout(10, TimeUnit.SECONDS).build()
        }
        val r = runCatching {
            ErrorReports(directory, platform, version, os, url.toString(), device) { client }
        }.getOrNull() ?: return
        reports = r
        r.event(Step.START)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, failure ->
            try {
                runCatching { r.capture(Area.CRASH, failure) }
            } finally {
                if (previous != null) previous.uncaughtException(thread, failure) else System.err.println("Uncaught application failure")
            }
        }
        Executors.newSingleThreadScheduledExecutor { Thread(it, "echo-report-send").apply { isDaemon = true } }
            .scheduleWithFixedDelay({ runCatching { r.flush() } }, 5, 30, TimeUnit.SECONDS)
    }

    fun setEnabled(value: Boolean): Boolean = runCatching { reports?.consent(value) == true }.getOrDefault(enabled)
    fun event(step: Step) { reports?.event(step) }
    fun error(area: Area, cause: Throwable? = null, code: Int = 0, http: Int? = null) {
        val r = reports ?: return
        runCatching {
            val report = r.snapshot(area, cause, code, http) ?: return
            disk.execute { runCatching { r.store(report) } }
        }
    }
}
