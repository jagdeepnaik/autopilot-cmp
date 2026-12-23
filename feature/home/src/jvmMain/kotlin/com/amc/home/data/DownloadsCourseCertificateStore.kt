package com.amc.home.data

import com.amc.home.domain.CourseCertificateStore
import com.amc.home.domain.CourseCertificateTarget
import com.amc.home.domain.SAGAR_MEIN_YOG_MODULES
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Copies PDFs Chrome has just downloaded into ~/Downloads/AutoPilot/Profile/<profile>/ by module. */
class DownloadsCourseCertificateStore(
    private val downloads: File = File(System.getProperty("user.home"), "Downloads"),
) : CourseCertificateStore {
    private val startedAt = mutableMapOf<CourseCertificateTarget, Long>()

    /** Downloads already saved for a module. */
    private val used = mutableSetOf<String>()

    override fun hasCertificate(target: CourseCertificateTarget): Boolean =
        (destination(target).isFile && destination(target).length() > 0) ||
            (legacyDestination(target).isFile && legacyDestination(target).length() > 0) ||
            (previousFolderDestination(target).isFile && previousFolderDestination(target).length() > 0) ||
            (previousLegacyDestination(target).isFile && previousLegacyDestination(target).length() > 0) ||
            confirmed(target) || confirmedInPreviousFolder(target)

    /** Kept from the first click, so a download that arrives late, during a second one, is still found. */
    override fun prepareDownload(target: CourseCertificateTarget) {
        startedAt.getOrPut(target) { System.currentTimeMillis() }
    }

    override fun downloadInProgress(target: CourseCertificateTarget): Boolean {
        val since = startedAt[target] ?: return false
        return downloads.listFiles().orEmpty().any {
            it.extension.equals("crdownload", true) &&
                it.lastModified() >= since
        }
    }

    override fun collectDownloaded(target: CourseCertificateTarget): Boolean {
        if (hasCertificate(target)) return true
        val since = startedAt[target] ?: return false
        val source = downloads.listFiles()
            ?.asSequence()
            ?.filter {
                it.isFile && it.extension.equals("pdf", true) && it.lastModified() >= since &&
                    identity(it) !in used
            }
            ?.filterNot { File(it.parentFile, "${it.name}.crdownload").exists() }
            ?.maxByOrNull { it.lastModified() }
            ?: return false
        // A just-created PDF can still be growing, or be held by a virus check. Two unchanged observations first.
        val length = source.length()
        if (length <= 0 || observedSizes.put(source.absolutePath, length) != length) return false
        return runCatching { copyChecked(source, target) }.getOrDefault(false)
    }

    /**
     * Copies, never moves: Chrome's file stays in Downloads, so nothing is lost if a check interferes. The copy is
     * written beside its final name, must be a whole PDF, the same as the source and not another module's, and only
     * then takes the name. Anything else leaves things as they were, to be tried again.
     */
    private fun copyChecked(source: File, target: CourseCertificateTarget): Boolean {
        val bytes = source.readBytes()
        if (!isWholePdf(bytes)) return false
        val destination = destination(target)
        val folder = destination.parentFile.apply { mkdirs() }
        val another = folder.listFiles().orEmpty().any { other ->
            other.extension.equals("pdf", true) && other != destination && other.length() == bytes.size.toLong() &&
                other.readBytes().contentEquals(bytes)
        }
        if (another) {
            used += identity(source)
            return false
        }
        val partial = File(folder, "${destination.name}.part")
        partial.writeBytes(bytes)
        if (!partial.readBytes().contentEquals(bytes)) {
            partial.delete()
            return false
        }
        Files.move(partial.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
        used += identity(source)
        startedAt.remove(target)
        observedSizes.remove(source.absolutePath)
        return true
    }

    private fun isWholePdf(bytes: ByteArray): Boolean =
        bytes.size > 16 && bytes.copyOfRange(0, 5).decodeToString() == "%PDF-" &&
            bytes.copyOfRange(
                (bytes.size - 1_024).coerceAtLeast(0),
                bytes.size,
            ).toString(Charsets.ISO_8859_1).contains("%%EOF")

    private fun identity(file: File) = "${file.absolutePath}|${file.lastModified()}|${file.length()}"

    override fun confirmDownloaded(target: CourseCertificateTarget) {
        // Prefer copying a just-downloaded PDF into the managed folder. If Chrome did not expose a
        // usable file, preserve the user's explicit confirmation as the completion record.
        if (!collectDownloaded(target) && !hasCertificate(target)) {
            val file = File(destination(target).parentFile, "certificate-completions.txt")
            file.parentFile.mkdirs()
            val entry = target.module
            if (entry !in file.takeIf(File::isFile)?.readLines().orEmpty()) file.appendText("$entry\n")
        }
    }

    override fun recordResultUrl(target: CourseCertificateTarget, url: String) {
        if (!url.startsWith("https://sagarmeinyog.com/dashboard/courses/")) return
        val file = File(destination(target).parentFile, "passed-result-urls.txt")
        file.parentFile.mkdirs()
        val entry = "${target.module}\t$url"
        val existing = file.takeIf(File::isFile)?.readLines().orEmpty()
        // A result page can initially expose an internal course id before its title loads. Keep
        // only the best, latest title for a given URL.
        val retained = existing.filterNot { it.substringAfter('\t', "") == url }
        if (retained + entry != existing) file.writeText((retained + entry).joinToString("\n", postfix = "\n"))
    }

    private fun destination(target: CourseCertificateTarget): File =
        File(profileFolder(target), "${certificateFileStem(target)}.pdf")

    /** Old files remain valid completion evidence after numbering new SMY certificates. */
    private fun legacyDestination(target: CourseCertificateTarget): File =
        File(profileFolder(target), "${safe(target.module)}.pdf")

    private fun profileFolder(target: CourseCertificateTarget): File =
        File(File(File(downloads, "AutoPilot"), "Profile"), safe(target.profileName))

    /** Certificates saved by earlier app versions lived directly under Downloads/AutoPilot. */
    private fun previousFolderDestination(target: CourseCertificateTarget): File =
        File(previousProfileFolder(target), "${certificateFileStem(target)}.pdf")

    private fun previousLegacyDestination(target: CourseCertificateTarget): File =
        File(previousProfileFolder(target), "${safe(target.module)}.pdf")

    private fun previousProfileFolder(target: CourseCertificateTarget): File =
        File(File(downloads, "AutoPilot"), safe(target.profileName))

    private fun certificateFileStem(target: CourseCertificateTarget): String {
        val moduleNumber = SAGAR_MEIN_YOG_MODULES.indexOfFirst { it.equals(target.module.trim(), ignoreCase = true) }
        return if (moduleNumber >= 0) "${moduleNumber + 1}. ${safe(target.module)}" else safe(target.module)
    }

    private fun confirmed(target: CourseCertificateTarget): Boolean =
        File(destination(target).parentFile, "certificate-completions.txt").takeIf(File::isFile)
            ?.readLines()?.any { it == target.module } == true

    private fun confirmedInPreviousFolder(target: CourseCertificateTarget): Boolean =
        File(previousProfileFolder(target), "certificate-completions.txt").takeIf(File::isFile)
            ?.readLines()?.any { it == target.module } == true

    private fun safe(value: String): String =
        value.trim().replace(Regex("[^A-Za-z0-9._ -]+"), "_").trim('.', ' ').take(100).ifBlank {
            "Unknown profile"
        }

    private companion object {
        val observedSizes = mutableMapOf<String, Long>()
    }
}
