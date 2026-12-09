package dev.hyperlock.app.diagnostics

import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import dev.hyperlock.core.diagnostics.SHIZUKU_SHELL_UID
import dev.hyperlock.core.diagnostics.ShizukuMonitor
import dev.hyperlock.core.diagnostics.ShizukuSignal
import dev.hyperlock.core.diagnostics.ShizukuStatus
import dev.hyperlock.core.diagnostics.canRequestShizukuPermission
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import rikka.shizuku.Shizuku

data class ShizukuReading(
    val signal: ShizukuSignal,
    val apiVersion: Int?,
    val status: ShizukuStatus,
)

enum class ShizukuRequest { SENT, BLOCKED, MANAGER_CONFIRMATION, ALREADY_PENDING }

class ShizukuBridge(
    private val isManagerInstalled: () -> Boolean?,
    private val history: SharedPreferences,
) : AutoCloseable {
    private var hasGrantHistory = history.getBoolean(HAD_SHELL_GRANT, false)
    private val monitor = ShizukuMonitor(initiallyGranted = hasGrantHistory)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val mutableState = MutableStateFlow(
        ShizukuReading(ShizukuSignal(null, false, null, null), null, ShizukuStatus.CONNECTION_UNKNOWN),
    )
    val state = mutableState.asStateFlow()
    private val mutableRequestDenied = MutableStateFlow(false)
    val requestDenied = mutableRequestDenied.asStateFlow()
    private var requestPending = false
    private var closed = false

    private val binderReceived = Shizuku.OnBinderReceivedListener {
        if (!closed) refresh()
    }
    private val binderDead = Shizuku.OnBinderDeadListener {
        if (!closed) {
            requestPending = false
            publishSignal(binderDied = !Shizuku.pingBinder())
        }
    }
    private val permissionResult = Shizuku.OnRequestPermissionResultListener { code, grantResult ->
        if (!closed && code == REQUEST_CODE) {
            requestPending = false
            mutableRequestDenied.value = grantResult != PackageManager.PERMISSION_GRANTED
            refresh()
        }
    }

    init {
        Shizuku.addBinderReceivedListenerSticky(binderReceived, mainHandler)
        Shizuku.addBinderDeadListener(binderDead, mainHandler)
        Shizuku.addRequestPermissionResultListener(permissionResult, mainHandler)
        refresh()
    }

    fun refresh() {
        if (!closed) publishSignal()
    }

    internal fun observe(): Pair<ShizukuSignal, Int?> {
        val installed = isManagerInstalled()
        if (!Shizuku.pingBinder()) return ShizukuSignal(installed, false, null, null) to null
        val uid = readSdk { Shizuku.getUid().takeIf { it >= 0 } }
        val api = readSdk { Shizuku.getVersion().takeIf { it > 0 } }
        val granted = if (uid == SHIZUKU_SHELL_UID) {
            readSdk {
                if (Shizuku.isPreV11()) null
                else Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
            }
        } else {
            null
        }
        return if (Shizuku.pingBinder()) ShizukuSignal(installed, true, uid, granted) to api
        else ShizukuSignal(installed, false, null, null) to null
    }

    internal fun requestPermission(): ShizukuRequest {
        if (requestPending) return ShizukuRequest.ALREADY_PENDING
        return try {
            if (Shizuku.isPreV11() || Shizuku.shouldShowRequestPermissionRationale()) {
                return ShizukuRequest.MANAGER_CONFIRMATION
            }
            mutableRequestDenied.value = false
            requestPending = true
            Shizuku.requestPermission(REQUEST_CODE)
            ShizukuRequest.SENT
        } catch (_: RuntimeException) {
            requestPending = false
            refresh()
            ShizukuRequest.BLOCKED
        }
    }

    private fun publishSignal(binderDied: Boolean = false) {
        val (signal, api) = observe()
        val status = monitor.update(signal, binderDied)
        if (status == ShizukuStatus.AUTHORIZED_SHELL && !hasGrantHistory) {
            hasGrantHistory = true
            history.edit().putBoolean(HAD_SHELL_GRANT, true).apply()
        }
        mutableState.value = ShizukuReading(signal, api, status)
    }

    private fun <T> readSdk(block: () -> T): T? = try {
        block()
    } catch (_: RuntimeException) {
        null
    }

    override fun close() {
        closed = true
        Shizuku.removeBinderReceivedListener(binderReceived)
        Shizuku.removeBinderDeadListener(binderDead)
        Shizuku.removeRequestPermissionResultListener(permissionResult)
    }

    private companion object {
        const val REQUEST_CODE = 301
        const val HAD_SHELL_GRANT = "had_shell_grant"
    }
}

class PermissionGateway(private val shizuku: ShizukuBridge) {
    fun requestShizukuAuthorization(): ShizukuRequest =
        if (canRequestShizukuPermission(shizuku.observe().first)) shizuku.requestPermission()
        else ShizukuRequest.BLOCKED
}
