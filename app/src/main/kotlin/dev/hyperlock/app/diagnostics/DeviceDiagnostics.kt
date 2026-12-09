package dev.hyperlock.app.diagnostics

import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import dev.hyperlock.core.diagnostics.DeviceInfo
import dev.hyperlock.core.diagnostics.DeviceInfoProvider
import dev.hyperlock.core.diagnostics.DiagnosticSnapshot
import dev.hyperlock.core.diagnostics.PackageObservation
import dev.hyperlock.core.diagnostics.PackageState
import dev.hyperlock.core.diagnostics.isConcreteHome

class AndroidDeviceInfoProvider : DeviceInfoProvider {
    override fun read() = DeviceInfo(
        manufacturer = Build.MANUFACTURER,
        model = Build.MODEL,
        codename = Build.DEVICE,
        androidRelease = Build.VERSION.RELEASE,
        apiLevel = Build.VERSION.SDK_INT,
        incremental = Build.VERSION.INCREMENTAL,
        display = Build.DISPLAY,
    )
}

class HyperOSAdapter(
    private val packageManager: PackageManager,
    private val deviceInfoProvider: DeviceInfoProvider,
) {
    fun read() = DiagnosticSnapshot(
        device = deviceInfoProvider.read(),
        themeManager = observePackage(THEME_MANAGER_PACKAGE),
        home = observeHome(),
    )

    fun shizukuInstalled(): Boolean? = when (observePackage(SHIZUKU_MANAGER_PACKAGE).state) {
        PackageState.FOUND -> true
        PackageState.NOT_FOUND -> false
        else -> null
    }

    private fun observeHome(): PackageObservation {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val activity = try {
            if (Build.VERSION.SDK_INT >= 33) {
                val flags = PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong())
                packageManager.resolveActivity(intent, flags)?.activityInfo
            } else {
                @Suppress("DEPRECATION")
                packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo
            }
        } catch (_: SecurityException) {
            return PackageObservation(null, null, null, PackageState.QUERY_FAILED)
        }
        if (activity == null || !isConcreteHome(activity.packageName, activity.name)) {
            return PackageObservation(null, null, null, PackageState.HOME_UNRESOLVED)
        }
        return observePackage(activity.packageName)
    }

    private fun observePackage(name: String): PackageObservation = try {
        val info: PackageInfo = if (Build.VERSION.SDK_INT >= 33) {
            packageManager.getPackageInfo(name, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(name, 0)
        }
        PackageObservation(name, info.versionName, info.longVersionCode, PackageState.FOUND)
    } catch (_: PackageManager.NameNotFoundException) {
        PackageObservation(name, null, null, PackageState.NOT_FOUND)
    } catch (_: SecurityException) {
        PackageObservation(name, null, null, PackageState.QUERY_FAILED)
    }

    private companion object {
        const val THEME_MANAGER_PACKAGE = "com.android.thememanager"
        const val SHIZUKU_MANAGER_PACKAGE = "moe.shizuku.privileged.api"
    }
}
