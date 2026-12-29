package com.smartisan.music.lizhi

// lizhi.ing 网络层 —— OkHttp + kotlinx.serialization
// 参考：LIZHI_ING_INTEGRATION.md
// 依赖：com.squareup.okhttp3:okhttp、org.jetbrains.kotlinx:kotlinx-serialization-json

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URLEncoder

class LizhiIngApi(
    private val baseUrl: String = "https://lizhi.ing",
) {
    private val client = OkHttpClient.Builder().build()
    private val json = Json { ignoreUnknownKeys = true }

    // ---- 曲库 ----
    suspend fun fetchLibrary(): LizhiLibrary = withContext(Dispatchers.IO) {
        val body = get("/api/library")
        json.decodeFromString(LizhiLibrary.serializer(), body)
    }

    // ---- 歌词 ----
    suspend fun fetchLyrics(trackId: String): LizhiLyrics = withContext(Dispatchers.IO) {
        val body = get("/api/tracks/${encodePath(trackId)}/lyrics")
        json.decodeFromString(LizhiLyrics.serializer(), body)
    }

    private fun get(path: String): String {
        val req = Request.Builder().url("$baseUrl$path").get().build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}: $path")
            return resp.body?.string() ?: throw IOException("empty body: $path")
        }
    }

    companion object {
        // objectKey / trackId 含中文、空格、方括号，逐段编码保留斜杠
        fun encodePath(raw: String): String =
            raw.split('/').joinToString("/") { seg ->
                URLEncoder.encode(seg, "UTF-8").replace("+", "%20")
            }

        // 拼接音频流 / 封面 URL
        fun mediaUrl(mediaBase: String, objectKey: String): String =
            "$mediaBase/${encodePath(objectKey)}"
    }
}
