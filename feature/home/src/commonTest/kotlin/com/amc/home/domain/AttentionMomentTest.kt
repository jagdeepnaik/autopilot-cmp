package com.amc.home.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AttentionMomentTest {
    private val q =
        CourseQuestion(
            "q",
            "Which option is correct?",
            listOf(CourseOption("a", "1. First"), CourseOption("b", "2. Second")),
        )
    private val bank = testBank(
        """{"Wellness":[{"question":"Which option is correct?","options":["1. First","2. Second"],"answer":"2. Second"}]}""",
    )!!
    private fun page(assessment: CourseAssessment) =
        CourseSnapshot("s", "doc", "/dashboard/courses/first", top = true, assessment = assessment)

    private fun unknownAnswer(remote: Boolean = false): CourseAutomationSession {
        val runner =
            CourseAutomationSession(
                "s",
                answerAssessments = true,
                assessmentMode = AssessmentMode.Automatic,
                remoteAssist = remote,
            )
        runner.configureAnswers(bank)
        runner.read(page(CourseAssessment("Wellness", listOf(q.copy(text = "Unknown?")))), 0)
        return runner
    }

    @Test
    fun `given nothing needs the person then there is no notification`() {
        assertNull(
            attentionMoment(
                CourseAutomationSession("s"),
                "Ravi",
                profileChoice = false,
                remoteAssist = false,
                noPhone = null,
            ),
        )
    }

    @Test
    fun `given an unknown answer then the notification names the user and the question and suggests the phone`() {
        val moment = attentionMoment(
            unknownAnswer(),
            "Ravi Kumar",
            profileChoice = false,
            remoteAssist = false,
            noPhone = null,
        )!!
        assertEquals("Answer needed · Ravi Kumar", moment.title)
        assertTrue("Unknown?" in moment.message)
        assertTrue("Answer and monitor remotely" in moment.message)
        // Same moment, same key: shown once.
        assertEquals(moment.key, attentionMoment(unknownAnswer(), "Ravi Kumar", false, false, null)!!.key)
    }

    @Test
    fun `given a question sent to the phone when no phone answers then it says so`() {
        val runner = unknownAnswer(remote = true)
        val asked = attentionMoment(runner, null, profileChoice = false, remoteAssist = true, noPhone = null)!!
        assertEquals("Question sent to your phone", asked.title)
        val silent = attentionMoment(
            runner,
            null,
            profileChoice = false,
            remoteAssist = true,
            noPhone = "open AutoPilot on your phone",
        )!!
        assertEquals("No phone is answering", silent.title)
        assertNotEquals(asked.key, silent.key)
    }

    @Test
    fun `given a profile to choose then it asks for it`() {
        assertEquals(
            "Choose the course profile",
            attentionMoment(
                CourseAutomationSession("s"),
                null,
                profileChoice = true,
                remoteAssist = false,
                noPhone = null,
            )!!.title,
        )
    }

    @Test
    fun `given an assessment question then a phone refresh is refused and outside one it is allowed`() {
        assertEquals("In an assessment; not refreshed", unknownAnswer().refreshRefusal(0))
        assertNull(CourseAutomationSession("s").refreshRefusal(0))
    }
}
