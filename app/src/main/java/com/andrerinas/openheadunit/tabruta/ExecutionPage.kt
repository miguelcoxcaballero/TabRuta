package com.andrerinas.openheadunit.tabruta

import android.content.Intent
import android.content.res.ColorStateList
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.RadioButton
import com.andrerinas.openheadunit.R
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
        body.addView(section("Origen de Android Auto"))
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
        select(true, "Proyección local", "Requiere el servidor de Android Auto en esta tablet. Experimental.")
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
                body.addView(section("Android Auto no está instalado"))
                body.addView(note("TabRuta muestra la proyección. Android Auto se ejecuta por separado. Instalarlo no convierte la tablet en Android Automotive."))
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
                val problem = TabletExecution.problem
                body.addView(section("Android Auto ${app.version} · Instalado"))
                if (stage == TabletExecution.Stage.SETUP && problem != null) {
                    body.addView(label(problem.title, 18, textColor, 500))
                    body.addView(note(problem.explanation))
                    action(R.drawable.ruta_bluetooth, "Usar mi móvil",
                        "Vuelve a la conexión por Bluetooth y Wi-Fi o USB. Se conservan tus dispositivos.") {
                        home.onPhone()
                    }
                } else {
                    body.addView(note("La imagen y los controles se muestran aquí. Android Auto se ejecuta aparte y solo Google puede iniciar su servidor."))
                }
                if (problem != LocalProblem.ROLE && TabletExecution.missingRole(ctx))
                    body.addView(note("A Android Auto le faltan permisos de sistema. Esta tablet puede necesitar que venga preinstalado."))
                val label = when {
                    stage == TabletExecution.Stage.LIVE -> "Volver a Android Auto"
                    TabletExecution.connecting -> "Ver progreso"
                    else -> "Conectar en esta tablet"
                }
                body.addView(button(label, R.drawable.ruta_play_arrow, start), lp(WRAP))
                body.addView(section("Configuración de Google"))
                action(R.drawable.ruta_tablet, "Abrir ajustes de Android Auto",
                    "Toca diez veces «Versión», acepta y pulsa ⋮ → Iniciar servidor de la unidad principal.") {
                    AndroidAutoPackage.settings(ctx)
                }
                body.addView(note("Permite añadir coches nuevos. Si aparece la notificación del servidor, vuelve y pulsa «Conectar en esta tablet». Usa una red de confianza y detén el servidor al terminar."))
                body.addView(section("Actualizar Android Auto"))
                action(R.drawable.ruta_play_arrow, "Abrir Google Play", "Comprueba si Google ofrece una actualización.") {
                    AndroidAutoPackage.play(ctx)
                }
                installActions()
            }
        }
    }
}
