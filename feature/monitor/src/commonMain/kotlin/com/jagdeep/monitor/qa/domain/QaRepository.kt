package com.jagdeep.monitor.qa.domain

import com.jagdeep.monitor.kit.AppResult
import com.jagdeep.monitor.kit.Paged

/** Q&A review, the Q&A database and the Q&A copies on Cosmos (admin only). Every write is sent once. */
interface QaRepository {
    suspend fun banks(): AppResult<List<Bank>>

    suspend fun submissions(status: ReviewStatus, bank: String?, page: Int): AppResult<Paged<Submission>>

    suspend fun approve(id: String): AppResult<Unit>

    suspend fun reject(id: String, reason: String?): AppResult<Unit>

    /** Searches the question text ([query]); [retired] null for both approved and retired entries. */
    suspend fun search(
        bank: String?,
        query: String?,
        problem: ProblemKind?,
        retired: Boolean?,
        page: Int,
    ): AppResult<Paged<EntrySummary>>

    suspend fun problems(bank: String?, kind: ProblemKind?, page: Int): AppResult<ProblemPage>

    suspend fun entry(id: String): AppResult<EntryDetail>

    suspend fun correct(id: String, answerPositions: List<Int>, note: String?): AppResult<EntryDetail>

    suspend fun retire(id: String, note: String?): AppResult<Unit>

    suspend fun restore(id: String, note: String?): AppResult<Unit>

    /** Where the apps' copies differ from Cosmos (contract 06); [kind] null for every difference. */
    suspend fun copies(bank: String?, kind: CopyKind?, page: Int): AppResult<Paged<CopyItem>>

    /** Makes [answerKey] Cosmos's approved answer for [item]'s question, or with null keeps Cosmos's answer. */
    suspend fun decide(item: CopyItem, answerKey: String?, note: String?): AppResult<Unit>
}
