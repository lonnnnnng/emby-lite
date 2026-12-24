# Emby Lite · Android 客户端

Emby Lite 是面向自建 Emby 服务器的原生 Android 客户端。登录自己的服务器即可浏览媒体库、跨账号查看收藏和续播、选集，以及通过 Media3 播放。首页和详情页会从海报或头图取色，支持跟随系统、浅色和深色主题。

[下载正式 APK](https://github.com/lonnnnnng/emby-lite/releases/latest) · [更新日志](CHANGELOG.md)

## 功能清单

| 功能 | 当前实现 |
| --- | --- |
| 首页 | 在「设置 → 媒体库 → 轮播内容来源」选择随机未看、最新入库、高分未看（7 分及以上）或剧集最近更新，最多显示 5 部。提供下拉刷新、续播和下一集区块独立重试。媒体库快捷入口和分库预览共用按账号保存的顺序与显隐设置。 |
| 媒体库 | 分页网格与文件夹浏览。支持名称、入库时间、更新日期、公众评分和发行日期排序。电影、剧集可按类型、年份、官方分级、工作室和标签组合筛选，并叠加继续观看、已看、未看或仅收藏条件。可按账号和媒体库记忆排序和筛选，调整海报大小、评分和未看角标。剧集卡片可打开整剧或单集详情，单集头图可选整剧、当前季或当前集。 |
| 搜索与收藏 | 搜索页自动聚焦，提交后按选择的媒体类型查询，每个来源按需分页读取结果。历史可按账号或聚合范围保存和清空。点结果进入详情，可选显示分辨率、HDR、杜比视界和码率。收藏页及聚合收藏按需分页，并遵循海报评分显示设置。详情可管理收藏、观看状态与续播。 |
| 详情与选集 | 先显示剧集详情，按需加载当前季和切换后的季。续播入口定位到指定季集并显示时间。可横滑选集或打开选集面板。多版本资源可在详情选片源，电影可在更多菜单查找其他服务器上的同片。合集、文件夹和季分集按服务端总数读取完整内容。按服务器数据展示演职人员、人物作品、相册、类似作品、工作室、外部链接、附加内容和媒体规格。 |
| 聚合视界 | 按已保存账号汇总继续观看、收藏和媒体库，支持按来源筛选和单区重试。顶部搜索默认查询所有对聚合可见的服务器，并按来源展示。打开条目时先激活对应账号。 |
| 服务器与设置 | 支持局域网查找、手动登录、多账号切换、备用线路和连接诊断。线路可单独或一起测速，验证同一 Emby Server ID，并可启用按顺序启动回退。服务器页可先连接地址再登录，长按卡片管理账号资料、聚合显示和播放选项，查看媒体库统计与观看记录。可配置启动页、首页区块、外观、媒体展示和播放偏好。 |
| 播放 | 支持直连与服务端转码、续播、播放列表、上下集切换和自然播完后连播。播放列表打开时定位当前集，也可从「更多」将片源交给设备上兼容的外部播放器。 |
| 下载 | 在电影或单集的「更多操作」中下载所选原文件版本，在「设置 → 下载」管理。支持单任务后台排队、仅 Wi-Fi、暂停、续传、重试、取消和删除。「已完成」可断网播放，播放位置保存在本机。 |
| 详情更多操作 | 从头播放、交给外部播放器、DLNA 投屏、搜索其他服务器片源、下载及移除续播。剧集操作针对所选单集。管理员可编辑资料、图片和字幕或提交刷新，允许删除的条目会显示带确认的删除操作。 |
| 轨道与字幕 | 开播时可应用首选音频与字幕语言，播放中可切换音轨或字幕。字幕支持直连 MKV 内嵌 PGS、内嵌文本轨、Emby 提供的文本字幕和通过系统文件选择器添加的本地字幕。 |
| 播放控制 | 支持全屏填充、系统画中画、锁定控制、视频截图、播放统计、章节、定时暂停和手动跳过片头。点击进度条上方的分集标题可查看剧情简介与演职人员。字幕同步可按 100 毫秒调节并保存到下次播放。可选中央播放／暂停和两侧快退／快进按钮，长按后可横滑调节临时倍速。服务器提供预览图时可显示进度缩略图。横屏可选择显示时间、电量与应用接收速率，竖屏使用系统状态栏。 |

播放器单击显隐控制层，默认双击两侧快退或快进 10 秒，双击中间播放或暂停。两个双击手势可分别关闭，快退和快进步长各自可调。进度条和画面横滑在拖动时显示目标预览，松手后执行一次定位。横滑调进度、左侧竖滑调亮度、右侧竖滑调音量可分别关闭。播放时控制层会在 5 秒后自动隐藏。常驻倍速范围为 0.1x–8.0x，步长 0.1x。可选长按画面临时切到 1.5、2 或 3 倍，并分别设置是否记忆亮度和缩放。可选显示中央播放／暂停和两侧快退／快进按钮，长按倍速期间可横滑调节临时速率。返回桌面时可选择暂停、后台继续播放，或在支持的设备上自动进入画中画。后台模式支持锁屏与通知中的播放控制、耳机媒体键，主动退出播放页会停止播放。播放方向可跟随视频、固定横竖屏、使用传感器横竖屏或完全跟随传感器。

播放器设置支持版本偏好、章节显示策略、自动跳过片头、可选的下一集预加载、文本字幕样式与字号、自定义字体，以及 Exo 播放诊断导出。媒体库设置可查看和清空 Coil 磁盘与内存图片缓存，默认有效期为 7 天，也可选 1、7、30 天或永不过期。

当前视频使用 Exo 内存缓冲，前方时长目标可配置为 30–600 秒，默认 300 秒，字节预算可配置为 50 MiB–1 GiB。运行时还会按设备堆上限限制预算，低内存设备最多使用 128 MiB。实际缓冲量也受网速和服务端输出速度限制。起播及定位后恢复的门槛为 0.5 秒，播放中缓冲耗尽后的恢复门槛为 2 秒。普通设备保留约 15 秒回看数据，直连和转码均生效。诊断导出会记录缓冲策略与加载启停时的前方缓冲量，便于区分客户端停止加载和数据源供给不足。

PGS 字幕可用于内核能解码的直连 MKV。弹幕入口当前显示暂不支持提示。HDR、解码、转码和缩略图的实际表现取决于设备、片源和服务器能力。

## 安装与连接

当前正式版为 `v1.35.3`（`versionCode 58`），支持 Android 8.0（API 26）及以上。正式包名为 `com.lonnnnnng.emby`，同签名旧版可覆盖安装。Debug 应用使用独立包名 `com.lonnnnnng.emby.debug`。[正式版下载](https://github.com/lonnnnnng/emby-lite/releases/latest)

设置项与 Hills 的对照、实现链路、已验证范围及当前差异见[设置核验记录](docs/hills-settings-verification.md)。

1. 在 App 中填写自己的服务器地址和 Emby 用户名、密码。地址带上实际端口和反向代理路径，例如 `http://emby.local:8096` 或 `https://media.example.com/emby`。
2. 登录后默认进入首页，选择媒体库、续播或搜索。启动页可改为聚合视界或服务器列表。已有账号可在「服务器」页切换。
3. 添加其他 Emby 账号时，点「服务器」右上角的加号。可以粘贴完整 URL，也可以分开填写地址、端口和路径。连接检测通过后填写显示名称和登录凭据。
4. 下载完成后，可以在「设置 → 下载」打开并播放文件。系统结束进程或用户强制停止 App 后，未完成任务会保留已下载的部分，可手动继续。

如果 Emby 跑在开发机上，且已将服务映射到宿主机的 8096 端口，USB 真机可以通过 ADB 转发访问。

```sh
adb devices -l
device_serial='在这里填真机序列号'
adb -s "$device_serial" reverse tcp:8096 tcp:8096
```

在手机 App 中填 `http://127.0.0.1:8096`。使用其他端口时相应修改转发命令和登录地址。

## 技术方案

| 层 | 当前方案 |
| --- | --- |
| Android 与 UI | Kotlin 2.3.20、Jetpack Compose（BOM 2024.10.01）、Material 3。单 Activity，通过 Navigation Compose 注册路由，页面使用 ViewModel 管理状态和请求生命周期。 |
| 会话与数据 | `AppContainer` 装配依赖，`EmbyRepository` 管理活动会话、账号与线路、媒体列表缓存和播放计划。 |
| HTTP | `EmbyApi` 通过 OkHttp 4.12.0 调用 Emby REST，使用 kotlinx.serialization 解析；主 HTTP 客户端包含并发限制、GET/HEAD 的有限重试和 DNS 回退。 |
| 播放 | Media3 ExoPlayer 1.4.1，带 HLS 模块。网络媒体使用基于应用 OkHttp 客户端的媒体数据源，本地字幕通过 Android 文件 URI 读入。 |
| 图片 | Coil 3.4.0 加载服务器海报、背景图和人物图。首页和详情可使用主题底色、头图取色或模糊背景图。 |
| 本地存储 | DataStore Preferences 保存账号与偏好。账号凭据含令牌和用于重登的密码，由 Android Keystore 的 AES-256-GCM 密钥加密。兼容旧账号数据迁移。离线文件及其任务索引使用应用私有目录，由 `dataSync` 前台服务下载。 |
| 构建 | AGP 8.13.2、Gradle Wrapper 8.14.3、Java/JVM 目标 17。compileSdk 和 targetSdk 均为 36，Release 启用 R8 和资源压缩。 |

主要入口在 [AppContainer](app/src/main/java/com/yellowgm/emby/di/AppContainer.kt)、[EmbyApi](app/src/main/java/com/yellowgm/emby/data/EmbyApi.kt)、[EmbyRepository](app/src/main/java/com/yellowgm/emby/data/EmbyRepository.kt)、[SessionStore](app/src/main/java/com/yellowgm/emby/data/SessionStore.kt)、[导航](app/src/main/java/com/yellowgm/emby/ui/EmbyNavHost.kt)和[播放器](app/src/main/java/com/yellowgm/emby/ui/player/PlayerScreen.kt)。依赖版本见 [Gradle version catalog](gradle/libs.versions.toml)。

## Emby 调用链

下面的路径相对于登录后使用的服务器基址。基址可包含反向代理路径。

### 连接、认证与浏览

1. 登录先 `GET /System/Info/Public` 读取服务器名称、版本和 ID。部分 HTTP 或 TLS 错误会触发追加 `/emby` 路径的兼容探测，沿用原连接协议。
2. `POST /Users/AuthenticateByName` 发送 `{"Username":"<username>","Pw":"<password>"}`，从响应取得 `AccessToken` 和 `User.Id`。客户端身份通过 `X-Emby-Authorization` 等字段发送。构建版本与请求身份版本分开维护，身份字段以 [EmbyApi](app/src/main/java/com/yellowgm/emby/data/EmbyApi.kt) 中的常量为准。
3. 恢复或切换账号时以 `GET /Users/{userId}` 校验会话，各流程会按校验结果尝试用本地保存的凭据重新登录。同源 REST 请求会补充活动会话的客户端身份，图片与播放地址也会按各自请求使用 `api_key` 或鉴权头。

| 场景 | 请求与主要数据 |
| --- | --- |
| 媒体库 | `GET /Users/{userId}/Views` 获取库入口，`GET /Users/{userId}/Items` 查询和分页。收藏页和聚合收藏使用 `Filters=IsFavorite`，按 `StartIndex`、`Limit` 分页并读取 `TotalRecordCount`。`GET /Genres`、`/Years`、`/OfficialRatings` 读取当前库的候选条件，选中后随列表请求发送 `GenreIds`、`Years`、`OfficialRatings`，与 `Filters` 和排序共同生效。 |
| 首页与搜索 | 顶部轮播用 `GET /Users/{userId}/Items` 请求最多 20 部作品，显示最多 5 部有图作品。随机未看用 `SortBy=Random&Filters=IsUnplayed`，按线路、账号和本地日期在进程内复用结果。最新入库、高分未看和剧集最近更新分别按 `DateCreated`、`CommunityRating` 和 `DateLastContentAdded` 排序。各库「最新入库」使用 `GET /Users/{userId}/Items/Latest?ParentId=…&limit=20`，继续观看使用 `GET /Users/{userId}/Items/Resume`，接下来看使用 `GET /Shows/NextUp`。搜索用 Items 的 `SearchTerm`，按服务器通过 `StartIndex` 和 `Limit` 分页，并按组内条目 ID 去重，同时请求剧集连载状态。 |
| 详情、分集与推荐 | `GET /Users/{userId}/Items/{itemId}` 获取详情，`GET /Shows/{seriesId}/Seasons` 读取季目录，`GET /Shows/{seriesId}/Episodes?SeasonId=…` 分页读取目标季。指定集、续播查询及剧级 `GET /Shows/NextUp?SeriesId=…` 用于确定初始季。合集、文件夹和需要完整展示的剧集子项使用 Items 的 `StartIndex`、`Limit` 分页读取。打开播放器完整列表或兼容缺季目录的服务器时可读取整剧分集。`GET /Items/{itemId}/Similar` 获取类似作品。人物作品使用 Items 的 `PersonIds`。 |
| 图片与附加内容 | 海报、背景图等使用 `GET /Items/{id}/Images/…`。主题媒体、多段影片、花絮分别走 `GET /Items/{id}/ThemeMedia`、`GET /Videos/{id}/AdditionalParts` 和 `GET /Items/{id}/SpecialFeatures`。 |
| 用户状态 | `POST/DELETE /Users/{userId}/FavoriteItems/{itemId}` 写入或取消收藏，`POST/DELETE /Users/{userId}/PlayedItems/{itemId}` 标记已看或未看。移除续播使用 `POST /Users/{userId}/Items/{itemId}/HideFromResume?Hide=true`。 |
| 首页布局 | `GET/POST /DisplayPreferences/EmbyLite-home` 读写用户偏好，使用 `Client=EmbyLite` 和 `CustomPrefs.homeSections`。 |

### 播放协商、流地址与进度上报

1. **协商片源**。读取条目后尝试 `POST /Sessions/Capabilities/Full`，再请求 `POST /Items/{itemId}/PlaybackInfo`。首个请求体包含 `DeviceProfile`，用户、设备、码率和轨道索引放在查询参数。若返回 HTTP 400、422 或 500，改用只含 `UserId` 的请求体重试一次。
2. **选择播放地址**。默认使用服务器返回的首个 `MediaSource`。详情手动选择优先于分辨率偏好，指定版本的 ID 随协商和转码重试传递。未强制转码时优先使用媒体源的 HTTP(S) `Path`，例如 STRM 直链。其余情况下，源支持直连且未强制转码，或服务器未返回 `TranscodingUrl` 时，使用 `GET /videos/{itemId}/stream?Static=true`。其他情况使用服务器返回的 `TranscodingUrl`。播放器只向 Emby 同源请求附加鉴权头，重定向后重新检查。如果计划标记为直连且 Media3 播放失败，会以强制转码重新协商。
3. **选择轨道**。直连时由 Media3 选择音轨。开播协商若需要转码，按当前媒体源和首选音轨索引重新请求 `PlaybackInfo`。直连 MKV 的 PGS 字幕由 Media3 解码并作为位图呈现。文本字幕可使用播放器可用的内嵌轨，或从 `GET /Videos/{itemId}/{mediaSourceId}/Subtitles/{streamIndex}/Stream.{srt|vtt}` 附加。切换外部字幕时保留播放位置和播放状态。
4. **同步播放状态**。播放器就绪后调用 `POST /Sessions/Playing`，播放期间每 15 秒调用 `POST /Sessions/Playing/Progress`，离开或切换播放会话时尝试调用 `POST /Sessions/Playing/Stopped`。上报携带 `ItemId`、`MediaSourceId`、`PlaySessionId` 和 `PositionTicks`。转码会话还会尝试 `DELETE /Videos/ActiveEncodings` 释放服务端资源。
5. **连播下一集**。当前集自然播完后，播放器服务连播下一集，后台播放时亦如此。启用预加载后，当前集临近片尾且缓冲充足时，为下一集协商直连播放，并按设置预读 2、4、8、16、32 或 64 MiB 的文件开头，默认 16 MiB。切到匹配的下一集会使用这份播放计划和缓存。转码、HLS 和第三方直链走常规播放路径，切集或退出会取消预读请求。

服务器具备相关元数据时，从详情或 PlaybackInfo 的 Chapters 读取 IntroStart 和 IntroEnd。自动跳过片头需要两个有效标记。章节列表展示可定位的普通章节，按原始章节索引请求 `GET /Items/{itemId}/Images/Chapter/{index}`。搜索开启画质标签时在原 Items 请求中附加 MediaStreams。进度缩略图通过 `GET /Items/{itemId}/ThumbnailSet` 获取预览索引，再按媒体源和时间戳从 `GET /Items/{itemId}/Images/Thumbnail` 获取单帧。

### 离线下载

使用任务所属账号读取条目的 `CanDownload` 和 `MediaSources`，再请求 `GET /Items/{itemId}/Download?mediaSourceId={sourceId}`。首版下载服务器的原始文件。续传时用 `Range` 和强 ETag 的 `If-Range` 校验版本、起始字节与总长度。文件写完才进入「已完成」，内置播放器直接读取本地文件并保存本地进度。字幕可使用设备支持的内嵌轨或手动导入的本地字幕。

## 本地开发与验证

安装 JDK 17 和 Android SDK 36，从仓库根目录用自带 Gradle Wrapper 运行。

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug
adb devices -l
device_serial='在这里填真机序列号'
adb -s "$device_serial" install -r app/build/outputs/apk/debug/app-debug.apk
adb -s "$device_serial" shell am start -n com.lonnnnnng.emby.debug/com.yellowgm.emby.MainActivity
```

项目另有 Android Keystore 设备测试，可在可清理的验收真机上运行 `./gradlew :app:connectedReleaseAndroidTest`。正式变体默认使用 R8 shrink、改名和资源压缩，同时关闭 optimizer，避免 Compose 播放器生成类发生横向合并。`-PembyLiteReleaseOptimize=true` 仅用于受控对比，正式门禁会检查并拒绝这类 APK。如需本地构建正式包，在本机 Gradle 用户配置中提供 `embyLiteReleaseStoreFile`、`embyLiteReleaseStorePassword`、`embyLiteReleaseKeyAlias` 和 `embyLiteReleaseKeyPassword`，再运行 `./gradlew :app:testDebugUnitTest :app:lintRelease :app:assembleRelease`。

发布前使用 `DEVICE_SERIAL=<真机 serial> ./tools/release-device-gate.sh --manual-player-smoke`。脚本会确认 APK 包名、R8 已关闭 optimizer、mapping 与配置文件齐全，覆盖安装而不清理应用数据，冷启动正式包并持续采集 logcat。它会等待操作者在同一台真机完成详情进入、起播、横竖屏切换和退出播放器，发现 `FATAL EXCEPTION` 或 `VerifyError` 时以非零状态结束。发布流程应在门禁通过后再打正式标签。`connectedReleaseAndroidTest` 另有 `--release-instrumentation` 选项，但 Gradle 可能在测试收尾卸载正式包，只能用于可清理的验收设备。APK、mapping、R8 配置、冷启动截图和设备日志保存在被 `.gitignore` 排除的 `reports/release-gate/` 下。

历次发行功能见 [CHANGELOG.md](CHANGELOG.md)，后续开发与真机验收见 [待实现功能清单](docs/hills-feature-backlog.md)。

### 播放回归素材

[生成脚本](tools/make-test-media.sh) 需要带 `libx264`、`libx265` 和 `dca` 编码器的 FFmpeg。运行后将输出目录加入测试媒体库，通过 Emby 管理界面扫描。

```sh
./tools/make-test-media.sh test-media
```

| 素材 | 回归检查 |
| --- | --- |
| 多音轨字幕测试 | H.264 + 双 AAC、内嵌 MOV_TEXT 与外挂 SRT。用 440 Hz 和 880 Hz 区分音轨，用字幕文字区分来源。 |
| 多音轨无字幕测试 | H.264 + 双 AAC。核对音轨切换和字幕空态。 |
| HDR 测试片 | 4K HEVC Main10 / HDR10。观察实际解码方式和 HDR 输出。 |
| 需要转码测试 | HEVC Main10 + DTS 5.1（MKV）。观察服务器实际返回的播放方式。 |

播放器选型和竞品对照的历史背景见 [Emby 客户端分析](docs/emby-clients-analysis.md)。
