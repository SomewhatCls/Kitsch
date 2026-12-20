package de.nextinternet.kitsch.data.auth

import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

data class PkceSession(
    val codeVerifier: String,
    val codeChallenge: String,
    val state: String
)

object PkceGenerator {

    const val OAUTH_AUTHORIZE_URL = "https://itch.io/user/oauth"
    const val OAUTH_SCOPES = "profile:me profile:owned profile:collections collection:view collection:edit game:view:uploads"
    const val CODE_CHALLENGE_METHOD = "S256"

    private val secureRandom = SecureRandom()

    fun generateSession(): PkceSession {
        val verifier = generateRandomUrlSafeString(byteLength = 48)
        val challenge = computeS256Challenge(verifier)
        val state = generateRandomUrlSafeString(byteLength = 24)
        return PkceSession(
            codeVerifier = verifier,
            codeChallenge = challenge,
            state = state
        )
    }

    fun computeS256Challenge(codeVerifier: String): String {
        val bytes = codeVerifier.toByteArray(StandardCharsets.US_ASCII)
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }

    fun buildAuthorizeUrl(
        clientId: String,
        redirectUri: String,
        session: PkceSession,
        scope: String = OAUTH_SCOPES
    ): String {
        val params = linkedMapOf(
            "response_type" to "code",
            "client_id" to clientId,
            "redirect_uri" to redirectUri,
            "scope" to scope,
            "state" to session.state,
            "code_challenge" to session.codeChallenge,
            "code_challenge_method" to CODE_CHALLENGE_METHOD
        )
        val query = params.entries.joinToString("&") { (k, v) ->
            "${encode(k)}=${encode(v)}"
        }
        return "$OAUTH_AUTHORIZE_URL?$query"
    }

    private fun generateRandomUrlSafeString(byteLength: Int): String {
        val bytes = ByteArray(byteLength)
        secureRandom.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name())
            .replace("+", "%20")
}
