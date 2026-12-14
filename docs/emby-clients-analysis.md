# Emby Android 开源客户端 · 接口实现分析

调研日期：2026-12-14
样本：9 个开源客户端（浅克隆，`--depth 1`；源码现放在仓库根目录的 `refs/`，已加入 `.gitignore` 不入库）
目的：梳理各家 Emby HTTP 接口用法与播放实现，找出本项目（`com.lonnnnnng.emby`，代号 Emby Lite）可借鉴的点。

---

## 1. 样本与方法

| 目录 | 项目 | 许可证 | 语言 / 规模 | HEAD | 最近提交 |
|---|---|---|---|---|---|
| `moonfin` | Moonfin-Core | GPL-3.0 | Dart 2836 / Kotlin 213 | `2b2b729` | 2026-12-14 |
| `ghosten` | Ghosten Player | AGPL-3.0 | Dart 170 | `ad31269` | 2026-12-14 |
| `linplayer` | LinPlayer | AGPL-3.0 | Go 400 / Kotlin 143 / TS 35 | `e618bac` | 2026-12-13 |
| `swiftplayer` | SwiftPlayer-Android | GPL-3.0 | Kotlin 51 | `52088c7` | 2026-12-11 |
| `embyex` | EmbyEx | GPL-3.0 | Kotlin 512（KMP） | `3a7e7e9` | 2026-12-08 |
| `jellycine` | JellyCine | GPL-3.0 | Kotlin 316（KMP+mpv） | `2fe695b` | 2026-11-20 |
| `serenity` | Serenity for Android | MIT | Kotlin 184 / Java 143 | `d88cd87` | 2026-12-04 |
| `emby-android` | Emby.Mobile 历史源码 | GPL-2.0 | Java 118 / JS 443（Cordova） | `95c9e4e` | **2017-01-19** |
| `openembytv` | OpenEmby TV | CC BY-NC 4.0 | Kotlin 83（Compose TV） | `7d05c92` | 2026-11-29 |

分析方法：`grep` 端点字符串 → 按命中密度定位 API 层文件 → 精读认证/播放/上报/字幕四处实现。逐项结论均带源码 `file:line`，路径相对各仓库根。

> **重要发现**：`ghosten` 的 Flutter 仓库**不含 Emby HTTP 实现**。它把协议交给随包的原生后端（method channel → `127.0.0.1` 本地服务），Dart 只处理 `url/container/subtitles/others` 契约。因此它的价值在「分层方式」，不在端点细节。

---

## 2. 逐项目分析

### 2.1 Moonfin（Flutter，功能最全）

**Emby 层组织**：`server_core`（接口/模型/Dio）→ `server_emby`（Emby 实现）→ `playback_emby`（PlaybackInfo 解析）→ `playback_core`（播放管理器/上报/切轨）。每个服务器类型一个 `MediaServerClient`，业务只拿接口。

**关键端点**：`AuthenticateByName`、`Users/{u}/Items`（主入口，`Genres/Tags/Studios` 竖线分隔）、`Items`（跨库）、`Items/{id}/Ancestors`（面包屑）、`Items/{id}/Similar`、`Shows/NextUp`（无 SeriesId 时加 `LegacyNextUp=true`）、`Items/Resume`、`Items/Latest`（裸数组归一化）、`Shows/{sid}/Seasons|Episodes`（**必须带 UserId 才合并多版本**）、`Items/Filters`+`Filters2`（两路并发合并）、`Persons`、`Genres`、`Studios`、`Users/{u}/Views`（5 分钟缓存）、`Users/{u}/Items/{id}/UserData`（写进度）、`FavoriteItems`、`PlayedItems`、`HideFromResume`、`PlaybackInfo`、三个 `Sessions/Playing`、`LiveStreams/Close`、`DELETE /Videos/ActiveEncodings?deviceId&playSessionId`、`Videos/{id}/stream?Static=true`、`Items/{id}/Images/{Type}`、`Videos/{id}/Trickplay/{w}/{i}.jpg`、`RemoteSearch/Subtitles`、`ThemeMedia`、`AdditionalParts`、`SpecialFeatures`、`Sessions/Capabilities/Full`、`Sessions/{sid}/Playing|Command|Message`（遥控投屏）、`Playlists`、`Collections`、管理端若干。

