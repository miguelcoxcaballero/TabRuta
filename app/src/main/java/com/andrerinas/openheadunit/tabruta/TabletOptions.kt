package com.andrerinas.openheadunit.tabruta

import android.Manifest
import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings as AndroidSettings
import android.view.View
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.BuildConfig
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.connection.wifi.WifiLauncherMode
import com.andrerinas.openheadunit.utils.HeadUnitScreenConfig
import com.andrerinas.openheadunit.utils.ScreenOrientationPolicy
import com.andrerinas.openheadunit.utils.Settings
import com.andrerinas.openheadunit.utils.ScreenPower
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.radiobutton.MaterialRadioButton

/** Changes are saved immediately. The next projection negotiates picture and audio together. */
internal class TabletOptions(
    private val host: Fragment,
    private val home: TabletHome,
    private val refresh: () -> Unit,
    private val microphone: () -> Unit,
    private val server: () -> Unit,
    private val bluetooth: () -> Unit,
    private val stopWireless: () -> Unit,
) {
    private val ui = home.ui
    private val ctx get() = home.context
    private val app get() = App.provide(ctx)
    private val s get() = app.settings
    private var dialog: AlertDialog? = null
    private var tone: ToneGenerator? = null
    private val handler = Handler(Looper.getMainLooper())
    private val stopTone = Runnable { silence() }

    private fun LinearLayout.choices(items: List<String>, index: Int, save: (Int) -> Unit) {
        val group = RadioGroup(ctx).apply { orientation = RadioGroup.VERTICAL }
        for (text in items) {
            group.addView(MaterialRadioButton(ctx).apply {
                id = View.generateViewId()
                this.text = text
                textSize = 16f
                setTextColor(ui.textColor)
                minimumHeight = ui.dp(54)
                setPaddingRelative(ui.dp(12), ui.dp(6), ui.dp(10), ui.dp(6))
            }, RadioGroup.LayoutParams(FULL, WRAP))
        }
        group.check(group.getChildAt(index).id)
        group.setOnCheckedChangeListener { buttons, id ->
            val selected = buttons.indexOfChild(buttons.findViewById(id))
            if (selected in items.indices) {
                save(selected)
                refresh()
            }
        }
        addView(group, ui.lp())
    }

    private fun LinearLayout.toggle(copy: String, on: Boolean, change: (Boolean) -> Unit) {
        addView(MaterialSwitch(ctx).apply {
            text = copy
            textSize = 16f
            isChecked = on
            setTextColor(ui.textColor)
            switchPadding = ui.dp(20)
            minimumHeight = ui.dp(60)
            background = ui.ripple(radius = 10)
            setOnCheckedChangeListener { _, value ->
                change(value)
                refresh()
            }
        }, ui.lp())
    }

    private fun LinearLayout.breakLine() {
        addView(ui.divider(), ui.lp(FULL, 1).apply { topMargin = ui.dp(14); bottomMargin = ui.dp(8) })
    }

    private fun LinearLayout.reconnectHint() {
        if (app.commManager.isConnected) {
            addView(ui.note("Vuelve a iniciar Android Auto para aplicar los cambios."))
        }
    }

    private fun present(builder: MaterialAlertDialogBuilder) {
        dialog?.dismiss()
        dialog = builder.create().apply { show() }
    }

    fun power() {
        silence()
        val body = ui.page("Energía")
        val enabled = ChargeToConnect.enabled(ctx)
        val grant = ScreenPower.hasLockGrant(ctx)
        val status = when {
            !enabled -> "Desactivado"
            ChargeToConnect.phase.value == ChargePhase.GRACE -> "Se ha cortado la corriente · Entrando en reposo"
            ChargeToConnect.phase.value == ChargePhase.UNLOCK -> "Desbloquea la tablet para continuar"
            ChargeToConnect.phase.value == ChargePhase.PARKED -> "En reposo · Esperando corriente"
            ChargeToConnect.phase.value == ChargePhase.POWERED -> "Corriente conectada"
            else -> "Comprobando la corriente…"
        }
        val card = ui.vertical().apply {
            background = ui.rounded(if (enabled) ui.selected else ui.item, 24)
            setPadding(ui.dp(22), ui.dp(8), ui.dp(22), ui.dp(16))
            toggle("Charge to Connect", enabled) { on ->
                ChargeToConnect.setEnabled(ctx, on)
                power()
            }
            addView(ui.label(status, 15, if (enabled) ui.onSelected else ui.secondary, 500))
        }
        body.addView(card, ui.lp())
        body.addView(ui.section("Al encender el coche"))
        body.addView(ui.note("Verás un indicador sobre fondo negro hasta que aparezca Android Auto. Toca la pantalla para ver el progreso sin interrumpir la conexión."))
        when {
            TabletExecution.local(s) -> body.addView(ui.Action(R.drawable.ruta_tablet, "Proyección local",
                "Se intentará iniciar Android Auto en esta tablet. El servidor de la unidad principal debe seguir activo.",
                home.onExecution).view, ui.lp())
            WirelessSession.hasReturnTarget(ctx) -> body.addView(ui.note(
                "Se encenderá la pantalla y TabRuta intentará conectar el último móvil por Bluetooth y Wi-Fi."))
            ChargeToConnect.blocked(ctx) -> body.addView(ui.note(
                "Cuando vuelva la corriente, completa una primera conexión en Sin cables para que se recuerde el móvil."))
            else -> body.addView(ui.Action(R.drawable.ruta_bluetooth, "Configurar Sin cables",
                "Conecta el móvil una vez hasta ver Android Auto. TabRuta lo recordará para los próximos viajes.",
                bluetooth).view, ui.lp())
        }
        body.addView(ui.section("Al quitar el contacto"))
        body.addView(ui.note("Tras ${ChargePhase.GRACE_SECONDS} segundos sin corriente se cierran la proyección y el audio. TabRuta espera a que vuelva la corriente."))
        val lock = ui.Action(R.drawable.ruta_power_settings_new,
            if (grant) "Quitar permiso de bloqueo" else "Apagar la pantalla al aparcar",
            if (grant) "Bloqueo automático permitido. Si tienes PIN, Android lo pedirá al volver."
            else "Permite que TabRuta bloquee la tablet. Sin permiso se usará el tiempo de espera de Android.",
            ::screenPermission)
        body.addView(lock.view, ui.lp())
        body.breakLine()
        body.addView(ui.note("Usa una toma que se apague con el contacto. Deja TabRuta abierta al aparcar. Si pulsas Salir o reinicias la tablet, ábrela de nuevo."))
        home.showSection(Destination.POWER, body)
    }

    private fun screenPermission() {
        val admin = ScreenPower.adminComponent(ctx)
        if (ScreenPower.hasLockGrant(ctx)) {
            present(MaterialAlertDialogBuilder(ctx).setTitle("¿Quitar el permiso de bloqueo?")
                .setMessage("La conexión seguirá apagándose al quitar el contacto. Android controlará el tiempo de espera de la pantalla.")
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Quitar permiso") { _, _ ->
                    runCatching { ctx.getSystemService(DevicePolicyManager::class.java).removeActiveAdmin(admin) }
                        .onFailure { Toast.makeText(ctx, "Quita el permiso en Administradores del dispositivo.", Toast.LENGTH_LONG).show() }
                    home.postDelayed({ if (host.isAdded && home.destination == Destination.POWER) power() }, 500L)
                })
            return
        }
        val request = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
            .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin)
            .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                "Solo para bloquear la pantalla cuando Charge to Connect detecte que se ha cortado la corriente. Si usas PIN, Android lo pedirá al volver.")
        try {
            host.startActivity(request)
        } catch (_: RuntimeException) {
            info("Bloqueo no disponible", "Android apagará la pantalla según el tiempo de espera de la tablet.")
        }
    }

    fun screen() {
        silence()
        val bounds = TabletMetrics.windowBounds(host.requireActivity())
        val body = ui.page("Pantalla")
        val actual = if (app.commManager.isConnected) {
            " · Vídeo de ${HeadUnitScreenConfig.getNegotiatedWidth()} × ${HeadUnitScreenConfig.getNegotiatedHeight()} px"
        } else ""
        body.addView(ui.note("Ventana de ${bounds.width()} × ${bounds.height()} px$actual"))
        body.reconnectHint()
        body.addView(ui.section("Calidad de imagen"))
        body.choices(Picture.entries.map {
            it.title + if (it == Picture.ADAPTIVE) " · hasta 60 fps" else " · ${it.fps} fps"
        }, Picture.current(s).ordinal) { index ->
            val larger = s.dpiPixelDensity > 0
            Picture.entries[index].applyTo(s)
            setControlSize(larger)
        }
        body.addView(ui.note("Si se calienta el dispositivo, prueba 720p a 60 fps. El ritmo final depende de Android Auto y de la conexión."))
        body.toggle("Mostrar FPS", s.showPerformanceOverlay) { enabled ->
            if (enabled) s.overlayFields = setOf(com.andrerinas.openheadunit.view.PerformanceOverlayField.FPS)
            s.showPerformanceOverlay = enabled
        }
        body.addView(ui.note("Entrada es el vídeo que llega a la tablet. Salida es el que dibuja el decodificador. En una imagen fija pueden bajar los dos."))

        body.breakLine()
        body.addView(ui.section("Visualización"))
        body.toggle("Llenar la pantalla", s.videoFitMode == Settings.VideoFitMode.FILL) { fill ->
            s.videoFitMode = if (fill) Settings.VideoFitMode.FILL else Settings.VideoFitMode.CONTAIN
        }
        body.toggle("Remove Android Auto’s black borders", StreamBorders.enabled(ctx)) { enabled ->
            StreamBorders.setEnabled(ctx, enabled)
        }
        body.addView(ui.note("Busca el marco negro durante los primeros 30 segundos. Si aparece más tarde que el mapa, la imagen se amplía suavemente. Sin un borde claro, conserva el tamaño original."))
        body.toggle("Controles más grandes", s.dpiPixelDensity > 0, ::setControlSize)
        val orientation = ScreenOrientationPolicy.effective(
            s.screenOrientation, Build.VERSION.SDK_INT, ctx.resources.configuration.smallestScreenWidthDp,
            host.requireActivity().isInMultiWindowMode
        )
        if (orientation == Settings.ScreenOrientation.SYSTEM) {
            body.addView(ui.note("Android controla el giro de esta ventana. Coloca la tablet en horizontal y maximiza TabRuta para usar todo el panel."))
        } else {
            body.toggle("Girar 180°", s.screenOrientation == Settings.ScreenOrientation.LANDSCAPE_REVERSE) { flip ->
                s.screenOrientation = if (flip) Settings.ScreenOrientation.LANDSCAPE_REVERSE else Settings.ScreenOrientation.LANDSCAPE
                host.activity?.requestedOrientation = s.screenOrientation.androidOrientation
            }
        }
        home.showSection(Destination.DISPLAY, body)
    }

    private fun setControlSize(enlarged: Boolean) {
        s.dpiPixelDensity = if (!enlarged) 0 else when (Picture.current(s)) {
            Picture.COOL, Picture.SAFE -> 210
            Picture.BALANCED -> 265
            else -> 310
        }
    }

    fun audio() {
        silence()
        val body = ui.page("Audio y voz")
        body.reconnectHint()
        body.addView(ui.section("Salida de audio"))
        val source = if (TabletExecution.local(s)) "Dejar el audio en Android Auto" else "Dejar el audio en el teléfono"
        body.choices(listOf("Música y navegación en la tablet", "Solo indicaciones en la tablet", source),
            when { !s.enableAudioSink -> 2; s.mapsAudioOnly -> 1; else -> 0 }) { choice ->
            s.enableAudioSink = choice != 2
            s.mapsAudioOnly = choice == 1
        }
        val manager = ctx.getSystemService(AudioManager::class.java)
        val volume = manager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0
        val maximum = manager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 0
        body.addView(ui.row().apply {
            if (ui.compact || ui.largeText) orientation = LinearLayout.VERTICAL
            addView(ui.button("Probar sonido", R.drawable.ruta_play_arrow) { playTone() }, ui.lp(WRAP))
            addView(ui.label("Volumen multimedia · $volume de $maximum", 14, ui.secondary),
                ui.lp(WRAP).apply { marginStart = ui.dp(if (orientation == LinearLayout.VERTICAL) 0 else 20) })
        }, ui.lp().apply { topMargin = ui.dp(8) })
        body.breakLine()
        body.addView(ui.section("Micrófono"))
        val allowed = ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        body.toggle("Usar el micrófono para el asistente", s.useHeadUnitMicrophone && allowed) { on ->
            if (on && !allowed) microphone() else s.useHeadUnitMicrophone = on
        }
        body.toggle("Reducir eco y ruido", s.micEchoCanceler) { enabled ->
            s.micEchoCanceler = enabled
            s.micNoiseSuppressor = enabled
        }
        body.addView(ui.note(if (TabletExecution.local(s))
            "El tono usa la salida multimedia de esta tablet. Las llamadas y mensajes de otro móvil no se transfieren en la proyección local."
        else "El tono se reproduce en la salida multimedia de la tablet. Las llamadas dependen del manos libres Bluetooth del teléfono o del coche."))
        home.showSection(Destination.AUDIO, body)
    }

    private fun playTone() {
        silence()
        try {
            tone = ToneGenerator(AudioManager.STREAM_MUSIC, 55)
            if (tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 220) != true) showAudioError()
            handler.postDelayed(stopTone, 500)
        } catch (_: RuntimeException) {
            silence()
            showAudioError()
        }
    }

    private fun showAudioError() =
        Toast.makeText(ctx, "No se pudo reproducir el tono en esta salida.", Toast.LENGTH_SHORT).show()

    fun silence() {
        handler.removeCallbacks(stopTone)
        tone?.release()
        tone = null
    }

    fun destroy() {
        silence()
        dialog?.dismiss()
        dialog = null
    }

    fun help() {
        silence()
        val body = ui.page("Ayuda")
        fun row(icon: Int, title: String, copy: String, click: () -> Unit) {
            body.addView(ui.Action(icon, title, copy, click).view, ui.lp())
        }
        if (TabletExecution.local(s)) {
            body.addView(ui.section("Android Auto en esta tablet"))
            row(R.drawable.ruta_tablet, "Configurar la ejecución",
                "Comprueba la instalación, inicia el servidor de Android Auto o elige un móvil.", home.onExecution)
        } else {
            body.addView(ui.section("Conectar el teléfono"))
            row(R.drawable.ruta_usb, "Conectar por USB-C", "Cables de datos y permisos USB.") {
                info("Conectar por USB-C", "Usa un cable que transfiera datos. La tablet debe controlar la conexión USB. Si el teléfono carga la tablet, conecta un adaptador OTG en la tablet y otro cable de datos hacia el teléfono.\n\nEn Conexión, pulsa Por USB. Desbloquea el teléfono, elige Android Auto y concede acceso en los dos dispositivos.")
            }
            row(R.drawable.ruta_settings_bluetooth, "Vincular por Bluetooth",
                "Busca el móvil desde TabRuta. Deja abierto Bluetooth en el móvil.", bluetooth)
            row(R.drawable.ruta_tablet, "Ayudar a mi tablet",
                "En el móvil, identifica la red si la tablet no puede leer su dirección.") {
                host.startActivity(Intent(ctx, PhoneAssistActivity::class.java))
            }
            row(R.drawable.ruta_network_wifi, "Conectar por IP del móvil", "Usa el servidor de Android Auto en una red privada.") {
                present(MaterialAlertDialogBuilder(ctx).setTitle("Servidor del móvil")
                    .setMessage("Usa solo una red local de confianza. Conecta ambos dispositivos a ella o comparte la conexión del móvil.\n\nEn el móvil abre los ajustes de Android Auto, toca diez veces Versión y activa el servidor de la unidad principal en el menú ⋮.\n\nAñade la IP del teléfono y conéctate. Detén el servidor cuando termines.")
                    .setPositiveButton("Abrir lista") { _, _ -> server() }.setNegativeButton("Volver", null))
            }
            if (s.showsWifi() && s.wifiConnectionMode == WifiLauncherMode.NATIVE) {
                row(R.drawable.ruta_pause, "Pausar Wi-Fi", "Deja de buscar teléfonos sin apagar el Wi-Fi de la tablet.") {
                    stopWireless()
                    help()
                }
            }
        }
        body.breakLine()
        body.addView(ui.section("Esta tablet"))
        row(R.drawable.ruta_info, "Actualizaciones", "TabRuta ${BuildConfig.VERSION_NAME} · Buscar actualizaciones y elegir canal.") {
            TabletUpdates.settings(ctx)
        }
        row(R.drawable.ruta_troubleshoot, "Diagnóstico y permisos", "Comprueba la pantalla, la conexión y el audio.", ::diagnostics)
        if (!ui.drawer) row(R.drawable.ruta_info, "Acerca de TabRuta", "Versión, licencia y código fuente.", ::about)
        home.showSection(Destination.HELP, body)
    }

    private fun info(title: String, copy: String) = present(
        MaterialAlertDialogBuilder(ctx).setTitle(title).setMessage(copy).setPositiveButton("Entendido", null)
    )

    private fun diagnostics() {
        val pm = ctx.packageManager
        val mic = ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val near = TabletProfile.requiredRadioPermissions(Build.VERSION.SDK_INT).all {
            ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED
        }
        val screen = TabletMetrics.windowBounds(host.requireActivity())
        val audio = ctx.getSystemService(AudioManager::class.java)?.getDevices(AudioManager.GET_DEVICES_OUTPUTS).orEmpty()
        fun yes(value: Boolean) = if (value) "sí" else "no"
        val copy = listOf(
            "${Build.MODEL} · Android ${Build.VERSION.RELEASE}",
            "Ventana de ${screen.width()} × ${screen.height()} px",
            if (TabletExecution.local(s)) "Proyección local · " + AndroidAutoPackage.read(ctx).let { aa ->
                when (aa.state) {
                    AndroidAutoPackage.State.READY -> "Android Auto " + aa.version
                    AndroidAutoPackage.State.MISSING -> "Falta Android Auto"
                    AndroidAutoPackage.State.DISABLED -> "Android Auto desactivado"
                    AndroidAutoPackage.State.UNVERIFIED -> "Firma sin verificar"
                }
            } else "Conexión a un móvil",
            "USB host disponible · " + yes(pm.hasSystemFeature(PackageManager.FEATURE_USB_HOST)),
            "Wi-Fi Direct disponible · " + yes(pm.hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT)),
            "Permisos inalámbricos · " + yes(near),
            "Ubicación activada · " + yes(OwnWifiAddress.enabled(ctx)),
            "Permiso de ubicación precisa · " + yes(OwnWifiAddress.precise(ctx)),
            "Charge to Connect · " + yes(ChargeToConnect.enabled(ctx)),
            "Corriente conectada · " + (ChargeToConnect.plugged(ctx)?.let { yes(it) } ?: "sin datos"),
            "Permiso de bloqueo · " + yes(ScreenPower.hasLockGrant(ctx)),
            "Altavoz integrado · " + yes(audio.any { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }),
            "Permiso de micrófono · " + yes(mic),
            "Proyección conectada · " + yes(if (TabletExecution.local(s))
                TabletExecution.stage.value == TabletExecution.Stage.LIVE else app.commManager.isConnected),
            StreamBorders.diagnostics(ctx),
            ProjectionMeter.diagnostics() + if (TabletExecution.local(s)) {
                TabletExecution.problem?.let { "\nProyección local · " + it.title }.orEmpty()
            } else WirelessSession.diagnostics()
        ).joinToString("\n")
        present(MaterialAlertDialogBuilder(ctx).setTitle("Diagnóstico local").setMessage(copy)
            .setPositiveButton("Permisos") { _, _ ->
                host.startActivity(Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName)))
            }.setNegativeButton("Cerrar", null))
    }

    fun about() = present(MaterialAlertDialogBuilder(ctx).setTitle("TabRuta · ${BuildConfig.VERSION_NAME}")
        .setMessage("Receptor de Android Auto para tablets Android. Adaptación de Open Headunit 4.2.3 de André Rinas y sus colaboradores, basado en Headunit de Michael Reid.\n\nSoftware libre AGPL v3, sin garantía. Android Auto es una marca de Google LLC. Proyecto independiente sin afiliación con Google o Samsung.")
        .setPositiveButton("Código fuente") { _, _ ->
            val open = Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/miguelcoxcaballero/TabRuta"))
            runCatching { host.startActivity(open) }.onFailure { info("Código fuente", open.dataString.orEmpty()) }
        }
        .setNeutralButton("Licencia") { _, _ -> info("AGPL v3", ctx.assets.open("LICENSE").bufferedReader().use { it.readText() }) }
        .setNegativeButton("Cerrar", null))
}
