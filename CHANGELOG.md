# 更新日志

## v1.3.0 — 2026-12-14

### 新增
- **设置页直接添加服务器**：不必先退出当前账号，设置 → 账号管理 →「+ 添加」即可录入新服务器/账号，添加后自动切换
- **账号备注名**：添加时可填备注名，也可在账号管理里随时「备注」修改；列表显示备注名，副标题仍显示真实用户名，方便多服务器区分
- 备注名只影响本机显示，不修改服务器上的用户名

## v1.2.0 — 2026-12-14

### 新增
- **多服务器 / 多账号**：可保存任意数量的 Emby 服务器与账号，登录页展示账号列表，一点即切换
- **手动录入**：服务器地址、用户名、密码全部手动填写，不再依赖预置配置（预置值仅来自本机 Gradle 属性）
- **账号管理**：设置页可切换账号、移除账号（含当前账号），移除仅影响本机
- **自动恢复**：重启应用自动恢复上次账号；Token 失效时用保存的密码静默重登
- **去重**：同一服务器同一用户重复登录只会更新，不会产生重复条目
- **旧数据迁移**：1.1.0 的单账号配置自动迁移到新账号列表

## v1.1.0 — 2026-12-14

首个正式发布版（signed release，R8 混淆 + 资源压缩，2.7 MB）。

### 功能
- **登录**：Emby 服务器地址 + 账号密码，Token 本地持久化
- **媒体库**：首页「继续观看 / 我的媒体库」，库内网格浏览、逐级钻取
- **详情**：海报、年份、时长、简介、剧集列表、继续播放
- **播放**：直连原片（DirectPlay，可拖动）；不兼容时自动回退服务器 HLS 转码
- **搜索**：名称模糊匹配电影/剧集/单集/音乐，300ms 防抖
- **收藏**：详情页收藏/取消，首页进入「我的收藏」，服务端 `FavoriteItems` 同步
- **播放器手势**：单击显隐控制层、双击左右 ±10s、左半屏上下滑亮度、右半屏上下滑音量、横向滑拖动进度
- **画中画**：控制层按钮手动进入；Android 12+ 按 Home 自动缩窗
- **音轨切换**：面板列出服务器真实音轨，按 `AudioStreamIndex` 重新协商
- **字幕切换**：文本字幕外挂加载（Emby `Subtitles/Stream.{srt,vtt}`），图形字幕标注不支持
- **倍速播放**：0.5x / 0.75x / 1x / 1.25x / 1.5x / 2x
- **设置**：服务器信息、始终转码开关、退出登录

### 技术
- Kotlin 2.3.20 · Compose (BOM 2024.10.01) · Media3 1.4.1 · OkHttp 4.12 · kotlinx.serialization
- AGP 8.13.2 / Gradle 8.14.3 / JDK 17 / compileSdk 36 / minSdk 26 / targetSdk 36
- 手写 Emby REST 客户端（登录、Views、Items、PlaybackInfo、Shows/Episodes、Sessions 上报）
- 播放策略：PlaybackInfo 判定 DirectPlay，失败自动降级 HLS 转码

### 验证
真机 POCO F2 Pro（Android 16）对接 Emby 4.10.3.0：
登录 / 10 个媒体库 / 库→剧集→详情 / DirectPlay / Transcode(HLS) / 进度上报 /
搜索 / 收藏 / 手势（seek、音量、亮度）/ 画中画（手动 + 自动）/ 音轨面板 / 字幕面板 / 倍速 2x 全部通过，零崩溃。
字幕渲染管线另用本地 HTTP SRT/VTT 侧载验证（`onCues` 收到 cue 文本）。

### 安装
```bash
adb install releases/emby-lite-v1.1.0.apk
```
> 签名与早期 debug 包不同：若已装 `com.yellowgm.emby` 的 debug 版，需先 `adb uninstall com.yellowgm.emby`。
> debug 构建自本版起包名为 `com.yellowgm.emby.debug`，可与正式版共存。

### 签名
- Keystore：`~/.android/emby-lite-release.jks`（alias `emby-lite`）
- 证书 SHA-256：`1672a65e0d536d138d174dbbe4bc374e4833bf3fefaa53fa32453aaa73aadef1`
- SHA-256（APK）：`d541dcc640d249e06eae66567981beff6f0db3733e270c606c869c4716cffe0a`
