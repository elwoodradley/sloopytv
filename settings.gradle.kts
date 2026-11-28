pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // ~/.m2: artifacts fetched with curl when the JVM cannot reach the network (2026-11-01).
        mavenLocal()
    }
}

rootProject.name = "sloopytv"
include(":core")
// The Android app needs the Android SDK. A machine without one (the Linux desktop build) still
// builds :core and :desktop; with ANDROID_HOME or local.properties set, nothing changes.
val hasAndroidSdk = System.getenv("ANDROID_HOME") != null || System.getenv("ANDROID_SDK_ROOT") != null ||
    file("local.properties").let { it.exists() && it.readText().contains("sdk.dir") }
if (hasAndroidSdk) include(":app")
include(":desktop")