**播放链路要点**
- PlaybackInfo 的 body 与 query **双写**（含 `UserId/StartTimeTicks/索引/MediaSourceId/MaxStreamingBitrate`），兼容不同服务端读取位置（`emby_playback_api.dart:80-104`）。
- 选源：`SupportsDirectPlay → SupportsDirectStream → SupportsTranscoding`，兜底回落 `/Videos/{id}/stream?Static=true`（`emby_media_stream_resolver.dart:245-261, 298-319`）。
- **索引参数只写一种大小写**：同时写 `AudioStreamIndex` 和 `audioStreamIndex` 会被 Emby 合并成 `"1,1"` → 500（`media_stream_resolver.dart:345-376`）。
- **PlaybackInfo 三段降级**：400/422/500 时先删 `DeviceProfile`，再退到最小 body（`emby_playback_api.dart:106-141`）。
- 字幕：外挂优先读 `DeliveryUrl`；内嵌 SRT/VTT 由客户端拼 `/Videos/{id}/{msId}/Subtitles/{index}/0/Stream.srt|vtt`；`DeliveryMethod=encode` 视为已烧录，客户端不再叠加（`media_stream_resolver.dart:390-470`）。
- 上报：5 秒 `Timer.periodic`，在途合并、generation 校验防迟到覆盖、缺 `PlaySessionId` 时合成 `moonfin-{ItemId}`、离线补发 Start 再 Stop（`playback_manager.dart:4263-4357, 4433-4470`）。
- 鉴权头带 `Token=`（清洗 ASCII/引号/逗号），每请求现取 token；连接 8s / 接收 3min / 请求槽 6+2。

### 2.2 Ghosten Player（Flutter + 原生后端）

- 仓库内**无 Emby 端点**：Dart 通过 method channel 调本机后端，后端做协议。
- 可观察契约：`PlaybackInfo { url, container, subtitles[], others }`，`others` **不透明透传**到每次进度上报。
- 播放事件三态 `start/progress/stop`，10 秒定时且仅在 `playing` 时上报，`dispose` 必发 `stop`。
- 起播点 = `max(skipIntro, lastPlayedPosition)`，若 >95% 时长则回退，避免「继续观看」落在片尾。
- 字幕相对路径自动补后端 baseUrl（让后端代理绕过鉴权/跨域）。

### 2.3 LinPlayer（Go 核心 + Compose 壳）

**组织**：`core/emby/` 一个 `Client` + 一个 `Session`（只有 `Server/Token/UserID/DeviceID/SourceKind`）。所有请求过同一个 `do()`。

**限流**：单 origin 3 并发 + 70ms 节拍 + 429 读 `Retry-After` 全局冷却（`ratelimit.go:16-21, 51-97`）。

**播放**
- PlaybackInfo `POST /Items/{id}/PlaybackInfo?UserId=`，body 是自造 DeviceProfile（`playback.go:64-138`）。
- **`SubtitleProfiles` 必须非空**：文本轨 `Method=External`，图形轨 `Method=Embed`，且 pgs 要**多别名全声明**（`pgssub/pgs/hdmv_pgs_subtitle`）。空表会让服务器把整轨判成 Encode/Drop 且**不下发 `DeliveryUrl`**，表现是「PGS 字幕消失且无提示」（`playback.go:59-95`）。
- **永不请求转码流**：`DirectStreamUrl` 优先，否则自拼 `/Videos/{id}/stream.{container}?static=true&mediaSourceId&api_key`，`TranscodingUrl` 只留诊断（`playback.go:166-188`）。
- **直连地址用 `Range: bytes=0-0` 实测前缀**：原路径与 `/emby` 前缀各探一次，取回 206 的并缓存；失败回原样不挡起播（`playback.go:369-470`）。
- 上报：起播 psid 服务器没给就用 `deviceId+itemId` 兜底；`Stopped` 故意不带 `PlayMethod`（`report.go:26-49, 93-106`）。

**过滤/搜索坑**
- `Studios=<名字>` 在 Emby 4.9.5 上返回全库（要 `StudioIds`）；`SearchTerm` **必须大写 S**，小写被静默忽略返回全库前 N（`lists.go:204-288`、`search.go:68-93`）。
- `Items/Counts` 必须带 `UserId`；`Items/Latest` 返回裸数组。

### 2.4 SwiftPlayer-Android（原生 Kotlin + Media3，与本项目技术栈最接近）

