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
        // JitPack hosts Tesseract4Android (cz.adaptech / adaptech-cz), used for offline Arabic OCR.
        maven(url = "https://jitpack.io")
    }
}

rootProject.name = "ClearScanner"
include(":app")
