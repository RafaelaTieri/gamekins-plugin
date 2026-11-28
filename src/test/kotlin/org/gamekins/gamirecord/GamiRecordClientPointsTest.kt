package org.gamekins.gamirecord

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FeatureSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import java.io.IOException
import java.net.URLDecoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException
import java.nio.charset.StandardCharsets
import java.time.Duration

class GamiRecordClientPointsTest : FeatureSpec({
    fun transport(body: String, status: Int = 200): HttpClient {
        val client = mockk<HttpClient>()
        val response = mockk<HttpResponse<String>>()
        every { response.statusCode() } returns status
        every { response.body() } returns body
        every { client.send(any(), any<HttpResponse.BodyHandler<String>>()) } returns response
        return client
    }

    feature("Read-only accumulated points contract") {
        scenario("GET encodes the full actor mbox and preserves an API path prefix") {
            val client = transport("{\"points\":4}")
            val request = slot<HttpRequest>()
            val response = mockk<HttpResponse<String>>()
            every { response.statusCode() } returns 200
            every { response.body() } returns "{\"points\":4}"
            every { client.send(capture(request), any<HttpResponse.BodyHandler<String>>()) } returns response
            val mbox = "mailto:participant+tag@example.org"
            GamiRecordClient("http://localhost:3000/api/", client).getAccumulatedPoints(mbox) shouldBe 4.0
            request.captured.method() shouldBe "GET"
            request.captured.uri().path shouldBe "/api/statements/points/accumulated"
            URLDecoder.decode(request.captured.uri().rawQuery.substringAfter("mbox="), StandardCharsets.UTF_8) shouldBe mbox
            request.captured.timeout().get() shouldBe Duration.ofSeconds(2)
            request.captured.bodyPublisher().isPresent shouldBe false
        }

        scenario("Finite JSON numbers include legitimate zero and fractional totals") {
            for (value in listOf(0.0, 4.0, 2.5, -1.5)) {
                GamiRecordClient("http://localhost:3000", transport("{\"points\":$value}"))
                    .getAccumulatedPoints("mailto:test@example.org") shouldBe value
            }
        }

        scenario("Unexpected responses cannot become a zero score") {
            for (body in listOf("", "null", "[]", "{}", "<html>unavailable</html>",
                "{\"points\":null}", "{\"points\":\"4\"}", "{\"points\":true}",
                "{\"points\":NaN}", "{\"points\":1e400}", "{\"points\":4} {}",
                "{\"points\":1,\"points\":2}")) {
                shouldThrow<IOException> {
                    GamiRecordClient("http://localhost:3000", transport(body)).getAccumulatedPoints("mailto:test@example.org")
                }.message shouldBe "Invalid GamiRecord points response"
            }
        }

        scenario("HTTP errors expose a status but not the response body") {
            for (status in listOf(400, 401, 500, 503)) {
                val error = shouldThrow<GamiRecordHttpException> {
                    GamiRecordClient("http://localhost:3000", transport("private participant@example.org", status))
                        .getAccumulatedPoints("mailto:test@example.org")
                }
                error.statusCode shouldBe status
                error.message!!.contains("participant@example.org") shouldBe false
            }
        }

        scenario("Timeouts and network failures propagate for the UI service to classify") {
            for (error in listOf(HttpTimeoutException("timeout"), IOException("connection failed"))) {
                val client = mockk<HttpClient>()
                every { client.send(any(), any<HttpResponse.BodyHandler<String>>()) } throws error
                shouldThrow<IOException> {
                    GamiRecordClient("http://localhost:3000", client).getAccumulatedPoints("mailto:test@example.org")
                } shouldBe error
            }
        }
    }
})
