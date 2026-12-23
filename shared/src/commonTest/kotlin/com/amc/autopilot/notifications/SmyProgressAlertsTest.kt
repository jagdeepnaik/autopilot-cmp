package com.amc.autopilot.notifications

import com.amc.autopilot.platform.ProgressNotifier
import com.amc.monitor.kit.AppError
import com.amc.monitor.kit.AppResult
import com.amc.monitor.kit.PageInfo
import com.amc.monitor.kit.Paged
import com.amc.monitor.smy.domain.ProgressNotice
import com.amc.monitor.smy.domain.SmyCounts
import com.amc.monitor.smy.domain.SmyProfile
import com.amc.monitor.smy.domain.SmyProfilePage
import com.amc.monitor.smy.domain.SmyRepository
import com.amc.monitor.smy.domain.SmySort
import com.amc.monitor.smy.domain.SmyStatus
import com.amc.persistence.preferences.InMemoryPreferencesStore
import com.amc.shared.amc.AmcAccount
import com.amc.shared.amc.AmcSync
import com.amc.shared.amc.AmcSyncState
import com.amc.shared.amc.NoAmcSync
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class SmyProgressAlertsTest {
    private class FakeSmy : SmyRepository {
        var profiles = listOf<SmyProfile>()
        var offline = false
        var calls = 0
        override suspend fun profiles(
            query: String?,
            status: SmyStatus,
            sort: SmySort,
            computer: String?,
            page: Int,
        ): AppResult<SmyProfilePage> {
            calls++
            if (offline) return AppResult.Failure(AppError.Offline)
            val items = profiles.drop((page - 1) * 20).take(20)
            return AppResult.Success(
                SmyProfilePage(Paged(items, PageInfo(page, 20, profiles.size.toLong())), SmyCounts()),
            )
        }
        override fun known(id: String): SmyProfile? = null
        override suspend fun profile(id: String): AppResult<SmyProfile> = AppResult.Failure(AppError.NotFound)
    }

    private class FakeNotifier : ProgressNotifier {
        val shown = mutableListOf<ProgressNotice>()
        var background: Boolean? = null
        var asked = 0
        var cleared = 0
        override suspend fun allowed() = true
        override fun requestPermission(onAnswered: () -> Unit) {
            asked++
            onAnswered()
        }
        override fun watchPermission(onChange: () -> Unit) = Unit
        override fun show(notice: ProgressNotice) {
            shown += notice
        }
        override fun clear() {
            cleared++
        }
        override fun setBackgroundChecks(on: Boolean) {
            background = on
        }
    }

    private class FakeAmc(account: AmcAccount?) : AmcSync by NoAmcSync {
        override val state = MutableStateFlow(AmcSyncState(available = true, restored = true, account = account))
    }

    private class Setup(scope: TestScope, account: AmcAccount? = AmcAccount("Rita", id = "u1")) {
        val smy = FakeSmy()
        val notifier = FakeNotifier()
        val amc = FakeAmc(account)
        val store = InMemoryPreferencesStore("")
        val alerts = SmyProgressAlerts(amc, smy, store, notifier, scope.backgroundScope)
    }

    private fun profile(id: String, name: String, passed: Int, saved: Int = 0, finished: Boolean = false) = SmyProfile(
        id = id, displayName = name, status = if (finished) SmyStatus.Finished else SmyStatus.InProgress,
        progress =
        0,
        modulesComplete = 0,
        videosCompleted = 0, videosTotal = 0, assessmentsPassed = passed, certificatesSaved = saved,
        lastCheckedAt =
        null,
        lastSyncedAt = null, sources = emptyList(),
    )

    @Test fun the_first_look_is_silent_and_later_milestones_notify_once() = runTest {
        val setup = Setup(this)
        setup.smy.profiles = listOf(profile("p1", "Asha", 3, 2))
        setup.alerts.check()
        assertTrue(setup.notifier.shown.isEmpty())
        setup.smy.profiles = listOf(profile("p1", "Asha", 4, 3), profile("p2", "New person", 5))
        setup.alerts.check()
        assertEquals(
            listOf("Asha" to "Assessment passed (4 of 10) · Certificate saved (3 of 10)"),
            setup.notifier.shown.map {
                it.title to
                    it.text
            },
        )
        setup.alerts.check()
        assertEquals(1, setup.notifier.shown.size)
    }

    @Test fun finishing_is_notified_and_a_lower_figure_is_not() = runTest {
        val setup = Setup(this)
        setup.smy.profiles = listOf(profile("p1", "Asha", 9, 9), profile("p2", "Ben", 4))
        setup.alerts.check()
        setup.smy.profiles = listOf(profile("p1", "Asha", 10, 10, finished = true), profile("p2", "Ben", 3))
        setup.alerts.check()
        assertEquals(
            listOf("All 10 modules finished · Assessment passed (10 of 10) · Certificate saved (10 of 10)"),
            setup.notifier.shown.map {
                it.text
            },
        )
    }

    @Test fun offline_keeps_what_was_missed_for_the_next_check() = runTest {
        val setup = Setup(this)
        setup.smy.profiles = listOf(profile("p1", "Asha", 1))
        setup.alerts.check()
        setup.smy.profiles = listOf(profile("p1", "Asha", 3))
        setup.smy.offline = true
        setup.alerts.check()
        assertTrue(setup.notifier.shown.isEmpty())
        setup.smy.offline = false
        setup.alerts.check()
        assertEquals(listOf("2 assessments passed (3 of 10)"), setup.notifier.shown.map { it.text })
    }

    @Test fun every_page_is_read() = runTest {
        val setup = Setup(this)
        setup.smy.profiles = (1..45).map { profile("p$it", "Person $it", 0) }
        setup.alerts.check()
        setup.smy.profiles = setup.smy.profiles.map { if (it.id == "p45") it.copy(assessmentsPassed = 1) else it }
        setup.alerts.check()
        assertEquals(listOf("Person 45"), setup.notifier.shown.map { it.title })
    }

    @Test fun turned_off_nothing_is_read_and_turned_on_again_starts_silently() = runTest {
        val setup = Setup(this)
        setup.smy.profiles = listOf(profile("p1", "Asha", 1))
        setup.alerts.check()
        setup.alerts.setEnabled(false)
        runCurrent()
        assertEquals(false, setup.notifier.background)
        assertFalse(setup.alerts.state.value.enabled)
        val calls = setup.smy.calls
        setup.smy.profiles = listOf(profile("p1", "Asha", 5))
        setup.alerts.check()
        assertEquals(calls, setup.smy.calls)
        setup.alerts.setEnabled(true)
        runCurrent()
        assertEquals(true, setup.notifier.background)
        assertTrue(setup.notifier.shown.isEmpty(), "progress made while off is not news")
        setup.smy.profiles = listOf(profile("p1", "Asha", 6))
        setup.alerts.check()
        assertEquals(1, setup.notifier.shown.size)
    }

    @Test fun each_account_has_its_own_figures_and_the_admin_none() = runTest {
        val setup = Setup(this)
        setup.smy.profiles = listOf(profile("p1", "Asha", 1))
        setup.alerts.check()
        setup.amc.state.value = setup.amc.state.value.copy(account = AmcAccount("Ben", id = "u2"))
        setup.smy.profiles = listOf(profile("p1", "Asha", 4))
        setup.alerts.check()
        assertTrue(setup.notifier.shown.isEmpty(), "the other account's first look")
        val admin = Setup(this, AmcAccount("Admin", role = "admin", id = "u0"))
        admin.alerts.check()
        assertEquals(0, admin.smy.calls)
    }

    @Test fun the_app_checks_on_sign_in_and_every_five_minutes_and_never_asks_for_permission_by_itself() = runTest {
        val setup = Setup(this)
        setup.alerts.start()
        runCurrent()
        assertEquals(true, setup.notifier.background)
        assertEquals(1, setup.smy.calls)
        advanceTimeBy(SmyProgressAlerts.CHECK_EVERY_MILLIS + 1)
        runCurrent()
        assertEquals(2, setup.smy.calls)
        assertEquals(0, setup.notifier.asked, "asked only from Settings")
        assertEquals(0, setup.notifier.cleared, "a start leaves what is shown")
    }
}
