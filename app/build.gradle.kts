import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    kotlin("android")
}

val engine = rootProject.file(".engine/src/app/src")
val emulator = providers.gradleProperty("emulator").isPresent
// Central updater only. The installer/provider are frozen. tools/sync.py is the only writer.
val updaterRoot = rootProject.file("vendor/inhouse-services-updater")
val verifyUpdater = tasks.register<Exec>("verifyInhouseUpdater") {
    workingDir(rootProject.projectDir)
    commandLine("python3", updaterRoot.resolve("verify.py"), rootProject.projectDir)
}
val updaterAssets = tasks.register<Sync>("bundleInhouseUpdater") {
    dependsOn(verifyUpdater)
    from(updaterRoot.resolve("android")) { into("java/com/inhouse/services/updater") }
    from(updaterRoot.resolve("web")) { into("assets/updates") }
    into(layout.buildDirectory.dir("generated/inhouse-updater"))
}
// Keep the receiver's regression suites for the specific features exposed on the tablet.
val projectionTests = tasks.register<Sync>("projectionTests") {
    from(engine.resolve("test/java")) {
        val suites = listOf(
            "TouchCoordinateMapper", "GestureOutcomePolicy", "GestureDistances", "HomePrimaryPolicy",
            "ScreenOrientationPolicy", "ProjectionGeometryPolicy", "VideoFitPolicy", "VideoFallbackPolicy",
            "AnnouncedDensityPolicy", "ProjectionCanvasPolicy", "MarginStrategyPolicy", "NegotiatedResolutionPolicy",
            "HeadUnitScreenConfigSessionShape", "AudioSinkCodecPolicy", "GalAudioReserve", "MicrophonePolicy",
            "AudioSinkSetupPolicy", "AudioWriteLoop", "AudioTrackBufferSizing", "AudioMixerRender", "AudioJitterBufferPolicy",
            "AudioRoutingPolicy", "AudioSinkHealthMonitor", "GalAudioPlayout", "UsbPermissionAskPolicy",
            "UsbAccessoryHandoffPolicy", "UsbAttachActivityPolicy", "UsbSelectionPolicy", "UsbPermissionAsks",
            "UsbPlugInPolicy", "UsbAttachPolicy", "HfpSlcInitiator", "NativeDriverSelectionPolicy",
            "WakePlanPolicy", "BluetoothWakePolicy", "HfpAtResponder", "HfpServiceRecordPolicy",
            "AudioSinkAnnouncementPolicy", "BluetoothAnnouncePolicy", "ForegroundServiceTypePolicy",
            "ServiceStartPolicy", "LauncherProjectionResumePolicy", "PhoneExitQuietPolicy",
            "MicrophoneWriteFailure", "MicrophoneForegroundClaim", "GalAudioFormat", "VideoCodecSession",
            "CodecConfigScanner", "CodecInputSizePolicy", "CodecTypeSelectionPolicy", "SinkQueueOverflowPolicy",
            "MicCaptureRatePolicy", "MicCaptureRetirement", "PhoneSilence", "P2pGroupIdentityPolicy",
            "P2pBssidSourcePolicy", "P2pTeardownTracker", "P2pStateChangePolicy", "P2pCreateWedgePolicy",
            "P2pInterfaceChurnPolicy", "P2pStackWedgePolicy", "P2pChannelClosePolicy", "P2pIdentityEditPolicy",
            "P2pIdentityRotationPolicy", "P2pInterfaceNamePolicy", "NativeAaHandshakeManager", "NativeAaAutoTcpGate",
            "NativeAaWakeDamagePolicy", "NativeAaDiscoveryResume", "VideoCodecNegotiationPolicy", "VideoSurfaceRetirement"
        )
        include(suites.map { "**/${it}Test.kt" })
        include("**/GalTestFixtures.kt")
        // Some suites inspect the engine source or sample H.264 / H.265 frames from res/raw.
        filesMatching(listOf("**/AnnouncedDensityPolicyTest.kt", "**/VideoCodecSessionTest.kt",
            "**/CodecTypeSelectionPolicyTest.kt")) {
            filter { line: String -> line.replace("File(\"src/main/", "File(\"../.engine/src/app/src/main/") }
        }
    }
    into(layout.buildDirectory.dir("generated/projection-tests"))
}
val notices = tasks.register<Sync>("bundleNotices") {
    from(rootProject.projectDir) {
        include("LICENSE", "CHANGELOG.md", "COPYRIGHT_MICHAEL_REID_GPLv3AFFERO.txt", "NOTICE.md")
    }
    from(engine.resolve("main/cpp/ffmpeg")) {
        include("COPYING.LGPLv2.1", "FFMPEG_LICENSE.md", "README.md")
        into("licenses/ffmpeg")
    }
    into(layout.buildDirectory.dir("generated/notices"))
}

