package de.nextinternet.kitsch.core.network

import de.nextinternet.kitsch.data.auth.EncryptedAuthTokenStore
import okhttp3.Interceptor
import okhttp3.Response
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AuthHeaderInterceptor @Inject constructor(
    private val tokenStore: EncryptedAuthTokenStore
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val host = original.url.host
        val path = original.url.encodedPath

        // Only attach Bearer auth to api.itch.io endpoints other than /oauth/token and /wharf/latest
        if (host != "api.itch.io" || path.startsWith("/oauth/token") || path.startsWith("/wharf/latest")) {
            return chain.proceed(original)
        }

        val token = tokenStore.currentTokens.value.accessToken
        if (token.isBlank()) {
            return chain.proceed(original)
        }

        val authenticated = original.newBuilder()
            .header("Authorization", "Bearer $token")
            .build()
        return chain.proceed(authenticated)
    }
}
