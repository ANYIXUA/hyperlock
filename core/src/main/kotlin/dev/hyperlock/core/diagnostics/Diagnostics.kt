package dev.hyperlock.core.diagnostics

import java.time.Instant

interface DeviceInfoProvider {
    fun read(): DeviceInfo
}

data class DeviceInfo(
    val manufacturer: String,
    val model: String,
    val codename: String,
    val androidRelease: String,
    val apiLevel: Int,
    val incremental: String?,
    val display: String?,
    val fingerprint: String? = null,
)

private val hyperOsVersion = Regex("""OS\d+(?:\.\d+){1,3}(?:\.[A-Z0-9]{2,16})?""")

fun hyperOsCandidate(manufacturer: String, incremental: String?, display: String?): String? {
    if (manufacturer.lowercase() !in setOf("xiaomi", "redmi", "poco")) return null
    return listOfNotNull(incremental, display)
        .map(String::trim)
        .filter(hyperOsVersion::matches)
        .distinct()
        .singleOrNull()
}

enum class PackageState { FOUND, NOT_FOUND, QUERY_FAILED, HOME_UNRESOLVED }

data class PackageObservation(
    val packageName: String?,
    val versionName: String?,
    val versionCode: Long?,
    val state: PackageState,
) {
    val componentVersion: String?
        get() = if (state == PackageState.FOUND && packageName != null && versionCode != null) {
            listOfNotNull(packageName, versionName, versionCode.toString()).joinToString(" ")
        } else {
            null
        }
}

fun isConcreteHome(packageName: String, className: String): Boolean =
    packageName != "android" && className.substringAfterLast('.') !in
        setOf("ResolverActivity", "ChooserActivity", "FallbackHome", "HomeResolverActivity")

data class DiagnosticSnapshot(
    val device: DeviceInfo,
    val themeManager: PackageObservation,
    val home: PackageObservation,
) {
    val hyperOsCandidate: String?
        get() = hyperOsCandidate(device.manufacturer, device.incremental, device.display)
}

enum class ShizukuStatus {
    NOT_INSTALLED,
    INSTALLATION_UNKNOWN,
    SERVICE_NOT_CONNECTED,
    NOT_AUTHORIZED,
    AUTHORIZED_SHELL,
    PERMISSION_REVOKED,
    BINDER_DISCONNECTED,
    UNSUPPORTED_BACKEND,
    CONNECTION_UNKNOWN,
}

data class ShizukuSignal(
    val installed: Boolean?,
    val binderAlive: Boolean,
    val backendUid: Int?,
    val granted: Boolean?,
)

const val SHIZUKU_SHELL_UID = 2000

fun canRequestShizukuPermission(signal: ShizukuSignal): Boolean =
    signal.installed == true && signal.binderAlive &&
        signal.backendUid == SHIZUKU_SHELL_UID && signal.granted == false

class ShizukuMonitor(initiallyGranted: Boolean = false) {
    private var previouslyGranted = initiallyGranted
    private var previouslyConnected = false

    fun update(signal: ShizukuSignal, binderDied: Boolean = false): ShizukuStatus {
        if (signal.binderAlive && !binderDied) {
            previouslyConnected = true
            return when {
                signal.backendUid == null -> ShizukuStatus.CONNECTION_UNKNOWN
                signal.backendUid != SHIZUKU_SHELL_UID -> ShizukuStatus.UNSUPPORTED_BACKEND
                signal.granted == null -> ShizukuStatus.CONNECTION_UNKNOWN
                signal.granted -> {
                    previouslyGranted = true
                    ShizukuStatus.AUTHORIZED_SHELL
                }
                previouslyGranted -> ShizukuStatus.PERMISSION_REVOKED
                else -> ShizukuStatus.NOT_AUTHORIZED
            }
        }
        if (signal.installed == false) {
            previouslyConnected = false
            return ShizukuStatus.NOT_INSTALLED
        }
        if (binderDied || previouslyConnected) return ShizukuStatus.BINDER_DISCONNECTED
        return when (signal.installed) {
            null -> ShizukuStatus.INSTALLATION_UNKNOWN
            false -> ShizukuStatus.NOT_INSTALLED
            true -> ShizukuStatus.SERVICE_NOT_CONNECTED
        }
    }
}

enum class CapabilityStatus {
    SUPPORTED, PARTIALLY_SUPPORTED, PERMISSION_REQUIRED, UNSUPPORTED, UNVERIFIED,
}

enum class ExecutionIdentity { ORDINARY_APP, ADB_SHELL, SHIZUKU_SHELL, OEM_SYSTEM_UI }

