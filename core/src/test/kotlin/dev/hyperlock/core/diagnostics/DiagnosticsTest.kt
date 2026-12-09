package dev.hyperlock.core.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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
            .associate { it.id to it.status }
        assertEquals(CapabilityStatus.SUPPORTED, result["device"])
        assertEquals(CapabilityStatus.UNVERIFIED, result["hyperos"])
        assertEquals(CapabilityStatus.UNVERIFIED, result["native-theme"])
        assertEquals(CapabilityStatus.UNVERIFIED, result["wallpaper"])
    }

    private fun signal(
        installed: Boolean? = true,
        alive: Boolean = false,
        uid: Int? = null,
        granted: Boolean? = null,
    ) = ShizukuSignal(installed, alive, uid, granted)
}
