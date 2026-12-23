package com.amc.home.data

import com.amc.home.domain.ClickPoint
import com.amc.home.domain.ClickRoutine
import com.amc.home.domain.ClickTarget
import com.amc.home.domain.CourseAutomationRoutine
import com.amc.home.domain.RunLimit
import com.amc.home.domain.ScrollClickRoutine
import com.amc.persistence.preferences.InMemoryPreferencesStore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class PreferencesRoutineRepositoryTest {
    @Test
    fun `retired helper records do not discard surviving routines or selection`() = runTest {
        val store =
            InMemoryPreferencesStore(
                """{"selectedId":"smy","routines":[{"type":"pageHelper","id":"old-page","name":"Old page"},{"type":"click","id":"click","name":"Click"},{"type":"courseHelper","id":"old-course","name":"Old course"},{"type":"courseAutomation","id":"smy","name":"My yoga","playbackSpeed":2.0}]}""",
            )
        val repository = repository(store)
        assertEquals(listOf("click", "smy"), repository.library.value!!.routines.map { it.id })
        assertEquals("smy", repository.library.value!!.selected?.id)
        repository.save(ClickRoutine("extra", "Extra"))
        runCurrent()
        val saved = repository(store).library.value!!
        assertEquals(listOf("click", "smy", "extra"), saved.routines.map { it.id })
        assertEquals(2.0, (saved.routines[1] as CourseAutomationRoutine).playbackSpeed)
    }

    @Test
    fun `routines saved with old file-name Q and A banks are rewritten once with plain names`() = runTest {
        val saved =
            """{"selectedId":"o","routines":[{"type":"courseAutomation","id":"s","name":"Yoga",""" +
                """"answerBankFile":"sagarmeinyog-ver-1.0.json"},""" +
                """{"type":"oceanTG","id":"o","name":"Ocean","answerBankFile":"oceantg-ver-1.0.json",""" +
                """"courseCodes":["1108"]},""" +
                """{"type":"dgsELearning","id":"d","name":"DGS","requiredHours":2.0,""" +
                """"answerBankFile":"dgs-elearning.json"},""" +
                """{"type":"courseAutomation","id":"c","name":"Custom","answerBankFile":"fleet-ver-2.0.json"}]}"""
        val store = InMemoryPreferencesStore(saved)
        val library = repository(store).library.value!!
        val names = library.routines.associate { it.id to (it as? CourseAutomationRoutine)?.answerBank }
        assertEquals("fleet-v2", names["c"])
        assertEquals(
            listOf("sagarmeinyog-v1", "oceantg-v1", "dgs-elearning-v1", "fleet-v2"),
            library.routines.map {
                when (it) {
                    is CourseAutomationRoutine -> it.answerBank
                    is com.amc.home.domain.OceanTGRoutine -> it.answerBank
                    is com.amc.home.domain.DgsELearningRoutine -> it.answerBank
                    else -> null
                }
            },
        )
        val rewritten = store.data.value
        assertTrue("ver-1.0" !in rewritten && ".json" !in rewritten, rewritten)
        assertEquals("o", library.selected?.id)
        // The routine kept every other setting, and a second start changes nothing.
        assertEquals(listOf("1108"), (library.routines[1] as com.amc.home.domain.OceanTGRoutine).courseCodes)
        repository(store)
        assertEquals(rewritten, store.data.value)
    }

    @Test
    fun `a saved MarineSamraj routine from an older version is skipped and the other routines load`() = runTest {
        val saved = """{"selectedId":"click","routines":[""" +
            """{"type":"marineSamraj","id":"m","name":"Marine","answerBankFile":"marinesamraj-public-v1",""" +
            """"maxPages":25,"includeBookmarks":true},""" +
            """{"type":"click","id":"click","name":"Click"},""" +
            """{"type":"oceanTG","id":"o","name":"Ocean","answerBankFile":"oceantg-v1","courseCodes":["1108"]},""" +
            """{"type":"marineSamraj","id":"m2","name":"Marine two"}]}"""
        val store = InMemoryPreferencesStore(saved)
        val library = repository(store).library.value!!
        assertEquals(listOf("click", "o"), library.routines.map { it.id })
        assertEquals("click", library.selected?.id)
        // Loading alone changes nothing on disk; a later save keeps the readable routines and the selection.
        assertEquals(saved, store.data.value)
        val repository = repository(store)
        repository.save(ClickRoutine("extra", "Extra"))
        runCurrent()
        assertEquals(listOf("click", "o", "extra"), repository(store).library.value!!.routines.map { it.id })
    }

    @Test
    fun `routines with an unreadable record are read with plain names but not rewritten`() = runTest {
        val saved = """{"routines":[{"type":"retiredKind","id":"x","name":"Old"},{"type":"courseAutomation",""" +
            """"id":"s","name":"Yoga","answerBankFile":"sagarmeinyog-ver-1.0.json"}]}"""
        val store = InMemoryPreferencesStore(saved)
        assertEquals(
            "sagarmeinyog-v1",
            (repository(store).library.value!!.routines.single() as CourseAutomationRoutine).answerBank,
        )
        assertEquals(saved, store.data.value)
    }

    private val full = ClickRoutine(
        id = "r",
        name = "Full",
        target = ClickTarget.AtPoints(
            listOf(
                ClickPoint(1, 2),
                ClickPoint(3, 4, delayMillis = 250, button = com.amc.autopilot.automation.PointerButton.Middle),
            ),
        ),
        limit = RunLimit.Passes(3),
        onlyInApp = "Google Chrome",
    )

    private fun TestScope.repository(store: InMemoryPreferencesStore<String>) =
        PreferencesRoutineRepository(store, backgroundScope).also { runCurrent() }

    @Test
    fun `given a first install when read then there are no routines until the user creates one`() = runTest {
        val library = repository(InMemoryPreferencesStore("")).library.value!!
        assertTrue(library.routines.isEmpty())
        assertNull(library.selected)
    }

    @Test
    fun `given routines saved by an earlier install when a new build reads them then they are all there`() = runTest {
        val store =
            InMemoryPreferencesStore(
                """{"selectedId":"b","routines":[{"type":"click","id":"a","name":"A"},{"type":"click","id":"b","name":"B"}]}""",
            )
        val library = repository(store).library.value!!
        assertEquals(listOf("A", "B"), library.routines.map { it.name })
        assertEquals("b", library.selected?.id)
    }

    @Test
    fun `given a saved routine when read back by a new instance then every field survives`() = runTest {
        val store = InMemoryPreferencesStore("")
        repository(store).save(full)
        runCurrent()
        val reloaded = repository(store).library.value!!
        assertEquals(full, reloaded.routines.last())
        assertEquals(full, reloaded.selected)
    }

    @Test
    fun `given an edited routine when saved then it replaces the old one in place`() = runTest {
        val repository = repository(InMemoryPreferencesStore(""))
        repository.save(full)
        repository.save(full.copy(name = "Edited"))
        runCurrent()
        assertEquals(listOf("Edited"), repository.library.value!!.routines.map { it.name })
    }

    @Test
    fun `given every routine deleted when reopened then none comes back`() = runTest {
        val store = InMemoryPreferencesStore("")
        val repository = repository(store)
        repository.save(full)
        repository.library.value!!.routines.forEach { repository.delete(it.id) }
        runCurrent()
        val reloaded = repository(store).library.value!!
        assertTrue(reloaded.routines.isEmpty())
        assertNull(reloaded.selected)
    }

    @Test
    fun `given a selection when another routine is deleted then the selection stays`() = runTest {
        val repository = repository(InMemoryPreferencesStore(""))
        repository.save(ClickRoutine("other", "Other"))
        repository.save(full)
        repository.select("r")
        repository.delete("other")
        runCurrent()
        assertEquals(full, repository.library.value!!.selected)
    }

    @Test
    fun `given every kind of routine when saved and read back then each keeps its kind and fields`() = runTest {
        val store = InMemoryPreferencesStore("")
        val scroll =
            ScrollClickRoutine(
                "s",
                "Next pages",
                ClickPoint(640, 880),
                rounds = 7,
                pixelsPerSecond = 120,
                watchVideos = false,
            )
        val helper = CourseAutomationRoutine("h", "Course", playbackSpeed = 1.5)
        repository(store).run {
            save(full)
            save(scroll)
            save(helper)
        }
        runCurrent()
        val reloaded = repository(store).library.value!!
        assertEquals(listOf(full, scroll, helper), reloaded.routines)
    }

    @Test
    fun `given routines saved before there were kinds when read then they load as click routines`() = runTest {
        val raw = """{"routines":[{"id":"old","name":"Saved last week","intervalMillis":500,""" +
            """"target":{"type":"points","points":[{"x":1,"y":2}]}}],"selectedId":"old"}"""
        val routine = repository(InMemoryPreferencesStore(raw)).library.value!!.selected
        assertEquals(
            ClickRoutine(
                "old",
                "Saved last week",
                target = ClickTarget.AtPoints(listOf(ClickPoint(1, 2))),
                intervalMillis = 500,
            ),
            routine,
        )
    }

    @Test
    fun `given one routine that can't be read when loading then the others still load`() = runTest {
        val raw = """{"routines":[{"type":"scrollClick","id":"broken"},{"id":"ok","name":"Fine"}],"selectedId":"ok"}"""
        val library = repository(InMemoryPreferencesStore(raw)).library.value!!
        assertEquals(listOf("Fine"), library.routines.map { it.name })
    }

    @Test
    fun `given an unknown future field when read then the routine still loads`() = runTest {
        val raw = """{"routines":[{"id":"x","name":"Old","colour":"red"}],"selectedId":"x","extra":1}"""
        assertEquals("Old", repository(InMemoryPreferencesStore(raw)).library.value!!.selected?.name)
    }
}
