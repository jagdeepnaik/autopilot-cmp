package com.amc.autopilot.platform

import com.amc.shared.update.InstallStart
import com.amc.shared.update.UpdatePlatform
import com.amc.shared.update.UpdateSink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/** Asks the desktop window to close normally (saving its place and stopping the services), for the in-app update. */
internal object DesktopQuit {
    private val mutable = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val requests: SharedFlow<Unit> = mutable.asSharedFlow()
    fun request() {
        mutable.tryEmit(Unit)
    }
}

/** Writes into [file] and hashes as it goes (desktop and Android). */
internal class HashingFileSink(private val file: File) : UpdateSink {
    private val out = FileOutputStream(file)
    private val digest = MessageDigest.getInstance("SHA-256")
    override fun write(bytes: ByteArray, count: Int) {
        out.write(bytes, 0, count)
        digest.update(bytes, 0, count)
    }
    override fun finish(): String {
        out.fd.sync()
        out.close()
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
    override fun abort() {
        runCatching { out.close() }
        file.delete()
    }
}

/** Hashes [file] as lowercase hex SHA-256. */
internal fun sha256Of(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

/**
 * The desktop's in-app update (02_DIAGNOSTICS_AND_DOWNLOADS_API.md, "In-app update"): files in
 * `~/.autopilot/updates`, installed by a small helper script that waits for this process to end, runs the system's
 * installer and opens AutoPilot again. What went wrong is left in `install-result.txt` for the next start.
 */
internal class DesktopUpdatePlatform(
    override val name: String,
    private val folder: File = File(System.getProperty("user.home"), ".autopilot/updates"),
    private val command: String? = ProcessHandle.current().info().command().orElse(null),
    private val env: (String) -> String? = System::getenv,
    private val start: (List<String>, File) -> Unit = { args, log ->
        ProcessBuilder(args).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.appendTo(log)).start()
    },
    private val quit: () -> Unit = DesktopQuit::request,
) : UpdatePlatform {
    private val result get() = File(folder, RESULT)

    /** Where this copy runs from, when it was installed from a release; null for a development run. */
    internal fun installedTarget(): String? {
        val path = command ?: return null
        return when (name) {
            "windows" -> {
                val programs = env("ProgramFiles") ?: "C:\\Program Files"
                path.takeIf { it.startsWith("$programs\\AutoPilot\\", ignoreCase = true) }
            }

            "macos" -> path.substringBefore(".app/Contents/", missingDelimiterValue = "").takeIf {
                it.isNotEmpty()
            }?.let { "$it.app" }

            "linux" -> path.takeIf { it.startsWith("/opt/autopilot/") }

            else -> null
        }
    }

    override fun cannotInstall(): String? {
        val target =
            installedTarget()
                ?: return "This copy of AutoPilot wasn't installed from a release, so it can't update itself."
        if (name == "macos" &&
            !File(target).parentFile.canWrite()
        ) {
            return "AutoPilot can't replace itself in ${File(target).parent}. Install the update from AMC instead."
        }
        return null
    }

    override fun open(fileName: String): UpdateSink {
        folder.mkdirs()
        folder.listFiles()?.filter { it.isFile && it.name != fileName }?.forEach { it.delete() }
        return HashingFileSink(File(folder, fileName))
    }

    override fun has(fileName: String, bytes: Long, sha256: String): Boolean {
        val file = File(folder, fileName)
        return file.isFile && file.length() == bytes && runCatching { sha256Of(file) }.getOrNull() == sha256
    }

    override suspend fun install(fileName: String): InstallStart = withContext(Dispatchers.IO) {
        val target = installedTarget() ?: return@withContext InstallStart.Problem(cannotInstall()!!)
        val file =
            File(folder, fileName).takeIf { it.isFile }
                ?: return@withContext InstallStart.Problem("The downloaded update is missing. Download it again.")
        result.delete()
        val pid = ProcessHandle.current().pid().toString()
        val log = File(folder, "install.log")
        val args = when (name) {
            "windows" -> {
                val script = File(folder, "install-update.ps1").apply { writeText(WINDOWS_SCRIPT) }
                listOf(
                    "powershell.exe", "-NoProfile", "-ExecutionPolicy",
                    "Bypass", "-WindowStyle", "Hidden", "-File", script.path,
                    "-AppPid", pid, "-Msi", file.path, "-Result", result.path,
                )
            }

            else -> {
                val script = File(folder, "install-update.sh").apply { writeText(UNIX_SCRIPT) }
                listOf("/usr/bin/nohup", "/bin/sh", script.path, pid, file.path, target, result.path, file.extension)
            }
        }
        try {
            start(args, log)
        } catch (
            _: Exception,
        ) {
            return@withContext InstallStart.Problem(
                "The installer couldn't be started. Download the update from AMC instead.",
            )
        }
        quit()
        InstallStart.Quitting
    }

    override fun takeLastProblem(): String? {
        val file = result
        if (!file.isFile) return null
        return runCatching {
            file.readText().trim().take(300)
        }.getOrNull()?.takeIf { it.isNotEmpty() }.also { file.delete() }
    }

    companion object {
        private const val RESULT = "install-result.txt"

        // Waits for the app, installs the MSI with a progress window (Windows asks for an administrator's approval),
        // then opens AutoPilot from its shortcut, which starts the signed javaw.exe.
        internal val WINDOWS_SCRIPT = """
            param([int]${'$'}AppPid, [string]${'$'}Msi, [string]${'$'}Result)
            try { Wait-Process -Id ${'$'}AppPid -Timeout 180 -ErrorAction SilentlyContinue } catch {}
            ${'$'}log = Join-Path (Split-Path ${'$'}Msi) 'msiexec.log'
            ${'$'}p = Start-Process msiexec.exe -ArgumentList "/i `"${'$'}Msi`" /passive /norestart /L*V `"${'$'}log`"" -Wait -PassThru
            if (${'$'}p.ExitCode -eq 1602) { Set-Content -LiteralPath ${'$'}Result -Value 'The update was cancelled in the installer.' }
            elseif (${'$'}p.ExitCode -eq 1618) { Set-Content -LiteralPath ${'$'}Result -Value 'Another installation was running. Try the update again.' }
            elseif (${'$'}p.ExitCode -notin 0, 3010) { Set-Content -LiteralPath ${'$'}Result -Value "Windows Installer stopped with code ${'$'}(${'$'}p.ExitCode)." }
            ${'$'}links = @("${'$'}env:ProgramData\Microsoft\Windows\Start Menu\Programs\AutoPilot\AutoPilot.lnk", "${'$'}env:PUBLIC\Desktop\AutoPilot.lnk")
            ${'$'}link = ${'$'}links | Where-Object { Test-Path -LiteralPath ${'$'}_ } | Select-Object -First 1
            if (${'$'}link) { Start-Process -FilePath ${'$'}link }
        """.trimIndent()

        // macOS: replaces the app with the one in the DMG. Linux: installs the DEB through sudo where a rule allows
        // it without a password, otherwise pkexec, which asks. Either way AutoPilot opens again.
        internal val UNIX_SCRIPT = """
            #!/bin/sh
            pid="${'$'}1"; file="${'$'}2"; target="${'$'}3"; result="${'$'}4"; kind="${'$'}5"
            i=0
            while kill -0 "${'$'}pid" 2>/dev/null && [ "${'$'}i" -lt 180 ]; do sleep 1; i=${'$'}((i + 1)); done
            fail() { printf '%s\n' "${'$'}1" > "${'$'}result"; }
            case "${'$'}kind" in
            dmg)
                mnt=${'$'}(mktemp -d "${'$'}{TMPDIR:-/tmp}/autopilot-update.XXXXXX")
                if hdiutil attach -nobrowse -noautoopen -quiet -mountpoint "${'$'}mnt" "${'$'}file"; then
                    if [ -d "${'$'}mnt/AutoPilot.app" ] && rm -rf "${'$'}target.updating" && ditto "${'$'}mnt/AutoPilot.app" "${'$'}target.updating"; then
                        rm -rf "${'$'}target.old"
                        if mv "${'$'}target" "${'$'}target.old" && mv "${'$'}target.updating" "${'$'}target"; then
                            rm -rf "${'$'}target.old"
                        else
                            [ -d "${'$'}target" ] || mv "${'$'}target.old" "${'$'}target"
                            rm -rf "${'$'}target.updating"
                            fail "The new AutoPilot couldn't replace the old one."
                        fi
                    else
                        fail "The update's disk image has no AutoPilot app."
                    fi
                    hdiutil detach -quiet "${'$'}mnt" || true
                else
                    fail "The update's disk image couldn't be opened."
                fi
                rmdir "${'$'}mnt" 2>/dev/null
                open "${'$'}target"
                ;;
            deb)
                if sudo -n /usr/bin/apt install -y "${'$'}file" 2>/dev/null; then :
                elif command -v pkexec >/dev/null 2>&1; then
                    pkexec /usr/bin/apt-get install -y "${'$'}file" || fail "The update wasn't installed: the password was refused or apt-get failed."
                else
                    fail "Installing the update needs administrator rights (sudo or pkexec)."
                fi
                setsid "${'$'}target" >/dev/null 2>&1 < /dev/null &
                ;;
            esac
        """.trimIndent() + "\n"
    }
}