**亮点**
- `DnsProvider.smart`：系统 DNS 失败时改走 DoH（带 60s 缓存 + 120s 系统失败记忆），国内网络访问海外 Emby 的关键（`app/src/main/java/com/swiftplayer/data/net/DnsProvider.kt:19-38`）。
- `diagnose(baseUrl)`：DNS/TCP/HTTP 分层实测并输出可读文本，供「测试连接」失败时展示，替代「检查地址与网络」一句糊（`EmbyApi.kt:65-160`）。
- `pingFast` 1.5s 快速探测（`EmbyApi.kt:177-195`）。
- `EmbyPlaybackSync`：独立 OkHttp（2/3/3/4s 超时）、单线程 scope、5 秒或 5% 阈值节流、seek 立即上报、全静默失败（`EmbyPlaybackSync.kt:19-60`）。
- 播放 URL 三分支：`Path` 非空 → `/Videos/{id}/stream?static=true`；否则 `TranscodingUrl`；再否则 static（`EmbyRepository.kt:256-258`）。
- 字幕只取 `IsTextSubtitleStream && IsExternal` 的轨，URL 模板 `/Videos/{id}/{msId}/Subtitles/{index}/Stream.srt?api_key=`。

### 2.5 EmbyEx（KMP + Ktor）

**组织**：`RemoteEmbyRepository`（网络）+ `EmbyRepositoryImpl`（by 委托 + 离线双源）。

**亮点**
- **动态基址拦截器**：一个 Ktor client 走天下，`HttpSend` 把请求 host/port 改写成 `Session.serverUrl`；登录/探测用 `dontIntercept(host,port)` 显式钉目标（`core/networking/KtorPlugins.kt:63-76`）。
- **401 只让当前 token 失效**：比对「请求头里的 token」与当前 token，避免后台慢请求在重新登录后把新会话踢掉（`KtorPlugins.kt:149-158`）。
- **DisplayPreferences 存首页布局**：`GET/POST /DisplayPreferences/embyex-home?UserId=&Client=`，布局塞进 `CustomPrefs` 的短字符串（`sections="key=1|key=0"`、`top=continue|off`、`cardSize=...`），带 pending 标记做离线补推（`HomeLayoutCodec.kt:14-44`、`HomeLayoutRepositoryImpl.kt:87-134`）。
- 首页各 section 并发 `async`，单节失败降级 `Failed`；`ContinueWatching = Resume + NextUp` 且按 `id` 与 `seriesId` **双键去重**（`RemoteEmbyRepository.kt:64-122`）。
- 播放请求冻结身份：`EmbyPlaybackRequest(serverUrl,userId,accessToken,sessionId)`，上报前 `check` 账号未变（`:259-300, 381-382`）。
- 服务器发现：UDP 7359 广播 `"who is EmbyServer?"`（多网卡逐个广播 + MulticastLock）→ mDNS `_emby._tcp` 兜底（`EmbyUdpDiscovery.jvm.kt:20-35`、`ServerFinderRepoImpl.kt:29-71`）。
- 取流最省事：直接 `/Videos/{id}/stream.{ext}?Static=true&DeviceId=` + 播放器注入 `X-Emby-Token` 头，**不打 PlaybackInfo**（`RemoteEmbyRepository.kt:343-353`）。

### 2.6 JellyCine（KMP + mpv）

**播放决策（GET-first）**
- `forceTranscode = maxStreamingBitrate > 0`；不强制时首选 **GET** `Items/{id}/PlaybackInfo?userId&maxStreamingBitrate&...&enableDirectPlay&...`（**不带 DeviceProfile**，把能力判断交给服务器）；失败再 POST 带 profile；POST 失败再回 GET，三重兜底（`MediaRepository.kt:1769-1862`）。
- URL 构造：走转码的条件是「有码率/高度上限、需要音轨转码、或两端都不支持直连」；否则 `/Videos/{id}/stream` + `static=true`（`supportsDirectPlay==true` 时）。**HLS 完全由服务器 `transcodingUrl` 决定，不自拼 m3u8**（`PlaybackRequest.kt:144-282`）。
- 鉴权二选一：直连走 header，投屏才追加 `api_key`（`PlaybackRequest.kt:110-142`）。

