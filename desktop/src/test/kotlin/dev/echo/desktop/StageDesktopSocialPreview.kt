package dev.echo.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import dev.echo.data.firebase.FirebaseSession
import org.json.JSONArray
import org.json.JSONObject

/** Test-runtime-only Stage social preview. Social calls stay in memory and use a synthetic session. */
fun main() = application {
    Window(onCloseRequest = ::exitApplication, title = "Echo Stage Social Preview") {
        MaterialTheme { StageDesktopSocialPreviewPanel() }
    }
}

@Composable
private fun StageDesktopSocialPreviewPanel() {
    var offlineOnly by remember { mutableStateOf(false) }
    var signedIn by remember { mutableStateOf(false) }
    val api = remember { StageInMemorySocialApi() }

    DisposableEffect(Unit) {
        StageDesktopSocialMockSession.clear()
        onDispose { StageDesktopSocialMockSession.clear() }
    }

    Surface {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Stage social preview", style = MaterialTheme.typography.headlineSmall)
            Text("This preview uses synthetic Alice/Bob sessions and in-memory data only. The separate Stage identity diagnostic does not feed this preview.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.Button(onClick = {
                    StageDesktopSocialMockSession.activate("stage-alice")
                    signedIn = true
                }, enabled = !signedIn) { Text("Use synthetic Alice") }
                androidx.compose.material3.OutlinedButton(onClick = {
                    StageDesktopSocialMockSession.clear()
                    signedIn = false
                }, enabled = signedIn) { Text("Sign out of preview") }
                androidx.compose.material3.Checkbox(offlineOnly, { offlineOnly = it })
                Text("Offline mode")
            }
            if (signedIn) {
                DesktopSocialPanel(
                    signedIn = true,
                    accountId = "stage-alice",
                    stagingMode = true,
                    offlineOnly = offlineOnly,
                    google = null,
                    stageIdentitySession = { StageDesktopSocialMockSession.requireActive("stage-alice", offlineOnly) },
                    client = api,
                )
            } else {
                Text("Sign in to the synthetic preview account to open the shared social settings UI.")
            }
        }
    }
}

/** Synthetic session gate for this preview; it cannot hold or return a Firebase token. */
internal object StageDesktopSocialMockSession {
    private var activeUid: String? = null

    @Synchronized fun activate(uid: String) {
        require(uid == "stage-alice" || uid == "stage-bob")
        activeUid = uid
    }

    @Synchronized fun clear() { activeUid = null }

    @Synchronized fun requireActive(expectedUid: String, offline: Boolean): FirebaseSession {
        check(!offline && activeUid == expectedUid) { "Stage account changed or Offline mode is enabled." }
        return FirebaseSession(expectedUid, "$expectedUid@invalid", "synthetic-$expectedUid", "synthetic-refresh", Long.MAX_VALUE)
    }
}

/** In-memory API for exercising the shared UI. It deliberately has no HTTP or filesystem dependency. */
internal class StageInMemorySocialApi : DesktopSocialApi {
    private val lock = Any()
    private val profiles = mutableMapOf<String, JSONObject>()
    override val enabled = true
    override val inviteEnabled = false

    override fun validateInviteLink(value: String): String = error("Invites are disabled in the in-memory preview")

    override suspend fun request(session: FirebaseSession, method: String, path: String, payload: JSONObject?): JSONObject {
        require(session.uid == "stage-alice" || session.uid == "stage-bob")
        require(session.idToken == "synthetic-${session.uid}") { "The preview accepts synthetic sessions only" }
        synchronized(lock) {
            return when {
                method == "GET" && path == "/v1/me" -> profiles[session.uid]?.copyJson()
                    ?: JSONObject().put("setupComplete", false).put("setupEpoch", 1)
                method == "PUT" && path == "/v1/me" -> payload?.copyJson()?.apply {
                    put("setupComplete", true)
                    put("setupEpoch", optInt("setupEpoch", 1))
                    put("version", 1)
                }?.also { profiles[session.uid] = it.copyJson() } ?: error("Profile data is required")
                method == "GET" && path == "/v1/friends" -> JSONObject().put("items", JSONArray())
                method == "GET" && path.startsWith("/v1/requests?") -> JSONObject().put("items", JSONArray())
                method == "GET" && path == "/v1/blocks" -> JSONObject().put("items", JSONArray())
                method == "DELETE" && path == "/v1/me/social" -> {
                    profiles.remove(session.uid)
                    JSONObject()
                }
                else -> error("That action is not available in the in-memory preview")
            }
        }
    }

    override fun toString() = "StageInMemorySocialApi(redacted)"
}

private fun JSONObject.copyJson() = JSONObject(toString())
