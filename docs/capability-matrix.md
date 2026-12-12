# HyperLock 系统能力矩阵

目标为小米 15、HyperOS 4。Phase 0.4 在目标手机复跑 ADB 基线，并获准安装 0.3.0 和升级至 0.4.0。0.5.0 运行验收采用 API 35 模拟器。按执行身份、构建、组件版本、时间和限制区分证据。[小米 15 真机验收](phase-0.4-device.md) · [0.5.0 构建与验收](phase-1.0-build.md)

| 状态 | 判定 |
|---|---|
| SUPPORTED | 在该 ROM、用户环境和执行身份下完成预定验收。写操作包含前后对照及恢复能力记录。 |
| PARTIALLY_SUPPORTED | 同一能力的明确子集已经实测通过，其他边界有单独结果。 |
| PERMISSION_REQUIRED | 能力已在同一目标范围实测，当前执行尚需用户通过正常授权入口重新授权。缺首次授权和实测时，能力结论保持 UNVERIFIED，可另记授权前置。 |
| UNSUPPORTED | 明确限定能力和身份，具有直接的约束或平台契约证据，或在正确条件下有可复现的系统拒绝。路径发现失败、资料缺失或单次错误不足以判定。 |
| UNVERIFIED | 缺真机、实现、权限或有效证据，或结果不可确定。 |

| ID | 能力与粒度 | 当前状态 | 已知依据与验收 |
|---|---|---|---|
| C01 | 设备信息与 HyperOS 版本 | SUPPORTED | 当前目标 ROM 上，0.4.0 的设备型号、Android API 和 HyperOS 版本候选与 ADB 只读基线匹配。支持范围为本构建的识别，系统「关于手机」页面未作为独立证据。 |
| C02 | ADB Shell 检测主题管理器、默认 HOME 及版本 | SUPPORTED | 真机已解析默认 HOME，并精确匹配两个包，获得版本名与版本号。普通 App 的证据见 C02b。 |
| C02b | HyperLock App 检测小米主题管理器及原生 HOME 版本 | SUPPORTED | 当前小米 15 前台用户的 0.4.0 App 读值含两个版本名及长版本号，与 ADB 基线匹配。 |
| C03a | ADB Shell 检测当前用户安装的 Shizuku 管理器 | SUPPORTED | 真机精确匹配官方管理器包并读到版本。 |
| C03b | Shizuku 服务和 HyperLock 客户端授权 | PARTIALLY_SUPPORTED | 0.4.0 真机通过服务连接、API 13 / UID 2000、拒绝、批准、应用重启后授权保持、Binder 断连及服务重启后的已授权重连。管理器应用列表为空，作为上游兼容性问题记录，UI 撤权阻塞。特权写入为 UNVERIFIED。 |
| C04 | 小米 15 ADB 只读探测 | SUPPORTED | 用户授权后以 UID 2000 完成真机基线采集。可选资源目录探针单独见 C05。 |
| C05 | 默认主题目录与资源可读性 | UNVERIFIED | 目录来源、Shell 可列表性、具体文件可读性及普通 App 可见性分别记录。当前没有确认的目录。 |
| C06a | Theme Studio 在 HyperLock 内导入并安全解析 MTZ | UNVERIFIED | 合法真实字体 MTZ 已通过 Host 和 API 35 模拟器 SAF，旧根节点兼容和文件安全回归通过。小米 App 的 SAF 和其余厂商样本待测。 |
| C06d | Theme Studio 本地替换 PNG 及导出 | UNVERIFIED | 0.5.0 支持外层静态 PNG 替换、保持其他条目内容、另存和重解析，小米 15 待测。 |
| C06b | 小米官方商店主题及作者提交/测试应用 | UNVERIFIED | 有小米文档，系统效果与工具可用性待验证。 |
| C06c | 由小米原生 UI 导入并应用任意本地 MTZ | PARTIALLY_SUPPORTED | 小米 15 已接纳并预览 Roboto + Noto Sans JP。一次应用尝试的截图显示 `downloadRight` 错误码 `402`，复查 MiSans 仍在使用。可成功应用、恢复及其他样本为 UNVERIFIED。 |
| C07a | Icon Studio 通过官方主题图标组件更改原生桌面图标 | UNVERIFIED | 小米 15 已只读确认官方「我的 → 模块混搭 → 图标」独立条目，应用和恢复待验。 |
| C07d | Icon Studio 本地编辑及 PNG 导出 | UNVERIFIED | 0.5.0 实现本地单项编辑、批量样式与持久化；小米 15 App 待测。 |
| C07b | 通过 ShortcutManager 添加应用自有固定快捷方式 | UNVERIFIED | 默认桌面需支持和确认，记录新增、实际点击和删除。 |
| C07c | 独立替换任意第三方 App 的既有原生图标 | UNVERIFIED | 需找到小米许可的明确入口并实测。ShortcutManager 只负责发布/固定调用应用的快捷方式。 |
| C08 | Lock Studio 原生锁屏 MAML/版式 | UNVERIFIED | 官方语法可指导资源设计，ROM 渲染与应用条件未知。 |
| C09 | Home Studio 原生网格、布局及动画 | UNVERIFIED | 现有原生设置与程序化修改分别验证。 |
| C10 | Quick Studio 控制中心 | UNVERIFIED | 自有 Android Tile 与改动小米原生控制中心布局分开。 |
| C11 | Gesture Studio 手势 | UNVERIFIED | App 内手势与系统导航手势分开。 |
| C12 | Sound Studio 音量 | UNVERIFIED | 公开音频接口与 OEM 面板、按应用控制分开。 |
| C13 | Clock Studio 时钟/AOD | UNVERIFIED | 普通部件与原生锁屏/AOD 组件分开。 |
| C14a | Wallpaper Studio 普通静态主屏壁纸 | UNVERIFIED | API 35 模拟器已通过主屏应用与恢复的 ID 核对，独立锁屏 ID 保持。新壁纸视觉生效，恢复后桌面取景与基线有差异。小米 15 设置和恢复待测。[模拟器证据](phase-1.0-build.md) |
| C14b | 静态独立锁屏壁纸与动态壁纸 | UNVERIFIED | 与静态主屏分测，记录 OEM 的耦合、轮播和策略。 |
| C15 | Noti Studio 通知管理 | UNVERIFIED | 自有通知、用户授权监听、OEM 通知 UI 定制分开。 |
| C16 | Multi Studio 多任务 | UNVERIFIED | 公开多窗口行为和控制原生任务/浮窗分开。 |
| C17 | Key Studio 键盘 | UNVERIFIED | 自有输入法需用户启用；第三方/系统键盘改造分开。 |

补充平台边界。普通 App 在 Android 14+ 无特殊读取资格时，以 `WallpaperManager.getDrawable()` 获取当前壁纸像素的路径为 **UNSUPPORTED**。恢复依赖已获用户授权的源图或可重选预设，C14a 仍为 **UNVERIFIED**。[WallpaperManager 文档](https://developer.android.com/reference/android/app/WallpaperManager)

每条真机记录写明能力 ID、日期、地区和完整 ROM 版本、Android API、组件包名及版本、当前用户类型、执行身份、权限前置、预期、实际、恢复及副作用。设备序列号、账号和桌面图片不写入仓库。
