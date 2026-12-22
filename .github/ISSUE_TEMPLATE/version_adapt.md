---
name: X (Twitter) Version Adaptation
about: Report a new or different X (Twitter) Android version that needs hook mapping
title: "[Adapt] X v"
labels: enhancement
---

### Device & Environment
- **X (Twitter) versionName / versionCode**: e.g. `12.19.1-release.0 (312191000)`
- **Android version / ROM**: e.g. Android 16 / HyperOS 3
- **Mode**: Root (LSPosed / Vector) OR Rootless (JingMatrix LSPatch)
- **Combined with Piko?**: Yes / No (please mention Piko version if Yes)

### Logcat Output
Please attach the output of:
```bash
adb logcat -s XHoldSpeed
```

### Observed Behavior
- Did the app launch normally?
- Did `mode=X12.18-Exact` or `mode=Generic-Exo` appear in the log?
- Did long-press work on Feed / Detail / Fullscreen / Video Tab?
