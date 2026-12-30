package com.andrerinas.openheadunit.tabruta

import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.widget.Chronometer
import android.widget.LinearLayout
import android.widget.ProgressBar
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.NativeStrategy

/** One continuous screen for pairing, creating the network, and confirming Android Auto. */
internal class WirelessPanel(
    private val home: TabletHome,
    private val select: (PhoneItem) -> Unit,
    private val discover: () -> Unit,
    private val invite: () -> Unit,
    private val unknown: () -> Unit,
    private val chooseAgain: () -> Unit,
    private val retry: () -> Unit,
    private val assist: () -> Unit,
    private val alternative: () -> Unit,
    private val usb: () -> Unit,
    private val close: () -> Unit
) {
    private val ui = home.ui
    private val body = ui.vertical().apply { gravity = Gravity.CENTER_HORIZONTAL }
    private val content = ui.vertical()
    private val connecting = ui.label("Conectando…", 18, ui.textColor, 500).apply { visibility = View.GONE }
    private val status = ui.label("", 16, ui.secondary).apply {
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        setLineSpacing(ui.dp(2).toFloat(), 1.07f)
    }
    private val loading = ProgressBar(ui.ctx, null, android.R.attr.progressBarStyleHorizontal).apply {
        isIndeterminate = true
        indeterminateTintList = ColorStateList.valueOf(ui.blue)
    }

    init {
        with(ui) {
            val page = page("Sin cables")
            page.addView(connecting, lp().apply { bottomMargin = dp(6) })
            page.addView(status, lp())
            page.addView(loading, lp(FULL, 6).apply { topMargin = dp(18); bottomMargin = dp(4) })
            page.addView(content, lp())
            body.addView(page, lp(if (paneWidth >= 820) 800 else FULL))
        }
    }

    fun open() = home.showWireless(body)

    fun showChargeProgress(step: LinkStep) {
        connecting.visibility = if (ChargeLaunch.details && step != LinkStep.IDLE && step != LinkStep.FAILED)
            View.VISIBLE else View.GONE
    }

    private fun begin(copy: String, busy: Boolean) {
        content.removeAllViews()
        if (status.text != copy) status.text = copy
        loading.visibility = if (busy) View.VISIBLE else View.GONE
    }

    private fun action(icon: Int, name: String, description: String, click: () -> Unit) =
        ui.Action(icon, name, description, click).view

    private fun group(views: List<View>) {
        if (views.isNotEmpty()) content.addView(ui.group(*views.toTypedArray(), inset = if (ui.compact) 54 else 62),
            ui.lp().apply { topMargin = ui.dp(4) })
    }

    private fun addButton(label: String, icon: Int, click: () -> Unit) {
        content.addView(ui.button(label, icon, click), ui.lp(WRAP).apply { topMargin = ui.dp(14) })
    }

    fun phones(state: PhoneList) = with(ui) {
        showChargeProgress(LinkStep.IDLE)
        val pairing = state.pairing != null
        begin(state.message ?: when {
            state.items.isNotEmpty() -> "Elige tu móvil y confirma el código si aparece."
            state.searching -> "Buscando… Mantén abiertos los ajustes de Bluetooth del móvil."
            else -> "Abre Bluetooth en el móvil y vuelve a buscar."
        }, state.searching || pairing)
        if (state.items.isNotEmpty()) {
            val sameNames = state.items.groupingBy { it.name }.eachCount()
            for ((bonded, title) in listOf(true to "Vinculados", false to "Disponibles")) {
                val rows = state.items.filter { it.bonded == bonded }
                if (rows.isEmpty()) continue
                content.addView(section(title), lp())
                group(rows.map { item ->
                    val name = PhonePickerPolicy.label(item) +
                        if ((sameNames[item.name] ?: 0) > 1 && item.name.isNotBlank()) " · " + item.address.takeLast(5) else ""
                    val detail = when {
                        state.pairing == item.address -> "Esperando confirmación…"
                        !bonded -> "Vincular y conectar"
                        state.preferred == item.address -> "Último móvil usado"
                        else -> "Conectar a Android Auto"
                    }
                    action(R.drawable.ruta_bluetooth, name, detail) { select(item) }.apply {
                        isEnabled = !pairing
                        if (pairing && state.pairing != item.address) alpha = .5f
                    }
                })
            }
        }
        if (!pairing) {
            if (!state.searching) addButton(if (state.items.isEmpty()) "Buscar de nuevo" else "Buscar otro móvil",
                R.drawable.ruta_settings_bluetooth, discover)
            content.addView(section("Si no aparece tu móvil"), lp())
            group(buildList {
                add(action(R.drawable.ruta_tablet, "Hacer visible la tablet",
                    "Vincular desde el móvil", invite))
                if (state.other) add(action(R.drawable.ruta_info,
                    if (state.expanded) "Ocultar equipos sin identificar" else "Ver equipos sin identificar",
                    "", unknown))
                if (state.items.isEmpty()) add(action(R.drawable.ruta_hotspot, "Punto de acceso del móvil",
                    "Sin vinculación Bluetooth", alternative))
            })
        }
        addButton("Volver", R.drawable.ruta_back, close)
    }

    fun progress(p: LinkState) = with(ui) {
        val phone = p.phone ?: return@with
        showChargeProgress(p.step)
        val label = PhonePickerPolicy.label(phone)
        val waiting = p.step == LinkStep.ASSISTING
        val failure = p.step == LinkStep.FAILED
        begin(when (p.step) {
            LinkStep.STARTING -> "Preparando la conexión con $label…"
            LinkStep.CHECKING -> "Comprobando la red de la tablet…"
            LinkStep.SWITCHING -> "Probando otra red local para conectar con $label…"
            LinkStep.WAITING -> "Contactando con $label por Bluetooth…"
            LinkStep.CALLS_HINT -> "Esperando a Android Auto en $label…"
            LinkStep.HANDS_FREE -> "Bluetooth listo. Esperando a Android Auto en $label…"
            LinkStep.ANSWERED -> "Android Auto ha respondido por Bluetooth."
            LinkStep.SENDING -> "Enviando la red de la tablet a $label…"
            LinkStep.JOINING -> "Esperando que $label se conecte por Wi-Fi…"
            LinkStep.ASSOCIATED -> "Wi-Fi confirmado. Preparando la proyección…"
            LinkStep.RECOVERING -> "Retomando la conexión con $label…"
            LinkStep.SECURING -> "Wi-Fi conectado. Iniciando Android Auto…"
            LinkStep.ASSISTING -> "En TabRuta del móvil, pulsa «Ayudar a mi tablet» y elige esta tablet."
            LinkStep.FAILED -> p.detail
            LinkStep.IDLE -> return@with
        }, !failure)
        content.addView(section("Tu móvil"), lp())
        group(listOf(action(R.drawable.ruta_bluetooth, label,
            if (phone.bonded) "Vinculado · Cambiar móvil" else "Sin vincular · Cambiar móvil", chooseAgain)))
        if (failure) {
            addButton(when {
                p.checkPairing -> "Abrir Bluetooth"
                phone.bonded -> "Volver a intentar"
                else -> "Vincular de nuevo"
            }, R.drawable.ruta_play_arrow, retry)
            content.addView(section("Otras conexiones"), lp())
            group(buildList {
                if (p.offerAssist) add(action(R.drawable.ruta_devices, "Completar desde el móvil",
                    "Reconocer la red con TabRuta", assist))
                add(action(R.drawable.ruta_hotspot, "Punto de acceso del móvil",
                    "Con el servidor de Android Auto", alternative))
                add(action(R.drawable.ruta_usb, "Por USB", "Cable de datos", usb))
            })
        } else if (waiting) {
            content.addView(note("Comprueba que en el móvil aparece «${p.detail}». Solo se compartirá la dirección de esta red por Bluetooth."), lp())
        } else {
            val phase = when (p.step) {
                LinkStep.CHECKING, LinkStep.STARTING, LinkStep.SWITCHING -> "Preparando la red"
                LinkStep.WAITING, LinkStep.CALLS_HINT, LinkStep.HANDS_FREE, LinkStep.ANSWERED -> "Enlace Bluetooth"
                LinkStep.SENDING, LinkStep.JOINING -> "Conexión Wi-Fi"
                LinkStep.ASSOCIATED, LinkStep.SECURING -> "Inicio de la proyección"
                else -> "Reconexión"
            }
            val heading = section(phase)
            val progressRow = row().apply {
                addView(heading, lp(0, WRAP, 1f))
                if (p.startedAt >= 0L) {
                    // This clock spans both transports and survives activity recreation.
                    // Android only ticks a visible, attached Chronometer.
                    addView(Chronometer(ctx).apply {
                        base = p.startedAt
                        typeface = heading.typeface
                        textSize = 15f
                        setTextColor(secondary)
                        setPadding(dp(12), dp(16), 0, dp(8))
                        start()
                    }, lp(WRAP))
                }
            }
            content.addView(progressRow, lp())
            val network = if (p.route == NativeStrategy.HOTSPOT) "Red local de la tablet" else "Wi-Fi Direct"
            val hint = when (p.step) {
                LinkStep.WAITING, LinkStep.ANSWERED -> "Deja el Wi-Fi activado."
                LinkStep.CALLS_HINT, LinkStep.HANDS_FREE -> "La conexión sigue en curso."
                LinkStep.RECOVERING -> "Reintento automático"
                else -> ""
            }
            content.addView(note(if (hint.isEmpty()) network else "$network · $hint"), lp())
        }
        val goBack = failure || p.step == LinkStep.SECURING
        addButton(if (goBack) "Volver" else "Cancelar", if (goBack) R.drawable.ruta_back else R.drawable.ruta_pause, close)
    }
}
