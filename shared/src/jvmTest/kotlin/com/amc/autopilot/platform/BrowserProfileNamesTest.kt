package com.amc.autopilot.platform

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BrowserProfileNamesTest {
    @Test fun the_extension_id_follows_chromes_rule_for_the_fixed_key() {
        assertEquals("ebilomdffnbhihdfgkeienfcbceomkap", pageHelperExtensionId)
    }

    @Test fun a_browser_id_is_found_in_its_profiles_page_helper_storage() {
        val root = Files.createTempDirectory("chrome").toFile()
        val edge = Files.createTempDirectory("edge").toFile()
        try {
            File(
                root,
                "Local State",
            ).writeText(
                """{"profile":{"info_cache":{"Default":{"name":"Your Chrome"},"Profile 3":{"name":"Test-1"}}}}""",
            )
            File(root, "Profile 3/Local Extension Settings/ext").apply { mkdirs() }.resolve("000003.log")
                .writeBytes(byteArrayOf(1, 2) + "browserId\"0c94aaaa-0000-0000-0000-000000000001\"".toByteArray())
            File(root, "Default/Local Extension Settings/ext").apply {
                mkdirs()
            }.resolve("000003.log").writeText("other")
            File(edge, "Local State").writeText("""{"profile":{"info_cache":{"Default":{"name":"Work"}}}}""")
            File(edge, "Default/Local Extension Settings/ext").apply {
                mkdirs()
            }.resolve("000005.ldb").writeText("efe9bbbb-0000-0000-0000-000000000002")
            val roots = listOf(ChromiumRoot(root, null), ChromiumRoot(edge, "Edge"))
            assertEquals("Test-1", findBrowserProfileName("0c94aaaa-0000-0000-0000-000000000001", roots, "ext"))
            assertEquals("Work (Edge)", findBrowserProfileName("efe9bbbb-0000-0000-0000-000000000002", roots, "ext"))
            assertNull(findBrowserProfileName("ffffffff-0000-0000-0000-000000000003", roots, "ext"))
            assertNull(findBrowserProfileName("bad id!", roots, "ext"))
        } finally {
            root.deleteRecursively()
            edge.deleteRecursively()
        }
    }
}
