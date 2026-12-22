<div align="center">

# XHoldSpeed

**给安卓版 X（Twitter）补上丝滑的「长按视频 2x 倍速 + 左右滑自由调速」插件**

[English](README.md) · [简体中文](README_zh-CN.md)

[![Platform](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)](https://developer.android.com/)
[![Xposed](https://img.shields.io/badge/Xposed-API%2082-5C6BC0)](https://github.com/LSPosed/LSPosed)
[![Target](https://img.shields.io/badge/X%20(Twitter)-12.18.0--release.0-1D9BF0?logo=x&logoColor=white)](https://github.com/crimera/piko)
[![License](https://img.shields.io/badge/License-GPL--3.0-blue.svg)](LICENSE)
[![Build](https://img.shields.io/badge/CI-GitHub%20Actions-2088FF?logo=githubactions&logoColor=white)](.github/workflows/build.yml)

*安卓 X 一直没有像 YouTube / B站 / iOS X 那样的长按屏幕倍速，甚至连大名鼎鼎的 [Piko](https://github.com/crimera/piko) 也没有。*  
*于是我们干脆自己写了一个，**免 Root / Root 都能用**，还能直接和 Piko 叠加二合一。*

</div>

---

## ✨ 核心功能（人话版）

| 功能 | 效果说明 |
| :--- | :--- |
| **长按 `0.32s` → 秒切 `2.0x`** | 在信息流、帖子详情、全屏视频画面上按住不动 0.32 秒，直接 2 倍速播放。 |
| **不松手左右滑 → 自由切档** | 按住期间左右滑动，在 **`1.5x / 2.0x / 2.5x / 3.0x`** 四档间顺滑切换（带棘轮防抖）。 |
| **顶部高颜值悬浮胶囊** | 屏幕顶部居中弹出半透明黑底圆角胶囊，当前档位亮蓝 `#1D9BF0` 高亮，松手自动消失。 |
| **细腻震动反馈** | 触发长按给一下轻震，每切换一档给一下清脆“滴答”短震。 |
| **防误触设计** | 自动排除顶部状态栏（`48dp`）和底部进度条/操作栏（`64dp`）；滑偏超过 `20dp` 或双指操作自动取消，绝不影响刷推和拖进度条。 |
| **松手自动还原，不误暂停** | 松手立刻恢复视频原本速度，并吞掉抬手点击（不会一松手把视频暂停）；切后台 `onPause()` 也会强制复原。 |
| **拦截外部重置** | 按住加速期间，就算 X 播放器内部尝试把速度重置回 `1.0x`，也会被挡下来。 |
| **开启 XLite 视频 Tab 原生开关** | 存在 `com.x.video.tab.l` 时自动将 `xlite_video_playback_speed_hold` 覆写为 `true`。 |
| **绝对线程安全** | 通过 X 播放器自带的 `d0.l0(new v(new r2(speed)))` 线程派发机制设速，杜绝跨线程崩溃。 |

### 手势怎么用（一张图看懂）

```text
  [ 视频画面任意位置（避开顶栏和底栏） ]
        │
   单指按住 0.32 秒 ──► ⚡ 2.0x ▶▶   （轻震一下，自动屏蔽原版长按菜单）
        │
   按住往左滑 ◄───────►  1.5x
   按住往右滑 ────────►  2.5x ──► 3.0x  （每滑 36dp 切一档，清脆短震）
        │
   松开手指 ──────────►  立刻恢复原速（不误暂停）
```

---

## 📦 兼容与路线

- **已精确适配**：`com.twitter.android` **`12.18.0-release.0`**（ExoPlayer2 混淆类 `support.d0` / `support.v` / `exoplayer2.r2` / `support.q1`，及 XLite `com.x.video.tab.l.a()`）。
- **其他版本兜底**：找不到精确类时，自动尝试挂钩未混淆的 `ExoPlayerImpl.setPlaybackSpeed(float)`。
- **支持系统**：Android 8.0+（已在 Android 16 / HyperOS 3 环境打包验证）。
- **两种玩法都行**：
  - **已 Root**：LSPosed / Vector 直接勾选作用域 `com.twitter.android`。
  - **未 Root**：用 [JingMatrix/LSPatch](https://github.com/JingMatrix/LSPatch) 便携模式直接打进 APK！
  - **完全体二合一**：先用 `Morphe CLI + crimera/piko` 给 X 打满去广告/强制下载/翻译/链接净化补丁，再把 `XHoldSpeed` 用 LSPatch 嵌进去！

---

## 🚀 安装教程

### 方式一：Root（LSPosed / Vector）
1. 从 [Releases](../../releases) 下载 `XHoldSpeed-v2.0.0.apk` 并安装。
2. 在 LSPosed / Vector 管理器中启用 **XHoldSpeed**。
3. 勾选作用域 **X（`com.twitter.android`）**。
4. 强停 X 后重新打开即可。

### 方式二：免 Root（JingMatrix LSPatch，可叠加 Piko）
1. 准备官方 X 安装包（或已用 Piko 打好去广告/下载/翻译补丁的 X 安装包）。
2. 用 [JingMatrix/LSPatch](https://github.com/JingMatrix/LSPatch) CLI 嵌入（需 JDK 21+）：
   ```bash
   java -Xmx6144m -jar lspatch-v1.2-492-release.jar \
     input-x.apk \
     -m XHoldSpeed-v2.0.0.apk \
     -l 2 \
     -o out/ -f -v
   ```
3. 先卸载手机原版 X（因重签后签名不同，无法直接覆盖），再安装 `out/` 目录里的成品 APK。
4. 登录时若 Google 一键登录被拦截，直接用 **X 用户名/邮箱 + 密码** 登录即可。

---

## ❓ 常见问题与排查

- **视频没反应怎么办？**  
  连接电脑执行 `adb logcat -s XHoldSpeed` 查看实时日志：
  - 看到 `mode=X12.18-Exact` 表示精确 Hook 生效；
  - 看到 `HOLD 2.0x activated on 1 player(s)` 表示长按成功触发。
- **会封号吗？**  
  本模块只在本地改播放器倍速，不请求任何额外接口、不改账号数据。但任何第三方重签客户端理论上都违反 X 服务条款，高价值主号请知情自担。
- **想适配新版 X？**  
  欢迎提 Issue（选 **X (Twitter) Version Adaptation** 模板），附上版本号和 `adb logcat -s XHoldSpeed` 输出。

---

## 🏗️ 本地编译

需要 JDK 17 与 Android SDK（`compileSdk 35`）：

```bash
git clone https://github.com/sl131415/XHoldSpeed.git
cd XHoldSpeed
gradle :app:assembleRelease
# 产物位置：app/build/outputs/apk/release/app-release.apk
```

推到 GitHub 后，`GitHub Actions` 会自动编译；打 `v*` 标签会自动创建 Release 并上传 APK。

---

## 🙏 鸣谢与协议

- [LSPosed / Xposed API](https://github.com/LSPosed/LSPosed)
- [JingMatrix/LSPatch](https://github.com/JingMatrix/LSPatch)
- [crimera/piko](https://github.com/crimera/piko)

基于 **[GNU GPL v3.0](LICENSE)** 开源。本仓库不包含任何 X 官方 APK 或版权资源。  
如果这个小插件解放了你的大拇指，欢迎顺手点一颗 ⭐ Star！
