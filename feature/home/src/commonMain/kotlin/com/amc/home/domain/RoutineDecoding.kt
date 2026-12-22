package com.amc.home.domain

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * One saved routine; one saved before there were kinds has no type and is a click routine. A Q&A bank saved
 * under its old file name (before 1.9.0, for example `sagarmeinyog-ver-1.0.json`) reads as its plain name.
 */
internal fun decodeRoutine(element: JsonElement, json: Json): Routine? {
    val saved = element as? JsonObject ?: return null
    val typed = if ("type" in saved) saved else JsonObject(saved + ("type" to JsonPrimitive(CLICK_ROUTINE_TYPE)))
    return runCatching { json.decodeFromJsonElement(Routine.serializer(), withCurrentBankName(typed)) }.getOrNull()
}

/** True when [element] is a saved routine whose Q&A bank still has an old file name. */
internal fun hasLegacyBankName(element: JsonElement): Boolean {
    val saved = (element as? JsonObject)?.get(ANSWER_BANK_KEY) as? JsonPrimitive ?: return false
    val name = saved.contentOrNull ?: return false
    return com.amc.autopilot.database.qa.QuestionAnswerBankNames.current(name) != name
}

private fun withCurrentBankName(saved: JsonObject): JsonObject {
    val name = (saved[ANSWER_BANK_KEY] as? JsonPrimitive)?.contentOrNull ?: return saved
    val current = com.amc.autopilot.database.qa.QuestionAnswerBankNames.current(name)
    return if (current == name) saved else JsonObject(saved + (ANSWER_BANK_KEY to JsonPrimitive(current)))
}

/** The routines' stored key for the Q&A bank name (kept from when it was a file name). */
private const val ANSWER_BANK_KEY = "answerBankFile"
