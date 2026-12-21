package dev.echo.app

import dev.echo.core.Diagnostics
import dev.echo.core.Step

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModelProvider
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private lateinit var model: EchoViewModel
    internal val standbyClock = StageStandbyIdleClock(android.os.SystemClock.elapsedRealtime())
    override fun onUserInteraction() {
        super.onUserInteraction()
        standbyClock.recordInteraction(android.os.SystemClock.elapsedRealtime())
    }
    override fun onResume() {
        super.onResume()
        Diagnostics.event(Step.FOREGROUND)
        updateStandbyForeground()
    }
    override fun onPause() {
        standbyClock.setForeground(false, android.os.SystemClock.elapsedRealtime())
        Diagnostics.event(Step.BACKGROUND)
        super.onPause()
    }
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        updateStandbyForeground(hasFocus)
    }
    private fun updateStandbyForeground(windowHasFocus: Boolean = hasWindowFocus()) {
        standbyClock.setForeground(
            lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) && windowHasFocus,
            android.os.SystemClock.elapsedRealtime(),
        )
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        model = ViewModelProvider(this)[EchoViewModel::class.java]
        if (savedInstanceState == null) acceptCallback(intent)
        setContent { EchoApp(model, showTutorial = !(BuildConfig.DEBUG && intent.getBooleanExtra(SKIP_TUTORIAL_EXTRA, false))) }
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); acceptCallback(intent) }
    private fun acceptCallback(intent: Intent?) {
        if (intent?.getBooleanExtra("echoDownloads", false) == true) { model.requestedDownloads = true; intent.removeExtra("echoDownloads") }
        if (intent?.action == "android.media.action.MEDIA_PLAY_FROM_SEARCH") {
            model.playFromSearch(intent.getStringExtra(android.app.SearchManager.QUERY).orEmpty())
        }
        val scheme = BuildConfig.SPOTIFY_REDIRECT_SCHEME
        intent?.data?.let { if (it.scheme == scheme && it.host == "oauth" && it.path == "/spotify") model.spotifyCallback(it) }
    }

    companion object { const val SKIP_TUTORIAL_EXTRA = "dev.echo.test.skipTutorial" }
}
