# Emby · 安卓原生客户端

自建 Emby 服务器的最小可用安卓客户端：登录 → 浏览媒体库 → 详情 → 播放（直连 / 转码）。
已在本机真机（POCO F2 Pro / Android 16）对接 `192.168.1.2:8096` 跑通全流程。

## 技术方案

| 层 | 选型 | 说明 |
|---|---|---|
| 语言 / UI | Kotlin + Jetpack Compose + Material3 | 声明式 UI，Hills 中性单色风格、深浅主题 |
| 构建 | AGP 8.13.2 / Gradle 8.14.3 / JDK 17 / compileSdk 36 / minSdk 26 | 与本地已缓存依赖兼容 |
| 网络 | OkHttp 4.12 + kotlinx.serialization | 手写 Emby REST 客户端，无第三方 SDK |
| 播放 | Media3 (ExoPlayer) 1.4.1 + HLS | 直连 `mp4/mkv` 静态流；不兼容时回退服务器 HLS 转码 |
| 图片 | Coil 3.4 | 用共享 OkHttpClient 拉海报，无海报时渐变占位 |
| 存储 | DataStore Preferences | 记住服务器/账号/Token/设备ID |
| 导航 | navigation-compose | login / browse / library / detail / player / settings |
| 架构 | 单 Activity + 每个屏幕 VM；`EmbyRepository` 持有会话状态 | 手写轻量 DI（`AppContainer`） |

## Emby API 调用链

1. `POST /Users/AuthenticateByName`
   Header `X-Emby-Authorization: MediaBrowser Client="EmbyLite", Device="Android", DeviceId="...", Version="1.0.0"`，body `{"Username","Pw"}` → 取 `AccessToken`、`User.Id`。
2. `GET /Users/{userId}/Views?api_key=...` → 媒体库列表。
3. `GET /Users/{userId}/Items?...&ParentId=...&Recursive=&StartIndex=&Limit=` → 列表分页。
4. `GET /Shows/{seriesId}/Episodes` → 剧集分集。
5. `POST /Items/{itemId}/PlaybackInfo` → 拿到 `MediaSource`：
   - `SupportsDirectPlay=true` 且未强制转码 → 直连
     `GET /videos/{id}/stream?static=true&mediaSourceId=...&PlaySessionId=...&api_key=...`（支持 Range，可拖动）。
   - 否则用返回的 `TranscodingUrl`（HLS `master.m3u8`）。
6. 播放进度上报：`POST /Sessions/Playing`、`/Sessions/Playing/Progress`、`/Sessions/Playing/Stopped`。

判定原则：优先直连原片（画质无损、零服务器负载）；直连失败或用户开启「始终转码」时走服务器 HLS 转码兜底。

## 目录

```
app/src/main/java/com/yellowgm/emby/
├── EmbyApp.kt              Application，构建 AppContainer
├── MainActivity.kt          单 Activity + Compose 根
├── di/AppContainer.kt       OkHttp / Json / Api / Store / Repository
├── data/
│   ├── Models.kt            @Serializable DTO + PlaybackPlan
│   ├── EmbyApi.kt           REST 客户端（含 DeviceProfile 构造）
│   ├── EmbyRepository.kt    会话状态、播放源解析（直连/转码）、进度上报
│   └── SessionStore.kt      DataStore 持久化
└── ui/
    ├── EmbyNavHost.kt       路由
    ├── theme/Theme.kt       Hills 中性主题与本机外观偏好
    ├── common/              卡片、占位图、加载/错误/空态、格式化
    ├── login/               登录（预填服务器/账号）
    ├── browse/              首页（继续观看 + 媒体库）+ 库浏览（网格 / 逐级钻取）
    ├── detail/              详情（播放按钮 + 剧集列表）
    ├── player/              ExoPlayer 全屏播放
    └── settings/            服务器账号卡片、线路管理、分组设置
```

## 发布版本

- 最新：`v1.9.0`（正式签名，约 2.9 MB，包名 `com.lonnnnnng.emby`）
- 下载：<https://github.com/lonnnnnng/emby-lite/releases/latest>
- 发行产物不入库：`releases/` 已在 `.gitignore` 中忽略，APK 仅发布到 GitHub Releases
- 更新日志：[CHANGELOG.md](CHANGELOG.md)
- 竞品实现分析：[docs/emby-clients-analysis.md](docs/emby-clients-analysis.md)
- 播放内核选型：保留 Media3，暂不引入 mpv（决策与理由见分析文档第 7 节）

```bash
adb install emby-v1.9.0.apk   # 从 Releases 页面下载后执行
```


## 测试素材（回归用）

`tools/make-test-media.sh` 可一键生成四段覆盖播放路径的样本（需要 ffmpeg，含 libx264/libx265/dca）：

```bash
./tools/make-test-media.sh test-media
# 然后把 test-media 放进某个媒体库目录，触发扫描：
curl -X POST "http://SERVER:8096/Library/Refresh?api_key=TOKEN"
```

