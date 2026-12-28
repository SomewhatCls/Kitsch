package de.nextinternet.kitsch.core.network

import de.nextinternet.kitsch.BuildConfig
import okhttp3.Interceptor
import okhttp3.Response
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min

@Singleton
class UserAgentAndBackoffInterceptor @Inject constructor() : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request().newBuilder()
            .header("User-Agent", USER_AGENT)
            .build()

        var response = chain.proceed(request)
        var attempt = 0
        while (response.code == 429 && attempt < MAX_RETRIES) {
            val retryAfterSeconds = response.header("Retry-After")?.toLongOrNull()
            val delayMillis = if (retryAfterSeconds != null && retryAfterSeconds > 0) {
                min(retryAfterSeconds * 1000L, MAX_BACKOFF_MS)
            } else {
                min(INITIAL_BACKOFF_MS * (1L shl attempt), MAX_BACKOFF_MS)
            }
            response.close()
            try {
                Thread.sleep(delayMillis)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                break
            }
            attempt++
            response = chain.proceed(request)
        }
        return response
    }

    companion object {
        const val USER_AGENT = "Kitsch-Android/${BuildConfig.VERSION_NAME} (Native itch.io Client; +https://github.com/kitsch-android)"
        private const val MAX_RETRIES = 3
        private const val INITIAL_BACKOFF_MS = 1000L
        private const val MAX_BACKOFF_MS = 16000L
    }
}
