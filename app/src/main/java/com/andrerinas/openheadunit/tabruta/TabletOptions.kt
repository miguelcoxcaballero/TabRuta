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
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.BuildConfig
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.utils.HeadUnitScreenConfig
import com.andrerinas.openheadunit.utils.ScreenOrientationPolicy
import com.andrerinas.openheadunit.utils.Settings
import com.andrerinas.openheadunit.utils.ScreenPower
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch

/** Changes are saved immediately. The next projection negotiates picture and audio together. */
internal class TabletOptions(
    private val host: Fragment,
    private val home: TabletHome,
    private val refresh: () -> Unit,
    private val microphone: () -> Unit,
    private val server: () -> Unit,
    private val bluetooth: () -> Unit,
    private val hotspot: () -> Unit,
) {
    private val ui = home.ui
    private val ctx get() = home.context
    private val app get() = App.provide(ctx)
    private val s get() = app.settings
    private var dialog: AlertDialog? = null
    private var tone: ToneGenerator? = null
    private val handler = Handler(Looper.getMainLooper())
    private val stopTone = Runnable { silence() }

    private fun pick(icon: Int, title: String, items: List<String>, index: Int, save: (Int) -> Unit): View {
        var current = index
        lateinit var action: TabletDesign.Action
        action = ui.Action(icon, title, items[current]) {
            present(MaterialAlertDialogBuilder(ctx).setTitle(title)
                .setSingleChoiceItems(items.toTypedArray(), current) { alert, choice ->
                    if (choice != current) {
                        current = choice
                        save(choice)
                        action.detail(items[choice])
                        refresh()
                    }
                    alert.dismiss()
                }
                .setNegativeButton("Cancelar", null))
        }
        return action.view
    }

    private fun toggle(copy: String, on: Boolean, change: (Boolean) -> Unit) = MaterialSwitch(ctx).apply {
        text = copy
        textSize = 17f
        isChecked = on
        setTextColor(ui.textColor)
        switchPadding = ui.dp(16)
        minimumHeight = ui.dp(60)
        val inset = ui.dp(if (ui.compact) 16 else 20)
        setPaddingRelative(inset, ui.dp(9), inset, ui.dp(9))
        background = ui.ripple(radius = 10)
        setOnCheckedChangeListener { _, value ->
            change(value)
            refresh()
        }
    }

    private fun LinearLayout.reconnectHint() {
        if (app.commManager.isConnected) addView(ui.note("Los cambios se aplican al volver a conectar."))
    }

    private fun present(builder: MaterialAlertDialogBuilder) {
        dialog?.dismiss()
        dialog = builder.create().apply { show() }
    }

    fun power(): Unit = with(ui) {
        silence()
        val body = page("Energía")
        val enabled = ChargeToConnect.enabled(ctx)
        val grant = ScreenPower.hasLockGrant(ctx)
        val status = when {
            !enabled -> "Inicia Android Auto al recibir corriente."
            ChargeToConnect.phase.value == ChargePhase.GRACE -> "Entrando en reposo…"
            ChargeToConnect.phase.value == ChargePhase.UNLOCK -> "Desbloquea la tablet para continuar"
            ChargeToConnect.phase.value == ChargePhase.PARKED -> "En reposo · Esperando corriente"
            ChargeToConnect.phase.value == ChargePhase.POWERED -> "Corriente conectada"
            else -> "Comprobando la corriente…"
        }
        body.addView(vertical().apply {
            background = rounded(if (enabled) selected else item, 20)
            addView(toggle("Conectar al cargar", enabled) { on ->
                ChargeToConnect.setEnabled(ctx, on)
                power()
            }, lp())
            addView(label(status, 15, if (enabled) onSelected else secondary).apply {
                setPadding(dp(20), 0, dp(20), dp(18))
            }, lp())
        }, lp().apply { topMargin = dp(16) })
        body.addView(section("Al encender el coche"))
        val target = when {
            TabletExecution.local(s) -> Action(R.drawable.ruta_tablet, "Proyección local",
                if (ServerControl.ready(ctx)) "Servidor automático activado" else "Configurar el servidor de Android Auto",
                home.onExecution).view
            WirelessSession.hasReturnTarget(ctx) -> Action(R.drawable.ruta_phone, "Último móvil conectado",
                "Bluetooth y Wi-Fi") { home.showConnection() }.view
            ChargeToConnect.blocked(ctx) -> note("Al volver la corriente, vincula el móvil en Sin cables.")
            else -> Action(R.drawable.ruta_bluetooth, "Configurar Sin cables",
                "Conecta el móvil una vez para recordarlo", bluetooth).view
        }
        if (target is android.widget.TextView) body.addView(target, lp()) else body.addView(group(target), lp())
        body.addView(section("Al aparcar"))
        val lock = Action(R.drawable.ruta_power_settings_new,
            if (grant) "Quitar permiso de bloqueo" else "Apagar la pantalla al aparcar",
            if (grant) "Bloqueo automático activado" else "Requiere permiso para bloquear la tablet", ::screenPermission)
        body.addView(group(lock.view), lp())
        body.addView(note("Tras ${ChargePhase.GRACE_SECONDS} segundos sin corriente se cierran Android Auto y el audio."),
            lp().apply { topMargin = dp(9) })
        body.addView(textButton("Cómo funciona") {
            info("Conectar al cargar", "Usa una toma que se apague con el contacto y deja TabRuta abierta. Tras salir o reiniciar, ábrela de nuevo.\n\n" +
                "Al recibir corriente, toca el fondo negro para ver el progreso sin interrumpir la conexión.\n\n" +
                "Con «Servidor automático», la pantalla espera unos segundos a que Android Auto pare el servidor.\n\n" +
                "Sin permiso de bloqueo, Android decide cuándo apagar la pantalla. Si usas un PIN, tendrás que desbloquear la tablet.")
        }, lp(WRAP))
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
                "Solo para bloquear la pantalla al cortar la corriente. Si usas PIN, Android lo pedirá al volver.")
        try {
            host.startActivity(request)
        } catch (_: RuntimeException) {
            info("Bloqueo no disponible", "Android apagará la pantalla según el tiempo de espera de la tablet.")
        }
    }

    fun screen(): Unit = with(ui) {
        silence()
        val body = page("Pantalla")
        body.reconnectHint()
        body.addView(section("Vídeo"))
        val quality = pick(R.drawable.ruta_quality, "Calidad de imagen", Picture.entries.map {
            it.title + if (it == Picture.ADAPTIVE) " · hasta 60 fps" else " · ${it.fps} fps"
        }, Picture.current(s).ordinal) { index ->
            val larger = s.dpiPixelDensity > 0
            Picture.entries[index].applyTo(s)
            setControlSize(larger)
        }
        body.addView(group(quality, toggle("Mostrar FPS", s.showPerformanceOverlay) { enabled ->
            if (enabled) s.overlayFields = setOf(com.andrerinas.openheadunit.view.PerformanceOverlayField.FPS)
            s.showPerformanceOverlay = enabled
        }), lp())
        body.addView(section("Ajuste de imagen"))
        body.addView(group(
            toggle("Llenar la pantalla", s.videoFitMode == Settings.VideoFitMode.FILL) { fill ->
                s.videoFitMode = if (fill) Settings.VideoFitMode.FILL else Settings.VideoFitMode.CONTAIN
            },
            toggle("Quitar bordes negros", StreamBorders.enabled(ctx)) { StreamBorders.setEnabled(ctx, it) },
        ), lp())
        body.addView(section("Controles y orientación"))
        val controls = toggle("Controles más grandes", s.dpiPixelDensity > 0, ::setControlSize)
        val orientation = ScreenOrientationPolicy.effective(
            s.screenOrientation, Build.VERSION.SDK_INT, ctx.resources.configuration.smallestScreenWidthDp,
            host.requireActivity().isInMultiWindowMode
        )
        if (orientation == Settings.ScreenOrientation.SYSTEM) {
            body.addView(group(controls), lp())
            body.addView(note("Android controla el giro de esta ventana."), lp().apply { topMargin = dp(8) })
        } else {
            body.addView(group(controls, toggle("Girar 180°", s.screenOrientation == Settings.ScreenOrientation.LANDSCAPE_REVERSE) { flip ->
                s.screenOrientation = if (flip) Settings.ScreenOrientation.LANDSCAPE_REVERSE else Settings.ScreenOrientation.LANDSCAPE
                host.activity?.requestedOrientation = s.screenOrientation.androidOrientation
            }), lp())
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

    fun audio(): Unit = with(ui) {
        silence()
        val body = page("Audio y voz")
        body.reconnectHint()
        body.addView(section("Sonido"))
        val source = if (TabletExecution.local(s)) "Dejar el audio en Android Auto" else "Dejar el audio en el teléfono"
        val output = pick(R.drawable.ruta_volume_up, "Salida de audio",
            listOf("Música y navegación en la tablet", "Solo indicaciones en la tablet", source),
            when { !s.enableAudioSink -> 2; s.mapsAudioOnly -> 1; else -> 0 }) { choice ->
            s.enableAudioSink = choice != 2
            s.mapsAudioOnly = choice == 1
        }
        val manager = ctx.getSystemService(AudioManager::class.java)
        val volume = manager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0
        val maximum = manager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 0
        val test = Action(R.drawable.ruta_play_arrow, "Probar sonido", "Volumen multimedia · $volume de $maximum", ::playTone)
        body.addView(group(output, test.view, inset = 62), lp())
        body.addView(section("Micrófono"))
        val allowed = ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        body.addView(group(
            toggle("Usar el micrófono para el asistente", s.useHeadUnitMicrophone && allowed) { on ->
                if (on && !allowed) microphone() else s.useHeadUnitMicrophone = on
            },
            toggle("Reducir eco y ruido", s.micEchoCanceler) { enabled ->
                s.micEchoCanceler = enabled
                s.micNoiseSuppressor = enabled
            }
        ), lp())
        body.addView(note(if (TabletExecution.local(s)) "Las llamadas del móvil no se transfieren a esta tablet."
            else "Las llamadas usan el manos libres del móvil o del coche."), lp().apply { topMargin = dp(10) })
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

    fun connections() = with(ui) {
        if (TabletExecution.local(s)) return@with
        val choices = vertical().apply {
            setPadding(dp(8), dp(12), dp(8), 0)
        }
        fun option(icon: Int, title: String, action: () -> Unit) = Action(icon, title, "") {
            dialog?.dismiss()
            action()
        }.view
        val rows = mutableListOf(
            option(R.drawable.ruta_phone, "Elegir otro móvil", home.onAnotherPhone),
            option(R.drawable.ruta_hotspot, "Punto de acceso del móvil", hotspot),
            option(R.drawable.ruta_server, "Conectar por IP del móvil") {
                present(MaterialAlertDialogBuilder(ctx).setTitle("Servidor del móvil")
                    .setMessage("Conecta los dos dispositivos a la misma red privada.\n\n" +
                        "En Android Auto del móvil, toca diez veces «Versión» y abre ⋮ → Iniciar servidor de la unidad principal.\n\n" +
                        "Añade la IP del móvil y detén el servidor al terminar. «Sin cables» funciona con el servidor apagado.")
                    .setPositiveButton("Abrir lista") { _, _ -> server() }.setNegativeButton("Volver", null))
            }
        )
        if (ctx.resources.configuration.smallestScreenWidthDp !in 1..599)
            rows.add(option(R.drawable.ruta_tablet, "Ayudar a mi tablet", home.onAssist))
        choices.addView(group(*rows.toTypedArray(), inset = 60), lp())
        present(MaterialAlertDialogBuilder(ctx).setTitle("Otras conexiones").setView(scroll(choices))
            .setNegativeButton("Cerrar", null))
    }

    fun help() = with(ui) {
        silence()
        val body = page(if (drawer) "Ayuda" else "Más")
        fun action(icon: Int, title: String, click: () -> Unit) = Action(icon, title, "", click).view
        if (!drawer) {
            body.addView(group(
                action(R.drawable.ruta_update, "Actualizaciones", home.onUpdates),
                action(R.drawable.ruta_info, "Acerca de TabRuta", ::about), inset = 62
            ), lp().apply { topMargin = dp(16) })
        }
        body.addView(section("Solución de problemas"))
        body.addView(group(action(R.drawable.ruta_troubleshoot, "Diagnóstico y permisos", ::diagnostics)), lp())
        body.addView(section("Guías"))
        body.addView(group(
            action(R.drawable.ruta_bluetooth, "Conexión inalámbrica") {
                info("Conexión inalámbrica", "Activa Bluetooth y Wi-Fi en los dos dispositivos. Abre los ajustes de Bluetooth del móvil y selecciona Sin cables en TabRuta.\n\n" +
                    "Elige tu móvil y confirma el código en los dos. La indicación de llamadas solo confirma el manos libres. Android Auto necesita también la red Wi-Fi.")
            },
            action(R.drawable.ruta_usb, "Conexión por USB") {
                info("Conexión por USB", "Usa un cable de datos con la tablet como anfitrión. Si el móvil carga la tablet, conecta un adaptador OTG a la tablet.\n\n" +
                    "Pulsa Por USB, desbloquea el móvil y acepta los avisos en ambos dispositivos.")
            },
            action(R.drawable.ruta_tablet, "Proyección local") {
                info("Proyección local", "En Conexión → Esta tablet, activa las opciones de desarrollador de Android Auto y elige Servidor automático para iniciarlo y pararlo al proyectar. Requiere Accesibilidad y la pantalla desbloqueada. Algunas tablets necesitan Android Auto de fábrica.")
            },
            action(R.drawable.ruta_quality, "Calidad y bordes de la imagen") {
                info("Calidad y bordes de la imagen", "Si el móvil se calienta, prueba 720p. Los FPS de entrada indican lo que envía el móvil y los de salida lo que dibuja la tablet.\n\n" +
                    "Quitar bordes negros mide el marco al conectar y aplica el mismo recorte en los cuatro lados. Si falta margen, conserva la imagen completa.")
            }, inset = 62
        ), lp())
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
            "Ventana de ${screen.width()} × ${screen.height()} px" + if (app.commManager.isConnected)
                " · Vídeo de ${HeadUnitScreenConfig.getNegotiatedWidth()} × ${HeadUnitScreenConfig.getNegotiatedHeight()} px" else "",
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
            "Conectar al cargar · " + yes(ChargeToConnect.enabled(ctx)),
            "Corriente conectada · " + (ChargeToConnect.plugged(ctx)?.let { yes(it) } ?: "sin datos"),
            "Permiso de bloqueo · " + yes(ScreenPower.hasLockGrant(ctx)),
            "Altavoz integrado · " + yes(audio.any { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }),
            "Permiso de micrófono · " + yes(mic),
            "Proyección conectada · " + yes(if (TabletExecution.local(s))
                TabletExecution.stage.value == TabletExecution.Stage.LIVE else app.commManager.isConnected),
            StreamBorders.diagnostics(ctx),
            ProjectionMeter.diagnostics() + if (TabletExecution.local(s)) {
                "\nServidor automático · " + when {
                    ServerControl.stopping -> "apagando"
                    !ServerControl.enabled(ctx) -> "desactivado"
                    !ServerControl.ready(ctx) -> "falta Accesibilidad"
                    ServerControl.owned(ctx) -> "apagado pendiente"
                    else -> "activado"
                } + TabletExecution.problem?.let { "\nProyección local · " + it.title }.orEmpty()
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
