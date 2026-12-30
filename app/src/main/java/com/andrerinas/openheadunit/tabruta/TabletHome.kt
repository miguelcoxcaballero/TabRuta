package com.andrerinas.openheadunit.tabruta

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Space
import androidx.appcompat.view.ContextThemeWrapper
import androidx.core.view.ViewCompat
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.connection.wifi.WifiLauncherMode
import com.andrerinas.openheadunit.main.HomePrimaryPolicy
import com.andrerinas.openheadunit.main.HomePrimaryPolicy.Status
import com.andrerinas.openheadunit.utils.HeadUnitScreenConfig
import com.andrerinas.openheadunit.utils.Settings

internal enum class Destination(val label: String, val compactLabel: String, val icon: Int) {
    CONNECT("Conexión", "Conexión", R.drawable.ruta_devices),
    EXECUTION("Ejecución", "Modo", R.drawable.ruta_play_arrow),
    DISPLAY("Pantalla", "Pantalla", R.drawable.ruta_tablet),
    AUDIO("Audio y voz", "Audio", R.drawable.ruta_volume_up),
    POWER("Energía", "Carga", R.drawable.ruta_charge),
    HELP("Ayuda", "Ayuda", R.drawable.ruta_help),
}

/** A permanent navigation drawer on tablets, a rail in narrow windows and bottom navigation on phones. */
class TabletHome(ctx: Context) : FrameLayout(ContextThemeWrapper(ctx, R.style.Theme_TabRuta)) {
    var onUsb: () -> Unit = {}
    var onExecution: () -> Unit = {}
    var onLocal: () -> Unit = {}
    var onPhone: () -> Unit = {}
    var onWireless: () -> Unit = {}
    var onAssist: () -> Unit = {}
    var onSettings: () -> Unit = {}
    var onAudio: () -> Unit = {}
    var onHelp: () -> Unit = {}
    var onPower: () -> Unit = {}
    var onAbout: () -> Unit = {}
    var onExit: () -> Unit = {}
    var onCancel: () -> Unit = {}
    var onProject: () -> Unit = {}
    var onDisconnect: () -> Unit = {}
    var onStopRadio: () -> Unit = {}
    var onDestinationChanged: (Boolean) -> Unit = {}

