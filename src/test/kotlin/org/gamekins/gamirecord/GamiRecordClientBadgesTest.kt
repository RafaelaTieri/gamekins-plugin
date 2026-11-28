package org.gamekins.gamirecord

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FeatureSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import java.io.IOException
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException
import java.time.Duration

class GamiRecordClientBadgesTest : FeatureSpec({
    val mbox = "mailto:participant+tag@example.org"
    val badge = """{"badgeIri":"urn:badge:first","statementId":"12345678-1234-4234-8234-123456789abc","name":"First","description":"Completed","earnedAt":"2026-11-23T12:00:00Z","projectIri":"urn:project:demo","applicationIri":"urn:app:demo"}"""
    fun body(rows: String = badge, total: Int = if (rows.isEmpty()) 0 else 1) =
        """{"mbox":"$mbox","total":$total,"badges":[$rows]}"""
    fun transport(body: String, status: Int = 200): HttpClient = mockk<HttpClient>().also { client ->
        val response = mockk<HttpResponse<String>>()
        every { response.statusCode() } returns status
        every { response.body() } returns body
        every { client.send(any(), any<HttpResponse.BodyHandler<String>>()) } returns response
    }
    feature("Earned badge read-only HTTP contract") {
        scenario("GET preserves the API prefix, encodes actor identity and has a timeout") {
            val client = transport(body())
            val request = slot<HttpRequest>()
            val response = mockk<HttpResponse<String>>()
            every { response.statusCode() } returns 200
            every { response.body() } returns body()
            every { client.send(capture(request), any<HttpResponse.BodyHandler<String>>()) } returns response
            val result = GamiRecordClient("http://localhost/api/", client).getEarnedBadges(mbox).single()
            result.name shouldBe "First"
            result.description shouldBe "Completed"
            result.projectIri shouldBe "urn:project:demo"
            result.toString().contains(mbox) shouldBe false
            request.captured.method() shouldBe "GET"
            request.captured.uri().path shouldBe "/api/badges/earned"
            java.net.URLDecoder.decode(request.captured.uri().rawQuery.substringAfter("mbox="),
                java.nio.charset.StandardCharsets.UTF_8) shouldBe mbox
            request.captured.timeout().get() shouldBe Duration.ofSeconds(2)
            request.captured.bodyPublisher().isPresent shouldBe false
        }
        scenario("Empty lists and absent or null optional metadata are valid") {
            GamiRecordClient("http://localhost", transport(body(""))).getEarnedBadges(mbox) shouldBe emptyList()
            val minimal = """{"badgeIri":"urn:badge:first","statementId":"statement"}"""
            for (row in listOf(minimal, minimal.dropLast(1) + ",\"name\":null,\"description\":null,\"earnedAt\":null}")) {
                val result = GamiRecordClient("http://localhost", transport(body(row))).getEarnedBadges(mbox).single()
                result.name shouldBe null
                result.description shouldBe null
                result.earnedAt shouldBe null
                result.projectIri shouldBe null
            }
        }
        scenario("Unadvertised image URLs are ignored and never fetched") {
            val row = badge.dropLast(1) + ",\"imageUrl\":\"javascript:alert(1)\"}"
            GamiRecordClient("http://localhost", transport(body(row))).getEarnedBadges(mbox).single().name shouldBe "First"
        }
        scenario("HTTP 4xx and 5xx do not expose remote bodies") {
            for (status in listOf(400, 403, 404, 500, 503)) {
                val error = shouldThrow<GamiRecordHttpException> {
                    GamiRecordClient("http://localhost", transport("private@example.org", status)).getEarnedBadges(mbox)
                }
                error.statusCode shouldBe status
                error.message!!.contains("private@example.org") shouldBe false
            }
        }
        scenario("Invalid actor identifiers are rejected before any HTTP") {
            for (actor in listOf("", "participant@example.org", "mailto:invalid", "mailto:a@b c")) {
                shouldThrow<IllegalArgumentException> { GamiRecordClient("http://localhost", mockk()).getEarnedBadges(actor) }
            }
        }
        scenario("Invalid JSON, wrong actors, inconsistent totals and metadata types are failures") {
            for (invalid in listOf("", "null", "{}", "[]", "<html>error</html>", body() + " {}",
                body().replace(mbox, "mailto:other@example.org"), body(total = 0), body().replace("\"total\":1", "\"total\":\"1\""),
                body("null"), body(badge.replace("\"First\"", "42")),
                body(badge.replace("\"urn:badge:first\"", "\"relative\"")),
                body(badge.replace("\"2026-11-23T12:00:00Z\"", "\"invalid-date\"")),
                body().replace("\"badges\":[", "\"badges\":null,\"unused\":["),
                body().replace("\"total\":1", "\"total\":1,\"total\":1"))) {
                shouldThrow<IOException> { GamiRecordClient("http://localhost", transport(invalid)).getEarnedBadges(mbox) }
                    .message shouldBe "Invalid GamiRecord badges response"
            }
        }
        scenario("Timeout and network errors remain failures rather than empty lists") {
            for (error in listOf(HttpTimeoutException("timeout"), IOException("offline"))) {
                val transport = mockk<HttpClient>()
                every { transport.send(any(), any<HttpResponse.BodyHandler<String>>()) } throws error
                shouldThrow<IOException> { GamiRecordClient("http://localhost", transport).getEarnedBadges(mbox) } shouldBe error
            }
        }
    }
})
