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
import androidx.fragment.app.FragmentActivity
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.main.MainActivity
import com.andrerinas.openheadunit.utils.ConnectionIssue
import com.andrerinas.openheadunit.utils.ConnectionIssues
import com.andrerinas.openheadunit.utils.Settings
import com.inhouse.services.updater.NativeUpdates
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowDialog
import java.time.Duration

/** On Android 10 and 11 the package installer grants the AndroidX permission declared with
 * signature protection. Robolectric does not grant own-package signature permissions. */
@org.robolectric.annotation.Implements(App::class, maxSdk = 32, isInAndroidSdk = false)
class SignedApplicationShadow : org.robolectric.shadows.ShadowApplication() {
    @org.robolectric.annotation.RealObject
    private lateinit var actual: App

    @org.robolectric.annotation.Implementation
    fun onCreate() {
        val name = actual.packageName + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
        val info = actual.packageManager.getPermissionInfo(name, 0)
        check(info.protection == android.content.pm.PermissionInfo.PROTECTION_SIGNATURE)
        grantPermissions(name)
        org.robolectric.shadow.api.Shadow.directlyOn<Any?, App>(actual, App::class.java, "onCreate")
    }
}

/** Exercise the real application, launcher, navigation host, home fragment and settings. */
@RunWith(RobolectricTestRunner::class)
@Config(application = App::class, shadows = [SignedApplicationShadow::class], sdk = [35], qualifiers = "es-rES-sw800dp-w1280dp-h800dp-land-xhdpi")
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
    private fun pickItem(index: Int, expected: String, count: Int) {
        val picker = dialog()
        val list = picker.listView
        assertEquals(count, list.count)
        assertEquals(expected, list.adapter.getItem(index).toString())
        list.performItemClick(list.getChildAt(index), index, list.adapter.getItemId(index))
        settle()
        assertFalse(picker.isShowing)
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

    @Test @Config(sdk = [29, 35, 36])
    fun executionSetupWhenGoogleIsMissingNeverStartsThePhonePickerOrFakesASession() = withLauncher { owner, home, s ->
        assertEquals(Destination.CONNECT, home.destination)
        assertTrue(home.label("Móvil").isShown)
        assertFalse(TabletExecution.local(s))
        home.press("Esta tablet")
        assertEquals(Destination.EXECUTION, home.destination)
        assertTrue(TabletExecution.local(s))
        assertTrue(home.label("Abrir Google Play").isShown)
        assertTrue(home.label("Importar paquete").isShown)
        assertFalse(s.showsWifi())
        assertFalse(s.showsUsb())
        assertFalse(home.showingWireless)
        if (android.os.Build.VERSION.SDK_INT == 35) home.preview("ejecucion")
        assertTrue(home.label("Descargar última versión").isShown)
        home.press("Importar paquete")
        val intent = shadowOf(owner).nextStartedActivity
        assertEquals(AndroidAutoInstallActivity::class.java.name, intent.component?.className)
        home.press("Conexión")
        assertTrue(home.label("Configurar Android Auto").isShown)
        home.press("Configurar Android Auto")
        assertEquals(Destination.EXECUTION, home.destination)
        assertFalse(App.provide(owner).commManager.isBusy)
        home.press("Energía")
        assertTrue(home.label("Proyección local").isShown)
        home.press("Ayuda")
        assertTrue(home.label("Actualizaciones").isShown)
        assertTrue(home.all().none { it is TextView && it.text == "Vincular por Bluetooth" })
        home.press("Conexión")
        home.press("Móvil")
        assertTrue(s.showsUsb())
        assertFalse(s.showsSelf())
        home.press("Conexión")
        assertTrue(home.label("Sin cables").isShown)
    }

    @Test @Config(sdk = [29, 35])
    fun anOldServerWarningNeverFollowsTheUserBetweenSources() = withLauncher { owner, home, s ->
        owner.androidAutoFixture()
        TabletProfile.accept(owner, s)
        ConnectionIssues.raise(owner, ConnectionIssue.HEADUNIT_SERVER_NOT_ANSWERING)
        settle()
        assertFalse(owner.connectionIssueBannerShown())
        home.press("Esta tablet")
        ConnectionIssues.raise(owner, ConnectionIssue.AA_LACKS_PROJECTION_ROLE)
        settle()
        assertFalse(owner.connectionIssueBannerShown())
        home.press("Móvil")
        assertFalse(owner.connectionIssueBannerShown())
    }

    @Test @Config(sdk = [29, 35])
    fun automaticServerRequiresConsentAndNeverEnablesAccessibilityItself() = withLauncher { owner, home, s ->
        owner.androidAutoFixture()
        TabletProfile.accept(owner, s)
        home.press("Esta tablet")
        assertFalse(ServerControl.enabled(owner))
        home.press("Servidor automático")
        val disclosure = dialog().content().all().filterIsInstance<TextView>().joinToString { it.text }
        assertTrue(disclosure.contains("leer la pantalla"))
        assertTrue(disclosure.contains("no guarda ni envía"))
        choose(AlertDialog.BUTTON_NEGATIVE)
        assertFalse(ServerControl.enabled(owner))
        assertNull(shadowOf(owner).nextStartedActivity)
        home.press("Servidor automático")
        choose()
        assertEquals(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS, shadowOf(owner).nextStartedActivity.action)
        assertTrue(ServerControl.enabled(owner))
        assertFalse(ServerControl.ready(owner))
        assertTrue(home.label("Abrir Accesibilidad").isShown)
        home.press("Servidor automático")
        choose()
        assertFalse(ServerControl.enabled(owner))
        assertNull(shadowOf(owner).nextStartedActivity)
    }

    @Test @Config(sdk = [29, 35])
    fun nativeLaunchUsesOnlyTheVerifiedLocalReceiverAndCanBeCancelled() = withLauncher { owner, home, s ->
        owner.androidAutoFixture()
        TabletProfile.accept(owner, s)
        s.useHeadUnitMicrophone = false
        TabletProfile.rememberRequests(owner, listOf(Manifest.permission.POST_NOTIFICATIONS))
        home.press("Esta tablet")
        assertTrue(home.label("Abrir ajustes de Android Auto").isShown)
        assertFalse(home.label("Descargar última versión").isShown)
        if (android.os.Build.VERSION.SDK_INT == 35) home.preview("servidor")
        home.press("Actualizar Android Auto")
        assertTrue(home.label("Descargar última versión").isShown)
        assertTrue(home.label("Importar paquete").isShown)
        home.press("Abrir ajustes de Android Auto")
        val action = shadowOf(owner).nextStartedActivity
        assertEquals(AndroidAutoPackage.NAME, action.`package`)
        assertEquals(AndroidAutoPackage.NAME + ".SETTINGS", action.action)
        home.press("Conectar en esta tablet")
        assertEquals(Destination.CONNECT, home.destination)
        assertTrue(TabletExecution.connecting)
        assertTrue(home.label("Iniciando Android Auto…").isShown)
        val command = requireNotNull(TabletExecution.command(owner))
        assertEquals(com.andrerinas.openheadunit.aap.AapService.ACTION_START_SELF_MODE, command.action)
        home.press("Cancelar")
        assertFalse(TabletExecution.admit(owner, command))
        assertFalse(TabletExecution.connecting)
        assertTrue(home.label("Conectar en esta tablet").isShown)
    }

    @Test @Config(sdk = [29, 36])
    fun noLocalServerOffersAOneTapReturnToThePhoneWithoutOpeningGoogle() = withLauncher { owner, home, s ->
        owner.androidAutoFixture()
        TabletProfile.accept(owner, s)
        s.useHeadUnitMicrophone = false
        TabletProfile.rememberRequests(owner, listOf(Manifest.permission.POST_NOTIFICATIONS))
        home.press("Esta tablet")
        home.press("Conectar en esta tablet")
        val cmd = requireNotNull(TabletExecution.command(owner))
        assertTrue(TabletExecution.admit(owner, cmd))
        TabletExecution.failRequest(requireNotNull(TabletExecution.activeRequest()), LocalProblem.SERVER_OFF)
        settle()
        assertTrue(home.label("El servidor de Google no está activo").isShown)
        assertTrue(home.all().none { it is TextView && it.text == "Volver a intentar" })
        assertNull(shadowOf(owner).nextStartedActivity)
        if (android.os.Build.VERSION.SDK_INT == 29) home.preview("sin-servidor")
        home.press("Ver opciones")
        assertEquals(Destination.EXECUTION, home.destination)
        assertTrue(home.label("Abrir ajustes de Android Auto").isShown)
        home.press("Usar mi móvil")
        assertEquals(Destination.CONNECT, home.destination)
        assertFalse(TabletExecution.local(s))
        assertTrue(home.label("Sin cables").isShown)
        assertNull(TabletExecution.problem)
    }

    @Test fun anotherPhoneGoesThroughTheSamePermissionAndSafetyFlow() = withLauncher { _, home, s ->
        home.press("Otras conexiones")
        dialog().content().press("Elegir otro móvil")
        assertTrue(dialog().content().label("Aceptar y continuar").isShown)
        choose(AlertDialog.BUTTON_NEGATIVE)
        assertFalse(s.hasAcceptedDisclaimer)
        assertFalse(s.showsSelf())
        assertEquals(LinkStep.IDLE, WirelessSession.state.value.step)
    }

    @Test @Config(sdk = [29, 35, 36])
    fun chargeControlsAreOptInAndDoNotRequestAdminByThemselves() = withLauncher { owner, home, _ ->
        home.press("Energía")
        assertEquals(Destination.POWER, home.destination)
        assertFalse((home.label("Conectar al cargar") as CompoundButton).isChecked)
        assertTrue(home.label("Inicia Android Auto al recibir corriente.").isShown)
        home.press("Conectar al cargar")
        assertTrue(ChargeToConnect.enabled(owner))
        assertTrue((home.label("Conectar al cargar") as CompoundButton).isChecked)
        assertFalse(com.andrerinas.openheadunit.utils.ScreenPower.hasLockGrant(owner))
        assertNull(shadowOf(owner).nextStartedActivity)
        home.press("Apagar la pantalla al aparcar")
        val request = requireNotNull(shadowOf(owner).nextStartedActivity)
        assertEquals(android.app.admin.DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN, request.action)
        @Suppress("DEPRECATION")
        assertEquals(com.andrerinas.openheadunit.utils.ScreenPower.adminComponent(owner),
            request.getParcelableExtra<android.content.ComponentName>(android.app.admin.DevicePolicyManager.EXTRA_DEVICE_ADMIN))
        home.press("Conectar al cargar")
        assertFalse(ChargeToConnect.enabled(owner))
        assertFalse(ChargeToConnect.blocked(owner))
        owner.onBackPressedDispatcher.onBackPressed()
        settle()
        assertEquals(Destination.CONNECT, home.destination)
    }

    @Test @Config(sdk = [29, 35, 36])
    fun waitingForTheChargerReleasesTheDisplayAndSettingsStayUsable() = withLauncher { owner, home, _ ->
        val flag = android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        fun keepsScreenOn() = owner.window.attributes.flags and flag != 0
        assertTrue(keepsScreenOn())
        home.press("Energía")
        home.press("Conectar al cargar")
        ChargeToConnect.transition(owner, ChargePhase.POWERED)
        settle()
        assertTrue(home.label("Corriente conectada").isShown)
        home.preview("energia")
        home.press("Conexión")
        ChargeToConnect.transition(owner, ChargePhase.PARKED)
        settle()
        assertFalse(keepsScreenOn())
        assertTrue(home.label("Esperando corriente").isShown)
        home.preview("reposo")
        home.press("Conectar al cargar")
        assertEquals(Destination.POWER, home.destination)
        assertTrue(home.label("En reposo · Esperando corriente").isShown)
        ChargeToConnect.transition(owner, ChargePhase.POWERED)
        settle()
        assertTrue(keepsScreenOn())
        assertEquals(Destination.CONNECT, home.destination)
        home.press("Energía")
        ChargeToConnect.transition(owner, ChargePhase.PARKED)
        settle()
        home.press("Conectar al cargar")
        assertTrue(keepsScreenOn())
        assertFalse(ChargeToConnect.enabled(owner))
        home.press("Conexión")
        assertTrue(home.label("Sin cables").isShown)
    }

    @Test @Config(sdk = [29, 35, 36])
    fun returningPowerCoversTheWholeWindowAndATapOnlyRevealsProgress() = withLauncher { owner, home, settings ->
        val root = owner.findViewById<ViewGroup>(android.R.id.content)
        fun cover() = root.all().filterIsInstance<ChargeLoadingView>().singleOrNull()
        assertNull(cover())
        val id = "11:22:33:44:55:66"
        TabletProfile.accept(owner, settings)
        TabletProfile.select(settings, Link.WIRELESS)
        settings.nativeOnlyListedPhones = true
        settings.nativePhonesList = listOf(id)
        owner.getSharedPreferences("tabruta", android.content.Context.MODE_PRIVATE).edit()
            .putString("phone-choice", id).putString("successful-phone", id).apply()
        ChargeToConnect.setEnabled(owner, true)
        try {
            ChargeToConnect.transition(owner, ChargePhase.POWERED)
            assertNull(cover())
            home.press("Energía")
            ChargeToConnect.transition(owner, ChargePhase.PARKED)
            ChargeToConnect.transition(owner, ChargePhase.POWERED)
            settle()
            val spin = requireNotNull(cover())
            assertSame(spin, root.getChildAt(root.childCount - 1))
            assertTrue(spin.isShown)
            assertEquals(android.graphics.Color.BLACK, (spin.background as android.graphics.drawable.ColorDrawable).color)
            assertTrue(spin.indicator.isShown)
            val ring = spin.indicator
            val pixels = android.graphics.Bitmap.createBitmap(ring.width, ring.height, android.graphics.Bitmap.Config.ARGB_8888)
            try {
                ring.draw(android.graphics.Canvas(pixels))
                val colors = IntArray(ring.width * ring.height)
                pixels.getPixels(colors, 0, ring.width, 0, 0, ring.width, ring.height)
                assertTrue("First frame needs a visible arc", colors.any { android.graphics.Color.red(it) > 150 })
                assertTrue("First frame needs a dim track", colors.any { android.graphics.Color.red(it) in 50..80 })
            } finally { pixels.recycle() }
            assertFalse(spin.all().filterIsInstance<TextView>().any { it.isShown })
            assertEquals(root.width, spin.width)
            assertEquals(root.height, spin.height)
            if (android.os.Build.VERSION.SDK_INT == 35) spin.preview("arranque")
            val before = WirelessSession.state.value
            val issued = shadowOf(owner.application).allStartedServices.size
            assertTrue(spin.performClick())
            settle()
            assertNull(cover())
            assertTrue(ChargeLaunch.details)
            assertTrue(home.label("Conectando…").isShown)
            assertSame(before, WirelessSession.state.value)
            assertEquals(issued, shadowOf(owner.application).allStartedServices.size)
            assertEquals(id, WirelessSession.preferred(owner))
            assertEquals(Destination.CONNECT, home.destination)
            assertTrue(ChargeToConnect.enabled(owner))
            assertFalse(owner.isFinishing)
            ChargeToConnect.transition(owner, ChargePhase.GRACE)
            ChargeToConnect.transition(owner, ChargePhase.POWERED)
            settle()
            assertNull(cover())
            ChargeToConnect.transition(owner, ChargePhase.PARKED)
            ChargeToConnect.transition(owner, ChargePhase.POWERED)
            settle()
            assertNotNull(cover())
            owner.onBackPressedDispatcher.onBackPressed()
            settle()
            assertNull(cover())
            assertFalse(owner.isFinishing)
        } finally {
            ChargeToConnect.setEnabled(owner, false)
        }
    }

    @Test @Config(sdk = [29, 36])
    fun aQueuedUpdateCheckStaysOffAfterThePowerCut() {
        Robolectric.buildActivity(FragmentActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            val host = mock<NativeUpdates>()
            val updates = TabletUpdates(activity, host) { true }
            val main = shadowOf(Looper.getMainLooper())
            ChargeToConnect.setEnabled(activity, true)
            try {
                ChargeToConnect.transition(activity, ChargePhase.POWERED)
                updates.onResume(activity)
                ChargeToConnect.transition(activity, ChargePhase.PARKED)
                main.idleFor(Duration.ofMinutes(1))
                verify(host, never()).onResumed(activity)
                updates.idle(false)
                ChargeToConnect.transition(activity, ChargePhase.POWERED)
                updates.idle(true)
                main.idleFor(Duration.ofSeconds(3))
                verify(host, never()).onResumed(activity)
                updates.idle(false)
                assertTrue(ChargeLaunch.reveal())
                updates.idle(true)
                main.idleFor(Duration.ofSeconds(3))
                verify(host).onResumed(activity)
            } finally {
                updates.onDestroy(activity)
                ChargeToConnect.setEnabled(activity, false)
            }
        }
    }

    @Test @Config(sdk = [29, 35])
    fun coldUpdateCheckYieldsToServiceStartAndCancelsDuringPairing() {
        Robolectric.buildActivity(FragmentActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            val host = mock<NativeUpdates>()
            var ready = false
            val updates = TabletUpdates(activity, host) { ready }
            val main = shadowOf(Looper.getMainLooper())
            updates.onResume(activity)
            main.idleFor(Duration.ofSeconds(3))
            verify(host, never()).onResumed(activity)
            updates.idle(false)
            ready = true
            main.idleFor(Duration.ofSeconds(4))
            verify(host, never()).onResumed(activity)
            updates.idle(true)
            ready = false
            main.idleFor(Duration.ofSeconds(3))
            verify(host, never()).onResumed(activity)
            ready = true
            main.idleFor(Duration.ofSeconds(3))
            verify(host).onResumed(activity)
            updates.onPause(activity)
            updates.onDestroy(activity)
        }
    }

    @Test @Config(sdk = [29])
    fun missingServiceDoesNotPermanentlyBlockUpdates() {
        Robolectric.buildActivity(FragmentActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            val host = mock<NativeUpdates>()
            val updates = TabletUpdates(activity, host) { false }
            val main = shadowOf(Looper.getMainLooper())
            updates.onResume(activity)
            main.idleFor(Duration.ofSeconds(3))
            updates.onPause(activity)
            main.idleFor(Duration.ofSeconds(20))
            verify(host, never()).onResumed(activity)
            updates.onResume(activity)
            main.idleFor(Duration.ofSeconds(20))
            verify(host).onResumed(activity)
            updates.onDestroy(activity)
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

    @Test @Config(sdk = [29], qualifiers = "es-rES-sw360dp-w360dp-h740dp-port-xhdpi")
    fun compactMenuKeepsUpdatesAndConnectionModesAccessible() = withLauncher { owner, home, settings ->
        home.press("Esta tablet")
        assertTrue(TabletExecution.local(settings))
        home.press("Móvil")
        assertFalse(TabletExecution.local(settings))
        home.press("Más")
        assertEquals(Destination.HELP, home.destination)
        assertTrue(home.label("Diagnóstico y permisos").isShown)
        assertTrue(home.label("Acerca de TabRuta").isShown)
        home.press("Actualizaciones")
        val intent = shadowOf(owner).nextStartedActivity
        assertEquals("com.inhouse.services.updater.UpdateActivity", intent.component?.className)
    }

    @Test fun changingPictureKeepsTheSameBorderPreferenceForAllFiveProfiles() = withLauncher { owner, home, s ->
        home.press("Pantalla")
        home.press("Quitar bordes negros")
        for (profile in Picture.entries) {
            home.press("Calidad de imagen")
            val fps = if (profile == Picture.ADAPTIVE) "hasta 60 fps" else "${profile.fps} fps"
            pickItem(profile.ordinal, "${profile.title} · $fps", Picture.entries.size)
            assertEquals(profile, Picture.current(s))
            assertTrue(StreamBorders.enabled(owner))
            assertTrue((home.label("Quitar bordes negros") as CompoundButton).isChecked)
        }
    }

    @Test fun drawerUpdatesSettingsInPlaceAndBackReturnsToConnection() = withLauncher { owner, home, settings ->
        assertEquals(Destination.CONNECT, home.destination)
        home.press("Pantalla")
        assertEquals(Destination.DISPLAY, home.destination)
        assertTrue(home.all().none { it is RadioButton })
        assertTrue(home.label("Equilibrada · 1080p · 60 fps").isShown)
        home.preview("pantalla")
        assertFalse(StreamBorders.enabled(owner))
        home.press("Quitar bordes negros")
        assertTrue(StreamBorders.enabled(owner))
        home.press("Quitar bordes negros")
        assertFalse(StreamBorders.enabled(owner))
        home.press("Mostrar FPS")
        assertTrue(settings.showPerformanceOverlay)
        home.press("Controles más grandes")
        home.press("Calidad de imagen")
        pickItem(Picture.SAFE.ordinal, "Compatibilidad · 720p · 30 fps", 5)
        assertTrue(home.label("Compatibilidad · 720p · 30 fps").isShown)
        home.press("Llenar la pantalla")
        assertEquals(Picture.SAFE, Picture.current(settings))
        assertEquals(210, settings.dpiPixelDensity)
        assertEquals(Settings.VideoFitMode.CONTAIN, settings.videoFitMode)
        home.press("Audio y voz")
        assertEquals(Destination.AUDIO, home.destination)
        home.preview("audio")
        home.press("Salida de audio")
        pickItem(1, "Solo indicaciones en la tablet", 3)
        assertTrue(settings.enableAudioSink && settings.mapsAudioOnly)
        home.press("Salida de audio")
        pickItem(2, "Dejar el audio en el teléfono", 3)
        assertFalse(settings.enableAudioSink)
        home.press("Pantalla")
        assertTrue(home.label("Compatibilidad · 720p · 30 fps").isShown)
        home.press("Ayuda")
        assertEquals(Destination.HELP, home.destination)
        home.preview("ayuda")
        assertFalse(home.all().any { it is TextView && it.text == "Conectar por IP del móvil" })
        owner.onBackPressedDispatcher.onBackPressed()
        settle()
        assertEquals(Destination.CONNECT, home.destination)
        home.press("Otras conexiones")
        dialog().content().press("Conectar por IP del móvil")
        assertEquals("Abrir lista", dialog().getButton(AlertDialog.BUTTON_POSITIVE).text.toString())
        choose(AlertDialog.BUTTON_NEGATIVE)
        assertEquals(Destination.CONNECT, home.destination)
        assertTrue(home.label("Por USB").isShown)
    }

    @Test @Config(sdk = [29, 35])
    fun inhouseSettingsStartOnlyThePrivateApplicationActivity() = withLauncher { owner, home, _ ->
        home.press("Actualizaciones")
        val intent = shadowOf(owner).nextStartedActivity
        assertEquals("com.inhouse.services.updater.UpdateActivity", intent.component?.className)
        assertTrue(intent.getBooleanExtra("settings", false))
        val provider = requireNotNull(owner.packageManager.resolveContentProvider(owner.packageName + ".update-provider", 0))
        assertEquals("com.inhouse.services.updater.UpdateFileProvider", provider.name)
        assertFalse(provider.exported)
        assertTrue(provider.grantUriPermissions)
    }

    @Test @Config(sdk = [29])
    fun android10ShowsDisplayAndDiagnosticsAndStartsDirectVideoWithoutARateHint() =
        withLauncher { owner, home, settings ->
            val bounds = TabletMetrics.windowBounds(owner)
            assertTrue(bounds.width() > 0 && bounds.height() > 0)
            val windowSize = "Ventana de ${bounds.width()} × ${bounds.height()} px"
            home.press("Pantalla")
            home.press("Calidad de imagen")
            pickItem(Picture.COOL.ordinal, "Menos consumo · 720p · 60 fps", 5)
            assertEquals(Picture.COOL, Picture.current(settings))
            val texture = android.graphics.SurfaceTexture(0)
            val surface = android.view.Surface(texture)
            try {
                ProjectionMeter.begin()
                ProjectionMeter.configure(surface, true, 1280, 720, 60, "test.decoder")
                home.press("Ayuda")
                home.press("Diagnóstico y permisos")
                val info = dialog().content().all().filterIsInstance<TextView>().joinToString { it.text }
                assertTrue(info.contains(windowSize))
                assertTrue(info.contains("1280 × 720 · 60 fps"))
                assertTrue(info.contains("test.decoder"))
                choose(AlertDialog.BUTTON_NEGATIVE)
            } finally {
                ProjectionMeter.finish()
                surface.release()
                texture.release()
            }
        }

    @Suppress("DEPRECATION")
    @Test @Config(sdk = [29, 30, 35, 36])
    fun listARealBondAndFilterAudioBeforeStartingWireless() = withLauncher { owner, home, settings ->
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
        assertTrue(home.label("Buscar otro móvil").isShown)
        assertTrue(home.label("Volver").isShown)
        assertFalse(home.all().filterIsInstance<TextView>().any { it.text.contains("Buds") })
        assertFalse(settings.showsWifi())
        if (android.os.Build.VERSION.SDK_INT == 35) home.preview("moviles")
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

    @Test @Config(sdk = [29, 30, 36], qualifiers = "es-rES-sw384dp-w384dp-h812dp-port-xhdpi")
    fun phoneHelperShowsActionsBeforeGrantAndWhileAwaitingTheTablet() {
        Robolectric.buildActivity(PhoneAssistActivity::class.java).setup().use { controller ->
            val owner = controller.get()
            val root = owner.window.decorView
            shadowOf(owner.application).denyPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
            controller.pause().resume()
            settle()
            assertTrue(root.label("Ayudar a mi tablet").isShown)
            assertTrue(root.label("Continuar").isShown)
            assertTrue(root.label("Volver").isShown)
            root.press("Continuar")
            val permissions = requireNotNull(shadowOf(owner).lastRequestedPermission).requestedPermissions
            assertTrue(Manifest.permission.ACCESS_FINE_LOCATION in permissions)
            assertEquals(android.os.Build.VERSION.SDK_INT >= 31, Manifest.permission.BLUETOOTH_CONNECT in permissions)
            root.press("Volver")
            assertTrue(owner.isFinishing)
        }
    }

    @Test @Config(sdk = [36])
    fun missingBondIsConfirmedAndOnlyTheChosenPhoneCanBeRepaired() = withLauncher { owner, _, settings ->
        TabletProfile.accept(owner, settings)
        val permissions = TabletProfile.permissions(owner, settings, Link.WIRELESS)
        shadowOf(owner.application).grantPermissions(*permissions.toTypedArray())
        localRadio(owner)
        val radio = requireNotNull(owner.getSystemService(BluetoothManager::class.java).adapter)
        val chosen = PhoneItem("7A:03:22:11:AC:04", "Galaxy S24 Ultra", false)
        val device = radio.getRemoteDevice(chosen.address)
        shadowOf(device).apply {
            setName(chosen.name)
            setType(BluetoothDevice.DEVICE_TYPE_DUAL)
            setBondState(BluetoothDevice.BOND_NONE)
            setCreatedBond(true)
        }
        shadowOf(radio).setBondedDevices(emptySet())
        val losses = mutableListOf<Boolean>()
        val watch = BondWatch(owner, chosen.address) { losses.add(it) }
        watch.open()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1_600))
        watch.close()
        assertEquals(listOf(false), losses)
        var state = PhoneList(emptyList())
        val connected = mutableListOf<PhoneItem>()
        val picker = BluetoothPhones(owner, radio, setOf(chosen.address), chosen.address,
            { state = it }, { connected.add(it) })
        try {
            picker.open()
            picker.repair(chosen.copy(address = "72:02:62:22:AC:09"))
            assertNull(state.pairing)
            picker.repair(chosen)
            assertEquals(chosen.address, state.pairing)
            assertTrue(connected.isEmpty())
            shadowOf(device).setBondState(BluetoothDevice.BOND_BONDED)
            shadowOf(radio).setBondedDevices(setOf(device))
            picker.resume()
            assertEquals(chosen.address, connected.single().address)
            assertTrue(connected.single().bonded)
        } finally {
            picker.close()
        }
    }

    @Test fun showEachStageOfTheLinkAndRecoverFromCallsOnly() = withLauncher { _, home, _ ->
        var retries = 0
        val pane = WirelessPanel(home, {}, {}, {}, {}, {}, { retries++ }, {}, {}, {}, {})
        val handset = PhoneItem("7A:03:22:11:AC:04", "Galaxy S24 Ultra", true)
        pane.open()
        val start = android.os.SystemClock.elapsedRealtime()
        val cases = listOf(
            LinkStep.WAITING to "Contactando con",
            LinkStep.CALLS_HINT to "Esperando a Android Auto",
            LinkStep.HANDS_FREE to "Bluetooth listo",
            LinkStep.ASSOCIATED to "Wi-Fi confirmado",
            LinkStep.ANSWERED to "Android Auto ha respondido",
            LinkStep.SENDING to "Enviando la red",
            LinkStep.JOINING to "Esperando que",
            LinkStep.RECOVERING to "Retomando",
            LinkStep.SECURING to "Iniciando Android Auto"
        )
        for ((stage, text) in cases) {
            pane.progress(LinkState(handset, stage,
                route = com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.NativeStrategy.HOTSPOT,
                startedAt = start))
            settle()
            val clock = home.all().filterIsInstance<android.widget.Chronometer>().single()
            assertEquals(start, clock.base)
            val labels = home.all().filterIsInstance<TextView>().filter { it.isShown }.map { it.text.toString() }
            assertTrue(stage.name, labels.any { it.contains(text) })
            assertTrue(stage.name, labels.none { it == "Teléfono conectado" })
            assertTrue(stage.name, labels.none { it.contains(handset.address) })
            assertFalse(stage.name, "Volver a intentar" in labels)
            assertFalse(stage.name, labels.any { "Desbloquea" in it || "Si el coche" in it })
            assertTrue(stage.name, labels.any { it.startsWith("Red local de la tablet") })
            if (stage == LinkStep.HANDS_FREE) home.preview("llamadas")
            if (stage == LinkStep.JOINING) home.preview("enlace")
        }
        assertEquals(0, retries)
    }

    @Test fun pairingLossShowsOneRelevantActionWhileUncertainKeysOpenBluetooth() = withLauncher { _, home, _ ->
        var actions = 0
        val pane = WirelessPanel(home, {}, {}, {}, {}, {}, { actions++ }, {}, {}, {}, {})
        val phone = PhoneItem("7A:03:22:11:AC:04", "Teléfono", false)
        pane.open()
        for ((check, title) in listOf(false to "Vincular de nuevo", true to "Abrir Bluetooth")) {
            pane.progress(LinkState(phone.copy(bonded = check), LinkStep.FAILED,
                detail = "Revisa la vinculación", checkPairing = check))
            settle()
            val labels = home.all().filterIsInstance<TextView>().filter { it.isShown }.map { it.text.toString() }
            assertEquals(listOf(title), labels.filter {
                it in setOf("Volver a intentar", "Vincular de nuevo", "Abrir Bluetooth")
            })
            assertTrue((if (check) "Vinculado · Cambiar móvil" else "Sin vincular · Cambiar móvil") in labels)
            home.press(title)
        }
        assertEquals(2, actions)
    }

    @Test fun failedLinkOffersWorkingRetryAndAssistanceActions() = withLauncher { _, home, _ ->
        var result = ""
        val pane = WirelessPanel(home, {}, {}, {}, {}, {}, { result = "retry" }, { result = "help" },
            { result = "other" }, { result = "usb" }, { result = "back" })
        pane.open()
        pane.progress(LinkState(PhoneItem("7A:03:22:11:AC:04", "Galaxy S24 Ultra", true),
            LinkStep.FAILED, detail = "Sin red", offerAssist = true))
        for ((title, event) in listOf("Volver a intentar" to "retry", "Completar desde el móvil" to "help",
            "Punto de acceso del móvil" to "other", "Por USB" to "usb", "Volver" to "back")) {
            home.press(title)
            assertEquals(event, result)
        }
    }

    @Suppress("DEPRECATION")
    private fun localRadio(owner: MainActivity) {
        shadowOf(requireNotNull(owner.getSystemService(BluetoothManager::class.java).adapter)).setEnabled(true)
        shadowOf(owner.getSystemService(android.location.LocationManager::class.java)).setLocationEnabled(true)
        owner.applicationContext.getSystemService(android.net.wifi.WifiManager::class.java).setWifiEnabled(true)
    }
}
