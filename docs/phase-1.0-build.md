# HyperLock 0.5.0 · 构建和验收

2026-12-12 · 分支 `phase-1.0/theme-icon-studio` · 基线 `e9a6797`

## APK

| 检查 | 结果 |
|---|---|
| 本地交付路径 | `artifacts/phase-1.0/hyperlock-0.5.0-debug.apk` |
| 应用和版本 | `dev.hyperlock.app` · `0.5.0` · versionCode `5` |
| 构建环境 | JDK 21、Gradle 9.3.1、AGP 9.1.0、Kotlin 2.2.10；minSdk 28、compileSdk 36、targetSdk 36 |
| 大小与 SHA-256 | 28,508,029 字节；`c8a6eb1b69fea342f8984e12b88b29f5b62f5441b0a15807d683e931532326e8` |
| 签名 | APKSig v2，RSA 2048，单 Debug 签名者；证书 SHA-256 `43d45e25b2227844167fee25a6e42fa5d29984942283ae1fc3de66fd0ab42971` |

## Host 与构建检查

| 检查 | 结果 |
|---|---|
| Python | `python -B -m unittest discover -s tests`，19 项通过。 |
| Kotlin | 47 项通过，诊断 10、图标几何 3、MTZ 解析 20、MTZ 编辑 4、壁纸网关 10。恢复回归先复现错误写入，再验证拒绝与写入次数。MTZ 编辑回归先复现二次压缩触发预算拒绝，再验证原条目载荷保真。 |
| Gradle | `:app:checkDebugAarMetadata testDebugUnitTest lintDebug assembleDebug` 通过。 |
| Lint | 0 错误、4 条警告，涉及壁纸窗口尺寸读取两项、备份规则和 Shizuku 偏好写法。 |
| APK 签名 | `apksigner verify --verbose --print-certs` 通过。新增可见性范围为桌面 Launcher Activity。 |

## 运行证据

| 功能 | API 35 模拟器 |
|---|---|
| 图标工坊 | 列出 21 个桌面入口。用 Camera 导入合成 PNG，选圆形及深蓝背景，保存样式并导出。读回 PNG 尺寸为 512 × 512。批量选 Camera 和 Chrome 并保存方形，更新 APK 后重新打开 Chrome，仍选中方形和深蓝。 |
| 主题工坊 | 通过系统文件选择器导入三条目的样本，替换 `preview/cover.png`。第二次选择无效 PNG 后保留已校验草稿，仍能另存并重新导入。读回 ZIP 确认替换 PNG 为 220 × 150，元数据和未知条目的内容字节与原包一致。 |
| 主屏壁纸 | 用 Android 系统壁纸界面建立合成原图基线，再通过工坊选择同一原图和蓝色新图。确认应用后主屏 ID `3 → 4`，独立锁屏 ID 保持 `2`，桌面变为蓝色。用户另行确认后，以同一登记原图恢复，主屏 ID `4 → 5`，独立锁屏 ID 仍为 `2`。系统写入核对通过，桌面视觉复原未通过。 |

### 主屏壁纸恢复复查

- **系统 ID。** 工坊显示「主屏恢复：系统 ID 核对通过」，日志中的主屏和锁屏 ID 从 `4 / 2` 变为 `5 / 2`。恢复后系统只读查询 `dumpsys wallpaper` 复核主屏 `id=5, mWhich=1`、独立锁屏 `id=2, mWhich=2`。本地截图为 `15-wallpaper-restored-ids.png`。
- **实际桌面。** 对照 `10-wallpaper-before-home.png`、`13-wallpaper-applied-home.png` 和 `16-wallpaper-restored-home.png`。同一桌面位置（630, 1460）的 RGB 依次为 `(218,246,162)`、`(27,54,130)` 和 `(40,61,172)`。恢复后可见原图的蓝色和黑色边缘，基线中央的浅绿色横带未恢复，画面取景与基线有差异。
- **独立锁屏。** ID 在应用和恢复时均为 `2`。此前模拟器从休眠唤醒后回到桌面，系统报告锁屏界面未显示，锁屏视觉仍待验收。

证据保存在本地 `artifacts/phase-1.0/`。小米 15 的 0.5.0 安装和原生主题实效留待真机验收。[独立对照实验](phase-1.0-native-theme.md)
