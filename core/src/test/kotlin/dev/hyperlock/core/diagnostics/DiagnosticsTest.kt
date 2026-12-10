package dev.hyperlock.core.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class DiagnosticsTest {
    @Test
    fun versionIsReadOnlyFromExplicitXiaomiBuildCandidates() {
        assertEquals("OS4.0.5.0.XOCCNXM", hyperOsCandidate("Xiaomi", "OS4.0.5.0.XOCCNXM", "BP2A"))
        assertEquals("OS4.0.5.0.XOCCNXM", hyperOsCandidate("Redmi", "BP2A", "OS4.0.5.0.XOCCNXM"))
        assertNull(hyperOsCandidate("Google", "OS4.0.5.0.XOCCNXM", "BP2A"))
        assertNull(hyperOsCandidate("Xiaomi", "OS4.0.5.0.XOCCNXM", "OS4.0.6.0.XOCCNXM"))
        assertNull(hyperOsCandidate("Xiaomi", "123456", "custom OS4.0"))
    }

    @Test
    fun distinguishesInstallationServiceAndBackend() {
        val monitor = ShizukuMonitor()
        assertEquals(ShizukuStatus.NOT_INSTALLED, monitor.update(signal(installed = false)))
        assertEquals(ShizukuStatus.INSTALLATION_UNKNOWN, monitor.update(signal(installed = null)))
        assertEquals(ShizukuStatus.SERVICE_NOT_CONNECTED, monitor.update(signal()))
        assertEquals(ShizukuStatus.UNSUPPORTED_BACKEND, monitor.update(signal(alive = true, uid = 0, granted = true)))
        assertEquals(ShizukuStatus.CONNECTION_UNKNOWN, monitor.update(signal(alive = true, uid = null)))
    }

    @Test
    fun detectsPermissionLossIndependentlyFromBinderDeath() {
        val monitor = ShizukuMonitor()
        assertEquals(ShizukuStatus.NOT_AUTHORIZED, monitor.update(signal(alive = true, uid = 2000, granted = false)))
        assertEquals(ShizukuStatus.AUTHORIZED_SHELL, monitor.update(signal(alive = true, uid = 2000, granted = true)))
        assertEquals(ShizukuStatus.BINDER_DISCONNECTED, monitor.update(signal(), binderDied = true))
        assertEquals(ShizukuStatus.BINDER_DISCONNECTED, monitor.update(signal()))
        assertEquals(ShizukuStatus.PERMISSION_REVOKED, monitor.update(signal(alive = true, uid = 2000, granted = false)))
        assertEquals(ShizukuStatus.PERMISSION_REVOKED, monitor.update(signal(alive = true, uid = 2000, granted = false)))
        assertEquals(ShizukuStatus.AUTHORIZED_SHELL, monitor.update(signal(alive = true, uid = 2000, granted = true)))
    }

    @Test
    fun authorizationRequiresLiveAllowedBackendAndKnownMissingGrant() {
        assertTrue(canRequestShizukuPermission(signal(alive = true, uid = 2000, granted = false)))
        assertFalse(canRequestShizukuPermission(signal(alive = true, uid = 0, granted = false)))
        assertFalse(canRequestShizukuPermission(signal(alive = false, uid = 2000, granted = false)))
        assertFalse(canRequestShizukuPermission(signal(alive = true, uid = 2000, granted = null)))
        assertFalse(canRequestShizukuPermission(signal(alive = true, uid = 2000, granted = true)))
    }

    @Test
    fun persistedHistoryCanExplainAConfirmedMissingGrantAfterProcessRestart() {
        val monitor = ShizukuMonitor(initiallyGranted = true)
        assertEquals(ShizukuStatus.SERVICE_NOT_CONNECTED, monitor.update(signal()))
        assertEquals(ShizukuStatus.PERMISSION_REVOKED, monitor.update(signal(alive = true, uid = 2000, granted = false)))
        assertEquals(ShizukuStatus.NOT_INSTALLED, monitor.update(signal(installed = false)))
    }

    @Test
    fun resolverRejectsChooserAndFallbackHome() {
        assertFalse(isConcreteHome("android", "com.android.internal.app.ResolverActivity"))
        assertFalse(isConcreteHome("com.android.settings", "com.android.settings.FallbackHome"))
        assertTrue(isConcreteHome("com.miui.home", "com.miui.home.launcher.Launcher"))
    }

    @Test
    fun registryOnlyPromotesObservedCapability() {
        val registry = CapabilityRegistry()
        val device = DeviceInfo("Google", "sdk", "emu", "15", 35, null, "Display")
        val unknown = PackageObservation(null, null, null, PackageState.NOT_FOUND)
        val result = registry.evaluate(DiagnosticSnapshot(device, unknown, unknown), ShizukuStatus.NOT_INSTALLED)
            .associate { it.capabilityId to it.verificationStatus }
        assertEquals(CapabilityStatus.SUPPORTED, result["device"])
        assertEquals(CapabilityStatus.UNVERIFIED, result["hyperos"])
        assertEquals(CapabilityStatus.UNVERIFIED, result["native-theme"])
        assertEquals(CapabilityStatus.UNVERIFIED, result["wallpaper"])
    }

    @Test
    fun evidenceUsesExactBuildComponentAndIdentity() {
        val whenObserved = Instant.parse("2026-12-10T00:00:00Z")
        val device = DeviceInfo("Xiaomi", "sample", "fixture", "17", 37, "OS4.1.0.0.FAKE", null, "rom:build-a")
        val theme = PackageObservation("com.android.thememanager", "9.2", 42, PackageState.FOUND)
        val record = CapabilityRegistry { whenObserved }.evaluate(
            DiagnosticSnapshot(device, theme, theme), ShizukuStatus.NOT_INSTALLED,
        ).single { it.capabilityId == "theme-manager" }
        assertEquals(whenObserved, record.verifiedAt)
        assertEquals(CapabilityObservation.OBSERVED, record.observation)
        assertTrue(record.isCurrentFor(ExecutionIdentity.ORDINARY_APP, "rom:build-a", theme.componentVersion))
        assertFalse(record.isCurrentFor(ExecutionIdentity.ADB_SHELL, "rom:build-a", theme.componentVersion))
        assertFalse(record.isCurrentFor(ExecutionIdentity.ORDINARY_APP, "rom:build-b", theme.componentVersion))
        assertFalse(record.isCurrentFor(ExecutionIdentity.ORDINARY_APP, "rom:build-a", theme.copy(versionCode = 43).componentVersion))
    }

    @Test
    fun instantaneousAuthorizationDoesNotVerifyPrivilegedCapability() {
        val unknown = PackageObservation(null, null, null, PackageState.NOT_FOUND)
        val snapshot = DiagnosticSnapshot(DeviceInfo("Xiaomi", "sample", "fixture", "17", 37, null, null), unknown, unknown)
        val item = CapabilityRegistry().evaluate(snapshot, ShizukuStatus.AUTHORIZED_SHELL)
            .single { it.capabilityId == "shizuku" }
        assertEquals(CapabilityObservation.AUTHORIZED, item.observation)
        assertEquals(CapabilityStatus.UNVERIFIED, item.verificationStatus)
        assertNull(item.verifiedAt)
    }

    @Test
    fun duplicateAndStaleCallbacksCannotCompleteANewerBinderRequest() {
        var next = 39
        val tracker = ShizukuRequestTracker { ++next }
        val original = Any()
        val replacement = Any()
        assertEquals(40, tracker.begin(original))
        assertNull(tracker.begin(original))
        tracker.onConnectionChanged(null)
        assertEquals(41, tracker.begin(replacement))
        assertFalse(tracker.complete(replacement, 40))
        assertFalse(tracker.complete(original, 41))
        assertNull(tracker.begin(replacement))
        assertTrue(tracker.complete(replacement, 41))
        assertFalse(tracker.complete(replacement, 41))
        assertEquals(42, tracker.begin(replacement))
    }

    private fun signal(
        installed: Boolean? = true,
        alive: Boolean = false,
        uid: Int? = null,
        granted: Boolean? = null,
    ) = ShizukuSignal(installed, alive, uid, granted)
}
