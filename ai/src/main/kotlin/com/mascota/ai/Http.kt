package com.mascota.ai

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class HttpException(val code: Int, message: String) : IOException("HTTP $code: $message")

/** Abstracción mínima para poder testear conectores sin red. */
interface HttpFetcher {
    suspend fun get(url: String): String
    suspend fun postJson(url: String, headers: Map<String, String>, body: String): String
}

class OkHttpFetcher(private val client: OkHttpClient) : HttpFetcher {

    override suspend fun get(url: String): String =
        execute(Request.Builder().url(url).header("Accept", "application/json").build())

    override suspend fun postJson(url: String, headers: Map<String, String>, body: String): String {
        val b = Request.Builder().url(url)
        headers.forEach { (k, v) -> b.header(k, v) }
        b.post(body.toRequestBody("application/json".toMediaType()))
        return execute(b.build())
    }

    private suspend fun execute(req: Request): String = suspendCancellableCoroutine { cont ->
        val call = client.newCall(req)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { r ->
                    val text = r.body?.string().orEmpty()
                    if (!cont.isActive) return
                    if (r.isSuccessful) cont.resume(text) else cont.resumeWithException(HttpException(r.code, text.take(200)))
                }
            }
        })
    }
}
