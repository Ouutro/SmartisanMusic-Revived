package com.smartisan.music.ui.lizhi

import android.content.Context
import android.os.Environment
import android.widget.Toast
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartisan.music.lizhi.LizhiAlbum
import com.smartisan.music.lizhi.LizhiIngClient
import com.smartisan.music.lizhi.LizhiLibrary
import com.smartisan.music.lizhi.LizhiTrack
import com.smartisan.music.playback.LocalPlaybackBrowser
import com.smartisan.music.playback.replaceQueueAndPlay
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed class DownloadState {
    object Idle : DownloadState()

    data class Downloading(val progress: Int) : DownloadState()

    object Done : DownloadState()

    object Failed : DownloadState()
}

@Composable
internal fun OnlinePage(
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    if (!active) return
    val browser = LocalPlaybackBrowser.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var library by remember { mutableStateOf<LizhiLibrary?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var expandedAlbumId by remember { mutableStateOf<String?>(null) }
    val downloadStates = remember { mutableStateMapOf<String, DownloadState>() }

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
                            expanded = album.id == expandedAlbumId,
                            downloadStates = downloadStates,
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
                            onDownload = { track ->
                                startDownload(
                                    context = context,
                                    scope = scope,
                                    states = downloadStates,
                                    track = track,
                                    mediaBase = lib.mediaBase,
                                )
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
    expanded: Boolean,
    downloadStates: Map<String, DownloadState>,
    onToggle: () -> Unit,
    onPlay: (Int) -> Unit,
    onDownload: (LizhiTrack) -> Unit,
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
                    downloadState = downloadStates[track.id] ?: DownloadState.Idle,
                    onClick = { onPlay(index) },
                    onDownload = { onDownload(track) },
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
    downloadState: DownloadState,
    onClick: () -> Unit,
    onDownload: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 32.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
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
        val label = when (downloadState) {
            is DownloadState.Downloading -> "${downloadState.progress}%"
            DownloadState.Done -> "已下载"
            DownloadState.Failed -> "重试"
            DownloadState.Idle -> "下载"
        }
        val enabled =
            downloadState !is DownloadState.Downloading && downloadState != DownloadState.Done
        Text(
            text = label,
            fontSize = 13.sp,
            modifier = Modifier
                .clickable(enabled = enabled, onClick = onDownload)
                .padding(start = 12.dp, top = 6.dp, bottom = 6.dp),
        )
    }
}

private fun startDownload(
    context: Context,
    scope: CoroutineScope,
    states: SnapshotStateMap<String, DownloadState>,
    track: LizhiTrack,
    mediaBase: String,
) {
    val current = states[track.id]
    if (current is DownloadState.Downloading || current == DownloadState.Done) return
    val baseDir = context.getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: context.filesDir
    val outFile = File(
        File(baseDir, "lizhi"),
        sanitizeFileName("${track.artist} - ${track.title}") + ".m4a",
    )
    if (outFile.exists() && outFile.length() > 0L) {
        states[track.id] = DownloadState.Done
        Toast.makeText(context, "已存在：${outFile.absolutePath}", Toast.LENGTH_LONG).show()
        return
    }
    states[track.id] = DownloadState.Downloading(0)
    scope.launch {
        val result = runCatching {
            withContext(Dispatchers.IO) {
                LizhiIngClient.downloadTrack(track, mediaBase, outFile) { pct ->
                    states[track.id] = DownloadState.Downloading(pct)
                }
            }
        }
        result.onSuccess {
            states[track.id] = DownloadState.Done
            Toast.makeText(context, "已下载：${outFile.absolutePath}", Toast.LENGTH_LONG).show()
        }.onFailure { e ->
            states[track.id] = DownloadState.Failed
            Toast.makeText(context, "下载失败：${e.message ?: "网络错误"}", Toast.LENGTH_SHORT).show()
        }
    }
}

private fun sanitizeFileName(name: String): String =
    name.replace(Regex("[/\\\\:*?\"<>|]"), "_").trim().ifEmpty { "track" }
