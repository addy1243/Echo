package dev.echo.app.account

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SocialStageClientTest {
    @Test fun stageAcceptsOnlySyntheticIdentityAndLoopback() = runBlocking {
        val requests = mutableListOf<okhttp3.Request>()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            requests += chain.request()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("{}".toResponseBody()).build()
        }.build()
        val client = SocialApiClient(http = http)
        client.getMe("stage-alice")
        assertEquals("127.0.0.1", requests.single().url.host)
        assertEquals(18799, requests.single().url.port)
        assertEquals("Bearer stage-alice", requests.single().header("Authorization"))
        assertTrue(runCatching { client.getMe("real-user-token-1234567890") }.isFailure)
        assertTrue(runCatching { SocialApiClient("https://attacker.invalid") }.isFailure)
        assertEquals(1, requests.size)
    }
    @Test fun stageInvitesRequireExactVerifiedHostAndFragment() {
        val client = SocialApiClient()
        val token = "A".repeat(43)
        val base = "https://echo-social-stage-invite-72fd8f44e7d90e62.adarshpachat-personal.workers.dev/invite"
        assertTrue(client.acceptsInviteLink("$base#token=$token"))
        assertTrue(!client.acceptsInviteLink("https://attacker.invalid/invite#token=$token"))
        assertTrue(!client.acceptsInviteLink("$base?token=$token"))
        assertTrue(!client.acceptsInviteLink("$base#token=bad"))
        assertTrue(!client.acceptsInviteLink("$base/extra#token=$token"))
    }
}
