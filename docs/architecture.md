# HyperLock 架构设计

## 方案

从公开 SDK 与原生系统入口开始，先测量、再启用。选择 Kotlin、Jetpack Compose、Material 3、MVVM 与 Clean Architecture。系统操作由 HyperOSAdapter 协调，ShizukuBridge 只在选定操作确有需要时进入。官方主题 UI/作者工具提供另一条由用户执行的路径。自建桌面或锁屏会影响原生行为，因此未纳入当前设计。

Phase 0.3 实际构建 `:app` 和 `:core` 两个模块。平台 Adapter、Shizuku、SAF 与 Compose/ViewModel 在 `:app`，纯 Kotlin 的能力规则和 MTZ 解析在 `:core`。无特权操作和偏好页面，暂未引入 Room 或 DataStore。跨进程判断 Shizuku 已授权状态失效时，只在应用私有 SharedPreferences 保留布尔历史，授权请求始终重新读取实际会话。

### 后续模块

| 模块 | 职责 | 依赖方向 |
|---|---|---|
| `:app` | 应用入口、Compose 导航、依赖组装 | 接入诊断功能和 Android 实现 |
| `:feature:diagnostics` | 设备报告、权限说明、Compose 与 ViewModel | `:core:domain` |
| `:core:domain` | Kotlin 领域模型、用例及能力、权限、操作端口 | 无 Android 依赖 |
| `:core:platform` | Android SDK、HyperOSAdapter、ShizukuBridge、PermissionGateway 真实组合 | `:core:domain` |
| `:core:storage` | Room 操作日志及迁移、DataStore 偏好、私有工作区 | `:core:domain` |
| `:core:theme` | 从当前 `:core` 拆分 MTZEngine，后续承载 MAMLEngine 的纯数据解析与校验 | `:core:domain` |

未来 Studio 从独立用例或 feature 模块接入。Phase 0 仅创建已启用切片所需的 Gradle 模块与依赖。依赖清单以实际解析结果锁定。Room 保存结构化操作日志，DataStore 存偏好和用户配置；避免把主题素材或原图塞进日志数据库。

## 核心组件与契约

| 组件 | 契约 |
|---|---|
| CapabilityRegistry | 聚合按 ROM、系统用户、组件版本、执行身份和操作粒度记录的观察。能力状态与运行中单次操作结果独立。OTA、用户切换、权限或组件变化时重查相关能力。 |
| PermissionGateway | 根据类型化请求、来源能力、用户确认、策略限制、授权状态给出允许或拒绝。用户确认与请求参数和目标用户绑定。执行前重查，默认拒绝未知的特权能力。 |
| HyperOSAdapter | 封装公开 SDK 和确认过的厂商接口，输出来源与失败原因；ROM 检测和每个实际操作分开。厂商能力无证据时只显示研究状态。 |
| ShizukuBridge | 监听 Binder 收到与死亡，按目标 API 版本检查 `pingBinder()`、`getUid()` 和 `checkSelfPermission()`；仅从用户操作触发 `requestPermission()`。Binder 断开、权限撤回或后端非 Shell 时使授权快照失效。Phase 0 App 只集成状态检测，不提供通用命令入口。 |
| MTZEngine | 从 SAF 流构建安全的本地元数据和条目索引。编辑、导出、重打包由后续独立验收。 |
| MAMLEngine | 安全 XML 字段解析与静态模型，后续才支持明确子集的生成；未知标签仅保留为惰性数据，预览禁用表达式、Intent、数据绑定和外部资源访问。 |
| OperationVerifier | 读取操作后的独立状态，与目标及写前基线比较；只能观察到系统 UI 时由用户确认并记录。 |
| OperationJournal | Room 持久化操作 ID、目标、脱敏基线、恢复引用和状态，先写日志再执行外部副作用。存储失败则停止。 |
| RestoreManager | 先确认仍处于此前操作造成的状态，再恢复和验收。原素材缺失、出现外部变更或不可判定时停止自动恢复，展示经确认的手动恢复选项。 |

设备端使用公开 Build 字段和 PackageManager 精确查询，按需声明最小 `<queries>`。HyperOS 版本从人工确认或经验证的只读探针获取候选值；不反射隐藏 SystemProperties，不当作权限依据。Host 的 ADB 脚本独立运行，属于观测工具，ADB Shell 结果不外推至普通 App。

## 操作一致性

1. 读取目标能力、授权及真实基线，并记录拟影响范围、备份可用性和恢复策略。用户确认后写入带唯一操作 ID 的待执行记录。
2. 按系统用户和目标串行化。提交前重查权限、能力和基线变化，条件不符即结束。适配器只接受结构化参数，禁止未校验路径、自由形式 Shell 和以字符串拼接出特权操作。
3. 执行后独立读回并验证。用 `VERIFIED`、`FAILED`、`INDETERMINATE` 等操作结果表示当前事实，只有足够证据可显示生效。异步 OEM 刷新限时轮询。先做读回再判断是否重试，防止重复写入。
4. 崩溃或 Binder 死亡后将未完成记录纳入对账。只在基线、当前状态和恢复素材足够时提供恢复，恢复同样经权限检查、用户确认及验证。壁纸 ID 不能恢复像素；原始图片或原生预设需要用户提供。

## MTZ 威胁模型与验收

- 输入只接受用户选择的读 URI。MIME、扩展名、文件名、ZIP 头、CRC 和压缩大小都不能独立作为信任依据。Android SAF 可能列出第三方云提供者，本地运行承诺覆盖 HyperLock。指导选本机文件，HyperLock 自身无联网权限，撤销或失效的 URI 立即停止读取。
- 导入先写入私有随机临时文件并按实际读取字节计量。首个候选约束为压缩输入 64 MiB、最多 2,048 条、单条展开 32 MiB、总展开 128 MiB、单条与全局压缩比 200:1，压缩比分母至少 1 KiB。用可校验压缩边界的 ZIP 解析器，在展开期间应用实际读取限制。未知、冲突或溢出的头字段、ZIP64、加密、多卷和未支持格式拒绝；初始预算待样本评审。
- 规范化条目名后拒绝绝对路径、盘符、反斜杠、NUL、空段、点段、重复或大小写/Unicode 规范化冲突、文件/目录冲突和符号链接或特殊类型。首版不解包到文件树，解析器必须能识别相关条目类型。后续若落盘，只写全新的私有 staging，验证解析后目标仍在根内，禁止跟随链接。
- 只读取允许的清单和元数据。禁止递归展开、XML DTD/实体与任何外部引用。元数据 XML 上限 1 MiB、深度 32。若允许图像预览，先读尺寸，暂定上限 16 MP，再做有界采样。预览解析使用可取消的工作线程，读取与解码耗时受限。失败、取消或崩溃重启后清理 staging。通过全量验证后才提交索引。
- TDD 样本覆盖正常包、无扩展名 ZIP、URI 截断或撤销、双写冲突、越界命名、链接、恶意压缩率、头不一致、重复条目、嵌套归档、XXE、巨大图像、取消与清理。使用自行生成的最小样本与有来源许可的真实样本。

公开资料见 [Android 包可见性](https://developer.android.com/training/package-visibility)、[SAF](https://developer.android.com/training/data-storage/shared/documents-files)、[Zip 路径穿越防护](https://developer.android.com/privacy-and-security/risks/zip-path-traversal)、[Shizuku API](https://github.com/RikkaApps/Shizuku-API) 和 [小米 MAML 语法](https://zhuti.designer.xiaomi.com/docs/grammar/)。
