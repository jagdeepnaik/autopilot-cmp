package com.amc.home.data

import com.amc.home.domain.CourseCertificateTarget
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DownloadsCourseCertificateStoreTest {
    @Test
    fun `given a stable new pdf then it is saved under the profile and module`() {
        val downloads = Files.createTempDirectory("autopilot-downloads").toFile()
        try {
            val store = DownloadsCourseCertificateStore(downloads)
            val target = CourseCertificateTarget("Jagdeep Shivdas Naik", "Spiritual Wellness")
            store.prepareDownload(target)
            val pdf = downloads.resolve("certificate.pdf")
            pdf.writeBytes(wholePdf("Spiritual"))

            assertFalse(store.collectDownloaded(target), "The first observation waits for Chrome to finish writing")
            assertTrue(store.collectDownloaded(target))
            assertTrue(store.hasCertificate(target))
            assertTrue(
                downloads.resolve(
                    "AutoPilot/Profile/Jagdeep Shivdas Naik/10. Spiritual Wellness.pdf",
                ).readBytes().contentEquals(pdf.readBytes()),
            )
            assertTrue(pdf.isFile, "Chrome's own file stays")
            store.recordResultUrl(target, "https://sagarmeinyog.com/dashboard/courses/module/assessment/result/result")
            assertTrue(
                downloads.resolve(
                    "AutoPilot/Profile/Jagdeep Shivdas Naik/passed-result-urls.txt",
                ).readText().contains("Spiritual Wellness"),
            )
        } finally {
            downloads.deleteRecursively()
        }
    }

    private fun wholePdf(text: String) = "%PDF-1.7\n$text\n%%EOF\n".encodeToByteArray()

    @Test
    fun `given a download cut short or another module's file then nothing is saved until the whole one arrives`() {
        val downloads = Files.createTempDirectory("autopilot-downloads").toFile()
        try {
            val store = DownloadsCourseCertificateStore(downloads)
            val ninth = CourseCertificateTarget("Asha", "Cultural Wellness")
            val tenth = CourseCertificateTarget("Asha", "Spiritual Wellness")
            store.prepareDownload(ninth)
            downloads.resolve("certificate.pdf").writeBytes(wholePdf("Cultural"))
            store.collectDownloaded(ninth)
            assertTrue(store.collectDownloaded(ninth))

            store.prepareDownload(tenth)
            repeat(3) { assertFalse(store.collectDownloaded(tenth), "the ninth's file is never taken again") }
            downloads.resolve("copy.pdf").writeBytes(wholePdf("Cultural"))
            repeat(3) { assertFalse(store.collectDownloaded(tenth), "nor a second download of it") }
            val late = downloads.resolve("certificate (1).pdf")
            late.writeBytes("%PDF-1.7\nhalf".encodeToByteArray())
            repeat(3) { assertFalse(store.collectDownloaded(tenth), "half a file") }
            assertFalse(store.downloadInProgress(tenth))
            downloads.resolve("Unconfirmed 1.crdownload").writeBytes(byteArrayOf(1))
            assertTrue(store.downloadInProgress(tenth))
            downloads.resolve("Unconfirmed 1.crdownload").delete()
            store.prepareDownload(tenth)
            late.writeBytes(wholePdf("Spiritual"))
            store.collectDownloaded(tenth)
            assertTrue(store.collectDownloaded(tenth))
            assertTrue(
                downloads.resolve("AutoPilot/Profile/Asha").listFiles().orEmpty().none {
                    it.name.endsWith(".part")
                },
            )
        } finally {
            downloads.deleteRecursively()
        }
    }

    @Test
    fun `given user confirmation then certificate completion is retained without a local pdf`() {
        val downloads = Files.createTempDirectory("autopilot-downloads").toFile()
        try {
            val store = DownloadsCourseCertificateStore(downloads)
            val target = CourseCertificateTarget("Jagdeep Shivdas Naik", "Emotional Wellness")

            store.confirmDownloaded(target)

            assertTrue(store.hasCertificate(target))
            assertTrue(
                downloads.resolve(
                    "AutoPilot/Profile/Jagdeep Shivdas Naik/certificate-completions.txt",
                ).readText().contains("Emotional Wellness"),
            )
        } finally {
            downloads.deleteRecursively()
        }
    }

    @Test
    fun `given an older unnumbered certificate then it remains valid`() {
        val downloads = Files.createTempDirectory("autopilot-downloads").toFile()
        try {
            val target = CourseCertificateTarget("Jagdeep Shivdas Naik", "Emotional Wellness")
            downloads.resolve("AutoPilot/Jagdeep Shivdas Naik").apply { mkdirs() }
                .resolve("Emotional Wellness.pdf").writeBytes(byteArrayOf(1))

            assertTrue(DownloadsCourseCertificateStore(downloads).hasCertificate(target))
        } finally {
            downloads.deleteRecursively()
        }
    }
}
