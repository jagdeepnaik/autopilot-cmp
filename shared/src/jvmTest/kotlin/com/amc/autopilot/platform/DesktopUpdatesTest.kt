package com.amc.autopilot.platform

import com.amc.shared.update.InstallStart
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopUpdatesTest {
    private val folder = Files.createTempDirectory("autopilot-updates").toFile()

    private fun platform(
        name: String,
        command: String?,
        started: MutableList<List<String>> = mutableListOf(),
        quits: IntArray = IntArray(1),
    ) = DesktopUpdatePlatform(
        name,
        folder,
        command,
        { key ->
            if (key ==
                "ProgramFiles"
            ) {
                "C:\\Program Files"
            } else {
                null
            }
        },
        { args, _ -> started += args },
        { quits[0]++ },
    )

    @Test
    fun `given each installed copy, when asked where it runs from, then it finds the app to replace`() {
        assertEquals(
            "C:\\Program Files\\AutoPilot\\runtime\\bin\\javaw.exe",
            platform("windows", "C:\\Program Files\\AutoPilot\\runtime\\bin\\javaw.exe").installedTarget(),
        )
        assertEquals(
            "/Applications/AutoPilot.app",
            platform("macos", "/Applications/AutoPilot.app/Contents/MacOS/AutoPilot").installedTarget(),
        )
        assertEquals(
            "/opt/autopilot/bin/AutoPilot",
            platform("linux", "/opt/autopilot/bin/AutoPilot").installedTarget(),
        )
    }

    @Test
    fun `given a development run, when Install is asked for, then it says it can't update itself`() {
        for ((name, command) in listOf(
            "windows" to "C:\\jdk\\bin\\java.exe",
            "macos" to "/usr/bin/java",
            "linux" to "/usr/lib/jvm/bin/java",
            "linux" to null,
        )) {
            assertEquals(
                "This copy of AutoPilot wasn't installed from a release, so it can't update itself.",
                platform(name, command).cannotInstall(),
                "$name $command",
            )
        }
    }

    @Test
    fun `given a new download, when it is written, then older files go and its hash and size are known`() {
        File(folder, "AutoPilot-1.22.297.msi").writeText("old")
        val platform = platform("windows", null)
        val sink = platform.open("AutoPilot-1.23.300.msi")
        val bytes = "installer".encodeToByteArray()
        sink.write(bytes, bytes.size)
        val sha = sink.finish()
        assertEquals(sha256Of(File(folder, "AutoPilot-1.23.300.msi")), sha)
        assertFalse(File(folder, "AutoPilot-1.22.297.msi").exists())
        assertTrue(platform.has("AutoPilot-1.23.300.msi", bytes.size.toLong(), sha))
        assertFalse(platform.has("AutoPilot-1.23.300.msi", bytes.size.toLong() + 1, sha))
        assertFalse(platform.has("AutoPilot-1.23.300.msi", bytes.size.toLong(), "0".repeat(64)))
    }

    @Test
    fun `given a downloaded MSI, when installed, then the helper waits for this process and the app quits`() =
        runBlocking {
            File(folder, "AutoPilot-1.23.300.msi").writeText("installer")
            val started = mutableListOf<List<String>>()
            val quits = IntArray(1)
            val start = platform(
                "windows",
                "C:\\Program Files\\AutoPilot\\runtime\\bin\\javaw.exe",
                started,
                quits,
            ).install("AutoPilot-1.23.300.msi")
            assertEquals(InstallStart.Quitting, start)
            assertEquals(1, quits[0])
            val args = started.single()
            assertEquals("powershell.exe", args.first())
            assertEquals(ProcessHandle.current().pid().toString(), args[args.indexOf("-AppPid") + 1])
            assertEquals(File(folder, "AutoPilot-1.23.300.msi").path, args[args.indexOf("-Msi") + 1])
            assertTrue(File(folder, "install-update.ps1").readText().contains("/passive /norestart"))
        }

    @Test
    fun `given a downloaded DMG or DEB, when installed, then the shell helper gets the file, the app and the kind`() =
        runBlocking {
            for ((name, command, file) in listOf(
                Triple("macos", "/Applications/AutoPilot.app/Contents/MacOS/AutoPilot", "AutoPilot-1.23.300.dmg"),
                Triple("linux", "/opt/autopilot/bin/AutoPilot", "autopilot_1.23.300_amd64.deb"),
            )) {
                File(folder, file).writeText("installer")
                val started = mutableListOf<List<String>>()
                assertEquals(InstallStart.Quitting, platform(name, command, started).install(file))
                val args = started.single()
                assertEquals(listOf("/usr/bin/nohup", "/bin/sh"), args.take(2))
                assertEquals(
                    listOf(
                        File(folder, file).path,
                        platform(name, command).installedTarget(),
                        File(folder, "install-result.txt").path,
                        file.substringAfterLast('.'),
                    ),
                    args.drop(4),
                )
            }
        }

    @Test
    fun `given a missing file or a helper that won't start, when installed, then nothing quits`() = runBlocking {
        val quits = IntArray(1)
        assertTrue(
            platform(
                "linux",
                "/opt/autopilot/bin/AutoPilot",
                quits = quits,
            ).install("autopilot_1.23.300_amd64.deb") is InstallStart.Problem,
        )
        File(folder, "autopilot_1.23.300_amd64.deb").writeText("installer")
        val failing =
            DesktopUpdatePlatform("linux", folder, "/opt/autopilot/bin/AutoPilot", {
                null
            }, { _, _ -> error("no shell") }, { quits[0]++ })
        assertTrue(failing.install("autopilot_1.23.300_amd64.deb") is InstallStart.Problem)
        assertEquals(0, quits[0])
    }

    @Test
    fun `given the helper left a problem, when the app starts again, then it is read once`() {
        File(folder, "install-result.txt").writeText("Windows Installer stopped with code 1603.\n")
        val platform = platform("windows", null)
        assertEquals("Windows Installer stopped with code 1603.", platform.takeLastProblem())
        assertNull(platform.takeLastProblem())
    }

    @Test
    fun `given the shell helper, when checked by sh, then its syntax is valid`() {
        val script = File(folder, "check.sh").apply { writeText(DesktopUpdatePlatform.UNIX_SCRIPT) }
        val process = ProcessBuilder("/bin/sh", "-n", script.path).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), output)
        assertNotNull(DesktopUpdatePlatform.WINDOWS_SCRIPT.takeIf { "Wait-Process" in it && "msiexec.exe" in it })
    }
}
