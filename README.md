# HyperLock（澎湃工坊）

HyperLock 面向小米 15 和 HyperOS 4，探索在保持原生桌面、锁屏和系统动画的前提下，使用 Android 公开接口、小米官方主题功能和用户授权的 Shell 能力实现个性化。

**当前进度为 Phase 1.0，应用版本 0.5.0。** 图标工坊支持单项编辑、批量样式、保存和 512 × 512 PNG 导出。主题工坊支持替换外层预览或壁纸 PNG，并保存通过解析校验的 MTZ 副本。主屏壁纸工坊支持裁剪预览、确认式设置及按原图指纹恢复。小米原生主题应用能力以独立真机实测为准。

- [需求规格](docs/spec.md)、[架构](docs/architecture.md)与[实施计划](docs/plan.md)
- [任务清单](docs/tasks.md)、[环境报告](docs/environment.md)与[能力矩阵](docs/capability-matrix.md)
- [技术风险](docs/technical-risks.md)与[小米 15 真机验证步骤](docs/device-verification.md)
- [原生主题最小验证方案](docs/native-theme-validation.md)
- [Phase 0.3 测试、构建与交付报告](docs/phase-0.3-build.md)
- [Phase 0.4 构建报告](docs/phase-0.4-build.md)、[真机验收](docs/phase-0.4-device.md)、[真实 MTZ](docs/phase-0.4-mtz.md)和[原生主题 A–F](docs/phase-0.4-native-theme.md)
- [Phase 1.0 规格](docs/phase-1.0-spec.md)、[原生主题对照实验](docs/phase-1.0-native-theme.md)和[0.5.0 构建与验收](docs/phase-1.0-build.md)

## 构建 Debug APK

使用 JDK 21 和 Android SDK 36。设置 `JAVA_HOME` 与 `ANDROID_HOME` 后，从仓库根目录运行。

```powershell
.\gradlew.bat :app:checkDebugAarMetadata testDebugUnitTest lintDebug assembleDebug
```

构建产物位于 `app/build/outputs/apk/debug/app-debug.apk`。

## 运行只读探测

需要 Python 3.10+ 和 Android Platform Tools。连接设备，在手机上主动授权 USB 调试，再从仓库根目录运行。

```powershell
python .\scripts\adb_probe.py
```

运行脚本的模拟测试。

```powershell
python -B -m unittest discover -s tests -v
```
