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
import androidx.appcompat.view.ContextThemeWrapper
import androidx.core.view.ViewCompat
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.connection.wifi.WifiLauncherMode
import com.andrerinas.openheadunit.main.HomePrimaryPolicy
import com.andrerinas.openheadunit.main.HomePrimaryPolicy.Status
import com.andrerinas.openheadunit.utils.Settings

internal enum class Destination(val label: String, val compactLabel: String, val icon: Int) {
    CONNECT("Conexión", "Inicio", R.drawable.ruta_devices),
    EXECUTION("Proyección local", "Tablet", R.drawable.ruta_tablet),
    DISPLAY("Pantalla", "Pantalla", R.drawable.ruta_tablet),
    AUDIO("Audio y voz", "Audio", R.drawable.ruta_volume_up),
    POWER("Energía", "Carga", R.drawable.ruta_charge),
    HELP("Ayuda", "Más", R.drawable.ruta_help);

    companion object {
        // Local setup is a child of Connection, not a second connection tab.
        val tabs = listOf(CONNECT, DISPLAY, AUDIO, POWER, HELP)
    }
}

/** A permanent navigation drawer on tablets, a rail in narrow windows and bottom navigation on phones. */
class TabletHome(ctx: Context) : FrameLayout(ContextThemeWrapper(ctx, R.style.Theme_TabRuta)) {
    var onUsb: () -> Unit = {}
    var onExecution: () -> Unit = {}
    var onLocal: () -> Unit = {}
    var onTablet: () -> Unit = {}
    var onOtherConnections: () -> Unit = {}
    var onAnotherPhone: () -> Unit = {}
    var onUpdates: () -> Unit = {}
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
    private var usbFirst = false
    private var preparingVideo = false
    private val source = SourceSelector(ui) { if (it) onTablet() else onPhone() }
    private val navigation = mutableMapOf<Destination, (Boolean) -> Unit>()
    private val panel = FrameLayout(context)
    private val heading = ui.label("Conecta tu móvil", if (ui.compact) 25 else 33, title = true).apply {
        gravity = Gravity.CENTER
        ViewCompat.setAccessibilityHeading(this, true)
    }
    private val caption = ui.label("", 16, ui.secondary).apply {
        visibility = GONE
        gravity = Gravity.CENTER
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val progress = ProgressBar(context).apply { visibility = GONE }
    private val art = ImageView(context).apply {
        setImageResource(R.drawable.ruta_devices_art)
        scaleType = ImageView.ScaleType.FIT_CENTER
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val primary = ui.Action(R.drawable.ruta_bluetooth, "Sin cables", "Bluetooth y Wi-Fi") {
        if (parked) onPower() else when (state) {
            Status.ACTIVE_SESSION -> onProject()
            Status.CONNECTING, Status.SEARCHING, Status.RECONNECTING -> onCancel()
            else -> when {
                preparingVideo -> onUsb()
                !local -> if (usbFirst) onUsb() else onWireless()
                !localReady || TabletExecution.stage.value == TabletExecution.Stage.SETUP -> onExecution()
                else -> onLocal()
            }
        }
    }
    private val secondary = ui.Action(R.drawable.ruta_usb, "Por USB", "Cable de datos") {
        when {
            state == Status.ACTIVE_SESSION -> onDisconnect()
            !local -> if (usbFirst) onWireless() else onUsb()
            TabletExecution.stage.value == TabletExecution.Stage.SETUP -> onPhone()
            else -> onExecution()
        }
    }
    private val other = ui.textButton("Otras conexiones") { onOtherConnections() }
    private val another = ui.textButton("Cambiar de móvil") { onAnotherPhone() }.apply { visibility = GONE }
    private val stop = ui.textButton("Pausar búsqueda") { onStopRadio() }.apply { visibility = GONE }
    private val assist = if (context.resources.configuration.smallestScreenWidthDp in 1..599)
        ui.textButton("Ayudar a mi tablet") { onAssist() } else null
    private val connection = connectionPage()

    init {
        setBackgroundColor(ui.background)
        val workspace = ui.vertical().apply {
            background = ui.rounded(ui.surface, if (ui.compact) 0 else 28)
            clipToOutline = true
            addView(source.view, ui.lp())
            addView(panel, ui.lp(FULL, 0, 1f))
        }
        val root = if (ui.compact) ui.vertical() else ui.row()
        if (ui.compact) {
            root.addView(brand(showExit = true), ui.lp(FULL, 56))
            root.addView(workspace, ui.lp(FULL, 0, 1f))
            val bar = ui.row()
            for (page in Destination.tabs) {
                bar.addView(navItem(page), ui.lp(0, WRAP, 1f))
            }
            root.addView(bar, ui.lp())
        } else {
            root.addView(sidebar(), ui.lp(ui.sideWidth, FULL))
            root.addView(workspace, ui.lp(0, FULL, 1f).apply {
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
            addView(brand(false), lp(FULL, if (drawer) 76 else 64))
            addView(spacer(10))
            fun separator() {
                addView(divider(), lp(FULL, 1).apply { setMargins(dp(16), dp(14), dp(16), dp(14)) })
            }
            addView(navItem(Destination.CONNECT), lp())
            if (drawer) addView(label("Ajustes", 13, secondary, 500).apply {
                ViewCompat.setAccessibilityHeading(this, true)
                setPadding(dp(18), dp(22), dp(12), dp(8))
            }) else separator()
            for (page in listOf(Destination.DISPLAY, Destination.AUDIO, Destination.POWER))
                addView(navItem(page), lp())
            separator()
            if (drawer) addView(plainItem(R.drawable.ruta_update, "Actualizaciones") { onUpdates() }, lp())
            addView(navItem(Destination.HELP), lp())
            if (drawer) addView(plainItem(R.drawable.ruta_info, "Acerca de TabRuta") { onAbout() }, lp())
            addView(spacer(18, 1f))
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
            contentDescription = title
            makeAction(this, 28, onClick)
        }
    }

    private fun navItem(page: Destination): View = with(ui) {
        val more = !drawer && page == Destination.HELP
        val icon = image(if (more) R.drawable.ruta_more else page.icon, 24)
        val name = if (drawer) page.label else page.compactLabel
        val label = label(name,
            if (drawer) 15 else 12, secondary, 500)
        val item = if (drawer) row() else vertical()
        item.minimumHeight = dp(if (drawer) 56 else 72)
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
            item.addView(indicator, lp(if (compact) minOf(62, width / Destination.tabs.size - 4) else 62, 33))
            label.gravity = Gravity.CENTER
            item.addView(label, lp(FULL, WRAP).apply { topMargin = dp(5) })
        }
        makeAction(item, 28) { navigate(page) }
        item.contentDescription = if (more) "Más opciones" else page.label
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
        val wide = paneWidth >= 720 && !largeText
        val actions = if (wide) row() else vertical()
        val content = vertical().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            val pad = dp(if (compact) 16 else 28)
            setPadding(pad, dp(if (short) 6 else 16), pad, dp(18))
            addView(spacer(0, 1f))
            addView(art, lp(FULL, if (short) 84 else 146))
            addView(progress, lp(54, 54))
            addView(heading, lp().apply { topMargin = dp(if (short) 10 else 22) })
            addView(caption, lp(if (paneWidth >= 700) 610 else FULL).apply { topMargin = dp(10) })
            listOf(primary.view, this@TabletHome.secondary.view).forEachIndexed { i, action ->
                action.minimumHeight = dp(if (wide) 96 else 70)
                action.background = ripple(if (i == 0) selected else item, 22)
                actions.addView(action, if (wide) lp(0, WRAP, 1f).apply { if (i > 0) marginStart = dp(14) }
                    else lp().apply { if (i > 0) topMargin = dp(8) })
            }
            addView(actions, lp(if (wide) minOf(708, paneWidth - 72) else FULL).apply {
                topMargin = dp(if (short) 18 else 32)
            })
            val links = if (paneWidth >= 550 && !largeText) row() else vertical()
            links.gravity = Gravity.CENTER
            for (action in listOfNotNull(other, another, stop, assist)) links.addView(action, lp(WRAP))
            addView(links, lp(WRAP).apply { topMargin = dp(8) })
            addView(spacer(10, 1.25f))
            addView(row().apply {
                gravity = Gravity.CENTER
                addView(image(R.drawable.ruta_directions_car, 18))
                addView(label("Configura TabRuta con el coche parado.", 14, secondary),
                    lp(WRAP).apply { marginStart = dp(8) })
            }, lp())
        }
        scroll(content)
    }

    private fun details(text: String) {
        if (caption.text != text) caption.text = text
        caption.visibility = if (text.isBlank()) GONE else VISIBLE
    }

    private fun showLinks(more: Boolean = false, pause: Boolean = false, change: Boolean = false) {
        other.visibility = if (more) VISIBLE else GONE
        stop.visibility = if (pause) VISIBLE else GONE
        another.visibility = if (change) VISIBLE else GONE
        assist?.visibility = if (more) VISIBLE else GONE
    }

    private fun showSource() {
        source.view.visibility = if (!parked && !preparingVideo && !showingWireless &&
            (destination == Destination.CONNECT || destination == Destination.EXECUTION)) VISIBLE else GONE
        source.select(local || destination == Destination.EXECUTION)
    }

    internal fun showSection(page: Destination, content: LinearLayout) = show(page, ui.scroll(content))
    internal fun showWireless(content: LinearLayout) = show(Destination.CONNECT, ui.scroll(content), true)
    fun showConnection() = show(Destination.CONNECT, connection)

    /** The decoder is starting behind this page. Keep its surface alive until the first frame. */
    internal fun showStarting() {
        preparingVideo = true
        showSource()
        heading.text = "Conectando…"
        details("Preparando la imagen de Android Auto…")
        progress.visibility = VISIBLE
        art.visibility = GONE
        secondary.view.visibility = GONE
        showLinks()
        primary.set(R.drawable.ruta_devices, "Ver conexión", "")
    }

    private fun show(page: Destination, view: View, pairing: Boolean = false) {
        showingWireless = pairing
        destination = page
        showSource()
        panel.removeAllViews()
        panel.addView(view, LayoutParams(FULL, FULL))
        val tab = if (page == Destination.EXECUTION) Destination.CONNECT else page
        for ((key, render) in navigation) render(key == tab)
        ViewCompat.setAccessibilityPaneTitle(panel, if (pairing) "Conexión inalámbrica" else page.label)
        onDestinationChanged(pairing || page != Destination.CONNECT)
    }

    fun update(decision: HomePrimaryPolicy.Decision, found: Boolean, s: Settings) {
        parked = ChargeToConnect.blocked(context)
        val native = TabletExecution.local(s)
        if (local != native) {
            local = native
            art.setImageResource(if (local) R.drawable.ruta_tablet else R.drawable.ruta_devices_art)
            if (local) art.setColorFilter(ui.blue) else art.clearColorFilter()
            val inset = if (local) ui.dp(14) else 0
            art.setPadding(inset, inset, inset, inset)
        }
        showSource()
        if (parked) {
            val locked = ChargeToConnect.phase.value == ChargePhase.UNLOCK
            heading.text = if (locked) "Desbloquea la tablet" else "Esperando corriente"
            details(if (locked) "" else "Android Auto se iniciará al conectar el cargador.")
            progress.visibility = GONE
            art.visibility = VISIBLE
            secondary.view.visibility = GONE
            showLinks()
            primary.set(R.drawable.ruta_charge, "Conectar al cargar", "Ajustes de energía")
            return
        }
        if (local) return localConnection()
        state = decision.status
        val live = state == Status.ACTIVE_SESSION
        val waking = ChargeLaunch.details && WirelessSession.hasReturnTarget(context) && !live &&
            WirelessSession.state.value.step != LinkStep.FAILED
        val manual = s.showsWifi() && s.wifiConnectionMode == WifiLauncherMode.MANUAL && !found
        val server = PhoneServer.status.value.takeIf { manual && !live }
        val busy = server == PhoneServer.Status.RETRYING ||
            state in setOf(Status.CONNECTING, Status.RECONNECTING, Status.SEARCHING)
        val wireless = s.showsWifi() && s.wifiConnectionMode == WifiLauncherMode.NATIVE
        val medium = if (decision.primary == HomePrimaryPolicy.Connection.USB) "USB" else "Wi-Fi"
        usbFirst = found
        heading.text = when {
            ChargeToConnect.phase.value == ChargePhase.GRACE -> "Se ha cortado la corriente"
            live -> "Móvil conectado"
            busy || waking -> "Conectando…"
            found -> "Móvil detectado"
            else -> "Conecta tu móvil"
        }
        details(when {
            ChargeToConnect.phase.value == ChargePhase.GRACE -> "Se cerrará Android Auto en ${ChargePhase.GRACE_SECONDS} segundos."
            live -> "Android Auto · $medium"
            server == PhoneServer.Status.RETRYING -> "Volviendo a conectar al servidor del móvil…"
            server == PhoneServer.Status.SILENT -> "El servidor del móvil no inició la proyección. Con «Sin cables» puedes dejarlo apagado."
            busy -> decision.stage?.let { context.getString(it.label) } ?: "Esperando al móvil…"
            waking -> "Esperando a Android Auto…"
            else -> ""
        })
        art.visibility = if (busy || waking) GONE else VISIBLE
        progress.visibility = if (busy || waking) VISIBLE else GONE
        secondary.view.visibility = if (busy || waking) GONE else VISIBLE
        when {
            live -> {
                primary.set(R.drawable.ruta_devices, "Volver a Android Auto", "")
                secondary.set(R.drawable.ruta_power_settings_new, "Desconectar", "", ui.error, false)
            }
            busy || waking -> {
                state = Status.CONNECTING
                primary.set(R.drawable.ruta_pause, "Cancelar", "", ui.error, false)
            }
            else -> {
                val cable = if (found) primary else secondary
                val radio = if (found) secondary else primary
                cable.set(R.drawable.ruta_usb, "Por USB", "Cable de datos")
                radio.set(R.drawable.ruta_bluetooth, "Sin cables", "Bluetooth y Wi-Fi")
            }
        }
        val idle = !busy && !live && !waking
        showLinks(more = idle, pause = wireless && idle, change = live)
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
        details(when {
            grace -> "Se cerrará Android Auto en ${ChargePhase.GRACE_SECONDS} segundos."
            live -> "Proyección local"
            stage == TabletExecution.Stage.PREPARING -> "Preparando el servidor de esta tablet…"
            stage == TabletExecution.Stage.RECOVERING -> if (ServerControl.ready(context))
                "Reiniciando el servidor de esta tablet…" else "Volviendo a conectar al servidor de esta tablet…"
            busy -> "Esperando a que Android Auto inicie la proyección…"
            !localReady -> "Instala o activa Android Auto en la tablet."
            setup -> TabletExecution.problem?.explanation.orEmpty()
            ServerControl.stopping -> "Parando el servidor de Android Auto…"
            ServerControl.owned(context) -> "Revisa el apagado del servidor en «Configurar Android Auto»."
            ServerControl.ready(context) -> "Servidor automático activado"
            ServerControl.enabled(context) -> "Concede Accesibilidad en «Configurar Android Auto»."
            else -> "Necesitas el servidor de Android Auto activo."
        })
        art.visibility = if (busy) GONE else VISIBLE
        progress.visibility = if (busy) VISIBLE else GONE
        showLinks()
        secondary.view.visibility = if (busy || !localReady && !setup) GONE else VISIBLE
        when {
            live -> primary.set(R.drawable.ruta_devices, "Volver a Android Auto", "")
            busy -> primary.set(R.drawable.ruta_pause, "Cancelar", "", ui.error, false)
            !localReady -> primary.set(R.drawable.ruta_tablet, "Configurar Android Auto", "")
            setup -> primary.set(R.drawable.ruta_tablet, "Ver opciones", "")
            else -> primary.set(R.drawable.ruta_play_arrow, "Conectar en esta tablet", "")
        }
        if (live) secondary.set(R.drawable.ruta_power_settings_new, "Desconectar", "", ui.error, false)
        else if (setup) secondary.set(R.drawable.ruta_bluetooth, "Usar mi móvil", "")
        else secondary.set(R.drawable.ruta_tablet, "Configurar Android Auto", "")
    }
}
