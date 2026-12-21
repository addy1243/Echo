package dev.echo.core

import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.nio.file.Files

class DiagnosticsTest {
    private val dir = Files.createTempDirectory("echo-diagnostic-test").toFile()
    private val sent = mutableListOf<String>()
    private var status = 202
    private val recordingClient = OkHttpClient.Builder().addInterceptor { chain ->
        val request = chain.request()
        val buffer = Buffer()
        request.body!!.writeTo(buffer)
        sent.add(buffer.readUtf8())
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(status).message("test")
            .body("".toResponseBody()).build()
    }.build()
    private fun reporter(endpoint: String = "https://first.invalid/v1/errors") =
        ErrorReports(dir, "android", "0.2.13", 35, endpoint) { recordingClient }

    @Test fun legacyConsentCannotAuthorizeDeviceReporting() {
        val marker = dir.resolve("opt-in-v1")
        val endpoint = "https://first.invalid/v1/errors"
        marker.writeText(endpoint)
        dir.resolve("pending").writeText("1|android|0.2.13|35|UI|0|0|IOException|-|ERROR")
        dir.resolve("writing").writeText("obsolete")
        val r = reporter()
        assertFalse(r.enabled)
        assertFalse(marker.exists())
        assertFalse(dir.resolve("pending").exists())
        assertFalse(dir.resolve("writing").exists())
        assertTrue(r.consent(true))
        assertNotEquals(endpoint, marker.readText())
        assertTrue(reporter().enabled)
    }

    @Test fun secondWindowsInstanceCannotKeepSendingAfterRevocation() {
        val endpoint = "https://first.invalid/v1/errors"
        fun open() = ErrorReports(dir, "windows", "0.2.13", 11, endpoint) { recordingClient }
        val owner = open()
        assertTrue(owner.consent(true))
        val second = runCatching { open() }.getOrNull()
        assertFalse(owner.consent(false))
        second?.capture(Area.UI)
        second?.flush()
        assertTrue(sent.isEmpty())
        assertFalse(dir.resolve("pending").exists())
        assertNull(second)
    }

    @Test fun windowsRetainsExistingConsentAndV1() {
        val endpoint = "https://first.invalid/v1/errors"
        dir.resolve("opt-in-v1").writeText(endpoint)
        val r = ErrorReports(dir, "windows", "0.2.13", 11, endpoint) { recordingClient }
        assertTrue(r.enabled)
        r.capture(Area.UI)
        r.flush()
        assertEquals("1|windows|0.2.13|11|UI|0|0|Unknown|-|ERROR", sent.single())
    }

    @Test fun ramRangesUseTotalSystemMemory() {
        fun bucket(bytes: Long?) = DeviceContext("", "", bytes, null).fields.split('|')[2]
        assertEquals("UNKNOWN", bucket(null))
        assertEquals("UNKNOWN", bucket(0))
        assertEquals("UNDER_4_GIB", bucket((4L shl 30) - 1))
        assertEquals("4_TO_8_GIB", bucket((8L shl 30) - 1))
        assertEquals("8_PLUS_GIB", bucket(8L shl 30))
    }