enum class CapabilityObservation { OBSERVED, CANDIDATE, AUTHORIZED, AUTHORIZATION_REQUIRED, NOT_OBSERVED }

data class Capability(
    val capabilityId: String,
    val label: String,
    val executionIdentity: ExecutionIdentity,
    val romBuild: String?,
    val componentVersion: String?,
    val observation: CapabilityObservation,
    val verificationStatus: CapabilityStatus,
    val verifiedAt: Instant?,
    val evidence: String?,
    val limitations: String,
) {
    fun isCurrentFor(identity: ExecutionIdentity, build: String?, component: String?): Boolean =
        verifiedAt != null && romBuild != null && romBuild == build &&
            executionIdentity == identity && componentVersion == component
}

class CapabilityRegistry(private val now: () -> Instant = Instant::now) {
    fun evaluate(
        snapshot: DiagnosticSnapshot,
        shizuku: ShizukuStatus,
        shizukuComponentVersion: String? = null,
    ): List<Capability> {
        val build = snapshot.device.fingerprint
        val sampledAt = now()
        fun record(
            id: String,
            label: String,
            evidence: String?,
            limitations: String,
            component: String? = null,
            identity: ExecutionIdentity = ExecutionIdentity.ORDINARY_APP,
            observation: CapabilityObservation =
                if (evidence == null) CapabilityObservation.NOT_OBSERVED else CapabilityObservation.OBSERVED,
            status: CapabilityStatus = if (observation == CapabilityObservation.OBSERVED) {
                CapabilityStatus.SUPPORTED
            } else {
                CapabilityStatus.UNVERIFIED
            },
        ) = Capability(
            id, label, identity, build, component, observation, status,
            if (status == CapabilityStatus.SUPPORTED || status == CapabilityStatus.PARTIALLY_SUPPORTED) sampledAt else null,
            evidence, limitations,
        )
        val theme = snapshot.themeManager.componentVersion
        val home = snapshot.home.componentVersion
        val candidate = snapshot.hyperOsCandidate
        return listOf(
            record("device", "设备与 Android 版本", snapshot.device.apiLevel.takeIf { it > 0 }?.let { "Android Build API $it" },
                "仅记录当前进程读到的构建字段。"),
            record(
                "hyperos", "HyperOS 版本识别", candidate, "厂商版本候选须与系统关于手机页面对照。",
                observation = if (candidate != null) CapabilityObservation.CANDIDATE else CapabilityObservation.NOT_OBSERVED,
                status = if (candidate != null) CapabilityStatus.PARTIALLY_SUPPORTED else CapabilityStatus.UNVERIFIED,
            ),
            record("theme-manager", "主题管理器版本", theme, "包可见性受当前用户和 Android 策略限制。", component = theme),
            record("home", "默认桌面版本", home, "只观察当前用户解析出的 HOME。", component = home),
            record(
                "shizuku", "Shizuku Shell 授权", shizuku.name, "即时授权不验证系统写入能力。",
                component = shizukuComponentVersion, identity = ExecutionIdentity.SHIZUKU_SHELL,
                observation = when (shizuku) {
                    ShizukuStatus.AUTHORIZED_SHELL -> CapabilityObservation.AUTHORIZED
                    ShizukuStatus.NOT_AUTHORIZED, ShizukuStatus.PERMISSION_REVOKED -> CapabilityObservation.AUTHORIZATION_REQUIRED
                    else -> CapabilityObservation.NOT_OBSERVED
                },
            ),
            record("native-theme", "原生 MTZ 应用", null, "待验证官方入口、实际生效和恢复。", theme, ExecutionIdentity.OEM_SYSTEM_UI),
            record("native-icons", "原生图标组件", null, "待验证图标单项应用和恢复。", theme, ExecutionIdentity.OEM_SYSTEM_UI),
            record("wallpaper", "静态壁纸设置", null, "目标设备实际效果和恢复需单独确认。"),
        )
    }
}

class ShizukuRequestTracker(private val nextCode: () -> Int) {
    private data class Pending(val connection: Any, val code: Int)
    private var pending: Pending? = null

    fun onConnectionChanged(connection: Any?) {
        if (pending?.connection !== connection) pending = null
    }

    fun begin(connection: Any): Int? {
        onConnectionChanged(connection)
        if (pending != null) return null
        return nextCode().also { pending = Pending(connection, it) }
    }

    fun complete(connection: Any?, code: Int): Boolean {
        val expected = pending ?: return false
        if (expected.connection !== connection || expected.code != code) return false
        pending = null
        return true
    }
}
