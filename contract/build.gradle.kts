import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.library")
    kotlin("android")
}

android {
    compileSdk = 36
    namespace = "com.andrerinas.openheadunit.contract"
    defaultConfig { minSdk = 29 }
    sourceSets["main"].setRoot("../.engine/src/contract/src/main")
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
}
kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_1_8) } }
