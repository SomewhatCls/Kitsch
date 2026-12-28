package de.nextinternet.kitsch.core.network

import okhttp3.Response
import retrofit2.HttpException
import java.io.IOException

/**
 * Typed HTTP error returned by itch.io (or its CDN/WAF) with a user-facing message.
 * [shouldAbortBatch] is true when retrying subsequent requests in a batch is pointless
 * (e.g. IP ban, expired session, rate limit, or server outage).
 */
open class ItchHttpException(
    val statusCode: Int,
    message: String,
    val shouldAbortBatch: Boolean = false
) : IOException(message)

/**
 * Thrown when itch.io (or its CDN/WAF, e.g. Cloudflare) rejects requests with HTTP 403,
 * most commonly because the user's IP address or VPN exit node is banned/blocked.
 */
class ItchAccessBlockedException(
    statusCode: Int = 403,
    message: String = IP_BLOCKED_MESSAGE
) : ItchHttpException(statusCode = statusCode, message = message, shouldAbortBatch = true) {
    companion object {
        const val IP_BLOCKED_MESSAGE =
            "Access blocked by itch.io (HTTP 403). Your IP or VPN connection may be blocked — try switching servers or disabling your VPN."
    }
}

object ItchHttpErrors {
    private val IP_BLOCK_KEYWORDS = listOf(
        "cloudflare",
        "attention required",
        "access denied",
        "sorry, you have been blocked",
        "you have been blocked",
        "ip has been banned",
        "ip address",
        "banned",
        "captcha",
        "cf-ray"
    )

    fun isIpBlockResponse(
        code: Int,
        contentType: String?,
        bodySnippet: String?,
        cfMitigated: String? = null
    ): Boolean {
        if (code != 403) return false
        if (!cfMitigated.isNullOrBlank()) return true
        val normalizedType = contentType.orEmpty().lowercase()
        // itch.io API permission errors return application/json; Cloudflare / WAF IP bans
        // return HTML, plain text, or an empty body.
        if (!normalizedType.contains("json")) return true
        val normalizedBody = bodySnippet.orEmpty().lowercase()
        return IP_BLOCK_KEYWORDS.any { keyword -> normalizedBody.contains(keyword) }
    }

    fun mapStatusCode(code: Int, fallbackPrefix: String? = null): ItchHttpException? = when (code) {
        401 -> ItchHttpException(
            statusCode = 401,
            message = "Your itch.io session expired (HTTP 401). Please sign out and sign back in.",
            shouldAbortBatch = true
        )
        403 -> ItchAccessBlockedException(statusCode = 403)
        404 -> ItchHttpException(
            statusCode = 404,
            message = "Content not found on itch.io (HTTP 404). It may have been removed or made private.",
            shouldAbortBatch = false
        )
        429 -> ItchHttpException(
            statusCode = 429,
            message = "Too many requests to itch.io (HTTP 429). Please wait a moment and try again.",
            shouldAbortBatch = true
        )
        in 500..599 -> ItchHttpException(
            statusCode = code,
            message = "itch.io is temporarily unavailable (HTTP $code). Please try again later.",
            shouldAbortBatch = true
        )
        else -> fallbackPrefix?.let {
            ItchHttpException(statusCode = code, message = "$it (HTTP $code)")
        }
    }

    fun mapOkHttpResponseError(response: Response, fallbackPrefix: String): Throwable {
        return mapStatusCode(response.code, fallbackPrefix)
            ?: IllegalStateException("$fallbackPrefix (HTTP ${response.code})")
    }

    fun mapRetrofitHttpException(
        exception: HttpException,
        permission403Message: String? = null
    ): Throwable {
        val code = exception.code()
        if (code == 403) {
            val rawResponse = exception.response()?.raw()
            val contentType = rawResponse?.header("Content-Type")
            val cfMitigated = rawResponse?.header("cf-mitigated")
            val bodySnippet = runCatching {
                exception.response()?.errorBody()?.string()?.take(2048)
            }.getOrNull()

            return if (isIpBlockResponse(403, contentType, bodySnippet, cfMitigated)) {
                ItchAccessBlockedException(statusCode = 403)
            } else if (permission403Message != null) {
                ItchHttpException(statusCode = 403, message = permission403Message)
            } else {
                ItchAccessBlockedException(statusCode = 403)
            }
        }
        return mapStatusCode(code) ?: exception
    }
}

internal inline fun <T> runItchApiCatching(
    permission403Message: String? = null,
    block: () -> T
): Result<T> = try {
    Result.success(block())
} catch (e: HttpException) {
    Result.failure(ItchHttpErrors.mapRetrofitHttpException(e, permission403Message))
} catch (e: Throwable) {
    Result.failure(e)
}
