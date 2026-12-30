package com.andrerinas.openheadunit.tabruta

import android.content.Intent
import android.content.res.ColorStateList
import android.os.Build
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.RadioButton
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.connection.self.SelfLaunchRoutePolicy
import com.andrerinas.openheadunit.connection.self.SelfLauncherManager
import com.google.android.material.radiobutton.MaterialRadioButton

/** Source selection and setup only. Google draws every frame of the projection. */
internal class ExecutionPage(
    private val home: TabletHome,
    private val change: (Boolean) -> Unit,
    private val another: () -> Unit,
    private val start: () -> Unit,
    private val download: () -> Unit,
) {
    private val ui = home.ui
    private val ctx = ui.ctx

    fun show() = with(ui) {
        val local = TabletExecution.local(ctx)
        val body = page("Ejecución")
        body.addView(section("Dónde se ejecuta Android Auto"))
        val horizontal = paneWidth >= 800 && !largeText
        val choices = if (horizontal) row() else vertical()
        fun select(native: Boolean, title: String, summary: String) {
            val checked = native == local
            val choice = row().apply {
                val inset = dp(if (compact) 14 else 18)
                setPadding(inset, dp(14), inset, dp(14))
                minimumHeight = dp(if (horizontal) 110 else 86)
                addView(MaterialRadioButton(ctx).apply {
                    isChecked = checked
                    isClickable = false
                    isFocusable = false
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    buttonTintList = ColorStateList.valueOf(if (checked) blue else secondary)
                }, lp(32, 40))
                addView(vertical().apply {
                    addView(label(title, 18, if (checked) onSelected else textColor, 500), lp())
                    addView(label(summary, 14, if (checked) onSelected else secondary), lp().apply {
                        topMargin = dp(5)
                    })
                }, lp(0, WRAP, 1f).apply { marginStart = dp(10) })
                makeAction(this, 24) { if (!checked) change(native) }
                background = ripple(if (checked) selected else item, 24)
                contentDescription = "$title. $summary"
                accessibilityDelegate = object : View.AccessibilityDelegate() {
                    override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                        super.onInitializeAccessibilityNodeInfo(host, info)
                        info.className = RadioButton::class.java.name
                        info.isCheckable = true
                        info.isChecked = checked
                    }
                }
            }
            choices.addView(choice, if (horizontal) lp(0, FULL, 1f).apply { if (native) marginStart = dp(12) }
                else lp().apply { if (native) topMargin = dp(8) })
        }
        select(false, "Conexión a un móvil", "Proyecta desde el teléfono por USB o Wi-Fi.")
        select(true, "Ejecución nativa", "Usa Android Auto en la tablet sin móvil. Experimental.")
        body.addView(choices, lp())
        if (local) setup(body) else {
            body.addView(section("Teléfono"))
            body.addView(Action(R.drawable.ruta_bluetooth, "Elegir otro móvil",
                "Busca un teléfono o selecciona uno ya vinculado.", another).view, lp())
            body.addView(Action(R.drawable.ruta_usb, "Conexión por USB",
                "Conecta el móvil con un cable de datos y abre Conexión.") { home.showConnection() }.view, lp())
        }
        home.showSection(Destination.EXECUTION, body)
    }

    private fun setup(body: LinearLayout) = with(ui) {
        val app = AndroidAutoPackage.read(ctx)
        home.localReady = app.state == AndroidAutoPackage.State.READY
        fun action(icon: Int, name: String, info: String, click: () -> Unit) {
            body.addView(Action(icon, name, info, click).view, lp())
        }
        fun installActions() {
            action(R.drawable.ruta_network_wifi, "Descargar última versión",
                "Se abre la versión estable para tu tablet en APKMirror. Pulsa Download APK Bundle y guarda el archivo.", download)
            action(R.drawable.ruta_tablet, "Importar paquete",
                "Elige el .apkm o .apk en Descargas. TabRuta comprueba la firma de Google y Android te pide confirmación.") {
                ctx.startActivity(Intent(ctx, AndroidAutoInstallActivity::class.java))
            }
        }
        when (app.state) {
            AndroidAutoPackage.State.MISSING -> {
                body.addView(section("Instala Android Auto en esta tablet"))
                body.addView(note("Prueba primero con Google Play. Si no aparece, puedes usar la descarga manual. Algunas tablets exigen que Android Auto venga de fábrica."))
                action(R.drawable.ruta_play_arrow, "Abrir Google Play", "Instala Android Auto de Google LLC si está disponible.") {
                    AndroidAutoPackage.play(ctx)
                }
                body.addView(section("Instalación manual"))
                installActions()
            }
            AndroidAutoPackage.State.DISABLED -> {
                body.addView(section("Android Auto está desactivado"))
                action(R.drawable.ruta_tablet, "Abrir ajustes de Android Auto",
                    "Pulsa Activar en la ficha de la aplicación y vuelve aquí.") { AndroidAutoPackage.settings(ctx) }
            }
            AndroidAutoPackage.State.UNVERIFIED -> {
                body.addView(section("No se ha podido comprobar la firma"))
                body.addView(note("Por seguridad TabRuta no iniciará esta copia. Revisa la aplicación de Google en tu tablet."))
                action(R.drawable.ruta_info, "Ver aplicación instalada", "Abre la información de Android.") {
                    AndroidAutoPackage.settings(ctx)
                }
            }
            AndroidAutoPackage.State.READY -> {
                val stage = TabletExecution.stage.value
                body.addView(section("Android Auto ${app.version} · Instalado"))
                if (stage == TabletExecution.Stage.SETUP) {
                    body.addView(note("No se inició la proyección. Comprueba que el servidor sigue activo y acepta los avisos de Android Auto en esta tablet."))
                }
                if (roleMissing()) body.addView(note("Android no ha concedido a Android Auto todos los permisos de proyección. Si el servidor no responde, puede que esta tablet necesite Android Auto preinstalado."))
                action(R.drawable.ruta_tablet, "Abrir ajustes de Android Auto",
                    "Toca diez veces «Versión» y acepta las opciones de desarrollador.") {
                    AndroidAutoPackage.settings(ctx)
                }
                body.addView(note("En «Coches conectados anteriormente», permite añadir coches nuevos. Vuelve al menú ⋮ de Android Auto y pulsa «Iniciar servidor de la unidad principal». Vuelve aquí cuando aparezca la notificación."))
                val label = when {
                    stage == TabletExecution.Stage.LIVE -> "Volver a Android Auto"
                    TabletExecution.connecting -> "Ver progreso"
                    stage == TabletExecution.Stage.SETUP -> "Volver a intentar"
                    else -> "Iniciar Android Auto"
                }
                body.addView(button(label, R.drawable.ruta_play_arrow, start), lp(WRAP))
                body.addView(note("Usa una red de confianza. Detén el servidor al terminar. Para el siguiente viaje, comprueba que siga activo."))
                body.addView(section("Actualizar Android Auto"))
                action(R.drawable.ruta_play_arrow, "Abrir Google Play", "Comprueba si Google ofrece una actualización.") {
                    AndroidAutoPackage.play(ctx)
                }
                installActions()
            }
        }
    }

    private fun roleMissing(): Boolean {
        val sdk = Build.VERSION.SDK_INT
        if (sdk < 33) return false
        val reads = SelfLauncherManager.aaRoleReads(ctx)
        val s = App.provide(ctx).settings
        return SelfLaunchRoutePolicy.lacksProjectionRole(sdk, reads) &&
            !SelfLaunchRoutePolicy.formedBefore(reads, sdk, s.selfModeFormedAaUpdateTime, s.selfModeFormedSdk)
    }
}
