package dev.echo.desktop

import dev.echo.core.PlayableSource
import dev.echo.core.Track
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.Source
import okio.Timeout
import okio.buffer
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DesktopStageMediaCacheTest {
    @get:Rule val temporary = TemporaryFolder()
    private val song = Track("youtube:abcdefghijk", "Song", "Artist", provider = "youtube")

    private fun client(contentLength: Long = 4, calls: MutableList<String> = mutableListOf(), payload: ByteArray = byteArrayOf(1, 2, 3, 4)) = OkHttpClient.Builder()
        .addInterceptor { chain ->
            calls += chain.request().url.toString()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("fixture")
                .body(object : ResponseBody() {
                    override fun contentType() = "audio/webm".toMediaType()
                    override fun contentLength() = contentLength
                    override fun source() = Buffer().write(payload)
                }).build()
        }.build()

    @Test fun preparePinsFixtureBytesAndExplicitReconcileRespectsActiveUse() = runBlocking {
        val tempBase = temporary.newFolder().toPath()
        val requests = mutableListOf<String>()
        val cache = DesktopStageMediaCache({ PlayableSource("https://rr1.googlevideo.com/videoplayback?token=fixture-private") }, client(calls = requests), tempBase)
        val active = cache.prepare(song)
        try {
            assertArrayEquals(byteArrayOf(1, 2, 3, 4), active.file.readBytes())
            assertEquals(1, requests.size)
            cache.reconcile(emptySet())
            assertTrue(active.file.exists())
            val directory = active.file.parentFile.toPath()
            assertTrue(directory.startsWith(tempBase))
            assertFalse(Files.exists(directory.resolve("manifest.json")))
            cache.close()
            assertTrue("close must preserve pinned playback bytes", active.file.exists())
        } finally {
            active.close()
            active.close()
        }
        assertFalse(active.file.exists())
        assertFalse(active.file.name.contains("fixture-private"))
    }

    @Test fun oversizedAndUntrustedSourcesNeverCommitBytes() = runBlocking {
        val oversizeBase = temporary.newFolder().toPath()
        val oversized = DesktopStageMediaCache({ PlayableSource("https://rr1.googlevideo.com/videoplayback") }, client(100L * 1024 * 1024 + 1), oversizeBase)
        try {
            try { oversized.prepare(song); fail("oversized response should fail") } catch (_: IllegalArgumentException) { }
            assertTrue(oversizeBase.toFile().listFiles()!!.single().listFiles().isNullOrEmpty())
        } finally { oversized.close() }

        val calls = mutableListOf<String>()
        val untrusted = DesktopStageMediaCache({ PlayableSource("https://example.invalid/audio") }, client(calls = calls), temporary.newFolder().toPath())
        try {
            try { untrusted.prepare(song); fail("untrusted delivery must fail") } catch (_: IllegalArgumentException) { }
            assertTrue(calls.isEmpty())
        } finally { untrusted.close() }
    }

    @Test fun repeatedPrepareReusesBytesAndEachLeasePinsIndependently() = runBlocking {
        val tempBase = temporary.newFolder().toPath()
        val requests = mutableListOf<String>()
        val cache = DesktopStageMediaCache({ PlayableSource("https://rr1.googlevideo.com/videoplayback") }, client(calls = requests), tempBase)
        val first = cache.prepare(song)
        val second = cache.prepare(song)
        try {
            assertEquals(first.file, second.file)
            assertEquals(1, requests.size)
            first.close()
            cache.reconcile(emptySet())
            assertTrue(second.file.exists())
            second.close()
            cache.reconcile(emptySet())
            assertFalse(second.file.exists())
        } finally { first.close(); second.close(); cache.close() }
    }

    @Test fun speculativeTransferIsPacedByInjectedMonotonicClock() = runBlocking {
        val tempBase = temporary.newFolder().toPath()
        val bytes = ByteArray(128 * 1024) { it.toByte() }
        val clock = AtomicLong(0)
        val waits = mutableListOf<Long>()
        val cache = DesktopStageMediaCache(
            { PlayableSource("https://rr1.googlevideo.com/videoplayback") },
            client(contentLength = bytes.size.toLong(), payload = bytes),
            tempBase,
            transferRateBytesPerSecond = 128L * 1024,
            monotonicNanos = clock::get,
            waitNanos = { nanos -> waits += nanos; clock.addAndGet(nanos) },
        )
        val media = cache.prepare(song)
        try {
            assertEquals(bytes.size.toLong(), media.file.length())
            assertEquals(1_000_000_000L, waits.sum())
            assertEquals(1_000_000_000L, clock.get())
        } finally { media.close(); cache.close() }
    }

    @Test fun coroutineCancellationDuringReadCancelsCallAndCleansPartialFile() = runBlocking {
        val tempBase = temporary.newFolder().toPath()
        val readBlocked = CountDownLatch(1)
        val continueRead = CountDownLatch(1)
        val activeCall = AtomicReference<Call?>()
        val fixtureClient = OkHttpClient.Builder().addInterceptor { chain ->
            activeCall.set(chain.call())
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("fixture")
                .body(object : ResponseBody() {
                    override fun contentType() = "audio/webm".toMediaType()
                    override fun contentLength() = -1L
                    override fun source(): BufferedSource = object : ForwardingSource(Buffer().write(byteArrayOf(1, 2, 3, 4))) {
                        private var sent = false
                        override fun read(sink: Buffer, byteCount: Long): Long {
                            if (sent) {
                                readBlocked.countDown()
                                check(continueRead.await(5, TimeUnit.SECONDS))
                                return -1
                            }
                            return super.read(sink, byteCount).also { if (it > 0) sent = true }
                        }
                        override fun close() { continueRead.countDown(); super.close() }
                    }.buffer()
                }).build()
        }.build()
        val cache = DesktopStageMediaCache({ PlayableSource("https://rr1.googlevideo.com/videoplayback") }, fixtureClient, tempBase)
        try {
            val task = async(Dispatchers.IO) { cache.prepare(song) }
            assertTrue(withTimeout(5000) { kotlinx.coroutines.withContext(Dispatchers.IO) { readBlocked.await(5, TimeUnit.SECONDS) } })
            task.cancel()
            assertTrue(activeCall.get()!!.isCanceled())
            continueRead.countDown()
            task.join()
            assertTrue(tempBase.toFile().listFiles()!!.single().listFiles().isNullOrEmpty())
        } finally { continueRead.countDown(); cache.close() }
    }
}
