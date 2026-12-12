package dev.echo.app.account

import android.os.Build
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import dev.echo.app.EchoViewModel
import dev.echo.app.MainActivity
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Opt-in test: run alone in a fresh app process on a clean emulator, without real credentials. */
class IdleConnectedStartupTest {
    @Test fun signedInActivityAttemptsConnectedSessionBeforePlayback(): Unit = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        assumeTrue(InstrumentationRegistry.getArguments().getString("echoIdleServiceFixture") == "true")
        assumeTrue("Dedicated emulator only", Build.FINGERPRINT.contains("generic") || Build.MODEL.contains("sdk", true))
        val context = instrumentation.targetContext
        val prefs = context.getSharedPreferences("google-account", 0)
        val queue = context.getSharedPreferences("echo_queue", 0)
        val recovery = java.io.File(context.noBackupFilesDir, "connected-playback-v2-recovery.json")
        check(listOf(recovery, java.io.File("${recovery.path}.bak"), java.io.File("${recovery.path}.new")).none { it.exists() }) {
            "Run only on an emulator without connected-playback recovery state"
        }
        check(prefs.all.isEmpty() && context.getSharedPreferences("firebase-credentials", 0).all.isEmpty() &&
            queue.getString("ids", "[]") == "[]") {
            "Run only on a dedicated signed-out emulator with an empty saved queue"
        }
        val fixtureEmail = "idle-fixture@example.invalid"
        check(prefs.edit().putString("email", fixtureEmail).putString("subject", "idle-fixture")
            .putString("account_name", fixtureEmail).commit())
        var scenario: ActivityScenario<MainActivity>? = null
        var vm: EchoViewModel? = null
        try {
            val activeScenario = ActivityScenario.launch(MainActivity::class.java)
            scenario = activeScenario
            activeScenario.onActivity { vm = ViewModelProvider(it)[EchoViewModel::class.java] }
            val model = requireNotNull(vm)
            check(model.googleAccounts.email.value == fixtureEmail) { "Run this test alone in a fresh app process" }
            // No Firebase session exists. This message can only be reached through the service's
            // session provider; it establishes the handoff, not a successful network publish.
            withTimeout(30_000) {
                while (model.connectedPlaybackV2State.value.message != "Connect Firebase once in Profile before using connected playback") delay(100)
            }
            activeScenario.onActivity {
                assertEquals(0, requireNotNull(model.controller).mediaItemCount)
                assertFalse(requireNotNull(model.controller).isPlaying)
            }
        } finally {
            scenario?.onActivity { vm?.googleAccounts?.takeIf { it.email.value == fixtureEmail }?.signOut() }
            scenario?.close()
            if (prefs.getString("email", null) in setOf(null, fixtureEmail)) {
                prefs.edit().remove("email").remove("subject").remove("account_name")
                    .remove("firebase-sync:$fixtureEmail").commit()
            }
        }
    }
}
