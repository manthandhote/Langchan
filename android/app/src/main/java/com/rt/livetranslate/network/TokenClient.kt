package com.rt.livetranslate.network

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@Serializable
data class EphemeralTokenResponse(val token: String, val expiresAt: String)

class TokenBrokerException(message: String) : Exception(message)

/**
 * Fetches a fresh, single-use ephemeral token from the Cloudflare Worker
 * before every WebSocket session (including reconnects) -- the token is
 * `uses: 1` server-side, so it cannot be reused.
 */
class TokenClient(
    private val brokerBaseUrl: String,
    private val httpClient: OkHttpClient,
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun fetchToken(): EphemeralTokenResponse = suspendCancellableCoroutine { cont ->
        val request = Request.Builder()
            .url("$brokerBaseUrl/token")
            .post("".toRequestBody("application/json".toMediaType()))
            .build()

        val call = httpClient.newCall(request)
        cont.invokeOnCancellation { call.cancel() }

        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                cont.resumeWithException(TokenBrokerException("Token broker unreachable: ${e.message}"))
            }

            override fun onResponse(call: Call, response: okhttp3.Response) {
                response.use {
                    val bodyStr = it.body?.string()
                    if (!it.isSuccessful || bodyStr == null) {
                        cont.resumeWithException(
                            TokenBrokerException("Token broker returned HTTP ${it.code}: $bodyStr")
                        )
                        return
                    }
                    try {
                        val parsed = json.decodeFromString<EphemeralTokenResponse>(bodyStr)
                        cont.resume(parsed)
                    } catch (e: Exception) {
                        cont.resumeWithException(TokenBrokerException("Malformed token response: $bodyStr"))
                    }
                }
            }
        })
    }
}
