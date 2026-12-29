package com.andrerinas.openheadunit.tabruta

import android.Manifest
import android.content.Context
import android.os.Build
import com.andrerinas.openheadunit.connection.wifi.WifiLauncherMode
import com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.NativeStrategy
import com.andrerinas.openheadunit.main.OnboardingActivity
import com.andrerinas.openheadunit.utils.Settings
import com.andrerinas.openheadunit.utils.SystemOptimizer

/** Profiles describe preferred input, never a promise about the phone's encoder. */
enum class Picture(val title: String, val size: Settings.Resolution, val codec: String, val fps: Int) {
    ADAPTIVE("Automática", Settings.Resolution.AUTO, "Auto", 60),
    SHARP("1440p · H.265", Settings.Resolution._2560x1440, "H.265", 60),
    BALANCED("1080p · H.264", Settings.Resolution._1920x1080, "H.264", 60),
    SAFE("720p · H.264", Settings.Resolution._1280x720, "H.264", 30);

    fun applyTo(s: Settings) {
        s.resolutionId = size.id
        s.fpsLimit = fps
        s.videoCodec = codec
        s.forceSoftwareDecoding = false
        s.videoProfileStarvationCapStored = false
        s.videoProfileStarvationCapLinks = emptySet()
        s.fullscreenMode = Settings.FullscreenMode.IMMERSIVE
        s.pixelAspectRatioE4 = 10000 // The receiver derives the pixel shape from the window.
        s.dpiPixelDensity = 0
        s.dpiAutoLayout = ""
    }

    companion object {
        fun current(s: Settings) = entries.firstOrNull { it.size.id == s.resolutionId } ?: ADAPTIVE
    }
}

enum class Link { USB, WIRELESS, SERVER }

/** Install once before App creates the codec or starts the receiver service. */
object TabletProfile {
    private const val PREFS = "tabruta"
    private const val REVISION = "tablet-profile"
    private const val MIC_PROMPT = "mic-prompted"
    private const val NOTICE_PROMPT = "notice-prompted"

    fun install(context: Context, s: Settings) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getInt(REVISION, 0) >= 1) return
        s.appLanguage = "es"
        s.projectionPlatform = Settings.ProjectionPlatform.ANDROID_AUTO
        s.vehicleDisplayName = "TabRuta"
        s.nativeAaIgnoreExternalBt = true
        s.screenOrientation = Settings.ScreenOrientation.LANDSCAPE
        s.displaySizePreset = SystemOptimizer.DisplaySizePreset.LARGE_11_PLUS.name
        s.viewMode = Settings.ViewMode.SURFACE
        s.videoFitMode = Settings.VideoFitMode.FILL
        Picture.ADAPTIVE.applyTo(s)
        s.enableAudioSink = true
        s.mapsAudioOnly = false
        s.useHeadUnitMicrophone = true
        s.useAacAudio = false
        s.useAAudioOutput = false
        s.micEchoCanceler = true
        s.micNoiseSuppressor = true
        s.useGpsForNavigation = false // Use the phone's location by default.
        s.autoStartOnBoot = false
        s.autoStartOnUsb = false
        s.exitStopsEverything = true
        s.listenForUsbDevices = true
        s.usbConnectOnPlugIn = false
        s.renameNoticeShown = true
        s.homePagesHintShown = true
        select(s, Link.USB)
        prefs.edit().putInt(REVISION, 1).apply()
    }

    fun accept(context: Context, s: Settings) {
        // This is reached only from the user's positive action in the safety dialog.
        s.hasAcceptedDisclaimer = true
        s.hasCompletedSetupWizard = true
        s.onboardingVersion = OnboardingActivity.CURRENT_ONBOARDING_VERSION
        s.usbConnectOnPlugIn = true
        Settings.syncUsbConnectOnPlugInToDeviceStorage(context, true)
    }

    fun select(s: Settings, link: Link) {
        s.wifiConnectionMode = if (link == Link.SERVER) WifiLauncherMode.MANUAL else WifiLauncherMode.NATIVE
        s.nativeApStrategy = NativeStrategy.WIFI_DIRECT
        s.connectionModes = when (link) {
            Link.USB -> setOf(Settings.ConnectionMode.USB)
            else -> setOf(Settings.ConnectionMode.USB, Settings.ConnectionMode.WIFI)
        }
    }

    fun wirelessPermissions(sdk: Int): List<String> = buildList {
        add(Manifest.permission.BLUETOOTH_CONNECT)
        add(Manifest.permission.BLUETOOTH_SCAN)
        add(Manifest.permission.BLUETOOTH_ADVERTISE)
        if (sdk >= 33) add(Manifest.permission.NEARBY_WIFI_DEVICES) else {
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    /** Denial of voice or notification access must never prevent navigation. */
    fun permissions(context: Context, s: Settings, link: Link): List<String> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return buildList {
            if (link == Link.WIRELESS) addAll(wirelessPermissions(Build.VERSION.SDK_INT))
            if (s.useHeadUnitMicrophone && !prefs.getBoolean(MIC_PROMPT, false)) {
                add(Manifest.permission.RECORD_AUDIO)
            }
            if (Build.VERSION.SDK_INT >= 33 && !prefs.getBoolean(NOTICE_PROMPT, false)) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    fun rememberRequests(context: Context, asked: Collection<String>) {
        val edit = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        if (Manifest.permission.RECORD_AUDIO in asked) edit.putBoolean(MIC_PROMPT, true)
        if (Manifest.permission.POST_NOTIFICATIONS in asked) edit.putBoolean(NOTICE_PROMPT, true)
        edit.apply()
    }
}
