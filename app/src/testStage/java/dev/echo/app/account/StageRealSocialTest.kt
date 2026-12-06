package dev.echo.app.account

import dev.echo.data.firebase.FirebaseSession
import java.util.Base64
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class StageRealSocialTest {
    private val future = System.currentTimeMillis() + 120_000
    private fun session(aud: String = "echo-social-test-261113", sub: String = "test-user", email: String = "person@example.com", exp: Long = future / 1000, expiresAt: Long = future): FirebaseSession {
        val claims = JSONObject().put("aud", aud).put("iss", "https://securetoken.google.com/$aud").put("sub", sub).put("exp", exp)
        val payload = Base64.getUrlEncoder().withoutPadding().encodeToString(claims.toString().toByteArray())
        return FirebaseSession("test-user", email, "header.$payload.signature", "refresh", expiresAt)
    }
    @After fun clean() = StageRealSocial.clear()

    @Test fun stageSessionRequiresTestProjectUidAndAllowedAccount() {
        val identity = StageRealSocial.prepare(session())
        assertEquals("test-user", identity.uid)
        assertFalse(identity.toString().contains(identity.idToken))
        assertTrue(runCatching { StageRealSocial.prepare(session(aud = "another-project")) }.isFailure)
        assertTrue(runCatching { StageRealSocial.prepare(session(sub = "other-user")) }.isFailure)
        assertTrue(runCatching { StageRealSocial.prepare(session(email = "person@aspora.com")) }.isFailure)
        assertTrue(runCatching { StageRealSocial.prepare(session(email = "person@NIRMAUNI.AC.IN")) }.isFailure)
        for (email in listOf("person@team.aspora.com", "person@aspora.com.", "person@dept.nirmauni.ac.in.", "person@@example.com", "person@", "@example.com", "person @example.com", "person@example..com")) {
            assertTrue("$email must be rejected", runCatching { StageRealSocial.prepare(session(email = email)) }.isFailure)
        }
        assertTrue(runCatching { StageRealSocial.prepare(session(email = "person@aspora.com.example")) }.isSuccess)
        assertTrue(runCatching { StageRealSocial.prepare(session(exp = System.currentTimeMillis() / 1000 - 1)) }.isFailure)
        assertTrue(runCatching { StageRealSocial.prepare(session(expiresAt = System.currentTimeMillis() - 1)) }.isFailure)
        assertTrue(runCatching { StageRealSocial.prepare(session().copy(idToken = "not-a-jwt")) }.isFailure)
        StageRealSocial.activate(identity)
        StageRealSocial.requireActive(identity, false)
        assertTrue(runCatching { StageRealSocial.requireActive(identity, true) }.isFailure)
        StageRealSocial.activate(StageRealSocial.prepare(session()))
        assertTrue(runCatching { StageRealSocial.requireActive(identity, false) }.isFailure)
        StageRealSocial.clear()
        assertTrue(runCatching { StageRealSocial.requireActive(identity, false) }.isFailure)
    }

    @Test fun syntheticAndRealTransportsRejectEachOthersTokensAndHosts() = runBlocking {
        val requests = mutableListOf<okhttp3.Request>()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            requests += chain.request()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body("{}".toResponseBody()).build()
        }.build()
        val api = "https://echo-social-stage-api-37b893f6ee144296.adarshpachat-personal.workers.dev"
        val invite = "https://echo-social-stage-invite-72fd8f44e7d90e62.adarshpachat-personal.workers.dev/invite"
        val real = SocialApiClient(apiBaseUrlForTest = api, inviteBaseUrlForTest = invite, http = http, stageReal = true)
        val synthetic = SocialApiClient(http = http)
        val token = session().idToken
        real.getMe(token)
        assertEquals(api, requests.single().url.toString().removeSuffix("/v1/me"))
        assertTrue(requests.single().header("Authorization") == "Bearer $token")
        assertTrue(runCatching { real.getMe("stage-alice") }.isFailure)
        assertTrue(runCatching { synthetic.getMe(token) }.isFailure)
        assertTrue(runCatching { SocialApiClient("https://attacker.invalid", invite, http, stageReal = true) }.isFailure)
        assertEquals(1, requests.size)
    }

    @Test fun inFlightIdentityChangeDiscardsResponse() = runBlocking {
        val identity = StageRealSocial.prepare(session())
        StageRealSocial.activate(identity)
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            StageRealSocial.clear()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body("{}".toResponseBody()).build()
        }.build()
        val api = "https://echo-social-stage-api-37b893f6ee144296.adarshpachat-personal.workers.dev"
        val invite = "https://echo-social-stage-invite-72fd8f44e7d90e62.adarshpachat-personal.workers.dev/invite"
        val client = SocialApiClient(api, invite, http, beforeRequest = { StageRealSocial.requireActive(identity, false) }, stageReal = true)
        assertTrue(runCatching { client.getMe(identity.idToken) }.isFailure)
    }
}
