package de.nextinternet.kitsch.data.auth

import kotlinx.serialization.Serializable

@Serializable
data class AuthTokens(
    val accessToken: String = "",
    val refreshToken: String? = null,
    val tokenType: String = "Bearer",
    val scope: String = "",
    val obtainedAtMillis: Long = 0L,
    val pendingState: String? = null,
    val pendingCodeVerifier: String? = null
) {
    val isAuthenticated: Boolean
        get() = accessToken.isNotBlank()
}
