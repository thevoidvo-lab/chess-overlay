package com.thevoidvo.chessoverlay.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class BestMove(
    val from: String,
    val to: String,
    val promotion: String?,
    val scoreCp: Int?,
    val mate: Int?,
    val depth: Int?
)

/**
 * Client VPS Stockfish tanpa token. baseUrl contoh: https://xxxxx.trycloudflare.com
 * Endpoint: POST $baseUrl/uci dengan body {"fen": ..., "depth": ...}
 */
class StockfishClient(baseUrl: String) {
    private val base = baseUrl.trim().trimEnd('/')
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS)
        .build()

    suspend fun analyze(fen: String, depth: Int = 12): BestMove? = withContext(Dispatchers.IO) {
        if (base.isBlank()) return@withContext null
        try {
            val body = JSONObject()
                .put("fen", fen)
                .put("depth", depth)
                .toString()
            val request = Request.Builder()
                .url("$base/uci")
                .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val text = resp.body?.string() ?: return@withContext null
                val obj = JSONObject(text)
                val bestMove = obj.optString("bestMove")
                if (bestMove.length < 4) return@withContext null
                val promotion = if (bestMove.length > 4) bestMove.substring(4) else null
                BestMove(
                    from = bestMove.substring(0, 2),
                    to = bestMove.substring(2, 4),
                    promotion = promotion,
                    scoreCp = if (obj.has("scoreCp") && !obj.isNull("scoreCp")) obj.optInt("scoreCp") else null,
                    mate = if (obj.has("mate") && !obj.isNull("mate")) obj.optInt("mate") else null,
                    depth = if (obj.has("depth") && !obj.isNull("depth")) obj.optInt("depth") else null
                )
            }
        } catch (_: Exception) {
            null
        }
    }
}
