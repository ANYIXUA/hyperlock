# HyperLock Phase 0.4 原生主题与图标验证

2026-12-10 至 2026-12-11 · **CONDITIONAL GO**。目标机已确认官方「主题 → 本地 → 导入」接纳并预览一个本地单字体 MTZ。该样本的一次应用尝试返回 `downloadRight|402`，试验后 MiSans 仍在使用。「模块混搭 → 图标」入口已确认，后续应用和恢复待验。官方编辑器、独立主题应用工具、普通第三方 App 和独立 ADB Shell 的主题写入均缺少目标机生效与恢复证据。

## 目标与证据范围

目标为小米 15、HyperOS 4、Android 17（API 37）。前一阶段用户授权的只读 ADB Shell（UID 2000）在目标机解析了默认 HOME `com.miui.home`，精确匹配了主题管理器 `com.android.thememanager`，并读取了这两个包的版本名和版本号。C02、C04 的 `SUPPORTED` 仅覆盖该基线的只读发现。ROM 或组件更新后需按当前前台用户重新核对。参见 [前一阶段的验证记录](native-theme-validation.md)、[能力矩阵](capability-matrix.md) 和 [设备验收](device-verification.md)。

官方公开文档、目标界面可见性、文件接纳、原生效果与恢复分别计入证据。主题写入以目标机上实际生效、影响范围符合预期并成功恢复为通过条件。全量主题、仅图标组件，以及任意 App 既有图标逐个替换分开验收。商店提交另有设计师站登录、素材版权证明和审核流程，作者提交前可自测。[小米主题上传审核规范](https://zhuti.designer.xiaomi.com/docs/audit/theme.html)

## 目标机只读观察

本轮 12 项基线探测均返回，前台用户在采集前后相符，ADB 执行身份为 Shell（UID 2000）。默认 HOME 仍解析为小米桌面，主题管理器精确匹配。`pm path` 对两包各返回一个 APK，离线用 `aapt2` 读取基础 APK 的清单。主题管理器清单中，按声明总数、显式导出数、显式导出且设置组件权限数统计，Activity 为 118／72／5，Service 为 18／10／9，Receiver 为 19／14／5，Provider 为 16／14／10。主题管理器另声明 6 项权限，其中 5 项的基础保护级别为 `signature`。导出计数反映静态清单，调用者仍须满足具体权限和运行时限制。

两个基础 APK 的清单均未发现显式声明的标准 `ACTION_VIEW` 文件或内容 MIME 处理入口。对主题管理器限定包名，使用 `ACTION_VIEW`、`DEFAULT` 和合成 `content:` URI 做只读解析，测试的 `application/x-mtz`、`application/zip`、`application/octet-stream` 均无匹配。清单能看到主题管理器的 `LAUNCHER` 过滤器及桌面的 `HOME` 过滤器，本次 Shell 的主题 `LAUNCHER` 查询未匹配。该结果受目标用户、构建和查询条件限制，主题 App 内部或系统设置里的入口仍待手机屏幕观察。查询没有启动组件，也没有选取样本、应用主题或执行恢复。

2026-12-11，用户手动打开小米官方「主题壁纸 → 我的」。前台包为 `com.android.thememanager`，版本 `11.5.6.0`（`11560`），设备 API 为 37。只读界面结构确认可见「主题」「壁纸」「模块混搭」。用户打开「模块混搭」，确认其中「桌面」和「图标」是独立条目。之后用户打开「我的 → 主题」，确认「本地」标签页底部有「导入」按钮。用户点击后，小米文件管理器 `com.android.fileexplorer` 的 `FileActivity` 打开「选择文件」页，任务记录中的动作为 `android.intent.action.PICK`。跨应用按键此前被系统以 `INJECT_EVENTS` 权限拒绝，子页由用户操作导航。

### A 路径样本试验

经用户批准，用 Windows USB 文件传输将公开发布的 Roboto + Noto Sans JP 单字体组件 MTZ 复制到手机。ADB 只读校验手机端 SHA-256 与 [样本报告](phase-0.4-mtz.md) 相同。用户操作选择器后返回「主题 → 本地」，`ThemeImportManager` 针对此样本路径两次记录 `can not find id for path`，确认文件选择已将样本路径交给主题管理器。用户反馈界面无反应，主题列表首次复查仍看到原先的三个卡片。

用户随后进入「主题壁纸 → 我的 → 字体 → 本地」。初次只读取了无障碍层级，仅提取到 `default`，遗漏了卡片缩略图上的名称。用户指出已看到样本后，实机画面复核确认第三条卡片显示 **Roboto + Noto Sans JP**，与样本本地化标题一致，**MiSans** 仍显示「正在使用」。日志中的 ID 警告未阻止本次样本出现在本地列表。

用户点进该字体卡片后，详情页作者显示 `Re*Index(ot_inc)`，与 MTZ 元数据一致。详情页可见两个预览图片区域，对第一张实际显示的预览做内存像素比对，最接近样本内的 `preview/en_US_fonts_0.png`。页面另有独立的「应用」按钮。

用户随后自行点击「应用」。用户提供的原始截图显示「服务暂时不可用，请稍后重试」和 `error: downloadRight|402`，将失败定位到界面标识为 `downloadRight` 的授权获取步骤。更早的详情页日志 `OnlineResourceDetailPre` 记录 `DRM_ERROR_RIGHT_FILE_NOT_EXISTS`。查阅的小米公开资料未给出此错误码的映射，日志也未确认它是否是 HTTP 状态，具体原因仍待核实。返回「字体 → 本地」后只读复核，MiSans 仍标记「正在使用」，Roboto + Noto Sans JP 仍在列表。本次应用未生效，未重试或执行恢复。仓库仅保存脱敏的文字证据。

## A–F 路径证据矩阵

| 路径 | 查到的证据与适用条件 | 本阶段判定与缺口 |
|---|---|---|
| A · 手机主题 UI 本地导入 MTZ（C06c） | 小米 15 实机确认「我的 → 主题 → 本地 → 导入」可接纳并预览单字体组件 MTZ。一次应用尝试的截图显示 `downloadRight` 错误码 `402`，随后确认 MiSans 仍在使用。早先指定 MIME 的外部 `ACTION_VIEW` 解析查询均无匹配。[编辑器教程](https://zhuti.designer.xiaomi.com/docs/themePage/guide/) · [小米主题使用说明](https://www.mi.com/global/support/article/KA-33155/) | `PARTIALLY_SUPPORTED`。单样本接纳和详情预览已确认，本次应用失败。可成功应用及恢复仍为 `UNVERIFIED`，其他样本与组件须另测。 |
| B · 小米官方桌面编辑器真机测试（C06b） | 大陆教程分别注明 MTZ 导出和手机图标应用，可用现有 MTZ 或解包工程，连接排查列 USB 调试、单台设备与数据线。大陆更新日志列 Windows、Intel Mac、Apple Silicon Mac 的 v1.6.5，并注明 HyperOS 4 双卡拨号资源适配。国际旧版教程描述不同的可执行文件、Java 或 ADB 环境，适用范围须分别核实。旧版设计师 Q&A 把下载编辑器放在设计师注册指引中。v1.6.5 手机按钮是否硬性要求特定账号或作者资质、签名/地区条件、所需辅助组件、应用范围和持续时间尚待核实。[大陆编辑器教程](https://zhuti.designer.xiaomi.com/docs/themePage/guide/) · [大陆更新日志](https://zhuti.designer.xiaomi.com/docs/notice/update.html) · [国际版编辑器教程](https://zhuti.designer.intl.xiaomi.com/tutorial/guide/) · [主题历史 Q&A](https://web.vip.miui.com/page/info/mio/mio/detail?fromPathname=mioSingleBoard&postId=20156325) | `UNVERIFIED`。官方文档支持进入单独的作者工具实测，HyperOS 4 资源适配并未覆盖小米 15 的传输结果、实际应用、稳定性或恢复。 |
| C · 小米官方独立「主题应用工具」（C06b） | 文档首页在「主题编辑器」旁另列「主题应用工具」，目标路径的文件名为 `ThemeApplyTools_v0.1.1.zip`。文档首页未列操作系统、依赖、连接方式、账号或设计师资质、样本签名、地区、审核、设备支持及恢复要求。网页工具无法读取二进制内容，独立的 HTTP 元数据查询也未返回，包内说明与二进制身份待核实。[小米主题文档首页](https://zhuti.designer.xiaomi.com/docs/) · [小米官方链接指向的 ZIP](https://zhuti.designer.xiaomi.com/docs/assets/files/ThemeApplyTools_v0.1.1.zip) | `UNVERIFIED`。先取得官方包及说明，核对版本、用途和身份后，再判断是否进入目标机验证。B 的工具要求和结果不能代替 C。 |
| D · 小米主题 UI 仅应用图标（C07a） | 小米全球支持页描述下载主题后可选择应用锁屏、主屏、系统或图标。小米 15 实机确认「我的 → 模块混搭」下有独立的「图标」条目。设计师教程确认编辑器可制作静态图标资源。这些证据涉及整个图标组件，C07c 的逐个替换需另找官方入口。[小米主题使用说明](https://www.mi.com/global/support/article/KA-33155/) · [编辑器教程](https://zhuti.designer.xiaomi.com/docs/themePage/guide/) | 实机入口可见，应用为 `UNVERIFIED`。优先使用可恢复且已经可用的官方主题，验证小米桌面上已有图标的变化、其他组件的影响和恢复。 |
| E · 普通第三方 App 公开接口（C06a、C06c、C07b、C07c） | 查阅小米澎湃 OS 开发者平台公开能力、主题设计师文档和 Android SDK，尚未找到允许普通 App 原生导入 MTZ、写入主题组件或改动其他 App 既有原生图标的公开接口。SAF `ACTION_OPEN_DOCUMENT` 授予选定文件的访问，用于 HyperLock 自己的本地解析。`ShortcutManager.requestPinShortcut()` 在默认桌面支持且用户确认时新增调用 App 的固定快捷方式。两条公开 SDK 能力各有自己的验收。[小米开发者文档中心](https://dev.mi.com/xiaomihyperos/documentation) · [Android 文件访问](https://developer.android.com/training/data-storage/shared/documents-files) · [Android 固定快捷方式](https://developer.android.com/develop/ui/compose/system/shortcuts/creating-shortcuts) | 原生写入 `UNVERIFIED`，当前没有可接入的公开契约。C06a 已有 API 35 模拟器合成样本证据，目标机及厂商样本待验证；C07b 待目标桌面实测。 |
| F · 用户授权的 ADB Shell（C02、C04） | Android 官方文档确认 USB 调试、设备端确认主机 RSA 密钥、Shell 和包管理器查询。已有目标机基线只读证据。小米编辑器要求 USB 调试属于 B 的连接前置。在查阅的小米和 Android 文档中尚未找到独立 Shell 应用 MTZ 或原生图标的公开契约。[Android ADB 说明](https://developer.android.com/tools/adb) · [小米编辑器教程](https://zhuti.designer.xiaomi.com/docs/themePage/guide/) | 授权后、既定范围的只读探测沿用 `SUPPORTED`。独立 Shell 原生写入 `UNVERIFIED`，本阶段 ADB 验收限于只读。Shizuku Shell 同样只作为已授权的执行身份。 |

Android SDK 的应用主题作用于应用和 Activity 自身的样式。AOSP 的运行时资源叠加（RRO）管理针对符合资源和权限要求的叠加包，应用侧由目标包或具备相应权限的包启用。这里确认的 Android 契约均未描述小米主题管理器的 MTZ 或图标写入。[Android 样式与主题](https://developer.android.com/develop/ui/views/theming/themes) · [AOSP 运行时资源叠加](https://source.android.com/docs/core/runtime/rros)

独立应用工具的补充证据。已从官方链接取得 `ThemeApplyTools_v0.1.1.zip` 并离线核对 ZIP 条目。内含 Windows x64 安装程序和 macOS x64 磁盘映像，未见安装前说明或设备兼容表。工具未执行。下载与包结构验证只确认发行包存在，仍缺 HyperOS 4 连接、预览、应用和恢复结果。[小米官方发行 ZIP](https://zhuti.designer.xiaomi.com/docs/assets/files/ThemeApplyTools_v0.1.1.zip)

## 应用与恢复验收

1. **D 优先。** 先确认当前图标组件可从原生 UI 重新选中，同时记录主题、锁屏、壁纸与桌面布局的可检查基线。选一个已经可用且图标差异明确的官方主题。用户确认后仅选「图标」，退出主题 App，核对原生桌面的 2–3 个既有图标与其位置，检查已知的锁屏、壁纸与布局。重选原图标组件并复核前述项目。
2. **A 保留本次 `downloadRight|402` 的样本级结果。** 后续换样时，选文件前按用户要求另行确认，优先使用官方编辑器导出、标题可唯一识别的合法样本。实际应用前先核对当前 MiSans 可从原生 UI 恢复，确认作用范围，再请用户单独批准应用实验。应用后比对系统字体、其他组件及恢复结果。
3. **B 和 C 单独验收。** 以官方对应版本及获准样本核对工具身份和前置条件，确认作用范围与恢复可行后再由用户批准实测。记录工具与手机的授权提示、实际应用的组件、退出工具后的效果以及恢复与副作用。无法确认作用范围或恢复时保留待验状态。
4. **E 和 F 保持证据范围。** 普通 App 的 SAF 解析、可选固定快捷方式和 Shell 只读诊断分别记结果。原生主题写入若获公开文档支持，须重新核对目标版本、执行身份、授权、效果与恢复。

每次验收只保存复核所需的版本范围、执行身份、入口、授权结果、样本来源、前后差异、恢复和副作用。同一路径在适用环境完成实际应用与恢复后，才可为对应能力提供 `SUPPORTED` 证据。
