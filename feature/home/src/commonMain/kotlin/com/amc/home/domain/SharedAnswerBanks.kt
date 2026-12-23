package com.amc.home.domain

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** An answer saved by one run: the bank's file name (null: the default bank) and the run that saved it. */
data class AnswerBankSaved(val bank: String?, val by: String)

/**
 * Tells every run when one of them saves an answer (owner request, 4 December 2026), so routines running in other
 * browsers use it at once instead of at their next start.
 */
class AnswerBankChanges {
    private val mutableSaved = MutableSharedFlow<AnswerBankSaved>(extraBufferCapacity = 64)
    val saved: Flow<AnswerBankSaved> = mutableSaved.asSharedFlow()

    internal fun announce(bank: String?, by: String) {
        mutableSaved.tryEmit(AnswerBankSaved(bank, by))
    }

    /** A sync downloaded answers from AMC: every run reads its bank again (owner request, 4 December 2026). */
    fun downloadedFromAmc() {
        mutableSaved.tryEmit(AnswerBankSaved(null, FROM_AMC))
    }

    companion object {
        /** The [AnswerBankSaved.by] of answers that came from AMC. */
        const val FROM_AMC = "amc"
    }
}

/**
 * One run's answer banks: everything goes to [inner]; a successful save is also announced on [changes] as made by
 * [run]. [bank] is the file this store writes, as chosen with [forName].
 */
class AnnouncingAnswerBanks(
    private val inner: CourseAnswerBankStore,
    private val changes: AnswerBankChanges,
    private val run: String,
    private val bank: String? = null,
) : CourseAnswerBankStore by inner {
    override fun forName(name: String): CourseAnswerBankStore =
        AnnouncingAnswerBanks(inner.forName(name), changes, run, name)

    private fun <T> announced(result: T, saved: Boolean): T {
        if (saved) changes.announce(bank, run)
        return result
    }

    override suspend fun save(module: String, answer: CourseAnswer): AnswerBankSaveResult =
        inner.save(module, answer).let { announced(it, it is AnswerBankSaveResult.Saved) }

    override suspend fun saveReference(module: String, answer: CourseAnswer): Boolean =
        inner.saveReference(module, answer).let { announced(it, it) }

    override suspend fun saveReviewed(module: String, answers: List<ReviewedAnswer>): AnswerBankSaveResult =
        inner.saveReviewed(module, answers).let { announced(it, it is AnswerBankSaveResult.Saved) }

    override suspend fun saveConfirmed(module: String, answers: List<ReviewedAnswer>): AnswerBankSaveResult =
        inner.saveConfirmed(module, answers).let { announced(it, it is AnswerBankSaveResult.Saved) }
}
