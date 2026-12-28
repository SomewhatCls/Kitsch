package de.nextinternet.kitsch.core.network

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response as RetrofitResponse

class ItchHttpErrorsTest {

    @Test
    fun `403 HTML response is classified as IP block`() {
        assertTrue(
            ItchHttpErrors.isIpBlockResponse(
                code = 403,
                contentType = "text/html; charset=UTF-8",
                bodySnippet = "<html><title>Attention Required! | Cloudflare</title></html>"
            )
        )
    }

    @Test
    fun `403 JSON permission error is not classified as IP block`() {
        assertFalse(
            ItchHttpErrors.isIpBlockResponse(
                code = 403,
                contentType = "application/json; charset=utf-8",
                bodySnippet = """{"errors":["invalid key"]}"""
            )
        )
    }

    @Test
    fun `403 JSON error mentioning banned IP is classified as IP block`() {
        assertTrue(
            ItchHttpErrors.isIpBlockResponse(
                code = 403,
                contentType = "application/json",
                bodySnippet = """{"errors":["Your IP has been banned"]}"""
            )
        )
    }

    @Test
    fun `mapOkHttpResponseError returns ItchAccessBlockedException on 403`() {
        val response = Response.Builder()
            .request(Request.Builder().url("https://itch.io/games/platform-android.xml").build())
            .protocol(Protocol.HTTP_1_1)
            .code(403)
            .message("Forbidden")
            .body("Access denied".toResponseBody("text/html".toMediaType()))
            .build()

        val mapped = ItchHttpErrors.mapOkHttpResponseError(response, "Failed to fetch catalog")
        assertTrue(mapped is ItchAccessBlockedException)
        assertEquals(403, (mapped as ItchAccessBlockedException).statusCode)
        assertTrue(mapped.message!!.contains("VPN", ignoreCase = true))
    }

    @Test
    fun `mapRetrofitHttpException keeps permission message for JSON 403`() {
        val raw = Response.Builder()
            .request(Request.Builder().url("https://api.itch.io/collections/1/collection-games").build())
            .protocol(Protocol.HTTP_1_1)
            .code(403)
            .message("Forbidden")
            .header("Content-Type", "application/json; charset=utf-8")
            .build()
        val errorBody = """{"errors":["missing scope"]}""".toResponseBody("application/json".toMediaType())
        val exception = HttpException(RetrofitResponse.error<Any>(errorBody, raw))

        val mapped = ItchHttpErrors.mapRetrofitHttpException(
            exception = exception,
            permission403Message = "Missing permission"
        )
        assertFalse(mapped is ItchAccessBlockedException)
        assertEquals("Missing permission", mapped.message)
    }

    @Test
    fun `mapRetrofitHttpException returns ItchAccessBlockedException for HTML 403 even with permission fallback`() {
        val raw = Response.Builder()
            .request(Request.Builder().url("https://api.itch.io/collections/1/collection-games").build())
            .protocol(Protocol.HTTP_1_1)
            .code(403)
            .message("Forbidden")
            .header("Content-Type", "text/html; charset=utf-8")
            .build()
        val errorBody = "<html><body>Access denied</body></html>".toResponseBody("text/html".toMediaType())
        val exception = HttpException(RetrofitResponse.error<Any>(errorBody, raw))

        val mapped = ItchHttpErrors.mapRetrofitHttpException(
            exception = exception,
            permission403Message = "Missing permission"
        )
        assertTrue(mapped is ItchAccessBlockedException)
    }

    @Test
    fun `mapStatusCode maps 401 404 429 and 5xx with appropriate batch abort flags`() {
        val unauth = ItchHttpErrors.mapStatusCode(401)!!
        assertEquals(401, unauth.statusCode)
        assertTrue(unauth.shouldAbortBatch)
        assertTrue(unauth.message!!.contains("session expired", ignoreCase = true))

        val notFound = ItchHttpErrors.mapStatusCode(404)!!
        assertEquals(404, notFound.statusCode)
        assertFalse(notFound.shouldAbortBatch)
        assertTrue(notFound.message!!.contains("not found", ignoreCase = true))

        val rateLimited = ItchHttpErrors.mapStatusCode(429)!!
        assertEquals(429, rateLimited.statusCode)
        assertTrue(rateLimited.shouldAbortBatch)
        assertTrue(rateLimited.message!!.contains("too many requests", ignoreCase = true))

        val serverError = ItchHttpErrors.mapStatusCode(503)!!
        assertEquals(503, serverError.statusCode)
        assertTrue(serverError.shouldAbortBatch)
        assertTrue(serverError.message!!.contains("temporarily unavailable", ignoreCase = true))
    }
}
