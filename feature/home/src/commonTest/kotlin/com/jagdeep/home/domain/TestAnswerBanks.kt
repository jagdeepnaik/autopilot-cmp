package com.jagdeep.home.domain

import kotlinx.serialization.json.Json

/**
 * Builds a bank from a compact fixture written as `{"Module":[{"question":…,"options":[…],"answer":…}]}`.
 * Test fixtures only: the app builds banks from its SQLite files with [CourseAnswerBank.of].
 */
internal fun testBank(fixture: String): CourseAnswerBank? =
    runCatching { Json.decodeFromString<Map<String, List<CourseAnswer>>>(fixture) }.getOrNull()?.let(CourseAnswerBank::of)
