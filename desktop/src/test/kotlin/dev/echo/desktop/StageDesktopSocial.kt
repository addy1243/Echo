package dev.echo.desktop

import com.sun.net.httpserver.HttpServer
import dev.echo.data.firebase.FirebaseAuthRest
import dev.echo.data.firebase.FirebaseConfig
import dev.echo.data.firebase.FirebaseSession
import java.awt.Desktop
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Windows Stage identity. The ID token is kept only in this process and never appears in toString(). */
internal class StageDesktopSocialIdentity(val uid: String, val email: String, val idToken: String, val expiresAt: Long) {
    override fun toString() = "StageDesktopSocialIdentity(redacted)"
}

internal object StageDesktopSocialSession {
    private var active: StageDesktopSocialIdentity? = null

    @Synchronized fun prepare(session: FirebaseSession): StageDesktopSocialIdentity {
        require(stageDesktopEmailAllowed(session.email)) { "That account is not permitted for this Stage test." }
        val parts = session.idToken.split('.')
        require(parts.size == 3 && session.idToken.length <= 16_384) { "Stage account must be signed in again." }
        val claims = JSONObject(String(Base64.getUrlDecoder().decode(parts[1]), Charsets.UTF_8))
        val exp = claims.optLong("exp") * 1000
        require(claims.optString("aud") == STAGE_PROJECT_ID &&
            claims.optString("iss") == "https://securetoken.google.com/$STAGE_PROJECT_ID" &&
            claims.optString("sub") == session.uid && exp > System.currentTimeMillis() &&
            session.expiresAt > System.currentTimeMillis()) { "Stage account must be signed in again." }
        return StageDesktopSocialIdentity(session.uid, session.email, session.idToken, minOf(exp, session.expiresAt))
    }

    @Synchronized fun activate(identity: StageDesktopSocialIdentity) {
        require(identity.expiresAt > System.currentTimeMillis() && stageDesktopEmailAllowed(identity.email))
        active = identity
    }

    @Synchronized fun clear() { active = null }

    @Synchronized fun requireActive(expected: StageDesktopSocialIdentity, offline: Boolean) {
        check(!offline && active === expected && expected.expiresAt > System.currentTimeMillis()) {
            "Stage account changed, expired, or Offline mode is enabled."
        }
    }

    const val STAGE_PROJECT_ID = "echo-social-test-261113"
}

internal fun stageDesktopEmailAllowed(email: String): Boolean {
    if (email.length !in 3..320 || email != email.trim() || email.any(Char::isWhitespace) || email.count { it == '@' } != 1) return false
    val local = email.substringBefore('@')
    val domain = email.substringAfter('@').lowercase()
    if (local.isEmpty() || local.startsWith('.') || local.endsWith('.') || ".." in local ||
        !local.matches(Regex("""[A-Za-z0-9.!#${'$'}%&'*+/=?^_`{|}~-]+"""))) return false
    val labels = domain.split('.')
    if (labels.size < 2 || labels.any { it.isEmpty() || it.length > 63 ||
            !it.matches(Regex("[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?")) }) return false
    return !domain.endsWithProtectedEmailDomain("aspora.com") && !domain.endsWithProtectedEmailDomain("nirmauni.ac.in")
}

private fun String.endsWithProtectedEmailDomain(protectedDomain: String) = this == protectedDomain || endsWith(".$protectedDomain")