**mpv 配置（`MpvPlayerController.kt`）**
- `hwdec=mediacodec` + `hwdec-codecs=h264,hevc,vp8,vp9,av1`、`vo=gpu-next`、`gpu-context=android`。
- HDR→SDR：`target-prim=bt.709`、`target-trc=bt.1886`、`tone-mapping-mode=hybrid`；否则全 `auto`。
- **播放后读 `video-params/gamma|primaries|sig-peak` 判 HDR**（不是按文件元数据猜），决定 `setSurfaceDataSpace(BT2020_PQ)` 还是 `SRGB`（`:325-335`）。
- 字幕 `sub-ass-override=strip`（只取文本不渲染 ASS 样式）、`FILE_LOADED` 后批量 `sub-add`。
- 外挂字幕三重兜底：`deliveryUrl` → 按 Emby/Jellyfin 规则自拼 → 补 `api_key`（`MPVPlayer.kt:103-156`）。
- 起播提速：`demuxer-lavf-probesize=64KiB`、`demuxer-lavf-analyzeduration=1`。

**上报**：`Sessions/Playing` 成功后 15 秒循环 Progress；暂停/seek 立即补报；Stopped 后触发 `UserDataRefreshSignals`。`playMethod` 由 URL 推断（含 `master.m3u8|transcode` → Transcode、`static=true` → DirectPlay）。

**其他**：**不用** `DisplayPreferences`/`Items/Counts`/`Segments`；片头片尾来自第三方 `api.introdb.app` 与 `api.theintrodb.org`。

### 2.7 OpenEmby TV（Compose TV）

**DeviceProfile 按真机 MediaCodec 探测**（最值得抄的一块，`EmbyApi.kt:945-1135, 1218-1310`）
- `MediaCodecList` 扫 `videoCodecs/audioCodecs/MaxCanvasWidth/supportsDolbyVision`。
- 硬件不支持 HEVC → 只声明 h264；h264 level >62 截断到 62。
- **`CodecProfiles` 显式声明 `truehd/mlp/dca/ac3/eac3` + `AudioChannels ≤ 8`** —— 解决原盘 7.1 被降混。
- **DV 设备时 hevc 的 `VideoCodecTag` 追加 `dvh1|dvhe`** —— 否则服务器强制转码 DV 片源。
- `SubtitleProfiles`：`vtt→Hls`、`vtt/ass/ssa/srt→External`、`subrip→Embed`。

**其他**
- **`DELETE /Videos/ActiveEncodings/Delete?PlaySessionId=`** 主动杀转码会话；转码回退前必调（`:608-620`）。
- ExoPlayer 数据源：`OkHttpDataSource.Factory` 包在 `DefaultDataSource` **内层**，否则 `file://` 本地字幕加载失败（`PlayerScreen.kt:547-566`）。
- **MKV 内嵌字幕 zlib 压缩检测**：用 HTTP `Range` 拉 256KB 头解析 EBML `ContentEncodings`，被压缩的轨改请求服务器 `Stream.srt`（`MkvCompressedSubtitleDetector.kt:9-36`）。
- 外部播放器三件套：probe `Intent` 枚举播放器（排除自身、按 label 排序）→ 拼外链直链（`Static=true` + `api_key`）→ `ACTION_VIEW` + `position` extras + `setPackage` 回退（`ExternalPlayerHelper.kt:24-130`）。
- UDP 7359 发现 + TCP 扫 8096/8920/80/443（128 并发）双段式（`EmbyServerDiscovery.kt:26-45`）。
- 上报：`EventName` 用 `timeupdate`/`Stopped`（Playing 不带）、`PlaybackStartTimeTicks` 用墙钟、9 秒节流。

### 2.8 Serenity（老 TV 项目，MIT）

- Retrofit + Moshi，**无全局拦截器**：`headerMap()` 作为 `@HeaderMap` 每次显式传入，多服务器/多用户天然安全（`EmbyAPIClient.kt:166-175`）。
- **没有 PlaybackInfo**：直链手拼 `/emby/Videos/{id}/stream.{container}?static=true&X-Emby-Token=`；转码手拼 `stream.mkv?...&StartTimeTicks=`。
- **legacy `PlayingItems` 三连**：`POST /Users/{u}/PlayingItems/{id}`（返回 PlaySessionId）、`POST .../Progress`、`DELETE ...`（`UsersService.kt:117-144`）—— 老 Emby 只认这套，可作兼容兜底。
- UDP 7359 发现（`EmbyServerDiscover.kt:30-111`）。

