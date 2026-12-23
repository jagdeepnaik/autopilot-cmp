package com.amc.monitor

import com.amc.monitor.data.CopyQuestion
import com.amc.monitor.data.QaApi
import com.amc.monitor.data.SmyApi
import com.amc.monitor.kit.AppError
import com.amc.monitor.kit.AppResult
import com.amc.monitor.smy.data.AmcSmyRepository
import com.amc.monitor.smy.domain.SmySort
import com.amc.monitor.smy.domain.SmyStatus
import com.amc.monitor.ui.RouteMonitor
import com.amc.monitor.ui.monitorTopLevelRoutes
import com.amc.shared.amc.AmcAdminResult
import com.amc.shared.amc.AmcMethod
import com.amc.shared.amc.AmcProblem
import com.amc.shared.amc.AmcRequests
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

private class Sent(val method: AmcMethod, val path: List<String>, val query: Map<String, String>, val body: String?)

private class FakeRequests(private val answer: (Sent) -> AmcAdminResult<String>) : AmcRequests {
    val sent = mutableListOf<Sent>()
    override suspend fun send(
        method: AmcMethod,
        path: List<String>,
        query: Map<String, String>,
        body: String?,
    ): AmcAdminResult<String> {
        val call = Sent(method, path, query, body)
        sent += call
        return answer(call)
    }
}

class MonitorApiTest {
    private val ownPage = """
        {"scope":"own","profiles":[{"id":"smy_1","displayName":"Asha","status":"in_progress","progress":20,
         "sources":[{"accountId":"u1","accountName":"Rita","machineId":"m_1","machineLabel":"Mac","platform":"macos"}],
         "extra":"ignored"}],"page":1,"pageSize":20,"total":1,
         "counts":{"all":1,"notStarted":0,"inProgress":1,"finished":0},
         "machines":[{"id":"m_1","label":"Mac","platform":"macos"}]}
    """.trimIndent()

    @Test
    fun givenAUserWhenListingSmyThenTheOwnScopeAndComputersAreRead() = runTest {
        val requests = FakeRequests { AmcAdminResult.Done(ownPage) }
        val result = AmcSmyRepository(SmyApi(requests)).profiles("as", SmyStatus.All, SmySort.Progress, "m_1", 1)
        val page = assertIs<AppResult.Success<*>>(result).value as com.amc.monitor.smy.domain.SmyProfilePage
        assertFalse(page.everyone)
        assertEquals(listOf("m_1"), page.computers.map { it.id })
        assertEquals("Asha", page.profiles.items.single().displayName)
        val call = requests.sent.single()
        assertEquals(listOf("smy", "profiles"), call.path)
        assertEquals("m_1", call.query["machine"])
        assertEquals("as", call.query["q"])
        assertFalse("status" in call.query, "All sends no status")
    }

    @Test
    fun givenAProblemWhenCallingThenItBecomesAnAppError() = runTest {
        val api = QaApi(FakeRequests { AmcAdminResult.Failed(AmcProblem.NotAllowed) })
        assertEquals(AppResult.Failure(AppError.Forbidden), api.approve("s1"))
        val offline = QaApi(FakeRequests { AmcAdminResult.Failed(AmcProblem.Offline) })
        assertEquals(AppResult.Failure(AppError.Offline), offline.banks())
    }

    @Test
    fun givenKeepingAmcAnswerWhenDecidingThenAnswerKeyIsSentAsNull() = runTest {
        val requests = FakeRequests { AmcAdminResult.Done("""{"entry":null,"decision":{"by":"reviewer"}}""") }
        QaApi(requests).decide(CopyQuestion("smy", "sagarmeinyog-v1", "Module 3", "a".repeat(64)), null, "  ")
        val call = requests.sent.single()
        assertEquals(AmcMethod.Post, call.method)
        assertEquals(listOf("qa", "copies", "decide"), call.path)
        assertTrue(call.body!!.contains("\"answerKey\":null"))
        assertFalse(call.body!!.contains("note"), "a blank note is left out")
    }

    @Test
    fun givenAnUnreadableBodyWhenCallingThenItIsUnexpected() = runTest {
        val api = SmyApi(FakeRequests { AmcAdminResult.Done("not json") })
        assertEquals(AppResult.Failure(AppError.Unexpected), api.profile("x"))
    }

    @Test
    fun givenTheReviewerPermissionWhenListingTabsThenReviewShowsOnlyForReviewers() {
        assertEquals(
            listOf(RouteMonitor.Progress, RouteMonitor.Review, RouteMonitor.Activity, RouteMonitor.Account),
            monitorTopLevelRoutes(true),
        )
        assertEquals(
            listOf(RouteMonitor.Progress, RouteMonitor.Activity, RouteMonitor.Account),
            monitorTopLevelRoutes(false),
        )
    }
}
