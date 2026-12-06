package dev.echo.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Test-runtime-only account identity check. It has no Stage Worker or social API client. */
fun main() = application {
    Window(onCloseRequest = ::exitApplication, title = "Echo Stage Identity Diagnostic") {
        MaterialTheme {
            StageIdentityDiagnosticPanel()
        }
    }
}

@androidx.compose.runtime.Composable
private fun StageIdentityDiagnosticPanel() {
    val scope = rememberCoroutineScope()
    val firebaseKey = remember { System.getenv("ECHO_STAGE_FIREBASE_API_KEY").orEmpty() }
    var selectedConfig by remember { mutableStateOf<StageDesktopGoogleAuth?>(null) }
    var selectedFile by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var identity by remember { mutableStateOf<StageDesktopSocialIdentity?>(null) }
    var message by remember { mutableStateOf("No account is signed in.") }

    DisposableEffect(Unit) {
        onDispose { StageDesktopSocialSession.clear() }
    }

    Surface {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Stage identity diagnostic", style = MaterialTheme.typography.headlineSmall)
            Text("Development only. This signs in against the isolated Stage Firebase project and does not contact the Stage Worker.")
            Text(if (selectedFile) "Stage OAuth configuration selected for this process." else "Select the Stage Desktop OAuth JSON to continue.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    val chooser = JFileChooser().apply {
                        dialogTitle = "Select Stage Desktop OAuth JSON"
                        isAcceptAllFileFilterUsed = false
                        fileFilter = FileNameExtensionFilter("OAuth JSON (*.json)", "json")
                    }
                    if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                        val file = chooser.selectedFile
                        val auth = runCatching {
                            require(file.isFile && file.length() in 1..(64 * 1024))
                            StageDesktopGoogleAuth(firebaseKey, file.readText(Charsets.UTF_8))
                        }.getOrNull()
                        selectedConfig = auth
                        selectedFile = auth != null
                        identity = null
                        StageDesktopSocialSession.clear()
                        message = if (auth == null) "That file is not an accepted Stage configuration, or Stage Firebase configuration is unavailable." else "Ready to sign in."
                    }
                }, enabled = !busy) { Text("Choose OAuth JSON…") }
                Button(onClick = {
                    val auth = selectedConfig ?: return@Button
                    busy = true
                    message = "Waiting for Google sign-in…"
                    scope.launch {
                        try {
                            val session = auth.signIn()
                            currentCoroutineContext().ensureActive()
                            val checked = StageDesktopSocialSession.prepare(session)
                            currentCoroutineContext().ensureActive()
                            StageDesktopSocialSession.activate(checked)
                            identity = checked
                            message = "Stage identity verified for this process."
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            identity = null
                            StageDesktopSocialSession.clear()
                            message = "Sign-in did not complete. Check the selected Stage OAuth configuration and try again."
                        } finally {
                            if (currentCoroutineContext().isActive) busy = false
                        }
                    }
                }, enabled = selectedConfig != null && !busy) { Text(if (busy) "Signing in…" else "Sign in to Stage") }
            }
            Spacer(Modifier.height(4.dp))
            Text(message)
            identity?.let {
                Text("Email: ${it.email}")
                Text("Session: process memory only; no account file was written.")
            }
            if (identity != null) {
                OutlinedButton(onClick = {
                    StageDesktopSocialSession.clear()
                    identity = null
                    message = "Signed out of this diagnostic process."
                }, enabled = !busy) { Text("Clear diagnostic session") }
            }
        }
    }
}
