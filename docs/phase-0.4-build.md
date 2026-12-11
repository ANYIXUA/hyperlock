# HyperLock Phase 0.4 构建与验收报告

2026-12-10 · 审核基线 `792285b` · 验收分支 `phase-0.4/native-theme-validation`。

## 交付 APK

| 项目 | 结果 |
|---|---|
| 文件 | `artifacts/hyperlock-0.4.0-debug.apk` |
| 应用 ID / 版本 | `dev.hyperlock.app` · `0.4.0` · versionCode `4` |
| 工具链与 Android | 沿用 JDK 21、Gradle 9.3.1、AGP 9.1.0、Kotlin 2.2.10 和 Compose BOM 2025.12.00。minSdk 28，compileSdk 和 targetSdk 36。 |
| 文件大小 | 28,083,976 字节 |
| APK SHA-256 | `1e0ec9b1451b645f843331d10bbca83e83ad592358f866cd16dd51eecc2d3718` |
| 签名校验 | Android Debug，RSA 2048，单签名者，APKSig v2 校验通过。 |
| 签名证书 SHA-256 | `43d45e25b2227844167fee25a6e42fa5d29984942283ae1fc3de66fd0ab42971` |

`aapt2 dump badging` 核验包名、版本及 SDK。APK 增加 Android 普通 `SET_WALLPAPER` 权限，无 INTERNET、全包可见性、全文件管理或写入受保护系统设置权限。项目保留 `:app` 和 `:core`。

## 最终测试结果

| 检查 | 结果 |
|---|---|
| Python | 19 项回归通过。 |
| Kotlin | 39 项通过，设备/Shizuku 10 项、MTZ 20 项、壁纸 9 项。 |
| Gradle / Lint | `:app:checkDebugAarMetadata testDebugUnitTest lintDebug assembleDebug` 通过。Lint 0 错误、7 条警告，涉及版本更新、窗口配置读取、旧版备份规则和 KTX 建议。 |
| 0.4.0 模拟器 | API 35 安装、启动、中文首页、诊断、真实字体 MTZ 的 SAF 导入和分类、壁纸 SAF 与裁剪预览、深色模式、前后台、应用进程重启均通过；近期 AndroidRuntime 日志无 HyperLock 崩溃匹配。 |
| 小米 15 真机 | 0.3.0 与 0.4.0 先后获准安装和运行。0.4.0 已在 API 37 通过首页读值、深色模式、前后台和应用重启。见[真机验收](phase-0.4-device.md)。 |
| 原生主题 | **CONDITIONAL GO**。优先候选为官方主题 UI 的独立图标组件及官方编辑器真机预览。实际应用和恢复仍未验证。[原生主题报告](phase-0.4-native-theme.md) |

本地截图包括模拟器的首页、诊断、真实 MTZ 导入、壁纸裁剪与深色模式，以及 0.4.0 的小米 15 浅色和深色首页。截图、APK、外部样本以及完整真机读数保存在本地。

## 已实现功能和剩余风险

- Shizuku 请求与实时 Binder 和单次请求号绑定。过时回调、重复提交和非 Shell 后端分别处理。即时授权与功能证明分别记录。
- MTZ 资源类型基于官方模板及真实字体样本。保留 ZIP/XML 校验、预算，并加上 30 秒超时和取消。其他合法 MTZ 版本、嵌套组件真实样本及目标设备的提供方超时/取消行为仍待验证。[MTZ 报告](phase-0.4-mtz.md)
- 壁纸工坊只能通过公开接口写静态主屏（`FLAG_SYSTEM`），由用户提供原图并确认当前范围。应用私有且排除备份的操作记录保存前后 ID 和原图指纹。恢复前重查当前 ID 和同一原图。没有自动读取现有壁纸像素。共享壁纸可能影响锁屏，独立锁屏 ID 变更、冲突或结果不明时暂停自动写入，需要人工核对。实际写入、可见效果和恢复尚未实测。[Android WallpaperManager](https://developer.android.com/reference/android/app/WallpaperManager)
