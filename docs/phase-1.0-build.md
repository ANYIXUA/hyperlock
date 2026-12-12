# HyperLock 0.5.0 · 构建和验收

2026-12-12 · 分支 `phase-1.0/theme-icon-studio` · 基线 `e9a6797`

## APK

| 检查 | 结果 |
|---|---|
| 本地交付路径 | `artifacts/phase-1.0/hyperlock-0.5.0-debug.apk` |
| 应用和版本 | `dev.hyperlock.app` · `0.5.0` · versionCode `5` |
| 构建环境 | JDK 21、Gradle 9.3.1、AGP 9.1.0、Kotlin 2.2.10；minSdk 28、compileSdk 36、targetSdk 36 |
| 大小与 SHA-256 | 28,508,025 字节；`1169da9ff9ef30747dd3816ab911c15eb8aa5afe6f135b7afc85c82f82500711` |
| 签名 | APKSig v2，RSA 2048，单 Debug 签名者；证书 SHA-256 `43d45e25b2227844167fee25a6e42fa5d29984942283ae1fc3de66fd0ab42971` |

## Host 与构建检查

| 检查 | 结果 |
|---|---|
| Python | `python -B -m unittest discover -s tests`，19 项通过。 |
| Kotlin | 46 项通过，诊断 10、图标几何 3、MTZ 解析 20、MTZ 编辑 3、壁纸网关 10。新增恢复回归先复现错误写入，再验证拒绝与写入次数。 |
| Gradle | `:app:checkDebugAarMetadata testDebugUnitTest lintDebug assembleDebug` 通过。 |
| Lint | 0 错误、4 条警告，涉及壁纸窗口尺寸读取两项、备份规则和 Shizuku 偏好写法。 |
| APK 签名 | `apksigner verify --verbose --print-certs` 通过。新增可见性范围为桌面 Launcher Activity。 |

## 运行证据

| 功能 | API 35 模拟器 |
|---|---|
| 图标工坊 | 列出 21 个桌面入口。用 Camera 导入合成 PNG，选圆形及深蓝背景，保存样式并导出。读回 PNG 尺寸为 512 × 512。批量选 Camera 和 Chrome 并保存方形，更新 APK 后重新打开 Chrome，仍选中方形和深蓝。 |
| 主题工坊 | 通过系统文件选择器导入三条目的样本，替换 `preview/cover.png` 并另存，随后再次通过系统文件选择器导入导出的副本。读回 ZIP 确认替换 PNG 为 220 × 150，元数据和未知条目的内容字节与原包一致。 |
| 主屏壁纸 | 通过系统文件选择器加载合成的恢复原图与新壁纸，出现裁剪预览。恢复图片与指纹绑定的回归在 Kotlin 端通过。实际设置、主屏与锁屏视觉和恢复仍待分别确认及验收。 |

证据保存在本地 `artifacts/phase-1.0/`。小米 15 的 0.5.0 安装和原生主题实效留待真机验收。[独立对照实验](phase-1.0-native-theme.md)
