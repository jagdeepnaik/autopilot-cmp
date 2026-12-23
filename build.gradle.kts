import org.jetbrains.compose.ComposeExtension
import org.jetbrains.compose.resources.ResourcesExtension

plugins {
    // this is necessary to avoid the plugins to be loaded multiple times
    // in each subproject's classloader
    alias(libs.plugins.androidApplication) apply false
    alias(libs.plugins.androidLibrary) apply false
    alias(libs.plugins.composeHotReload) apply false
    alias(libs.plugins.composeMultiplatform) apply false
    alias(libs.plugins.composeCompiler) apply false
    alias(libs.plugins.kotlinMultiplatform) apply false
    alias(libs.plugins.kotlinJvm) apply false
    alias(libs.plugins.androidKotlinMultiplatformLibrary) apply false
    alias(libs.plugins.androidLint) apply false
    alias(libs.plugins.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.androidx.room) apply false
    alias(libs.plugins.spotless)
    alias(libs.plugins.detekt)
}

/*
 * Formatting (AGENTS.md, Code style and formatting): ktlint with the official Kotlin conventions, its settings in
 * .editorconfig (4 spaces, 120 characters). `./dev format` rewrites, `./dev check` refuses unformatted code.
 */
spotless {
    val ktlintVersion = libs.versions.ktlint.get()
    kotlin {
        target("**/*.kt")
        targetExclude("**/build/**", "**/.gradle/**", "private/**")
        ktlint(ktlintVersion)
    }
    kotlinGradle {
        target("*.gradle.kts", "**/*.gradle.kts")
        targetExclude("**/build/**", "**/.gradle/**", "private/**")
        ktlint(ktlintVersion)
    }
}

// detekt: Kotlin code rules over every module's own sources, on detekt's defaults plus detekt.yml. Findings that
// existed when it was added are in detekt-baseline.xml, so only new ones fail. The baseline only shrinks (C08).
detekt {
    buildUponDefaultConfig = true
    parallel = true
    config.setFrom(files("detekt.yml"))
    baseline = file("detekt-baseline.xml")
    source.setFrom(
        fileTree(rootDir) {
            include("core/*/src/*/kotlin/**/*.kt", "autopilot/*/src/*/kotlin/**/*.kt")
            include("feature/*/src/*/kotlin/**/*.kt", "shared/src/*/kotlin/**/*.kt")
            include("androidApp/src/*/kotlin/**/*.kt", "desktopApp/src/*/kotlin/**/*.kt")
            exclude("**/build/**")
        },
    )
}

/**
 * The app uses Semantic Versioning plus immutable build identity. The visible desktop version is
 * compact, while the technical identity remains valid SemVer build metadata:
 *   visible:   <release> (<count> · <short commit>)
 *   technical: <release>+build.<count>.g<short commit>
 *
 * Example: 1.1.0 (104 · 4614d49) / 1.1.0+build.104.g4614d49. The release version is shared by
 * every platform; the build number and commit identify the exact source used for a desktop build.
 * Windows MSI cannot carry
 * SemVer build metadata, so its numeric package version is kept separately as <major>.<minor>.<build>.
 */
val releaseVersion: String = libs.versions.versionName.get()
val (major, minor, patch) = releaseVersion.split('.').map(String::toInt).also {
    check(it.size == 3) { "versionName must be MAJOR.MINOR.PATCH, got $releaseVersion" }
}
val buildNumber: Int = run {
    val commits = providers.exec {
        commandLine("git", "rev-list", "--count", "HEAD")
        isIgnoreExitValue = true
    }.standardOutput.asText.get().trim().toIntOrNull()
        ?: error("The desktop version needs the Git history: run the build inside a full Git checkout.")
    check(commits in 1..65535) { "Desktop build number $commits is out of range" }
    commits
}
val gitCommit: String = providers.exec {
    commandLine("git", "rev-parse", "--short=7", "HEAD")
    isIgnoreExitValue = true
}.standardOutput.asText.get().trim().takeIf { it.matches(Regex("[0-9a-fA-F]{7}")) }
    ?: error("The desktop version needs the Git commit: run the build inside a full Git checkout.")
