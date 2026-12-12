package dev.hyperlock.app

import android.app.Application
import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.OperationCanceledException
import android.os.ParcelFileDescriptor
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.hyperlock.app.diagnostics.AndroidDeviceInfoProvider
import dev.hyperlock.app.diagnostics.HyperOSAdapter
import dev.hyperlock.app.diagnostics.PermissionGateway
import dev.hyperlock.app.diagnostics.ShizukuBridge
import dev.hyperlock.app.diagnostics.ShizukuRequest
import dev.hyperlock.app.ui.HyperLock
import dev.hyperlock.app.ui.encodeThemePng
import dev.hyperlock.app.ui.readStudioPng
import dev.hyperlock.core.diagnostics.CapabilityRegistry
import dev.hyperlock.core.mtz.MtzEditor
import dev.hyperlock.core.mtz.MtzParseError
import dev.hyperlock.core.mtz.MtzParseException
import dev.hyperlock.core.mtz.MtzParser
import dev.hyperlock.core.mtz.MtzTheme
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeout
import rikka.shizuku.ShizukuProvider

class HyperLockApplication : Application() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        ShizukuProvider.disableAutomaticSuiInitialization()
    }
}

class MainActivity : ComponentActivity() {
    private val model: HyperLockViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { HyperLock(model) }
    }

    override fun onResume() {
        super.onResume()
        model.refresh()
    }
}

class HyperLockViewModel(application: Application) : AndroidViewModel(application) {
    private val adapter = HyperOSAdapter(application.packageManager, AndroidDeviceInfoProvider())
    private val bridge = ShizukuBridge(adapter::shizukuPackage, application.getSharedPreferences("shizuku", Context.MODE_PRIVATE))
    private val permissions = PermissionGateway(bridge)
    private val registry = CapabilityRegistry()
    private val mtzImporter = LocalMtzImporter(application.contentResolver, application.cacheDir)

    private val mutableSnapshot = MutableStateFlow(adapter.read())
    val diagnostics = mutableSnapshot.asStateFlow()
    val shizuku = bridge.state
    val shizukuRequestDenied = bridge.requestDenied

    private val mutablePermissionMessage = MutableStateFlow<String?>(null)
    val permissionMessage = mutablePermissionMessage.asStateFlow()

    private val mutableImport = MutableStateFlow<ThemeImport>(ThemeImport.Empty)
    val themeImport = mutableImport.asStateFlow()
    private var importJob: Job? = null
    private val mutableEdit = MutableStateFlow(ThemeEdit())
    val themeEdit = mutableEdit.asStateFlow()

    fun capabilities() = registry.evaluate(diagnostics.value, shizuku.value.status, shizuku.value.componentVersion)

    fun refresh() {
        mutableSnapshot.value = adapter.read()
        bridge.refresh()
        mutablePermissionMessage.value = null
    }

    fun requestShizukuAuthorization() {
        mutablePermissionMessage.value = when (permissions.requestShizukuAuthorization()) {
            ShizukuRequest.SENT, ShizukuRequest.ALREADY_PENDING -> null
            ShizukuRequest.MANAGER_CONFIRMATION -> "请在 Shizuku 管理器中检查本应用的授权设置。"
            ShizukuRequest.BLOCKED -> "当前无法请求授权，请检查 Shizuku 后刷新。"
        }
    }

    fun onPickerUnavailable() {
        if (mutableImport.value is ThemeImport.Parsed) {
            mutableEdit.value = mutableEdit.value.copy(message = "系统文件选择器不可用。")
        } else {
            mutableImport.value = ThemeImport.PickerUnavailable
        }
    }

    fun openMtz(uri: Uri) {
        if (importJob?.isCompleted == false || mutableEdit.value.working) return
        clearMtz()
        val staged = mtzImporter.newStage()
        mutableImport.value = ThemeImport.Reading
        importJob = viewModelScope.launch {
            try {
                mutableImport.value = try {
                    withTimeout(MTZ_IMPORT_TIMEOUT_MS) { mtzImporter.readCancellable(uri, staged) }
                } catch (_: TimeoutCancellationException) {
                    ThemeImport.TimedOut
                } catch (error: CancellationException) {
                    mutableImport.value = ThemeImport.Empty
                    throw error
                } catch (error: MtzParseException) {
                    ThemeImport.Rejected(error.reason)
                } catch (_: IOException) {
                    ThemeImport.Rejected(MtzParseError.IO_ERROR)
                } catch (_: OperationCanceledException) {
                    ThemeImport.Rejected(MtzParseError.IO_ERROR)
                } catch (_: SecurityException) {
                    ThemeImport.Rejected(MtzParseError.IO_ERROR)
                }
            } finally {
                if ((mutableImport.value as? ThemeImport.Parsed)?.file != staged) staged.delete()
            }
        }
    }

