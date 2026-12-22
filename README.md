# Spotify 状态栏沉浸 (LSPosed 模块)

仅针对 **Spotify (`com.spotify.music`) 播放页面（Now Playing）** 的顶部状态栏做完全透明沉浸处理，去除顶部深色背景/遮罩断层，让专辑封面渐变自然延伸到状态栏和挖孔区域。

## 原理与特性

- **无侵入、无 UI、低耦合**：纯 Hook 模块，使用传统 Xposed API 82，兼容所有主流 LSPosed 分支。
- **仅作用于播放页**：通过匹配 `NowPlaying` 相关 Activity（不改动首页、搜索、音乐库）。
- **多层兼容处理**：
  - 将 `statusBarColor` 设为透明，并拦截 `PhoneWindow.setStatusBarColor` 防止被覆盖
  - 关闭 Android 10+ 的 `isStatusBarContrastEnforced`（系统强制对比度遮罩）
  - 启用 Android 11+ `setDecorFitsSystemWindows(false)` 与挖孔区延伸（`LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES`）
  - 清除系统 `statusBarBackground` 视图及顶部与状态栏等高的纯色遮罩 `View`（保留原有按钮位置，不遮挡顶部返回/更多按钮）

## 构建方式

### 方式 1：GitHub Actions（推荐）
将本目录推送到 GitHub 仓库后，进入 **Actions → Build APK** 即可自动编译并下载 `SpotifyStatusBarImmersive-debug.apk`。

### 方式 2：本地命令行
需要安装 **JDK 17** 与 **Android SDK (API 35)** 并设置 `ANDROID_HOME`：

```bash
gradle :app:assembleDebug
```

输出路径：`app/build/outputs/apk/debug/app-debug.apk`

## 安装与使用

1. 安装编译好的 APK。
2. 打开 **LSPosed 管理器**，启用 **Spotify 状态栏沉浸**。
3. 勾选作用域：**Spotify (`com.spotify.music`)**（已通过 `xposedscope` 预设）。
4. 强行停止并重新打开 Spotify，进入播放页面即可查看效果。

## 排查

如果更新 Spotify 后某个版本仍存在顶部黑条，可以在 LSPosed 日志中筛选 `SpotifyImmersive` 查看实际命中的 Activity 名称和遮罩清除日志。
