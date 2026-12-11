# Phase 0.4 MTZ 真实样本兼容性

2026-12-10 至 2026-12-11 · 样本按合法来源取得并保存在本地。验收覆盖 HyperLock 读取、分类与解析，以及小米官方主题 UI 对单个样本的接纳与预览。

## 已取得的真实样本

| 项目 | 结果 |
|---|---|
| 来源及授权 | Re*Index 于 2023-06-26 发布的 Roboto + Noto Sans JP 小米字体 MTZ。作者在发布页提供 MTZ 下载并声明遵循 SIL OFL 1.1。[作者发布页](https://note.com/reindex/n/nd23f8c28fa16) |
| 完整性与大小 | 5,088,858 字节，SHA-256 `78e27673db9fc702fdb0c68ccb12e90432828054a55eb9ab16a4a048d845b63b`。 |
| ZIP 与扩展 | 单卷 ZIP32，9 个目录/文件条目均用 DEFLATE，7,359,889 字节展开，最大条目压缩率约 3.08:1。6 条无扩展记录，3 条有标准 NTFS 时间记录 `0x000A`。文件名为 ASCII，可按 UTF-8 无损解码。校验条目 CRC。 |
| 资源结构 | `description.xml`、`fonts/Roboto-Regular.ttf`、`preview/` 下 5 张 PNG 及两个目录条目。外层资源共 7 个文件，字体分类依据实际 `fonts/`。预览图在当前分类中保持 UNKNOWN。 |
| 元数据 | 根 `<theme>`，含 `version`、`uiVersion`、`title`、`author` 等标量，以及多语种容器。首版原型在此处返回 `INVALID_METADATA`。 |
| 适配 | 新增无命名空间的 `<theme>` 根节点，继续只读 `title`、`author`、`version`。`uiVersion` 与多语种容器仍按未知元素处理。UTF-8、大小、深度、禁止 DTD/外部实体、重复字段拒绝等规则保持。 |
| 解析结果 | 通过新版 Kotlin Host 解析和 API 35 模拟器 SAF 导入。读取标题 `default`、作者 Re*Index、版本 `01`，七个文件中确认 METADATA 1 项、FONT 1 项、UNKNOWN 5 项。合成回归验证了旧根节点的兼容及其他命名空间拒绝。 |
| 小米 15 实机 | 主题壁纸 `11.5.6.0` 接纳该样本，本地字体列表显示 Roboto + Noto Sans JP。详情页作者为 `Re*Index(ot_inc)`，首张实机预览与样本图片对应。一次应用尝试的截图显示 `downloadRight` 错误码 `402`，之后复查 MiSans 仍在使用。可成功应用及恢复为 `UNVERIFIED`。见 [原生主题 A 路径](phase-0.4-native-theme.md)。 |

## 官方编辑模板与未覆盖范围

小米官方编辑器 v1.6.5 的公开 Windows 发行 ZIP（148,970,248 字节）及官方教程，用于交叉核对组件名称。离线检查了模板路径，尚未用执行程序导出或预览真机。公开教程中尝试访问的最小、锁屏入门及列表示例 MTZ 下载返回 HTTP 404。仅图标和锁屏的 **真实 MTZ**、官方编辑器现制样本以及不同版本批量兼容性仍为 `UNVERIFIED`。目录或教学模板不能代替最终导出包。[官方编辑器更新日志](https://zhuti.designer.xiaomi.com/docs/notice/update.html) · [官方主题教程](https://zhuti.designer.xiaomi.com/docs/themePage/guide/) · [小米 MAML 文档](https://zhuti.designer.xiaomi.com/docs/grammar/)

| 类型 | 已用于外层分类的依据 |
|---|---|
| METADATA | 根层 `description.xml`，官方教程和真实字体包均存在。 |
| ICONS / LOCKSCREEN | 官方格式中的 `icons` 和 `lockscreen`。只为外层组件和已展开目录中的条目分类，嵌套组件保持不透明。 |
| WALLPAPER | 官方教程和提取的编辑模板中的 `miwallpaper`、`wallpaper`。 |
| FRAMEWORK | 官方参考及模板中的 `framework-res`、`framework-miui-res`。 |
| SYSTEM_UI / LAUNCHER | 官方模板的 `systemui`、`com.android.systemui`、`com.miui.home`。 |
| FONT | 作者公开真实 MTZ 中的 `fonts/` 目录。 |
| UNKNOWN | 无对应证据的条目，包括预览和未知嵌套资源。 |

解析不执行 MAML。锁屏 Manifest、资源扩展和组件嵌套可在取得合法样本后比较。输入上限、实际展开计数、Zip Slip、重复与别名、特殊条目与未知扩展字段检查保持。导入增加 30 秒超时、可取消的提供方读取和临时副本清理。超时和异常下的目标 Xiaomi 提供方表现仍需真机验证。
