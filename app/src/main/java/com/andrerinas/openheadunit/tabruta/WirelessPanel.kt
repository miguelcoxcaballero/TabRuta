package com.andrerinas.openheadunit.tabruta

import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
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
            page.addView(status, lp())
            page.addView(loading, lp(FULL, 6).apply { topMargin = dp(18); bottomMargin = dp(4) })
            page.addView(content, lp())
            body.addView(page, lp(if (paneWidth >= 820) 800 else FULL))
        }
    }

    fun open() = home.showWireless(body)

    private fun begin(copy: String, busy: Boolean) {
        content.removeAllViews()
        if (status.text != copy) status.text = copy
        loading.visibility = if (busy) View.VISIBLE else View.GONE
    }

    private fun action(icon: Int, name: String, description: String, click: () -> Unit) =
        ui.Action(icon, name, description, click).view

    private fun group(views: List<View>) = with(ui) {
        if (views.isEmpty()) return@with
        val list = vertical().apply {
            background = rounded(item, 22)
            clipToOutline = true
            for ((index, view) in views.withIndex()) {
                if (index > 0) addView(divider(), lp(FULL, 1).apply {
                    marginStart = dp(if (compact) 60 else 70)
                    marginEnd = dp(16)
                })
                addView(view, lp())
            }
        }
        content.addView(list, lp().apply { topMargin = dp(4) })
    }

    private fun button(label: String, icon: Int, click: () -> Unit) {
        content.addView(ui.button(label, icon, click), ui.lp(WRAP).apply { topMargin = ui.dp(14) })
    }

    fun phones(state: PhoneList) = with(ui) {
        val pairing = state.pairing != null
        begin(state.message ?: when {
            state.items.isNotEmpty() -> "Elige tu móvil. Si es la primera vez, confirma el código en las dos pantallas."
            state.searching -> "Buscando teléfonos… Deja abierto Ajustes → Conexiones → Bluetooth en el móvil para que sea visible."
            else -> "Todavía no aparece el móvil. Abre sus ajustes de Bluetooth y vuelve a buscar desde la tablet."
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
                        state.preferred == item.address -> "Último móvil · Conectar"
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
            if (!state.searching) button(if (state.items.isEmpty()) "Buscar de nuevo" else "Buscar otro móvil",
                R.drawable.ruta_settings_bluetooth, discover)
            content.addView(section("Si no aparece"), lp())
            group(buildList {
                add(action(R.drawable.ruta_tablet, "Hacer visible la tablet",
                    "También puedes iniciar la vinculación desde el móvil.", invite))
                if (state.other) add(action(R.drawable.ruta_info,
                    if (state.expanded) "Ocultar equipos sin identificar" else "Ver equipos sin identificar",
                    "Algunos móviles no indican qué tipo de dispositivo son.", unknown))
                add(action(R.drawable.ruta_network_wifi, "Usar el punto de acceso del móvil",
                    "Conexión alternativa sin emparejamiento Bluetooth.", alternative))
            })
        }
        button("Volver", R.drawable.ruta_devices, close)
    }

    fun progress(p: LinkState) = with(ui) {
        val phone = p.phone ?: return@with
        val label = PhonePickerPolicy.label(phone)
        val waiting = p.step == LinkStep.ASSISTING
        val failure = p.step == LinkStep.FAILED
        begin(when (p.step) {
            LinkStep.STARTING -> "Preparando la conexión con $label…"
            LinkStep.CHECKING -> "Comprobando la red de la tablet…"
            LinkStep.SWITCHING -> "Probando otra red local para conectar con $label…"
            LinkStep.WAITING -> "Acepta Android Auto en $label. Mantén el móvil desbloqueado."
            LinkStep.ASSISTING -> "Abre esta misma versión de TabRuta en el móvil. Pulsa «Ayudar a mi tablet» y elige esta tablet."
            LinkStep.FAILED -> p.detail
            LinkStep.IDLE -> return@with
        }, !failure)
        content.addView(section("Tu móvil"), lp())
        group(listOf(action(R.drawable.ruta_bluetooth, label, "Vinculado · Cambiar móvil", chooseAgain)))
        if (failure) {
            button("Volver a intentar", R.drawable.ruta_play_arrow, retry)
            content.addView(section("Otras formas de conectar"), lp())
            group(buildList {
                if (p.offerAssist) add(action(R.drawable.ruta_devices, "Completar desde el móvil",
                    "Usa TabRuta en el móvil para reconocer la red de la tablet.", assist))
                add(action(R.drawable.ruta_network_wifi, "Usar el punto de acceso del móvil",
                    "El servidor de Android Auto permite conectar sin escribir la dirección.", alternative))
                add(action(R.drawable.ruta_usb, "Por USB", "Conecta el móvil con un cable de datos.", usb))
            })
        } else if (waiting) {
            content.addView(note("Comprueba que en el móvil aparece «${p.detail}». Solo se compartirá la dirección de esta red por Bluetooth."), lp())
        } else {
            content.addView(section("Conexión"), lp())
            val network = if (p.route == NativeStrategy.HOTSPOT) "Red local de la tablet" else "Wi-Fi Direct"
            content.addView(note(if (p.step == LinkStep.WAITING) "$network · Red preparada. Sigue en el móvil para iniciar la proyección."
                else "$network · Mantén el Wi-Fi y el Bluetooth activados en los dos dispositivos."), lp())
        }
        button(if (failure) "Volver" else "Cancelar", R.drawable.ruta_pause, close)
    }
}
