package de.nextinternet.kitsch.data.auth

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PkceGeneratorTest {

    @Test
    fun `computeS256Challenge matches RFC 7636 test vector`() {
        // RFC 7636 Appendix B test vector
        val verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
        val expectedChallenge = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"
        assertEquals(expectedChallenge, PkceGenerator.computeS256Challenge(verifier))
    }

    @Test
    fun `generateSession creates unique url-safe verifier, challenge, and state`() {
        val s1 = PkceGenerator.generateSession()
        val s2 = PkceGenerator.generateSession()

        assertTrue(s1.codeVerifier.length in 43..128)
        assertFalse(s1.codeVerifier.contains("="))
        assertFalse(s1.codeChallenge.contains("="))
        assertFalse(s1.state.contains("="))
        assertNotEquals(s1.codeVerifier, s2.codeVerifier)
        assertNotEquals(s1.state, s2.state)
        assertEquals(PkceGenerator.computeS256Challenge(s1.codeVerifier), s1.codeChallenge)
    }

    @Test
    fun `buildAuthorizeUrl includes required OAuth 2 PKCE parameters`() {
        val session = PkceGenerator.generateSession()
        val url = PkceGenerator.buildAuthorizeUrl(
            clientId = "test-client",
            redirectUri = "kitsch://oauth/callback",
            session = session
        )

        assertTrue(url.startsWith("https://itch.io/user/oauth?"))
        assertTrue(url.contains("response_type=code"))
        assertTrue(url.contains("client_id=test-client"))
        assertTrue(url.contains("code_challenge=${session.codeChallenge}"))
        assertTrue(url.contains("code_challenge_method=S256"))
        assertTrue(url.contains("state=${session.state}"))
        assertTrue(url.contains("profile%3Ame"))
        assertTrue(url.contains("game%3Aview%3Auploads"))
        assertFalse(url.contains("collection%3Aview"))
    }

    @Test
    fun `AuthTokens serializes and deserializes round-trip`() {
        val json = Json { ignoreUnknownKeys = true }
        val original = AuthTokens(
            accessToken = "tok_12345",
            refreshToken = "ref_67890",
            tokenType = "Bearer",
            scope = PkceGenerator.OAUTH_SCOPES,
            obtainedAtMillis = 1700000000000L,
            pendingState = "st_abc",
            pendingCodeVerifier = "ver_xyz"
        )
        val encoded = json.encodeToString(AuthTokens.serializer(), original)
        val decoded = json.decodeFromString(AuthTokens.serializer(), encoded)
        assertEquals(original, decoded)
        assertTrue(decoded.isAuthenticated)
        assertFalse(AuthTokens().isAuthenticated)
    }
}
