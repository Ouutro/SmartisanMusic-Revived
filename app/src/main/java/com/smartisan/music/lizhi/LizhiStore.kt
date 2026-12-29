package com.smartisan.music.lizhi

import android.content.Context
import androidx.media3.common.MediaItem
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * lizhi.ing 曲库缓存：内存 → 磁盘 → 网络。
 * 打开在线页/喜欢列表时先读缓存，避免每次都请求网络。
 */
internal object LizhiStore {
    private const val CacheFileName = "lizhi_library.json"
    private const val MemoryFreshMs = 10 * 60 * 1000L
    private const val DiskFreshMs = 24 * 60 * 60 * 1000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val _library = MutableStateFlow<LizhiLibrary?>(null)
    val library: StateFlow<LizhiLibrary?> = _library
    private var loadedAtMs = 0L

    fun peek(): LizhiLibrary? = _library.value

    fun prefetch(context: Context) {
        scope.launch { runCatching { getLibrary(context.applicationContext) } }
    }

    suspend fun getLibrary(context: Context, forceRefresh: Boolean = false): LizhiLibrary {
        val cached = _library.value
        if (!forceRefresh && cached != null &&
            System.currentTimeMillis() - loadedAtMs < MemoryFreshMs
        ) {
            return cached
        }
        return mutex.withLock {
            val again = _library.value
            if (!forceRefresh && again != null &&
                System.currentTimeMillis() - loadedAtMs < MemoryFreshMs
            ) {
                return again
            }
            val app = context.applicationContext
            val cacheFile = File(app.filesDir, CacheFileName)
            if (!forceRefresh && cacheFile.exists() &&
                System.currentTimeMillis() - cacheFile.lastModified() < DiskFreshMs
            ) {
                val fromDisk = runCatching {
                    withContext(Dispatchers.IO) { LizhiIngClient.parseLibrary(cacheFile.readText()) }
                }.getOrNull()
                if (fromDisk != null) {
                    _library.value = fromDisk
                    loadedAtMs = System.currentTimeMillis()
                    return fromDisk
                }
            }
            val json = runCatching {
                withContext(Dispatchers.IO) { LizhiIngClient.fetchLibraryJson() }
            }.getOrElse { error ->
                // 断网时退回旧缓存，避免页面直接报错
                val stale = runCatching {
                    withContext(Dispatchers.IO) { LizhiIngClient.parseLibrary(cacheFile.readText()) }
                }.getOrNull()
                if (stale != null) {
                    _library.value = stale
                    loadedAtMs = System.currentTimeMillis()
                    return stale
                }
                throw error
            }
            val library = LizhiIngClient.parseLibrary(json)
            _library.value = library
            loadedAtMs = System.currentTimeMillis()
            runCatching {
                withContext(Dispatchers.IO) { cacheFile.writeText(json) }
            }
            return library
        }
    }
}

/** 根据 mediaId 列表从曲库里还原出在线曲目的 MediaItem（收藏列表用）。 */
internal fun onlineMediaItemsFor(
    library: LizhiLibrary,
    mediaIds: List<String>,
): List<MediaItem> {
    if (mediaIds.isEmpty()) return emptyList()
    val tracksById = library.tracks.associateBy { LizhiMediaIdPrefix + it.id }
    val albumsById = library.albums.associateBy { it.id }
    return mediaIds.mapNotNull { id ->
        val track = tracksById[id] ?: return@mapNotNull null
        LizhiIngClient.toMediaItem(track, albumsById[track.albumId], library.mediaBase)
    }
}
