package com.andrerinas.openheadunit.tabruta

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.Build
import com.andrerinas.openheadunit.App
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

internal fun Context.androidAutoFixture(system: Boolean = true, enabled: Boolean = true) {
    val name = AndroidAutoPackage.NAME
    shadowOf(packageManager).installPackage(PackageInfo().apply {
        packageName = name
        versionName = "18.1.664444-release"
        setLongVersionCode(181664444L)
        applicationInfo = ApplicationInfo().apply {
            packageName = name
            this.enabled = enabled
            flags = if (system) ApplicationInfo.FLAG_SYSTEM else 0
        }
    })
}

@RunWith(RobolectricTestRunner::class)
@Config(application = App::class, shadows = [SignedApplicationShadow::class], sdk = [29, 35, 36])
@LooperMode(LooperMode.Mode.PAUSED)
class AndroidAutoPackageTest {
    private val ctx get() = RuntimeEnvironment.getApplication()

    // Robolectric records the foreground service request but never creates the service.
    // Release its in-process debounce clock before the next simulated application starts.
    @org.junit.After fun releasePendingStart() {
        TabletExecution.reset()
        ChargeToConnect.receiverCreated()
    }

    @Test fun doNotStartAPackageJustBecauseTheIdentifierMatches() {
        assertEquals(AndroidAutoPackage.State.MISSING, AndroidAutoPackage.read(ctx).state)
        ctx.androidAutoFixture(system = false)
        assertEquals(AndroidAutoPackage.State.UNVERIFIED, AndroidAutoPackage.read(ctx).state)
        val s = App.provide(ctx).settings
        TabletProfile.accept(ctx, s)
        TabletExecution.select(ctx, true)
        TabletExecution.request(ctx)
        assertNull(TabletExecution.command(ctx))
        assertEquals(TabletExecution.Stage.SETUP, TabletExecution.stage.value)
    }

    @Test fun noLaunchIconIsNeededToFindADisabledOrPreinstalledComponent() {
        ctx.androidAutoFixture(enabled = false)
        assertEquals(AndroidAutoPackage.State.DISABLED, AndroidAutoPackage.read(ctx).state)
        ctx.androidAutoFixture()
        assertEquals(AndroidAutoPackage.Install(AndroidAutoPackage.State.READY, "18.1.664444", 181664444L),
            AndroidAutoPackage.read(ctx))
        assertNull(ctx.packageManager.getLaunchIntentForPackage(AndroidAutoPackage.NAME))
    }

    @Test fun noServiceOrUnresponsiveLocalServerDoesNotLeaveAnEndlessSpinner() {
        ctx.androidAutoFixture()
        TabletProfile.accept(ctx, App.provide(ctx).settings)
        TabletExecution.select(ctx, true)
        val main = shadowOf(android.os.Looper.getMainLooper())
        TabletExecution.request(ctx)
        val stale = requireNotNull(TabletExecution.command(ctx))
        main.idleFor(java.time.Duration.ofSeconds(16))
        assertEquals(TabletExecution.Stage.SETUP, TabletExecution.stage.value)
        assertFalse(TabletExecution.admit(ctx, stale))
        TabletExecution.request(ctx)
        assertTrue(TabletExecution.admit(ctx, requireNotNull(TabletExecution.command(ctx))))
        main.idleFor(java.time.Duration.ofSeconds(36))
        assertEquals(TabletExecution.Stage.SETUP, TabletExecution.stage.value)
        assertFalse(TabletExecution.connecting)
        assertNull(shadowOf(ctx).nextStartedActivity)
    }

    @Test fun canReturnToProvenPhoneAndRejectLateRequests() {
        ctx.androidAutoFixture()
        val s = App.provide(ctx).settings
        val phone = "DA:22:33:44:55:66"
        TabletProfile.accept(ctx, s)
        TabletProfile.select(s, Link.WIRELESS)
        s.nativePhonesList = listOf(phone)
        s.nativeOnlyListedPhones = true
        ctx.getSharedPreferences("tabruta", Context.MODE_PRIVATE).edit()
            .putString("phone-choice", phone).putString("successful-phone", phone).apply()
        assertTrue(WirelessSession.hasReturnTarget(ctx))
        TabletExecution.select(ctx, true)
        assertFalse(WirelessSession.hasReturnTarget(ctx))
        assertFalse(s.showsWifi())
        assertFalse(s.showsUsb())
        assertTrue(s.showsSelf())
        WirelessSession.start(ctx, PhoneItem(phone, "S24 Ultra", true))
        assertEquals(LinkStep.IDLE, WirelessSession.state.value.step)
        WirelessSession.stop(ctx)
        assertTrue(TabletExecution.local(ctx))
        val permissions = TabletProfile.permissions(ctx, s, Link.LOCAL)
        assertTrue(permissions.intersect(TabletProfile.wirelessPermissions(Build.VERSION.SDK_INT).toSet()).isEmpty())
        TabletExecution.request(ctx)
        val old = requireNotNull(TabletExecution.command(ctx))
        TabletExecution.select(ctx, false)
        assertTrue(WirelessSession.hasReturnTarget(ctx))
        assertTrue(s.showsUsb())
        assertFalse(s.showsSelf())
        assertFalse(TabletExecution.admit(ctx, old))
        TabletExecution.select(ctx, true)
        TabletExecution.request(ctx)
        val current = requireNotNull(TabletExecution.command(ctx))
        assertFalse(TabletExecution.admit(ctx, old))
        assertFalse(TabletExecution.admit(ctx, Intent()))
        assertTrue(TabletExecution.admit(ctx, current))
        assertFalse(TabletExecution.admit(ctx, current))
        assertEquals(TabletExecution.Stage.STARTING, TabletExecution.stage.value)
        TabletExecution.select(ctx, false, choosePhone = true)
        assertTrue(s.showsUsb())
        assertFalse(s.showsWifi())
        assertEquals(listOf(phone), s.nativePhonesList)
    }
}
