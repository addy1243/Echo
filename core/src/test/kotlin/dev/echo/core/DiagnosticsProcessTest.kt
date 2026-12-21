package dev.echo.core

import okhttp3.Call
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

class DiagnosticsProcessTest {
    @Test fun windowsQueueIsExclusiveUntilOwnerExitAndRevocationSurvivesRestart() {
        val dir = Files.createTempDirectory("echo-owner-").toFile()
        val java = File(System.getProperty("java.home"), if (File.separatorChar == '\\') "bin/java.exe" else "bin/java")
        val classpath = listOf(ReportProcess::class.java, ErrorReports::class.java, Unit::class.java,
            Call::class.java, Buffer::class.java).map { File(it.protectionDomain.codeSource.location.toURI()) }
            .distinct().joinToString(File.pathSeparator)
        fun start(mode: String) = ProcessBuilder(java.path, "-cp", classpath, ReportProcess::class.java.name,
            dir.path, mode).redirectError(ProcessBuilder.Redirect.INHERIT).start()
        fun verify(process: Process) {
            try {
                assertTrue(process.waitFor(20, TimeUnit.SECONDS))
                assertEquals(0, process.exitValue())
            } finally {
                if (process.isAlive) process.destroyForcibly()
            }
        }
        val owner = start("owner")
        try {
            // The child owns the lock and waits on stdin, not a timing-dependent sleep.
            val ready = CompletableFuture.supplyAsync { owner.inputStream.bufferedReader().use { it.readLine() } }
            assertEquals("ready", ready.get(20, TimeUnit.SECONDS))
            verify(start("contender"))
            owner.outputStream.close()
            verify(owner)
            verify(start("restart"))
        } finally {
            if (owner.isAlive) owner.destroyForcibly()
            dir.deleteRecursively()
        }
    }
}

private object ReportProcess {
    @JvmStatic fun main(args: Array<String>) {
        val dir = File(args[0])
        fun open() = ErrorReports(dir, "windows", "0.0.0", 11, "https://diagnostics.invalid/v1/errors") {
            error("No network in process isolation test")
        }
        when (args[1]) {
            "owner" -> {
                val reports = open()
                check(reports.consent(true))
                reports.capture(Area.UI)
                println("ready")
                check(System.`in`.read() == -1)
                check(!reports.consent(false))
                check(!reports.cleanupPending)
            }
            "contender" -> {
                val failure = runCatching { open() }.exceptionOrNull()
                check(failure is IllegalStateException && failure.message == "Diagnostics already in use")
                check(dir.resolve("pending").isFile)
            }
            "restart" -> {
                check(!dir.resolve("pending").exists())
                check(!open().enabled)
            }
            else -> error("Unexpected mode")
        }
    }
}
