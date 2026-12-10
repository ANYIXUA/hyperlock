package dev.hyperlock.app.diagnostics

import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import dev.hyperlock.core.diagnostics.PackageObservation
import dev.hyperlock.core.diagnostics.PackageState
import dev.hyperlock.core.diagnostics.SHIZUKU_SHELL_UID
import dev.hyperlock.core.diagnostics.ShizukuMonitor
import dev.hyperlock.core.diagnostics.ShizukuRequestTracker
import dev.hyperlock.core.diagnostics.ShizukuSignal
import dev.hyperlock.core.diagnostics.ShizukuStatus
import dev.hyperlock.core.diagnostics.canRequestShizukuPermission
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import rikka.shizuku.Shizuku
import java.util.concurrent.atomic.AtomicInteger

data class ShizukuReading(
    val signal: ShizukuSignal,
    val apiVersion: Int?,
    val status: ShizukuStatus,
    val componentVersion: String? = null,
)

enum class ShizukuRequest { SENT, BLOCKED, MANAGER_CONFIRMATION, ALREADY_PENDING }

class ShizukuBridge(
    private val managerPackage: () -> PackageObservation,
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
    private val requests = ShizukuRequestTracker(requestCodes::incrementAndGet)
    private var observedBinder: IBinder? = null
    private var closed = false

    private val binderReceived = Shizuku.OnBinderReceivedListener {
        if (!closed) refresh()
    }
    private val binderDead = Shizuku.OnBinderDeadListener {
        if (!closed) {
            publishSignal(binderDied = !Shizuku.pingBinder())
        }
    }
    private val permissionResult = Shizuku.OnRequestPermissionResultListener { code, grantResult ->
        if (!closed && requests.complete(liveBinder(), code)) {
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

    private data class Observation(
        val binder: IBinder?,
        val signal: ShizukuSignal,
        val apiVersion: Int?,
        val componentVersion: String?,
    )

    private fun liveBinder(): IBinder? = Shizuku.getBinder()?.takeIf { it.pingBinder() }

    private fun observe(): Observation {
        val manager = managerPackage()
        val installed = when (manager.state) {
            PackageState.FOUND -> true
            PackageState.NOT_FOUND -> false
            else -> null
        }
        val binder = liveBinder()
            ?: return Observation(null, ShizukuSignal(installed, false, null, null), null, manager.componentVersion)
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
        return if (binder === liveBinder()) Observation(binder, ShizukuSignal(installed, true, uid, granted), api, manager.componentVersion)
        else Observation(null, ShizukuSignal(installed, false, null, null), null, manager.componentVersion)
    }

    internal fun requestPermission(): ShizukuRequest {
        val observation = observe()
        val binder = observation.binder ?: return ShizukuRequest.BLOCKED
        if (!canRequestShizukuPermission(observation.signal)) return ShizukuRequest.BLOCKED
        val requestCode = requests.begin(binder) ?: return ShizukuRequest.ALREADY_PENDING
        return try {
            when {
                binder !== liveBinder() -> ShizukuRequest.BLOCKED
                Shizuku.isPreV11() || Shizuku.shouldShowRequestPermissionRationale() -> ShizukuRequest.MANAGER_CONFIRMATION
                binder !== liveBinder() -> ShizukuRequest.BLOCKED
                else -> {
                    mutableRequestDenied.value = false
                    Shizuku.requestPermission(requestCode)
                    ShizukuRequest.SENT
                }
            }
        } catch (_: RuntimeException) {
            refresh()
            ShizukuRequest.BLOCKED
        }.also { result ->
            if (result != ShizukuRequest.SENT) requests.complete(binder, requestCode)
        }
    }

    private fun publishSignal(binderDied: Boolean = false) {
        val reading = observe()
        if (observedBinder !== reading.binder) {
            observedBinder = reading.binder
            mutableRequestDenied.value = false
            requests.onConnectionChanged(reading.binder)
        }
        val status = monitor.update(reading.signal, binderDied && reading.binder == null)
        if (status == ShizukuStatus.AUTHORIZED_SHELL && !hasGrantHistory) {
            hasGrantHistory = true
            history.edit().putBoolean(HAD_SHELL_GRANT, true).apply()
        }
        mutableState.value = ShizukuReading(reading.signal, reading.apiVersion, status, reading.componentVersion)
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
        val requestCodes = AtomicInteger(300)
        const val HAD_SHELL_GRANT = "had_shell_grant"
    }
}

class PermissionGateway(private val shizuku: ShizukuBridge) {
    fun requestShizukuAuthorization(): ShizukuRequest = shizuku.requestPermission()
}
