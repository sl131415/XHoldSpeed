<div align="center">

# XHoldSpeed

**Press-and-hold 2x playback speed (with swipe-to-tune `1.5x / 2.0x / 2.5x / 3.0x`) for X (Twitter) on Android.**

[English](README.md) · [简体中文](README_zh-CN.md)

[![Platform](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)](https://developer.android.com/)
[![Xposed](https://img.shields.io/badge/Xposed-API%2082-5C6BC0)](https://github.com/LSPosed/LSPosed)
[![Target](https://img.shields.io/badge/X%20(Twitter)-12.18.0--release.0-1D9BF0?logo=x&logoColor=white)](https://github.com/crimera/piko)
[![License](https://img.shields.io/badge/License-GPL--3.0-blue.svg)](LICENSE)
[![Build](https://img.shields.io/badge/CI-GitHub%20Actions-2088FF?logo=githubactions&logoColor=white)](.github/workflows/build.yml)

*Miss the smooth "press and hold for 2x" gesture from YouTube, TikTok, or iOS X?*  
*Even [Piko](https://github.com/crimera/piko) doesn't ship it yet — **XHoldSpeed** fills that exact gap.*

</div>

---

## ✨ Features

| Feature | Description |
| :--- | :--- |
| **Press & Hold → 2.0x** | Hold anywhere on a feed, detail, or fullscreen video for **0.32s** to jump straight to `2.0x`. |
| **Slide ⇄ to Tune Speed** | Keep holding and slide left/right to switch seamlessly across **`1.5x` / `2.0x` / `2.5x` / `3.0x`** with ratchet anti-jitter stepping. |
| **Minimal Top Pill HUD** | Displays the active speed and highlighted preset bar at the top center (X-blue `#1D9BF0` accent), non-clickable & auto-removed on release. |
| **Tactile Haptics** | Soft long-press buzz on trigger and crisp clock-tick feedback on every speed step. |
| **Smart Accidental-Touch Guards** | Ignores top status bar (`48dp`) and bottom scrubber/controls (`64dp`); cancels if moved `> 20dp` or on multi-touch pinch. |
| **Release to Restore** | Restores the video's **original speed** (even non-`1.0x`), swallows the tap-up so you don't accidentally pause, and auto-restores on `Activity.onPause()`. |
| **Anti-Reset Protection** | Blocks external speed resets back to `1.0x` while your finger is still holding. |
| **XLite Video Tab Boost** | Automatically overrides `xlite_video_playback_speed_hold` to `true` when the class is present. |
| **Thread-Safe Dispatch** | Routes speed changes through X's own player handler (`d0.l0(new v(new r2(speed)))`) — zero cross-thread ExoPlayer crashes. |

### Gesture Diagram

```text
  [ Video Surface ]
        │
   Press & Hold (0.32s) ──► ⚡ 2.0x ▶▶   (light buzz, original tap suppressed)
        │
   Slide Left  ◄──────────►  1.5x
   Slide Right ───────────►  2.5x  ──►  3.0x   (tick haptic per 36dp step)
        │
   Release Finger ────────►  Restores original speed (no accidental pause!)
```

---

## 📦 Compatibility

- **Verified exact mapping**: `com.twitter.android` **`12.18.0-release.0`** (`ExoPlayer2` obfuscated classes `support.d0` / `support.v` / `exoplayer2.r2` / `support.q1`, plus `com.x.video.tab.l.a()` for XLite Video Tab).
- **Generic fallback**: On other versions without the exact mapping, automatically falls back to un-obfuscated `ExoPlayerImpl.setPlaybackSpeed(float)` (Media3 / ExoPlayer2).
- **Android**: 8.0+ (`minSdk 26`), tested target `Android 16 / HyperOS 3`.
- **Works with**:
  - **Root**: LSPosed / Vector
  - **Rootless**: [JingMatrix/LSPatch](https://github.com/JingMatrix/LSPatch) (portable mode, `--sigbypasslv 2`)
  - **Stackable with [Piko](https://github.com/crimera/piko)**: Patch official X with Piko first, then embed `XHoldSpeed` via LSPatch!

---

## 🚀 Installation

### Option A: Root (LSPosed / Vector)
1. Download `XHoldSpeed-v2.0.0.apk` from [Releases](../../releases) (or build from source).
2. Install the APK and enable **XHoldSpeed** in LSPosed / Vector Manager.
3. Check **X (`com.twitter.android`)** in module scope.
4. Force-stop X and reopen it.

### Option B: Rootless (JingMatrix LSPatch — All-in-One)
1. Prepare your official `X` APK (or a Piko-patched `X` APK for ads-free + downloads + translate + `XHoldSpeed` combo).
2. Run [JingMatrix/LSPatch](https://github.com/JingMatrix/LSPatch) CLI (requires JDK 21+):
   ```bash
   java -Xmx6144m -jar lspatch-v1.2-492-release.jar \
     input-x.apk \
     -m XHoldSpeed-v2.0.0.apk \
     -l 2 \
     -o out/ -f -v
   ```
3. Uninstall the Play Store X (signature mismatch) and install the patched APK from `out/`.
4. Log in with your X username/email + password (Google Sign-In may be blocked by signature mismatch on re-signed APKs).

> **Tip**: Keep a backup copy of your original X APK so you can always revert instantly.

---

## 🔧 Troubleshooting & Adapting New X Versions

Connect your phone via ADB and inspect the live module logs:

```bash
adb logcat -s XHoldSpeed
```

Look for:
- `mode=X12.18-Exact installed ...` — exact obfuscated hooks active.
- `XLite flag override enabled ...` — Video Tab native hold-to-speed-up enabled.
- `HOLD 2.0x activated on 1 player(s)` / `HOLD switched to 2.5x` / `HOLD released, restored 1 player(s)`.

Want support for a newer X version? Open an issue using the **X (Twitter) Version Adaptation** template and paste your `adb logcat -s XHoldSpeed` output.

---

## 🏗️ Build from Source

Requires JDK 17 and Android SDK (`compileSdk 35`):

```bash
git clone https://github.com/sl131415/XHoldSpeed.git
cd XHoldSpeed
gradle :app:assembleRelease
# Output: app/build/outputs/apk/release/app-release.apk
```

Every push to `main` builds automatically via GitHub Actions; pushing a `v*` tag creates a GitHub Release with the APK attached.

---

## ⚠️ Disclaimer

- This project is provided strictly for educational and personal customization purposes.
- No official X (Twitter) binaries or copyrighted assets are included in this repository.
- Modifying client apps may violate X's Terms of Service; use at your own discretion.

## 🙏 Credits & License

- [LSPosed / Xposed API](https://github.com/LSPosed/LSPosed)
- [JingMatrix/LSPatch](https://github.com/JingMatrix/LSPatch)
- [crimera/piko](https://github.com/crimera/piko)

Licensed under **[GNU GPL v3.0](LICENSE)**.

If this saved your thumb from double-tapping every video, consider dropping a ⭐ Star!
