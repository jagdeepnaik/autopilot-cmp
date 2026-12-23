package com.amc.settings.domain

import com.amc.shared.amc.AmcSignInResult
import com.amc.shared.amc.AmcSync
import com.amc.shared.amc.NoAmcSync
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class ApprovalWaitTest {
    private class Answers(vararg results: AmcSignInResult) : AmcSync by NoAmcSync {
        val left = ArrayDeque(results.toList())
        var tries = 0
        override suspend fun signIn(email: String, password: String): AmcSignInResult {
            tries++
            return left.removeFirst()
        }
    }

    @Test fun a_waiting_computer_signs_in_by_itself_once_approved() = runTest {
        val amc =
            Answers(
                AmcSignInResult.MachinePending,
                AmcSignInResult.MachinePending,
                AmcSignInResult.Offline,
                AmcSignInResult.SignedIn,
            )
        var told = 0
        assertEquals(AmcSignInResult.SignedIn, signInWhenApproved(amc, "a@example.com", "test-password") { told++ })
        assertEquals(4, amc.tries)
        assertEquals(3, told)
        assertEquals(3 * APPROVAL_RETRY_MILLIS, currentTime)
    }

    @Test fun a_wrong_password_or_a_first_offline_try_ends_at_once() = runTest {
        assertEquals(
            AmcSignInResult.WrongEmailOrPassword,
            signInWhenApproved(Answers(AmcSignInResult.WrongEmailOrPassword), "a", "b") {
            },
        )
        assertEquals(AmcSignInResult.Offline, signInWhenApproved(Answers(AmcSignInResult.Offline), "a", "b") {})
    }

    @Test fun it_stops_waiting_after_an_hour() = runTest {
        val amc = Answers(*Array(400) { AmcSignInResult.MachinePending })
        assertEquals(AmcSignInResult.MachinePending, signInWhenApproved(amc, "a", "b") {})
        assertEquals(APPROVAL_WAIT_MILLIS, currentTime)
    }
}
