package com.smartisan.music.lizhi

// lizhi.ing 数据模型 —— 对应 GET /api/library 响应
// 参考：LIZHI_ING_INTEGRATION.md

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class LizhiLibrary(
    val release: String? = null,
    val mediaBase: String,
    val artists: List<LizhiArtist> = emptyList(),
    val albums: List<LizhiAlbum> = emptyList(),
    val tracks: List<LizhiTrack> = emptyList(),
)

@Serializable
data class LizhiArtist(
    val id: String,
    val name: String,
    val trackCount: Int = 0,
)

@Serializable
data class LizhiAlbum(
    val id: String,
    val year: Int = 0,
    val title: String,
    val type: String = "Studio", // Live | Studio | Compilation | Single
    val cover: String,
    val trackCount: Int = 0,
    val durationMs: Long = 0,
    val note: String = "",
)

@Serializable
data class LizhiTrack(
    val id: String,
    val no: String = "",
    val title: String,
    val qualifier: String = "",
    val artist: String,
    val albumId: String,
    val durationMs: Long = 0,
    val hasLyrics: Boolean = false,
    val formats: List<LizhiFormat> = emptyList(),
)

@Serializable
data class LizhiFormat(
    val id: String,
    val label: String = "",
    val objectKey: String,
    val bitrate: Int = 0,
    val lossless: Boolean = false,
)

// 歌词响应：GET /api/tracks/{id}/lyrics
@Serializable
data class LizhiLyrics(
    val content: String,   // 标准 LRC 文本
    val source: String? = null,
)
