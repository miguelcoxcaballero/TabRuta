package com.andrerinas.openheadunit.tabruta

import android.Manifest
import android.app.Dialog
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothDevice
import org.robolectric.shadows.ShadowBluetoothDevice
import android.content.pm.PackageManager
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.RadioButton
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.main.MainActivity
import com.andrerinas.openheadunit.utils.Settings
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowDialog
import java.time.Duration

/** Exercise the real application, launcher, navigation host, home fragment and settings. */
@RunWith(RobolectricTestRunner::class)
@Config(application = App::class, sdk = [35], qualifiers = "es-rES-sw800dp-w1280dp-h800dp-land-xhdpi")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LaunchTest {
    private fun View.all(): List<View> = listOf(this) + if (this is ViewGroup)
        (0 until childCount).flatMap { getChildAt(it).all() } else emptyList()

    private fun View.label(value: String) = all().filterIsInstance<TextView>().first { it.text.toString() == value }
    private fun View.press(label: String) {
        var action: View = this.label(label)
        while (!action.isClickable) action = action.parent as View
        assertTrue("Disabled control $label", action.isEnabled)
        if (action is CompoundButton) {
            // A switch changes state via its checked listener. The return value
            // of performClick only reports the separate OnClickListener.
            val before = action.isChecked
            action.performClick()
            assertNotEquals(label, before, action.isChecked)
        } else assertTrue("No action for $label", action.performClick())
        settle()
    }
    private fun Dialog.content() = requireNotNull(window).decorView
    private fun dialog(): AlertDialog = (ShadowDialog.getLatestDialog() as AlertDialog).also { assertTrue(it.isShowing) }
    private fun settle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(120))
    private fun choose(button: Int = AlertDialog.BUTTON_POSITIVE) {
        dialog().getButton(button).performClick()
        settle()
    }
    private fun withLauncher(block: (MainActivity, TabletHome, Settings) -> Unit) {
        Robolectric.buildActivity(MainActivity::class.java).setup().use { controller ->
            val owner = controller.get()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
            val screen = owner.window.decorView.all().filterIsInstance<TabletHome>().single()
            assertTrue(screen.isShown)
            assertFalse(owner.isFinishing)
            block(owner, screen, App.provide(owner).settings)
        }
    }

    @Test fun cancellingConsentMakesNoRequestAndDenialStillOffersUsb() = withLauncher { owner, home, settings ->
        assertFalse(settings.hasAcceptedDisclaimer)
        assertFalse(settings.showsWifi())
        home.press("Por USB")
        choose(AlertDialog.BUTTON_NEGATIVE)
        assertFalse(settings.hasAcceptedDisclaimer)
        assertNull(shadowOf(owner).lastRequestedPermission)
        home.press("Por USB")
        choose()
        assertTrue(settings.hasAcceptedDisclaimer && settings.usbConnectOnPlugIn)
        val request = requireNotNull(shadowOf(owner).lastRequestedPermission)
        assertEquals(setOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS),
            request.requestedPermissions.toSet())
        owner.onRequestPermissionsResult(request.requestCode, request.requestedPermissions,
            IntArray(request.requestedPermissions.size) { PackageManager.PERMISSION_DENIED })
        settle()
        assertFalse(settings.useHeadUnitMicrophone)
        assertEquals("Buscar por USB", dialog().getButton(AlertDialog.BUTTON_POSITIVE).text.toString())
        choose(AlertDialog.BUTTON_NEGATIVE)
        home.press("Sin cables")
        settle()
        val nearby = requireNotNull(shadowOf(owner).lastRequestedPermission)
        assertEquals(TabletProfile.wirelessPermissions(35).toSet(), nearby.requestedPermissions.toSet())
        owner.onRequestPermissionsResult(nearby.requestCode, nearby.requestedPermissions,
            IntArray(nearby.requestedPermissions.size) { PackageManager.PERMISSION_DENIED })
        settle()
        assertFalse(settings.showsWifi())
        assertEquals("Abrir ajustes", dialog().getButton(AlertDialog.BUTTON_POSITIVE).text.toString())
        choose(AlertDialog.BUTTON_NEGATIVE)
    }

    @Test fun helpOpensFullLicenseWithoutNetwork() = withLauncher { _, home, _ ->
        home.press("Acerca de TabRuta")
        assertEquals("Licencia", dialog().getButton(AlertDialog.BUTTON_NEUTRAL).text.toString())
        choose(AlertDialog.BUTTON_NEUTRAL)
        assertTrue(dialog().content().all().filterIsInstance<TextView>().any {
            it.text.contains("GNU AFFERO GENERAL PUBLIC LICENSE") && it.text.contains("END OF TERMS AND CONDITIONS")
        })
        choose()
    }

    @Test fun drawerUpdatesSettingsInPlaceAndBackReturnsToConnection() = withLauncher { owner, home, settings ->
        assertEquals(Destination.CONNECT, home.destination)
        home.press("Pantalla")
        assertEquals(Destination.DISPLAY, home.destination)
        val choices = home.all().filterIsInstance<RadioButton>()
        assertEquals(5, choices.size)
        assertTrue(choices.first().isChecked)
        home.preview("pantalla")
        home.press("Mostrar FPS")
        assertTrue(settings.showPerformanceOverlay)
        home.press("Controles más grandes")
        choices.last().performClick()
        home.press("Llenar la pantalla")
        assertEquals(Picture.SAFE, Picture.current(settings))
        assertEquals(210, settings.dpiPixelDensity)
        assertEquals(Settings.VideoFitMode.CONTAIN, settings.videoFitMode)
        home.press("Audio y voz")
        assertEquals(Destination.AUDIO, home.destination)
        home.preview("audio")
        home.press("Solo indicaciones en la tablet")
        assertTrue(settings.enableAudioSink && settings.mapsAudioOnly)
        home.press("Dejar el audio en el teléfono")
        assertFalse(settings.enableAudioSink)
        home.press("Pantalla")
        assertTrue(home.all().filterIsInstance<RadioButton>().last().isChecked)
        home.press("Ayuda")
        assertEquals(Destination.HELP, home.destination)
        home.preview("ayuda")
        home.press("Conectar por IP del móvil")
        assertEquals("Abrir lista", dialog().getButton(AlertDialog.BUTTON_POSITIVE).text.toString())
        choose(AlertDialog.BUTTON_NEGATIVE)
        owner.onBackPressedDispatcher.onBackPressed()
        settle()
        assertEquals(Destination.CONNECT, home.destination)
        assertTrue(home.label("Por USB").isShown)
    }

    @Test fun inhouseSettingsStartOnlyThePrivateApplicationActivity() = withLauncher { owner, home, _ ->
        home.press("Ayuda")
        home.press("Actualizaciones")
        val intent = shadowOf(owner).nextStartedActivity
        assertEquals("com.inhouse.services.updater.UpdateActivity", intent.component?.className)
        assertTrue(intent.getBooleanExtra("settings", false))
        val provider = requireNotNull(owner.packageManager.resolveContentProvider(owner.packageName + ".update-provider", 0))
        assertEquals("com.inhouse.services.updater.UpdateFileProvider", provider.name)
        assertFalse(provider.exported)
        assertTrue(provider.grantUriPermissions)
    }

    @Suppress("DEPRECATION")
    @Test fun listARealBondAndFilterAudioBeforeStartingWireless() = withLauncher { owner, home, settings ->
        TabletProfile.accept(owner, settings)
        val permissions = TabletProfile.permissions(owner, settings, Link.WIRELESS)
        shadowOf(owner.application).grantPermissions(*permissions.toTypedArray())
        localRadio(owner)
        val radio = requireNotNull(owner.getSystemService(BluetoothManager::class.java).adapter)
        val handset = ShadowBluetoothDevice.newInstance("7A:03:22:11:AC:04")
        val headset = ShadowBluetoothDevice.newInstance("72:02:62:22:AC:09")
        shadowOf(handset).apply {
            setName("Galaxy S24 Ultra")
            setBondState(BluetoothDevice.BOND_BONDED)
            setType(BluetoothDevice.DEVICE_TYPE_DUAL)
        }
        shadowOf(headset).apply {
            setName("Galaxy Buds3 Pro")
            setBondState(BluetoothDevice.BOND_BONDED)
            setType(BluetoothDevice.DEVICE_TYPE_CLASSIC)
        }
        shadowOf(radio).setBondedDevices(setOf(handset, headset))
        home.press("Sin cables")
        assertTrue(home.showingWireless)
        assertTrue(home.label("Galaxy S24 Ultra").isShown)
        assertFalse(home.all().filterIsInstance<TextView>().any { it.text.contains("Buds") })
        assertFalse(settings.showsWifi())
        home.preview("moviles")
        home.press("Galaxy S24 Ultra")
        assertEquals(handset.address, WirelessSession.state.value.phone?.address)
        assertEquals(listOf(handset.address), settings.nativePhonesList)
        assertTrue(settings.nativeOnlyListedPhones)
        assertTrue(settings.showsWifi())
        home.press("Cancelar")
        assertFalse(home.showingWireless)
        assertFalse(settings.showsWifi())
        assertEquals(LinkStep.IDLE, WirelessSession.state.value.step)
    }

    @Suppress("DEPRECATION")
    private fun localRadio(owner: MainActivity) {
        shadowOf(requireNotNull(owner.getSystemService(BluetoothManager::class.java).adapter)).setEnabled(true)
        shadowOf(owner.getSystemService(android.location.LocationManager::class.java)).setLocationEnabled(true)
        owner.applicationContext.getSystemService(android.net.wifi.WifiManager::class.java).setWifiEnabled(true)
    }
}
