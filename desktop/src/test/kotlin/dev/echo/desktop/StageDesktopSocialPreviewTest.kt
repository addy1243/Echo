package dev.echo.desktop

import dev.echo.data.firebase.FirebaseSession
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StageDesktopSocialPreviewTest {
    @After fun clearSession() = StageDesktopSocialMockSession.clear()

    @Test fun mockSessionRejectsOfflineSwitchAndClearedAccounts() {
        StageDesktopSocialMockSession.activate("stage-alice")
        val session = StageDesktopSocialMockSession.requireActive("stage-alice", offline = false)
        assertEquals("stage-alice", session.uid)
        assertEquals("synthetic-stage-alice", session.idToken)
        assertTrue(runCatching { StageDesktopSocialMockSession.requireActive("stage-alice", offline = true) }.isFailure)
        assertTrue(runCatching { StageDesktopSocialMockSession.requireActive("stage-bob", offline = false) }.isFailure)

        StageDesktopSocialMockSession.activate("stage-bob")
        assertTrue(runCatching { StageDesktopSocialMockSession.requireActive("stage-alice", offline = false) }.isFailure)
        assertEquals("stage-bob", StageDesktopSocialMockSession.requireActive("stage-bob", offline = false).uid)
        StageDesktopSocialMockSession.clear()
        assertTrue(runCatching { StageDesktopSocialMockSession.requireActive("stage-bob", offline = false) }.isFailure)
    }

    @Test fun sharedSocialApiUsesOnlyInMemorySyntheticProfileData() = runBlocking {
        val api = StageInMemorySocialApi()
        val session = FirebaseSession("stage-alice", "stage-alice@invalid", "synthetic-stage-alice", "synthetic-refresh", Long.MAX_VALUE)

        val emptyProfile = api.request(session, "GET", "/v1/me")
        assertFalse(emptyProfile.optBoolean("setupComplete"))
        val created = api.request(session, "PUT", "/v1/me", JSONObject()
            .put("username", "alice_stage").put("displayName", "Stage Alice")
            .put("onlineVisible", true).put("currentSongVisible", true).put("setupEpoch", 1))
        assertTrue(created.getBoolean("setupComplete"))
        assertTrue(created.getBoolean("onlineVisible"))
        assertTrue(created.getBoolean("currentSongVisible"))
        assertEquals("alice_stage", api.request(session, "GET", "/v1/me").getString("username"))
        assertEquals(0, api.request(session, "GET", "/v1/friends").getJSONArray("items").length())
        assertFalse(api.toString().contains(session.idToken))

        val nonSynthetic = session.copy(idToken = "real-looking-token")
        assertTrue(runCatching { api.request(nonSynthetic, "GET", "/v1/me") }.isFailure)
        api.request(session, "DELETE", "/v1/me/social")
        assertFalse(api.request(session, "GET", "/v1/me").optBoolean("setupComplete"))
    }
}
