package dev.echo.desktop

import com.sun.jna.NativeLibrary
import java.io.File

/** Configures the private VLC runtime before vlcj loads any native symbols. */
internal object DesktopVlcRuntime {
    private var prepared = false

    @Synchronized
    fun prepare() {
        if (prepared) return
        val resources = System.getProperty("compose.application.resources.dir")
        if (resources != null && System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) {
            val directory = File(resources, "vlc").absoluteFile
            val core = directory.resolve("libvlccore.dll")
            val library = directory.resolve("libvlc.dll")
            if (!core.isFile || !library.isFile || !directory.resolve("plugins").isDirectory) {
                throw UnsatisfiedLinkError("Bundled VLC runtime is incomplete")
            }
            // Loading the core first lets Windows resolve libvlc's adjacent dependency.
            System.load(core.path)
            NativeLibrary.addSearchPath("libvlc", directory.path)
        }
        prepared = true
    }
}
