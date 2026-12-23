package com.amc.shared.update

import com.amc.shared.amc.AmcAdminResult
import com.amc.shared.amc.AmcMethod
import com.amc.shared.amc.AmcProblem
import com.amc.shared.amc.AmcRequests
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AppUpdaterTest {
    private val content = "installer".encodeToByteArray()
    private val sha = "a".repeat(64)
    private val offered = AppUpdate("1.23.0", 300, "https://amc.example/downloads")

    private fun fileJson(
        bytes: Int = content.size,
        hash: String = sha,
        build: Int = 300,
        platform: String = "windows",
    ) =
        """{"platform":"$platform","version":"1.23.0","build":$build,"kind":"msi","fileName":"AutoPilot-1.23.300.msi","bytes":$bytes,"sha256":"$hash"}"""

    private class FakeCheck(update: AppUpdate?) : UpdateCheck {
        val mutable = MutableStateFlow(update)
        override val update: StateFlow<AppUpdate?> = mutable
        var checks = 0
        override fun check() {
            checks++
        }
    }

    private inner class FakeRequests(
        var answer: AmcAdminResult<String>,
        var body: ByteArray = content,
        var downloadProblem: AmcProblem? = null,
    ) : AmcRequests {
        val paths = mutableListOf<List<String>>()
        override suspend fun send(
            method: AmcMethod,
            path: List<String>,
            query: Map<String, String>,
            body: String?,
        ): AmcAdminResult<String> {
            paths += path
            return answer
        }

        override suspend fun download(
            path: List<String>,
            write: suspend (ByteArray, Int) -> Unit,
        ): AmcAdminResult<Unit> {
            paths += path
            downloadProblem?.let { return AmcAdminResult.Failed(it) }
            return try {
                body.toList().chunked(4).forEach { piece ->
                    val bytes = piece.toByteArray()
                    write(bytes, bytes.size)
                }
                AmcAdminResult.Done(Unit)
            } catch (_: com.amc.autopilot.network.DownloadWriteException) {
                AmcAdminResult.Failed(AmcProblem.Invalid)
            }
        }
    }

    /** Hashes as "a…a" exactly when the written bytes are [content]. */
    private inner class FakePlatform(
        var start: InstallStart = InstallStart.Quitting,
        var lastProblem: String? = null,
        var cannot: String? = null,
    ) : UpdatePlatform {
        override val name = "windows"
        val written = mutableListOf<Byte>()
        var aborted = 0
        var kept: String? = null
        val installs = mutableListOf<String>()
        override fun cannotInstall() = cannot
        override fun open(fileName: String) = object : UpdateSink {
            override fun write(bytes: ByteArray, count: Int) {
                written += bytes.copyOf(count).toList()
            }
            override fun finish(): String = if (written.toByteArray().contentEquals(content)) {
                sha.also {
                    kept = fileName
                }
            } else {
                "b".repeat(64)
            }
            override fun abort() {
                aborted++
                written.clear()
            }
        }
        override fun has(fileName: String, bytes: Long, sha256: String) = kept == fileName && sha256 == sha
        override suspend fun install(fileName: String): InstallStart {
            installs += fileName
            return start
        }
        override fun takeLastProblem(): String? = lastProblem.also { lastProblem = null }
    }

    private fun TestScope.updater(
        check: FakeCheck = FakeCheck(offered),
        requests: FakeRequests = FakeRequests(AmcAdminResult.Done(fileJson())),
        platform: FakePlatform = FakePlatform(),
        busy: MutableStateFlow<Boolean> = MutableStateFlow(false),
        autoDownload: Boolean = true,
        autoInstall: Boolean = false,
    ) = AppUpdater(
        check,
        requests,
        platform,
        297,
        CoroutineScope(StandardTestDispatcher(testScheduler)),
        busy,
        MutableStateFlow(autoDownload),
        MutableStateFlow(autoInstall),
    )

    @Test
    fun `given a newer build, when it is offered, then it downloads, checks the hash and waits for Install`() =
        runTest {
            val requests = FakeRequests(AmcAdminResult.Done(fileJson()))
            val platform = FakePlatform()
            val updater = updater(requests = requests, platform = platform)
            advanceUntilIdle()
            assertEquals(UpdateInstall.Downloaded(AppUpdate("1.23.0", 300, offered.downloadUrl)), updater.install.value)
            assertEquals(
                listOf(
                    listOf("update", "windows", "file"),
                    listOf("update", "files", "1.23.0", "AutoPilot-1.23.300.msi"),
                ),
                requests.paths,
            )
            assertTrue(platform.installs.isEmpty(), "nothing installs without Install or the switch")
        }

    @Test
    fun `given a routine runs, when Install is asked for, then it waits until nothing runs`() = runTest {
        val busy = MutableStateFlow(true)
        val platform = FakePlatform()
        val updater = updater(platform = platform, busy = busy)
        advanceUntilIdle()
        updater.installNow()
        advanceUntilIdle()
        assertEquals(true, (updater.install.value as UpdateInstall.Downloaded).waiting)
        assertTrue(platform.installs.isEmpty())
        busy.value = false
        advanceUntilIdle()
        assertEquals(listOf("AutoPilot-1.23.300.msi"), platform.installs)
        assertIs<UpdateInstall.Installing>(updater.install.value)
    }

    @Test
    fun `given the switch, when the download is checked and nothing runs, then it installs by itself`() = runTest {
        val platform = FakePlatform()
        updater(platform = platform, autoInstall = true)
        advanceUntilIdle()
        assertEquals(listOf("AutoPilot-1.23.300.msi"), platform.installs)
    }

    @Test
    fun `given a different hash, when downloaded, then the file is deleted and the download failed`() = runTest {
        val platform = FakePlatform()
        val updater =
            updater(requests = FakeRequests(AmcAdminResult.Done(fileJson(hash = "c".repeat(64)))), platform = platform)
        advanceUntilIdle()
        assertEquals(AppUpdater.MISMATCH, (updater.install.value as UpdateInstall.Failed).reason)
        assertEquals(1, platform.aborted)
    }

    @Test
    fun `given more bytes than published, when downloading, then it stops and deletes the file`() = runTest {
        val platform = FakePlatform()
        val requests = FakeRequests(AmcAdminResult.Done(fileJson(bytes = 4)))
        val updater = updater(requests = requests, platform = platform)
        advanceUntilIdle()
        assertEquals(AppUpdater.MISMATCH, (updater.install.value as UpdateInstall.Failed).reason)
        assertEquals(1, platform.aborted)
    }

    @Test
    fun `given an account not allowed to download, when offered, then it says to ask the admin`() = runTest {
        val updater = updater(requests = FakeRequests(AmcAdminResult.Failed(AmcProblem.NotAllowed)))
        advanceUntilIdle()
        assertEquals(
            "Ask the admin to let this account download AutoPilot.",
            (updater.install.value as UpdateInstall.Failed).reason,
        )
    }

    @Test
    fun `given a lost connection, when Settings opens again, then the download is tried again`() = runTest {
        val requests = FakeRequests(AmcAdminResult.Done(fileJson()), downloadProblem = AmcProblem.Offline)
        val updater = updater(requests = requests)
        advanceUntilIdle()
        assertIs<UpdateInstall.Failed>(updater.install.value)
        requests.downloadProblem = null
        updater.check()
        advanceUntilIdle()
        assertIs<UpdateInstall.Downloaded>(updater.install.value)
    }

    @Test
    fun `given automatic download is off, when offered, then it waits for Download`() = runTest {
        val requests = FakeRequests(AmcAdminResult.Done(fileJson()))
        val updater = updater(requests = requests, autoDownload = false)
        advanceUntilIdle()
        assertEquals(UpdateInstall.None, updater.install.value)
        assertTrue(requests.paths.isEmpty())
        updater.download()
        advanceUntilIdle()
        assertIs<UpdateInstall.Downloaded>(updater.install.value)
    }

    @Test
    fun `given a file for another platform, a bad name or an older build, when offered, then nothing is downloaded`() =
        runTest {
            for (answer in listOf(
                fileJson(platform = "linux"),
                fileJson().replace("AutoPilot-1.23.300.msi", "../x.msi"),
            )) {
                val requests = FakeRequests(AmcAdminResult.Done(answer))
                val updater = updater(requests = requests)
                advanceUntilIdle()
                assertIs<UpdateInstall.Failed>(updater.install.value)
                assertEquals(1, requests.paths.size, answer)
            }
            val older = FakeRequests(AmcAdminResult.Done(fileJson(build = 297)))
            val updater = updater(requests = older)
            advanceUntilIdle()
            assertEquals(UpdateInstall.None, updater.install.value)
            assertEquals(1, older.paths.size)
        }

    @Test
    fun `given the file is already downloaded, when offered again, then it is not downloaded twice`() = runTest {
        val requests = FakeRequests(AmcAdminResult.Done(fileJson()))
        val platform = FakePlatform().apply { kept = "AutoPilot-1.23.300.msi" }
        val updater = updater(requests = requests, platform = platform)
        advanceUntilIdle()
        assertIs<UpdateInstall.Downloaded>(updater.install.value)
        assertEquals(1, requests.paths.size)
    }

    @Test
    fun `given Android's installer, when it takes over, then the update stays ready and is not installed again by itself`() =
        runTest {
            val platform = FakePlatform(start = InstallStart.HandedOver)
            val updater = updater(platform = platform, autoInstall = true)
            advanceUntilIdle()
            assertEquals(1, platform.installs.size)
            val state = updater.install.value as UpdateInstall.Downloaded
            assertTrue(state.note!!.startsWith("Android asks you to confirm"))
            updater.installNow()
            advanceUntilIdle()
            assertEquals(2, platform.installs.size, "Install asks Android again")
        }

    @Test
    fun `given a failed install after the app quit, when it starts again, then Settings says why`() = runTest {
        val platform = FakePlatform(lastProblem = "Windows Installer stopped with code 1603.")
        val updater =
            updater(platform = platform, requests = FakeRequests(AmcAdminResult.Done(fileJson())), autoDownload = false)
        advanceUntilIdle()
        assertEquals(
            "Windows Installer stopped with code 1603.",
            (updater.install.value as UpdateInstall.Failed).reason,
        )
    }

    @Test
    fun `given a copy not installed from a release, when Install is asked for, then it says why`() = runTest {
        val platform = FakePlatform(cannot = "This copy wasn't installed from a release.")
        val updater = updater(platform = platform)
        advanceUntilIdle()
        updater.installNow()
        assertEquals(
            "This copy wasn't installed from a release.",
            (updater.install.value as UpdateInstall.Failed).reason,
        )
        assertTrue(platform.installs.isEmpty())
    }
}
