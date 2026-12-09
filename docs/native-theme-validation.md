# 小米 15 原生主题与图标验证

2026-12-10 · 目标环境为小米 15、HyperOS 4、Android 17（SDK 37）。本轮查阅公开资料。此前用户授权的只读 ADB Shell 已解析默认小米桌面 `com.miui.home`，精确匹配主题管理器 `com.android.thememanager`，并读到两者的版本。尚未在手机主题界面观察入口、导入文件、应用资源或验证恢复。各条应用路径保持 `UNVERIFIED`。参见 [能力矩阵](capability-matrix.md) 与 [真机验证步骤](device-verification.md)。

## 官方资料能确认的路径

| 能力 | 公开证据与目标机待验证项 | 状态 |
|---|---|---|
| C06b · 主题商店下载安装 | 小米支持页记录从主题详情下载并应用。小米设计师站另有作者提交渠道，要求主题包及版权证明并进入审核，建议提交前真机自测。目标机的商店应用、作者权限及审核状态均待实测。[小米主题使用说明](https://www.mi.com/global/support/article/KA-33155/) · [小米主题上传审核规范](https://zhuti.designer.xiaomi.com/docs/audit/theme.html) | `UNVERIFIED` |
| C06b · 官方桌面编辑器真机预览 | 编辑器可打开本地 MTZ 或已解包工程，工具栏分别提供 MTZ 导出和手机应用按钮。小米教程将手机按钮描述为在真机查看实际应用效果，并列出 USB 调试、连接与多设备排查。公开更新日志列出 v1.6.5 及 HyperOS 4 双卡拨号资源适配。该日志确认相应资源适配，目标 ROM 的预览成功、账号或额外授权要求、作用范围和持续时间仍待观察。[主题编辑器入门教程](https://zhuti.designer.xiaomi.com/docs/themePage/guide/) · [编辑器更新日志](https://zhuti.designer.xiaomi.com/docs/notice/update.html) | `UNVERIFIED` |
| C06c · 手机原生 UI 本地 MTZ 导入与应用 | 查阅的小米公开资料描述了电脑打开 MTZ、编辑器将主题应用到手机以及商店下载。尚未找到针对目标 ROM 的公开文档确认手机主题 App 提供本地 `.mtz` 文件选择入口，或说明可接受的来源、签名、地区与账号条件。小米设计师文档首页还列有单独的「主题应用工具」，本轮只确认入口链接，工具包内容和目标 ROM 可用性均未核实。[小米主题官方文档](https://zhuti.designer.xiaomi.com/docs/) · [主题编辑器入门教程](https://zhuti.designer.xiaomi.com/docs/themePage/guide/) | `UNVERIFIED` |
| C07a · 在原生桌面只应用主题图标 | 小米支持页明确列出可单独应用的锁屏、主屏、系统、图标。作者文档也记录主题包的静态图标资源。目标主题详情是否有独立图标选项、现有桌面图标是否变化以及能否恢复，均待实测。[小米主题使用说明](https://www.mi.com/global/support/article/KA-33155/) · [静态图标编辑教程](https://zhuti.designer.xiaomi.com/docs/themePage/guide/) | `UNVERIFIED` |
| C07c · 逐个替换第三方 App 既有图标 | 公开资料确认主题图标组件级选择。目标 ROM 是否有逐个替换既有图标的系统入口仍待检查。一个主题组件同时覆盖多个 App 图标，只能为 C07a 提供证据。[小米主题使用说明](https://www.mi.com/global/support/article/KA-33155/) | `UNVERIFIED` |

公开 Android 契约还提供两条独立的产品路径。系统文件选择器 `ACTION_OPEN_DOCUMENT` 可让 HyperLock 读取用户选择的文件，供 C06a 的本地解析使用。`ShortcutManager.requestPinShortcut()` 可让调用 App 请求默认桌面新增其固定快捷方式，结果取决于桌面支持及用户批准，对应 C07b。两条路径的实现及目标机结果均为 `UNVERIFIED`。本轮未找到小米向普通第三方 App 公开的原生主题应用接口。包可见性和已查到的包版本仅为发现证据。[Android 存储访问框架](https://developer.android.com/training/data-storage/shared/documents-files) · [ShortcutManager](https://developer.android.com/reference/android/content/pm/ShortcutManager#requestPinShortcut(android.content.pm.ShortcutInfo,%20android.content.IntentSender)) · [Android 包可见性](https://developer.android.com/guide/topics/manifest/queries-element)

## 审核后真机验收顺序

1. **先观察原生入口。** 用户打开系统的主题 App，在主题详情页核对是否能单独选图标，在「我的／本地」等实际可见页面核对是否有本地导入。记录界面显示的名称、组件选项及账号或地区提示。只浏览，不点击应用。入口未见时记录查询过的页面，能力继续为 `UNVERIFIED`。
2. **确认恢复基线，优先用已下载主题试图标。** 记下当前图标组件、主题、锁屏及壁纸来源，确认原组件可重新选中。选取已经可用、图标差异明确的官方店内主题。在系统明确允许仅选图标时，经用户确认只应用「图标」。比对 2–3 个已在小米桌面上的应用图标和原位置，检查已知的锁屏、壁纸及桌面布局。重新应用原图标组件并核对结果。C07a 以退出主题 App 后的原生桌面变化和恢复为验收依据。
3. **单独验证手机端本地 MTZ。** 仅当原生 UI 有文件入口时，由用户选一个自有或获准的、由官方编辑器导出的最小样本。记录原生 UI 是否选中并接纳文件、是否出现预览、是否提供应用按钮。确认影响范围和可恢复基线后，经同意应用，再看系统界面的实际变化，恢复原组件并核对。能选文件、能预览和能应用分别记录。遇到权限、来源、签名、审核、地区或账号拒绝，记录实际提示并停止这一分支。
4. **单独验证官方桌面编辑器真机预览。** 使用公示渠道获取的编辑器和同一来源可追溯的最小样本，优先只含少量易辨识的静态图标。经用户授权连接一部手机并使用正常 USB 调试提示。手机按钮可能触发实际应用，点击前须确认原主题及可能涉及的组件都可恢复。记录工具版本、按钮回执、手机授权提示和实际生效的组件。退出工具后核对一次实际系统效果，恢复原主题和受影响的组件并复核。遇到额外授权要求或作用范围不清楚时暂停，保留当前证据。此步骤中的应用证据仅适用于所用官方作者工具和样本。

记录时至少包含能力 ID、样本来源、实际入口、授权身份及结果、应用范围、前后可见效果、恢复及副作用。验收用版本与地区信息在本地保留，仓库只记脱敏的环境范围及结论。完整构建信息、原始设备输出、账号、序列号、私有样本和截图留在仓库之外。
