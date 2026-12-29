package com.smartisan.music.lizhi

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

// 在线曲目的 mediaId 前缀：PlaybackService 靠它识别“不回查本地库”的项
internal const val LizhiMediaIdPrefix = "lizhi:"

internal fun MediaItem.isLizhiOnlineItem(): Boolean =
    mediaId.startsWith(LizhiMediaIdPrefix)

// lizhi.ing 数据模型（对应 GET /api/library 响应）

data class LizhiAlbum(
    val id: String,
    val year: Int,
    val title: String,
    val type: String,
    val cover: String,
    val trackCount: Int,
)

data class LizhiTrack(
    val id: String,
    val title: String,
    val artist: String,
    val albumId: String,
    val durationMs: Long,
    val objectKey: String,
    val no: String = "",
)

data class LizhiLibrary(
    val mediaBase: String,
    val albums: List<LizhiAlbum>,
    val tracks: List<LizhiTrack>,
)

// 网络客户端：JDK HttpURLConnection + Android 内置 org.json，零第三方依赖
object LizhiIngClient {
    private const val BASE = "https://lizhi.ing"

    fun fetchLibrary(): LizhiLibrary = parseLibrary(get("/api/library"))

    fun fetchLibraryJson(): String = get("/api/library")

    fun parseLibrary(json: String): LizhiLibrary {
        val root = JSONObject(json)
        val mediaBase = root.getString("mediaBase")
        val albumsArr = root.getJSONArray("albums")
        val albums = (0 until albumsArr.length()).map { i ->
            val a = albumsArr.getJSONObject(i)
            LizhiAlbum(
                id = a.getString("id"),
                year = a.optInt("year", 0),
                title = a.getString("title"),
                type = a.optString("type", "Studio"),
                cover = a.getString("cover"),
                trackCount = a.optInt("trackCount", 0),
            )
        }
        val tracksArr = root.getJSONArray("tracks")
        val tracks = (0 until tracksArr.length()).map { i ->
            val t = tracksArr.getJSONObject(i)
            val objKey = t.getJSONArray("formats").getJSONObject(0).getString("objectKey")
            LizhiTrack(
                id = t.getString("id"),
                title = t.getString("title"),
                artist = t.getString("artist"),
                albumId = t.getString("albumId"),
                durationMs = t.optLong("durationMs", 0L),
                objectKey = objKey,
                no = t.optString("no", ""),
            )
        }
        return LizhiLibrary(mediaBase, albums, tracks)
    }

    // 网络曲目 → Media3 MediaItem（https 流，ExoPlayer 原生支持 + Range seek）
    fun toMediaItem(track: LizhiTrack, album: LizhiAlbum?, mediaBase: String): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            .setAlbumTitle(album?.title)
            .apply {
                if (album != null) {
                    setArtworkUri(Uri.parse(mediaUrl(mediaBase, album.cover)))
                    album.year.takeIf { it > 0 }?.let { setReleaseYear(it) }
                }
                track.no.toIntOrNull()?.let { setTrackNumber(it) }
                if (track.durationMs > 0L) setDurationMs(track.durationMs)
            }
            .build()
        return MediaItem.Builder()
            .setMediaId(LizhiMediaIdPrefix + track.id)
            .setUri(mediaUrl(mediaBase, track.objectKey))
            .setMediaMetadata(metadata)
            .build()
    }

    // 下载音频到本地文件（先写 .part 临时文件，完成后重命名）
    fun downloadTrack(
        track: LizhiTrack,
        mediaBase: String,
        outFile: File,
        onProgress: (Int) -> Unit = {},
    ) {
        val conn = URL(mediaUrl(mediaBase, track.objectKey)).openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        try {
            conn.connect()
            val code = conn.responseCode
            if (code !in 200..299) throw RuntimeException("HTTP $code")
            val total = conn.contentLengthLong
            outFile.parentFile?.mkdirs()
            val tmp = File(outFile.parentFile, outFile.name + ".part")
            conn.inputStream.use { input ->
                FileOutputStream(tmp).use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    var lastPct = -1
                    while (true) {
                        val read = input.read(buf)
                        if (read < 0) break
                        out.write(buf, 0, read)
                        done += read
                        if (total > 0L) {
                            val pct = ((done * 100L) / total).toInt().coerceIn(0, 100)
                            if (pct != lastPct) {
                                lastPct = pct
                                onProgress(pct)
                            }
                        }
                    }
                    out.flush()
                }
            }
            outFile.delete()
            if (!tmp.renameTo(outFile)) {
                tmp.copyTo(outFile, overwrite = true)
                tmp.delete()
            }
            onProgress(100)
        } finally {
            conn.disconnect()
        }
    }

    // objectKey / track.id 含中文、空格、方括号，逐段编码保留斜杠
    fun encodePath(raw: String): String =
        raw.split('/').joinToString("/") { seg ->
            URLEncoder.encode(seg, "UTF-8").replace("+", "%20")
        }

    private fun mediaUrl(mediaBase: String, key: String): String =
        "$mediaBase/${encodePath(key)}"

    private fun get(path: String): String {
        val conn = URL(BASE + path).openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        try {
            conn.connect()
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            return stream?.bufferedReader()?.use { it.readText() }
                ?: throw RuntimeException("HTTP $code")
        } finally {
            conn.disconnect()
        }
    }
}
