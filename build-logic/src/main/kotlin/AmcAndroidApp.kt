import com.android.build.api.dsl.ApplicationExtension
import org.gradle.api.Project
import java.io.File
import java.util.Properties

/**
 * Signs the release build from the git-ignored `keystore.properties` at the project root (`storeFile`, `keyAlias` and
 * either `keychainService`, read from the macOS Keychain, or `storePassword` and `keyPassword`). Without the file, or
 * without a password, the release APK is built unsigned and the build never waits for input (for example on CI).
 * `-PkeystorePropertiesFile=<path>` points the build at another file, used to test the unsigned path without touching
 * the real one. Nothing is read or printed beyond what Gradle needs to sign.
 */
fun ApplicationExtension.releaseSigning(project: Project) {
    val keystoreProperties = Properties().apply {
        val file = project.providers.gradleProperty("keystorePropertiesFile").map(::File).orNull
            ?: project.rootProject.file("keystore.properties")
        if (file.exists()) file.inputStream().use { load(it) }
    }
    val signingPassword =
        keystoreProperties.getProperty("storePassword") ?: keychainPassword(project, keystoreProperties)

    if (keystoreProperties.getProperty("storeFile") != null && signingPassword != null) {
        signingConfigs.create("release") {
            storeFile = project.rootProject.file(keystoreProperties.getProperty("storeFile"))
            storePassword = signingPassword
            keyAlias = keystoreProperties.getProperty("keyAlias")
            keyPassword = keystoreProperties.getProperty("keyPassword") ?: signingPassword
        }
    }
    buildTypes.getByName("release") {
        signingConfigs.findByName("release")?.let { signingConfig = it }
    }
}

/**
 * The release key's password from the macOS Keychain. The Keychain is asked only when `keychainService` is configured
 * and no plain password is given; an unknown service gives null.
 */
private fun keychainPassword(project: Project, keystoreProperties: Properties): String? {
    val service = keystoreProperties.getProperty("keychainService")?.trim().orEmpty()
    if (service.isEmpty()) return null
    return project.providers.exec {
        commandLine("security", "find-generic-password", "-s", service, "-w")
        isIgnoreExitValue = true
    }.standardOutput.asText.get().trim().takeIf { it.isNotEmpty() }
}
