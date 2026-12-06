package dev.echo.desktop

import org.junit.Assert.assertThrows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.json.JSONArray
import dev.echo.data.firebase.FirebaseSession
import kotlinx.coroutines.runBlocking

class DesktopSocialTest {
    @Test fun productionEndpointStaysDisabledAndOpaqueRelationshipVersionsAreRetainedFailClosed() {
        assertFalse(DesktopSocialClient().enabled)
        val token = "actor-revision:target-revision"
        val people = DesktopSocialClient.users(JSONArray("""[{"userId":"u1","username":"friend","displayName":"Friend","relationshipVersion":"$token"},{"userId":"u2","relationshipVersion":7},{"userId":"u3"},{"userId":"u4","relationshipVersion":"${"x".repeat(257)}"}]"""), "relationshipVersion")
        assertEquals(token, people[0].version)
        assertEquals(null, people[1].version)
        assertEquals(null, people[2].version)
        assertEquals(null, people[3].version)
    }

    @Test fun inviteLinkMustMatchApprovedHostAndTokenComesFromFragment() {
        val client = DesktopSocialClient("https://api.example.test", "https://friends.example.test/open")
        val token = "A".repeat(43)
        assertEquals(token, client.validateInviteLink("https://friends.example.test/open#token=$token"))
        assertThrows(IllegalArgumentException::class.java) {
            client.validateInviteLink("https://attacker.example/open#token=$token")
        }
        assertThrows(IllegalArgumentException::class.java) {
            client.validateInviteLink("https://friends.example.test/open?token=$token")
        }
    }

    @Test fun stageFixtureRejectsRealCredentialsBeforeAnyNetworkRequest() {
        val stage = DesktopSocialClient.stageFixture()
        val realLike = FirebaseSession("uid", "user@example.test", "real-token", "refresh-token", Long.MAX_VALUE)
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { stage.request(realLike, "GET", "/v1/me") }
        }
        assertThrows(IllegalArgumentException::class.java) {
            DesktopSocialClient("http://127.0.0.1:18798", "https://stage.echo.invalid/invite", stageFixture = true)
        }
    }

    @Test fun injectedStageSessionIsValidatedBeforeEveryApiRequest() = runBlocking {
        var requests = 0
        val api = object : DesktopSocialApi {
            override val enabled = true
            override val inviteEnabled = false
            override fun validateInviteLink(value: String): String = error("unused")
            override suspend fun request(session: FirebaseSession, method: String, path: String, payload: org.json.JSONObject?) =
                org.json.JSONObject().also { requests++ }
        }
        val realToken = FirebaseSession("stage-alice", "stage-alice@invalid", "firebase-id-token", "firebase-refresh-token", Long.MAX_VALUE)
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { requestDesktopSocial(api, realToken, "GET", "/v1/me", injectedStageUid = "stage-alice") }
        }
        assertEquals(0, requests)

        val mismatchedUid = FirebaseSession("stage-bob", "stage-bob@invalid", "synthetic-stage-alice", "synthetic-refresh", Long.MAX_VALUE)
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { requestDesktopSocial(api, mismatchedUid, "GET", "/v1/me", injectedStageUid = "stage-alice") }
        }
        assertEquals(0, requests)

        val synthetic = FirebaseSession("stage-alice", "stage-alice@invalid", "synthetic-stage-alice", "synthetic-refresh", Long.MAX_VALUE)
        requestDesktopSocial(api, synthetic, "GET", "/v1/me", injectedStageUid = "stage-alice")
        assertEquals(1, requests)
        val syntheticBob = FirebaseSession("stage-bob", "stage-bob@invalid", "synthetic-stage-bob", "synthetic-refresh", Long.MAX_VALUE)
        requestDesktopSocial(api, syntheticBob, "GET", "/v1/me", injectedStageUid = "stage-bob")
        assertEquals(2, requests)
    }

    @Test fun endpointRequiresHttpsAndNoEmbeddedCredentialsOrRedirectTargets() {
        DesktopSocialClient("https://social.example.test")
        listOf("http://social.example.test", "https://user@social.example.test", "https://social.example.test/path?to=elsewhere",
            "https://social.example.test/path#fragment").forEach { endpoint ->
            assertThrows(IllegalArgumentException::class.java) { DesktopSocialClient(endpoint) }
        }
    }
}