### 2.9 Emby.Mobile 历史源码（Cordova，2017）

- 三层：`emby-apiclient.js`（纯 HTTP SDK）→ `connectionmanager.js`（多服/Connect 登录）→ `playbackmanager.js`（2844 行播放决策）+ 播放器插件。
- **`getUrl` 前缀自适应**：URL 已含 `/emby` 或 `/mediabrowser` 则不重复加（`apiclient.js:500-530`）。
- 直连模板 `Videos/{id}/stream.{container}`（带 `MediaSourceId`/`Tag`/`static`），转码直接用服务器 `TranscodingUrl`，HLS 由 `TranscodingSubProtocol` 决定 mime（`playbackmanager.js:1810-1830`）。
- **WebSocket 进度上报**：连接可用时用 `sendWebSocketMessage("ReportPlaybackProgress")` 替代 HTTP POST（`apiclient.js:3426-3446`）。
- `DisplayPreferences`、`Items/Counts`、`Sync/*` 一整块离线同步。

---

## 3. 横向对比

### 3.1 播放决策与取流

| 项目 | PlaybackInfo | 是否认 DeviceProfile | 直连 URL 来源 | 转码 | 字幕 |
|---|---|---|---|---|---|
| Moonfin | POST（body+query 双写） | 是（builder 生成） | 服务端 Url → 自拼 static | `TranscodingUrl` | DeliveryUrl / 自拼 srt |
| LinPlayer | POST | 是（简洁 profile，必带 SubtitleProfiles） | `DirectStreamUrl` → 自拼，**永不转码** | 仅诊断 | DeliveryUrl → 自拼，图形轨 Embed |
| SwiftPlayer | POST | 否（query 为主） | `Path` → static / TranscodingUrl | 有 | 仅外挂文本 |
| EmbyEx | **不使用** | — | `/Videos/{id}/stream.{ext}?Static=true` | 无 | 播放器容器内解 |
| JellyCine | **GET 优先**，POST 兜底 | GET 不带 profile | `static=true` / 服务端 Url | 条件式 | mpv sub-add + 三重兜底 |
| OpenEmby | POST | 是（**真机 Codec 探测**） | `directStreamUrl` → 自拼 | 有（+ActiveEncodings 清理） | SubtitleConfiguration + zlib 检测 |
| Serenity | **无** | — | 自拼 static | 自拼 mkv | 无 |
| 旧 Cordova | POST | 是（WebView 能力） | 自拼 static | `TranscodingUrl` | `<track>` |
| **本项目** | POST（query 参数 + body DeviceProfile） | 是（**硬编码**编解码列表） | `DirectStreamUrl` / STRM `Path` | 有 | 外挂 vtt/srt + ExoPlayer 内嵌轨 |

### 3.2 鉴权

| 项目 | Header 形态 | Query 双写 | DeviceId | token 传递 |
|---|---|---|---|---|
| Moonfin | `Authorization: Emby Client=..., Token=...` | 图片/流走 `api_key` | UUID 持久化 | header + query |
| LinPlayer | `X-Emby-Authorization` + `X-Emby-Token` | 否 | 由 `ANDROID_ID` 派生 | header |
| SwiftPlayer | `MediaBrowser Client=...` | 否 | 传入构造 | header |
| EmbyEx | `X-Emby-Authorization`（含 UserId/Token）+ 散装 `Emby-*` 头 | `DONT_INTERCEPT` 特例 | UUID 落盘 | header |
| JellyCine | `Authorization` + `X-Emby-Authorization`（`Emby`/`MediaBrowser` scheme 可切） | 直连走 header，投屏走 `api_key` | `jellycine-android-{UUID}` | EncryptedSharedPreferences |
| OpenEmby | 只有 `X-Emby-Token` 参数 | **全 query**（`X-Emby-Client/Device-Name/Device-Id/Client-Version`） | 时间戳派生 | query |
| Serenity | `X-Emby-Authorization` + `X-Emby-Token` | 直链用 `X-Emby-Token` query | 伪唯一 ID | header/query |
| 旧 Cordova | `X-Emby-Authorization` + `X-MediaBrowser-Token` | 否 | 原生下发 | header |
| **本项目** | 7 个 `X-Emby-*` **双写**（v1.7.6 起） | 是 | UUID 持久化 | header + query |

