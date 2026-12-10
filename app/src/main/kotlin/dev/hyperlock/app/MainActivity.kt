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
import dev.hyperlock.core.diagnostics.CapabilityRegistry
import dev.hyperlock.core.mtz.MtzParseError
import dev.hyperlock.core.mtz.MtzParseException
import dev.hyperlock.core.mtz.MtzParser
import dev.hyperlock.core.mtz.MtzTheme
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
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
        mutableImport.value = ThemeImport.PickerUnavailable
    }

    fun openMtz(uri: Uri) {
        if (importJob?.isCompleted == false) return
        mutableImport.value = ThemeImport.Reading
        importJob = viewModelScope.launch {
            mutableImport.value = try {
                val theme = withTimeout(MTZ_IMPORT_TIMEOUT_MS) { mtzImporter.readCancellable(uri) }
                ThemeImport.Parsed(theme)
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
        }
    }

    private suspend fun LocalMtzImporter.readCancellable(uri: Uri): MtzTheme = coroutineScope {
        val signal = CancellationSignal()
        val cancellation = launch(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                signal.cancel()
            }
        }
        try {
            runInterruptible(Dispatchers.IO) { read(uri, signal) }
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

    override fun onCleared() {
        bridge.close()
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
    data class Parsed(val theme: MtzTheme) : ThemeImport
    data class Rejected(val error: MtzParseError) : ThemeImport
}

private class LocalMtzImporter(
    private val resolver: ContentResolver,
    private val cacheDirectory: File,
) {
    fun read(uri: Uri, cancellation: CancellationSignal): MtzTheme {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) throw IOException("Expected a document URI")
        discardStaleImports()
        val staged = File.createTempFile("hyperlock-theme-", ".zip", cacheDirectory)
        try {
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
            return MtzParser.parse(staged)
        } finally {
            staged.delete()
        }
    }

    private fun discardStaleImports() {
        val cutoff = System.currentTimeMillis() - 60 * 60 * 1000
        cacheDirectory.listFiles { _, name -> name.startsWith("hyperlock-theme-") && name.endsWith(".zip") }
            ?.filter { it.lastModified() < cutoff }
            ?.forEach { it.delete() }
    }
}
