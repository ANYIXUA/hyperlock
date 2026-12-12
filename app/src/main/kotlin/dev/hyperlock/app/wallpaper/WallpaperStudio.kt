package dev.hyperlock.app.wallpaper

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Rect
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.hyperlock.core.wallpaper.WallpaperAccess
import dev.hyperlock.core.wallpaper.WallpaperIds
import dev.hyperlock.core.wallpaper.WallpaperKind
import dev.hyperlock.core.wallpaper.WallpaperRequest
import dev.hyperlock.core.wallpaper.WallpaperResult
import dev.hyperlock.core.wallpaper.WallpaperSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
fun WallpaperStudio(modifier: Modifier, onBack: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val gateway = remember(context) { WallpaperRuntime.gateway(context) }
    val scope = rememberCoroutineScope()
    var snapshot by remember { mutableStateOf<WallpaperSnapshot?>(null) }
    var original by remember { mutableStateOf<SelectedImage?>(null) }
    var replacement by remember { mutableStateOf<SelectedImage?>(null) }
    var target by rememberSaveable { mutableStateOf(WallpaperKind.APPLY) }
    var request by remember { mutableStateOf<WallpaperRequest<WallpaperImage>?>(null) }
    var reviewRecordId by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var x by remember { mutableFloatStateOf(0.5f) }
    var y by remember { mutableFloatStateOf(0.5f) }
    val configuration = LocalConfiguration.current
    val aspect = (configuration.screenWidthDp.toFloat() / configuration.screenHeightDp.coerceAtLeast(1))
        .coerceIn(0.4f, 2.5f)
    val crop = replacement?.let { cropRect(it, aspect, zoom, x, y) }

    LaunchedEffect(gateway) { snapshot = withContext(Dispatchers.IO) { gateway.inspect() } }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data
        if (result.resultCode == Activity.RESULT_OK && uri != null) {
            val selectedTarget = target
            if (selectedTarget == WallpaperKind.RESTORE) original = null else replacement = null
            busy = true
            message = null
            scope.launch {
                try {
                    val loaded = withContext(Dispatchers.IO) { decodeWallpaper(context, uri) }
                    when (selectedTarget) {
                        WallpaperKind.RESTORE -> original = loaded
                        WallpaperKind.APPLY -> {
                            replacement = loaded
                            zoom = 1f
                            x = 0.5f
                            y = 0.5f
                        }
                    }
                } catch (_: java.io.IOException) {
                    message = "无法读取所选文件，请重新选择本机静态图片。"
                } catch (_: IllegalArgumentException) {
                    message = "图片无效、为动态图片或尺寸超限。"
                } catch (_: SecurityException) {
                    message = "图片读取权限已失效，请重新选择。"
                } finally {
                    busy = false
                }
            }
        }
    }

    fun select(kind: WallpaperKind) {
        target = kind
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*")
            .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            picker.launch(intent)
        } catch (_: ActivityNotFoundException) {
            message = "系统文件选择器不可用。"
        }
    }

    val state = snapshot
    val record = state?.journal
    val active = record?.takeUnless { it.manuallyReviewed }
    val restoring = active?.kind == WallpaperKind.APPLY && active.result == WallpaperResult.VERIFIED
    val unresolved = active != null && active.result != WallpaperResult.VERIFIED
    val conflict = restoring && state?.ids != record?.after
    val originalMatches = original != null && (!restoring || record?.originalFingerprint == original?.fingerprint)
    val canWrite = state?.access == WallpaperAccess.ALLOWED && state.ids.observable && state.journalReadable &&
        !unresolved && !conflict && originalMatches && (restoring || crop != null)

    Column(modifier.verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack, enabled = !busy) { Text("返回") }
            Text("壁纸工坊", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            TextButton(enabled = !busy, onClick = {
                scope.launch { snapshot = withContext(Dispatchers.IO) { gateway.inspect() } }
            }) { Text("刷新") }
        }
        Text("仅申请设置静态主屏壁纸。共用壁纸时锁屏显示也可能变化，请在桌面和锁屏分别核对。")
        Text(state?.access?.label() ?: "正在检查系统壁纸权限…", color = MaterialTheme.colorScheme.onSurfaceVariant)
        state?.ids?.let { Text("当前 ${it.label()}", style = MaterialTheme.typography.bodySmall) }
        when {
            state?.journalReadable == false -> Text(WallpaperResult.JOURNAL_ERROR.label())
            conflict -> Text(WallpaperResult.CONFLICT.label())
        }
        record?.let {
            Text(if (it.result == WallpaperResult.VERIFIED) {
                if (it.kind == WallpaperKind.APPLY) "主屏设置：系统 ID 核对通过。" else "主屏恢复：系统 ID 核对通过。"
            } else it.result.label())
            if (it.result == WallpaperResult.VERIFIED) {
                Text("视觉验收待核对。请分别查看桌面和锁屏。", style = MaterialTheme.typography.bodySmall)
            }
            Text("操作前 ${it.before.label()}", style = MaterialTheme.typography.bodySmall)
            it.after?.let { ids -> Text("操作后 ${ids.label()}", style = MaterialTheme.typography.bodySmall) }
            if (it.manuallyReviewed) Text("已手动核对并结束记录。")
        }
        if (unresolved || conflict) {
            Text("请检查桌面和锁屏，必要时使用系统壁纸设置手动恢复。", color = MaterialTheme.colorScheme.error)
            TextButton(enabled = !busy && (unresolved || state?.ids?.observable == true),
                onClick = { reviewRecordId = active?.id }) { Text("结束本次记录") }
        } else {
            Text("请保留当前静态主屏壁纸的原图。工坊只在本次打开期间使用图片，恢复时可重新选择同一张原图。")
            Button(enabled = !busy, onClick = { select(WallpaperKind.RESTORE) }) {
                Text(if (original == null) "选择恢复原图" else "更换恢复原图")
            }
            original?.let {
                Image(it.bitmap.asImageBitmap(), "恢复原图预览", Modifier.fillMaxWidth().height(130.dp))
                if (!originalMatches) Text("所选图片与本次操作登记的恢复原图不同。", color = MaterialTheme.colorScheme.error)
            }
            if (!restoring) {
                Button(enabled = !busy, onClick = { select(WallpaperKind.APPLY) }) { Text("选择新壁纸") }
                replacement?.let { image ->
                    crop?.let { area -> CropPreview(image, area, aspect) }
                    Text("缩放 ${((zoom * 100).roundToInt())}%")
                    Slider(zoom, { zoom = it }, enabled = !busy, valueRange = 1f..3f,
                        modifier = Modifier.semantics { contentDescription = "缩放" })
                    Text("水平位置")
                    Slider(x, { x = it }, enabled = !busy, modifier = Modifier.semantics { contentDescription = "水平位置" })
                    Text("垂直位置")
                    Slider(y, { y = it }, enabled = !busy, modifier = Modifier.semantics { contentDescription = "垂直位置" })
                }
            }
            Button(enabled = !busy && canWrite, onClick = {
                val saved = original ?: return@Button
                val image = if (restoring) WallpaperImage(saved.bitmap)
                else WallpaperImage(replacement?.bitmap ?: return@Button, crop ?: return@Button)
                val kind = if (restoring) WallpaperKind.RESTORE else WallpaperKind.APPLY
                request = WallpaperRequest(kind, image, saved.fingerprint, state?.ids ?: return@Button, false)
            }) { Text(if (restoring) "恢复主屏壁纸" else "应用到主屏") }
        }
        if (busy) Text("正在处理…")
        message?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }

    request?.let { pending ->
        val restore = pending.kind == WallpaperKind.RESTORE
        AlertDialog(
            onDismissRequest = { request = null },
            title = { Text(if (restore) "确认恢复主屏壁纸" else "确认应用主屏壁纸") },
            text = { Text(if (restore) "确认使用所选原图恢复主屏。系统可能重新裁剪，操作后请核对桌面和锁屏。"
                else "请确认恢复原图对应当前静态主屏壁纸。继续会替换主屏壁纸，共用壁纸时锁屏也可能受影响。") },
            dismissButton = { TextButton(onClick = { request = null }) { Text("取消") } },
            confirmButton = {
                Button(onClick = {
                    request = null
                    busy = true
                    message = null
                    scope.launch {
                        val (result, updated) = withContext(Dispatchers.IO) {
                            gateway.run(pending.copy(confirmed = true)) to gateway.inspect()
                        }
                        snapshot = updated
                        message = if (result == updated.journal?.result) null else result.label()
                        if (restore && result == WallpaperResult.VERIFIED) {
                            original = null
                            replacement = null
                        }
                        busy = false
                    }
                }) { Text(if (restore) "确认恢复" else "确认应用") }
            },
        )
    }

    reviewRecordId?.let { recordId ->
        AlertDialog(
            onDismissRequest = { reviewRecordId = null },
            title = { Text("确认已手动核对") },
            text = { Text("请先核对桌面和锁屏，并完成所需的手动恢复。结束记录会关闭本次的工坊恢复入口。") },
            dismissButton = { TextButton(onClick = { reviewRecordId = null }) { Text("取消") } },
            confirmButton = {
                Button(onClick = {
                    reviewRecordId = null
                    busy = true
                    scope.launch {
                        val (result, updated) = withContext(Dispatchers.IO) {
                            gateway.confirmManualReview(recordId, true) to gateway.inspect()
                        }
                        snapshot = updated
                        message = if (result == WallpaperResult.MANUALLY_REVIEWED) null else result.label()
                        if (result == WallpaperResult.MANUALLY_REVIEWED) {
                            original = null
                            replacement = null
                        }
                        busy = false
                    }
                }) { Text("确认结束") }
            },
        )
    }
}

