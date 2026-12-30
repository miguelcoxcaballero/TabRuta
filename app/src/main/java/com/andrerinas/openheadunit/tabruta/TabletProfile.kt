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
    BALANCED("Equilibrada · 1080p", Settings.Resolution._1920x1080, "H.264", 60),
    COOL("Menos consumo · 720p", Settings.Resolution._1280x720, "H.264", 60),
    SHARP("Máxima nitidez · 1440p", Settings.Resolution._2560x1440, "H.265", 60),
    ADAPTIVE("Automática", Settings.Resolution.AUTO, "Auto", 60),
    SAFE("Compatibilidad · 720p", Settings.Resolution._1280x720, "H.264", 30);

    fun applyTo(s: Settings) {
        s.resolutionId = size.id
        s.fpsLimit = fps
        s.videoCodec = codec
        s.forceSoftwareDecoding = false
        s.viewMode = Settings.ViewMode.SURFACE
        s.debugVideoLowLatency = fps == 60
        s.videoProfileStarvationCapStored = false
        s.videoProfileStarvationCapLinks = emptySet()
        s.fullscreenMode = Settings.FullscreenMode.IMMERSIVE
        s.pixelAspectRatioE4 = 10000 // The receiver derives the pixel shape from the window.
        s.dpiPixelDensity = 0
        s.dpiAutoLayout = ""
    }

    companion object {
        fun current(s: Settings) = entries.firstOrNull { it.size.id == s.resolutionId && it.fps == s.fpsLimit } ?: ADAPTIVE
    }
}

enum class Link { USB, WIRELESS, SERVER, LOCAL }

/** Install once before App creates the codec or starts the receiver service. */
object TabletProfile {
    private const val PREFS = "tabruta"
    private const val REVISION = "tablet-profile"
    private const val MIC_PROMPT = "mic-prompted"
    private const val NOTICE_PROMPT = "notice-prompted"

    /** First boot only. These Galaxy tablets have 60 Hz panels and older mobile decoders. */
    fun initialPicture(model: String): Picture {
        val name = model.uppercase(java.util.Locale.ROOT)
        return if (listOf("SM-T720", "SM-T725", "SM-T727", "SM-P610", "SM-P615", "SM-P617",
                "SM-P613", "SM-P619", "SM-P620", "SM-P625", "SM-P627").any(name::startsWith)) {
            Picture.COOL
        } else Picture.BALANCED
    }

    fun install(context: Context, s: Settings) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val revision = prefs.getInt(REVISION, 0)
        if (revision >= 2) return
        if (revision == 1) {
            // A failed 1.0 attempt left Wi-Fi armed. Do not retry its broken group on every
            // launch, or reset the user's audio, display, consent or successful pairing.
            if (s.wifiConnectionMode == WifiLauncherMode.NATIVE &&
                (s.connectionIssueBssidAtEpochMs > 0L || s.nativeProvenPhones.isEmpty())) {
                select(s, Link.USB)
            }
            if (Picture.current(s) == Picture.ADAPTIVE) {
                val largeControls = s.dpiPixelDensity > 0
                val preset = initialPicture(Build.MODEL)
                preset.applyTo(s)
                if (largeControls) s.dpiPixelDensity = if (preset == Picture.COOL) 210 else 265
            } else {
                s.debugVideoLowLatency = s.fpsLimit == 60
            }
            prefs.edit().putInt(REVISION, 2).apply()
            return
        }
        s.appLanguage = "es"
        s.projectionPlatform = Settings.ProjectionPlatform.ANDROID_AUTO
        s.vehicleDisplayName = "TabRuta"
        s.nativeAaIgnoreExternalBt = true
        s.screenOrientation = Settings.ScreenOrientation.LANDSCAPE
        s.displaySizePreset = SystemOptimizer.DisplaySizePreset.LARGE_11_PLUS.name
        s.viewMode = Settings.ViewMode.SURFACE
        s.videoFitMode = Settings.VideoFitMode.FILL
        initialPicture(Build.MODEL).applyTo(s)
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
        prefs.edit().putInt(REVISION, 2).apply()
    }

    fun accept(context: Context, s: Settings) {
        // This is reached only from the user's positive action in the safety dialog.
        s.hasAcceptedDisclaimer = true
        s.hasCompletedSetupWizard = true
        s.onboardingVersion = OnboardingActivity.CURRENT_ONBOARDING_VERSION
        s.usbConnectOnPlugIn = true
        Settings.syncUsbConnectOnPlugInToDeviceStorage(context, true)
    }

    fun select(s: Settings, link: Link, strategy: NativeStrategy = NativeStrategy.WIFI_DIRECT) {
        if (link == Link.LOCAL) {
            s.connectionModes = setOf(Settings.ConnectionMode.SELF)
            return
        }
        s.wifiConnectionMode = if (link == Link.SERVER) WifiLauncherMode.MANUAL else WifiLauncherMode.NATIVE
        if (link == Link.WIRELESS) {
            s.useSystemHotspot = false
            s.nativeApStrategy = strategy
        }
        s.connectionModes = when (link) {
            Link.USB -> setOf(Settings.ConnectionMode.USB)
            else -> setOf(Settings.ConnectionMode.USB, Settings.ConnectionMode.WIFI)
        }
    }

    fun wirelessPermissions(sdk: Int): List<String> = buildList {
        if (sdk >= 31) {
            add(Manifest.permission.BLUETOOTH_CONNECT)
            add(Manifest.permission.BLUETOOTH_SCAN)
            add(Manifest.permission.BLUETOOTH_ADVERTISE)
        }
        if (sdk >= 33) add(Manifest.permission.NEARBY_WIFI_DEVICES)
        // Android 13+ moved P2P to Nearby devices. Looking up the active group's Wi-Fi
        // beacon when a vendor redacts its address still uses the location permission.
        add(Manifest.permission.ACCESS_COARSE_LOCATION)
        add(Manifest.permission.ACCESS_FINE_LOCATION)
    }

    fun requiredRadioPermissions(sdk: Int) = wirelessPermissions(sdk).filterNot {
        sdk >= 33 && (it == Manifest.permission.ACCESS_COARSE_LOCATION ||
            it == Manifest.permission.ACCESS_FINE_LOCATION)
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
