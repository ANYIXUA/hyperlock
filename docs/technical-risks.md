# 技术风险与设计自审

## 主题机制核查

| 路径 | 证据与本项目决策 |
|---|---|
| HyperLock 内导入 | Android SAF 授权单个文件。小米官方编辑器文档描述 MTZ 打开和导出。HyperLock 的本地解析与系统应用为独立能力。 [Android SAF](https://developer.android.com/training/data-storage/shared/documents-files) · [小米主题入门](https://zhuti.designer.xiaomi.com/docs/themePage/guide/index.html) |
| 官方工具实机预览 | 小米文档有连接手机与通过编辑器应用预览流程。目标 HyperOS 4、签名或账号要求、授权范围和工具可用性均需复验。 [小米主题入门](https://zhuti.designer.xiaomi.com/docs/themePage/guide/index.html#导出-应用) |
| 设计师提交与官方商店 | 通过小米设计师站按规范提交主题并经审核。用户可在部分官方描述的主题界面上按组件应用，包括图标。版权、账号、网络、地区及 HyperOS 4 行为仍需验证。 [小米上传审核规范](https://zhuti.designer.xiaomi.com/docs/audit/theme.html) · [小米主题组件说明](https://www.mi.com/sg/support/article/KA-33155/) |
| 原生本地 MTZ | 仅检查官方 UI、受支持文件打开方式和官方说明。若系统未呈现合规入口或拒绝，记录证据并暂停，不调用未验证的私有组件。 |

## 风险清单

| 风险 | 影响 | 决策及停线依据 |
|---|---|---|
| 厂商版本信号和 ROM 分化 | 高 | `ro.mi.os.version.incremental` 等作为社区候选，增量及候选字段与关于手机交叉验证，包名和路径随 ROM 采集。冲突保留原值，不能用来开启权限。 [Fastfetch Android 参考实现](https://raw.githubusercontent.com/fastfetch-cli/fastfetch/dev/src/detection/displayserver/displayserver_android.c) |
| 应用可见性、用户/工作资料与 Shell 权限差异 | 高 | 按当前用户及身份分别报告。主题候选包由公开包记录交叉参考。精确核验解析器 Activity、未匹配和查询失败。目录只探测有来源的路径。拒绝不重试特权路径。 [Android 包可见性](https://developer.android.com/training/package-visibility) · [ADB](https://developer.android.com/tools/adb) · [小米组件公开包名记录](https://ooosec.com/programs/xiaomi) |
| Shizuku 服务和授权状态变化 | 高 | 安装、Binder、UID、客户端授权独立。仅实际提交前的状态有效，断连或授权撤回使快照失效。 [Shizuku 管理器与源代码](https://github.com/RikkaApps/Shizuku) · [Shizuku API](https://github.com/RikkaApps/Shizuku-API) |
| 主题签名、地区及官方入口差异 | 高 | 先走授权的作者/主题商店。旧版官方教程仅证明该流程曾记录。找不到入口或出现限制即停，不改包身份、不改系统应用。 |
| 原生图标的实现粒度 | 高 | 单独核验主题组件和真实第三方图标对象。快捷方式经过系统确认，单独新增并由用户删除。它的成功只更新 C07b。 [ShortcutManager](https://developer.android.com/reference/android/content/pm/ShortcutManager) |
| 壁纸异步、锁屏耦合及旧状态不可读 | 高 | 用用户源图或可重选预设备份，记录前后 ID（如果可用）及视觉效果，检查锁屏副作用，恢复再复验。不能安全恢复时停止实验。 [WallpaperManager](https://developer.android.com/reference/android/app/WallpaperManager) |
| ZIP 与 MAML 输入 | 高 | 从实际展开字节设限，防路径穿越、压缩炸弹、外部引用及资源消耗。预览不执行 MAML，失败事务清理。 [Android Zip 路径穿越防护](https://developer.android.com/privacy-and-security/risks/zip-path-traversal) · [小米 MAML](https://zhuti.designer.xiaomi.com/docs/grammar/) |
| 构建依赖及 Host 缓存 | 中 | 工作区独立可写 Gradle 目录已验证启动；Android 依赖组合留待最小构建。避免把缓存命中当作完整构建证据。 |

## 自审结论

- **权限边界。** 已明确 App、Shizuku Shell、Host ADB Shell 和官方 UI 的身份；没有通用 Shell 或间接绕授权的业务入口。脚本设计只读取最小诊断数据。
- **兼容性。** 包名和属性只作可检查的候选；目录由目标证据驱动；HyperOS 4 发布信息与真机观察分别存档。矩阵区分公开平台契约和实测能力。
- **验证与恢复。** 先留基线再确认。SDK 返回值、ADB 退出值和主题预览均需要独立观察。壁纸恢复前置、崩溃对账和外部变更冲突有停线条件。
- **依赖与范围。** Android 工程、APK、MTZ/MAML 实现、Shizuku 客户端和设备写入实验等待用户审核。需核实首个目标 ROM、可用官方主题入口及默认资源路径。