### 3.3 进度上报

| 项目 | 端点 | EventName | 节流 | 特殊处理 |
|---|---|---|---|---|
| Moonfin | Playing/Progress/Stopped | 语义值 | 5s + 在途合并 | 迟到 Stop 重发、psid 合成、离线补 Start |
| Ghosten | 后端代理 | start/progress/stop | 10s 且仅 playing | dispose 必发 stop |
| LinPlayer | 同上 | Stopped 不带 PlayMethod | 由核心层持有 psid | `deviceId+itemId` 兜底 |
| SwiftPlayer | 同上 | Pause/TimeUpdate | 5s 或 5% | seek 立即报 |
| JellyCine | 同上 | 暂停/seek 立即 | 15s 循环 | Stopped 后刷新 UserData |
| OpenEmby | 同上 | `timeupdate`/`Stopped` | 9s | `PlaybackStartTimeTicks` 墙钟 |
| **本项目** | 同上（+ `Sessions/Capabilities/Full`） | 开始/停止 `null`、Pause/Unpause/TimeUpdate | 由播放器进度循环驱动 | — |

### 3.4 服务器发现

| 项目 | UDP 7359 | mDNS | TCP 扫描 |
|---|---|---|---|
| EmbyEx | ✅ 多网卡广播 + MulticastLock | ✅ `_emby._tcp` | — |
| OpenEmby | ✅ 600ms | — | ✅ 8096/8920/80/443，128 并发 |
| Serenity | ✅ 8s 收包 | — | — |
| **本项目** | ❌ | ❌ | ❌（只能手输） |

---

## 4. 本项目现状与缺口

现状（`app/src/main/java/com/yellowgm/emby/data/EmbyApi.kt`，20 个公开方法 / 16 个端点）：

```
/System/Info/Public                 publicInfo
/Users/AuthenticateByName           authenticate
/Users/{id}                         currentUser
/Sessions/Capabilities/Full         registerCapabilities   ← v1.7.6
/Users/{id}/Views                   views
/Users/{id}/Items                   items / search / favorites / episodes
/Users/{id}/Items/{id}              item
/Users/{id}/FavoriteItems/{id}      setFavorite
/Items/{id}/PlaybackInfo            playbackInfo
/Items/{id}/Segments                segments                ← v1.7.7
/Sessions/Playing                   reportStart
/Sessions/Playing/Progress          reportProgress / reportUnpause
/Sessions/Playing/Stopped           reportStop
/Videos/{id}/stream?Static=true     directStreamUrl         ← v1.7.8 STRM 直连
/Videos/{id}/{ms}/Subtitles/{i}     subtitleUrl
```

**缺口（按其它项目使用情况排序）**

| 能力 | 谁在用 | 我们的状态 |
|---|---|---|
| DeviceProfile 真机能力探测 | OpenEmby | ❌ 编解码列表**硬编码** |
| `CodecProfiles` 声道上限 / DV tag | OpenEmby | ❌ 无 → 原盘 7.1 可能被降混、DV 可能被强制转码 |
| `DELETE /Videos/ActiveEncodings` | Moonfin、OpenEmby | ❌ 退出播放后服务器转码会话残留 |
| PlaybackInfo 降级重试 | Moonfin | ❌ 400/422 直接失败 |
| `Items/Resume`、`Shows/NextUp` | Moonfin、EmbyEx、LinPlayer | ❌ 用 UserData 过滤近似 |
| `PlayedItems`（标记已看） | 多数项目 | ❌ |
| `HideFromResume` | Moonfin、EmbyEx、LinPlayer | ❌ |
| `Items/Similar` | Moonfin、LinPlayer、JellyCine | ❌ |
| `Items/Counts` | Moonfin、LinPlayer | ❌ |
| `DisplayPreferences` | EmbyEx、旧 Cordova | ❌ |
| 图片 `quality`/`maxWidth`/DPR 解码 | Moonfin、Ghosten | ⚠️ 用 Coil 默认 |
| DoH 智能 DNS | SwiftPlayer | ❌ |
| 连接诊断（DNS/TCP/HTTP 分层） | SwiftPlayer | ❌ 只有一句错误提示 |
| UDP/mDNS 服务器发现 | EmbyEx、OpenEmby、Serenity | ❌ |
| 外部播放器（Intent 拉起） | OpenEmby、旧 Cordova | ❌ |
| MKV zlib 字幕检测 | OpenEmby | ❌ 内嵌字幕可能静默失败 |
| 请求限流（并发闸 + 429 冷却） | LinPlayer | ❌ |
| 401 只失效当前 token | EmbyEx | ⚠️ 已做空 token 校验，未做 token 比对 |
| 多服务器聚合 | LinPlayer | ✅ v1.5.0 聚合视界（部分） |

