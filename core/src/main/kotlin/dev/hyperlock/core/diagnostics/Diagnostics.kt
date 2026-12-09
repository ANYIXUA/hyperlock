package dev.hyperlock.core.diagnostics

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
)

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

data class Capability(val id: String, val label: String, val status: CapabilityStatus)

class CapabilityRegistry {
    fun evaluate(snapshot: DiagnosticSnapshot, shizuku: ShizukuStatus): List<Capability> =
        listOf(
            Capability("device", "设备与 Android 版本", observed(snapshot.device.apiLevel > 0)),
            Capability(
                "hyperos", "HyperOS 版本识别",
                if (snapshot.hyperOsCandidate != null) CapabilityStatus.PARTIALLY_SUPPORTED
                else CapabilityStatus.UNVERIFIED,
            ),
            Capability("theme-manager", "主题管理器版本", observed(snapshot.themeManager.versionCode != null)),
            Capability("home", "默认桌面版本", observed(snapshot.home.versionCode != null)),
            Capability("shizuku", "Shizuku Shell 授权", observed(shizuku == ShizukuStatus.AUTHORIZED_SHELL)),
            Capability("native-theme", "原生 MTZ 应用", CapabilityStatus.UNVERIFIED),
            Capability("native-icons", "原生图标组件", CapabilityStatus.UNVERIFIED),
            Capability("wallpaper", "静态壁纸设置", CapabilityStatus.UNVERIFIED),
        )

    private fun observed(success: Boolean) =
        if (success) CapabilityStatus.SUPPORTED else CapabilityStatus.UNVERIFIED
}