    private suspend fun LocalMtzImporter.readCancellable(uri: Uri, staged: File): ThemeImport.Parsed = coroutineScope {
        val signal = CancellationSignal()
        val cancellation = launch(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                signal.cancel()
            }
        }
        try {
            runInterruptible(Dispatchers.IO) { read(uri, signal, staged) }
        } finally {
            cancellation.cancel()
        }
    }

    fun cancelMtzImport() {
        if (mutableImport.value == ThemeImport.Reading) {
            mutableImport.value = ThemeImport.Cancelling
            importJob?.cancel()
        }
    }

    fun replaceThemePng(path: String, uri: Uri) {
        val source = mutableImport.value as? ThemeImport.Parsed ?: return
        val previous = mutableEdit.value
        if (previous.working) return
        val staged = mtzImporter.newStage()
        mutableEdit.value = previous.copy(working = true, message = null)
        viewModelScope.launch {
            try {
                val next = try {
                    withTimeout(MTZ_IMPORT_TIMEOUT_MS) {
                        runInterruptible(Dispatchers.IO) {
                            val bitmap = readStudioPng(getApplication(), uri)
                            val png = try {
                                bitmap.encodeThemePng()
                            } finally {
                                bitmap.recycle()
                            }
                            MtzEditor.replacePng(source.file, staged, path, png)
                        }
                    }
                    ThemeEdit(path, message = "替换已完成，导出副本已通过 MTZ 解析校验。", file = staged)
                } catch (_: TimeoutCancellationException) {
                    previous.copy(message = "准备副本超时，请尝试更小的资源。")
                } catch (_: MtzParseException) {
                    previous.copy(message = "导出副本未通过 MTZ 安全校验。")
                } catch (_: IllegalArgumentException) {
                    previous.copy(message = "只能用尺寸合规的静态 PNG 替换已列出的资源。")
                } catch (_: IOException) {
                    previous.copy(message = "无法读取 PNG 或生成副本。")
                } catch (_: SecurityException) {
                    previous.copy(message = "无法读取所选文件。")
                }
                mutableEdit.value = next
                if (next.file == staged) previous.file?.delete()
            } finally {
                if (mutableEdit.value.file != staged) staged.delete()
            }
        }
    }

    fun saveEditedTheme(uri: Uri) {
        val source = mutableImport.value as? ThemeImport.Parsed ?: return
        val draft = mutableEdit.value
        val file = draft.file ?: return
        if (draft.working) return
        if (uri.scheme != ContentResolver.SCHEME_CONTENT || uri == source.uri) {
            mutableEdit.value = draft.copy(message = "请为副本选择新的文件位置。")
            return
        }
        mutableEdit.value = draft.copy(working = true)
        viewModelScope.launch {
            val message = try {
                withTimeout(MTZ_IMPORT_TIMEOUT_MS) {
                    runInterruptible(Dispatchers.IO) {
                        val resolver = getApplication<Application>().contentResolver
                        file.inputStream().use { input ->
                            resolver.openOutputStream(uri, "w")?.use { output -> input.copyTo(output) }
                                ?: throw IOException("Output document unavailable")
                        }
                    }
                }
                "编辑副本已保存。可用「选择本地 MTZ」重新导入核对。"
            } catch (_: TimeoutCancellationException) {
                "保存超时。请选择新文件重试。"
            } catch (_: IOException) {
                "保存未完成。请选择新文件重试。"
            } catch (_: SecurityException) {
                "没有所选文件位置的写入权限。"
            }
            mutableEdit.value = draft.copy(message = message)
        }
    }

    private fun clearMtz() {
        (mutableImport.value as? ThemeImport.Parsed)?.file?.delete()
        mutableEdit.value.file?.delete()
        mutableEdit.value = ThemeEdit()
    }

    override fun onCleared() {
        bridge.close()
        clearMtz()
    }

    private companion object {
        const val MTZ_IMPORT_TIMEOUT_MS = 30_000L
    }
}

sealed interface ThemeImport {
    data object Empty : ThemeImport
    data object Reading : ThemeImport
    data object Cancelling : ThemeImport
    data object PickerUnavailable : ThemeImport
    data object TimedOut : ThemeImport
    data class Parsed(val theme: MtzTheme, val file: File, val uri: Uri) : ThemeImport
    data class Rejected(val error: MtzParseError) : ThemeImport
}

data class ThemeEdit(
    val path: String? = null,
    val working: Boolean = false,
    val message: String? = null,
    val file: File? = null,
)

private class LocalMtzImporter(
    private val resolver: ContentResolver,
    private val cacheDirectory: File,
) {
    fun newStage() = File(cacheDirectory, "hyperlock-theme-${UUID.randomUUID()}.zip")

    fun read(uri: Uri, cancellation: CancellationSignal, staged: File): ThemeImport.Parsed {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) throw IOException("Expected a document URI")
        discardStaleImports()
        if (!staged.createNewFile()) throw IOException("Temporary document already exists")
        val descriptor = resolver.openFileDescriptor(uri, "r", cancellation) ?: throw IOException("Document unavailable")
        ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { input ->
            staged.outputStream().use { output ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                val chunk = ByteBuffer.wrap(buffer)
                var size = 0L
                while (true) {
                    if (Thread.currentThread().isInterrupted) throw InterruptedException()
                    chunk.clear()
                    val read = input.channel.read(chunk)
                    if (read < 0) break
                    size += read
                    if (size > MtzParser.MAX_ARCHIVE_BYTES) {
                        throw MtzParseException(MtzParseError.LIMIT_EXCEEDED)
                    }
                    output.write(buffer, 0, read)
                }
            }
        }
        return ThemeImport.Parsed(MtzParser.parse(staged), staged, uri)
    }

    private fun discardStaleImports() {
        val cutoff = System.currentTimeMillis() - 60 * 60 * 1000
        cacheDirectory.listFiles { _, name -> name.startsWith("hyperlock-theme-") && name.endsWith(".zip") }
            ?.filter { it.lastModified() < cutoff }
            ?.forEach { it.delete() }
    }
}
