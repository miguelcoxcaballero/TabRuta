pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io") {
            content { includeGroup("com.github.topjohnwu.libsu") }
        }
    }
}

rootProject.name = "TabRuta"
include(":app", ":contract")

// Materialize the exact, checksummed AGPL source tree before Android Studio sync.
val python = providers.environmentVariable("PYTHON").orElse(
    if (System.getProperty("os.name").startsWith("Windows")) "python" else "python3"
)
val prepared = providers.exec {
    workingDir(rootDir)
    commandLine(python.get(), "scripts/prepare_engine.py")
}
prepared.result.get().assertNormalExitValue()
