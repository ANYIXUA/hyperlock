# HyperLock Phase 0 实施计划

依据 [规格](spec.md) 和 [架构](architecture.md)。A–D 是审核基线的工作。Phase 0.3 执行 E 中的只读诊断和本地解析切片，验收首个 APK。

## A. 基线与证据

1. 检视当前工作区、JDK 与 SDK、Gradle 启动、ADB 和终端配置。保留输出和实际验证范围，避免提交机器路径配置。
2. 对照 Android、小米、AOSP 与 Shizuku 文档。针对主题和原生图标分别标注官方证据、社区候选与本机证据。

## B. 设计与自审

1. 落地 SDD、能力矩阵、风险与验收用例。约束写操作和停线条件。
2. 自审逐条核对许可、ROM 漂移、应用与 Shell 视角、校验与恢复、MTZ 不可信输入。

## C. 只读观测脚本

1. 先编写可注入 ADB 返回值的模拟用例，再实现 `scripts/adb_probe.py`。脚本只运行固定只读模板，默认使用单个已授权设备，多个传输由用户明确选择。
2. 测试发现失败、空设备、拒绝授权、离线、多设备、身份不符、HOME 未解析、主题包匹配、异常目录参数及读失败。输出有界时间、脱敏 JSON 与明确退出码。
3. 用本机 ADB 验证空设备分支。完整的小米 15 探测需要用户连接并授权，按 [验收步骤](device-verification.md) 运行。

## D. 本轮收口

对照交付要求自审、更新任务状态、记录验证结果并将待审文件纳入本地 Git。交付后等规格审核。

## E. 审核后的最小切片

1. 先验证 [环境报告](environment.md) 中的候选版本组合。生成 Wrapper（含发行包校验值），建立版本目录和最小 Compose/Material 3 项目。确认选定依赖的 minCompileSdk、JDK/Kotlin Gradle Plugin（KGP）兼容性和真机 API 后，才固定 compileSdk、targetSdk、minSdk。
2. 创建 Fake Adapter 与权限网关测试。依次交付设备信息、包探测、Shizuku 诊断和空值兼容。为 Binder 死亡、用户变更、回调竞态和撤权写测试。
3. MTZ 解析以最小样本走通后，添加压缩、路径、XML、图片和取消用例。验收报告独立于设备功能矩阵。
4. 用 `:app` 承载首页、平台 Adapter 和 SAF，通过 `:core` 承载 Kotlin 能力状态规则、假适配器契约和 MTZ 解析。只读版本没有持久化日志/偏好需求，按需延后 Room 和 DataStore。依次执行依赖解析、`testDebugUnitTest lintDebug assembleDebug`、清单及 APK 签名和 SHA-256 检查。
5. 用模拟器尝试安装、启动及截图。真机只读 USB 探测可复跑。真机安装须明确批准，主题图标与壁纸写实验留在后续阶段。

## 测试分层

| 层次 | 核验证据 |
|---|---|
| Host 工具和模拟 | ADB argv 与结果桩、有无设备分支、参数拒绝和 JSON 脱敏；不计入真机证据。 |
| Kotlin 单元 | 能力状态、权限状态转换、MTZ 安全和恢复状态机，用 Fake Adapter 可重复验收。 |
| 模拟器/Android 仪器测试 | SAF、Compose 状态、Room 迁移、进程重启、Android 公开权限和清单；AOSP 模拟器无小米主题能力的证明力。 |
| 编译测试 | 依赖解析、Lint、单元测试、Debug APK 签名和 SHA-256。 |
| 小米 15 真机 | 记录 ROM、Android API、主题/桌面版本、授权用户、前后状态与恢复；每能力独立更新矩阵。 |

若 SDK/依赖对不齐、包名或路径无证据、授权撤回、系统返回安全限制、恢复不可验证或写后状态不明，停下该项并留下证据。
