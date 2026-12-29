# lizhi.ing 在线听 接入方案（SmartisanMusic-Revived）

> 目标：在现有本地播放器基础上，增加「在线听 lizhi.ing」入口，直连其公开 API 拉取曲库、封面、歌词与音频流。
> 用途：自用/学习。数据版权归李志及原权利人，勿用于分发/上架。

## 一、API 一览（全部无需鉴权，GET）

| 端点 | 方法 | 用途 |
|---|---|---|
| `https://lizhi.ing/api/library` | GET | 完整曲库（艺人/专辑/曲目/流地址/封面，一次拿全） |
| `https://lizhi.ing/api/tracks/{trackId}/lyrics` | GET | 单曲 LRC 歌词 |
| `https://lizhi.ing/api/stats` | GET | 在线人数/播放统计（可选，用于「在听」气泡） |
| `https://lizhi.ing/api/ranking` | POST | 在听排行（需 body，自用播放器可跳过） |

音频/封面走 CDN：`mediaBase`（= `https://media.lizhi.ing`）。

## 二、数据结构（/api/library 响应）

```
{
  "release": "r-20261213-01",
  "mediaBase": "https://media.lizhi.ing",
  "artists": [ { "id":"lizhi", "name":"李志", "trackCount":626 } ],
  "albums": [
    {
      "id": "被禁忌的游戏",
      "year": 2005,
      "title": "被禁忌的游戏",
      "type": "Studio",          // Live | Studio | Compilation | Single
      "cover": "songs/2005/2005 - 被禁忌的游戏 [Studio]/cover.web.f3c5fa844413.jpg",
      "trackCount": 9,
      "durationMs": 2288146,
      "note": ""
    }, ...
  ],
  "tracks": [
    {
      "id": "2005-被禁忌的游戏-黑色信封",   // 唯一键，歌词接口用它
      "no": "01",
      "title": "黑色信封",
      "qualifier": "",
      "artist": "李志",
      "albumId": "被禁忌的游戏",           // 关联 albums[].id
      "durationMs": 287267,
      "hasLyrics": true,
      "formats": [
        {
          "id": "aac-192",
          "label": "AAC 192K",
          "objectKey": "songs/2005/2005 - 被禁忌的游戏 [Studio]/01 - 黑色信封.aac-192.fc9e8cfe8444.m4a",
          "bitrate": 192,
          "lossless": false
        }
      ]
    }, ...
  ]
}
```

### URL 拼接规则（关键）

- **音频流** = `mediaBase + "/" + formats[0].objectKey`
  - 例：`https://media.lizhi.ing/songs/2005/2005 - 被禁忌的游戏 [Studio]/01 - 黑色信封.aac-192.fc9e8cfe8444.m4a`
  - ⚠️ objectKey 含**中文、空格、括号、方括号**，必须整体做 URL 编码（空格→`%20`，中文→百分号编码）。
  - 服务器支持 **HTTP 206 分段（Range）**，content-type `audio/mp4`，ExoPlayer 可直接流式播放 + seek。
- **封面** = `mediaBase + "/" + album.cover`（返回 image/jpeg，也支持 206）
- **歌词** = `GET /api/tracks/{encodeURIComponent(track.id)}/lyrics` → `{ "content": "<LRC文本>", "source":"release" }`

### 歌词格式

返回标准 **LRC**：`[mm:ss.xx]歌词文本`。项目已有 `LyricsTextParser.kt`（逐行 + 逐字），可直接复用解析逻辑，无需新写。

## 三、接入步骤（在现有工程上）

1. **Manifest 加权限**（`app/src/main/AndroidManifest.xml`，当前明确无 INTERNET）：
   ```xml
   <uses-permission android:name="android.permission.INTERNET" />
   ```
2. **新增网络层**：见 `LizhiIngApi.kt`（OkHttp + kotlinx.serialization，或 Retrofit；项目已用 Kotlin，需新增依赖 `okhttp` / `retrofit` / `kotlinx-serialization-json`）。
3. **新增数据模型 + 仓库**：映射上面的 JSON 结构（`LizhiIngModels.kt` / `LizhiIngRepository.kt`）。
4. **新增 UI 入口**：在导航（`MusicDestination.kt` + `MusicAppShell.kt`）加一个「在线」/「lizhi」tab，新增 `ui/lizhi/` 页面（专辑网格 → 专辑曲目列表 → 复用现有播放队列）。
5. **接入播放器**：把网络流构造成 `MediaItem` 塞进现有队列（见下节代码）。现有播放器用 Media3 `MediaLibraryService` + `MediaSession`，队列操作在 `PlaybackQueueOperations.kt`。

## 四、关键代码：把网络曲目变成 MediaItem

```kotlin
// 1) 拼音频流 URL（务必编码 objectKey）
fun String.encodePath(): String =
    java.net.URLEncoder.encode(this, "UTF-8")
        .replace("+", "%20")   // URLEncoder 把空格变 +，路径里要回退成 %20

fun buildAudioUrl(mediaBase: String, objectKey: String): String {
    // objectKey 形如 "songs/2005/2005 - 被禁忌的游戏 [Studio]/01 - 黑色信封.aac-192.xxx.m4a"
    // 逐段编码，保留斜杠分隔
    val encoded = objectKey.split('/').joinToString("/") { it.encodePath() }
    return "$mediaBase/$encoded"
}

// 2) 构造成 MediaItem，交给现有 MediaSession 队列
fun toMediaItem(track: LizhiIngTrack, mediaBase: String): MediaItem {
    val url = buildAudioUrl(mediaBase, track.formats.first().objectKey)
    return MediaItem.Builder()
        .setMediaId(track.id)                      // 复用 track.id 作为稳定 id
        .setUri(url)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(track.title)
                .setArtist(track.artist)
                .setAlbumTitle(track.albumTitle)
                .setArtworkUri(Uri.parse("$mediaBase/${track.albumCover}"))
                .build()
        )
        .build()
}
```

> 说明：现有项目用本地文件 URI（`content://` / `file://`）+ MediaStore 元数据。在线流走 `https://` URI，ExoPlayer 原生支持，MediaSession 队列机制无需改动；唯一要处理的是**封面用网络图**而非本地 MediaStore 位图（`ArtworkResolver.kt` / `MediaSessionArtworkBitmapLoader.kt` 需要加一个「远程 URL」分支，用 `Glide`/`Coil` 或自行下载）。

## 五、可选增强（非必需，按需加）

- **搜索**：前端是纯客户端过滤（library 一次拿全 626 首，本地搜即可），无独立搜索 API。
- **「在听」气泡**：`GET /api/stats` 返回 `{online, listening, totals, plays}`，可显示在线人数。
- **在听排行**：`POST /api/ranking`，body `{sort, page, session}`，用于热度排序，自用可跳过。

## 六、风险与注意

- **版权**：自用/学习 OK，勿上架分发。
- **接口稳定性**：这是第三方站点的私有 API，随时可能改字段/加反爬；建议把 `release` 字段存下来做版本判断。
- **音频只有 AAC 192K**，无无损；`lossless` 字段恒为 `false`，可忽略。
- **中文 URL**：objectKey 里中文+空格+方括号必须正确编码，否则 404/403。