---

## 5. 可借鉴清单（按优先级）

### P0 · 低成本高收益（建议下一版本就做）

1. **DeviceProfile 按真机 MediaCodec 生成**（抄 OpenEmby）
   `MediaCodecList` 探测 + 不支持 HEVC 时只声明 h264 + h264 level 截断。
   → 避免「设备能解但服务器以为不能」导致的无谓转码。
   *参考*：`openembytv/app/src/main/java/com/xxxx/emby_tv/data/remote/EmbyApi.kt:1218-1310`

2. **`CodecProfiles` 补声道上限与 DV tag**（抄 OpenEmby）
   声明 `truehd/mlp/dca/ac3/eac3` + `AudioChannels ≤ 8`；DV 设备给 hevc 加 `dvc1|dvhe` tag。
   → 直接解决原盘 7.1 降混与 DV 强制转码两类投诉。
   *参考*：同上 `:1075-1101`

3. **退出播放时清理转码会话**（抄 OpenEmby）
   `DELETE /Videos/ActiveEncodings/Delete?PlaySessionId=`。
   → 我们现在退出播放后服务器 ffmpeg 进程会残留，占 CPU/带宽。

4. **PlaybackInfo 降级重试**（抄 Moonfin）
   400/422/500 时先去掉 `DeviceProfile` 再退到最小 body。
   → 严格服务端（就是公网那台）不会再把整份 profile 判错就失败。

5. **图片质量与解码尺寸**（抄 Moonfin / Ghosten）
   图片 URL 加 `maxWidth`（按布局宽 × DPR、20 像素步进、上限 1024）+ `quality=90`；Coil 侧限制解码尺寸。
   → 列表滚动内存与流量都能降下来。

6. **标记已看 / 从继续观看移除**（多数项目都有）
   `POST|DELETE /Users/{u}/PlayedItems/{id}`、`POST /Users/{u}/Items/{id}/HideFromResume`。
   → 用户可感知的功能补齐。

### P1 · 值得做

7. **`Items/Resume` + `Shows/NextUp`** 替代现在的过滤式「继续观看」，并按 `id` + `seriesId` 双键去重（抄 EmbyEx）。
8. **`Items/Similar`** 详情页「相似推荐」。
9. **连接诊断**（抄 SwiftPlayer `diagnose`）：登录失败时给出 DNS / TCP / HTTP 分层结果，而不是「连接超时，请检查网络」。
10. **DoH 智能 DNS**（抄 SwiftPlayer）：国内网络解析海外 Emby 域名时能救命。
11. **MKV zlib 内嵌字幕检测**（抄 OpenEmby）：Range 拉 256KB 头解析 EBML，被压缩的轨改走服务器 srt。
    → 我们内嵌字幕用 ExoPlayer，遇到 zlib 压缩轨会静默失败。
12. **请求限流**（抄 LinPlayer）：单 origin 3 并发 + 429 `Retry-After` 冷却。
    → 缩略图/列表并发刷新时不易被反代判洪水。

### P2 · 可选/较大改动

13. **`DisplayPreferences` 首页布局同步**（抄 EmbyEx）：布局存 `CustomPrefs` 短编码，带 pending 补推。
14. **UDP/mDNS 服务器发现**（抄 EmbyEx/OpenEmby/Serenity）：省掉手输地址。
15. **外部播放器**（抄 OpenEmby）：probe Intent 枚举 + 外链直链 + `position` extras。
16. **多服务器聚合增强**（抄 LinPlayer）：按 TMDB id 跨服对齐，聚合结果带「哪台失败」。
17. ~~**mpv 引擎**（抄 JellyCine）：硬解/HDR/字幕配置一套，属于换内核级别的大改。~~
    **2026-12-14 决定：暂不引入。** 评估结论见文末「7. 决策记录」。

### 不建议照搬

