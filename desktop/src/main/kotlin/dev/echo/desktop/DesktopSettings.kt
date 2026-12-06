package dev.echo.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption

internal fun String.toDesktopColor(): androidx.compose.ui.graphics.Color? = runCatching {
    val value = removePrefix("#")
    require(value.matches(Regex("[0-9a-fA-F]{6}")))
    androidx.compose.ui.graphics.Color((0xFF000000L or value.toLong(16)))
}.getOrNull()

internal enum class DesktopThemeMode { DARK, LIGHT }
internal enum class StageStartupBehavior { OPEN_WINDOW, MINIMIZED_TO_TRAY }

/** Resolves the opt-in Stage launch simulation. It never registers or launches Echo with Windows. */
internal fun simulatedStageStartupBehavior(
    enabled: Boolean,
    behavior: StageStartupBehavior,
    simulateStartup: Boolean,
    trayAvailable: Boolean,
): StageStartupBehavior? = if (!enabled || !simulateStartup) null else if (
    trayAvailable && behavior == StageStartupBehavior.MINIMIZED_TO_TRAY
) StageStartupBehavior.MINIMIZED_TO_TRAY else StageStartupBehavior.OPEN_WINDOW

private data class DesktopAppearance(
    val theme: DesktopThemeMode,
    val accent: String,
    val closeToTray: Boolean,
    val stageStartupEnabled: Boolean,
    val stageStartupBehavior: StageStartupBehavior,
)

internal class DesktopPreferences(
    private val file: Path,
    private val legacyFile: Path? = null,
) {
    private val tutorialMarker = (legacyFile ?: file).resolveSibling((legacyFile ?: file).fileName.toString().removeSuffix(".json") + ".tutorial-complete")
    private val loaded = load()
    var closeToTray by mutableStateOf(loaded.first.closeToTray); private set
    var stageStartupEnabled by mutableStateOf(loaded.first.stageStartupEnabled); private set
    var stageStartupBehavior by mutableStateOf(loaded.first.stageStartupBehavior); private set
    var tutorialCompleted by mutableStateOf(Files.exists(tutorialMarker)); private set
    var themeMode by mutableStateOf(loaded.first.theme); private set
    var customAccent by mutableStateOf(loaded.first.accent); private set
    var error by mutableStateOf(loaded.second); private set

    fun updateCloseToTray(value: Boolean) { update(theme = themeMode, accent = customAccent, closeToTray = value) }
    fun updateStageStartupBehavior(value: StageStartupBehavior) {
        update(theme = themeMode, accent = customAccent, closeToTray = closeToTray, stageStartupBehavior = value)
    }
    fun updateStageStartupEnabled(value: Boolean) {
        update(theme = themeMode, accent = customAccent, closeToTray = closeToTray, stageStartupEnabled = value)
    }
    fun completeTutorial() {
        Files.createDirectories(tutorialMarker.parent)
        runCatching { Files.createFile(tutorialMarker) }
            .onFailure { if (!Files.exists(tutorialMarker)) throw it }
        tutorialCompleted = true
    }
    fun setTheme(value: DesktopThemeMode) { update(theme = value, accent = customAccent, closeToTray = closeToTray) }
    fun setAccent(value: String) {
        require(value.isBlank() || value.matches(Regex("#[0-9a-fA-F]{6}")))
        update(theme = themeMode, accent = value, closeToTray = closeToTray)
    }

    private fun load(): Pair<DesktopAppearance, String?> {
        val primaryExists = runCatching { Files.exists(file) }.getOrDefault(false)
        val primary = read(file)
        val legacyExists = legacyFile?.let { runCatching { Files.exists(it) }.getOrDefault(false) } == true
        val legacy = if (primary == null) legacyFile?.let(::read) else null
        val source = primary ?: legacy
        val error = when {
            primaryExists && primary == null -> "Appearance settings are damaged; the file was preserved."
            !primaryExists && legacyExists && legacy == null -> "Older preferences could not be read; the file was preserved."
            else -> null
        }
        if (source == null) return DesktopAppearance(DesktopThemeMode.DARK, "", true, false, StageStartupBehavior.OPEN_WINDOW) to error
        val theme = runCatching { DesktopThemeMode.valueOf(source.optString("theme", "DARK")) }.getOrDefault(DesktopThemeMode.DARK)
        val accent = source.optString("accent", "").takeIf { it.isBlank() || it.matches(Regex("#[0-9a-fA-F]{6}")) }.orEmpty()
        val startupBehavior = runCatching {
            StageStartupBehavior.valueOf(source.optString("stageStartupBehavior", StageStartupBehavior.OPEN_WINDOW.name))
        }.getOrDefault(StageStartupBehavior.OPEN_WINDOW)
        return DesktopAppearance(theme, accent, source.optBoolean("closeToTray", true),
            source.optBoolean("stageStartupEnabled", false), startupBehavior) to error
    }

    private fun read(path: Path): JSONObject? = runCatching {
        if (!Files.isRegularFile(path) || Files.size(path) > 65_536) null else JSONObject(Files.readString(path))
    }.getOrNull()

    private fun update(
        theme: DesktopThemeMode,
        accent: String,
        closeToTray: Boolean,
        stageStartupEnabled: Boolean = this.stageStartupEnabled,
        stageStartupBehavior: StageStartupBehavior = this.stageStartupBehavior,
    ) {
        try {
            val values = if (Files.exists(file)) {
                require(Files.size(file) <= 65_536) { "Appearance settings are too large; the file was preserved." }
                JSONObject(Files.readString(file))
            } else JSONObject()
            values.put("theme", theme.name).put("accent", accent).put("closeToTray", closeToTray)
                .put("stageStartupEnabled", stageStartupEnabled)
                .put("stageStartupBehavior", stageStartupBehavior.name)
            writeAtomically(values.toString())
            themeMode = theme; customAccent = accent; this.closeToTray = closeToTray
            this.stageStartupEnabled = stageStartupEnabled
            this.stageStartupBehavior = stageStartupBehavior; error = null
        } catch (_: Exception) {
            error = "Appearance settings could not be saved. The existing file was preserved."
        }
    }

    private fun writeAtomically(contents: String) {
        val parent = file.toAbsolutePath().parent
        Files.createDirectories(parent)
        val temporary = Files.createTempFile(parent, "appearance-", ".tmp")
        try {
            FileChannel.open(temporary, StandardOpenOption.WRITE).use { channel ->
                val buffer = java.nio.ByteBuffer.wrap(contents.toByteArray(Charsets.UTF_8))
                while (buffer.hasRemaining()) channel.write(buffer)
                channel.force(true)
            }
            try { Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE) }
            catch (_: java.nio.file.AtomicMoveNotSupportedException) { Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING) }
        } finally { Files.deleteIfExists(temporary) }
    }
}

