package dev.echo.desktop

import java.nio.file.Files
import java.net.InetAddress
import java.net.Socket
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javax.swing.SwingUtilities
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DesktopSingleInstanceTest {
    @get:Rule val temporary = TemporaryFolder()

    private val lockDirectory: Path get() = temporary.root.toPath().resolve("instances")

    @Test fun secondLaunchOnSameLibraryActivatesExistingInstance() {
        val activated = CountDownLatch(1)
        val library = temporary.root.toPath().resolve("library.json")
        val first = DesktopSingleInstance.acquire(library, lockDirectory) { activated.countDown() }
        assertNotNull(first)
        try {
            assertNull(DesktopSingleInstance.acquire(library, lockDirectory) {})
            assertTrue(activated.await(3, TimeUnit.SECONDS))
        } finally { first?.close() }
        DesktopSingleInstance.acquire(library, lockDirectory) {}.use { assertNotNull(it) }
    }

    @Test fun defaultAndExplicitPathAliasesShareOneInstance() {
        val root = temporary.root.toPath()
        val defaultLibrary = root.resolve("EchoMusic").resolve("library.json")
        Files.createDirectories(defaultLibrary.parent)
        val explicitAlias = defaultLibrary.parent.resolve("nested").resolve("..").resolve("library.json")
        val first = DesktopSingleInstance.acquire(defaultLibrary, lockDirectory, "production") {}
        assertNotNull(first)
        try {
            assertEquals(
                DesktopSingleInstance.normalizedLibraryIdentity(defaultLibrary),
                DesktopSingleInstance.normalizedLibraryIdentity(explicitAlias),
            )
            assertNull(DesktopSingleInstance.acquire(explicitAlias, lockDirectory, "production") {})
        } finally { first?.close() }
    }

    @Test fun stageAndProductionRemainSeparateForSameLibrary() {
        val library = temporary.root.toPath().resolve("library.json")
        val production = DesktopSingleInstance.acquire(library, lockDirectory, "production") {}
        val stage = DesktopSingleInstance.acquire(library, lockDirectory, "stage") {}
        assertNotNull(production)
        assertNotNull(stage)
        try {
            assertNull(DesktopSingleInstance.acquire(library, lockDirectory, "production") {})
            assertNull(DesktopSingleInstance.acquire(library, lockDirectory, "stage") {})
        } finally {
            stage?.close()
            production?.close()
        }
    }

    @Test fun stageSaverHandsOffWithoutOrdinaryActivationAndWaitsForDismissal() {
        val library = temporary.root.toPath().resolve("library.json")
        val saverEntered = CountDownLatch(1)
        val forwarded = CountDownLatch(1)
        val normalActivation = CountDownLatch(1)
        val finish = AtomicReference<() -> Unit>()
        val onEventThread = AtomicReference<Boolean>()
        val result = AtomicReference<Result<DesktopSingleInstance?>>()
        val primary = DesktopSingleInstance.acquire(library, lockDirectory, "stage", onStageScreensaver = {
            onEventThread.set(SwingUtilities.isEventDispatchThread())
            finish.set(it)
            saverEntered.countDown()
        }) { normalActivation.countDown() }!!
        val secondary = Thread {
            result.set(runCatching {
                DesktopSingleInstance.acquire(library, lockDirectory, "stage", waitForStageSaver = true) {}
            })
            forwarded.countDown()
        }.apply { isDaemon = true; start() }
        try {
            assertTrue(saverEntered.await(3, TimeUnit.SECONDS))
            assertEquals(true, onEventThread.get())
            assertEquals(1L, normalActivation.count)
            assertEquals(1L, forwarded.count)
            assertNull(DesktopSingleInstance.acquire(library, lockDirectory, "stage") {})
            assertTrue(normalActivation.await(3, TimeUnit.SECONDS))
            finish.get().invoke()
            assertTrue(forwarded.await(3, TimeUnit.SECONDS))
            assertNull(result.get().getOrThrow())
        } finally {
            primary.close()
            secondary.join(3000)
        }
    }

    @Test fun stageSaverStartupWithoutExistingInstanceOwnsTheStageLock() {
        val library = temporary.root.toPath().resolve("library.json")
        DesktopSingleInstance.acquire(library, lockDirectory, "stage", waitForStageSaver = true) {}.use {
            assertNotNull(it)
        }
    }

    @Test fun oldStageInstanceReportsUnavailableWithoutCrashing() {
        val library = temporary.root.toPath().resolve("library.json")
        var unavailable = false
        DesktopSingleInstance.acquire(library, lockDirectory, "stage") {}.use {
            assertNull(DesktopSingleInstance.acquire(library, lockDirectory, "stage", waitForStageSaver = true,
                onStageSaverUnavailable = { unavailable = true }) {})
            assertTrue(unavailable)
        }
    }

    @Test fun stageSaverLeaseSignalsNativeClientDisconnect() {
        val library = temporary.root.toPath().resolve("library.json")
        val saverEntered = CountDownLatch(1)
        val clientDisconnected = CountDownLatch(1)
        val completion = AtomicReference<() -> Unit>()
        val disconnectedCompletion = AtomicReference<() -> Unit>()
        val primary = DesktopSingleInstance.acquire(
            library, lockDirectory, "stage",
            onStageScreensaver = {
                completion.set(it)
                saverEntered.countDown()
            },
            onStageScreensaverDisconnected = {
                disconnectedCompletion.set(it)
                clientDisconnected.countDown()
            },
        ) {}!!
        primary.use {
            val endpoint = Files.list(lockDirectory).use { files ->
                files.filter { it.fileName.toString().endsWith(".endpoint") }.findFirst().orElseThrow()
            }
            val (port, token) = Files.readString(endpoint).split(':')
            Socket(InetAddress.getLoopbackAddress(), port.toInt()).use { client ->
                client.soTimeout = 3000
                client.getOutputStream().write("invalid-token-padded-to-length-00000 S\n".toByteArray(Charsets.US_ASCII))
                assertEquals(-1, client.getInputStream().read())
                assertEquals(1L, saverEntered.count)
            }
            Socket(InetAddress.getLoopbackAddress(), port.toInt()).use { client ->
                client.soTimeout = 3000
                client.getOutputStream().write("$token S\n".toByteArray(Charsets.US_ASCII))
                assertEquals(1, client.getInputStream().read())
                assertTrue(saverEntered.await(3, TimeUnit.SECONDS))
            }
            assertTrue(clientDisconnected.await(3, TimeUnit.SECONDS))
            assertTrue(completion.get() === disconnectedCompletion.get())
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun productionCannotRequestStageSaver() {
        val library = temporary.root.toPath().resolve("library.json")
        DesktopSingleInstance.acquire(library, lockDirectory, "production", waitForStageSaver = true) {}
    }

    @Test fun lockFilenameUsesSha256SizedOpaqueIdentity() {
        val library = temporary.root.toPath().resolve("library.json")
        DesktopSingleInstance.acquire(library, lockDirectory) {}?.use { }
        val names = Files.list(lockDirectory).use { stream -> stream.map { it.fileName.toString() }.toList() }
        assertTrue(names.any { it.matches(Regex("instance-[a-f0-9]{64}\\.lock")) })
    }
}
