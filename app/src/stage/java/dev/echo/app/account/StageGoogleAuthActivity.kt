package dev.echo.app.account

import android.accounts.Account
import android.app.Activity
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import dev.echo.app.BuildConfig
import dev.echo.data.firebase.FirebaseAuthRest
import dev.echo.data.firebase.FirebaseConfig
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Stage-only identity diagnostic. It never contacts social or saves a Firebase session. */
class StageGoogleAuthActivity : ComponentActivity() {
    private val accounts by lazy { GoogleAccounts(applicationContext) }
    private val selection by lazy { ViewModelProvider(this)[StageAuthSelection::class.java] }
    private var selected: Account?
        get() = selection.account
        set(value) { selection.account = value }
    private var status by mutableStateOf("Choose a permitted Google account on this emulator. No library or social data is accessed.")
    private var busy by mutableStateOf(false)
    private var stageIdentity by mutableStateOf<StageRealSocialIdentity?>(null)
    private val chooser = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode != Activity.RESULT_OK) { busy = false; status = "Account selection cancelled." }
        else {
            val account = runCatching { googleAccountFromSelection(result.data) }.getOrNull()
            if (account == null || !stageTestAccountAllowed(account)) {
                selected = null; busy = false; status = "That account is not permitted for this Stage test."
            } else { selected = account; authorize(account) }
        }
    }
    private val resolution = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val account = selected
        selection.awaitingResolution = false
        if (result.resultCode == Activity.RESULT_OK && account != null) authorize(account)
        else { selected = null; busy = false; status = "Google authorization was not completed." }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (selected == null) {
            selected = restoreStageAccount(savedInstanceState)
            selection.awaitingResolution = selected != null && savedInstanceState?.getBoolean("awaitingResolution") == true
        }
        busy = selected != null
        selected?.takeUnless { selection.awaitingResolution }?.let(::authorize)
        setContent { MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
            Surface(Modifier.fillMaxSize()) { Column(Modifier.padding(24.dp)) {
            Text("Isolated Stage Google sign-in")
            Text(status)
            Button(enabled = !busy, onClick = {
                if (!stageFirebaseKeyAllowed(BuildConfig.STAGE_FIREBASE_API_KEY)) {
                    status = "The isolated Stage Firebase configuration is unavailable."
                } else {
                    stageIdentity = null
                    busy = true
                    try { chooser.launch(accounts.chooseAccountIntent()) }
                    catch (_: Exception) { busy = false; status = "Google account selection is unavailable on this emulator." }
                }
            }) { Text("Choose Google account") }
            stageIdentity?.let { identity ->
                Button(onClick = { StageRealSocial.activate(identity); stageIdentity = null; finish() }) { Text("Use this account for Stage social") }
            }
            } }
        } }
    }
    override fun onSaveInstanceState(outState: Bundle) {
        selected?.takeIf(::stageTestAccountAllowed)?.let {
            outState.putString("accountName", it.name)
            outState.putBoolean("awaitingResolution", selection.awaitingResolution)
        }
        super.onSaveInstanceState(outState)
    }
    private fun authorize(account: Account) {
        lifecycleScope.launch {
            try {
                check(stageTestAccountAllowed(account) && stageFirebaseKeyAllowed(BuildConfig.STAGE_FIREBASE_API_KEY))
                val result = accounts.authorizeStageTest(account)
                if (result.resolution != null) { selection.awaitingResolution = true; resolution.launch(result.resolution); return@launch }
                val googleToken = requireNotNull(result.accessToken)
                val session = FirebaseAuthRest(FirebaseConfig("echo-social-test-261113", BuildConfig.STAGE_FIREBASE_API_KEY))
                    .signInGoogle(googleToken, account.name)
                stageIdentity = StageRealSocial.prepare(session)
                status = "Isolated Firebase Google sign-in succeeded. No social or library data was accessed."
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                status = "Isolated Google sign-in did not complete. Check Stage OAuth configuration and try again."
            }
            selected = null; selection.awaitingResolution = false; busy = false
        }
    }
}

class StageAuthSelection : ViewModel() { var account: Account? = null; var awaitingResolution = false }

internal fun restoreStageAccount(state: Bundle?): Account? {
    val name = state?.getString("accountName") ?: return null
    return runCatching { Account(name, "com.google") }.getOrNull()?.takeIf(::stageTestAccountAllowed)
}

internal fun stageFirebaseKeyAllowed(key: String): Boolean {
    if (key.isBlank()) return false
    val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it.toInt() and 0xff) } ==
        "b5434442ca56632b84970a8e53ec3ccf418302bde0735b9ed677f8c310a39521"
}
