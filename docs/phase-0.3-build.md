# HyperLock Phase 0.3 测试与构建报告

2026-12-10 · 本地分支 `phase-0.3/android-bootstrap`，审核基线 `85d14c6`。

## Debug APK

| 项目 | 结果 |
|---|---|
| 交付路径 | `artifacts/hyperlock-0.3.0-debug.apk` |
| 应用 / 版本 | `dev.hyperlock.app` · `0.3.0` · versionCode `3` |
| Android 级别 | minSdk `28` · compileSdk `36` · targetSdk `36` |
| APK 大小 | 28,310,300 字节 |
| 签名 | Android Debug，单一签名者，RSA 2048，APKSig v2 验证通过 |
| 签名证书 SHA-256 | `43d45e25b2227844167fee25a6e42fa5d29984942283ae1fc3de66fd0ab42971` |
| APK SHA-256 | `23b27ba88b6020a17ab0d1eaf2f1097417ec921a132bee493d9aed0f707e69d7` |

JDK 21.0.12 运行 Gradle Wrapper 9.3.1、AGP 9.1.0 和内置 Kotlin 2.2.10。Compose 编译插件锁定 2.2.10，BOM 2025.12.00，Material 3 1.4.0。Build Tools 36.0.0 用于 APK 核验。Wrapper JAR 与发行包 SHA-256 对照官方数据，项目通过实际依赖和 AAR 元数据检查。源码拆成 `:app`、`:core`。

## 实际验证

| 级别 | 结果 |
|---|---|
| Python | `python -B -m unittest discover -s tests -v` 通过 19 项，覆盖断连、切换用户、异常输出、部分成功、软链接和路径范围。 |
| Kotlin | Gradle `testDebugUnitTest` 通过 22 项，设备及权限状态 7 项、MTZ 安全解析 15 项，0 失败。 |
| 依赖及构建 | `:app:dependencies --configuration debugRuntimeClasspath`、`:app:checkDebugAarMetadata`、`assembleDebug` 通过。 |
| Android Lint | `lintDebug` 通过，0 错误、5 条警告。警告涉及 SDK 版本升级提示、旧系统备份规则建议和 SharedPreferences KTX 建议。当前清单关闭备份，并对 Android 12+ 配置备份/迁移排除规则。 |
| APK 检查 | `apksigner verify --verbose --print-certs`、`aapt2 dump badging` 与 SHA-256 核对通过。APK 未请求联网、全包可见性、全文件管理或系统设置写权限。 |
| API 35 模拟器 | 通过安装、启动、首页、诊断默认 HOME、Shizuku 未安装状态与待开发模块页面。通过 SAF 选取合成 MTZ，显示标题、作者、版本和两条资源并截图。 |
| 模拟器 ADB 回归 | 更新后的探针退出 0，前台用户复查为 `MATCHED`，默认 HOME 精确匹配。完整度为 10 项已核实、2 项未核实（无 Xiaomi 专用属性）、1 项未请求（目录）。 |
| 小米 15 真机 | 审核基线已通过只读 ADB 采集 Android 17/API 37、原生 HOME、主题管理器及 Shizuku 管理器精确包证据。本轮复跑时无可用真机 ADB 传输，未安装 APK。 |
| 尚待运行验证 | 深色模式布局、小米 App UID 的包可见性、Shizuku 实际服务启动与授权、撤权、Binder 死亡、真实小米 MTZ 样本。 |

截图由独立 API 35 模拟器直接截取，路径为 `artifacts/hyperlock-0.3.0-home.png`、`artifacts/hyperlock-0.3.0-diagnostics.png` 和 `artifacts/hyperlock-0.3.0-mtz.png`。

## 已实现与待验收边界

- 中文首页包含设备卡、诊断与 12 个 Studio 入口。Theme Studio 开放本地导入，其他 11 个入口进入待开发说明页。主题色随系统深浅切换。
- 诊断使用公开 Build 和 PackageManager。HyperOS 候选值来自明确格式的公开构建字段，冲突时显示未知。Shizuku 通过官方 SDK 观察 Binder、API 版本、UID 及授权，只提供 Shell 后端授权请求。私有的历史布尔值用于重启后的撤权判定。具体授权仍由 SDK 与当前会话决定。
- 封存 MTZ 的解压预算、路径检查、CRC、中央目录一致性及安全元数据解析在核心单元测试中通过。应用只读取临时副本并展示清单，MAML 与嵌套归档不会执行或递归展开。压缩格式为 ZIP32 常用储存/DEFLATE，元数据读取 UTF-8 的 `MIUI-Theme`。部分历史主题的档案特性可能被拒，真实样本尚待验收。取消会中断合作式读取，系统文件提供方阻塞时释放速度取决于其返回。
- 未实现 MTZ 系统应用、原生图标修改、壁纸写入和其他特权功能。待验收后按 [原生主题验证方案](native-theme-validation.md) 检查官方路径。

[AGP 9.1 兼容表](https://developer.android.com/build/releases/agp-9-1-0-release-notes) · [Gradle 发行校验](https://gradle.org/release-checksums/#9.3.1) · [Compose BOM 发布说明](https://developer.android.com/blog/posts/whats-new-in-the-jetpack-compose-december-release) · [Shizuku API](https://github.com/RikkaApps/Shizuku-API)
