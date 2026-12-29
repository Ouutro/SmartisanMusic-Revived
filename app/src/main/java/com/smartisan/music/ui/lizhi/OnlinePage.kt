package com.smartisan.music.ui.lizhi

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartisan.music.lizhi.LizhiAlbum
import com.smartisan.music.lizhi.LizhiIngClient
import com.smartisan.music.lizhi.LizhiLibrary
import com.smartisan.music.lizhi.LizhiTrack
import com.smartisan.music.playback.LocalPlaybackBrowser
import com.smartisan.music.playback.replaceQueueAndPlay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun OnlinePage(
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    if (!active) return
    val browser = LocalPlaybackBrowser.current
    var library by remember { mutableStateOf<LizhiLibrary?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var expandedAlbumId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        if (library == null && error == null) {
            runCatching { withContext(Dispatchers.IO) { LizhiIngClient.fetchLibrary() } }
                .onSuccess { library = it }
                .onFailure { error = it.message ?: "加载失败" }
        }
    }

    Box(modifier.fillMaxSize()) {
        when {
            error != null ->
                Text(
                    text = "加载失败：$error",
                    modifier = Modifier.align(Alignment.Center),
                )
            library == null ->
                CircularProgressIndicator(Modifier.align(Alignment.Center))
            else -> {
                val lib = library!!
                LazyColumn(Modifier.fillMaxSize()) {
                    items(lib.albums, key = { it.id }) { album ->
                        val albumTracks = lib.tracks.filter { it.albumId == album.id }
                        AlbumSection(
                            album = album,
                            tracks = albumTracks,
                            mediaBase = lib.mediaBase,
                            expanded = album.id == expandedAlbumId,
                            onToggle = {
                                expandedAlbumId =
                                    if (expandedAlbumId == album.id) null else album.id
                            },
                            onPlay = { trackIndex ->
                                val items =
                                    albumTracks.map {
                                        LizhiIngClient.toMediaItem(it, album, lib.mediaBase)
                                    }
                                browser.replaceQueueAndPlay(items, trackIndex)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AlbumSection(
    album: LizhiAlbum,
    tracks: List<LizhiTrack>,
    mediaBase: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    onPlay: (Int) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Text(
                text = album.title,
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "${album.year} · ${album.type} · ${tracks.size}首",
                fontSize = 13.sp,
            )
        }
        if (expanded) {
            tracks.forEachIndexed { index, track ->
                TrackRow(
                    index = index,
                    track = track,
                    onClick = { onPlay(index) },
                )
            }
        }
        HorizontalDivider()
    }
}

@Composable
private fun TrackRow(
    index: Int,
    track: LizhiTrack,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 32.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
    ) {
        Text(
            text = "${index + 1}",
            fontSize = 14.sp,
            modifier = Modifier.padding(end = 12.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(text = track.title, fontSize = 15.sp)
            Text(text = track.artist, fontSize = 12.sp)
        }
    }
}
