package de.nextinternet.kitsch.data.auth

import android.net.Uri
import de.nextinternet.kitsch.BuildConfig
import de.nextinternet.kitsch.core.network.runItchApiCatching
import de.nextinternet.kitsch.data.api.ItchApiService
import de.nextinternet.kitsch.data.api.ItchUserDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton

sealed interface OAuthCallbackResult {
    data object Success : OAuthCallbackResult
    data class Error(val message: String) : OAuthCallbackResult
}

@Singleton
class AuthRepository @Inject constructor(
    private val tokenStore: EncryptedAuthTokenStore,
    private val apiService: ItchApiService,
    private val okHttpClient: OkHttpClient
) {
    val tokensFlow: Flow<AuthTokens> = tokenStore.tokensFlow

    private val _lastAuthError = MutableStateFlow<String?>(null)
    val lastAuthError: StateFlow<String?> = _lastAuthError.asStateFlow()

    suspend fun createOAuthAuthorizationUrl(): String {
        _lastAuthError.value = null
        val session = PkceGenerator.generateSession()
        tokenStore.savePendingPkce(state = session.state, codeVerifier = session.codeVerifier)
        return PkceGenerator.buildAuthorizeUrl(
            clientId = BuildConfig.ITCH_OAUTH_CLIENT_ID,
            redirectUri = BuildConfig.ITCH_OAUTH_REDIRECT_URI,
            session = session
        )
    }

    suspend fun handleOAuthCallback(uri: Uri): OAuthCallbackResult {
        val error = uri.getQueryParameter("error")
        if (!error.isNullOrBlank()) {
            tokenStore.clearPendingPkce()
            val message = if (error == "access_denied") {
                "Sign-in was cancelled on itch.io."
            } else {
                uri.getQueryParameter("error_description") ?: "Authentication failed ($error)."
            }
            _lastAuthError.value = message
            return OAuthCallbackResult.Error(message)
        }

        val code = uri.getQueryParameter("code")
        val returnedState = uri.getQueryParameter("state")
        val stored = tokenStore.getTokens()

        if (code.isNullOrBlank() || returnedState.isNullOrBlank()) {
            val message = "Invalid OAuth callback: missing authorization code or state."
            _lastAuthError.value = message
            return OAuthCallbackResult.Error(message)
        }

        if (stored.pendingState == null || stored.pendingState != returnedState || stored.pendingCodeVerifier.isNullOrBlank()) {
            tokenStore.clearPendingPkce()
            val message = "OAuth state mismatch. Please try signing in again."
            _lastAuthError.value = message
            return OAuthCallbackResult.Error(message)
        }

        return try {
            val response = apiService.exchangeOAuthToken(
                clientId = BuildConfig.ITCH_OAUTH_CLIENT_ID,
                redirectUri = BuildConfig.ITCH_OAUTH_REDIRECT_URI,
                code = code,
                codeVerifier = stored.pendingCodeVerifier
            )
            if (response.accessToken.isBlank()) {
                val errMsg = response.errors?.joinToString(", ") ?: "Empty access token returned."
                tokenStore.clearPendingPkce()
                _lastAuthError.value = errMsg
                OAuthCallbackResult.Error(errMsg)
            } else {
                tokenStore.saveTokens(
                    accessToken = response.accessToken,
                    refreshToken = response.refreshToken,
                    tokenType = response.tokenType.ifBlank { "Bearer" },
                    scope = response.scope
                )
                _lastAuthError.value = null
                OAuthCallbackResult.Success
            }
        } catch (e: Exception) {
            tokenStore.clearPendingPkce()
            val msg = e.message ?: "Failed to exchange OAuth token."
            _lastAuthError.value = msg
            OAuthCallbackResult.Error(msg)
        }
    }

    suspend fun savePersonalApiKey(apiKey: String): Result<ItchUserDto> {
        val trimmed = apiKey.trim()
        if (trimmed.isBlank()) {
            return Result.failure(IllegalArgumentException("API key cannot be empty"))
        }
        tokenStore.saveTokens(accessToken = trimmed, scope = "api_key")
        return fetchProfile().onFailure {
            tokenStore.clearAll()
        }
    }

    suspend fun fetchProfile(): Result<ItchUserDto> = runItchApiCatching {
        val response = apiService.getProfile()
        val user = response.user ?: error(response.errors?.joinToString(", ") ?: "Unable to load itch.io profile")
        if (user.resolvedAvatarUrl.isNullOrBlank() && user.username.isNotBlank()) {
            val fallbackAvatar = fetchDefaultProfileAvatarUrl(user.username)
            if (!fallbackAvatar.isNullOrBlank()) {
                user.copy(coverUrl = fallbackAvatar)
            } else {
                user
            }
        } else {
            user
        }
    }

    /**
     * When a user has not uploaded a custom avatar, itch.io's `/profile` API omits `cover_url`
     * even though the web profile renders their assigned default creature avatar (`img.avatar`).
     */
    private suspend fun fetchDefaultProfileAvatarUrl(username: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val encoded = URLEncoder.encode(username, Charsets.UTF_8.name())
            val profileUrl = "https://itch.io/profile/$encoded"
            val request = Request.Builder()
                .url(profileUrl)
                .header("Accept", "text/html,application/xhtml+xml")
                .build()
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@runCatching null
                val html = response.body.string()
                val doc = Jsoup.parse(html, "https://itch.io")
                doc.selectFirst("img.avatar")?.absUrl("src")?.takeIf { it.isNotBlank() }
            }
        }.getOrNull()
    }

    suspend fun signOut() {
        _lastAuthError.value = null
        tokenStore.clearAll()
    }

    fun clearError() {
        _lastAuthError.value = null
    }
}
