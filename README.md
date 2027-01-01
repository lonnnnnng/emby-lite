# Emby Lite

[![最新正式版](https://img.shields.io/github/v/release/lonnnnnng/emby-lite?display_name=tag&style=flat-square)](https://github.com/lonnnnnng/emby-lite/releases/latest)
[![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white)](https://developer.android.com/about/versions/oreo)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.3.20-7F52FF?style=flat-square&logo=kotlin&logoColor=white)](https://kotlinlang.org/)

面向自建 Emby 服务的 Android 客户端。连接自己的服务器后，可以浏览媒体库、管理多个账号、查找作品、播放视频、下载离线观看，也可以将内容投放到局域网中的 DLNA 接收设备。

> 当前源码版本为 **v1.35.20**，`versionCode` 为 `75`。发行版本和更新内容可在 [GitHub Releases](https://github.com/lonnnnnng/emby-lite/releases) 查看。

**快速入口**　[下载 APK](https://github.com/lonnnnnng/emby-lite/releases/latest) · [更新日志](CHANGELOG.md) · [设置项核验](docs/hills-settings-verification.md) · [开发与真机验收](#开发与发布验收)

---

## 目录

- [功能一览](#功能一览)
- [开始使用](#开始使用)
- [项目结构](#项目结构)
- [技术方案](#技术方案)
- [Emby 接口调用](#emby-接口调用)
- [开发与发布验收](#开发与发布验收)
- [测试媒体](#测试媒体)
- [文档索引](#文档索引)
- [兼容与能力边界](#兼容与能力边界)

## 功能一览

| 模块 | 能力 |
| --- | --- |
| **首页** | 继续观看、媒体库快捷入口和分库预览。轮播来源可选随机未看、最新入库、7 分及以上的高分未看或最近更新的剧集，最多展示 5 部带图条目。首页区块顺序与显示状态可按账号保存。 |
| **聚合视界** | 汇总已添加账号的继续观看、收藏与媒体库，可按服务器筛选。聚合搜索按来源展示结果，打开条目时切换到对应账号。 |
| **媒体库与搜索** | 分页网格、文件夹浏览、排序和多条件筛选。支持媒体类型、年份、评分、工作室、标签、观看状态与收藏条件。搜索结果和收藏列表均支持分页，搜索历史可按账号或聚合范围管理。 |
| **详情与人物** | 浏览多季剧集、横向选集和完整选集面板。查看作品介绍、演职人员、人物作品、相册、类似作品、工作室、外部链接、附加内容和媒体规格。可管理收藏、观看状态与续播。剧集可切换季、版本与播放集。管理员操作受账号权限限制。 |
| **播放器** | 基于 Media3 ExoPlayer，支持 Emby 直连或转码、音轨和字幕切换、画中画、章节、进度缩略图、播放列表、续播与下一集连播。播放器设置包括交互手势、方向、字幕外观、缓冲和磁盘缓存。 |
| **离线下载** | 下载电影、单集或整季，支持排队、暂停、继续、重试、批量管理和断网播放。下载任务与播放缓存分开管理。 |
| **DLNA 投屏** | 搜索局域网接收端，投放播放地址并远程控制进度、播放状态和音量。可用控制能力取决于接收设备。 |
| **服务器与偏好** | 自动发现或手动添加 Emby 服务器，可设置服务器图标、备用线路和播放选项，并查看媒体库统计与观看记录。可配置启动页、主题、媒体库、搜索、交互、播放器及缓存策略。 |

### 播放与缓存细节

- 控制层默认在 5 秒无操作后隐藏。可分别配置双击快退／快进、步长、画面滑动手势和横屏状态栏信息。
- 单击切换控制层显示，双击中央可播放／暂停，双击两侧可快退／快进。横滑调进度、左侧竖滑调亮度、右侧竖滑调音量均可单独关闭。横屏状态栏可显示时间、电量和接收速率。
- 常驻倍速范围为 0.1x 至 8.0x，按 0.1x 调整。长按倍速、后台播放、系统画中画和锁屏媒体控制可按偏好使用。
- 支持首选版本、首选音轨与字幕语言。播放中可选内嵌音轨、Emby 文本字幕和支持的 PGS 字幕，也可从系统文件选择器添加本地字幕。文字字幕样式、字号和字体可调，字幕同步按 100 毫秒微调并保存。
- 章节列表、跳过片头／片尾按钮和自动跳过行为可分别配置。自动跳过需要服务器提供对应的章节时间标记。点击控制栏上方的分集标题可查看简介和演职人员。
- 播放缓冲可分别调整内存预算和目标时长。设备内存较低时会自动收紧实际预算。在线播放磁盘缓存可单独配置，且不会和离线文件混用。
- **数据缓存开关决定请求期间是否先展示本机保存的媒体数据。**关闭后页面等待服务器返回，但不会因此清除缓存。需要立即清除时使用独立的「清空数据缓存」按钮。数据与图片缓存分别提供大小、期限和清空操作，期限可选 1 天、7 天、30 天或永不过期，默认 7 天。
- 下一集预加载可选 2、4、8、16、32 或 64 MiB，只用于符合条件的同源直连资源。转码、HLS 和外部地址走常规切集流程。
- 返回桌面时可选择暂停、后台继续或在设备支持时自动进入画中画。后台播放支持通知、锁屏和耳机媒体键；后台仅音频可使用 64／96／128／192 kbps AAC HLS 音频流以降低流量并保留拖动定位，服务器不支持时自动退回客户端停用视频轨的方式。主动退出播放器会结束播放。
- 外观可选择跟随系统、浅色或深色主题，并设置默认颜色、动态取色或背景图，以及视差滑入或景深缩放转场。

## 开始使用

### 安装

从[最新正式版](https://github.com/lonnnnnng/emby-lite/releases/latest)下载 APK 并安装。正式包名为 `com.lonnnnnng.emby`，最低支持 Android 8.0（API 26）。已有同签名版本可以覆盖安装并保留应用数据。

Debug 包使用独立包名 `com.lonnnnnng.emby.debug`，可以与正式版同时安装。

### 连接 Emby

1. 打开 App，填写 Emby 服务地址、端口、用户名和密码。地址可带反向代理路径，例如 `http://emby.local:8096` 或 `https://media.example.com/emby`。
2. 登录后从首页进入媒体库、续播条目或搜索。已有账号可在「服务器」页切换。
3. 添加另一台服务器或账号时，打开「服务器」页并选择新增。可以填写完整 URL，也可以分别输入主机、端口和路径。
4. 需要离线观看时，在详情页选择下载操作，之后从「设置 → 下载」管理任务和已完成文件。

### USB 真机连接开发机上的 Emby

当 Emby 运行在开发机并映射到宿主机 `8096` 端口时，可以通过 ADB 将手机请求转到本机。先确认设备序列号，再执行反向转发：

```sh
adb devices -l
DEVICE_SERIAL='在这里填写真机序列号'
adb -s "$DEVICE_SERIAL" reverse tcp:8096 tcp:8096
```

手机 App 中填写 `http://127.0.0.1:8096`。其他端口请同步修改转发命令和登录地址。投屏时电视或盒子需要能访问 Emby 服务地址，手机上的 `127.0.0.1` 反向转发地址不能供接收端使用。

## 项目结构

```text
app/src/main/java/com/yellowgm/emby/
├── data/                 Emby API、账号会话、仓库、缓存、DLNA 与下载数据层
│   └── offline/          离线任务、续传与后台下载服务
├── di/                   应用依赖装配与图片缓存有效期管理
├── ui/
│   ├── browse/           首页与媒体库
│   ├── aggregate/        多账号聚合视界
│   ├── search/           搜索与分页
│   ├── detail/           详情、季集、片源选择与投屏入口
│   ├── person/           人物与关联作品
│   ├── player/           播放器、播放服务、字幕和控制面板
│   ├── offline/          下载管理
│   ├── settings/         服务器、设置与历史记录
│   └── common/           共用卡片、背景、图标与加载状态
└── ui/EmbyNavHost.kt     Compose 页面路由
```

### 主要运行链路

```mermaid
flowchart LR
    UI[Compose 页面] --> Repo[EmbyRepository]
    Repo --> API[EmbyApi / OkHttp]
    API --> Server[Emby Server]
    Repo --> Store[DataStore / 本地媒体缓存]
    UI --> Player[Media3 播放器]
    Player --> Service[播放前台服务]
    UI --> Downloads[离线下载服务]
    UI --> DLNA[DLNA 接收端]
```

## 技术方案

| 层级 | 实现 |
| --- | --- |
| Android UI | Kotlin 2.3.20、Jetpack Compose、Material 3、Navigation Compose，单 Activity。 |
| 网络与解析 | OkHttp 4.12.0、kotlinx.serialization 1.7.3。`EmbyApi` 负责 REST 请求，`EmbyRepository` 处理账号、会话、媒体数据与播放计划。 |
| 播放 | AndroidX Media3 ExoPlayer 1.4.1，包含 HLS 和 OkHttp 数据源。播放会话由媒体播放前台服务承载。 |
| 图片 | Coil 3.4.0，用于海报、背景、人物图和主题图片。 |
| 本地数据 | DataStore Preferences 保存账号与偏好。账号令牌和用于重新登录的密码由 Android Keystore AES-256-GCM 密钥加密。数据缓存、图片缓存、在线播放缓存和下载文件分别管理。 |
| 构建 | AGP 8.13.2、Gradle Wrapper 8.14.3、JDK 17。`compileSdk` 与 `targetSdk` 为 36，最低 Android API 为 26。Release 使用 R8 shrink 与资源压缩，默认关闭 R8 optimizer。 |

依赖版本表见 [gradle/libs.versions.toml](gradle/libs.versions.toml)。常用源码入口包括 [AppContainer](app/src/main/java/com/yellowgm/emby/di/AppContainer.kt)、[EmbyApi](app/src/main/java/com/yellowgm/emby/data/EmbyApi.kt)、[EmbyRepository](app/src/main/java/com/yellowgm/emby/data/EmbyRepository.kt)、[SessionStore](app/src/main/java/com/yellowgm/emby/data/SessionStore.kt)、[播放服务](app/src/main/java/com/yellowgm/emby/ui/player/PlaybackService.kt)和[导航入口](app/src/main/java/com/yellowgm/emby/ui/EmbyNavHost.kt)。

## Emby 接口调用

下面列出客户端的主要请求链路。所有路径均相对于用户填写的服务器基址，基址允许包含反向代理路径。接口实现以 [EmbyApi.kt](app/src/main/java/com/yellowgm/emby/data/EmbyApi.kt) 为准。

<details>
<summary><strong>连接、登录与媒体浏览</strong></summary>

### 连接与会话

1. 连接探测通过 `GET /System/Info/Public` 读取服务名称、版本和 Server ID。部分 HTTP 或 TLS 失败会追加 `/emby` 路径兼容探测，并沿用当前协议。
2. 登录通过 `POST /Users/AuthenticateByName` 发送用户名与密码，从响应取得 `AccessToken` 和 `User.Id`。后续请求使用 Emby 客户端身份字段和访问令牌。
3. 恢复账号或切换服务器时通过 `GET /Users/{userId}` 校验会话。按校验结果恢复现有登录态或使用本地凭据重新登录。

### 媒体查询

| 场景 | 主要接口 |
| --- | --- |
| 媒体库入口和条目 | `GET /Users/{userId}/Views` 与分页的 `GET /Users/{userId}/Items`。 |
| 收藏 | Items 请求使用 `Filters=IsFavorite`，以 `StartIndex`、`Limit` 和 `TotalRecordCount` 处理分页。 |
| 筛选条件 | `GET /Genres`、`/Years`、`/OfficialRatings` 获取条件；筛选值和观看状态随 Items 查询提交。电影与剧集可以组合类型、年份、官方分级、工作室、标签和收藏状态。 |
| 首页 | `GET /Users/{userId}/Items` 获取轮播，最多请求 20 条并显示最多 5 部有图作品。随机未看使用 `SortBy=Random&Filters=IsUnplayed`，最新入库、高分未看和最近更新剧集分别按 `DateCreated`、`CommunityRating` 和 `DateLastContentAdded` 排序。各库预览使用 `GET /Users/{userId}/Items/Latest?ParentId=…&limit=20`，续播使用 `/Items/Resume`，待播集使用 `GET /Shows/NextUp`。 |
| 搜索 | Items 查询携带 `SearchTerm`、媒体类型、`StartIndex` 和 `Limit`。各来源按需分页，结果按条目 ID 去重，并请求剧集连载状态。 |
| 详情与剧集 | `GET /Users/{userId}/Items/{itemId}` 获取详情，`GET /Shows/{seriesId}/Seasons` 获取季，`GET /Shows/{seriesId}/Episodes?SeasonId=…` 分页获取集。合集、文件夹和完整剧集列表也按服务端总数分页读取。 |
| 推荐与人物 | `GET /Items/{itemId}/Similar` 获取类似作品，Items 查询通过 `PersonIds` 获取人物关联作品。 |
| 图片与附加内容 | `GET /Items/{id}/Images/{type}` 获取图片，`GET /Items/{id}/ThemeMedia`、`GET /Videos/{id}/AdditionalParts` 和 `GET /Items/{id}/SpecialFeatures` 获取相关内容。 |
| 用户状态 | `POST/DELETE /Users/{userId}/FavoriteItems/{itemId}` 管理收藏，`POST/DELETE /Users/{userId}/PlayedItems/{itemId}` 管理观看状态。`POST /Users/{userId}/Items/{itemId}/HideFromResume?Hide=true` 用于移除续播。 |
| 首页布局 | 首页区块开关按账号本地保存，打开设置直接显示。首次从 `GET /DisplayPreferences/EmbyLite-home` 迁移已有偏好，修改时本地生效并通过 `POST` 后台同步服务器。此配置独立于媒体数据缓存开关。 |

</details>

<details>
<summary><strong>播放协商、轨道、进度和预加载</strong></summary>

1. 播放前尝试 `POST /Sessions/Capabilities/Full`，再调用 `POST /Items/{itemId}/PlaybackInfo` 协商媒体源。首个 PlaybackInfo 请求包含 `DeviceProfile`，用户、设备、码率和轨道索引通过查询参数传入。服务器返回 HTTP 400、422 或 500 时，会用简化请求重试一次。
2. 默认选择 Emby 返回的首个媒体源。详情页手动选择优先于版本偏好。未强制转码时优先使用媒体源给出的 HTTP(S) `Path`，例如 STRM 直链。其他直连场景使用 `GET /Videos/{itemId}/stream?Static=true`，需转码时使用服务器返回的 `TranscodingUrl`。直连播放失败后会重新协商转码。鉴权只附加到 Emby 同源请求，并在重定向后重新检查。
3. 直连音轨由 Media3 选择。转码协商会按当前媒体源和首选音轨索引请求 PlaybackInfo。字幕可使用内嵌轨，或从 `GET /Videos/{itemId}/{mediaSourceId}/Subtitles/{streamIndex}/Stream.{srt|vtt}` 获取文本轨。直连 MKV 的 PGS 字幕由 Media3 解码；用户也可通过系统文件选择器添加本地字幕。切换外部字幕时保留当前播放位置和状态。
4. 播放器就绪后调用 `POST /Sessions/Playing`，播放期间每 15 秒上报 `POST /Sessions/Playing/Progress`。离开或替换播放会话时尝试 `POST /Sessions/Playing/Stopped`，请求携带条目、媒体源、播放会话和位置。转码结束时还会尝试 `DELETE /Videos/ActiveEncodings` 释放服务端活动编码资源。
5. 当前集自然结束后可以连播下一集，后台播放时也可继续。开启预加载后，临近片尾且缓冲充足时，为同源直连下一集协商播放计划并预读指定大小的文件开头，默认 16 MiB。转码、HLS 和外部直链仍使用常规播放流程，切集或退出会取消未完成的预读。

自动跳过片头需要有效的 `IntroStart` 和 `IntroEnd` 标记。章节图按原始章节索引请求 `GET /Items/{itemId}/Images/Chapter/{index}`。进度缩略图先请求 `GET /Items/{itemId}/ThumbnailSet` 获取索引，再按媒体源和时间戳请求 `GET /Items/{itemId}/Images/Thumbnail`。

</details>

<details>
<summary><strong>离线下载</strong></summary>

下载时按任务所属账号读取条目的下载权限与媒体源，并请求 `GET /Items/{itemId}/Download?mediaSourceId={sourceId}`。文件通过 `Range` 与强 ETag 的 `If-Range` 续传校验版本、偏移和总大小。完整文件才标记为已完成，内置播放器直接打开本地文件并在设备上保存播放位置。

</details>

## 开发与发布验收

### 开发环境

- JDK 17
- Android SDK 36
- 仓库自带 Gradle Wrapper 8.14.3
- Android 真机

### 构建 Debug 并安装

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug
adb devices -l
DEVICE_SERIAL='在这里填写设备序列号'
adb -s "$DEVICE_SERIAL" install -r app/build/outputs/apk/debug/app-debug.apk
adb -s "$DEVICE_SERIAL" shell am start -n com.lonnnnnng.emby.debug/com.yellowgm.emby.MainActivity
```

### 构建正式版

在本机 Gradle 用户配置中提供下列签名参数，不要把密码或签名文件提交到仓库：

- `embyLiteReleaseStoreFile`
- `embyLiteReleaseStorePassword`
- `embyLiteReleaseKeyAlias`
- `embyLiteReleaseKeyPassword`

执行正式构建与静态检查：

```sh
./tools/release-preflight.sh
```

Release 默认保留代码压缩、混淆和资源压缩，并关闭 R8 optimizer，以降低播放器生成类被优化后闪退的风险。`-PembyLiteReleaseOptimize=true` 仅用于受控对比，正式门禁会拒绝该优化配置。

GitHub Actions 会在 PR、推送到 `main` 和手动触发时运行 Debug 与 Release JVM 单测、两种变体的 lint、Debug 构建、Release instrumentation APK 编译及 Release APK 构建，并确认 Release 仍关闭 R8 optimizer。CI 每次运行都会生成短期临时签名证书，只用于让 Release 变体完成打包，不会使用正式签名证书，也不会安装、发布或上传 APK。CI 归档测试、lint 和本轮 R8 配置报告。正式签名证书、APK 身份及安装回归仍由本机预检和真机门禁核验。

本机预检会运行 JVM 单测、Release lint、Release instrumentation 测试 APK **编译**和正式 APK 构建。它不连接设备，也不执行 instrumentation。随后会核对 APK 与 Gradle 输出元数据中的包名和版本、Release 非 debuggable 状态、单一签名证书指纹、R8 optimizer 关闭状态、mapping 文件和 zipalign，并保存 APK、mapping 及证书摘要。发布证书指纹固定在 [`tools/release-certificate.sha256`](tools/release-certificate.sha256)，如果计划换签名证书，需要先独立核验升级兼容性并同步更新指纹。预检报告写入被 Git 忽略的 `reports/release-preflight/`。

### 发布前真机门禁

使用明确的设备序列号执行覆盖安装和冷启动检查。门禁会自动重跑上述预检，并只安装本轮构建的正式 APK：

```sh
DEVICE_SERIAL='真机序列号' ./tools/release-device-gate.sh --manual-player-smoke
```

脚本会在不清除应用数据的情况下覆盖安装并冷启动。开始人工步骤前，请在播放器设置中开启 `MediaSession`，然后在同一台设备上保持一个有下一集的剧集播放，输入 `PLAYING` 让脚本保存播放中通知和活跃 MediaSession，再完成横竖屏切换、系统媒体键或蓝牙控制及退出播放器，输入 `PASS` 让脚本检查退出后的会话和通知清理。播放中没有活跃 MediaSession、日志检测到 `FATAL EXCEPTION` 或 `VerifyError` 时门禁失败。门禁证据会另存到 `reports/release-gate/`，其中包含本轮预检摘要和签名证书摘要。

`--release-instrumentation` 会实际执行 `connectedReleaseAndroidTest`，Gradle 可能在测试结束时卸载正式包，因此只适合可清理的验收设备。设备日志、APK、mapping 和门禁结果归档在被 Git 忽略的 `reports/release-gate/`。

## 测试媒体

[测试素材脚本](tools/make-test-media.sh) 使用 FFmpeg 生成播放器回归文件，需要 FFmpeg 构建中带有 `libx264`、`libx265` 和 `dca` 编码器。生成后将目录加入测试媒体库，并在 Emby 中扫描：

```sh
./tools/make-test-media.sh test-media
```

| 素材 | 建议检查 |
| --- | --- |
| 多音轨与字幕 | H.264、两条 AAC 音轨、内嵌 MOV_TEXT 和外挂 SRT。用不同音频与字幕内容核对选择结果。 |
| 多音轨无字幕 | 核对音轨切换及字幕面板的无字幕状态。 |
| HDR 样本 | 4K HEVC Main10 / HDR10，用于观察实际解码与 HDR 输出。 |
| 转码样本 | HEVC Main10 + DTS 5.1，用于观察服务器协商后的播放方式。 |

## 文档索引

- [更新日志](CHANGELOG.md)
- [Hills 设置项功能清单](docs/hills-settings-feature-checklist.md)
- [Hills 设置项核验记录](docs/hills-settings-verification.md)
- [Hills 对照功能待办](docs/hills-feature-backlog.md)
- [Android 播放器项目分析](docs/emby-clients-analysis.md)

## 兼容与能力边界

- App 面向 Emby REST API。服务端版本、反向代理、账号权限和媒体元数据会影响实际可用能力。
- 管理员编辑、刷新和删除操作受 Emby 账号权限约束。片头片尾自动识别、章节图、预览缩略图和 HDR 表现需要服务器或媒体文件提供相应数据与能力。
- DLNA 播放地址必须能从电视或盒子访问。寻址、暂停、定位、音量和倍速等控制受接收设备实现影响，不能保证每个设备支持全部操作。
- 直连播放由设备解码器与媒体编码决定。无法直连的资源可能由 Emby 转码，实际画质和流畅度还受网络与服务器性能影响。
- 弹幕服务暂未接入。播放器中的 HDR、解码和章节功能也需要设备、媒体或服务器提供相应支持。
- 投屏不会替代 Emby 服务端。播放文件、转码和授权仍由 Emby 服务器及其媒体存储负责。

---

<div align="center">
  <sub>Emby Lite · 为自建媒体库打造的 Android 播放体验</sub>
</div>