| 样本 | 格式 | 覆盖场景 | 期望行为 |
|---|---|---|---|
| 多音轨字幕测试 | H264 720p + 双 AAC + 内嵌 mov_text + 外挂 SRT | 音轨切换、内嵌字幕、外挂字幕 | 直连；音轨面板 2 条，字幕面板 2 条 |
| 多音轨无字幕测试 | H264 720p + 双 AAC，无字幕 | 字幕空态提示 | 直连；字幕面板显示「没有内嵌或外挂字幕」 |
| HDR测试片 | HEVC Main10 4K，BT.2020 / PQ (HDR10) | HDR 直连、硬件解码 | 直连；走硬件 HEVC 解码并保留 HDR 元数据 |
| 需要转码测试 | HEVC Main10 1080p + DTS 5.1 MKV | 服务器转码兜底 | 服务端转码（`AudioCodecNotSupported`），播放器显示「转码」标识 |

音轨用不同频率（440Hz / 880Hz），字幕用「内嵌…」「外挂…」前缀区分来源，肉眼即可判断走的是哪条路径。

## 构建 & 安装

```bash
cd /Users/long/Documents/DeepseekProjects/emby
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.lonnnnnng.emby.debug/com.yellowgm.emby.MainActivity
```

> 构建需 JDK 17+；本机 Gradle 需用仓库自带 `./gradlew`（8.14.3），系统 `gradle` 为 9.9.4 与 AGP 8.x 不兼容。

## 功能清单

- 登录 / 媒体库浏览 / 剧集详情 / 播放（直连 + 转码兜底）
- **搜索**：首页右上放大镜，名称模糊匹配电影/剧集/单集/音乐，320ms 防抖并隔离过期请求结果
- **收藏**：详情页播放按钮下方可点心形收藏或取消，首页右上心形进入「我的收藏」
- **播放器手势**：单击显隐控制层；双击左/右快退/快进 10s；左右半屏上下滑调音量/亮度；横向滑拖动进度
- **画中画**：控制层「画中画」按钮手动进入；Android 12+ 按 Home 自动缩成小窗（`setAutoEnterEnabled`）
- **音轨切换**：控制层「音轨」面板列出服务器返回的全部音轨（编码/声道/语言），点击后按 `AudioStreamIndex` 重新协商播放源
- **字幕切换**：控制层「字幕」面板列出内嵌/外挂字幕；文本字幕走 ExoPlayer 外挂字幕轨（`SubtitleConfiguration` + Emby `Subtitles/Stream.{srt,vtt}`），图形字幕标注不支持
- **倍速播放**：0.5x / 0.75x / 1x / 1.25x / 1.5x / 2x；长按画面临时倍速（1.5x/2x/3x）
- **播放增强**：定时关闭、播放统计浮层、记忆亮度/缩放/倍速、章节列表、跳过片头片尾、屏幕锁定、应用内小窗、方向跟随视频、下拉刷新、MediaSession 媒体键控制
- **首页**：沉浸式海报支持自动轮播和手动滑动。媒体库横排可左右滑动，每个库按入库时间倒序预览最多 10 部作品，剧集按整剧计数。点击库标题进入完整列表，返回时保留首页和横排位置。
- **继续观看**：首页轮播、续播横排、库内「继续观看」和聚合页先打开详情。剧集定位到所点的季和集，手动点「继续播放」才开播。聚合页按来源账号加载封面。
- **媒体库与选集**：支持按名称、最近添加和发行日期排序，可筛选续播、收藏、未看和已看，保留文件夹入口。剧集详情支持切季、横滑分集和查看当前季全部分集。

## 已实测

- 登录 `emby/password01` @ `192.168.1.2:8096` ✅
- 首页「继续观看」「我的媒体库」（10 个媒体库）✅
- 库 → 剧集 → 详情 → 分集 ✅
- 直连播放（DirectPlay，可拖动进度）✅
- 转码播放（Transcode / HLS，`TranscodingInfo` 存在）✅
- 播放进度上报服务端可见 ✅
- 搜索（输入 Peppa 命中大量单集）✅
- 收藏/取消（服务端 IsFavorite 翻转，收藏页列表联动）✅
- 多账号：手动录入（错误地址报「连接被拒绝」）、登录保存、退出后账号列表、一键切换、重复登录去重、移除账号、重启自动恢复 ✅
- 设置页添加服务器 + 账号备注名（含空格，列表/选择器均显示备注名，副标题保留真实用户名）✅
- 手势：双击快进 +10s、横向拖动 seek、音量 5→9/13、亮度 0.5→0.75 ✅
- 画中画：按钮手动进入 + Home 键自动进入（`mLastReportedPictureInPictureMode=true`）✅
- 字幕渲染管线：用本地 HTTP SRT/VTT 侧载验证，ExoPlayer `onCues` 收到 `SRT CUE VISIBLE` / `VTT PIPELINE OK` ✅（该服务器媒体本身无字幕轨，面板正确显示"没有内嵌或外挂字幕"）
- 音轨面板：正确列出服务器真实音轨（单轨时提示"当前媒体只有一条音轨"并标记默认）✅
- 倍速：切到 2x 后实测媒体推进 ≈2.5x/8s（远高于 1x）✅

## 后续可加（本次未做）

- 图形字幕（PGS/VobSub）烧录转码
- 字幕延迟/字号调节
- 播放历史「已看」标记与续播进度条联动刷新
