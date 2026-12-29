package com.smartisan.music.ui.lizhi

import android.content.Context
import android.os.Environment
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.smartisan.music.R
import com.smartisan.music.lizhi.LizhiAlbum
import com.smartisan.music.lizhi.LizhiIngClient
import com.smartisan.music.lizhi.LizhiLibrary
import com.smartisan.music.lizhi.LizhiStore
import com.smartisan.music.lizhi.LizhiTrack
import com.smartisan.music.playback.LocalPlaybackBrowser
import com.smartisan.music.playback.replaceQueueAndPlay
import com.smartisan.music.playback.replaceQueueAndPlayShuffled
import com.smartisan.music.ui.album.AlbumDetailHeader
import com.smartisan.music.ui.album.AlbumSummary
import com.smartisan.music.ui.album.AlbumViewMode
import com.smartisan.music.ui.album.displayTrackNumber
import com.smartisan.music.ui.components.collectSmartisanPressedAsState
import com.smartisan.music.ui.components.rememberSmartisanDrawablePainter
import com.smartisan.music.ui.components.smartisanClick
import com.smartisan.music.ui.components.smartisanPainterBackground
import com.smartisan.music.ui.components.smartisanStateColor
import com.smartisan.music.ui.components.smartisanTextSize
import com.smartisan.music.ui.library.LibraryAlbumEntry
import com.smartisan.music.ui.library.LibraryDivider
import com.smartisan.music.ui.library.LibraryFooter
import com.smartisan.music.ui.library.LibraryPlayActions
import com.smartisan.music.ui.library.SmartisanAlbumCollection
import com.smartisan.music.ui.library.libraryDuration
import com.smartisan.music.ui.library.libraryTexture
import com.smartisan.music.ui.shell.PageStackTransition
import com.smartisan.music.ui.songs.SmartisanPlayingTitle
import com.smartisan.music.ui.songs.SongPlaybackState
import com.smartisan.music.ui.songs.rememberSongPlaybackState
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
    val context = LocalContext.current
    val browser = LocalPlaybackBrowser.current
    val scope = rememberCoroutineScope()
    val library by LizhiStore.library.collectAsState()
    var error by remember { mutableStateOf<String?>(null) }
    var selectedAlbumId by remember { mutableStateOf<String?>(null) }
    val downloadStates = remember { mutableStateMapOf<String, DownloadState>() }

    LaunchedEffect(Unit) {
        if (LizhiStore.peek() == null) {
            runCatching { LizhiStore.getLibrary(context) }
                .onFailure { error = it.message ?: "加载失败" }
        }
    }

    var currentMediaId by remember(browser) { mutableStateOf(browser?.currentMediaItem?.mediaId) }
    DisposableEffect(browser) {
        val b = browser ?: return@DisposableEffect onDispose {}
        val listener =
            object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) {
                    currentMediaId = player.currentMediaItem?.mediaId
                }
            }
        b.addListener(listener)
        onDispose { b.removeListener(listener) }
    }

    val lib = library
    val albums = remember(lib) { lib?.let(::buildOnlineAlbumSummaries).orEmpty() }
    val selectedAlbum =
        remember(albums, selectedAlbumId) { albums.firstOrNull { it.id == selectedAlbumId } }

    if (selectedAlbum != null) {
        BackHandler { selectedAlbumId = null }
    }

    Box(modifier.fillMaxSize()) {
        when {
            lib == null && error != null ->
                Text(
                    text = "加载失败：$error",
                    modifier = Modifier.align(Alignment.Center),
                )
            lib == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
            else -> PageStackTransition(
                secondaryKey = selectedAlbum,
                modifier = Modifier.fillMaxSize(),
                label = "online album detail transition",
                primaryContent = {
                    OnlineAlbumOverview(
                        active = active,
                        albums = albums,
                        currentMediaId = currentMediaId,
                        onAlbumClick = { album -> selectedAlbumId = album.id },
                    )
                },
                secondaryContent = { album ->
                    OnlineAlbumDetail(
                        album = album,
                        library = lib,
                        downloadStates = downloadStates,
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
                },
            )
        }
    }
}

private fun buildOnlineAlbumSummaries(library: LizhiLibrary): List<AlbumSummary> {
    val tracksByAlbum = library.tracks.groupBy { it.albumId }
    return library.albums.mapNotNull { album ->
        val tracks = tracksByAlbum[album.id].orEmpty()
        if (tracks.isEmpty()) return@mapNotNull null
        AlbumSummary(
            id = album.id,
            title = album.title,
            artist = tracks.first().artist,
            songs = tracks.map { LizhiIngClient.toMediaItem(it, album, library.mediaBase) },
            year = album.year.takeIf { it > 0 },
        )
    }
}

@Composable
private fun OnlineAlbumOverview(
    active: Boolean,
    albums: List<AlbumSummary>,
    currentMediaId: String?,
    onAlbumClick: (AlbumSummary) -> Unit,
) {
    val browser = LocalPlaybackBrowser.current
    val entries =
        remember(albums) {
            albums.map { album -> LibraryAlbumEntry(album.id, album.title, album.artist, album, album.songs) }
        }
    Column(Modifier.fillMaxSize()) {
        if (active && albums.isNotEmpty()) {
            LibraryPlayActions(
                enabled = true,
                onPlay = { browser.replaceQueueAndPlay(albums.flatMap(AlbumSummary::songs)) },
                onShuffle = {
                    browser.replaceQueueAndPlayShuffled(albums.flatMap(AlbumSummary::songs))
                },
            )
        }
        SmartisanAlbumCollection(
            entries = entries,
            active = active,
            viewMode = AlbumViewMode.List,
            currentMediaId = currentMediaId,
            onClick = { entry -> entry.album?.let(onAlbumClick) },
            editMode = false,
            selectedIds = emptySet(),
            onSelectionChange = { _, _ -> },
            animateInitialAppearance = true,
            modifier = Modifier.fillMaxWidth().weight(1f),
            footer = { LibraryFooter(R.plurals.library_album_count, albums.size) },
        )
    }
}

