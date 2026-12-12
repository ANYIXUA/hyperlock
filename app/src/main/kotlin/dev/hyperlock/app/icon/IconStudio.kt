package dev.hyperlock.app.icon

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.hyperlock.app.ui.PageHeader
import dev.hyperlock.app.ui.readStudioPng
import dev.hyperlock.app.ui.studioDocument
import dev.hyperlock.app.ui.writeStudioPng
import dev.hyperlock.core.icon.IconShape
import dev.hyperlock.core.icon.IconStyle
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private val styleSaver = listSaver<IconStyle, Any>(
    save = { listOf(it.shape.name, it.background, it.zoom, it.x, it.y) },
    restore = { IconStyle.fromSettings(it[0] as String, it[1] as Int, it[2] as Float, it[3] as Float, it[4] as Float) },
)
private val keysSaver = listSaver<List<String>, String>(save = { it }, restore = { it.toList() })

@Composable
internal fun IconStudio(modifier: Modifier, onBack: () -> Unit) {
    val context = LocalContext.current
    val files = remember(context) { IconFiles(context) }
    val manager = context.packageManager
    val scope = rememberCoroutineScope()
    var apps by remember { mutableStateOf<List<LaunchableApp>?>(null) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var draft by rememberSaveable(stateSaver = styleSaver) { mutableStateOf(IconStyle()) }
    var batch by rememberSaveable { mutableStateOf(false) }
    var batchKeys by rememberSaveable(stateSaver = keysSaver) { mutableStateOf(emptyList<String>()) }
    var artwork by remember { mutableStateOf<Bitmap?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by rememberSaveable { mutableStateOf<String?>(null) }
    var colorDialog by rememberSaveable { mutableStateOf(false) }
    val chosen = apps?.firstOrNull { it.key == editing }
    val preview = remember(artwork, draft) { artwork?.let { renderIcon(it, draft) } }

    fun goBack() {
        if (busy) return
        message = null
        when {
            editing != null -> editing = null
            batch -> {
                batch = false
                batchKeys = emptyList()
            }
            else -> onBack()
        }
    }
    BackHandler { goBack() }

    fun runWork(block: suspend () -> Unit) {
        busy = true
        message = null
        scope.launch {
            try {
                block()
            } catch (_: IOException) {
                message = "文件读写失败，请重试。"
            } catch (_: IllegalArgumentException) {
                message = "请选择可读取且尺寸合规的静态 PNG。"
            } catch (_: SecurityException) {
                message = "文件访问未获授权。"
            } catch (_: PackageManager.NameNotFoundException) {
                message = "应用入口已不可用，请重新打开图标工坊。"
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(manager) { apps = withContext(Dispatchers.IO) { launchableApps(manager) } }
    LaunchedEffect(chosen) {
        artwork = null
        if (chosen != null) {
            try {
                artwork = withContext(Dispatchers.IO) { files.artwork(chosen, manager) }
            } catch (_: PackageManager.NameNotFoundException) {
                message = "应用入口已不可用，仍可导入 PNG。"
            }
        }
    }

    val importPng = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data
        if (result.resultCode == Activity.RESULT_OK && uri != null && chosen != null) runWork {
            artwork = withContext(Dispatchers.IO) {
                readStudioPng(context, uri, maxEdge = 1024).also { files.importArtwork(chosen, it) }
            }
            message = "PNG 已保存到此图标。"
        }
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data
        if (result.resultCode == Activity.RESULT_OK && uri != null && chosen != null) {
            val style = draft
            val rendered = preview
            runWork {
                withContext(Dispatchers.IO) {
                    require(uri.scheme == "content")
                    val bitmap = rendered ?: renderIcon(files.artwork(chosen, manager), style)
                    context.contentResolver.openOutputStream(uri, "w")?.use(bitmap::writeStudioPng)
                        ?: throw IOException("PNG destination unavailable")
                }
                message = "已导出 512 × 512 PNG。"
            }
        }
    }

    fun openEditor(app: LaunchableApp) {
        draft = files.style(app.key)
        artwork = null
        message = null
        editing = app.key
    }

    LazyColumn(modifier, contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            PageHeader(if (chosen != null && batch) "批量样式" else "图标工坊", ::goBack)
            message?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        if (chosen == null) {
            item {
                val available = apps
                when {
                    available == null -> Text("正在读取应用入口…")
                    available.isEmpty() -> Text("未找到可查询的桌面应用入口。")
                    batch -> Button(enabled = batchKeys.isNotEmpty(), onClick = {
                        available.firstOrNull { it.key in batchKeys }?.let(::openEditor)
                    }) { Text("编辑所选 ${batchKeys.size} 项") }
                    else -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("桌面应用 · ${available.size} 项", Modifier.weight(1f))
                        TextButton(onClick = { batch = true }) { Text("批量样式") }
                    }
                }
            }
            items(apps.orEmpty(), key = { it.key }) { app ->
                val checked = app.key in batchKeys
                val click = if (batch) Modifier.toggleable(checked, role = Role.Checkbox, onValueChange = {
                    batchKeys = if (checked) batchKeys - app.key else batchKeys + app.key
                }) else Modifier.clickable { openEditor(app) }
                Row(Modifier.fillMaxWidth().then(click).padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (batch) Checkbox(checked, onCheckedChange = null, modifier = Modifier.padding(end = 12.dp))
                    AppThumbnail(manager, app)
                    Column(Modifier.weight(1f)) {
                        Text(app.label, style = MaterialTheme.typography.titleMedium)
                        Text(app.component.packageName, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                HorizontalDivider()
            }
        } else {
            item {
                Text(if (batch) "已选 ${batchKeys.size} 项 · 预览 ${chosen.label}" else chosen.label,
                    style = MaterialTheme.typography.titleMedium)
                Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                    preview?.let {
                        Image(it.asImageBitmap(), "图标实时预览",
                            Modifier.size(132.dp).background(MaterialTheme.colorScheme.surfaceVariant))
                    }
                }
                if (!batch) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = !busy, onClick = {
                        try {
                            importPng.launch(studioDocument("image/png"))
                        } catch (_: ActivityNotFoundException) {
                            message = "系统文件选择器不可用。"
                        }
                    }) { Text("导入 PNG") }
                    TextButton(enabled = !busy, onClick = { runWork {
                        artwork = withContext(Dispatchers.IO) {
                            files.clearArtwork(chosen)
                            files.artwork(chosen, manager)
                        }
                    } }) { Text("用应用原图") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((shape, label) in listOf(IconShape.CIRCLE to "圆形", IconShape.ROUNDED to "圆角矩形", IconShape.SQUARE to "方形")) {
                        FilterChip(selected = draft.shape == shape, enabled = !busy,
                            onClick = { draft = draft.copy(shape = shape) }, label = { Text(label) })
                    }
                }
                TextButton(enabled = !busy, onClick = { colorDialog = true }) {
                    Box(Modifier.padding(end = 8.dp).size(16.dp).background(Color(draft.background)))
                    Text(if (draft.background == 0) "背景：透明" else "背景：#${draft.background.toUInt().toString(16).uppercase().padStart(8, '0')}")
                }
                StyleSlider("缩放", draft.zoom, 0.5f..2f, !busy) { draft = draft.copy(zoom = it) }
                StyleSlider("水平位置", draft.x, -1f..1f, !busy) { draft = draft.copy(x = it) }
                StyleSlider("垂直位置", draft.y, -1f..1f, !busy) { draft = draft.copy(y = it) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = !busy, onClick = { runWork {
                        val style = draft
                        val keys = if (batch) batchKeys else listOf(chosen.key)
                        withContext(Dispatchers.IO) { files.saveStyle(keys, style) }
                        message = if (batch) "已保存 ${keys.size} 项样式，各自的原图已保留。" else "样式已保存。"
                    } }) { Text(if (batch) "保存批量样式" else "保存样式") }
                    if (!batch) TextButton(enabled = !busy && preview != null, onClick = {
                        try {
                            export.launch(studioDocument("image/png", "${chosen.component.packageName}.png"))
                        } catch (_: ActivityNotFoundException) {
                            message = "系统文件选择器不可用。"
                        }
                    }) { Text("导出 PNG") }
                }
            }
        }
    }

    if (colorDialog) BackgroundDialog(draft.background, onClose = { colorDialog = false }, onPick = {
        draft = draft.copy(background = it)
        colorDialog = false
    })
}

@Composable
private fun AppThumbnail(manager: PackageManager, app: LaunchableApp) {
    val bitmap by produceState<Bitmap?>(null, app.key) {
        value = withContext(Dispatchers.IO) {
            try {
                appIcon(manager, app, 128)
            } catch (_: PackageManager.NameNotFoundException) {
                null
            }
        }
    }
    Box(Modifier.padding(end = 12.dp).size(40.dp)) {
        bitmap?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize()) }
    }
}

@Composable
private fun StyleSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, enabled: Boolean, onChange: (Float) -> Unit) {
    Text("$label ${(value * 100).roundToInt()}%")
    Slider(value, onChange, enabled = enabled, valueRange = range,
        modifier = Modifier.semantics { contentDescription = label })
}

@Composable
private fun BackgroundDialog(current: Int, onClose: () -> Unit, onPick: (Int) -> Unit) {
    var hex by rememberSaveable { mutableStateOf(current.toUInt().toString(16).uppercase().padStart(8, '0')) }
    val color = when (hex.length) {
        6 -> "FF$hex".toUIntOrNull(16)
        8 -> hex.toUIntOrNull(16)
        else -> null
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("背景颜色") },
        text = {
            Column {
                Row {
                    TextButton(onClick = { onPick(0) }) { Text("透明") }
                    TextButton(onClick = { onPick(0xFFFFFFFF.toInt()) }) { Text("白色") }
                    TextButton(onClick = { onPick(0xFF142036.toInt()) }) { Text("深蓝") }
                }
                OutlinedTextField(hex, { hex = it.trim().removePrefix("#").take(8) }, singleLine = true,
                    label = { Text("RGB 或 ARGB 十六进制") }, isError = color == null)
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("取消") } },
        confirmButton = { TextButton(enabled = color != null, onClick = { color?.let { onPick(it.toInt()) } }) { Text("选用") } },
    )
}
