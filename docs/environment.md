# 开发环境检查报告

检查日期 2026-12-10（Asia/Shanghai）。工作区起始时只有空的 `outputs/` 和 `work/`，无现有 Android 工程、Gradle Wrapper 或可复用源码。起始目录不在 Git 工作树内。

| 检查项 | 本机观测 |
|---|---|
| Host | Windows 11 amd64，PowerShell 7.7.0，Python 3.14.7，Git 2.45.1.windows.1。 |
| JDK | `JAVA_HOME=D:\Android\jdk\jdk-21.0.12+8`，显式执行 Java 与 javac 均为 21.0.12。PATH 首个 java 命中 Oracle 的 java8path 启动器，直接执行退出 -1。Gradle/Android Studio 应显式对齐 JDK，复查 `gradlew --version`。 |
| Android SDK | `ANDROID_HOME` 与 `ANDROID_SDK_ROOT` 均指向 `D:\Android\Sdk`。检查到 Platforms 35/36、Build Tools 35.0.0/36.0.0、API 36 的 android.jar 以及 API 35 模拟器镜像目录。36.0.0 的 aapt2 和 cmdline-tools 22.0 的 sdkmanager 版本命令成功。SDK 37 未安装。模拟器未启动。 |
| Gradle | PATH 无独立 gradle 命令，存在缓存发行包 9.3.1 与 9.7.1。默认 `D:\Android\gradle-home` 下两者启动均失败，9.3.1 堆栈指向 native-platform.dll 锁文件访问被拒。仅在命令进程将 `GRADLE_USER_HOME` 指向 `work/gradle-probe` 后，9.3.1 `--version` 退出 0，Launcher JVM 为 21.0.12。共享目录和全局配置未调整。 |
| 依赖缓存 | 找到 AGP 9.1.0 的 POM，内置 KGP 依赖为 2.2.10。曾检查的缓存中没有 Compose BOM 或 Shizuku API；Room 与 DataStore 条目不代表 Android 构建所需依赖已经满足。 |
| ADB | 优先 SDK 自带 `D:\Android\Sdk\platform-tools\adb.exe`，ADB 1.0.41 / Platform Tools 37.0.0-14910828。本机 `adb devices -l` 启动 host ADB 守护进程并退出 0，设备清单为空。 |
| 工程与构建 | 待用户审核后创建工程。当前无 Gradle 项目和 Debug APK，尚未执行 Android 依赖解析、项目编译和安装。 |

## 工具链候选

优先评估 Microsoft JDK 21.0.12、Gradle Wrapper 9.3.1、AGP 9.1 系列、其内置 Kotlin/KGP 2.2.10 和同版本 Compose 编译插件。以已装 SDK 36、Build Tools 36.0.0 对齐第一轮构建。AGP 9.1 发布页给出 Gradle/JDK/Build Tools 基线。本机 Gradle 的内置 Kotlin 2.2.21 属于 Gradle 自身版本，与 Android 项目的 KGP 分开。Compose BOM 可先用官方稳定版本 `2025.12.00` 做依赖解析，由实际 AAR 元数据与构建结果确认组合。Room/KSP、DataStore、Shizuku 的版本须与同一构建组合一并验证。

API 36 SDK 可编译所需公开 API 时优先用现有平台。真机若报告更高 API，由针对该 API 的测试决定是否补装平台及调整 compileSdk/targetSdk。minSdk 在第一轮用到的依赖已解析后锁定。同时满足 `checkDebugAarMetadata`、单元、Lint、Debug 签名，并把实际设备运行作为独立验收。

[AGP 9.1 兼容表](https://developer.android.com/build/releases/agp-9-1-0-release-notes) · [AGP 内置 Kotlin](https://developer.android.com/build/migrate-to-built-in-kotlin) · [Gradle Java 兼容表](https://docs.gradle.org/current/userguide/compatibility.html) · [Compose 编译插件](https://developer.android.com/develop/ui/compose/setup-compose-dependencies-and-compiler) · [Compose 2025.12 BOM 发布说明](https://developer.android.com/blog/posts/whats-new-in-the-jetpack-compose-december-release)
