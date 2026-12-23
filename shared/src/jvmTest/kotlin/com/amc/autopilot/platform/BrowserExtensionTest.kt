package com.amc.autopilot.platform

import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BrowserExtensionTest {
    @Test
    fun `bundled version is derived from the manifest and the worker reports its loaded version`() {
        val manifest = kotlinx.serialization.json.Json.parseToJsonElement(
            bundled("manifest.json"),
        ) as kotlinx.serialization.json.JsonObject
        assertEquals(manifest["version"].toString().trim('"'), bundledBrowserExtensionVersion())
        assertEquals(bundledBrowserExtensionVersion(), browserExtensionStatus.value.latestVersion)
        assertTrue(bundled("background.js").contains("chrome.runtime.getManifest().version"))
    }

    @Test
    fun `renamed extension keeps its name and configured trusted identity`() {
        val manifest = kotlinx.serialization.json.Json.parseToJsonElement(
            bundled("manifest.json"),
        ) as kotlinx.serialization.json.JsonObject
        assertEquals("\"AutoPilot Page Helper\"", manifest["name"].toString())
        assertEquals("ebilomdffnbhihdfgkeienfcbceomkap", BROWSER_EXTENSION_ID)
    }

    private fun bundled(name: String) = checkNotNull(javaClass.getResourceAsStream("/chrome-extension/$name")) {
        "Missing $name"
    }
        .bufferedReader().readText()

    @Test
    fun `given the manifest key when deriving the id then it matches the origin the app trusts`() {
        val key = Regex("\"key\": \"([^\"]+)\"").find(bundled("manifest.json"))!!.groupValues[1]
        val digest = MessageDigest.getInstance("SHA-256").digest(Base64.getDecoder().decode(key))
        val id = digest.take(16).joinToString("") { byte ->
            val value = byte.toInt() and 0xFF
            "${'a' + (value shr 4)}${'a' + (value and 0xF)}"
        }
        assertEquals(BROWSER_EXTENSION_ID, id)
    }

    @Test
    fun `given the port when read by each side then they agree`() {
        assertTrue("127.0.0.1:$BROWSER_LINK_PORT" in bundled("manifest.json"))
        assertTrue("127.0.0.1:$BROWSER_LINK_PORT" in bundled("background.js"))
    }

    @Test
    fun `background imports each helper only once`() {
        val background = bundled("background.js")
        listOf(
            "course-automation-background.js",
            "dgs-elearning-background.js",
            "dgs-browser-clicks.js",
            "oceantg-background.js",
        ).forEach { helper ->
            assertEquals(1, Regex(Regex.escape(helper)).findAll(background).count(), "$helper must be imported once")
        }
    }

    @Test
    fun `OLP helper retries an unchanged reading so delayed actions are received`() {
        val ocean = bundled("oceantg.js")
        assertTrue("now-lastSentAt>=1500" in ocean)
    }

    @Test
    fun `SMY helper finds the account menu on an already open course page`() {
        val course = bundled("course-automation.js")
        assertTrue("button[aria-haspopup=\"menu\"]" in course)
        assertTrue("[role=\"button\"][aria-haspopup=\"menu\"]" in course)
    }

    @Test
    fun `SMY helper reads practice quiz feedback outside answer buttons`() {
        val course = bundled("course-automation.js")
        assertTrue("const feedbackText = safeText(root, 12000)" in course)
        assertTrue("Correct Answer" in course)
        assertTrue("practiceCorrectAnswer: correctAnswer || null" in course)
    }

    @Test
    fun `SMY helper reads a lone Correct badge as the right practice answer`() {
        // Live layout, 4 December 2026: the wrong choice shows "Your Answer" + "Incorrect", the right one only "Correct".
        val course = bundled("course-automation.js")
        assertTrue("const badgeWords = /^(?:Your Answer|Correct Answer|Correct|Incorrect)$/;" in course)
        assertTrue("badges(node).some(badge => /^Correct(?: Answer)?$/.test(badge))" in course)
        assertTrue("id: identify(node), text: optionText(node)," in course)
    }

    @Test
    fun `OLP helper targets the clickable chapter row rather than its heading`() {
        val ocean = bundled("oceantg.js")
        assertTrue("[data-test=\"ChapletRow\"]" in ocean)
    }

    @Test
    fun `OLP helper recognizes clickable hotspot practice answers`() {
        val ocean = bundled("oceantg.js")
        assertTrue("-poText" in ocean)
    }

    @Test
    fun `given the app bundle when writing the extension then every file arrives`() {
        val folder = Files.createTempDirectory("extension").toFile()
        try {
            writeBrowserExtension(folder)
            assertEquals(BROWSER_EXTENSION_FILES.toSet(), folder.list()!!.toSet())
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test
    fun `given extension permissions then only existing app and SMY origins are declared`() {
        assertEquals(
            "[\"http://127.0.0.1:47613/*\",\"https://sagarmeinyog.com/*\"]",
            kotlinx.serialization.json.Json.parseToJsonElement(bundled("manifest.json")).let {
                (it as kotlinx.serialization.json.JsonObject)["host_permissions"].toString()
            },
        )
        val urls = Regex("https?://[^\"`\\s]+").findAll(bundled("background.js") + bundled("content.js")).map {
            it.value
        }.toSet()
        assertEquals(setOf("http://127.0.0.1:47613"), urls)
    }

    @Test
    fun `extension permissions stay limited to alarms, OLP pop-ups, the DGS debugger, the bring-to-front notice and re-attaching the course script, and storage for the browser id`() {
        val manifest = kotlinx.serialization.json.Json.parseToJsonElement(
            bundled("manifest.json"),
        ) as kotlinx.serialization.json.JsonObject
        assertEquals(
            "[\"alarms\",\"contentSettings\",\"debugger\",\"notifications\",\"scripting\",\"storage\"]",
            manifest["permissions"].toString(),
        )
        // No "tabs" permission: the course tab is found through the Sagar Mein Yog host permission.
        assertEquals(
            "[\"http://127.0.0.1:47613/*\",\"https://sagarmeinyog.com/*\"]",
            manifest["host_permissions"].toString(),
        )
        // Injection is only ever into Sagar Mein Yog tabs, which the host permissions already cover.
        val worker = bundled("course-automation-background.js")
        assertTrue("files: ['course-automation.js']" in worker)
        assertTrue("url: `${'$'}{SMY_ORIGIN}/*`" in worker)
    }

    @Test
    fun `Sagar Mein Yog never uses the Chrome debugger`() {
        // Owner decision, 2 December 2026: its "started debugging this browser" bar disturbs the course page.
        listOf(
            "background.js",
            "content.js",
            "course-automation-background.js",
            "course-automation.js",
        ).forEach { script ->
            assertTrue("chrome.debugger" !in bundled(script) && "courseBrowserPlay" !in bundled(script), script)
        }
    }

    @Test
    fun `Chrome gets a manifest without warnings and Firefox its own copy, both with the AutoPilot icon`() {
        val manifest = kotlinx.serialization.json.Json.parseToJsonElement(
            bundled("manifest.json"),
        ) as kotlinx.serialization.json.JsonObject
        // Chrome warns about background.scripts in Manifest V3 and about keys it doesn't know.
        assertEquals("{\"service_worker\":\"background.js\"}", manifest["background"].toString())
        assertNull(manifest["browser_specific_settings"])
        val firefox = kotlinx.serialization.json.Json.parseToJsonElement(
            firefoxManifest(bundled("manifest.json")),
        ) as kotlinx.serialization.json.JsonObject
        assertEquals(
            "{\"scripts\":[\"background.js\",\"course-automation-background.js\",\"dgs-elearning-background.js\",\"dgs-browser-clicks.js\",\"oceantg-background.js\"]}",
            firefox["background"].toString(),
            "Firefox loads background.js first, then the rest",
        )
        assertTrue("page-helper@autopilot.local" in firefox["browser_specific_settings"].toString())
        assertNull(firefox["key"])
        assertEquals(
            "[\"alarms\",\"notifications\",\"scripting\",\"storage\"]",
            firefox["permissions"].toString(),
            "Firefox has no debugger or content settings",
        )
        assertEquals(manifest["version"], firefox["version"])
        assertTrue("if (typeof importScripts === \"function\")" in bundled("background.js"))
        listOf("16", "32", "48", "128").forEach { size ->
            assertTrue("icon-$size.png" in BROWSER_EXTENSION_FILES, size)
        }
        assertTrue("icon-128.png" in manifest["action"].toString())
        val root = Files.createTempDirectory("extensions").toFile()
        val folder = File(root, "chrome")
        try {
            File(folder, "firefox").mkdirs()
            File(folder, "firefox/manifest.json").writeText("{}")
            syncBrowserExtension(folder)
            assertEquals(
                firefoxManifest(bundled("manifest.json")),
                File(root, "firefox/manifest.json").readText(),
                "Beside the Chrome folder",
            )
            assertEquals(
                bundled("course-automation-background.js"),
                File(root, "firefox/course-automation-background.js").readText(),
            )
            assertFalse(File(folder, "firefox").exists(), "The old copy inside the Chrome folder is gone")
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `SMY helper survives an extension reload, a hidden tab and a lost reply`() {
        val course = bundled("course-automation.js")
        // A cut-off copy (or a pre-1.16 `true` flag) is replaced; a working copy is kept.
        assertTrue("if (window.__courseAutomation?.alive?.()) return;" in course)
        assertTrue("message?.type === 'courseWake'" in course)
        assertTrue("MESSAGE_TIMEOUT_MILLIS" in course)
        // A brief loss of the worker must not reset which actions already ran.
        assertTrue("if (handledSession !== session)" in course)
        val worker = bundled("course-automation-background.js")
        assertTrue("type: 'courseWake'" in worker)
        assertTrue("SMY_RELOAD_FRESH_MILLIS" in worker)
        // Reloads only ever touch the run's own course tab, in front or in the background.
        assertTrue("tab.id !== courseTab) problem = 'inactiveTab'" in worker)
        val background = bundled("background.js")
        assertTrue("POLL_TIMEOUT_MILLIS" in background && "AbortSignal.timeout" in background)
    }

    @Test
    fun `given an outdated extension folder when syncing then only changed files are rewritten`() {
        val root = Files.createTempDirectory("extensions").toFile()
        val folder = File(root, "chrome")
        try {
            assertEquals(
                BROWSER_EXTENSION_FILES.size * 2,
                syncBrowserExtension(folder),
                "Chrome's files and the Firefox copy",
            )
            assertEquals(0, syncBrowserExtension(folder))
            File(folder, "content.js").writeText("old")
            File(folder, "manifest.json").delete()
            assertEquals(2, syncBrowserExtension(folder))
            assertEquals(bundled("content.js"), File(folder, "content.js").readText())
        } finally {
            root.deleteRecursively()
        }
    }
}