// Shown to people: version and build only; the commit stays in desktopBuildIdentity for diagnostics (owner request,
// 5 December 2026).
val desktopVersion = "$releaseVersion ($buildNumber)"
val desktopBuildIdentity = "$releaseVersion+build.$buildNumber.g$gitCommit"
val desktopPackageVersion = "$major.$minor.$buildNumber"
check(major in 0..255 && minor in 0..255 && buildNumber in 1..65535) {
    "Desktop package version $desktopPackageVersion is out of range"
}
extra["desktopVersion"] = desktopVersion
extra["desktopBuildIdentity"] = desktopBuildIdentity
extra["desktopPackageVersion"] = desktopPackageVersion

/*
 * Dependency locking of what ships (decision C09): the lockfiles of these classpaths are the library list OSV-Scanner
 * reads (`./dev security code`; `./dev security locks` rewrites them). Lenient, because the desktop classpath names the
 * operating system it is built on (macOS, Windows, Linux) and a lockfile written on the Mac must not stop the others.
 */
val shippedClasspaths = mapOf(
    ":androidApp" to "releaseRuntimeClasspath",
    ":desktopApp" to "runtimeClasspath",
    ":shared" to "iosArm64CompileKlibraries",
)
shippedClasspaths.forEach { (path, classpath) ->
    project(path) {
        dependencyLocking.lockMode.set(LockMode.LENIENT)
        configurations.matching { it.name == classpath }.configureEach {
            resolutionStrategy.activateDependencyLocking()
        }
    }
}

/*
 * core:ui is an exact copy of the template, and its AppIcon imports the generated `Res` from the
 * package the template's root project name produces. Pinning that package here lets the copy stay
 * byte-identical while this project keeps its own name.
 */
project(":core:ui") {
    plugins.withId("org.jetbrains.compose") {
        val compose = extensions.getByType<ComposeExtension>() as ExtensionAware
        compose.extensions.configure<ResourcesExtension> {
            packageOfResClass = "zynk.core.ui.generated.resources"
        }
    }
}

/**
 * The module layers (docs: private/docs/foundation/01_MODULE_LAYERS.md). A module uses only the layers before it:
 *
 *     shells -> shared (composition) -> feature:* -> autopilot:* -> foundation:* -> core:*
 *
 * `core:*` modules use only the core modules the `coreAllowed` map lists, so core stays a set of leaves; a concrete
 * feature never uses another concrete feature (`feature:shared` is the only shared one).
 */
val coreAllowed: Map<String, Set<String>> = mapOf(
    ":core:logger" to setOf(":core:common"),
    ":core:network" to setOf(":core:common"),
    ":core:notifications" to setOf(":core:common"),
    ":core:persistence" to setOf(":core:common", ":core:logger"),
    ":core:ui" to setOf(":core:common"),
    ":core:testing-ui" to setOf(":core:shell", ":core:ui"),
    ":core:shell" to setOf(":core:ui", ":core:common"),
)

tasks.register("verifyFeatureModuleBoundaries") {
    group = "verification"
    description = "Rejects module dependencies that go against the layers: core, foundation, autopilot, feature."
    notCompatibleWithConfigurationCache("Scans module build scripts when the task executes.")
    doLast {
        val dependency = Regex("""project\("(:[^"]+)"\)""")
        fun layer(path: String) = path.removePrefix(":").substringBefore(':')
        val violations = mutableListOf<String>()
        fileTree(projectDir) {
            include(
                "core/*/build.gradle.kts",
                "foundation/*/build.gradle.kts",
                "autopilot/*/build.gradle.kts",
                "feature/*/build.gradle.kts",
            )
        }.files.forEach { file ->
            val module = ":" + file.parentFile.relativeTo(projectDir).path.replace('/', ':')
            dependency.findAll(file.readText()).map { it.groupValues[1] }.forEach { target ->
                val from = layer(module)
                val to = layer(target)
                val bad = when (from) {
                    "core" -> to != "core" || target !in coreAllowed[module].orEmpty()

                    "foundation" -> to !in setOf("core", "foundation")

                    "autopilot" -> to !in setOf("core", "foundation", "autopilot")

                    "feature" -> to !in setOf("core", "foundation", "autopilot", "feature") ||
                        (to == "feature" && target != ":feature:shared")

                    else -> false
                }
                if (bad) violations += "$module must not depend on $target"
            }
        }
        check(violations.isEmpty()) { "Module layer violations:\n${violations.joinToString("\n")}" }
    }
}
