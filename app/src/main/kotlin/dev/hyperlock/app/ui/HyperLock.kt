package dev.hyperlock.app.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.hyperlock.app.HyperLockViewModel
import dev.hyperlock.app.ThemeEdit
import dev.hyperlock.app.ThemeImport
import dev.hyperlock.app.diagnostics.ShizukuReading
import dev.hyperlock.app.icon.IconStudio
import dev.hyperlock.app.wallpaper.WallpaperStudio
import dev.hyperlock.core.diagnostics.Capability
import dev.hyperlock.core.diagnostics.CapabilityObservation
import dev.hyperlock.core.diagnostics.CapabilityStatus
import dev.hyperlock.core.diagnostics.DiagnosticSnapshot
import dev.hyperlock.core.diagnostics.PackageObservation
import dev.hyperlock.core.diagnostics.PackageState
import dev.hyperlock.core.diagnostics.ShizukuStatus
import dev.hyperlock.core.mtz.MtzParseError
import dev.hyperlock.core.mtz.MtzEditor
import dev.hyperlock.core.mtz.MtzResourceType

private val Ink = Color(0xFF142036)
private val Indigo = Color(0xFF2637A6)
private val Lime = Color(0xFFDAF6A2)
private val Light = lightColorScheme(
    primary = Indigo, onPrimary = Color.White, background = Color(0xFFF2F5FF), onBackground = Ink,
    surface = Color.White, onSurface = Ink, surfaceVariant = Color(0xFFE3E9FA),
    onSurfaceVariant = Color(0xFF434F6A), outlineVariant = Color(0xFFCED7ED),
)
private val Dark = darkColorScheme(
    primary = Color(0xFFBFC6FF), onPrimary = Color(0xFF172476),
    background = Color(0xFF101525), onBackground = Color(0xFFF0F2FF), surface = Color(0xFF1A2237),
    onSurface = Color(0xFFF0F2FF), surfaceVariant = Color(0xFF242F49),
    onSurfaceVariant = Color(0xFFC5CEE6), outlineVariant = Color(0xFF3D4A6A),
)

private data class Studio(val id: String, val title: String, val english: String)

private val studios = listOf(
    Studio("theme", "主题工坊", "Theme Studio"),
    Studio("icon", "图标工坊", "Icon Studio"),
    Studio("lock", "锁屏工坊", "Lock Studio"),
    Studio("home", "桌面工坊", "Home Studio"),
    Studio("quick", "控制中心", "Quick Studio"),
    Studio("gesture", "手势助手", "Gesture Studio"),
    Studio("sound", "音量助手", "Sound Studio"),
    Studio("clock", "时钟工坊", "Clock Studio"),
    Studio("wallpaper", "壁纸工坊", "Wallpaper Studio"),
    Studio("noti", "通知管理", "Noti Studio"),
    Studio("multi", "多任务增强", "Multi Studio"),
    Studio("key", "键盘工坊", "Key Studio"),
)