@Composable
private fun CropPreview(image: SelectedImage, crop: Rect, aspect: Float) {
    val thumbnail = remember(image) { image.bitmap.asImageBitmap() }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(Modifier.height(270.dp).aspectRatio(aspect).clip(RoundedCornerShape(14.dp))) {
            Canvas(Modifier.fillMaxSize().semantics { contentDescription = "新壁纸裁剪预览" }) {
                drawImage(thumbnail, srcOffset = IntOffset(crop.left, crop.top),
                    srcSize = IntSize(crop.width(), crop.height()),
                    dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
            }
        }
    }
    Text("裁剪预览 · 实际显示由系统决定", style = MaterialTheme.typography.bodySmall)
}

private fun cropRect(image: SelectedImage, aspect: Float, zoom: Float, x: Float, y: Float): Rect {
    val width = image.bitmap.width
    val height = image.bitmap.height
    val fitWidth = minOf(width.toFloat(), height * aspect)
    val cropWidth = (fitWidth / zoom).roundToInt().coerceIn(1, width)
    val cropHeight = (fitWidth / aspect / zoom).roundToInt().coerceIn(1, height)
    val left = ((width - cropWidth) * x).roundToInt()
    val top = ((height - cropHeight) * y).roundToInt()
    return Rect(left, top, left + cropWidth, top + cropHeight)
}

