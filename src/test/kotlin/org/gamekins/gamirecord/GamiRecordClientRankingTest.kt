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

class GamiRecordClientRankingTest : FeatureSpec({
    val id = "12345678-1234-4234-8234-123456789abc"
    val row = """{"position":1,"name":"Participant","mbox":"mailto:private@example.org","points":2}"""
    fun body(rows: String = row, projectId: String = id) =
        """{"projectId":"$projectId","projectName":"Demo","leaderboard":[$rows]}"""
    fun transport(body: String, status: Int = 200): HttpClient = mockk<HttpClient>().also { client ->
        val response = mockk<HttpResponse<String>>()
        every { response.statusCode() } returns status
        every { response.body() } returns body
        every { client.send(any(), any<HttpResponse.BodyHandler<String>>()) } returns response
    }

    feature("Project ranking HTTP contract") {
        scenario("Read uses configured API prefix, project ID, top ten and a bounded GET") {
            val request = slot<HttpRequest>()
            val transport = transport(body())
            val response = mockk<HttpResponse<String>>()
            every { response.statusCode() } returns 200
            every { response.body() } returns body()
            every { transport.send(capture(request), any<HttpResponse.BodyHandler<String>>()) } returns response
            val ranking = GamiRecordClient("http://localhost:3000/api/", transport).getProjectRanking(id)
            ranking.projectId shouldBe id
            ranking.entries shouldBe listOf(GamiRecordClient.RankingEntry(1, "Participant", 2.0))
            ranking.toString().contains("private@example.org") shouldBe false
            request.captured.uri().path shouldBe "/api/projects/$id/leaderboard"
            request.captured.uri().query shouldBe "limit=10"
            request.captured.method() shouldBe "GET"
            request.captured.bodyPublisher().isPresent shouldBe false
            request.captured.timeout().get() shouldBe Duration.ofSeconds(2)
        }
        scenario("A valid empty project differs from a participant with zero points") {
            GamiRecordClient("http://localhost", transport(body(""))).getProjectRanking(id).entries shouldBe emptyList()
            GamiRecordClient("http://localhost", transport(body(row.replace("\"points\":2", "\"points\":0"))))
                .getProjectRanking(id).entries.first().points shouldBe 0.0
        }
        scenario("Mailbox fallback names are redacted") {
            for (name in listOf("mailto:private@example.org", "private@example.org", "")) {
                GamiRecordClient("http://localhost", transport(body(row.replace("\"Participant\"", "\"$name\""))))
                    .getProjectRanking(id).entries.first().name shouldBe "Participant"
            }
        }
        scenario("Missing or invalid project identifiers never become URL paths") {
            for (invalid in listOf("", "urn:project:demo", "../other", "1-1-1-1-1")) {
                shouldThrow<IllegalArgumentException> {
                    GamiRecordClient("http://localhost", mockk()).getProjectRanking(invalid)
                }
            }
        }
        scenario("Nonexistent projects and HTTP 4xx or 5xx remain errors without response details") {
            for (status in listOf(400, 403, 404, 500, 503)) {
                val error = shouldThrow<GamiRecordHttpException> {
                    GamiRecordClient("http://localhost", transport("private@example.org", status)).getProjectRanking(id)
                }
                error.statusCode shouldBe status
                error.message!!.contains("private@example.org") shouldBe false
            }
        }
        scenario("Invalid JSON, wrong projects and incompatible ranking rows are rejected") {
            val invalidBodies = listOf("", "null", "[]", "{}", "<html>error</html>",
                body(projectId = "87654321-1234-4234-8234-123456789abc"),
                body().replace("\"leaderboard\":[", "\"leaderboard\":null,\"unused\":["),
                body() + " {}", body().replace("\"projectName\":\"Demo\"", "\"projectName\":null"),
                body().replace("\"projectId\":", "\"projectId\":\"$id\",\"projectId\":"),
                body("null"), body(row.replace("\"position\":1", "\"position\":1.5")),
                body(row.replace("\"position\":1", "\"position\":2")),
                body(row.replace("\"name\":\"Participant\"", "\"name\":null")),
                body(row.replace("\"points\":2", "\"points\":\"2\"")),
                body(row.replace("\"points\":2", "\"points\":-1")),
                body(row.replace("\"points\":2", "\"points\":1e400")),
                body(row.replace("mailto:private@example.org", "")),
                body(row + "," + row.replace("\"position\":1", "\"position\":2")))
            for (invalid in invalidBodies) {
                shouldThrow<IOException> { GamiRecordClient("http://localhost", transport(invalid)).getProjectRanking(id) }
                    .message shouldBe "Invalid GamiRecord ranking response"
            }
        }
        scenario("Timeouts and connection failures propagate without becoming empty rankings") {
            for (failure in listOf(HttpTimeoutException("timeout"), IOException("offline"))) {
                val transport = mockk<HttpClient>()
                every { transport.send(any(), any<HttpResponse.BodyHandler<String>>()) } throws failure
                shouldThrow<IOException> { GamiRecordClient("http://localhost", transport).getProjectRanking(id) } shouldBe failure
            }
        }
    }
})
