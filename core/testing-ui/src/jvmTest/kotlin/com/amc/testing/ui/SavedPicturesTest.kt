package com.amc.testing.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runDesktopComposeUiTest
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The picture harness records a missing picture, accepts the same one and fails on a different one. */
@OptIn(ExperimentalTestApi::class)
class SavedPicturesTest {
    private fun folder(): File = kotlin.io.path.createTempDirectory("pictures").toFile()

    @Test
    fun `given no saved picture when checked then it is recorded and passes`() {
        val saved = folder()
        val pictures = SavedPictures(saved, folder(), record = false)
        runDesktopComposeUiTest(width = 40, height = 40) {
            setContent { Box(Modifier.fillMaxSize().background(Color.Red)) }
            pictures.check(this, "red")
        }
        pictures.assertUnchanged()
        assertTrue(File(saved, "red.png").exists())
    }

    @Test
    fun `given a saved picture when the window differs then the check fails and leaves the difference`() {
        val saved = folder()
        val diffs = folder()
        val pictures = SavedPictures(saved, diffs, record = false)
        runDesktopComposeUiTest(width = 40, height = 40) {
            setContent { Box(Modifier.fillMaxSize().background(Color.Red)) }
            pictures.check(this, "page")
        }
        runDesktopComposeUiTest(width = 40, height = 40) {
            setContent { Box(Modifier.fillMaxSize().background(Color.Blue)) }
            pictures.check(this, "page")
        }
        assertFailsWith<AssertionError> { pictures.assertUnchanged() }
        assertEquals(setOf("page-new.png", "page-diff.png"), diffs.list().orEmpty().toSet())
    }

    @Test
    fun `given the same window twice then the check passes`() {
        val pictures = SavedPictures(folder(), folder(), record = false)
        repeat(2) {
            runDesktopComposeUiTest(width = 40, height = 40) {
                setContent { Box(Modifier.fillMaxSize().background(Color.Green)) }
                pictures.check(this, "green")
            }
        }
        pictures.assertUnchanged()
    }
}
