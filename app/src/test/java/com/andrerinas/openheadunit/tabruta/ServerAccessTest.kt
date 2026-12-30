package com.andrerinas.openheadunit.tabruta

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.main.MainActivity
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.time.Duration

/** Android Accessibility nodes in an isolated package-manager fixture. No system permissions granted. */
@Suppress("DEPRECATION")
@RunWith(RobolectricTestRunner::class)
@Config(application = App::class, shadows = [SignedApplicationShadow::class], sdk = [29, 36])
@LooperMode(LooperMode.Mode.PAUSED)
class ServerAccessTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val aa = AndroidAutoPackage.NAME
    private val settings = "$aa.companion.settings.DefaultSettingsActivity"
    private lateinit var driver: ServerAccessService
    private val helper get() = shadowOf(driver as AccessibilityService)
    private val clicks = mutableListOf<String>()
    private val completed = mutableListOf<ServerResult>()
    private var starts = 0
    private fun advance(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @Before fun setup() {
        app.androidAutoFixture()
        TabletProfile.accept(app, App.provide(app).settings)
        TabletExecution.select(app, true)
        val target = ComponentName(aa, settings)
        val packages = shadowOf(app.packageManager)
        val info = packages.addActivityIfNotPresent(target).apply { exported = true }
        packages.addOrUpdateActivity(info)
        packages.addIntentFilterForActivity(target, IntentFilter("$aa.SETTINGS").apply { addCategory(Intent.CATEGORY_DEFAULT) })
        driver = Robolectric.buildService(ServerAccessService::class.java).create().get()
        ServerControl.bind(driver)
    }

    @After fun cleanup() {
        driver.cancel()
        ServerControl.unbind(driver)
        ServerControl.disable(app)
        TabletExecution.reset()
        ChargeToConnect.receiverCreated()
    }

    private fun request(action: ServerAction) {
        driver.operate(action, { starts++ }, { completed += it })
    }

    private fun open(action: ServerAction) {
        ServerControl.enable(app)
        request(action)
        val settingsPage = shadowOf(app).nextStartedActivity
        assertEquals("launched settings, result=$completed", ComponentName(aa, settings), settingsPage?.component)
        assertEquals("$aa.SETTINGS", settingsPage.action)
    }

    private fun node(name: String, pkg: String = aa, clickable: Boolean = true) =
        AccessibilityNodeInfo.obtain().apply {
            packageName = pkg
            text = name
            isVisibleToUser = true
            isEnabled = true
            isClickable = clickable
            shadowOf(this).setOnPerformActionListener { action, _ ->
                assertEquals(AccessibilityNodeInfo.ACTION_CLICK, action)
                clicks += name
                true
            }
        }

    private fun display(root: AccessibilityNodeInfo, type: String = settings) {
        helper.setRootInActiveWindow(root)
        driver.onAccessibilityEvent(AccessibilityEvent.obtain(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED).apply {
            packageName = aa
            className = type
            eventTime = SystemClock.uptimeMillis()
        })
        advance(1)
    }

    @Test fun thePermissionAloneCannotOpenGoogleOrUseAButton() {
        request(ServerAction.START)
        display(node("Start head unit server"))
        assertEquals(listOf(ServerResult.ACCESS), completed)
        assertNull(shadowOf(app).nextStartedActivity)
        assertTrue(clicks.isEmpty())
    }

    @Test fun onlyTapExactVisibleCommandsAndReturnAfterStarting() {
        open(ServerAction.START)
        display(node("Weitere Optionen"))
        val row = node("row")
        shadowOf(row).addChild(node("Server für Infotainmentsystem starten", clickable = false))
        display(row, "android.widget.PopupWindow")
        advance(290)
        display(node("Weitere Optionen"))
        advance(560)
        assertEquals(listOf("Weitere Optionen", "row"), clicks)
        assertEquals(listOf(ServerResult.DONE), completed)
        assertEquals(1, starts)
        assertEquals(MainActivity::class.java.name, shadowOf(app).nextStartedActivity?.component?.className)
        assertTrue(helper.globalActionsPerformed.isEmpty())
    }

    @Test fun recoverAnAlreadyRunningButSilentServerViaTheActualCommandDriver() {
        open(ServerAction.RESTART)
        display(node("More options"))
        display(node("Stop head unit server"), "android.widget.PopupWindow")
        advance(250)
        display(node("More options"))
        advance(1_100)
        display(node("Start head unit server"), "android.widget.PopupWindow")
        advance(240)
        display(node("More options"))
        advance(600)
        assertEquals(listOf("More options", "Stop head unit server", "More options", "Start head unit server"), clicks)
        assertEquals(listOf(ServerResult.DONE), completed)
        assertEquals(1, starts)
    }

    @Test fun confirmStopWithTheNewStartItemAndDoNotClickIt() {
        open(ServerAction.STOP)
        display(node("Parar servidor unidad principal"))
        display(node("Más opciones"))
        advance(710)
        display(node("Iniciar servidor de la unidad principal"), "android.widget.PopupWindow")
        advance(350)
        assertEquals(listOf("Parar servidor unidad principal", "Más opciones"), clicks)
        assertEquals(listOf(ServerResult.DONE), completed)
        assertEquals(0, starts)
    }

    @Test fun foreignAppsAndDeveloperDialogsAreNeverOperated() {
        open(ServerAction.RESTART)
        display(node("Stop head unit server", "org.example"))
        assertTrue(clicks.isEmpty())
        assertEquals(listOf(ServerResult.INTERRUPTED), completed)
        assertNull(shadowOf(app).nextStartedActivity)
        open(ServerAction.START)
        display(node("More options"), "android.app.AlertDialog")
        advance(8_000)
        assertTrue(clicks.isEmpty())
        assertEquals(2, completed.size)
        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test fun cancelAndDuplicateLabelsCannotSendALateCommand() {
        open(ServerAction.START)
        driver.cancel()
        display(node("Start head unit server"))
        assertTrue(clicks.isEmpty())
        open(ServerAction.STOP)
        val root = node("")
        shadowOf(root).addChild(node("Stop head unit server"))
        shadowOf(root).addChild(node("Stop head unit server"))
        display(root)
        advance(6_000)
        assertTrue(clicks.isEmpty())
        assertEquals(listOf(ServerResult.MENU), completed)
    }

    @Test fun aLockedScreenNeverReceivesAnActionOrAWindowLaunch() {
        ServerControl.enable(app)
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)
        request(ServerAction.START)
        advance(3_000)
        assertEquals(listOf(ServerResult.LOCKED), completed)
        assertNull(shadowOf(app).nextStartedActivity)
        assertTrue(clicks.isEmpty())
    }
}