@Composable
private fun OnlineAlbumDetail(
    album: AlbumSummary,
    library: LizhiLibrary,
    downloadStates: Map<String, DownloadState>,
    onDownload: (LizhiTrack) -> Unit,
) {
    val browser = LocalPlaybackBrowser.current
    val playback = rememberSongPlaybackState()
    val tracks =
        remember(album.id, library) {
            library.tracks.filter { it.albumId == album.id }
        }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().libraryTexture()) {
            item(key = "online-album-header") {
                AlbumDetailHeader(
                    album = album,
                    coverVisible = true,
                    onCoverClick = {},
                    onPlay = { browser.replaceQueueAndPlay(album.songs) },
                    onShuffle = { browser.replaceQueueAndPlayShuffled(album.songs) },
                    onAddToPlaylist = {},
                    onAddToQueue = {},
                    showActions = false,
                )
            }
            itemsIndexed(album.songs, key = { index, item -> "${item.mediaId}:$index" }) {
                index,
                item ->
                val track = tracks.getOrNull(index)
                OnlineAlbumTrackRow(
                    item = item,
                    trackNumber = item.displayTrackNumber(),
                    playback = playback,
                    downloadState = track?.let { downloadStates[it.id] } ?: DownloadState.Idle,
                    onClick = { browser.replaceQueueAndPlay(album.songs, index) },
                    onDownload = { track?.let(onDownload) },
                )
                LibraryDivider()
            }
            item(key = "online-album-track-footer") {
                LibraryFooter(R.plurals.track_count, album.songs.size)
            }
        }
    }
}

@Composable
private fun OnlineAlbumTrackRow(
    item: MediaItem,
    trackNumber: String,
    playback: SongPlaybackState,
    downloadState: DownloadState,
    onClick: () -> Unit,
    onDownload: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectSmartisanPressedAsState()
    val metadata = item.mediaMetadata
    val rowHeight = dimensionResource(R.dimen.listview_item_height)
    val downloadEnabled =
        downloadState !is DownloadState.Downloading && downloadState != DownloadState.Done
    val downloadLabel =
        when (downloadState) {
            is DownloadState.Downloading -> "${downloadState.progress}%"
            DownloadState.Done -> "已下载"
            DownloadState.Failed -> "重试"
            DownloadState.Idle -> "下载"
        }
    Row(
        Modifier.fillMaxWidth()
            .height(rowHeight)
            .clipToBounds()
            .smartisanPainterBackground(
                rememberSmartisanDrawablePainter(R.drawable.listview_selector, pressed = pressed)
            )
            .clickable(interaction, null, role = Role.Button, onClick = smartisanClick(onClick)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            trackNumber,
            Modifier.padding(start = dimensionResource(R.dimen.album_song_index_margin_left))
                .width(dimensionResource(R.dimen.album_song_index_width)),
            style =
                TextStyle(
                    color =
                        smartisanStateColor(
                            R.drawable.song_index_color_selector,
                            pressed = pressed,
                        ),
                    fontSize = smartisanTextSize(R.dimen.text_size_large),
                    textAlign = TextAlign.Center,
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                ),
            maxLines = 1,
        )
        Column(
            Modifier.weight(1f).padding(start = dimensionResource(R.dimen.album_text_padding_left))
        ) {
            SmartisanPlayingTitle(
                title = (metadata.displayTitle ?: metadata.title)?.toString().orEmpty(),
                playing = item.mediaId == playback.mediaId,
                isPlaying = playback.playing,
                fontSize = smartisanTextSize(R.dimen.text_size_medium),
                modifier = Modifier.fillMaxWidth(),
                pressed = pressed,
            )
        }
        BasicText(
            metadata.durationMs?.let(::libraryDuration).orEmpty(),
            Modifier.padding(end = dimensionResource(R.dimen.listview_items_margin_right)),
            style =
                TextStyle(
                    color =
                        smartisanStateColor(
                            R.drawable.text_color_white_and_gray1_selector,
                            pressed = pressed,
                        ),
                    fontSize = smartisanTextSize(R.dimen.text_size_micro),
                    fontWeight = FontWeight.Bold,
                    platformStyle = PlatformTextStyle(includeFontPadding = true),
                ),
            maxLines = 1,
        )
        BasicText(
            downloadLabel,
            Modifier.clickable(enabled = downloadEnabled, onClick = onDownload)
                .padding(end = dimensionResource(R.dimen.listview_items_margin_right)),
            style =
                TextStyle(
                    color =
                        smartisanStateColor(
                            R.drawable.text_color_white_and_gray1_selector,
                            pressed = pressed,
                        ),
                    fontSize = smartisanTextSize(R.dimen.text_size_micro),
                    platformStyle = PlatformTextStyle(includeFontPadding = true),
                ),
            maxLines = 1,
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
