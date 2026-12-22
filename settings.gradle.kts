rootProject.name = "AutoPilot"

pluginManagement {
    includeBuild("build-logic")
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

include(":shared")
include(":androidApp")
include(":desktopApp")
// The reusable platform: core modules (and foundation modules, when an app needs them).
apply(from = "platform.settings.gradle.kts")

include(":autopilot:automation")
include(":autopilot:localbridge")
include(":autopilot:database")
include(":feature:shared")
include(":feature:home")
include(":feature:activity")
include(":feature:settings")
include(":feature:monitor")
include(":autopilot:network")
include(":autopilot:navigation")
