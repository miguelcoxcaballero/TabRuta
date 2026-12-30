package com.andrerinas.openheadunit.tabruta

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.andrerinas.openheadunit.App
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowBuild
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(application = App::class, shadows = [SignedApplicationShadow::class], sdk = [29, 35, 36])
@LooperMode(LooperMode.Mode.PAUSED)
class AndroidAutoImportTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun importer(allow: Boolean = true, block: (AndroidAutoInstallActivity) -> Unit) {
        ShadowBuild.setSupportedAbis(arrayOf("arm64-v8a", "armeabi-v7a"))
        shadowOf(app.packageManager).setCanRequestPackageInstalls(allow)
        Robolectric.buildActivity(AndroidAutoInstallActivity::class.java).setup().use {
            block(it.get())
            assertTrue(app.packageManager.packageInstaller.mySessions.isEmpty())
        }
    }

    @Test fun unverifiedPackageBlocksImportBeforeRequestingAPermission() {
        app.androidAutoFixture(system = false)
        importer(false) { activity ->
            assertTrue(activity.isFinishing)
            assertNull(shadowOf(activity).nextStartedActivityForResult)
        }
    }

    @Test fun noPermissionStopsBeforeOpeningThePicker() = importer(false) { activity ->
        val shadow = shadowOf(activity)
        val request = shadow.nextStartedActivityForResult
        assertEquals(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, request.intent.action)
        assertEquals("package:" + app.packageName, request.intent.dataString)
        shadow.receiveResult(request.intent, Activity.RESULT_CANCELED, Intent())
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(shadow.nextStartedActivityForResult)
        assertTrue(activity.window.decorView.containsText("No se concedió permiso"))
    }

    @Test fun cancelInPickerLeavesNoPendingSessions() = importer { activity ->
        val shadow = shadowOf(activity)
        val request = shadow.nextStartedActivityForResult
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, request.intent.action)
        assertTrue(request.intent.hasCategory(Intent.CATEGORY_OPENABLE))
        shadow.receiveResult(request.intent, Activity.RESULT_CANCELED, Intent())
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(activity.isFinishing)
    }

    @Test fun wrongDocumentReportsAFailureAndNeverAsksForInstallation() = importer { activity ->
        val shadow = shadowOf(activity)
        val request = shadow.nextStartedActivityForResult
        val uri = Uri.parse("content://test.documents/download/1")
        val done = CountDownLatch(1)
        val stream = object : java.io.ByteArrayInputStream("incorrect file".toByteArray()) {
            override fun close() { super.close(); done.countDown() }
        }
        shadowOf(activity.contentResolver).registerInputStream(uri, stream)
        shadow.receiveResult(request.intent, Activity.RESULT_OK, Intent().setData(uri))
        val main = shadowOf(Looper.getMainLooper())
        main.idle()
        assertTrue(done.await(5, TimeUnit.SECONDS))
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
        while (!activity.window.decorView.containsText("El archivo no coincide") && System.nanoTime() < end) {
            main.idle()
            Thread.yield()
        }
        assertTrue(activity.window.decorView.containsText("El archivo no coincide"))
        assertNull(shadow.nextStartedActivityForResult)
        assertTrue(app.cacheDir.listFiles()!!.none { it.name.startsWith("aa-") })
    }

    private fun View.containsText(part: String): Boolean = when (this) {
        is TextView -> text.contains(part)
        is ViewGroup -> (0 until childCount).any { getChildAt(it).containsText(part) }
        else -> false
    }
}