/** A separately implemented browser OAuth flow. It neither reads nor writes production account state. */
internal class StageDesktopGoogleAuth(
    private val firebaseApiKey: String,
    selectedClientJson: String,
    private val browse: (URI) -> Unit = { uri ->
        check(Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE))
        Desktop.getDesktop().browse(uri)
    },
    private val http: OkHttpClient = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).connectTimeout(15, TimeUnit.SECONDS).callTimeout(30, TimeUnit.SECONDS).build(),
) {
    private val googleClient = parseStageDesktopGoogleClientJson(selectedClientJson)
    init { require(stageDesktopFirebaseKeyAllowed(firebaseApiKey)) { "Isolated Stage Firebase configuration is unavailable." } }

    suspend fun signIn(): FirebaseSession {
        val verifier = randomValue()
        val state = randomValue()
        val callbackPath = "/echo-stage-${randomValue()}"
        val result = CompletableDeferred<String>()
        val callback = StageOAuthCallbackGate(state, callbackPath)
        val executor = Executors.newSingleThreadExecutor { Thread(it, "Echo Stage OAuth callback").apply { isDaemon = true } }
        val server = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 2)
        val authority = "127.0.0.1:${server.address.port}"
        val redirect = "http://$authority$callbackPath"
        server.executor = executor
        server.createContext(callbackPath) { exchange ->
            try {
                val decision = callback.accept(
                    exchange.requestMethod, exchange.requestURI.rawPath, exchange.requestHeaders.getFirst("Host"),
                    exchange.remoteAddress.address.isLoopbackAddress, exchange.requestURI.rawQuery.orEmpty(), authority,
                )
                if (decision.code == null) {
                    if (decision.failAwait) result.completeExceptionally(IllegalStateException("Google authorization response was invalid."))
                    exchange.sendResponseHeaders(decision.status, -1)
                } else {
                    val page = "Echo received your response. You can close this tab and return to Echo."
                    exchange.responseHeaders.set("Content-Type", "text/plain; charset=utf-8")
                    exchange.responseHeaders.set("Cache-Control", "no-store")
                    exchange.responseHeaders.set("Referrer-Policy", "no-referrer")
                    exchange.sendResponseHeaders(200, page.toByteArray().size.toLong())
                    exchange.responseBody.use { it.write(page.toByteArray()) }
                    result.complete(decision.code)
                }
            } catch (_: Exception) { runCatching { exchange.sendResponseHeaders(400, -1) } }
            finally { exchange.close() }
        }
        try {
            server.start()
            val url = AUTH_URL.toHttpUrl().newBuilder().addQueryParameter("client_id", googleClient.clientId)
                .addQueryParameter("redirect_uri", redirect).addQueryParameter("response_type", "code")
                .addQueryParameter("scope", "openid email").addQueryParameter("state", state)
                .addQueryParameter("code_challenge", pkceChallenge(verifier)).addQueryParameter("code_challenge_method", "S256")
                .addQueryParameter("access_type", "online").addQueryParameter("prompt", "select_account").build()
            withContext(Dispatchers.IO) { browse(url.toUri()) }
            val code = withTimeout(180_000) { result.await() }
            val tokenRequest = stageGoogleTokenRequest(googleClient, code, redirect, verifier)
            val tokens = executeJson(tokenRequest)
            val accessToken = tokens.getString("access_token")
            require(accessToken.length in 1..16_384)
            val googleProfile = executeJson(Request.Builder().url("https://openidconnect.googleapis.com/v1/userinfo")
                .header("Authorization", "Bearer $accessToken").get().build())
            val email = googleProfile.getString("email")
            require(googleProfile.optBoolean("email_verified") && stageDesktopEmailAllowed(email)) {
                "That account is not permitted for this Stage test."
            }
            return FirebaseAuthRest(FirebaseConfig(StageDesktopSocialSession.STAGE_PROJECT_ID, firebaseApiKey), http)
                .signInGoogle(accessToken, email)
        } finally {
            closeStageOAuthCallback(server, executor, result)
        }
    }

    private suspend fun executeJson(request: Request): JSONObject = executeStageGoogleJson(http, request)

    companion object {
        const val STAGE_GOOGLE_CLIENT_ID = "199528445062-u2vafno1irk47abm3djluhcjhvovm2dd.apps.googleusercontent.com"
        private const val AUTH_URL = "https://accounts.google.com/o/oauth2/v2/auth"
        private const val TOKEN_URL = "https://oauth2.googleapis.com/token"
        internal const val MAX_RESPONSE = 65_536
        private fun randomValue(): String = ByteArray(32).also { SecureRandom().nextBytes(it) }
            .let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }
        internal fun pkceChallenge(verifier: String): String {
            require(verifier.matches(Regex("[A-Za-z0-9._~-]{43,128}")))
            return Base64.getUrlEncoder().withoutPadding().encodeToString(
                MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))
        }
    }
}

internal suspend fun executeStageGoogleJson(http: OkHttpClient, request: Request): JSONObject = suspendCancellableCoroutine { continuation ->
    val call = http.newCall(request)
    continuation.invokeOnCancellation { call.cancel() }
    call.enqueue(object : okhttp3.Callback {
        override fun onFailure(call: okhttp3.Call, error: java.io.IOException) {
            continuation.resumeWithException(error)
        }

        override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
            try {
                val json = response.use {
                    require(it.isSuccessful) { "Google authorization failed (HTTP ${it.code})." }
                    readStageGoogleJson(it)
                }
                continuation.resume(json)
            } catch (error: Exception) {
                continuation.resumeWithException(error)
            }
        }
    })
}

/** Explicit Stage-only config parser. The selected JSON and secret remain in memory and are never persisted. */
internal class StageDesktopGoogleClientConfiguration(val clientId: String, val projectId: String, val secret: String) {
    override fun toString() = "StageDesktopGoogleClientConfiguration(redacted)"
}

