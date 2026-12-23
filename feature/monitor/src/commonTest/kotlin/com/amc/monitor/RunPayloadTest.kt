package com.amc.monitor

import com.amc.monitor.data.monitorJson
import com.amc.monitor.live.domain.LiveRun
import kotlin.test.Test
import kotlin.test.assertEquals

/** AMC sends null for a run's missing text fields (a start set for later has no profile or module yet). */
class RunPayloadTest {
    @Test fun a_run_with_null_fields_still_reads() {
        val run = monitorJson.decodeFromString(
            LiveRun.serializer(),
            """{"id":"r1","clientId":"c","profileName":null,"computer":"Mac",
            "computerConnected":true,"browser":"Test-1","routine":"smy","module":null,"phase":"waiting","detail":null,"refreshAllowed":false,
            "movedAt":null,"startsAt":"2026-12-05T10:00:00.000Z","approval":null,"answers":null,"startedAt":"2026-12-05T09:00:00.000Z",
            "updatedAt":"2026-12-05T09:00:00.000Z","endedAt":null}""",
        )
        assertEquals("", run.profileName)
        assertEquals("", run.module)
        assertEquals("waiting", run.phase)
    }
}
