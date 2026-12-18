package com.mapstrix.navigation.core.trip

import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException

/**
 * Tells the Mapstrix API that a trip started, for usage counting: a random id, with no route or location.
 * Guidance never waits for it. Without a connection it tries again a few times; repeats are counted once.
 */
internal class TripReporter(
    private val client: OkHttpClient = OkHttpClient(),
    private val later: (delayMillis: Long, action: () -> Unit) -> Unit,
) {
    fun report(baseUrl: String, accessToken: String, tripId: String, attempt: Int = 0) {
        val url = "$baseUrl/navigation/v1/trips".toHttpUrlOrNull()?.newBuilder()?.addQueryParameter("access_token", accessToken)?.build() ?: return
        val request = Request.Builder().url(url).post(FormBody.Builder().add("trip", tripId).build()).build()
        fun retry() {
            RETRY_MILLIS.getOrNull(attempt)?.let { later(it) { report(baseUrl, accessToken, tripId, attempt + 1) } }
        }
        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = retry()
            override fun onResponse(call: Call, response: Response) = response.use { if (it.code >= 500 || it.code == 429) retry() }
        })
    }

    companion object {
        val RETRY_MILLIS = listOf(10_000L, 60_000L, 300_000L, 900_000L)
    }
}
