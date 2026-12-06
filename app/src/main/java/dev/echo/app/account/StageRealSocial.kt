package dev.echo.app.account

import dev.echo.app.BuildConfig
import dev.echo.data.firebase.FirebaseSession
import java.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject

/** Process-only Stage social identity; never persisted or passed in an Intent. */
internal class StageRealSocialIdentity(val uid: String, val idToken: String, val expiresAt: Long) {
    override fun toString() = "StageRealSocialIdentity(redacted)"
}

internal object StageRealSocial {
    private val state = MutableStateFlow<StageRealSocialIdentity?>(null)
    val current: StateFlow<StageRealSocialIdentity?> = state
    fun prepare(session: FirebaseSession): StageRealSocialIdentity {
        check(BuildConfig.STAGING && stageTestEmailAllowed(session.email))
        val parts = session.idToken.split('.')
        require(parts.size == 3 && session.idToken.length <= 16_384)
        val claims = JSONObject(String(Base64.getUrlDecoder().decode(parts[1]), Charsets.UTF_8))
        require(claims.optString("aud") == "echo-social-test-261113" &&
            claims.optString("iss") == "https://securetoken.google.com/echo-social-test-261113" &&
            claims.optString("sub") == session.uid && claims.optLong("exp") * 1000 > System.currentTimeMillis() &&
            session.expiresAt > System.currentTimeMillis()) { "Stage account must be signed in again" }
        return StageRealSocialIdentity(session.uid, session.idToken, minOf(session.expiresAt, claims.optLong("exp") * 1000))
    }
    fun activate(identity: StageRealSocialIdentity) {
        check(BuildConfig.STAGING && identity.expiresAt > System.currentTimeMillis())
        state.value = identity
    }
    fun clear() { state.value = null }
    fun requireActive(expected: StageRealSocialIdentity, offline: Boolean) {
        check(BuildConfig.STAGING && !offline && current.value === expected && expected.expiresAt > System.currentTimeMillis()) {
            "Stage account changed, expired, or Offline mode is enabled"
        }
    }
}
