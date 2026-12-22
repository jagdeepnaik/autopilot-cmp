import org.jetbrains.compose.desktop.application.dsl.TargetFormat

// The desktop app shell: the JVM, Compose Desktop, hot reload and the installer formats (dmg, msi, deb). The shell sets
// its main class, package name and bundle ID, icons, version values, JVM options, runtime modules and its dependency
// on `:shared`. The Windows Smart App Control fixes stay in the shell: they are this product's own.

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose.hot-reload")
}

val catalog = extensions.getByType<VersionCatalogsExtension>().named("libs")

dependencies {
    "implementation"(compose.desktop.currentOs)
    "implementation"(catalog.findLibrary("kotlinx-coroutinesSwing").get())
}

compose.desktop {
    application {
        buildTypes.release.proguard {
            // Shrinking is off until the dependency graph is known to survive it.
            isEnabled.set(false)
        }

        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
        }
    }
}
