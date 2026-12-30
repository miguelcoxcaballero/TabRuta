package com.andrerinas.openheadunit.tabruta

import android.app.KeyguardManager
import android.app.Service
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.Looper
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.aap.AapService
import com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.NativeStrategy
import com.andrerinas.openheadunit.utils.ScreenPower
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowPowerManager
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(application = App::class, shadows = [SignedApplicationShadow::class], sdk = [29, 35, 36])
@LooperMode(LooperMode.Mode.PAUSED)
class ChargeServiceTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val phase get() = ChargeToConnect.phase.value
    private fun advance(ms: Long = 1L) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    private fun launches() = shadowOf(app).allStartedServices
        .count { it.component?.className == AapService::class.java.name }
    private fun battery(cable: Int, status: Int = BatteryManager.BATTERY_STATUS_NOT_CHARGING) =
        Intent(Intent.ACTION_BATTERY_CHANGED)
            .putExtra(BatteryManager.EXTRA_PLUGGED, cable)
            .putExtra(BatteryManager.EXTRA_STATUS, status)
            .putExtra(BatteryManager.EXTRA_LEVEL, 100)
    @Suppress("DEPRECATION")
    private fun cable(on: Boolean, elapsedMs: Long = 1L) {
        app.sendStickyBroadcast(battery(if (on) BatteryManager.BATTERY_PLUGGED_USB else 0))
        app.sendBroadcast(Intent(if (on) Intent.ACTION_POWER_CONNECTED else Intent.ACTION_POWER_DISCONNECTED))
        advance(elapsedMs)
    }

    private fun monitor(plugged: Boolean = true, test: (ChargeService) -> Unit) {
        cable(plugged)
        ChargeToConnect.setEnabled(app, true)
        val controller = Robolectric.buildService(ChargeService::class.java).create()
        try {
            val service = controller.get()
            assertEquals(Service.START_STICKY, service.onStartCommand(null, 0, 1))
            advance()
            assertNotNull(shadowOf(service).lastForegroundNotification)
            assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE, service.foregroundServiceType)
            test(service)
        } finally {
            controller.destroy()
        }
    }

    @Test fun nativeStartsOnceOnPowerAndInvalidatesOldCommandsOnParking() = monitor(false) {
        val s = App.provide(app).settings
        app.androidAutoFixture()
        TabletProfile.accept(app, s)
        advance(ChargePhase.GRACE_MS + 100)
        TabletExecution.select(app, true)
        assertEquals(ChargePhase.PARKED, phase)
        assertEquals(0, launches())
        cable(true)
        cable(true)
        assertEquals(1, launches())
        val old = shadowOf(app).allStartedServices.single { it.component?.className == AapService::class.java.name }
        assertEquals(AapService.ACTION_START_SELF_MODE, old.action)
        assertEquals(TabletExecution.Stage.QUEUED, TabletExecution.stage.value)
        assertEquals(ChargeLaunch.Screen.LOADING, ChargeLaunch.screen.value)
        assertFalse(s.showsWifi())
        assertFalse(s.showsUsb())
        cable(false, 2999)
        assertTrue(TabletExecution.connecting)
        advance(1)
        assertEquals(ChargePhase.PARKED, phase)
        assertFalse(TabletExecution.admit(app, old))
        cable(true)
        assertEquals(2, launches())
        assertFalse(TabletExecution.admit(app, old))
        assertTrue(TabletExecution.admit(app, requireNotNull(TabletExecution.command(app))))
        assertFalse(TabletExecution.admit(app, old))
    }

    @Test fun managedServerFollowsIgnitionAndDoesNotCycleOnBriefPowerLoss() = monitor(false) {
        val menu = MenuFixture()
        app.androidAutoFixture()
        TabletProfile.accept(app, App.provide(app).settings)
        advance(ChargePhase.GRACE_MS + 100)
        TabletExecution.select(app, true)
        ServerControl.bind(menu)
        ServerControl.enable(app)
        try {
            cable(true)
            cable(true)
            assertEquals(listOf(ServerAction.START), menu.actions)
            advance(260)
            val original = requireNotNull(TabletExecution.command(app))
            cable(false, 2_700L)
            cable(true)
            advance(800L)
            assertEquals(listOf(ServerAction.START), menu.actions)
            assertTrue(TabletExecution.admit(app, original))
            cable(false, 2_999L)
            assertEquals(ChargePhase.GRACE, phase)
            assertEquals(listOf(ServerAction.START), menu.actions)
            advance(1)
            assertEquals(ChargePhase.PARKED, phase)
            assertTrue(ServerControl.stopping)
            advance(400)
            assertEquals(listOf(ServerAction.START, ServerAction.STOP), menu.actions)
            assertFalse(ServerControl.owned(app))
            advance(3600_000)
            assertEquals(2, menu.actions.size)
            cable(true)
            assertEquals(listOf(ServerAction.START, ServerAction.STOP, ServerAction.START), menu.actions)
            assertFalse(TabletExecution.admit(app, original))
        } finally {
            TabletExecution.reset()
            advance(400)
            ServerControl.disable(app)
            ServerControl.unbind(menu)
        }
    }

    @Test fun nativePowerWithNoGoogleAppLeavesThePhoneAndSettingsAlone() = monitor(false) {
        TabletProfile.accept(app, App.provide(app).settings)
        advance(ChargePhase.GRACE_MS + 100)
        TabletExecution.select(app, true)
        cable(true)
        assertEquals(0, launches())
        assertEquals(ChargeLaunch.Screen.ATTENTION, ChargeLaunch.screen.value)
        assertEquals(TabletExecution.Stage.SETUP, TabletExecution.stage.value)
        assertNull(shadowOf(app).nextStartedActivity)
        assertEquals(LinkStep.IDLE, WirelessSession.state.value.step)
    }

    @Test fun physicalCableIncludesFullBatteryAndProtectionLimit() {
        assertNull(ChargeToConnect.plugged(Intent(Intent.ACTION_BATTERY_CHANGED)))
        assertNull(ChargeToConnect.plugged(battery(-1)))
        assertEquals(false, ChargeToConnect.plugged(battery(0, BatteryManager.BATTERY_STATUS_FULL)))
        for (cable in listOf(1, 2, 4, 8, 3)) {
            assertEquals(true, ChargeToConnect.plugged(battery(cable)))
            assertEquals(true, ChargeToConnect.plugged(battery(cable, BatteryManager.BATTERY_STATUS_FULL)))
        }
    }

    @Test fun defaultOffDoesNotLaunchOrKeepScreenOff() {
        cable(false)
        assertFalse(ChargeToConnect.enabled(app))
        assertFalse(ChargeToConnect.blocked(app))
        val control = Robolectric.buildService(ChargeService::class.java).create()
        try {
            assertEquals(Service.START_NOT_STICKY, control.get().onStartCommand(null, 0, 1))
            assertTrue(shadowOf(control.get()).isStoppedBySelf)
            assertNull(shadowOf(control.get()).lastForegroundNotification)
            assertNull(ChargeService.active)
        } finally { control.destroy() }
    }

    @Test fun duplicatesAndStarterDropDoNotRestartTheReceiver() = monitor {
        assertEquals(ChargePhase.POWERED, phase)
        assertEquals(1, launches())
        cable(false)
        val lock = ShadowPowerManager.getLatestWakeLock()
        assertTrue(lock.isHeld)
        advance(2_995)
        cable(false)
        assertSame(lock, ShadowPowerManager.getLatestWakeLock())
        cable(true)
        assertFalse(lock.isHeld)
        advance(6_000)
        assertEquals(ChargePhase.POWERED, phase)
        assertEquals(1, launches())
    }

    @Test fun powerLossParksAtThreeSecondsEvenWithRepeatedBroadcasts() = monitor { service ->
        cable(false, 1_500)
        val lock = ShadowPowerManager.getLatestWakeLock()
        val notices = requireNotNull(service.getSystemService(android.app.NotificationManager::class.java))
        assertTrue(notices.activeNotifications.any {
            it.notification.extras.getCharSequence(android.app.Notification.EXTRA_TEXT).toString().contains("3 segundos")
        })
        cable(false, 1_499)
        assertEquals(ChargePhase.GRACE, phase)
        assertTrue(lock.isHeld)
        advance(1)
        assertEquals(ChargePhase.PARKED, phase)
        assertFalse(lock.isHeld)
        assertEquals(1, launches())
    }

    @Test fun parkedStateCancelsObserversReleasesCpuAndKeepsProvenPhone() = monitor {
        val s = App.provide(app).settings
        val mac = "AA:22:23:24:25:26"
        TabletProfile.accept(app, s)
        TabletProfile.select(s, Link.WIRELESS)
        s.nativeOnlyListedPhones = true
        s.nativePhonesList = listOf(mac)
        app.getSharedPreferences("tabruta", Context.MODE_PRIVATE).edit()
            .putString("phone-choice", mac).putString("successful-phone", mac)
            .putInt("successful-route", NativeStrategy.HOTSPOT.id).apply()
        assertTrue(WirelessSession.hasReturnTarget(app))
        assertEquals(NativeStrategy.WIFI_DIRECT, s.nativeApStrategy)
        ChargeToConnect.receiverCreated()
        cable(false)
        val lock = ShadowPowerManager.getLatestWakeLock()
        advance(1_800)
        cable(false)
        advance(1_300)
        assertEquals(ChargePhase.PARKED, phase)
        assertFalse(lock.isHeld)
        assertTrue(ChargeToConnect.blocked(app))
        assertTrue(ChargeToConnect.parkedBefore(app))
        assertEquals(LinkStep.IDLE, WirelessSession.state.value.step)
        assertTrue(WirelessSession.hasReturnTarget(app))
        val count = launches()
        WirelessSession.start(app, PhoneItem(mac, "Galaxy", true))
        ChargeToConnect.startReceiver(app)
        cable(false)
        advance(60_000)
        assertEquals(count, launches())
        assertEquals(LinkStep.IDLE, WirelessSession.state.value.step)
        assertSame(lock, ShadowPowerManager.getLatestWakeLock())
        cable(true)
        cable(true)
        assertEquals(count + 1, launches())
        assertEquals(NativeStrategy.HOTSPOT, s.nativeApStrategy)
        assertEquals(ChargePhase.POWERED, phase)
        assertFalse(ChargeToConnect.blocked(app))
        assertFalse(ChargeToConnect.parkedBefore(app))
        val wake = ShadowPowerManager.getLatestWakeLock()
        assertNotSame(lock, wake)
        advance(3_000)
        assertFalse(wake.isHeld)
        TabletProfile.select(s, Link.USB)
        assertFalse(WirelessSession.hasReturnTarget(app))
    }

    @Test fun onlyRealIgnitionsCoverHomeAndEachGetsOneTap() = monitor {
        assertFalse(ChargeLaunch.covering)
        cable(false)
        advance(1_000)
        cable(true)
        assertFalse(ChargeLaunch.covering)
        assertEquals(1, launches())
        cable(false)
        advance(ChargePhase.GRACE_MS + 100)
        cable(true)
        val first = requireNotNull(ChargeLaunch.session)
        assertEquals(ChargeLaunch.Screen.LOADING, ChargeLaunch.screen.value)
        assertEquals(2, launches())
        assertTrue(ChargeLaunch.reveal())
        assertFalse(ChargeLaunch.reveal())
        cable(true)
        assertTrue(ChargeLaunch.details)
        assertEquals(2, launches())
        cable(false)
        advance(ChargePhase.GRACE_MS + 100)
        assertNull(ChargeLaunch.session)
        cable(true)
        val next = requireNotNull(ChargeLaunch.session)
        assertNotEquals(first, next)
        assertFalse(ChargeLaunch.firstFrame(first))
        assertTrue(ChargeLaunch.covering)
        assertTrue(ChargeLaunch.firstFrame(next))
        assertFalse(ChargeLaunch.covering)
        assertFalse(ChargeLaunch.firstFrame(next))
        cable(true)
        assertFalse(ChargeLaunch.covering)
        assertEquals(3, launches())
    }

    @Test fun aLongWaitOnlyChangesTheHintAndLeavesTheReceiverAlone() = monitor(false) {
        advance(ChargePhase.GRACE_MS + 100)
        cable(true)
        val id = requireNotNull(ChargeLaunch.session)
        advance(75_100)
        assertEquals(ChargeLaunch.Screen.ATTENTION, ChargeLaunch.screen.value)
        assertEquals(1, launches())
        assertEquals(ChargePhase.POWERED, phase)
        assertTrue(ChargeLaunch.firstFrame(id))
        assertEquals(ChargeLaunch.Screen.NORMAL, ChargeLaunch.screen.value)
    }

    @Test fun aPinDoesNotLaunchTheReceiverBeforeUnlock() = monitor(false) {
        advance(ChargePhase.GRACE_MS + 100)
        val keyguard = shadowOf(app.getSystemService(KeyguardManager::class.java))
        keyguard.setIsDeviceSecure(true)
        keyguard.setIsDeviceLocked(true)
        cable(true)
        assertEquals(ChargePhase.UNLOCK, phase)
        val launch = requireNotNull(ChargeLaunch.session)
        assertTrue(ChargeLaunch.covering)
        assertTrue(ChargeToConnect.blocked(app))
        assertEquals(0, launches())
        keyguard.setIsDeviceLocked(false)
        app.sendBroadcast(Intent(Intent.ACTION_USER_PRESENT))
        advance()
        assertEquals(launch, ChargeLaunch.session)
        assertTrue(ChargeLaunch.covering)
        assertEquals(ChargePhase.POWERED, phase)
        assertEquals(1, launches())
    }

    @Test fun disablingDuringGraceDisarmsPendingShutdownAndStopsListening() = monitor {
        cable(false)
        val lock = ShadowPowerManager.getLatestWakeLock()
        ChargeToConnect.setEnabled(app, false)
        assertFalse(lock.isHeld)
        cable(false)
        advance(8_000)
        assertFalse(ChargeToConnect.enabled(app))
        assertEquals(ChargePhase.OFF, phase)
        assertFalse(ChargeToConnect.blocked(app))
        assertNull(ChargeService.active)
        assertEquals(1, launches())
    }

    @Test fun lateUsbRequestCannotReviveProjectionWhileParkedAndPowerWaitsForItsTeardown() = monitor(false) {
        advance(ChargePhase.GRACE_MS + 100)
        val control = Robolectric.buildService(AapService::class.java).create()
        try {
            val engine = control.get()
            assertFalse(engine.wifiLauncherManager.isActive)
            val usb = Intent(app, AapService::class.java).setAction(AapService.ACTION_CHECK_USB)
            assertEquals(Service.START_NOT_STICKY, engine.onStartCommand(usb, 0, 3))
            assertTrue(shadowOf(engine).isStoppedBySelf)
            assertFalse(engine.wifiLauncherManager.isActive)
            cable(true)
            cable(true)
            assertEquals(0, launches())
        } finally {
            control.destroy()
        }
        advance()
        assertNull(AapService.instance)
        assertEquals(1, launches())
        assertEquals(ChargePhase.POWERED, phase)
    }

    @Test fun aSecondUnplugDuringTeardownCancelsTheReturn() = monitor(false) {
        advance(ChargePhase.GRACE_MS + 100)
        val control = Robolectric.buildService(AapService::class.java).create()
        try {
            cable(true)
            cable(false)
            advance(ChargePhase.GRACE_MS + 100)
        } finally {
            control.destroy()
        }
        advance()
        assertEquals(ChargePhase.PARKED, phase)
        assertEquals(0, launches())
    }

    @Suppress("DEPRECATION")
    @Test @Config(sdk = [29, 31, 36])
    fun onlyTheSuccessfulStillBondedPhoneCanBeResumedAfterParking() = monitor {
        val settings = App.provide(app).settings
        val mac = "7A:03:22:11:AC:04"
        val other = "72:02:62:22:AC:09"
        TabletProfile.accept(app, settings)
        TabletProfile.select(settings, Link.WIRELESS)
        settings.nativeOnlyListedPhones = true
        settings.nativePhonesList = listOf(mac)
        val prefs = app.getSharedPreferences("tabruta", Context.MODE_PRIVATE)
        prefs.edit().putString("phone-choice", mac).apply()
        shadowOf(app).grantPermissions(*TabletProfile.requiredRadioPermissions(android.os.Build.VERSION.SDK_INT).toTypedArray())
        val radio = shadowOf(requireNotNull(app.getSystemService(android.bluetooth.BluetoothManager::class.java).adapter))
        radio.setEnabled(true)
        val wifi = app.getSystemService(android.net.wifi.WifiManager::class.java)
        wifi.setWifiEnabled(true)
        shadowOf(app.getSystemService(android.location.LocationManager::class.java)).setLocationEnabled(true)
        val phone = org.robolectric.shadows.ShadowBluetoothDevice.newInstance(mac)
        shadowOf(phone).apply {
            setName("Galaxy S24 Ultra")
            setBondState(android.bluetooth.BluetoothDevice.BOND_BONDED)
        }
        radio.setBondedDevices(setOf(phone))
        // Use the real Android Service context without starting hardware transports in the JVM.
        val engine = Robolectric.buildService(AapService::class.java).get()
        assertFalse(WirelessSession.canAutoStart(engine))
        prefs.edit().putString("successful-phone", mac).apply()
        assertTrue(WirelessSession.canAutoStart(engine))
        cable(false)
        advance(ChargePhase.GRACE_MS + 100)
        assertFalse(WirelessSession.canAutoStart(engine))
        cable(true)
        assertTrue(WirelessSession.canAutoStart(engine))
        radio.setBondedDevices(emptySet())
        assertFalse(WirelessSession.canAutoStart(engine))
        radio.setBondedDevices(setOf(phone))
        settings.nativePhonesList = listOf(other)
        assertFalse(WirelessSession.canAutoStart(engine))
        settings.nativePhonesList = listOf(mac)
        wifi.setWifiEnabled(false)
        assertFalse(WirelessSession.canAutoStart(engine))
        wifi.setWifiEnabled(true)
        TabletProfile.select(settings, Link.USB)
        assertFalse(WirelessSession.canAutoStart(engine))
    }

    @Test fun missingServiceCallbackDoesNotBlockTheNextDrive() = monitor {
        assertEquals(1, launches())
        ChargeToConnect.startReceiver(app)
        assertEquals(1, launches())
        cable(false)
        advance(ChargePhase.GRACE_MS + 100)
        cable(true)
        cable(true)
        assertEquals(2, launches())
    }

    @Test fun adminIsOptionalAndRemovingItIsRespected() {
        val admin = ScreenPower.adminComponent(app)
        val policy = app.getSystemService(DevicePolicyManager::class.java)
        assertFalse(ScreenPower.hasLockGrant(app))
        assertFalse(ScreenPower.turnOff(app))
        shadowOf(policy).setActiveAdmin(admin)
        assertTrue(ScreenPower.hasLockGrant(app))
        policy.removeActiveAdmin(admin)
        assertFalse(ScreenPower.turnOff(app))
    }

    @Test fun listenerRestartsOnBatteryWithoutAnotherGraceOrLock() {
        monitor(false) {
            advance(ChargePhase.GRACE_MS + 100)
            assertTrue(ChargeToConnect.blocked(app))
        }
        assertEquals(ChargePhase.OFF, phase)
        assertTrue(ChargeToConnect.blocked(app))
        val before = ShadowPowerManager.getLatestWakeLock()
        monitor(false) {
            assertEquals(ChargePhase.PARKED, phase)
            assertSame(before, ShadowPowerManager.getLatestWakeLock())
            assertEquals(0, launches())
        }
    }
}