@Composable
internal fun DesktopSettingsPage(preferences: DesktopPreferences, offlineOnly: Boolean, onOffline: (Boolean) -> Unit,
    openDownloads: () -> Unit, openAccount: () -> Unit, openUpdates: () -> Unit, openSpotifyImport: () -> Unit,
    openSpotifyArchive: () -> Unit,
    deleteSpotifyArchives: () -> Unit, onTextInputFocusChanged: (Boolean) -> Unit = {}, stageMode: Boolean = false,
    stageSettings: (@Composable () -> Unit)? = null) {
    var spotifyHelp by remember { mutableStateOf(false) }
    var confirmDeleteSpotify by remember { mutableStateOf(false) }
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    val accents = listOf("Mint" to "#83E5CB", "Ocean" to "#62B5F5", "Violet" to "#B69CFF", "Rose" to "#F28BA8", "Amber" to "#F2B866")
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium)
        preferences.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Text("Appearance", style = MaterialTheme.typography.titleMedium)
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
            Row(Modifier.fillMaxWidth().padding(18.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Column { Text("Your Echo", style = MaterialTheme.typography.titleLarge); Text("A live preview of your colors", style = MaterialTheme.typography.bodySmall) }
                Text("▶", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.headlineMedium)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DesktopThemeMode.entries.forEach { mode ->
                FilterChip(preferences.themeMode == mode, { preferences.setTheme(mode) }, label = { Text(mode.name.lowercase().replaceFirstChar(Char::uppercase)) })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(preferences.customAccent.isBlank(), { preferences.setAccent("") }, label = { Text("Follow artwork") })
            accents.forEach { (name, value) ->
                val color = value.toDesktopColor() ?: MaterialTheme.colorScheme.primary
                FilterChip(preferences.customAccent.equals(value, true), { preferences.setAccent(value) },
                    label = { Text(name, color = color) })
            }
        }
        OutlinedTextField(preferences.customAccent, preferences::setAccent, label = { Text("Custom accent color (hex)") },
            placeholder = { Text("#83E5CB") }, singleLine = true,
            modifier = Modifier.onFocusChanged { onTextInputFocusChanged(it.isFocused) })
        Text("Behavior", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Checkbox(preferences.closeToTray, preferences::updateCloseToTray)
            Column {
                Text("Keep Echo running when I close the window")
                Text("When off, closing the window quits Echo.", style = MaterialTheme.typography.bodySmall)
            }
        }
        if (stageMode) {
            Text("Stage startup preview", style = MaterialTheme.typography.titleMedium)
            Text("Choose how a simulated Windows sign-in launch opens Echo. This Stage choice never registers Echo with Windows.",
                style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Checkbox(preferences.stageStartupEnabled, preferences::updateStageStartupEnabled)
                Column {
                    Text("Enable simulated sign-in launch")
                    Text("Off by default. Launch simulation requires the explicit Stage test flag.",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(preferences.stageStartupBehavior == StageStartupBehavior.OPEN_WINDOW,
                    { preferences.updateStageStartupBehavior(StageStartupBehavior.OPEN_WINDOW) }, label = { Text("Open window") })
                FilterChip(preferences.stageStartupBehavior == StageStartupBehavior.MINIMIZED_TO_TRAY,
                    { preferences.updateStageStartupBehavior(StageStartupBehavior.MINIMIZED_TO_TRAY) }, label = { Text("Minimized to tray") })
            }
        }
        stageSettings?.invoke()
        Text("Playback & library", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Checkbox(offlineOnly, onOffline)
            Column { Text("Offline mode"); Text("Play downloaded and local songs only.", style = MaterialTheme.typography.bodySmall) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = openDownloads) { Text("Downloads") }
            OutlinedButton(onClick = openAccount) { Text("Account & devices") }
            OutlinedButton(onClick = openUpdates) { Text("Updates") }
        }
        Text("Keyboard shortcuts", style = MaterialTheme.typography.titleMedium)
        Text("Space · Play / pause    Ctrl + Right / Left · Next / previous")
        Text("Ctrl + Shift + Right / Left · Seek 10 seconds")
        Text("Ctrl + Up / Down · Laptop volume    Ctrl + M · Mute")
        Text("Shortcuts work while the Echo window is focused.", style = MaterialTheme.typography.bodySmall)
        HorizontalDivider()
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text("Spotify data", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            IconButton(onClick = { spotifyHelp = true }) {
                Icon(androidx.compose.material.icons.Icons.Default.HelpOutline, contentDescription = "How to get Spotify data")
            }
        }
        Text("Import liked songs or playlists from Spotify's account-data export.", style = MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick = openSpotifyImport) { Text("Import Spotify data") }
        OutlinedButton(onClick = openSpotifyArchive) { Text("Browse saved Spotify archives") }
        TextButton(onClick = { confirmDeleteSpotify = true }) { Text("Delete saved Spotify ZIPs") }
    }
    if (spotifyHelp) AlertDialog(onDismissRequest = { spotifyHelp = false }, title = { Text("Get your Spotify data") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("1. Open Spotify Account Privacy and request Account data. Spotify will notify you when it is ready.")
            Text("2. Download the ZIP and select it in Echo. You can also select YourLibrary.json or a playlist JSON separately.")
            TextButton(onClick = { uriHandler.openUri("https://www.spotify.com/account/privacy/") }) { Text("Open Spotify Account Privacy") }
        } }, confirmButton = { TextButton(onClick = { spotifyHelp = false }) { Text("Done") } })
    if (confirmDeleteSpotify) AlertDialog(onDismissRequest = { confirmDeleteSpotify = false }, title = { Text("Delete saved Spotify ZIPs?") },
        text = { Text("This deletes the encrypted ZIP copies kept by Echo on this device. Your original Spotify downloads and imported playlists are not deleted.") },
        confirmButton = { TextButton(onClick = { confirmDeleteSpotify = false; deleteSpotifyArchives() }) { Text("Delete ZIPs") } },
        dismissButton = { TextButton(onClick = { confirmDeleteSpotify = false }) { Text("Cancel") } })
}
