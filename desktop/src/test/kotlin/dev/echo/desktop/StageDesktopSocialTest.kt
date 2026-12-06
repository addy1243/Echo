package dev.echo.desktop

import dev.echo.data.firebase.FirebaseSession
import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.io.IOException
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class StageDesktopSocialTest {
    private val expires = System.currentTimeMillis() + 120_000

    private fun session(email: String = "person@example.com", aud: String = StageDesktopSocialSession.STAGE_PROJECT_ID,
        sub: String = "stage-user", exp: Long = expires / 1000) : FirebaseSession {
        val claims = JSONObject().put("aud", aud).put("iss", "https://securetoken.google.com/$aud")
            .put("sub", sub).put("exp", exp)
        val payload = Base64.getUrlEncoder().withoutPadding().encodeToString(claims.toString().toByteArray())
        return FirebaseSession("stage-user", email, "header.$payload.signature", "refresh-token", expires)
    }

    @After fun clear() = StageDesktopSocialSession.clear()

    @Test fun sessionIsProcessOnlyProjectPinnedAndExcludesProtectedDomains() {
        val identity = StageDesktopSocialSession.prepare(session())
        assertEquals("stage-user", identity.uid)
        assertFalse(identity.toString().contains(identity.idToken))
        assertTrue(runCatching { StageDesktopSocialSession.prepare(session(aud = "echo-85da4")) }.isFailure)
        assertTrue(runCatching { StageDesktopSocialSession.prepare(session(sub = "different-user")) }.isFailure)
        assertTrue(runCatching { StageDesktopSocialSession.prepare(session(email = "person@aspora.com")) }.isFailure)
        assertTrue(runCatching { StageDesktopSocialSession.prepare(session(email = "person@team.aspora.com")) }.isFailure)
        assertTrue(runCatching { StageDesktopSocialSession.prepare(session(email = "person@NIRMAUNI.AC.IN")) }.isFailure)
        assertTrue(runCatching { StageDesktopSocialSession.prepare(session(email = "person@sub.nirmauni.ac.in")) }.isFailure)
        assertTrue(runCatching { StageDesktopSocialSession.prepare(session(email = "person@aspora.com.")) }.isFailure)
        assertTrue(runCatching { StageDesktopSocialSession.prepare(session(email = "person@dept.nirmauni.ac.in.")) }.isFailure)
        assertTrue(runCatching { StageDesktopSocialSession.prepare(session(email = "person@aspora.com.example")) }.isSuccess)
        assertTrue(runCatching { StageDesktopSocialSession.prepare(session(email = "a@@example.com")) }.isFailure)
        for (email in listOf("person@", "@example.com", "person @example.com", "person@example..com", "person..name@example.com", "person@example.com.")) {
            assertFalse("$email must be rejected", stageDesktopEmailAllowed(email))
        }
        assertTrue(runCatching { StageDesktopSocialSession.prepare(session(exp = System.currentTimeMillis() / 1000 - 1)) }.isFailure)
        StageDesktopSocialSession.activate(identity)
        StageDesktopSocialSession.requireActive(identity, offline = false)
        assertTrue(runCatching { StageDesktopSocialSession.requireActive(identity, offline = true) }.isFailure)
        StageDesktopSocialSession.clear()
        assertTrue(runCatching { StageDesktopSocialSession.requireActive(identity, offline = false) }.isFailure)
    }

    @Test fun oauthClientAndFirebaseKeyArePinnedToTheIsolatedProject() {
        assertEquals("199528445062-u2vafno1irk47abm3djluhcjhvovm2dd.apps.googleusercontent.com",
            StageDesktopGoogleAuth.STAGE_GOOGLE_CLIENT_ID)
        assertFalse(stageDesktopFirebaseKeyAllowed("production-key"))
        assertTrue(runCatching { StageDesktopGoogleAuth("production-key", stageOAuthJson()) }.isFailure)
        assertTrue(StageDesktopGoogleAuth.pkceChallenge("A".repeat(43)).matches(Regex("[A-Za-z0-9_-]{43}")))
    }

    @Test fun explicitlySelectedStageOAuthJsonIsPinnedBoundedAndSecretIsOnlyUsedInMemory() {
        val secret = "synthetic-stage-client-secret"
        val config = parseStageDesktopGoogleClientJson(stageOAuthJson(secret = secret))
        assertEquals(StageDesktopGoogleAuth.STAGE_GOOGLE_CLIENT_ID,
            parseStageDesktopGoogleClientJson(stageOAuthJson(authUri = "https://accounts.google.com/o/oauth2/auth")).clientId)
        assertEquals(StageDesktopGoogleAuth.STAGE_GOOGLE_CLIENT_ID, config.clientId)
        assertEquals(StageDesktopSocialSession.STAGE_PROJECT_ID, config.projectId)
        assertFalse(config.toString().contains(secret))
        val request = stageGoogleTokenRequest(config, "synthetic-code", "http://127.0.0.1:1234/callback", "synthetic-verifier")
        val buffer = okio.Buffer()
        request.body!!.writeTo(buffer)
        val form = buffer.readUtf8()
        assertTrue(form.contains("client_secret=synthetic-stage-client-secret"))
        assertTrue(form.contains("client_id=${StageDesktopGoogleAuth.STAGE_GOOGLE_CLIENT_ID}"))
        assertTrue(runCatching { parseStageDesktopGoogleClientJson(stageOAuthJson(clientId = "other.apps.googleusercontent.com")) }.isFailure)
        assertTrue(runCatching { parseStageDesktopGoogleClientJson(stageOAuthJson(projectId = "echo-85da4")) }.isFailure)
        assertTrue(runCatching { parseStageDesktopGoogleClientJson(stageOAuthJson(tokenUri = "http://127.0.0.1/token")) }.isFailure)
        assertTrue(runCatching { parseStageDesktopGoogleClientJson(stageOAuthJson(authUri = "https://accounts.google.com.evil.test/o/oauth2/v2/auth")) }.isFailure)
        assertTrue(runCatching { parseStageDesktopGoogleClientJson(stageOAuthJson(secret = "")) }.isFailure)
        assertTrue(runCatching { parseStageDesktopGoogleClientJson(" ".repeat(65 * 1024)) }.isFailure)
    }

    private fun stageOAuthJson(
        secret: String = "synthetic-stage-client-secret",
        clientId: String = StageDesktopGoogleAuth.STAGE_GOOGLE_CLIENT_ID,
        projectId: String = StageDesktopSocialSession.STAGE_PROJECT_ID,
        authUri: String = "https://accounts.google.com/o/oauth2/v2/auth",
        tokenUri: String = "https://oauth2.googleapis.com/token",
    ) = JSONObject().put("installed", JSONObject().put("client_id", clientId).put("project_id", projectId)
        .put("client_secret", secret).put("auth_uri", authUri).put("token_uri", tokenUri)).toString()

    @Test fun oauthJsonResponseReadsOnlyWithinConfiguredLimit() {
        val request = okhttp3.Request.Builder().url("https://example.test").build()
        val valid = okhttp3.Response.Builder().request(request).protocol(okhttp3.Protocol.HTTP_1_1).code(200)
            .message("OK").body("{\"ok\":true}".toResponseBody()).build()
        assertTrue(readStageGoogleJson(valid).getBoolean("ok"))

        val oversized = okhttp3.Response.Builder().request(request).protocol(okhttp3.Protocol.HTTP_1_1).code(200)
            .message("OK").body(ByteArray(StageDesktopGoogleAuth.MAX_RESPONSE + 1).toResponseBody()).build()
        assertTrue(runCatching { readStageGoogleJson(oversized) }.isFailure)
    }

    @Test fun cancellingStageGoogleRequestCancelsOkHttpCallWithoutNetwork() = runBlocking {
        val enteredInterceptor = CountDownLatch(1)
        val cancelledCallSeen = CountDownLatch(1)
        val http = okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
            val call = chain.call()
            enteredInterceptor.countDown()
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (!call.isCanceled() && System.nanoTime() < deadline) Thread.sleep(5)
            if (call.isCanceled()) cancelledCallSeen.countDown()
            throw IOException("synthetic interceptor ended without proceeding")
        }.build()
        val request = okhttp3.Request.Builder().url("https://not-contacted.invalid/").build()
        val job = launch(Dispatchers.Default) { executeStageGoogleJson(http, request) }
        try {
            assertTrue("request reached the local interceptor", enteredInterceptor.await(2, TimeUnit.SECONDS))
            job.cancelAndJoin()
            assertTrue("coroutine cancellation called OkHttp Call.cancel", cancelledCallSeen.await(2, TimeUnit.SECONDS))
        } finally {
            job.cancel()
            http.dispatcher.executorService.shutdownNow()
        }
    }

    @Test fun oauthCallbackRejectsWrongStateAndDuplicateCodeWithoutNetwork() {
        val gate = StageOAuthCallbackGate("expected-state", "/callback")
        fun accept(query: String) = gate.accept("GET", "/callback", "127.0.0.1:12345", true, query, "127.0.0.1:12345")

        val wrongState = accept("state=wrong&code=bad")
        assertEquals(400, wrongState.status)
        assertFalse(wrongState.failAwait)
        assertEquals("auth-code", accept("state=expected-state&code=auth-code").code)
        val replay = accept("state=expected-state&code=second-code")
        assertEquals(400, replay.status)
        assertTrue(replay.failAwait)

        for (ambiguousQuery in listOf(
            "state=expected-state&code=first&code=second",
            "state=expected-state&%63ode=first&code=second",
            "state=wrong&state=expected-state&code=auth-code",
        )) {
            val ambiguousGate = StageOAuthCallbackGate("expected-state", "/callback")
            val ambiguous = ambiguousGate.accept("GET", "/callback", "127.0.0.1:12345", true,
                ambiguousQuery, "127.0.0.1:12345")
            assertEquals(400, ambiguous.status)
            assertNull(ambiguous.code)
            assertFalse(ambiguous.failAwait)
            assertEquals("auth-code", ambiguousGate.accept("GET", "/callback", "127.0.0.1:12345", true,
                "state=expected-state&code=auth-code", "127.0.0.1:12345").code)
        }

        val badHostGate = StageOAuthCallbackGate("expected-state", "/callback")
        val badHost = badHostGate.accept("GET", "/callback", "127.0.0.1:wrong-port", true,
            "state=expected-state&code=x", "127.0.0.1:12345")
        assertFalse(badHost.failAwait)
        assertEquals("x", badHostGate.accept("GET", "/callback", "127.0.0.1:12345", true,
            "state=expected-state&code=x", "127.0.0.1:12345").code)

        val badPathGate = StageOAuthCallbackGate("expected-state", "/callback")
        val badPath = badPathGate.accept("GET", "/wrong-path", "127.0.0.1:12345", true,
            "state=expected-state&code=x", "127.0.0.1:12345")
        assertFalse(badPath.failAwait)
        assertEquals("x", badPathGate.accept("GET", "/callback", "127.0.0.1:12345", true,
            "state=expected-state&code=x", "127.0.0.1:12345").code)
        assertEquals(404, gate.accept("POST", "/callback", "127.0.0.1:12345", true, "state=expected-state&code=x", "127.0.0.1:12345").status)
        assertEquals(404, gate.accept("GET", "/wrong-path", "127.0.0.1:12345", true, "state=expected-state&code=x", "127.0.0.1:12345").status)
        assertEquals(404, gate.accept("GET", "/callback", "127.0.0.1:wrong-port", true, "state=expected-state&code=x", "127.0.0.1:12345").status)
        assertEquals(404, gate.accept("GET", "/callback", "127.0.0.1:12345", false, "state=expected-state&code=x", "127.0.0.1:12345").status)
        val oversized = gate.accept("GET", "/callback", "127.0.0.1:12345", true, "x".repeat(8_193), "127.0.0.1:12345")
        assertEquals(400, oversized.status)
        assertTrue(oversized.failAwait)
        val tooManyParameters = gate.accept("GET", "/callback", "127.0.0.1:12345", true,
            "state=expected-state&code=auth-code&x=1&x=2&x=3&x=4&x=5&x=6&x=7", "127.0.0.1:12345")
        assertEquals(400, tooManyParameters.status)
        assertTrue(tooManyParameters.failAwait)
    }

    @Test fun oauthCallbackCleanupStopsServerExecutorAndPendingResult() {
        val address = InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0)
        val server = HttpServer.create(address, 0)
        val port = server.address.port
        val executor = Executors.newSingleThreadExecutor()
        server.executor = executor
        server.start()
        val pending = CompletableDeferred<String>()

        closeStageOAuthCallback(server, executor, pending)

        assertTrue(executor.isTerminated)
        assertTrue(pending.isCancelled)
        val rebound = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 0)
        rebound.stop(0)
    }
}