android {
    namespace = "com.andrerinas.openheadunit"
    compileSdk = 36
    ndkVersion = "29.0.14206865"
    buildFeatures {
        buildConfig = true
        aidl = true
    }

    androidResources.localeFilters += listOf("es", "en")
    defaultConfig {
        applicationId = "io.github.miguelcoxcaballero.tabruta"
        minSdk = 29
        targetSdk = 36
        versionCode = 11
        versionName = "1.1.9"
        ndk { abiFilters += if (emulator) "x86_64" else "arm64-v8a" }

        buildConfigField("String", "AVAILABLE_LOCALES", "\"es\"")
        buildConfigField("String", "GIT_SHA", "\"TabRuta 1.1.8 / OHU dd8e61c\"")
        buildConfigField("String", "FLAVOR", "\"tabruta\"")
    }
    externalNativeBuild {
        cmake {
            path = engine.resolve("main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    sourceSets {
        getByName("main") {
            java.srcDir(layout.buildDirectory.dir("generated/inhouse-updater/java"))
            assets.srcDir(layout.buildDirectory.dir("generated/inhouse-updater/assets"))
            java.srcDirs(engine.resolve("main/java"), engine.resolve("playstore/java"))
            res.srcDir(engine.resolve("main/res"))
            aidl.srcDir(engine.resolve("main/aidl"))
            jniLibs.srcDir(engine.resolve("main/jniLibs"))
            assets.srcDir(engine.resolve("main/assets"))
            assets.srcDir(layout.buildDirectory.dir("generated/notices"))
        }
        getByName("test") {
            java.srcDir(layout.buildDirectory.dir("generated/projection-tests"))
            resources.srcDir(engine.resolve("test/resources"))
        }
    }

    if (System.getenv("TABRUTA_KEYSTORE") != null) {
        signingConfigs.create("personal") {
            storeFile = file(requireNotNull(System.getenv("TABRUTA_KEYSTORE")))
            keyAlias = "tabruta"
            enableV1Signing = false
            enableV2Signing = true
            enableV3Signing = true
            storePassword = requireNotNull(System.getenv("TABRUTA_STORE_PASSWORD"))
            keyPassword = System.getenv("TABRUTA_KEY_PASSWORD") ?: storePassword
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-project.txt")
            signingConfig = signingConfigs.findByName("personal")
        }
    }

    testOptions { unitTests.isIncludeAndroidResources = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }

    packaging.resources.excludes += setOf(
        "META-INF/DEPENDENCIES", "META-INF/*.kotlin_module"
    )
    packaging.resources.merges += setOf(
        "META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/license.txt", "META-INF/notice.txt",
        "META-INF/ASL2.0"
    )
    lint {
        // Upstream's pre-AndroidX callback graph has unbounded traversal in Fragment 1.6.
        disable += setOf("FragmentLiveDataObserve", "FragmentBackPressedCallback", "FragmentAddMenuProvider")
        // The shared Android Auto public example identity ships in the upstream receiver.
        disable += "PackagedPrivateKey"
    }
}

dependencies {
    implementation(project(":contract"))
    implementation("org.conscrypt:conscrypt-android:2.6.1")
    implementation("org.bouncycastle:bcprov-jdk18on:1.79")
    implementation("com.google.protobuf:protobuf-java:3.25.5")
    implementation("androidx.activity:activity-ktx:1.8.2")
    implementation("androidx.fragment:fragment-ktx:1.6.2")
    implementation("androidx.media:media:1.6.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("com.google.android.material:material:1.10.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("androidx.startup:startup-runtime:1.1.1")
    implementation("com.google.android.gms:play-services-nearby:19.3.0")
    implementation("androidx.lifecycle:lifecycle-extensions:2.2.0")
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.6.2")
    implementation("androidx.multidex:multidex:2.0.1")
    implementation("androidx.navigation:navigation-fragment-ktx:2.3.5")
    implementation("androidx.navigation:navigation-ui-ktx:2.3.5")
    implementation("com.linkedin.dexmaker:dexmaker:2.28.3")
    implementation("com.github.bumptech.glide:glide:4.16.0")
    implementation("com.google.zxing:core:3.5.3")
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    implementation("com.github.topjohnwu.libsu:core:6.0.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation("org.mockito.kotlin:mockito-kotlin:4.1.0")
    testImplementation("org.mockito:mockito-core:5.14.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.7.3")
}

configurations.configureEach {
    if (name.endsWith("UnitTestRuntimeClasspath")) {
        exclude(group = "org.conscrypt", module = "conscrypt-android")
    }
}
kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_1_8) } }

// SourceSet assets do not infer a dependency on Sync. Prepare legal files before any variant.
tasks.named("preBuild").configure { dependsOn(notices, updaterAssets) }

tasks.matching { it.name.contains("UnitTest") && (it.name.startsWith("compile") || it.name.startsWith("pre")) }
    .configureEach { dependsOn(projectionTests) }

tasks.withType<Test>().configureEach {
    maxHeapSize = "2g"
    for (name in listOf("https.proxyHost", "https.proxyPort", "javax.net.ssl.trustStore",
        "robolectric.dependency.repo.url", "robolectric.dependency.dir")) {
        System.getProperty(name)?.let { systemProperty(name, it) }
    }
}
