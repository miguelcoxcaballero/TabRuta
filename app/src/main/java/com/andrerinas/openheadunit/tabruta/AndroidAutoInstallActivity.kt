package com.andrerinas.openheadunit.tabruta

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.ProgressBar
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.andrerinas.openheadunit.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.coroutines.coroutineContext

/**
 * Only a user-selected Android Auto distribution signed by Google. The system needs the base and
 * configuration APKs together. TabRuta updates use the independent, unchanged shared updater.
 */
class AndroidAutoInstallActivity : ComponentActivity() {
    private val ui by lazy { TabletDesign(this) }
    private val message by lazy { ui.label("Elige el paquete de Android Auto", 19).apply { gravity = Gravity.CENTER } }
    private val spinner by lazy { ProgressBar(this) }
    private var resultAction = ""
    private var confirmation: Intent? = null
    private var foreground = false
    private var choosing = false
    private var committed = false
    private var previousCode = 0L
    private var terminal = false
    private val pick = registerForActivityResult(object : ActivityResultContracts.OpenDocument() {
        override fun createIntent(context: Context, input: Array<String>) =
            super.createIntent(context, input).addCategory(Intent.CATEGORY_OPENABLE)
    }) { uri ->
        choosing = false
        if (uri == null) finish() else prepare(uri)
    }
    private val allow = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (packageManager.canRequestPackageInstalls()) choose()
        else fail("No se concedió permiso para instalar aplicaciones. Puedes volver a intentarlo desde Ejecución.")
    }

    // A package-scoped, unique pending intent returns only to this foreground flow. Never
    // start confirmation from the background or expose a component accepting arbitrary files.
    private val result = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (terminal || intent.action != resultAction) return
            when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    @Suppress("DEPRECATION")
                    val next = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                    if (next == null) return fail("Android no pudo mostrar la confirmación.")
                    confirmation = next
                    showConfirmation()
                }
                PackageInstaller.STATUS_SUCCESS -> {
                    terminal = true
                    Toast.makeText(context, "Android Auto instalado. En Proyección local puedes consultar cómo activar su servidor.",
                        Toast.LENGTH_LONG).show()
                    finish()
                }
                PackageInstaller.STATUS_FAILURE_ABORTED -> finish()
                PackageInstaller.STATUS_FAILURE_STORAGE -> fail("No hay espacio suficiente para instalar Android Auto.")
                PackageInstaller.STATUS_FAILURE_BLOCKED -> fail("Android bloqueó la instalación. Comprueba las restricciones de la tablet.")
                PackageInstaller.STATUS_FAILURE_CONFLICT -> fail("Ya hay una versión de Android Auto que no se puede sustituir. Revisa sus ajustes.")
                PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> fail("Esta versión de Android Auto no es compatible con la tablet.")
                else -> fail("Android no ha aceptado este paquete. Puedes seguir usando Android Auto desde el móvil.")
            }
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContentView(ui.vertical().apply {
            gravity = Gravity.CENTER
            setBackgroundColor(ui.surface)
            setPadding(ui.dp(24), ui.dp(24), ui.dp(24), ui.dp(24))
            addView(spinner, ui.lp(44, 44))
            addView(message, ui.lp().apply { topMargin = ui.dp(20) })
            addView(ui.button("Volver a Ejecución", R.drawable.ruta_play_arrow) { finish() },
                ui.lp(WRAP).apply { topMargin = ui.dp(24) })
        })
        resultAction = state?.getString("action") ?: "$packageName.aa.${UUID.randomUUID()}"
        ContextCompat.registerReceiver(this, result, IntentFilter(resultAction), ContextCompat.RECEIVER_NOT_EXPORTED)
        val installed = AndroidAutoPackage.read(this)
        if (!installed.canImport) return finish()
        previousCode = state?.getLong("previousCode") ?: installed.code
        if ("arm64-v8a" !in Build.SUPPORTED_ABIS) return fail("Este paquete de Android Auto necesita una tablet ARM64.")
        if (state != null) {
            choosing = state.getBoolean("choosing")
            committed = state.getBoolean("committed")
            if (committed) message.text = "Confirma la instalación en Android."
            else if (!choosing) fail("Se interrumpió la importación. Vuelve a elegir el paquete.")
            return
        }
        if (packageManager.canRequestPackageInstalls()) choose()
        else {
            choosing = true
            message.text = "Permite que TabRuta solicite la instalación y vuelve aquí."
            runCatching { allow.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))) }
                .onFailure { fail("No se pudo abrir el permiso de instalación de Android.") }
        }
    }

    private fun choose() {
        choosing = true
        runCatching { pick.launch(arrayOf("*/*")) }
            .onFailure { fail("Android no pudo abrir el selector de archivos.") }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("action", resultAction)
        outState.putBoolean("choosing", choosing)
        outState.putBoolean("committed", committed)
        outState.putLong("previousCode", previousCode)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        foreground = true
        if (committed && AndroidAutoPackage.read(this).code > previousCode) finish()
        else showConfirmation()
    }

    private fun showConfirmation() {
        val next = confirmation ?: return
        if (!foreground || isFinishing) return
        confirmation = null
        runCatching { startActivity(next) }.onFailure { fail("No se pudo abrir el instalador de Android.") }
    }

    override fun onPause() {
        foreground = false
        super.onPause()
    }

    override fun onDestroy() {
        unregisterReceiver(result)
        super.onDestroy()
    }

    private fun fail(copy: String) {
        terminal = true
        confirmation = null
        spinner.visibility = View.GONE
        message.text = copy
    }

    private fun prepare(uri: Uri) {
        message.text = "Comprobando el paquete y la firma de Google…"
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val job = coroutineContext
                    if (uri.scheme != "content") throw AndroidAutoBundle.WrongFile()
                    val input = contentResolver.openInputStream(uri) ?: throw AndroidAutoBundle.WrongFile()
                    input.use { stream ->
                        AndroidAutoBundle.use(stream, cacheDir, resources.displayMetrics.densityDpi) { payload ->
                            job.ensureActive()
                            AndroidAutoPackage.verify(this@AndroidAutoInstallActivity, payload.base)
                            stage(payload.files) { job.ensureActive() }
                        }
                    }
                }
                if (!terminal) {
                    committed = true
                    message.text = "Confirma la instalación de Android Auto en Android."
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: AndroidAutoBundle.OldVersion) {
                fail("Ya tienes esta versión de Android Auto o una más reciente. Abre los ajustes para iniciar el servidor.")
            } catch (_: AndroidAutoBundle.UnsupportedSdk) {
                fail("Esta versión necesita un Android más reciente. Pulsa «Descargar última versión» para buscar la adecuada.")
            } catch (_: AndroidAutoBundle.WrongAbi) {
                fail("Este archivo es para otro procesador. Elige la variante ARM64.")
            } catch (_: AndroidAutoBundle.WrongFile) {
                fail("El archivo no coincide con Android Auto firmado por Google. Elige el .apkm completo o la APK original.")
            } catch (_: Exception) {
                fail("No se pudo importar el paquete. Comprueba los permisos y el espacio disponible.")
            }
        }
    }

    private fun stage(entries: List<File>, active: () -> Unit) {
        active()
        val installer = packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(AndroidAutoPackage.NAME)
            setSize(entries.sumOf { it.length() })
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
        }
        val id = installer.createSession(params)
        var sent = false
        try {
            installer.openSession(id).use { session ->
                for (entry in entries) {
                    active()
                    entry.inputStream().use { src ->
                        val size = entry.length()
                        session.openWrite(entry.name, 0, size).use { dst ->
                            check(src.copyTo(dst, 65536) == size)
                            session.fsync(dst)
                        }
                    }
                }
                active()
                // Android supplies EXTRA_STATUS and the confirmation intent, so this callback
                // must accept result extras. Its package and random action are fixed here.
                val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                val callback = PendingIntent.getBroadcast(this, id,
                    Intent(resultAction).setPackage(packageName), flags or PendingIntent.FLAG_UPDATE_CURRENT)
                active()
                session.commit(callback.intentSender)
                sent = true
            }
        } finally {
            if (!sent) runCatching { installer.abandonSession(id) }
        }
    }
}