@Composable
fun HyperLock(model: HyperLockViewModel) {
    val snapshot by model.diagnostics.collectAsState()
    val shizuku by model.shizuku.collectAsState()
    val requestDenied by model.shizukuRequestDenied.collectAsState()
    val themeImport by model.themeImport.collectAsState()
    val themeEdit by model.themeEdit.collectAsState()
    val permissionMessage by model.permissionMessage.collectAsState()
    var page by rememberSaveable { mutableStateOf("overview") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) result.data?.data?.let(model::openMtz)
    }
    BackHandler(page != "overview") { page = "overview" }

    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light) {
        Scaffold { insets ->
            val content = Modifier.fillMaxSize().padding(insets)
            when (page) {
                "overview" -> Overview(content, snapshot, shizuku.status, onDiagnostics = {
                    model.refresh()
                    page = "diagnostics"
                }, onStudio = { page = it.id })
                "diagnostics" -> Diagnostics(
                    content, snapshot, shizuku, remember(snapshot, shizuku) { model.capabilities() },
                    permissionMessage ?: if (requestDenied) "Shizuku 授权请求未获准。" else null,
                    onBack = { page = "overview" }, onRefresh = model::refresh,
                    onAuthorize = model::requestShizukuAuthorization,
                )
                "theme" -> ThemeStudio(content, themeImport, themeEdit, model, onBack = { page = "overview" },
                    onCancel = model::cancelMtzImport, onImport = {
                    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .setType("*/*")
                        .addCategory(Intent.CATEGORY_OPENABLE)
                        .putExtra(Intent.EXTRA_LOCAL_ONLY, true)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    try {
                        picker.launch(intent)
                    } catch (_: ActivityNotFoundException) {
                        model.onPickerUnavailable()
                    }
                })
                "wallpaper" -> WallpaperStudio(content, onBack = { page = "overview" })
                "icon" -> IconStudio(content, onBack = { page = "overview" })
                else -> {
                    val studio = studios.firstOrNull { it.id == page }
                    Column(content.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        PageHeader(studio?.title ?: "工作室", onBack = { page = "overview" })
                        Text("待开发", style = MaterialTheme.typography.titleMedium)
                        Text("此模块尚未提供可执行的功能。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun Overview(
    modifier: Modifier,
    snapshot: DiagnosticSnapshot,
    shizuku: ShizukuStatus,
    onDiagnostics: () -> Unit,
    onStudio: (Studio) -> Unit,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(150.dp),
        modifier = modifier,
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) { Brand() }
        item(span = { GridItemSpan(maxLineSpan) }) { DeviceCard(snapshot, shizuku, onDiagnostics) }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Text(
                "工作室", Modifier.padding(top = 7.dp).semantics { heading() },
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
            )
        }
        items(studios, key = { it.id }) { studio ->
            Card(
                onClick = { onStudio(studio) },
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
                Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        studio.english, style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(studio.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        when (studio.id) {
                            "theme" -> "本地编辑"
                            "icon" -> "编辑与导出"
                            "wallpaper" -> "主屏壁纸"
                            else -> "待开发"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = if (studio.id in setOf("theme", "icon", "wallpaper")) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun Brand() {
    Row(
        Modifier.padding(bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Surface(color = Indigo, shape = RoundedCornerShape(13.dp)) {
            Box(Modifier.size(43.dp), contentAlignment = Alignment.Center) {
                Text(
                    "H", color = Lime, style = MaterialTheme.typography.headlineSmall,
                    fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold,
                )
            }
        }
        Column {
            Text(
                "澎湃工坊", Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
            )
            Text("HyperLock", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun DeviceCard(snapshot: DiagnosticSnapshot, shizuku: ShizukuStatus, onDiagnostics: () -> Unit) {
    Surface(color = Indigo, shape = RoundedCornerShape(24.dp), contentColor = Color.White) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text("当前设备", color = Lime, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            Text(snapshot.device.model, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Surface(color = Color(0xFF3445B7), contentColor = Color.White, shape = RoundedCornerShape(13.dp)) {
                Row(Modifier.fillMaxWidth().padding(11.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Metric("HyperOS 版本候选", snapshot.hyperOsCandidate ?: "未识别", Modifier.weight(1.55f))
                    Metric("Android API", snapshot.device.apiLevel.toString(), Modifier.weight(0.85f))
                }
            }
            HeroDetail("主题管理器", snapshot.themeManager.versionLabel())
            HeroDetail("小米桌面", if (snapshot.home.packageName == "com.miui.home") snapshot.home.versionLabel() else "未识别")
            HeroDetail("Shizuku", shizuku.label())
            Button(
                onClick = onDiagnostics,
                colors = ButtonDefaults.buttonColors(containerColor = Lime, contentColor = Ink),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("系统能力检测", fontWeight = FontWeight.Bold) }
        }
    }
}

@Composable
private fun Metric(label: String, value: String, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, color = Color(0xFFE0E5FF), style = MaterialTheme.typography.labelSmall)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun HeroDetail(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        Text(label, Modifier.weight(0.95f), color = Color(0xFFE0E5FF), style = MaterialTheme.typography.bodySmall)
        Text(value, Modifier.weight(1.75f), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Diagnostics(
    modifier: Modifier,
    snapshot: DiagnosticSnapshot,
    shizuku: ShizukuReading,
    capabilities: List<Capability>,
    permissionMessage: String?,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onAuthorize: () -> Unit,
) {
    LazyColumn(modifier, contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            PageHeader("系统能力检测", onBack, onRefresh)
            Text("设备观测", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        item {
            Detail(listOf(snapshot.device.manufacturer, snapshot.device.model).joinToString(" "), snapshot.device.codename)
            Detail("Android ${snapshot.device.androidRelease}", "API ${snapshot.device.apiLevel}")
            Detail("HyperOS 版本候选", snapshot.hyperOsCandidate ?: "未识别")
            Detail("主题管理器 · ${snapshot.themeManager.packageName ?: "未解析"}", snapshot.themeManager.versionLabel())
            Detail("默认桌面 · ${snapshot.home.packageName ?: "未解析"}", snapshot.home.versionLabel())
            Detail("Shizuku", shizuku.status.label())
            Detail("管理器安装", when (shizuku.signal.installed) {
                true -> "可见"
                false -> "未检测到"
                null -> "未知"
            })
            Detail("Shizuku API / 后端 UID", listOf(
                shizuku.apiVersion?.toString() ?: "未知",
                shizuku.signal.backendUid?.toString() ?: "未知",
            ).joinToString(" / "))
            if (shizuku.status == ShizukuStatus.NOT_AUTHORIZED || shizuku.status == ShizukuStatus.PERMISSION_REVOKED) {
                Button(onClick = onAuthorize) { Text("请求 Shizuku 授权") }
            }
            permissionMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        item { Text("能力状态", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        items(capabilities, key = { it.capabilityId }) { capability ->
            val observation = capability.observation.label()
            val status = capability.verificationStatus.label()
            Detail(capability.label, listOfNotNull(observation, status, capability.limitations).joinToString(" · "))
        }
    }
}

@Composable
private fun ThemeStudio(
    modifier: Modifier,
    state: ThemeImport,
    edit: ThemeEdit,
    model: HyperLockViewModel,
    onBack: () -> Unit,
    onCancel: () -> Unit,
    onImport: () -> Unit,
) {
    var replacePath by rememberSaveable { mutableStateOf<String?>(null) }
    val png = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val path = replacePath
        replacePath = null
        if (result.resultCode == Activity.RESULT_OK && path != null) {
            result.data?.data?.let { model.replaceThemePng(path, it) }
        }
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) result.data?.data?.let(model::saveEditedTheme)
    }
    LazyColumn(modifier, contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            PageHeader("主题工坊", onBack)
            Text("查看本地 MTZ，替换可编辑的 PNG 后另存副本。")
            val importing = state == ThemeImport.Reading || state == ThemeImport.Cancelling
            Button(onClick = onImport, enabled = !importing && !edit.working, modifier = Modifier.padding(top = 8.dp)) {
                Text("选择本地 MTZ")
            }
        }
        when (state) {
            ThemeImport.Empty -> Unit
            ThemeImport.PickerUnavailable -> item { Text("系统文件选择器不可用。", color = MaterialTheme.colorScheme.error) }
            ThemeImport.TimedOut -> item { Text("导入已超时。请检查文件来源或选择较小的主题。", color = MaterialTheme.colorScheme.error) }
            ThemeImport.Reading -> item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text("正在检查主题文件")
                    TextButton(onClick = onCancel) { Text("取消") }
                }
            }
            ThemeImport.Cancelling -> item { Text("正在取消导入") }
            is ThemeImport.Rejected -> item { Text(state.error.label(), color = MaterialTheme.colorScheme.error) }
            is ThemeImport.Parsed -> {
                val theme = state.theme
                item {
                    Detail("主题名称", theme.title ?: "未提供")
                    Detail("作者", theme.author ?: "未提供")
                    Detail("版本", theme.version ?: "未提供")
                    val draft = edit.path
                    edit.message?.let { Text(it) }
                    if (edit.working) Text("正在处理资源…")
                    if (draft != null) {
                        Text("已替换 $draft", style = MaterialTheme.typography.bodySmall)
                        Button(enabled = !edit.working, onClick = {
                            try {
                                save.launch(studioDocument("application/octet-stream", "hyperlock-edited.mtz"))
                            } catch (_: ActivityNotFoundException) {
                                model.onPickerUnavailable()
                            }
                        }) { Text("另存 MTZ 副本") }
                    }
                    if (theme.entries.none(MtzEditor::canReplace)) {
                        Text("此主题没有可替换的外层预览或壁纸 PNG。")
                    }
                    Text("资源 · ${theme.entries.size} 项", Modifier.padding(top = 12.dp), fontWeight = FontWeight.Bold)
                }
                items(theme.entries, key = { it.path }) { entry ->
                    if (MtzEditor.canReplace(entry)) {
                        TextButton(enabled = !edit.working, onClick = {
                            replacePath = entry.path
                            try {
                                png.launch(studioDocument("image/png"))
                            } catch (_: ActivityNotFoundException) {
                                replacePath = null
                                model.onPickerUnavailable()
                            }
                        }) { Text("替换 ${entry.path}") }
                    }
                    Detail(entry.path, "${entry.resourceType.label()} · ${entry.sizeBytes} 字节")
                }
            }
        }
    }
}

@Composable
internal fun PageHeader(title: String, onBack: () -> Unit, onRefresh: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TextButton(onClick = onBack, contentPadding = PaddingValues(horizontal = 7.dp)) { Text("返回") }
        Text(title, Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        if (onRefresh != null) TextButton(onClick = onRefresh) { Text("刷新") }
    }
}

@Composable
private fun Detail(title: String, value: String) {
    Column(Modifier.fillMaxWidth()) {
        Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        Text(
            value, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        HorizontalDivider(Modifier.padding(vertical = 7.dp))
    }
}

private fun PackageObservation.versionLabel(): String = when (state) {
    PackageState.FOUND -> listOfNotNull(versionName, versionCode?.let { "($it)" }).joinToString(" ").ifBlank { "版本未知" }
    PackageState.NOT_FOUND -> "未检测到可见安装"
    PackageState.QUERY_FAILED -> "查询受限"
    PackageState.HOME_UNRESOLVED -> "未解析默认桌面"
}

private fun CapabilityStatus.label(): String = when (this) {
    CapabilityStatus.SUPPORTED -> "已观测"
    CapabilityStatus.PARTIALLY_SUPPORTED -> "部分验证"
    CapabilityStatus.PERMISSION_REQUIRED -> "需要授权"
    CapabilityStatus.UNSUPPORTED -> "不支持"
    CapabilityStatus.UNVERIFIED -> "未验证"
}

private fun CapabilityObservation.label(): String? = when (this) {
    CapabilityObservation.OBSERVED, CapabilityObservation.NOT_OBSERVED -> null
    CapabilityObservation.CANDIDATE -> "候选"
    CapabilityObservation.AUTHORIZED -> "当前已授权"
    CapabilityObservation.AUTHORIZATION_REQUIRED -> "当前待授权"
}

private fun MtzResourceType.label(): String = when (this) {
    MtzResourceType.ICONS -> "图标"
    MtzResourceType.LOCKSCREEN -> "锁屏"
    MtzResourceType.WALLPAPER -> "壁纸"
    MtzResourceType.FRAMEWORK -> "系统框架"
    MtzResourceType.SYSTEM_UI -> "系统界面"
    MtzResourceType.LAUNCHER -> "桌面"
    MtzResourceType.FONT -> "字体"
    MtzResourceType.METADATA -> "元数据"
    MtzResourceType.UNKNOWN -> "未知"
}

private fun ShizukuStatus.label(): String = when (this) {
    ShizukuStatus.NOT_INSTALLED -> "当前用户未检测到安装"
    ShizukuStatus.INSTALLATION_UNKNOWN -> "安装状态未知"
    ShizukuStatus.SERVICE_NOT_CONNECTED -> "已安装 · 服务未启动或未连接"
    ShizukuStatus.NOT_AUTHORIZED -> "服务已连接 · 未授权"
    ShizukuStatus.AUTHORIZED_SHELL -> "已授权 · Shell 后端"
    ShizukuStatus.PERMISSION_REVOKED -> "权限已撤回"
    ShizukuStatus.BINDER_DISCONNECTED -> "Binder 已断开"
    ShizukuStatus.UNSUPPORTED_BACKEND -> "非允许的后端"
    ShizukuStatus.CONNECTION_UNKNOWN -> "服务或授权状态未知"
}

private fun MtzParseError.label(): String = when (this) {
    MtzParseError.INVALID_ARCHIVE -> "文件不是完整且有效的 MTZ 归档。"
    MtzParseError.LIMIT_EXCEEDED -> "文件或资源超出安全大小限制。"
    MtzParseError.UNSAFE_ENTRY -> "文件包含不安全或重复的资源条目。"
    MtzParseError.UNSUPPORTED_ARCHIVE -> "此归档使用了暂不支持的 ZIP 特性。"
    MtzParseError.INVALID_METADATA -> "主题描述 XML 无效或包含不安全内容。"
    MtzParseError.IO_ERROR -> "无法读取文件，请重新选择本机文件。"
}