internal fun parseStageDesktopGoogleClientJson(json: String): StageDesktopGoogleClientConfiguration {
    require(json.length <= 64 * 1024) { "Desktop OAuth configuration is too large" }
    val installed = JSONObject(json).getJSONObject("installed")
    val clientId = installed.getString("client_id")
    val projectId = installed.getString("project_id")
    require(clientId == StageDesktopGoogleAuth.STAGE_GOOGLE_CLIENT_ID &&
        projectId == StageDesktopSocialSession.STAGE_PROJECT_ID) {
        "Choose the owner-confirmed Stage Desktop OAuth configuration."
    }
    require(installed.optString("auth_uri", "https://accounts.google.com/o/oauth2/v2/auth").let {
        it == "https://accounts.google.com/o/oauth2/v2/auth" || it == "https://accounts.google.com/o/oauth2/auth"
    } &&
        installed.optString("token_uri", "https://oauth2.googleapis.com/token") ==
        "https://oauth2.googleapis.com/token") { "Unsupported OAuth endpoints" }
    val secret = installed.getString("client_secret")
    require(secret.length in 1..4096 && secret.none(Char::isISOControl)) { "Invalid Desktop OAuth configuration" }
    return StageDesktopGoogleClientConfiguration(clientId, projectId, secret)
}

internal fun stageGoogleTokenRequest(
    client: StageDesktopGoogleClientConfiguration,
    code: String,
    redirect: String,
    verifier: String,
): Request = Request.Builder().url("https://oauth2.googleapis.com/token").post(FormBody.Builder()
    .add("client_id", client.clientId).add("client_secret", client.secret)
    .add("grant_type", "authorization_code").add("code", code)
    .add("redirect_uri", redirect).add("code_verifier", verifier).build()).build()

internal data class StageOAuthCallbackDecision(val status: Int, val code: String? = null, val failAwait: Boolean = false)

/** Pure callback validation keeps wrong-state and replay handling testable without contacting an OAuth server. */
internal class StageOAuthCallbackGate(private val expectedState: String, private val callbackPath: String) {
    private val consumed = AtomicBoolean(false)

    fun accept(method: String, path: String, host: String?, loopback: Boolean, rawQuery: String, authority: String): StageOAuthCallbackDecision {
        if (method != "GET" || path != callbackPath || host != authority || !loopback) return StageOAuthCallbackDecision(404)
        if (rawQuery.length > MAX_QUERY_LENGTH || rawQuery.count { it == '&' } >= MAX_QUERY_PARAMETERS) {
            return StageOAuthCallbackDecision(400, failAwait = true)
        }
        val query = runCatching {
            rawQuery.split('&').map { entry ->
                val separator = entry.indexOf('=')
                val name = if (separator < 0) entry else entry.substring(0, separator)
                val value = if (separator < 0) "" else entry.substring(separator + 1)
                java.net.URLDecoder.decode(name, Charsets.UTF_8.name()) to value
            }
        }.getOrElse { return StageOAuthCallbackDecision(400) }
        val stateValues = query.filter { it.first == "state" }.map { it.second }
        val codeValues = query.filter { it.first == "code" }.map { it.second }
        // Reject ambiguity without letting an unrelated localhost request cancel the real browser flow.
        if (stateValues.size != 1 || codeValues.size > 1) return StageOAuthCallbackDecision(400)
        val state = runCatching { java.net.URLDecoder.decode(stateValues.single(), Charsets.UTF_8.name()) }.getOrNull()
        val encodedCode = codeValues.singleOrNull()?.takeIf { it.length in 1..4096 }
        val code = runCatching { encodedCode?.let { java.net.URLDecoder.decode(it, Charsets.UTF_8.name()) } }.getOrNull()
        if (state != expectedState) return StageOAuthCallbackDecision(400)
        if (code.isNullOrEmpty() || !consumed.compareAndSet(false, true)) {
            return StageOAuthCallbackDecision(400, failAwait = true)
        }
        return StageOAuthCallbackDecision(200, code)
    }

    private companion object {
        const val MAX_QUERY_LENGTH = 8_192
        const val MAX_QUERY_PARAMETERS = 8
    }
}

internal fun closeStageOAuthCallback(server: HttpServer, executor: java.util.concurrent.ExecutorService, result: CompletableDeferred<String>) {
    try { server.stop(0) } finally {
        executor.shutdownNow()
        result.cancel()
    }
}

internal fun readStageGoogleJson(response: okhttp3.Response): JSONObject {
    val bytes = response.body?.byteStream()?.readNBytes(StageDesktopGoogleAuth.MAX_RESPONSE + 1) ?: byteArrayOf()
    require(bytes.size <= StageDesktopGoogleAuth.MAX_RESPONSE) { "Google authorization response was too large." }
    return JSONObject(String(bytes, Charsets.UTF_8))
}

internal fun stageDesktopFirebaseKeyAllowed(key: String): Boolean {
    if (!key.matches(Regex("[A-Za-z0-9_-]{20,200}"))) return false
    val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it.toInt() and 0xff) } ==
        "b5434442ca56632b84970a8e53ec3ccf418302bde0735b9ed677f8c310a39521"
}
