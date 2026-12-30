package com.andrerinas.openheadunit.tabruta

import android.content.Intent
import android.view.View
import com.andrerinas.openheadunit.R

/** Configuration for the tablet source. Google draws every frame of the projection. */
internal class ExecutionPage(
    private val home: TabletHome,
    private val start: () -> Unit,
    private val download: () -> Unit,
    private val manageServer: () -> Unit,
) {
    fun show() = with(home.ui) {
        if (!TabletExecution.local(ctx)) return@with home.showConnection()
        val app = AndroidAutoPackage.read(ctx)
        home.localReady = app.state == AndroidAutoPackage.State.READY
        val body = vertical().apply {
            setPadding(dp(innerPad), dp(6), dp(innerPad), dp(28))
        }
        fun install() = group(
            Action(R.drawable.ruta_play_arrow, "Abrir Google Play", "Android Auto de Google LLC") {
                AndroidAutoPackage.play(ctx)
            }.view,
            Action(R.drawable.ruta_download, "Descargar última versión", "Versión estable en APKMirror", download).view,
            Action(R.drawable.ruta_folder, "Importar paquete", "Archivo APK o APKM de Descargas") {
                ctx.startActivity(Intent(ctx, AndroidAutoInstallActivity::class.java))
            }.view, inset = 62
        )
        fun settings(detail: String) = Action(R.drawable.ruta_tablet, "Abrir ajustes de Android Auto", detail) {
            AndroidAutoPackage.settings(ctx)
        }.view
        body.addView(section("Proyección local · Experimental"))
        when (app.state) {
            AndroidAutoPackage.State.MISSING -> {
                body.addView(label("Android Auto no está instalado", 21, weight = 500), lp())
                body.addView(note("Prueba Google Play primero. Algunas tablets solo admiten Android Auto si viene de fábrica."))
                body.addView(install(), lp())
            }
            AndroidAutoPackage.State.DISABLED -> {
                body.addView(group(settings("Pulsa Activar y vuelve a TabRuta.")), lp())
            }
            AndroidAutoPackage.State.UNVERIFIED -> {
                body.addView(note("No se pudo verificar la firma de Google. Esta copia no se iniciará."))
                body.addView(group(Action(R.drawable.ruta_info, "Ver aplicación instalada", "") {
                    AndroidAutoPackage.settings(ctx)
                }.view), lp())
            }
            AndroidAutoPackage.State.READY -> {
                val stage = TabletExecution.stage.value
                val problem = TabletExecution.problem
                val setup = stage == TabletExecution.Stage.SETUP && problem != null
                val enabled = ServerControl.enabled(ctx)
                val ready = ServerControl.ready(ctx)
                val pending = ServerControl.owned(ctx) && !TabletExecution.connecting && stage != TabletExecution.Stage.LIVE
                if (setup) {
                    body.addView(label(problem.title, 19, weight = 500))
                    body.addView(note(problem.explanation))
                } else {
                    body.addView(label("Android Auto ${app.version}", 21, weight = 500))
                    body.addView(note(when {
                        ready -> "TabRuta inicia y para el servidor con la proyección."
                        enabled -> "Activa el permiso de Accesibilidad para gestionar el servidor."
                        else -> "El servidor debe estar activo en esta tablet."
                    }))
                }
                if (problem != LocalProblem.ROLE && TabletExecution.missingRole(ctx))
                    body.addView(note("Faltan permisos del sistema. Esta tablet puede requerir Android Auto de fábrica."))
                val caption = when {
                    stage == TabletExecution.Stage.LIVE -> "Volver a Android Auto"
                    TabletExecution.connecting -> "Ver progreso"
                    setup && problem == LocalProblem.SILENT -> "Reintentar conexión"
                    else -> "Conectar en esta tablet"
                }
                body.addView(button(caption, R.drawable.ruta_play_arrow, start), lp(WRAP))
                if (setup) body.addView(textButton("Usar mi móvil", home.onPhone), lp(WRAP))
                body.addView(section("Servidor de Android Auto"))
                val controls = mutableListOf<View>()
                if (pending && !ServerControl.stopping) {
                    controls += Action(R.drawable.ruta_power_settings_new, "Comprobar y parar el servidor",
                        "No se ha confirmado el apagado") {
                        if (ready) ServerControl.retryStop(ctx) else AndroidAutoPackage.settings(ctx)
                    }.view
                }
                controls += Action(R.drawable.ruta_server, "Servidor automático", when {
                    ServerControl.stopping -> "Comprobando el apagado…"
                    ready -> "Activado · Toca para desactivar"
                    enabled -> "Pendiente de permiso · Toca para desactivar"
                    else -> "Desactivado · Iniciar y parar con la proyección"
                }, manageServer).view
                if (enabled && !ready) controls += Action(R.drawable.ruta_info, "Abrir Accesibilidad",
                    "Elige «TabRuta · Servidor de Android Auto»") { ServerControl.openPermission(ctx) }.view
                controls += settings(if (ready) "Activa las opciones de desarrollador una vez en «Versión»."
                    else "Toca diez veces «Versión» y abre ⋮ → Iniciar servidor de la unidad principal.")
                body.addView(group(*controls.toTypedArray(), inset = 62), lp())
                body.addView(note(if (ready) "Requiere la pantalla desbloqueada. Usa una red privada."
                    else "Usa una red privada y para el servidor al terminar."), lp().apply { topMargin = dp(8) })
                val choices = install().apply { visibility = View.GONE }
                val update = textButton("Actualizar Android Auto") {
                    choices.visibility = if (choices.visibility == View.GONE) View.VISIBLE else View.GONE
                }
                body.addView(update, lp(WRAP))
                body.addView(choices, lp())
            }
        }
        home.showSection(Destination.EXECUTION, body)
    }
}
