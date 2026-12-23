package com.amc.autopilot.network

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KtorAmcApiTest {
    private val requests = mutableListOf<HttpRequestData>()

    private fun api(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) = KtorAmcApi(
        "https://amc.test",
        "1.1.0+build.7.gabc1234",
        MockEngine { request ->
            requests += request
            handler(request)
        },
    )

    private fun MockRequestHandleScope.json(body: String, status: HttpStatusCode = HttpStatusCode.OK) =
        respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))

    private fun HttpRequestData.bodyText() = (body as TextContent).text

    private val session = """{"accessToken":"test-access","accessTokenExpiresIn":900,""" +
        """"refreshToken":"test-refresh-2","refreshTokenExpiresAt":"2027-02-26T10:00:00.000Z","user":{"id":"u_1","name":"Tester","role":"seafarer"}}"""

    @Test fun given_smy_progress_when_sent_then_it_puts_the_contract_body_with_an_explicit_null_score() = runBlocking {
        val profile = AmcSmyProfile(
            "sagarmeinyog:asha sailor",
            "Asha Sailor",
            "2026-12-01T09:12:00Z",
            listOf(
                AmcSmyModule(
                    "Emotional Wellness",
                    4,
                    4,
                    1,
                    2,
                    assessmentPassed = true,
                    assessmentBestScore = 90.0,
                    certificateSaved = true,
                ),
                AmcSmyModule(
                    "Physical Wellness",
                    1,
                    4,
                    0,
                    0,
                    assessmentPassed = false,
                    assessmentBestScore = null,
                    certificateSaved = false,
                ),
            ),
        )
        assertEquals(1, api { json("""{"saved":1}""") }.sendSmyProgress("test-access", listOf(profile)))
        val request = requests.single()
        assertEquals(HttpMethod.Put, request.method)
        assertEquals("https://amc.test/api/apps/autopilot/v1/smy/profiles", request.url.toString())
        assertEquals("Bearer test-access", request.headers[HttpHeaders.Authorization])
        val body = Json.parseToJsonElement(request.bodyText()).jsonObject
        assertEquals(setOf("profiles"), body.keys)
        val sent = body["profiles"]!!.jsonArray.single().jsonObject
        assertEquals(setOf("profileKey", "displayName", "checkedAt", "modules"), sent.keys)
        val modules = sent["modules"]!!.jsonArray.map { it.jsonObject }
        assertEquals(
            setOf(
                "module", "videosCompleted", "videosTotal", "quizzesCompleted", "quizzesTotal",
                "assessmentPassed", "assessmentBestScore", "certificateSaved",
                "quizAnswersLearned", "assessmentAttempts",
            ),
            modules[0].keys,
        )
        assertEquals("90.0", modules[0]["assessmentBestScore"].toString())
        assertEquals("null", modules[1]["assessmentBestScore"].toString(), "sent as null, not left out")
        assertFailsWith<IllegalArgumentException> { api { json("{}") }.sendSmyProgress("t", List(21) { profile }) }
        Unit
    }

    @Test fun given_login_when_called_then_it_posts_the_contract_body_with_the_app_version() = runBlocking {
        val result = api {
            json(session)
        }.login("person@example.com", "test-password", "AutoPilot on macOS", "c".repeat(64), "macos")
        assertEquals("test-refresh-2", result.refreshToken)
        assertEquals("Tester", result.user.name)
        val request = requests.single()
        assertEquals(HttpMethod.Post, request.method)
        assertEquals("https://amc.test/api/apps/autopilot/v1/auth/login", request.url.toString())
        assertEquals("1.1.0+build.7.gabc1234", request.headers[KtorAmcApi.APP_VERSION_HEADER])
        assertEquals(null, request.headers[HttpHeaders.Authorization])
        val body = Json.parseToJsonElement(request.bodyText()).jsonObject
        assertEquals(setOf("email", "password", "deviceName", "machineId", "platform"), body.keys)
        assertEquals("c".repeat(64), body["machineId"].toString().trim('"'))
        assertEquals("macos", body["platform"].toString().trim('"'))
    }

    @Test fun given_an_approved_machine_when_logging_in_then_the_machine_and_password_flag_are_read() = runBlocking {
        val reply = session.dropLast(1) + ""","machine":{"id":"m_1","status":"approved"},"mustChangePassword":true}"""
        val result = api {
            json(reply)
        }.login("person@example.com", "test-password", "AutoPilot on macOS", "c".repeat(64), "macos")
        assertEquals("m_1", result.machine?.id)
        assertTrue(result.mustChangePassword)
    }

    @Test fun given_a_403_with_a_code_then_only_the_code_is_kept() = runBlocking {
        val error = assertFailsWith<AmcApiException.Forbidden> {
            api {
                json(
                    """{"error":"This computer is waiting for the admin's approval.","code":"MACHINE_PENDING"}""",
                    HttpStatusCode.Forbidden,
                )
            }
                .login("person@example.com", "test-password", "AutoPilot on macOS", "c".repeat(64), "macos")
        }
        assertEquals("MACHINE_PENDING", error.code)
        assertFalse(error.message.orEmpty().contains("waiting"))
        val garbled =
            assertFailsWith<AmcApiException.Forbidden> {
                api { json("not json", HttpStatusCode.Forbidden) }.browserLink("test-access")
            }
        assertEquals(null, garbled.code)
    }

    @Test fun given_change_password_when_called_then_it_posts_both_passwords_with_the_token() = runBlocking {
        val result = api {
            respond("", HttpStatusCode.NoContent)
        }.changePassword("test-access", "temporary-one", "a-new-long-password")
        assertEquals(null, result)
        val request = requests.single()
        assertEquals("https://amc.test/api/apps/autopilot/v1/auth/change-password", request.url.toString())
        assertEquals("Bearer test-access", request.headers[HttpHeaders.Authorization])
        assertEquals(
            setOf("currentPassword", "newPassword"),
            Json.parseToJsonElement(request.bodyText()).jsonObject.keys,
        )
        val renewed = api { json(session) }.changePassword("test-access", "temporary-one", "a-new-long-password")
        assertEquals("test-refresh-2", renewed?.refreshToken)
    }

    @Test fun given_a_browser_link_on_the_same_site_then_it_is_returned_and_another_site_is_refused() = runBlocking {
        val link = api {
            json("""{"url":"https://amc.test/link#secret-token","expiresIn":60}""")
        }.browserLink("test-access")
        assertEquals("https://amc.test/link#secret-token", link.url)
        assertFalse(link.toString().contains("secret-token"))
        assertEquals("https://amc.test/api/apps/autopilot/v1/auth/browser-link", requests.last().url.toString())
        assertEquals(HttpMethod.Post, requests.last().method)
        assertFailsWith<AmcApiException.ServerTrouble> {
            api { json("""{"url":"https://elsewhere.test/link#t","expiresIn":60}""") }.browserLink("test-access")
        }
        assertFailsWith<AmcApiException.ServerTrouble> {
            api { json("""{"url":"http://amc.test/link#t","expiresIn":60}""") }.browserLink("test-access")
        }
        Unit
    }

    @Test fun given_admin_routes_when_called_then_paths_queries_and_bodies_follow_the_contract() = runBlocking {
        val account = """{"id":"a_1","name":"Asha","email":"asha@example.com","role":"seafarer",""" +
            """"status":"active","machineLimit":2,"approvedMachines":1,"pendingMachines":0,"mustChangePassword":true,"createdAt":"2026-11-28T10:00:00.000Z","lastSignInAt":null}"""
        val machine = """{"id":"m_1","machineId":"${"d".repeat(
            64,
        )}","label":"AutoPilot on Windows","platform":"windows","status":"pending","firstSeenAt":"2026-11-28T10:00:00.000Z","lastSeenAt":"2026-11-28T10:00:00.000Z","approvedAt":null,"account":{"id":"a_1","name":"Asha","email":"asha@example.com"}}"""
        val api = api { request ->
            when (request.url.encodedPath) {
                "/api/apps/autopilot/v1/admin/accounts" -> if (request.method ==
                    HttpMethod.Post
                ) {
                    json("""{"account":$account,"temporaryPassword":"temp-pass-123"}""", HttpStatusCode.Created)
                } else {
                    json("""{"accounts":[$account],"page":1,"pageSize":50,"total":1}""")
                }

                "/api/apps/autopilot/v1/admin/accounts/a_1" -> json("""{"account":$account}""")

                "/api/apps/autopilot/v1/admin/accounts/a_1/reset-password" -> json(
                    """{"temporaryPassword":"temp-pass-456"}""",
                )

                "/api/apps/autopilot/v1/admin/machines" -> json(
                    """{"machines":[$machine],"page":1,"pageSize":50,"total":1}""",
                )

                "/api/apps/autopilot/v1/admin/machines/m_1/approve" -> json(
                    """{"error":"The account has reached its machine limit."}""",
                    HttpStatusCode.Conflict,
                )

                else -> json("""{"machine":$machine}""")
            }
        }
        assertEquals("Asha", api.adminAccounts("test-access", "active", "asha", 1, 50).accounts.single().name)
        assertEquals(
            "https://amc.test/api/apps/autopilot/v1/admin/accounts?status=active&q=asha&page=1&pageSize=50",
            requests.last().url.toString(),
        )
        val created = api.adminCreateAccount("test-access", AmcCreateAccountRequest("Asha", "asha@example.com", 2))
        assertEquals("temp-pass-123", created.temporaryPassword)
        assertFalse(created.toString().contains("temp-pass-123"))
        assertEquals(
            setOf("name", "email", "machineLimit"),
            Json.parseToJsonElement(requests.last().bodyText()).jsonObject.keys,
        )
        api.adminUpdateAccount("test-access", "a_1", AmcUpdateAccountRequest(status = "disabled"))
        assertEquals(HttpMethod.Patch, requests.last().method)
        assertEquals(setOf("status"), Json.parseToJsonElement(requests.last().bodyText()).jsonObject.keys)
        assertEquals("temp-pass-456", api.adminResetPassword("test-access", "a_1"))
        val machines = api.adminMachines("test-access", "pending", 1, 50)
        assertEquals(
            "https://amc.test/api/apps/autopilot/v1/admin/machines?status=pending&page=1&pageSize=50",
            requests.last().url.toString(),
        )
        assertEquals("Asha", machines.machines.single().account?.name)
        assertFailsWith<AmcApiException.Conflict> { api.adminApproveMachine("test-access", "m_1") }
        assertEquals("m_1", api.adminRevokeMachine("test-access", "m_1").id)
        assertEquals("https://amc.test/api/apps/autopilot/v1/admin/machines/m_1/revoke", requests.last().url.toString())
    }

    @Test fun given_hostile_urls_then_only_this_site_counts_as_the_same_site() {
        val api = KtorAmcApi("https://amc.test", "v", MockEngine { respond("") })
        assertTrue(api.isSameSite("https://amc.test/link#t"))
        assertTrue(api.isSameSite("https://AMC.test/link#t"))
        assertFalse(api.isSameSite("https://amc.test.evil.example/link#t"))
        assertFalse(api.isSameSite("https://user@amc.test/link#t"))
        assertFalse(api.isSameSite("https://amc.test:8443/link#t"))
        assertFalse(api.isSameSite("javascript:alert(1)"))
    }

    @Test fun given_entries_when_called_then_it_sends_the_bearer_token_and_cursor_and_reads_the_page() = runBlocking {
        val page = """{"entries":[{"id":"e_1","bank":"smy","bankName":"sagarmeinyog-v1","module":"Module 3","question":"Q?","questionKey":"${"a".repeat(
            64,
        )}",
            "options":[{"position":1,"text":"Two"},{"position":2,"text":"Three"}],
            "answers":[{"text":"Three","answerKey":"${"b".repeat(
            64,
        )}"}],"source":"bundled","status":"approved","revision":1042,"updatedAt":"2026-11-28T09:12:00.000Z","extra":"ignored"}],
            "nextAfter":1042,"hasMore":false}"""
        val result = api { json(page) }.entries("test-access", "smy", 1000, 500)
        assertEquals(1042, result.nextAfter)
        assertEquals("Three", result.entries.single().answers.single().text)
        assertEquals("sagarmeinyog-v1", result.entries.single().bankName)
        // A server that predates admin corrections leaves the flag out: not authoritative.
        assertFalse(result.entries.single().authoritative)
        val request = requests.single()
        assertEquals(
            "https://amc.test/api/apps/autopilot/v1/qa/banks/smy/entries?after=1000&limit=500",
            request.url.toString(),
        )
        assertEquals("Bearer test-access", request.headers[HttpHeaders.Authorization])
    }

    @Test fun given_an_authoritative_entry_when_the_page_is_read_then_the_flag_is_kept() = runBlocking {
        val page = """{"entries":[{"id":"e_2","bank":"smy","bankName":"sagarmeinyog-v1","module":"Module 3","question":"Q?","questionKey":"${"a".repeat(
            64,
        )}",
            "options":[{"position":1,"text":"Two"},{"position":2,"text":"Three"}],
            "answers":[{"text":"Two","answerKey":"two"}],"source":"bundled","status":"approved","authoritative":true,"revision":1043}],
            "nextAfter":1043,"hasMore":false}"""
        assertTrue(api { json(page) }.entries("test-access", "smy", 1042, 500).entries.single().authoritative)
    }

    @Test fun given_submissions_when_sent_then_the_body_has_no_unknown_fields() = runBlocking {
        val submission =
            AmcSubmission(
                "6f1d2a7e-0000-4000-8000-000000000000", "sagarmeinyog-v1", "Module 3", "Q?", "a".repeat(64),
                listOf(AmcOption(1, "Two"), AmcOption(2, "Three")),
                AmcAnswer("Three", "b".repeat(64)), "2026-11-28T08:55:10Z", "2026-11-28T08:56:00Z",
            )
        val results = api {
            json("""{"results":[{"clientId":"6f1d2a7e-0000-4000-8000-000000000000","status":"conflict"}]}""")
        }
            .submit("test-access", "smy", listOf(submission))
        assertEquals("conflict", results.single().status)
        val body = Json.parseToJsonElement(requests.single().bodyText()).jsonObject
        val sent = body["submissions"]!!.jsonArray.single().jsonObject
        assertEquals(
            setOf(
                "clientId", "bankName", "module", "question", "questionKey",
                "options", "answer", "learnedAt", "reviewedAt",
            ),
            sent.keys,
        )
        assertEquals(setOf("position", "text"), sent["options"]!!.jsonArray.first().jsonObject.keys)
        assertEquals(setOf("text", "answerKey"), sent["answer"]!!.jsonObject.keys)
    }

    @Test
    fun given_a_submission_with_where_it_was_learned_when_sent_then_the_origin_follows_the_contract() = runBlocking {
        val submission =
            AmcSubmission(
                "6f1d2a7e-0000-4000-8000-000000000001",
                "sagarmeinyog-v1",
                "Module 3",
                "Q?",
                "a".repeat(64),
                listOf(AmcOption(1, "Two"), AmcOption(2, "Three")),
                AmcAnswer("Three", "three"),
                origin = AmcOrigin("quiz", "Module 3 quiz"),
            )
        api {
            json("""{"results":[{"clientId":"6f1d2a7e-0000-4000-8000-000000000001","status":"pending"}]}""")
        }.submit("test-access", "smy", listOf(submission))
        val sent = Json.parseToJsonElement(
            requests.single().bodyText(),
        ).jsonObject["submissions"]!!.jsonArray.single().jsonObject
        assertEquals(setOf("kind", "name"), sent["origin"]!!.jsonObject.keys)
        assertEquals("\"quiz\"", sent["origin"]!!.jsonObject["kind"].toString())
        // Only what the contract allows is sent; anything else goes without an origin rather than being refused.
        assertEquals(null, AmcOrigin.of("guess", "Module 3 quiz"))
        assertEquals(null, AmcOrigin.of("quiz", " "))
        assertEquals(200, AmcOrigin.of("assessment", "x".repeat(300))!!.name.length)
    }

    @Test fun given_error_statuses_when_called_then_they_map_to_safe_exceptions() = runBlocking {
        suspend fun failureFor(status: HttpStatusCode, headers: Map<String, String> = emptyMap()): AmcApiException =
            assertFailsWith<AmcApiException> {
                KtorAmcApi(
                    "https://amc.test",
                    "v",
                    MockEngine {
                        respond(
                            """{"error":"Something a person can read about test-refresh-2"}""",
                            status,
                            io.ktor.http.Headers.build { headers.forEach { (k, v) -> append(k, v) } },
                        )
                    },
                ).refresh("test-refresh-1")
            }
        assertTrue(failureFor(HttpStatusCode.Unauthorized) is AmcApiException.Unauthorized)
        assertTrue(failureFor(HttpStatusCode.NotFound) is AmcApiException.NotFound)
        assertTrue(failureFor(HttpStatusCode.BadRequest) is AmcApiException.Rejected)
        assertTrue(failureFor(HttpStatusCode.ServiceUnavailable) is AmcApiException.ServerTrouble)
        val limited = failureFor(HttpStatusCode.TooManyRequests, mapOf(HttpHeaders.RetryAfter to "42"))
        assertEquals(42L, (limited as AmcApiException.RateLimited).retryAfterSeconds)
        // No response body or token ever reaches the exception text.
        assertFalse(limited.message.orEmpty().contains("test-refresh"))
        assertFalse(failureFor(HttpStatusCode.Unauthorized).message.orEmpty().contains("test-refresh"))
    }

    @Test fun given_the_network_fails_when_called_then_it_reports_offline() = runBlocking {
        val failing =
            KtorAmcApi(
                "https://amc.test",
                "v",
                MockEngine {
                    throw java.io.IOException("connection reset for test-refresh-1")
                },
            )
        val error = assertFailsWith<AmcApiException.Offline> { failing.refresh("test-refresh-1") }
        assertFalse(error.message.orEmpty().contains("test-refresh"))
    }

    @Test fun given_a_base_url_when_checked_then_only_https_or_loopback_http_is_allowed() {
        assertTrue(KtorAmcApi.isAllowedBaseUrl("https://amc.naikio.in"))
        assertTrue(KtorAmcApi.isAllowedBaseUrl("http://127.0.0.1:4000"))
        assertFalse(KtorAmcApi.isAllowedBaseUrl("http://amc.naikio.in"))
        assertFalse(KtorAmcApi.isAllowedBaseUrl("https://user:pass@amc.naikio.in"))
        assertFalse(KtorAmcApi.isAllowedBaseUrl("ftp://amc.naikio.in"))
        assertFailsWith<IllegalArgumentException> { KtorAmcApi("http://example.com", "v", MockEngine { respond("") }) }
    }

    @Test fun given_a_run_log_when_uploaded_then_it_posts_gzipped_json_with_the_bearer_token() = runBlocking {
        val body = """{"runId":"r1","header":{"type":"run.start","runId":"r1"},"events":[],"end":null,""" +
            """"truncated":false}"""
        val status = api { json("""{"runId":"r1","status":"stored"}""") }.uploadRun("test-access", body)
        assertEquals("stored", status)
        val request = requests.single()
        assertEquals(HttpMethod.Post, request.method)
        assertEquals("https://amc.test/api/apps/autopilot/v1/diagnostics/runs", request.url.toString())
        assertEquals("Bearer test-access", request.headers[HttpHeaders.Authorization])
        assertEquals("1.1.0+build.7.gabc1234", request.headers[KtorAmcApi.APP_VERSION_HEADER])
        val content = request.body as io.ktor.http.content.OutgoingContent.ByteArrayContent
        assertEquals(
            "gzip",
            request.headers[HttpHeaders.ContentEncoding] ?: content.headers[HttpHeaders.ContentEncoding],
        )
        val inflated = java.util.zip.GZIPInputStream(content.bytes().inputStream()).readBytes().decodeToString()
        assertEquals(body, inflated)
    }

    @Test fun given_a_too_large_or_malformed_run_when_uploaded_then_it_is_rejected() = runBlocking {
        val tooLarge =
            assertFailsWith<AmcApiException.Rejected> {
                api { json("""{"error":"Too large"}""", HttpStatusCode.PayloadTooLarge) }.uploadRun("a", "{}")
            }
        assertEquals(413, tooLarge.status)
        val malformed =
            assertFailsWith<AmcApiException.Rejected> {
                api { json("""{"error":"Bad"}""", HttpStatusCode.BadRequest) }.uploadRun("a", "{}")
            }
        assertEquals(400, malformed.status)
    }

    @Test fun given_the_update_check_when_called_then_it_asks_without_a_token_and_404_means_nothing_published() =
        runBlocking {
            val latest = api {
                json(
                    """{"platform":"macos","version":"1.1.1","build":171,"commit":"abc1234","releasedAt":"2026-11-28T12:00:00.000Z","downloadUrl":"https://amc.test/downloads"}""",
                )
            }.latestBuild("macos")
            assertEquals(LatestBuild("1.1.1", 171, "https://amc.test/downloads"), latest)
            assertEquals("https://amc.test/api/apps/autopilot/v1/update/macos", requests.last().url.toString())
            assertEquals(null, requests.last().headers[HttpHeaders.Authorization])
            assertEquals(null, api { json("""{"error":"Not found"}""", HttpStatusCode.NotFound) }.latestBuild("linux"))
        }

    @Test
    fun given_a_namespace_request_when_sent_then_it_goes_under_autopilot_v1_with_the_token_and_query() = runBlocking {
        val api = api { json("""{"profiles":[]}""") }
        assertEquals(
            """{"profiles":[]}""",
            api.request("tok", "GET", listOf("smy", "profiles"), mapOf("machine" to "m 1"), null),
        )
        assertEquals("https://amc.test/api/apps/autopilot/v1/smy/profiles?machine=m+1", requests.last().url.toString())
        assertEquals("Bearer tok", requests.last().headers[HttpHeaders.Authorization])
        api.request("tok", "POST", listOf("qa", "submissions", "s/1", "approve"), emptyMap(), null)
        assertEquals(
            "https://amc.test/api/apps/autopilot/v1/qa/submissions/s%2F1/approve",
            requests.last().url.toString(),
        )
        assertEquals("{}", requests.last().bodyText())
        assertFailsWith<IllegalArgumentException> {
            api.request("tok", "POST", listOf("auth", "logout"), emptyMap(), null)
        }
        assertFailsWith<IllegalArgumentException> { api.request("tok", "GET", listOf("qa", ".."), emptyMap(), null) }
        Unit
    }
}
