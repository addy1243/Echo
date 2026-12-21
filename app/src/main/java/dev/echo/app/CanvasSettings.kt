package dev.echo.app

import dev.echo.core.Area
import dev.echo.core.Diagnostics

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.*
import java.io.File

private val Context.canvasFile get() = File(noBackupFilesDir, "standby-canvas.html")

internal suspend fun readCanvas(context: Context) = withContext(Dispatchers.IO) {
    val file = context.canvasFile
    val source = if (file.isFile) file.readText() else context.assets.open("Aurora.html").bufferedReader().use { it.readText() }
    canvasDocument(source)
}

@Composable
internal fun rememberCanvasControls(): @Composable () -> Unit {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    var custom by remember { mutableStateOf(context.canvasFile.isFile) }
    var busy by remember { mutableStateOf(false) }
    var idea by rememberSaveable { mutableStateOf("") }
    var pasted by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    fun save(read: suspend () -> String) {
        if (busy) return
        scope.launch {
            busy = true
            problem = null
            try {
                withContext(Dispatchers.IO) {
                    val source = read()
                    canvasDocument(source)
                    val tmp = File.createTempFile("canvas-", null, context.noBackupFilesDir)
                    try {
                        tmp.writeText(source)
                        ensureActive()
                        check(tmp.renameTo(context.canvasFile))
                    } finally { tmp.delete() }
                }
                custom = true
                pasted = null
                message = "Imported. Select Canvas above, then open Standby."
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                Diagnostics.error(Area.CANVAS, e)
                problem = if (e is IllegalArgumentException) "Not imported. ${e.message?.take(130)}"
                    else "Could not read this file. Choose a UTF-8 HTML file."
            }
            finally { busy = false }
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) save {
            require(uri.scheme == "content") { "Choose a local file." }
            val bytes = ByteArray(CANVAS_LIMIT + 1)
            var used = 0
            checkNotNull(context.contentResolver.openInputStream(uri)).use { stream ->
                while (used < bytes.size) {
                    currentCoroutineContext().ensureActive()
                    val n = stream.read(bytes, used, bytes.size - used)
                    if (n < 0) break
                    used += n
                }
            }
            require(used <= CANVAS_LIMIT) { "File exceeds 64 KiB." }
            bytes.decodeToString(0, used, throwOnInvalidSequence = true)
        }
    }
    pasted?.let { source ->
        AlertDialog(onDismissRequest = { if (!busy) pasted = null }, title = { Text("Paste Canvas HTML") },
            text = {
                Column {
                    OutlinedTextField(value = source, onValueChange = { pasted = it; problem = null },
                        enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp),
                        placeholder = { Text("<!-- Echo Canvas v1 -->") })
                    problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            }, confirmButton = {
                TextButton(enabled = !busy && source.isNotBlank(), onClick = { save { pastedCanvas(source) } }) {
                    Text(if (custom) "Replace design" else "Save design")
                }
            }, dismissButton = { TextButton(enabled = !busy, onClick = { pasted = null; problem = null }) { Text("Cancel") } })
    }
    return {
        Column {
            Text("Echo Canvas · Live wallpaper", style = MaterialTheme.typography.titleMedium)
            Text("Select Canvas above to see ${if (custom) "your design" else "Aurora"}. Describe a wallpaper, copy the instructions into ChatGPT, then paste its code here or import its HTML file. Offline HTML and CSS only, no scripts.", style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(value = idea, onValueChange = { idea = it.take(1000) }, maxLines = 4,
                modifier = Modifier.fillMaxWidth(), label = { Text("Design idea (optional)") },
                placeholder = { Text("Moonlit waves, a silver clock and a spinning record") })
            Row {
                OutlinedButton(onClick = {
                    val prompt = context.assets.open("CanvasPrompt.txt").bufferedReader().use { it.readText() }
                    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Echo Canvas v1", canvasPrompt(prompt, idea)))
                    problem = null
                    message = "Prompt copied with the format and example. Paste it into ChatGPT."
                }) { Text("Copy AI prompt") }
                TextButton(onClick = { pasted = ""; problem = null }, enabled = !busy) { Text("Paste code") }
            }
            Row {
                TextButton(onClick = { pick.launch(arrayOf("text/html", "text/plain", "application/xhtml+xml")) }, enabled = !busy) {
                    Text(if (busy) "Checking…" else if (custom) "Replace HTML" else "Import HTML")
                }
            }
            if (custom) TextButton(enabled = !busy, onClick = {
                problem = null
                if (context.canvasFile.delete() || !context.canvasFile.exists()) {
                    custom = false
                    message = "Aurora restored. Original file unchanged."
                } else {
                    Diagnostics.error(Area.CANVAS)
                    message = "Unable to remove custom design."
                }
            }) { Text("Remove design and restore Aurora") }
            (problem ?: message)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}
