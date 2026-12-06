package dev.echo.desktop

import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.swing.SwingUtilities

internal class DesktopSingleInstance private constructor(
    private val channel: FileChannel,
    private val lock: FileLock,
    private val server: ServerSocket,
    private val stageSaverClients: MutableSet<Socket>,
) : AutoCloseable {
    override fun close() {
        runCatching { server.close() }
        stageSaverClients.forEach { runCatching { it.close() } }
        runCatching { lock.release() }
        channel.close()
    }

    companion object {
        fun acquire(
            libraryFile: Path,
            instanceDirectory: Path,
            namespace: String = "production",
            waitForStageSaver: Boolean = false,
            onStageScreensaver: ((() -> Unit) -> Unit)? = null,
            onStageScreensaverDisconnected: ((() -> Unit) -> Unit)? = null,
            onStageSaverUnavailable: () -> Unit = {},
            onActivate: () -> Unit,
        ): DesktopSingleInstance? {
            require(namespace.matches(Regex("[a-zA-Z0-9._-]{1,40}")))
            require(namespace == "stage" || (!waitForStageSaver && onStageScreensaver == null))
            require(onStageScreensaverDisconnected == null || onStageScreensaver != null)
            val identity = "$namespace\u0000${normalizedLibraryIdentity(libraryFile)}"
            val stem = MessageDigest.getInstance("SHA-256")
                .digest(identity.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
            Files.createDirectories(instanceDirectory)
            val lockPath = instanceDirectory.resolve("instance-$stem.lock")
            val endpoint = instanceDirectory.resolve("instance-$stem.endpoint")
            val channel = FileChannel.open(lockPath, StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE)
            fun tryLock() = try { channel.tryLock() } catch (_: java.nio.channels.OverlappingFileLockException) { null }
            val lock = try {
                var current = tryLock()
                if (current == null) for (attempt in 0 until 20) {
                    val socket = connectActivation(endpoint, waitForStageSaver)
                    if (socket != null) {
                        channel.close()
                        socket.use {
                            if (waitForStageSaver) runCatching {
                                // An accepted saver holds the shell launcher open until the primary dismisses it.
                                it.soTimeout = 0
                                it.getInputStream().read()
                            }
                        }
                        return null
                    }
                    Thread.sleep(50)
                    current = tryLock()
                    if (current != null) break
                }
                current
            } catch (error: Throwable) {
                channel.close()
                throw error
            }
            if (lock == null) {
                channel.close()
                if (waitForStageSaver) onStageSaverUnavailable()
                return null
            }

            var serverToClose: ServerSocket? = null
            try {
                val server = ServerSocket(0, 8, InetAddress.getLoopbackAddress())
                serverToClose = server
                val stageSaverClients = ConcurrentHashMap.newKeySet<Socket>()
                val token = UUID.randomUUID().toString()
                Files.writeString(endpoint, "${server.localPort}:$token")
                Thread({
                    while (!server.isClosed) runCatching {
                        val socket = server.accept()
                        try {
                            socket.soTimeout = 1000
                            val input = socket.getInputStream()
                            when (input.readNBytes(37).toString(Charsets.US_ASCII)) {
                                "$token\n" -> {
                                    socket.getOutputStream().write(1)
                                    SwingUtilities.invokeLater(onActivate)
                                }
                                "$token " -> if (onStageScreensaver != null &&
                                    input.readNBytes(2).toString(Charsets.US_ASCII) == "S\n") {
                                    socket.getOutputStream().write(1)
                                    stageSaverClients.add(socket)
                                    if (server.isClosed) {
                                        stageSaverClients.remove(socket)
                                    } else {
                                        val complete = {
                                            if (stageSaverClients.remove(socket)) runCatching { socket.close() }
                                            Unit
                                        }
                                        SwingUtilities.invokeLater {
                                            if (server.isClosed) complete()
                                            else try { onStageScreensaver(complete) } catch (error: Throwable) {
                                                complete()
                                                throw error
                                            }
                                        }
                                        Thread({
                                            runCatching {
                                                socket.soTimeout = 0
                                                input.read()
                                            }
                                            if (stageSaverClients.remove(socket)) {
                                                runCatching { socket.close() }
                                                if (onStageScreensaverDisconnected != null) SwingUtilities.invokeLater {
                                                    if (!server.isClosed) onStageScreensaverDisconnected(complete)
                                                }
                                            }
                                        }, "echo-stage-saver-lease").apply { isDaemon = true; start() }
                                    }
                                }
                            }
                        } finally {
                            if (socket !in stageSaverClients) socket.close()
                        }
                    }
                }, "echo-instance-activate").apply { isDaemon = true; start() }
                return DesktopSingleInstance(channel, lock, server, stageSaverClients)
            } catch (error: Throwable) {
                runCatching { serverToClose?.close() }
                runCatching { lock.release() }
                channel.close()
                throw error
            }
        }

        private fun connectActivation(endpoint: Path, waitForStageSaver: Boolean): Socket? {
            val socket = Socket()
            val connected = runCatching {
                require(Files.size(endpoint) in 38..42)
                val parts = Files.readString(endpoint).trim().split(':')
                require(parts.size == 2 && parts[1].matches(Regex("[a-f0-9-]{36}")))
                val port = parts[0].toInt()
                require(port in 1..65535)
                socket.connect(InetSocketAddress(InetAddress.getLoopbackAddress(), port), 100)
                socket.soTimeout = 200
                val suffix = if (waitForStageSaver) " S\n" else "\n"
                socket.getOutputStream().write((parts[1] + suffix).toByteArray(Charsets.US_ASCII))
                socket.getInputStream().read() == 1
            }.getOrDefault(false)
            if (connected) return socket
            socket.close()
            return null
        }

        internal fun normalizedLibraryIdentity(path: Path): String {
            val absolute = path.toAbsolutePath().normalize()
            var existing = absolute
            val missing = ArrayDeque<String>()
            while (!Files.exists(existing)) {
                val name = existing.fileName?.toString() ?: error("Library path has no existing ancestor: $path")
                missing.addFirst(name)
                existing = existing.parent ?: error("Library path has no existing ancestor: $path")
            }
            val resolved = missing.fold(existing.toRealPath()) { parent, part -> parent.resolve(part) }.normalize()
            val value = resolved.toString()
            return if (System.getProperty("os.name").startsWith("Windows", ignoreCase = true))
                value.lowercase(Locale.ROOT) else value
        }
    }
}
