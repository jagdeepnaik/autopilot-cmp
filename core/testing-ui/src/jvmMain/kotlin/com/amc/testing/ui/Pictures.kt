package com.amc.testing.ui

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.test.assertTrue

// The picture-test harness: capturing a window (below) and comparing it with a saved picture ([SavedPictures]).

/**
 * The window as a picture, with any dialog's window drawn over the page (a dialog is a second root in the test).
 * Waits until the window is idle first.
 */
@OptIn(ExperimentalTestApi::class)
fun DesktopComposeUiTest.captureWindow(): BufferedImage {
    waitForIdle()
    val roots = onAllNodes(isRoot())
    val count = roots.fetchSemanticsNodes().size
    val picture = roots[0].captureToImage().toAwtImage()
    val canvas = picture.createGraphics()
    for (index in 1 until count) {
        val node = roots[index]
        val bounds = node.fetchSemanticsNode().boundsInWindow
        canvas.drawImage(node.captureToImage().toAwtImage(), bounds.left.toInt(), bounds.top.toInt(), null)
    }
    canvas.dispose()
    return picture
}

/** Saves [captureWindow] as a PNG at [file]; used to look at the design, with no comparison. */
@OptIn(ExperimentalTestApi::class)
fun DesktopComposeUiTest.savePicture(file: File) {
    ImageIO.write(captureWindow(), "png", file)
}

/**
 * Pictures kept in [saved] that a test compares its windows with. A changed picture is written to [diffs] with a
 * picture of the difference, and the test fails at [assertUnchanged]. With [record] set, or when a picture has no saved
 * copy yet, the picture is saved instead. Use fake data and no dates, so the pictures stay the same from day to day.
 */
@OptIn(ExperimentalTestApi::class)
class SavedPictures(private val saved: File, private val diffs: File, private val record: Boolean) {
    private val failures = mutableListOf<String>()

    init {
        saved.mkdirs()
        diffs.mkdirs()
    }

    /**
     * Compares the root window of [test] (a dialog is not drawn) with the saved picture called [name], or saves it when
     * recording or when there is none yet.
     */
    fun check(test: DesktopComposeUiTest, name: String) {
        test.waitForIdle()
        val picture = test.onAllNodes(isRoot())[0].captureToImage().toAwtImage()
        val file = File(saved, "$name.png")
        if (record || !file.exists()) {
            ImageIO.write(picture, "png", file)
            return
        }
        val before = ImageIO.read(file)
        val changed = changedShare(before, picture)
        if (changed > ALLOWED_CHANGE) {
            ImageIO.write(picture, "png", File(diffs, "$name-new.png"))
            ImageIO.write(difference(before, picture), "png", File(diffs, "$name-diff.png"))
            failures += "$name: ${"%.2f".format(changed * 100)}% of the picture changed"
        }
    }

    /** Fails when any picture [check]ed so far changed, listing them. */
    fun assertUnchanged() {
        assertTrue(failures.isEmpty(), "Pictures changed (see ${diffs.path}):\n" + failures.joinToString("\n"))
    }

    private companion object {
        /** The share of pixels that may differ (font smoothing), before a picture counts as changed. */
        const val ALLOWED_CHANGE = 0.002

        /** How far a colour channel may move before the pixel counts as changed. */
        const val CHANNEL_TOLERANCE = 24

        fun changedShare(a: BufferedImage, b: BufferedImage): Double {
            if (a.width != b.width || a.height != b.height) return 1.0
            var changed = 0
            for (y in 0 until a.height) {
                for (x in 0 until a.width) if (differs(a.getRGB(x, y), b.getRGB(x, y))) changed++
            }
            return changed.toDouble() / (a.width * a.height)
        }

        fun differs(p: Int, q: Int): Boolean = (0..16 step 8).any { shift ->
            abs((p shr shift and 0xFF) - (q shr shift and 0xFF)) > CHANNEL_TOLERANCE
        }

        /** The new picture faded, with every changed pixel in red. */
        fun difference(a: BufferedImage, b: BufferedImage): BufferedImage {
            val out = BufferedImage(b.width, b.height, BufferedImage.TYPE_INT_RGB)
            for (y in 0 until b.height) {
                for (x in 0 until b.width) {
                    val same = x < a.width && y < a.height && !differs(a.getRGB(x, y), b.getRGB(x, y))
                    out.setRGB(x, y, if (same) (b.getRGB(x, y) and 0xFEFEFE shr 1) or 0x808080 else 0xFF0000)
                }
            }
            return out
        }
    }
}