private fun WallpaperIds.label(): String {
    val lockId = lock
    val lockLabel = when {
        lockId == null -> "未知"
        lockId < 0 -> "无独立 ID"
        else -> lockId.toString()
    }
    return "主屏 ${system ?: "未知"} · 锁屏 $lockLabel"
}

private fun WallpaperAccess.label() = when (this) {
    WallpaperAccess.ALLOWED -> "系统允许此应用设置壁纸。"
    WallpaperAccess.UNSUPPORTED -> "设备不支持应用设置壁纸。"
    WallpaperAccess.POLICY_DENIED -> "当前用户或设备策略禁止设置壁纸。"
    WallpaperAccess.PERMISSION_MISSING -> "应用缺少系统设置壁纸权限。"
    WallpaperAccess.UNKNOWN -> "系统壁纸权限状态未知。"
}

private fun WallpaperResult.label() = when (this) {
    WallpaperResult.PENDING -> "上次操作未完成核对，已停止继续写入。"
    WallpaperResult.INDETERMINATE -> "无法确认写入结果，已停止继续写入。"
    WallpaperResult.LOCK_CHANGED -> "检测到独立锁屏配置 ID 变化，已停止继续写入。"
    WallpaperResult.BLOCKED -> "系统当前不允许执行此操作。"
    WallpaperResult.CONFLICT -> "壁纸配置 ID 已变化，已停止写入以保留当前设置。"
    WallpaperResult.BASELINE_UNAVAILABLE -> "无法核实主屏或锁屏 ID，已停止写入。"
    WallpaperResult.JOURNAL_ERROR -> "操作记录无法读写。请先核对当前壁纸。"
    WallpaperResult.ORIGINAL_REQUIRED -> "请重新选择本次操作登记的恢复原图。"
    WallpaperResult.RESTORE_PENDING -> "请先完成现有操作的恢复。"
    WallpaperResult.NO_RESTORE -> "当前没有可恢复的应用记录。"
    WallpaperResult.RECOVERY_REQUIRED -> "请先核对上次操作结果。"
    WallpaperResult.CONFIRMATION_REQUIRED -> "此操作需要确认。"
    WallpaperResult.MANUALLY_REVIEWED -> "已手动核对并结束记录。"
    WallpaperResult.VERIFIED -> "系统已返回并确认新的主屏壁纸 ID。"
}
