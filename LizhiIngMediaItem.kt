package com.smartisan.music.lizhi

// 把 lizhi.ing 网络曲目构造成 Media3 MediaItem，交给现有 MediaSession 队列
// 参考：LIZHI_ING_INTEGRATION.md 第四节
// 现有播放器：Media3 MediaLibraryService + MediaSession，队列在 PlaybackQueueOperations.kt

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata

fun LizhiTrack.toMediaItem(mediaBase: String, albumTitle: String, albumCover: String): MediaItem {
    val audioUrl = LizhiIngApi.mediaUrl(mediaBase, formats.first().objectKey)
    val artworkUrl = LizhiIngApi.mediaUrl(mediaBase, albumCover)

    return MediaItem.Builder()
        .setMediaId(id)                       // 复用 track.id 作为稳定 id
        .setUri(audioUrl)                     // https 流，ExoPlayer 原生支持 + Range seek
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setAlbumTitle(albumTitle)
                .setArtworkUri(Uri.parse(artworkUrl))
                .build()
        )
        .build()
}

// 整张专辑转队列
fun LizhiAlbum.toMediaItems(mediaBase: String, tracks: List<LizhiTrack>): List<MediaItem> =
    tracks.filter { it.albumId == id }
        .map { it.toMediaItem(mediaBase, title, cover) }
