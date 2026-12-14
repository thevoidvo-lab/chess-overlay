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
        // chesslib (bhlangonijr) hanya tersedia di JitPack
        maven { url = uri("https://jitpack.io") }
    }
}

rootProject.name = "chess-overlay"
include(":app")