- **EmbyEx 的「不用 PlaybackInfo」**：简单但不支持多版本、字幕导出、Range 探测，遇到复杂媒体源会退化。
- **Serenity 的 legacy `PlayingItems`**：只在 4.x 以前的老服务器需要，可作为兼容分支备用，不作为主路径。
- **旧 Cordova 的 WebSocket 上报**：现代 HTTP 上报已足够，收益有限。

---

## 6. 复现方式

源码位置：`refs/`（本地参考，不参与版本控制；`refs/README.md` 有索引与许可证说明）

如需重新克隆：

```bash
mkdir -p refs && cd refs
git clone --depth 1 https://github.com/Moonfin-Client/Moonfin-Core moonfin
git clone --depth 1 https://github.com/GhostenEditor/Ghosten-Player ghosten
git clone --depth 1 https://github.com/zzzwannasleep/LinPlayer linplayer
git clone --depth 1 https://github.com/cptbt22/SwiftPlayer-Android swiftplayer
git clone --depth 1 https://github.com/DeFerence3/embyEx embyex
git clone --depth 1 https://github.com/sureshfizzy/JellyCine jellycine
git clone --depth 1 https://github.com/NineWorlds/serenity-android serenity
git clone --depth 1 https://github.com/mathcals/emby-android emby-android
git clone --depth 1 https://github.com/shareven/openemby_tv openembytv
```

许可提示：Moonfin/Ghosten/LinPlayer/SwiftPlayer/EmbyEx/JellyCine 为 GPL/AGPL，Serenity 为 MIT，Emby.Mobile 历史源码为 GPL-2.0，OpenEmby TV 为 **CC BY-NC 4.0（禁止商业用途）**。参考实现思路时注意各自许可约束；本项目是自用客户端，不涉及分发。

---

## 7. 决策记录：为什么暂不换 mpv 播放内核

评估日期：2026-12-14。结论：**保留 Media3，不引入 libmpv。**

### mpv 的实际收益（确实存在）

| 场景 | Media3 现状 | mpv 能力 |
|---|---|---|
| 4K 原盘 DTS-HD MA / TrueHD 音轨 | 设备解不了 → 必须服务器转码，画质降级 | 本地完整解码，可直接播原盘 |
| PGS / VobSub 图形字幕 | 完全不支持 | 支持 |
| ASS 特效字幕 | 只能渲染成裸文本 | 完整还原样式与特效 |
| 杜比视界片源 | 依赖设备，POCO F2 Pro 不支持 → 偏色或失败 | libplacebo 映射到 SDR |
| 音频直通功放 | 有限 | 支持 passthrough |

### 不换的四个理由

1. **耦合太深**：播放器对 ExoPlayer 有 34 处直接 API 调用、19 处类型引用，覆盖 2450 行代码。换成 mpv 等价于把播放控制层重写一遍，现有全部能力（音轨/字幕切换、手势、PiP、小窗、锁定、倍速记忆、Trickplay、方向跟随）都要重新实现并回归测试。
2. **没有触发案例**：目前遇到的黑屏是**服务端 `static` 流不支持 Range**（返回 200 而非 206），属于服务端问题，换内核解决不了。
3. **体积代价**：APK 从 2.8 MB 涨到 30–45 MB（多 ABI 更多），且需要 NDK 构建链。
4. **排障难度**：native 崩溃只能看 tombstone；surface 在横竖屏切换、小窗时重建，生命周期处理容易踩坑。

### 如果将来要上，建议的方式

不要全量替换，用**双引擎兜底**（JellyCine 的做法）：

```
默认 Media3（现有逻辑不动）
  ↓ 解析到音频为 DTS/TrueHD、字幕为 PGS，或播放失败
提示「此片源需要 mpv 引擎」→ 用户确认 → 切 mpv 分支
```

落地路径：抽 `PlaybackEngine` 接口 → Media3 实现迁移（行为不变先跑通）→ 引入 libmpv（arm64 优先）→ 在解析阶段给出切换提示 → 用 4K 原盘做对照测试。预估 2–3 天，风险中等（surface 生命周期与 track 映射）。

### 触发条件

出现以下任一情况时重新评估：

- 片源中 4K 原盘（DTS/TrueHD/PGS）占比明显上升，转码成为常态
- 有具体片源在 Media3 下确认无法播放，且服务器转码也不可用
- 用户需要音频直通到功放
