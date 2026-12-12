package dev.echo.app.account

import android.content.Intent
import dev.echo.data.firebase.FirebaseSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class FirebaseSessionResolutionTest {
    private val freshSession = FirebaseSession(
        uid = "uid-1",
        email = "user@example.com",
        idToken = "id-token-1",
        refreshToken = "refresh-token-1",
        expiresAt = 1_000_000L,
    )

    @Test fun returnsValidCachedSessionWithoutNetwork() = runBlocking {
        var refreshed = false
        var authorized = false
        var signedIn = false
        val resolved = resolveFirebaseSession(
            cached = freshSession,
            nowMs = 500_000L,
            googleAccessToken = null,
            refresh = { refreshed = true; freshSession },
            authorizeSilently = { authorized = true; GoogleAuthorization("gtok") },
            signInWithGoogle = { signedIn = true; freshSession },
        )
        assertSame(freshSession, resolved)
        assertEquals(false, refreshed)
        assertEquals(false, authorized)
        assertEquals(false, signedIn)
    }

    @Test fun exchangesSilentGoogleTokenWhenNoFirebaseSessionIsCached() = runBlocking {
        var receivedToken: String? = null
        val resolved = resolveFirebaseSession(
            cached = null,
            nowMs = 500_000L,
            googleAccessToken = null,
            refresh = { error("unexpected refresh") },
            authorizeSilently = { GoogleAuthorization(accessToken = "google-access-token") },
            signInWithGoogle = { token -> receivedToken = token; freshSession },
        )
        assertEquals("google-access-token", receivedToken)
        assertSame(freshSession, resolved)
    }

    @Test fun fallsBackToProvidedGoogleTokenWhenCachedRefreshFails() = runBlocking {
        val expired = freshSession.copy(expiresAt = 510_000L)
        val reauthed = freshSession.copy(idToken = "id-token-2", expiresAt = 2_000_000L)
        val resolved = resolveFirebaseSession(
            cached = expired,
            nowMs = 500_000L,
            googleAccessToken = "fresh-google-token",
            refresh = { throw IllegalStateException("revoked") },
            authorizeSilently = { error("unexpected silent authorize") },
            signInWithGoogle = { token ->
                assertEquals("fresh-google-token", token)
                reauthed
            },
        )
        assertSame(reauthed, resolved)
    }

    @Test fun propagatesCancellationFromSilentAuthorize() = runBlocking {
        val caught = runCatching {
            resolveFirebaseSession(
                cached = null,
                nowMs = 500_000L,
                googleAccessToken = null,
                refresh = { freshSession },
                authorizeSilently = { throw CancellationException("cancelled") },
                signInWithGoogle = { freshSession },
            )
        }.exceptionOrNull()
        assertTrue(caught is CancellationException)
    }

    @Test fun requestsProfileConnectionWhenSilentAuthorizeRequiresResolution() = runBlocking {
        val caught = runCatching {
            resolveFirebaseSession(
                cached = null,
                nowMs = 500_000L,
                googleAccessToken = null,
                refresh = { freshSession },
                authorizeSilently = { GoogleAuthorization(accessToken = null, resolution = Intent()) },
                signInWithGoogle = { freshSession },
            )
        }.exceptionOrNull()
        assertEquals("Connect Firebase once in Profile before using connected playback", caught?.message)
    }
}
