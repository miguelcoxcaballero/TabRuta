package com.andrerinas.openheadunit.tabruta

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.connection.ConnectionStage
import com.andrerinas.openheadunit.connection.wifi.WifiLauncherMode
import com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.NativeStrategy
import com.andrerinas.openheadunit.main.HomePrimaryPolicy as Home
import com.andrerinas.openheadunit.utils.ProjectionHealthStore
import com.andrerinas.openheadunit.utils.Settings
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "es-rES-sw800dp-w1280dp-h800dp-land-xhdpi")
@LooperMode(LooperMode.Mode.PAUSED)
class TabletHomeTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val ready = Home.Input(setOf(Home.Connection.USB), null, false, false, null, false)

    @Test @Config(sdk = [29, 35])
    fun nonVisualContextStillFindsTheTabletDisplay() {
        val localized = context.createConfigurationContext(context.resources.configuration)
        val result = android.util.DisplayMetrics()
        TabletMetrics.read(localized, result)
        assertTrue(result.widthPixels >= localized.resources.displayMetrics.widthPixels)
        assertTrue(result.heightPixels >= localized.resources.displayMetrics.heightPixels)
        assertTrue(result.widthPixels > 0 && result.heightPixels > 0)
        assertNotNull(ProjectionHealthStore(localized).state(Settings(localized)).panelCeiling)
    }

    @Test fun offlineLicenseAndAttributionAreBundledWithTheApp() {
        for (path in listOf("LICENSE", "NOTICE.md", "COPYRIGHT_MICHAEL_REID_GPLv3AFFERO.txt",
            "licenses/ffmpeg/COPYING.LGPLv2.1")) {
            context.assets.open(path).bufferedReader().use { assertTrue(path, it.readText().isNotBlank()) }
        }
    }

    @Test fun firstUseIsImmersiveKeepsVoiceOptionalAndLeavesRadioOff() {
        val settings = Settings(context)
        TabletProfile.install(context, settings)
        assertEquals("es", settings.appLanguage)
        assertEquals(Settings.ScreenOrientation.LANDSCAPE, settings.screenOrientation)
        assertEquals(Settings.FullscreenMode.IMMERSIVE, settings.fullscreenMode)
        assertEquals(Settings.VideoFitMode.FILL, settings.videoFitMode)
        assertEquals(Settings.ViewMode.SURFACE, settings.viewMode)
        assertEquals(Picture.BALANCED, Picture.current(settings))
        assertEquals(60, settings.fpsLimit)
        assertTrue(settings.debugVideoLowLatency)
        assertFalse(settings.forceSoftwareDecoding)
        assertTrue(settings.enableAudioSink)
        assertTrue(settings.useHeadUnitMicrophone)
        assertFalse(settings.mapsAudioOnly)
        assertFalse(settings.showsWifi())
        assertFalse(settings.showsSelf())
        assertFalse(settings.hasAcceptedDisclaimer)
        assertFalse(settings.usbConnectOnPlugIn)
        assertFalse(settings.useGpsForNavigation)
        assertFalse(settings.autoStartOnBoot)
        assertFalse(settings.forceSoftwareDecoding)
        assertTrue(settings.showsUsb())
    }

    @Test @Config(sdk = [29, 30, 31, 36])
    fun firstUseRequestsOnlyThePermissionsForTheSelectedConnection() {
        val settings = Settings(context)
        TabletProfile.install(context, settings)
        val local = TabletProfile.permissions(context, settings, Link.USB)
        assertTrue(Manifest.permission.RECORD_AUDIO in local)
        assertEquals(Build.VERSION.SDK_INT >= 33, Manifest.permission.POST_NOTIFICATIONS in local)
        assertEquals(if (Build.VERSION.SDK_INT < 33) 1 else 2, local.size)
        val radio = TabletProfile.permissions(context, settings, Link.WIRELESS)
        assertEquals(local.toSet() + TabletProfile.wirelessPermissions(Build.VERSION.SDK_INT), radio.toSet())
        TabletProfile.rememberRequests(context, local)
        assertTrue(TabletProfile.permissions(context, settings, Link.USB).isEmpty())
    }

    @Test fun acceptanceAndExplicitSettingsAreStableOnRestart() {
        val settings = Settings(context)
        TabletProfile.install(context, settings)
        TabletProfile.accept(context, settings)
        TabletProfile.select(settings, Link.WIRELESS)
        Picture.SAFE.applyTo(settings)
        settings.useHeadUnitMicrophone = false
        val restored = Settings(context)
        TabletProfile.install(context, restored)
        assertTrue(restored.hasAcceptedDisclaimer && restored.usbConnectOnPlugIn)
        assertEquals(Picture.SAFE, Picture.current(restored))
        assertEquals(30, restored.fpsLimit)
        assertEquals("H.264", restored.videoCodec)
        assertFalse(restored.useHeadUnitMicrophone)
        assertEquals(NativeStrategy.WIFI_DIRECT, restored.nativeApStrategy)
        assertTrue(restored.showsWifi() && restored.showsUsb())
        assertEquals(WifiLauncherMode.NATIVE, restored.wifiConnectionMode)
        TabletProfile.select(restored, Link.SERVER)
        assertEquals(WifiLauncherMode.MANUAL, restored.wifiConnectionMode)
        TabletProfile.select(restored, Link.USB)
        assertFalse(restored.showsWifi())
    }

    @Test fun usbDoesNotRequireBluetoothAndOptionalDenialsAreRemembered() {
        val settings = Settings(context)
        TabletProfile.install(context, settings)
        val permissions = TabletProfile.permissions(context, settings, Link.USB)
        assertEquals(setOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS), permissions.toSet())
        TabletProfile.rememberRequests(context, permissions)
        assertTrue(TabletProfile.permissions(context, settings, Link.USB).isEmpty())
        assertTrue(TabletProfile.permissions(context, settings, Link.SERVER).isEmpty())
        assertEquals(TabletProfile.wirelessPermissions(Build.VERSION.SDK_INT), TabletProfile.permissions(context, settings, Link.WIRELESS))
        settings.useHeadUnitMicrophone = false
        assertFalse(Manifest.permission.RECORD_AUDIO in TabletProfile.permissions(context, settings, Link.WIRELESS))
    }

    @Test fun presetChangesResetOldThrottlingAndDpiOverride() {
        val settings = Settings(context)
        TabletProfile.install(context, settings)
        for (profile in Picture.entries) {
            settings.videoProfileStarvationCapStored = true
            settings.dpiPixelDensity = 200
            profile.applyTo(settings)
            assertEquals(profile, Picture.current(settings))
            assertEquals(profile.size.id, settings.resolutionId)
            assertEquals(profile.codec, settings.videoCodec)
            assertFalse(settings.videoProfileStarvationCapStored)
            assertEquals(0, settings.dpiPixelDensity)
        }
    }

    @Test fun upgradeResetsOnlyFailedPairingAndBalancesTheOldAutoProfile() {
        val s = Settings(context)
        context.getSharedPreferences("tabruta", Context.MODE_PRIVATE).edit().putInt("tablet-profile", 1).apply()
        Picture.ADAPTIVE.applyTo(s)
        s.dpiPixelDensity = 310
        s.mapsAudioOnly = true
        s.useHeadUnitMicrophone = false
        s.hasAcceptedDisclaimer = true
        TabletProfile.select(s, Link.WIRELESS)
        s.connectionIssueBssidAtEpochMs = 12345L
        TabletProfile.install(context, s)
        assertEquals(Picture.BALANCED, Picture.current(s))
        assertTrue(s.debugVideoLowLatency)
        assertFalse(s.showsWifi())
        assertTrue(s.mapsAudioOnly && s.hasAcceptedDisclaimer)
        assertFalse(s.useHeadUnitMicrophone)
        assertEquals(265, s.dpiPixelDensity)
        assertEquals(12345L, s.connectionIssueBssidAtEpochMs)
        Picture.COOL.applyTo(s)
        TabletProfile.install(context, s)
        assertEquals(Picture.COOL, Picture.current(s))
    }

    @Test fun upgradeKeepsExplicitQualityAndWorkingPhone() {
        val s = Settings(context)
        context.getSharedPreferences("tabruta", Context.MODE_PRIVATE).edit().putInt("tablet-profile", 1).apply()
        Picture.SHARP.applyTo(s)
        TabletProfile.select(s, Link.WIRELESS)
        s.nativeLearnedPhones = listOf("72:02:62:22:AC:09")
        TabletProfile.install(context, s)
        assertTrue(s.showsWifi())
        assertEquals(Picture.SHARP, Picture.current(s))
        assertEquals("72:02:62:22:AC:09", s.nativeProvenPhones.single())
    }

    private fun View.all(): List<View> = listOf(this) + if (this is ViewGroup)
        (0 until childCount).flatMap { getChildAt(it).all() } else emptyList()

    private fun View.button(label: String): View {
        var action: View = all().filterIsInstance<TextView>().single { it.text.toString() == label }
        while (!action.isClickable) action = action.parent as View
        return action
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "es-rES-sw320dp-w320dp-h640dp-port-xhdpi")
    fun narrowWindowKeepsExitAndBothConnectionButtonsReachable() {
        Robolectric.buildActivity(Activity::class.java).setup().use { activity ->
            val owner = activity.get()
            owner.setTheme(R.style.AppTheme)
            val s = Settings(owner)
            TabletProfile.install(owner, s)
            val home = TabletHome(owner)
            owner.setContentView(home)
            home.update(Home.decide(ready), false, s)
            home.measure(View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1280, View.MeasureSpec.EXACTLY))
            home.layout(0, 0, 640, 1280)
            home.preview("compacto", 640, 1280)
            val exit = home.all().single { it.contentDescription == "Cerrar TabRuta" }
            val location = IntArray(2)
            exit.getLocationInWindow(location)
            assertTrue("Exit should fit at 320 dp", location[0] + exit.width <= 640 && exit.width >= owner.px(48))
            val power = home.button("Carga")
            power.getLocationInWindow(location)
            assertTrue("Power tab must remain reachable", power.width >= owner.px(48) &&
                location[0] >= 0 && location[0] + power.width <= 640 && location[1] + power.height <= 1280)
            val usb = home.button("Por USB")
            val wifi = home.button("Sin cables")
            assertTrue(usb.width > 0 && usb.bottom <= wifi.top && wifi.width > 0)
        }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "es-rES-sw800dp-w1280dp-h800dp-land-night-xhdpi")
    fun nightModeUsesDarkMaterialSurfaces() {
        Robolectric.buildActivity(Activity::class.java).setup().use { activity ->
            val owner = activity.get()
            owner.setTheme(R.style.AppTheme)
            val s = Settings(owner)
            TabletProfile.install(owner, s)
            val home = TabletHome(owner)
            home.update(Home.decide(ready), false, s)
            owner.setContentView(home)
            assertTrue(android.graphics.Color.red(home.ui.surface) < 70)
            assertTrue(android.graphics.Color.red(home.ui.textColor) > 160)
            home.preview("noche")
        }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun tabletShowsBothConnectionActionsAndSwitchesToCancelAndResume() {
        Robolectric.buildActivity(Activity::class.java).setup().use { activity ->
            val owner = activity.get()
            owner.setTheme(R.style.AppTheme)
            val s = Settings(owner)
            TabletProfile.install(owner, s)
            val home = TabletHome(owner)
            owner.setContentView(home)
            fun sized() {
                home.measure(View.MeasureSpec.makeMeasureSpec(2560, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.EXACTLY))
                home.layout(0, 0, 2560, 1600)
            }
            home.update(Home.decide(ready), false, s)
            sized()
            val usb = home.button("Por USB")
            val wifi = home.button("Sin cables")
            assertTrue(usb.width > 0 && usb.bottom <= wifi.top && usb.width == wifi.width)
            assertTrue(home.all().filterIsInstance<TextView>().any { it.text == "Conecta tu teléfono" })
            home.preview("inicio")
            val actions = mutableListOf<String>()
            home.onUsb = { actions += "usb" }
            home.onWireless = { actions += "wifi" }
            home.onCancel = { actions += "cancel" }
            home.onProject = { actions += "project" }
            home.onDisconnect = { actions += "disconnect" }
            usb.performClick()
            wifi.performClick()
            home.update(Home.decide(ready.copy(stage = ConnectionStage.USB_SWITCHING)), true, s)
            assertEquals(View.GONE, wifi.visibility)
            home.button("Cancelar").performClick()
            home.update(Home.decide(ready.copy(sessionActive = true)), true, s)
            sized()
            home.button("Volver a Android Auto").performClick()
            home.button("Desconectar").performClick()
            assertEquals(listOf("usb", "wifi", "cancel", "project", "disconnect"), actions)
        }
    }
}