    internal val ui = TabletDesign(context)
    internal var destination = Destination.CONNECT
        private set
    internal var showingWireless = false
        private set
    private var state = Status.READY
    private var parked = false
    private var local = false
    internal var localReady = false
    private var assist: View? = null
    private val navigation = mutableMapOf<Destination, (Boolean) -> Unit>()
    private val panel = FrameLayout(context)
    private val heading = ui.label("Conecta tu teléfono", if (ui.compact) 26 else 34, title = true).apply {
        gravity = Gravity.CENTER
        ViewCompat.setAccessibilityHeading(this, true)
    }
    private val caption = ui.label("", 16, ui.secondary).apply {
        gravity = Gravity.CENTER
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val progress = ProgressBar(context).apply { visibility = GONE }
    private val art = ImageView(context).apply {
        setImageResource(R.drawable.ruta_devices_art)
        scaleType = ImageView.ScaleType.FIT_CENTER
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val primary = ui.Action(R.drawable.ruta_usb, "Por USB", "Usa un cable USB-C de datos.") {
        if (parked) onPower() else when (state) {
            Status.ACTIVE_SESSION -> onProject()
            Status.CONNECTING, Status.SEARCHING, Status.RECONNECTING -> onCancel()
            else -> if (!local) onUsb()
                else if (TabletExecution.stage.value == TabletExecution.Stage.SETUP) onExecution()
                else onLocal()
        }
    }
    private val secondary = ui.Action(R.drawable.ruta_bluetooth, "Sin cables", "Usa Bluetooth y Wi-Fi Direct.") {
        when {
            state == Status.ACTIVE_SESSION -> onDisconnect()
            !local -> onWireless()
            TabletExecution.stage.value == TabletExecution.Stage.SETUP -> onPhone()
            else -> onExecution()
        }
    }
    private val divider = ui.divider()
    private val stop = ui.button("Pausar Wi-Fi", R.drawable.ruta_pause) { onStopRadio() }.apply { visibility = GONE }
    private val connection = connectionPage()

    init {
        setBackgroundColor(ui.background)
        panel.background = ui.rounded(ui.surface, if (ui.compact) 0 else 28)
        panel.clipToOutline = true
        val root = if (ui.compact) ui.vertical() else ui.row()
        if (ui.compact) {
            root.addView(brand(showExit = true), ui.lp(FULL, 62))
            root.addView(panel, ui.lp(FULL, 0, 1f))
            val bar = ui.row()
            for (page in Destination.entries) {
                bar.addView(navItem(page), ui.lp(0, WRAP, 1f))
            }
            root.addView(bar, ui.lp())
        } else {
            root.addView(sidebar(), ui.lp(ui.sideWidth, FULL))
            root.addView(panel, ui.lp(0, FULL, 1f).apply {
                topMargin = ui.dp(16)
                bottomMargin = ui.dp(16)
                marginEnd = ui.dp(16)
            })
        }
        addView(root, LayoutParams(FULL, FULL))
        showConnection()
    }

    private fun brand(showExit: Boolean): LinearLayout = with(ui) {
        row().apply {
            gravity = if (drawer || compact) Gravity.CENTER_VERTICAL else Gravity.CENTER
            setPadding(dp(if (compact) 18 else if (drawer) 14 else 0), 0, dp(if (compact) 8 else 0), 0)
            addView(image(R.drawable.ruta_mark, if (compact) 34 else 39, null))
            if (drawer || compact) addView(label("TabRuta", if (compact) 22 else 25, title = true),
                lp(0, WRAP, 1f).apply { marginStart = dp(12) })
            if (showExit) {
                addView(image(R.drawable.ruta_power_settings_new, 48).apply {
                    val inset = dp(12)
                    setPadding(inset, inset, inset, inset)
                    contentDescription = "Cerrar TabRuta"
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                    makeAction(this) { onExit() }
                })
            }
        }
    }

    private fun sidebar() = with(ui) {
        val content = vertical().apply {
            setPadding(dp(12), dp(12), dp(12), dp(18))
            addView(brand(false), lp(FULL, 82))
            addView(spacer(12))
            for (page in Destination.entries) {
                if (page == Destination.HELP && drawer) {
                    addView(divider(), lp(FULL, 1).apply { setMargins(dp(16), dp(14), dp(16), dp(14)) })
                }
                addView(navItem(page), lp())
            }
            if (drawer) addView(plainItem(R.drawable.ruta_info, "Acerca de TabRuta") { onAbout() }, lp())
            addView(spacer(22, 1f))
            addView(plainItem(R.drawable.ruta_power_settings_new, "Salir") { onExit() }.apply {
                contentDescription = "Cerrar TabRuta"
            }, lp())
        }
        scroll(content)
    }

    private fun plainItem(icon: Int, title: String, onClick: () -> Unit) = with(ui) {
        row().apply {
            minimumHeight = dp(56)
            setPadding(dp(16), dp(8), dp(12), dp(8))
            addView(image(icon, 24))
            if (drawer) addView(label(title, 15, secondary, 500), lp(0, WRAP, 1f).apply { marginStart = dp(16) })
            else gravity = Gravity.CENTER
            makeAction(this, 28, onClick)
        }
    }

    private fun navItem(page: Destination): View = with(ui) {
        val icon = image(page.icon, 24)
        val name = when {
            drawer || !compact && page == Destination.EXECUTION -> page.label
            compact && width < 400 && page == Destination.CONNECT -> "Inicio"
            else -> page.compactLabel
        }
        val label = label(name,
            if (drawer) 15 else 12, secondary, 500)
        val item = if (drawer) row() else vertical()
        item.minimumHeight = dp(if (drawer) 56 else 76)
        val indicator: View
        if (drawer) {
            item.setPadding(dp(16), dp(8), dp(12), dp(8))
            item.addView(icon)
            item.addView(label, lp(0, WRAP, 1f).apply { marginStart = dp(16) })
            indicator = item
        } else {
            item.gravity = Gravity.CENTER
            item.setPadding(0, dp(8), 0, dp(8))
            indicator = row().apply {
                gravity = Gravity.CENTER
                addView(icon)
            }
            item.addView(indicator, lp(if (compact) minOf(62, width / Destination.entries.size - 4) else 62, 33))
            label.gravity = Gravity.CENTER
            item.addView(label, lp(FULL, WRAP).apply { topMargin = dp(5) })
        }
        makeAction(item, 28) { navigate(page) }
        item.contentDescription = page.label
        navigation[page] = { active ->
            val color = if (active) onSelected else secondary
            val fill = if (active) selected else Color.TRANSPARENT
            icon.setColorFilter(color)
            label.setTextColor(if (active && !drawer) textColor else color)
            indicator.background = if (drawer) ripple(fill, 28) else rounded(fill, 18)
            item.isSelected = active
        }
        item
    }

    internal fun navigate(page: Destination) {
        when (page) {
            Destination.CONNECT -> showConnection()
            Destination.EXECUTION -> onExecution()
            Destination.DISPLAY -> onSettings()
            Destination.AUDIO -> onAudio()
            Destination.POWER -> onPower()
            Destination.HELP -> onHelp()
        }
    }

    private fun connectionPage(): ScrollView = with(ui) {
        val short = height < 650 || compact
        val content = vertical().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            val pad = dp(if (compact) 18 else 28)
            setPadding(pad, dp(if (short) 16 else 30), pad, dp(22))
            addView(spacer(4, 1f))
            addView(art, lp(FULL, if (short) 100 else 162))
            addView(progress, lp(54, 54))
            addView(heading, lp().apply { topMargin = dp(if (short) 16 else 26) })
            addView(caption, lp().apply { topMargin = dp(10) })
            val group = vertical().apply {
                background = rounded(item, 24)
                clipToOutline = true
                addView(primary.view, lp())
                addView(divider, lp(FULL, 1).apply {
                    marginStart = dp(if (compact) 58 else 68)
                    marginEnd = dp(20)
                })
                addView(this@TabletHome.secondary.view, lp())
            }
            addView(group, lp(if (paneWidth >= 712) 608 else FULL).apply {
                topMargin = dp(if (short) 24 else 36)
            })
            addView(stop, lp(WRAP).apply { topMargin = dp(16) })
            if (context.resources.configuration.smallestScreenWidthDp in 1..599) {
                addView(button("Ayudar a mi tablet", R.drawable.ruta_tablet) { onAssist() }.also { assist = it },
                    lp(WRAP).apply { topMargin = dp(12) })
            }
            addView(spacer(28, 1.3f))
            val safety = row().apply {
                gravity = Gravity.CENTER
                addView(image(R.drawable.ruta_directions_car, 19))
                addView(label("Configura la conexión con el vehículo parado.", 14, secondary),
                    lp(WRAP).apply { marginStart = dp(9) })
            }
            addView(safety, lp())
        }
        scroll(content)
    }

    internal fun showSection(page: Destination, content: LinearLayout) = show(page, ui.scroll(content))
    internal fun showWireless(content: LinearLayout) = show(Destination.CONNECT, ui.scroll(content), true)
    fun showConnection() = show(Destination.CONNECT, connection)

    /** The decoder is starting behind this page. Keep its surface alive until the first frame. */
    internal fun showStarting() {
        heading.text = "Conectando…"
        caption.text = "Preparando la imagen de Android Auto…"
        progress.visibility = VISIBLE
        art.visibility = GONE
        divider.visibility = GONE
        secondary.view.visibility = GONE
        stop.visibility = GONE
        primary.set(R.drawable.ruta_devices, "Ver conexión", "Abre los detalles de la conexión en TabRuta.")
    }

    private fun show(page: Destination, view: View, pairing: Boolean = false) {
        showingWireless = pairing
        destination = page
        panel.removeAllViews()
        panel.addView(view, LayoutParams(FULL, FULL))
        for ((key, render) in navigation) render(key == page)
        ViewCompat.setAccessibilityPaneTitle(panel, if (pairing) "Conexión inalámbrica" else page.label)
        onDestinationChanged(pairing || page != Destination.CONNECT)
    }

    fun update(decision: HomePrimaryPolicy.Decision, found: Boolean, s: Settings) {
        parked = ChargeToConnect.blocked(context)
        val native = TabletExecution.local(s)
        if (local != native) {
            local = native
            assist?.visibility = if (local) GONE else VISIBLE
            art.setImageResource(if (local) R.drawable.ruta_tablet else R.drawable.ruta_devices_art)
            if (local) art.setColorFilter(ui.blue) else art.clearColorFilter()
            val inset = if (local) ui.dp(14) else 0
            art.setPadding(inset, inset, inset, inset)
        }
        if (parked) {
            val locked = ChargeToConnect.phase.value == ChargePhase.UNLOCK
            heading.text = if (locked) "Desbloquea la tablet" else "Esperando corriente"
            caption.text = when {
                locked -> "Desbloquea la tablet para continuar."
                local -> "Al encender el coche se intentará iniciar Android Auto en la tablet."
                WirelessSession.hasReturnTarget(context) -> "Al encender el coche, TabRuta volverá a buscar tu móvil."
                else -> "Conecta el cargador para iniciar Android Auto."
            }
            progress.visibility = GONE
            art.visibility = VISIBLE
            divider.visibility = GONE
            secondary.view.visibility = GONE
            stop.visibility = GONE
            primary.set(R.drawable.ruta_charge, "Charge to Connect", "Abre Energía para usar la tablet sin corriente.")
            return
        }
        if (local) return localConnection()
        state = decision.status
        val live = state == Status.ACTIVE_SESSION
        val waking = ChargeLaunch.details && WirelessSession.hasReturnTarget(context) && !live &&
            WirelessSession.state.value.step != LinkStep.FAILED
        val busy = state in setOf(Status.CONNECTING, Status.RECONNECTING, Status.SEARCHING)
        val wireless = s.showsWifi() && s.wifiConnectionMode == WifiLauncherMode.NATIVE
        val medium = if (decision.primary == HomePrimaryPolicy.Connection.USB) "USB" else "Wi-Fi"
        heading.text = when {
            ChargeToConnect.phase.value == ChargePhase.GRACE -> "Se ha cortado la corriente"
            live -> "Teléfono conectado"
            busy || waking -> "Conectando…"
            found -> "Teléfono detectado"
            else -> "Conecta tu teléfono"
        }
        caption.text = when {
            ChargeToConnect.phase.value == ChargePhase.GRACE -> "En ${ChargePhase.GRACE_SECONDS} segundos se cerrará Android Auto. Puedes cancelarlo en Energía."
            live -> "Android Auto por $medium · ${HeadUnitScreenConfig.getNegotiatedWidth()} × ${HeadUnitScreenConfig.getNegotiatedHeight()} px"
            busy -> decision.stage?.let { context.getString(it.label) } ?: "Acepta la conexión en el teléfono."
            waking -> "Esperando la respuesta de Android Auto."
            found -> "Selecciona Por USB y concede acceso en los dos dispositivos."
            wireless -> "Pulsa Sin cables para elegir tu móvil o vincular uno nuevo."
            else -> "Elige cómo quieres usar Android Auto en esta tablet."
        }
        art.visibility = if (busy || waking) GONE else VISIBLE
        progress.visibility = if (busy || waking) VISIBLE else GONE
        divider.visibility = if (busy && !wireless) GONE else VISIBLE
        secondary.view.visibility = if (busy && !wireless) GONE else VISIBLE
        when {
            live -> primary.set(R.drawable.ruta_devices, "Volver a Android Auto", "Continúa en la pantalla de proyección.")
            busy -> primary.set(R.drawable.ruta_pause, "Cancelar", "Detén este intento de conexión.", ui.error, false)
            else -> primary.set(R.drawable.ruta_usb, "Por USB", "Usa un cable USB-C de datos.")
        }
        if (live) secondary.set(R.drawable.ruta_power_settings_new, "Desconectar",
            "Finaliza la proyección y el audio.", ui.error, false)
        else secondary.set(R.drawable.ruta_bluetooth, "Sin cables", "Busca tu móvil y conéctalo por Bluetooth y Wi-Fi.")
        stop.visibility = if (wireless && !live && !busy) VISIBLE else GONE
    }

    private fun localConnection() {
        val stage = TabletExecution.stage.value
        val live = stage == TabletExecution.Stage.LIVE
        val busy = TabletExecution.connecting
        val setup = stage == TabletExecution.Stage.SETUP
        val grace = ChargeToConnect.phase.value == ChargePhase.GRACE
        state = when {
            live -> Status.ACTIVE_SESSION
            busy -> Status.CONNECTING
            else -> Status.READY
        }
        heading.text = when {
            grace -> "Se ha cortado la corriente"
            busy -> "Iniciando Android Auto…"
            setup -> TabletExecution.problem?.title ?: "Proyección local no disponible"
            else -> "Android Auto en esta tablet"
        }
        caption.text = when {
            grace -> "En ${ChargePhase.GRACE_SECONDS} segundos se cerrará la proyección."
            live -> "Proyección local · ${HeadUnitScreenConfig.getNegotiatedWidth()} × ${HeadUnitScreenConfig.getNegotiatedHeight()} px"
            busy -> "Esperando la respuesta del servidor de la tablet."
            !localReady -> "Configura Android Auto en esta tablet para usarlo sin móvil."
            setup -> TabletExecution.problem?.explanation ?: "Revisa la configuración de Android Auto."
            else -> "Si el servidor de Android Auto está activo, su imagen aparecerá en TabRuta."
        }
        art.visibility = if (busy) GONE else VISIBLE
        progress.visibility = if (busy) VISIBLE else GONE
        stop.visibility = GONE
        divider.visibility = if (busy) GONE else VISIBLE
        secondary.view.visibility = divider.visibility
        when {
            live -> primary.set(R.drawable.ruta_devices, "Volver a Android Auto", "Continúa en la pantalla de proyección.")
            busy -> primary.set(R.drawable.ruta_pause, "Cancelar", "Detén el inicio de Android Auto.", ui.error, false)
            !localReady -> primary.set(R.drawable.ruta_tablet, "Configurar Android Auto", "Comprueba la aplicación de Google.")
            setup -> primary.set(R.drawable.ruta_tablet, "Ver opciones", "Consulta el diagnóstico y la configuración local.")
            else -> primary.set(R.drawable.ruta_play_arrow, "Conectar en esta tablet",
                "Usa el servidor de esta tablet.")
        }
        if (live) secondary.set(R.drawable.ruta_power_settings_new, "Desconectar", "Finaliza la proyección y el audio.", ui.error, false)
        else if (setup) secondary.set(R.drawable.ruta_bluetooth, "Usar mi móvil", "Vuelve a Bluetooth y Wi-Fi o USB sin borrar vínculos.")
        else secondary.set(R.drawable.ruta_devices, "Cambiar ejecución", "Consulta los pasos de inicio o usa un móvil.")
    }
}