    @Test fun revocationCancelsAnUploadBeforeNetworkIo() {
        lateinit var r: ErrorReports
        var cancelled = false
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            assertFalse(r.consent(false))
            cancelled = chain.call().isCanceled()
            throw IOException("No network in unit test")
        }.build()
        val endpoint = "https://first.invalid/v1/errors"
        r = ErrorReports(dir, "android", "0.2.13", 35, endpoint) { client }
        r.consent(true)
        r.capture(Area.UI)
        assertThrows(IOException::class.java) { r.flush() }
        assertTrue(cancelled)
        assertFalse(dir.resolve("pending").exists())
    }

    @Test fun unrecognizedSourceNamesNeverLeaveTheClient() {
        val r = reporter()
        r.consent(true)
        val failure = IOException().apply {
            stackTrace = arrayOf(StackTraceElement("dev.echo.X", "f", "PrivateAccount123.kt", 1))
        }
        r.capture(Area.CRASH, failure)
        r.flush()
        assertTrue(sent.single().endsWith("|IOException|-|ERROR|OTHER|OTHER|UNKNOWN|UNKNOWN"))
        dir.resolve("pending").writeText(sent.single().replace("|-|", "|PrivateAccount123:1|"))
        r.flush()
        assertEquals(1, sent.size)
    }

    @Test fun changingRelayDoesNotTransferConsentOrPendingReports() {
        dir.resolve("opt-in-v1").createNewFile()
        val first = reporter()
        assertFalse(first.enabled)
        assertTrue(first.consent(true))
        first.capture(Area.CRASH)
        val second = reporter("https://second.invalid/v1/errors")
        assertFalse(second.enabled)
        second.flush()
        assertTrue(second.consent(true))
        second.flush()
        assertTrue(sent.isEmpty())
        assertFalse(reporter().enabled)
    }

    @Test fun hardwareSnapshotIsOptInBoundedAndRevalidated() {
        var reads = 0
        val r = ErrorReports(dir, "android", "0.2.13", 35, "https://first.invalid/v1/errors", {
            reads++
            DeviceContext("Google", "private-name", 8L shl 30, false)
        }) { recordingClient }
        r.capture(Area.UI)
        assertEquals(0, reads)
        r.consent(true)
        r.capture(Area.UI)
        r.flush()
        assertTrue(sent.single().endsWith("|GOOGLE|OTHER|8_PLUS_GIB|NOT_EXEMPT"))
        for (invalid in listOf("GOOGLE|PRIVATE|8_PLUS_GIB|NOT_EXEMPT", "OTHER|PIXEL_8|UNKNOWN|UNKNOWN",
            "GOOGLE|OTHER|12345|EXEMPT", "GOOGLE|OTHER|UNKNOWN|PRIVATE")) {
            dir.resolve("pending").writeText(sent.single().substringBefore("GOOGLE") + invalid)
            r.flush()
        }
        r.consent(false)
        r.capture(Area.CRASH)
        assertEquals(1, reads)
        assertEquals(1, sent.size)
    }

    @Test fun deviceReadFailureDoesNotSuppressCrash() {
        val r = ErrorReports(dir, "android", "0.2.13", 35, "https://first.invalid/v1/errors",
            { error("restricted") }) { recordingClient }
        r.consent(true)
        r.capture(Area.CRASH)
        r.flush()
        assertTrue(sent.single().endsWith("|OTHER|OTHER|UNKNOWN|UNKNOWN"))
    }

    @Test fun relayContractSamplesContainOnlyStructuredFields() {
        val output = java.io.File("build/diagnostics-contract").apply { mkdirs() }
        val pairs = DeviceCatalog.models.flatMap { (maker, models) -> (models + "OTHER").map { "$maker|$it" } }
        output.resolve("devices.txt").writeText((pairs + "OTHER|OTHER").distinct().sorted().joinToString("\n"))
        for ((platform, source) in listOf("android" to "EchoPlaybackService", "windows" to "DesktopPlayback")) {
            val r = ErrorReports(dir.resolve(platform), platform, "0.2.13", if (platform == "android") 35 else 11,
                "https://first.invalid/v1/errors", {
                    check(platform == "android")
                    DeviceContext("Google", "Pixel 8", 4L shl 30, true)
                }) { recordingClient }
            assertTrue(r.consent(true))
            r.event(Step.SCREEN_OFF)
            r.event(Step.OFFLINE)
            val failure = IOException("private").apply {
                stackTrace = arrayOf(StackTraceElement("dev.echo.$source", "private", "$source.kt", 322))
            }
            r.capture(Area.PLAYBACK, failure, 2004, 403)
            r.flush()
            val sample = sent.removeAt(0)
            assertFalse(sample.contains("private"))
            val suffix = if (platform == "android") "|GOOGLE|PIXEL_8|4_TO_8_GIB|EXEMPT" else ""
            assertTrue(sample.endsWith("|IOException|$source:322|SCREEN_OFF,OFFLINE,ERROR$suffix"))
            output.resolve("$platform.txt").writeText(sample)
        }
    }

    @Test fun onlyTechnicalEvidenceSurvivesAndOnlyAfterOptIn() {
        val r = reporter()
        r.event(Step.LOGIN)
        r.capture(Area.ACCOUNT)
        r.flush()
        assertTrue(sent.isEmpty())
        assertTrue(dir.listFiles()!!.isEmpty())
        assertTrue(r.consent(true))
        r.event(Step.SCREEN_OFF)
        r.event(Step.OFFLINE)
        val error = IOException("private-account https://example.com/?secret=private").apply {
            stackTrace = arrayOf(StackTraceElement("dev.echo.playback.EchoPlaybackService", "secret", "EchoPlaybackService.kt", 322))
        }
        r.capture(Area.PLAYBACK, error, 2004, 403)
        r.flush()
        assertEquals("2|android|0.2.13|35|PLAYBACK|2004|403|IOException|EchoPlaybackService:322|SCREEN_OFF,OFFLINE,ERROR|OTHER|OTHER|UNKNOWN|UNKNOWN", sent.single())
    }

    @Test fun crashSurvivesRestartButRevokingConsentClearsBacklog() {
        val r = reporter()
        r.consent(true)
        r.capture(Area.CRASH, IllegalStateException("secret"))
        status = 503
        reporter().flush()
        assertTrue(sent.single().contains("IllegalStateException"))
        assertFalse(sent.single().contains("secret"))
        assertFalse(r.consent(false))
        r.consent(true)
        reporter().flush()
        assertEquals(1, sent.size)
    }

    @Test fun corruptedQueueAndStaleSnapshotsNeverLeaveDevice() {
        val r = reporter()
        r.consent(true)
        val stale = r.snapshot(Area.UI, null, 0, null)!!
        r.consent(false)
        r.consent(true)
        r.store(stale)
        r.flush()
        dir.resolve("pending").writeText("1|android|0.2.13|35|UI|0|0|IOException|-|private")
        r.flush()
        assertTrue(sent.isEmpty())
    }

    @Test fun disabledReporterRetriesIncompleteCleanupOnRestart() {
        val r = reporter()
        assertTrue(r.consent(true))
        val pending = dir.resolve("pending")
        assertTrue(pending.mkdir())
        val lock = pending.resolve("locked")
        assertTrue(lock.createNewFile())
        assertFalse(r.consent(false))
        assertTrue(r.cleanupPending)
        assertTrue(lock.delete())
        val restarted = reporter()
        assertFalse(restarted.enabled)
        assertFalse(restarted.cleanupPending)
        assertFalse(pending.exists())
    }

    @Test fun failedConsentRemovalIsNotReportedAsSuccessful() {
        val r = reporter()
        r.consent(true)
        val marker = dir.resolve("opt-in-v1")
        assertTrue(marker.delete())
        assertTrue(marker.mkdir())
        marker.resolve("locked").createNewFile()
        assertTrue(r.consent(false))
    }

    @Test fun queueIsBoundedAndInvalidReportsDoNotBlockDelivery() {
        val r = reporter()
        r.consent(true)
        repeat(70) { r.event(Step.PLAY); r.capture(Area.UI, code = it) }
        status = 400
        repeat(40) { r.flush() }
        assertEquals(32, sent.size)
        assertTrue(sent.last().contains("|69|"))
        assertTrue(sent.all { it.split('|')[9].split(',').size <= 16 })
    }
}
