package org.gamekins.gamirecord

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.sun.net.httpserver.HttpServer
import hudson.model.Job
import hudson.util.AtomicFileWriter
import hudson.util.StreamTaskListener
import io.kotest.core.spec.style.FeatureSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.net.http.HttpClient
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

class GamiRecordEventPublisherTest : FeatureSpec({
    val testRoot = File("target/gamirecord-publisher-tests").canonicalFile.toPath()
    Files.createDirectories(testRoot)
    val roots = mutableListOf<File>()
    val servers = mutableListOf<HttpServer>()

    data class Fixture(
        val job: Job<*, *>, val root: File, val store: XApiPendingEventStore,
        val server: HttpServer, val status: AtomicInteger, val retryAfter: AtomicReference<String?>,
        val requests: CopyOnWriteArrayList<String>, val now: AtomicLong,
        val output: ByteArrayOutputStream, val listener: StreamTaskListener
    )

    fun fixture(status: Int = 204, enabled: Boolean = true): Fixture {
        val root = Files.createTempDirectory(testRoot, "job-").toFile().also { roots.add(it) }
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).also { servers.add(it) }
        val code = AtomicInteger(status)
        val retryAfter = AtomicReference<String?>(null)
        val requests = CopyOnWriteArrayList<String>()
        server.createContext("/api/statements") { exchange ->
            requests.add(exchange.requestBody.readBytes().toString(StandardCharsets.UTF_8))
            retryAfter.get()?.let { exchange.responseHeaders.add("Retry-After", it) }
            val response = "sensitive-response participant@example.org".toByteArray(StandardCharsets.UTF_8)
            val currentStatus = code.get()
            if (currentStatus == 204) exchange.sendResponseHeaders(currentStatus, -1)
            else {
                exchange.sendResponseHeaders(currentStatus, response.size.toLong())
                exchange.responseBody.write(response)
            }
            exchange.close()
        }
        server.start()
        val configuration = GamiRecordJobProperty(enabled, "http://127.0.0.1:${server.address.port}/api",
            "urn:app:gamekins", "urn:project:demo", "urn:challenge:method")
        val job = mockk<Job<*, *>>()
        every { job.rootDir } returns root
        every { job.getProperty(GamiRecordJobProperty::class.java) } returns configuration
        val output = ByteArrayOutputStream()
        return Fixture(job, root, XApiPendingEventStore(job), server, code, retryAfter, requests,
            AtomicLong(1700000000000L), output, StreamTaskListener(output, StandardCharsets.UTF_8))
    }

    fun register(f: Fixture): PendingXApiEvent {
        val completionId = UUID.randomUUID()
        val statementId = UUID.randomUUID()
        val json = """{"id":"$statementId", "actor":{"objectType":"Agent","name":"Participant","mbox":"mailto:participant@example.org"},"verb":{"id":"http://adlnet.gov/expapi/verbs/completed"},"object":{"id":"urn:challenge:method","definition":{"type":"https://github.com/RafaelaTieri/GamiRecord/xapi/activity-types/challenge"}},"result":{"completion":true},"context":{"contextActivities":{"grouping":[{"id":"urn:app:gamekins"},{"id":"urn:project:demo"}]}}}"""
        return f.store.register(completionId, json)
    }

    fun publisher(f: Fixture): GamiRecordEventPublisher = GamiRecordEventPublisher(clock = { f.now.get() })

    afterSpec {
        servers.forEach { it.stop(0) }
        roots.forEach {
            require(it.canonicalFile.toPath().startsWith(testRoot) && it.canonicalFile.toPath() != testRoot)
            it.deleteRecursively()
        }
    }

    feature("Background publication of immutable pending statements") {
        scenario("HTTP 2xx persists SENT and sends the exact original JSON") {
            for (status in listOf(200, 201, 204)) {
                val f = fixture(status)
                val event = register(f)
                publisher(f).publish(f.job, f.listener)
                f.requests.toList() shouldBe listOf(event.statementJson)
                val restored = XApiPendingEventStore(f.job).find(event.completionId)!!
                restored.status shouldBe PendingXApiEvent.Status.SENT
                restored.statementId shouldBe event.statementId
                restored.statementJson shouldBe event.statementJson
                publisher(f).publish(f.job, f.listener)
                f.requests.size shouldBe 1
            }
        }

        scenario("Client errors remain pending with a durable hourly retry and safe diagnostics") {
            val observations = mutableListOf<Map<String, Any>>()
            for (status in listOf(400, 401, 403, 409, 422)) {
                val f = fixture(status)
                val event = register(f)
                publisher(f).publish(f.job, f.listener)
                val restored = XApiPendingEventStore(f.job).find(event.completionId)!!
                restored.status shouldBe PendingXApiEvent.Status.PENDING
                restored.nextAttemptAt shouldBe f.now.get() + GamiRecordEventPublisher.CLIENT_ERROR_DELAY
                f.store.register(event.completionId, event.statementJson) shouldBe restored
                val logAfterFirstFailure = f.output.toString("UTF-8")
                repeat(100) { publisher(f).publish(f.job, f.listener) }
                f.requests.size shouldBe 1
                f.output.toString("UTF-8") shouldBe logAfterFirstFailure
                f.output.toString("UTF-8").contains("HTTP $status") shouldBe true
                f.output.toString("UTF-8").contains("participant@example.org") shouldBe false
                f.output.toString("UTF-8").contains("sensitive-response") shouldBe false
                observations.add(mapOf("httpStatus" to status, "cyclesBeforeDeadline" to 101,
                    "attemptsBeforeDeadline" to f.requests.size, "additionalLogsBeforeDeadline" to 0,
                    "retryDelayMillis" to restored.nextAttemptAt - f.now.get()))
            }
            File("target/gamirecord-resilience").mkdirs()
            File("target/gamirecord-resilience/permanent-errors.json").writeText(jacksonObjectMapper().writeValueAsString(observations))
        }

        scenario("HTTP 500 retries after five minutes using the same UUID and JSON") {
            val f = fixture(500)
            val event = register(f)
            publisher(f).publish(f.job, f.listener)
            val restored = XApiPendingEventStore(f.job).find(event.completionId)!!
            restored.status shouldBe PendingXApiEvent.Status.PENDING
            restored.nextAttemptAt shouldBe f.now.get() + GamiRecordEventPublisher.TRANSIENT_DELAY
            publisher(f).publish(f.job, f.listener)
            f.requests.size shouldBe 1
            f.now.set(restored.nextAttemptAt)
            f.status.set(204)
            publisher(f).publish(f.job, f.listener)
            f.requests.toList() shouldBe listOf(event.statementJson, event.statementJson)
            f.store.find(event.completionId)!!.status shouldBe PendingXApiEvent.Status.SENT
        }

        scenario("Transport timeout preserves the pending event without waiting for a real timeout") {
            val f = fixture()
            val event = register(f)
            val transport = mockk<HttpClient>()
            every { transport.send(any(), any<HttpResponse.BodyHandler<String>>()) } throws HttpTimeoutException("private details")
            val publisher = GamiRecordEventPublisher(
                clientFactory = { GamiRecordClient(it, transport) }, clock = { f.now.get() }
            )
            publisher.publish(f.job, f.listener)
            f.store.find(event.completionId)!!.status shouldBe PendingXApiEvent.Status.PENDING
            f.store.find(event.completionId)!!.nextAttemptAt shouldBe f.now.get() + GamiRecordEventPublisher.TRANSIENT_DELAY
            f.output.toString("UTF-8").contains("private details") shouldBe false
        }

        scenario("A real local HTTP connection lost after recording a request is retried only after its deadline") {
            val f = fixture()
            val event = register(f)
            val processedIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
            f.server.removeContext("/api/statements")
            f.server.createContext("/api/statements") { exchange ->
                val body = exchange.requestBody.readBytes().toString(StandardCharsets.UTF_8)
                f.requests.add(body)
                processedIds.add(jacksonObjectMapper().readTree(body).get("id").asText())
                if (f.requests.size > 1) exchange.sendResponseHeaders(204, -1)
                exchange.close() // First request is recorded, but no HTTP response is sent.
            }
            publisher(f).publish(f.job, f.listener)
            val pending = XApiPendingEventStore(f.job).find(event.completionId)!!
            pending.status shouldBe PendingXApiEvent.Status.PENDING
            pending.nextAttemptAt shouldBe f.now.get() + GamiRecordEventPublisher.TRANSIENT_DELAY
            f.requests.size shouldBe 1
            publisher(f).publish(f.job, f.listener)
            f.requests.size shouldBe 1
            f.now.set(pending.nextAttemptAt)
            publisher(f).publish(f.job, f.listener)
            f.requests.toList() shouldBe listOf(event.statementJson, event.statementJson)
            processedIds.size shouldBe 1
            XApiPendingEventStore(f.job).find(event.completionId)!!.status shouldBe PendingXApiEvent.Status.SENT
            File("target/gamirecord-resilience").mkdirs()
            File("target/gamirecord-resilience/lost-http-response.json").writeText(jacksonObjectMapper().writeValueAsString(
                mapOf("category" to "real loopback HTTP; server records IDs, not a real GamiRecord reward engine",
                    "attempts" to f.requests.size, "uniqueProcessedIds" to processedIds.size,
                    "payloadUnchanged" to true, "sentEvents" to 1, "logicalRetryDelayMillis" to GamiRecordEventPublisher.TRANSIENT_DELAY)))
        }

        scenario("Connection failure preserves pending status") {
            val f = fixture()
            val event = register(f)
            f.server.stop(0)
            publisher(f).publish(f.job, f.listener)
            f.store.find(event.completionId)!!.status shouldBe PendingXApiEvent.Status.PENDING
            f.store.find(event.completionId)!!.nextAttemptAt shouldBe f.now.get() + GamiRecordEventPublisher.TRANSIENT_DELAY
        }

        scenario("Lost response after acceptance retries the original statement unchanged") {
            val f = fixture()
            val event = register(f)
            val received = mutableListOf<String>()
            val client = mockk<GamiRecordClient>()
            every { client.sendStatement(any()) } answers {
                received.add(firstArg())
                if (received.size == 1) throw IOException("Response lost after acceptance")
                "{}"
            }
            val publisher = GamiRecordEventPublisher(clientFactory = { client }, clock = { f.now.get() })
            publisher.publish(f.job, f.listener)
            f.store.find(event.completionId)!!.status shouldBe PendingXApiEvent.Status.PENDING
            f.now.addAndGet(GamiRecordEventPublisher.TRANSIENT_DELAY)
            publisher.publish(f.job, f.listener)
            received shouldBe listOf(event.statementJson, event.statementJson)
            f.store.find(event.completionId)!!.status shouldBe PendingXApiEvent.Status.SENT
        }

        scenario("Failure persisting SENT after 2xx is recoverable by a repeated identical send") {
            val f = fixture()
            val event = register(f)
            val failingStore = XApiPendingEventStore(f.root) { path ->
                object : AtomicFileWriter(path, StandardCharsets.UTF_8) {
                    override fun commit() { throw IOException("injected status commit failure") }
                }
            }
            GamiRecordEventPublisher(storeFactory = { failingStore }, clock = { f.now.get() }).publish(f.job, f.listener)
            f.store.find(event.completionId)!!.status shouldBe PendingXApiEvent.Status.PENDING
            publisher(f).publish(f.job, f.listener)
            f.requests.toList() shouldBe listOf(event.statementJson, event.statementJson)
            XApiPendingEventStore(f.job).find(event.completionId)!!.status shouldBe PendingXApiEvent.Status.SENT
            File("target/gamirecord-resilience").mkdirs()
            File("target/gamirecord-resilience/failed-sent-commit.json").writeText(jacksonObjectMapper().writeValueAsString(
                mapOf("category" to "real loopback HTTP 204; injected AtomicFileWriter commit failure",
                    "acceptedRequests" to f.requests.size, "pendingAfterFailedCommit" to true,
                    "sentAfterRecovery" to true, "payloadUnchanged" to true,
                    "statementId" to event.statementId.toString(), "completionId" to event.completionId.toString())))
        }

        scenario("Disabled integration preserves pending data without even creating a client") {
            val f = fixture(enabled = false)
            val event = register(f)
            GamiRecordEventPublisher(clientFactory = { error("Must not construct a client") }).publish(f.job, f.listener)
            f.store.find(event.completionId) shouldBe event
            f.requests.size shouldBe 0
        }

        scenario("Empty queues do not construct a client or send requests") {
            val f = fixture()
            GamiRecordEventPublisher(clientFactory = { error("Must not construct a client") }).publish(f.job, f.listener)
            f.requests.size shouldBe 0
            f.store.pending() shouldBe emptyList()
        }

        scenario("Concurrent cycles do not resend in flight or hold disk locks while waiting for HTTP") {
            val f = fixture()
            val first = register(f)
            val entered = CountDownLatch(1)
            val release = CountDownLatch(1)
            val client = mockk<GamiRecordClient>()
            every { client.sendStatement(any()) } answers {
                entered.countDown()
                release.await(10, TimeUnit.SECONDS) shouldBe true
                "{}"
            }
            val executor = Executors.newFixedThreadPool(2)
            try {
                val active = executor.submit { GamiRecordEventPublisher(clientFactory = { client }).publish(f.job, f.listener) }
                entered.await(5, TimeUnit.SECONDS) shouldBe true
                GamiRecordEventPublisher(clientFactory = { client }).publish(f.job, f.listener)
                verify(exactly = 1) { client.sendStatement(first.statementJson) }
                // Builds can still append to the queue while the publisher waits for the network.
                val appended = executor.submit(Callable { register(f) }).get(2, TimeUnit.SECONDS)
                release.countDown()
                active.get(10, TimeUnit.SECONDS)
                f.store.find(first.completionId)!!.status shouldBe PendingXApiEvent.Status.SENT
                f.store.find(appended.completionId)!!.status shouldBe PendingXApiEvent.Status.PENDING
            } finally {
                release.countDown()
                executor.shutdownNow()
            }
        }

        scenario("HTTP 429 pauses the job persistently, including events added later") {
            val f = fixture(429)
            f.retryAfter.set("3600")
            val first = register(f)
            register(f)
            publisher(f).publish(f.job, f.listener)
            f.requests.size shouldBe 1
            val deadline = f.now.get() + 3_600_000L
            XApiPendingEventStore(f.job).nextPublishAt() shouldBe deadline
            register(f)
            publisher(f).publish(f.job, f.listener)
            f.requests.size shouldBe 1
            f.now.set(deadline)
            f.status.set(204)
            publisher(f).publish(f.job, f.listener)
            f.store.pending() shouldBe emptyList()
            f.requests.count { it == first.statementJson } shouldBe 2
        }

        scenario("Retry-After HTTP dates are respected on HTTP 503") {
            val f = fixture(503)
            val deadline = f.now.get() + 7_200_000L
            f.retryAfter.set(DateTimeFormatter.RFC_1123_DATE_TIME.format(
                ZonedDateTime.ofInstant(Instant.ofEpochMilli(deadline), ZoneOffset.UTC)))
            val event = register(f)
            publisher(f).publish(f.job, f.listener)
            XApiPendingEventStore(f.job).nextPublishAt() shouldBe deadline
            f.store.find(event.completionId)!!.nextAttemptAt shouldBe deadline
        }

        scenario("Retry-After edge cases retain minimum delays and durable event and job deadlines") {
            data class Case(val status: Int, val header: String?, val delay: Long, val paused: Boolean)
            val observations = mutableListOf<Map<String, Any?>>()
            for (case in listOf(
                Case(429, null, 300_000L, true), Case(429, "60", 300_000L, true),
                Case(503, "-1", 300_000L, true), Case(503, "invalid", 300_000L, true),
                Case(503, "9223372036854775807", 300_000L, true),
                Case(503, "900", 900_000L, true), Case(503, null, 300_000L, false))) {
                val f = fixture(case.status)
                f.retryAfter.set(case.header)
                val event = register(f)
                publisher(f).publish(f.job, f.listener)
                val restored = XApiPendingEventStore(f.job)
                restored.find(event.completionId)!!.nextAttemptAt shouldBe f.now.get() + case.delay
                restored.nextPublishAt() shouldBe if (case.paused) f.now.get() + case.delay else 0L
                publisher(f).publish(f.job, f.listener)
                f.requests.size shouldBe 1
                observations.add(mapOf("httpStatus" to case.status, "retryAfter" to case.header,
                    "persistedEventDelayMillis" to case.delay, "jobPaused" to case.paused, "attemptsBeforeDeadline" to 1))
            }
            File("target/gamirecord-resilience").mkdirs()
            File("target/gamirecord-resilience/retry-after.json").writeText(jacksonObjectMapper().writeValueAsString(observations))
        }

        scenario("An invalid publisher URL loaded outside the form retains the queue without constructing HTTP") {
            val f = fixture()
            val event = register(f)
            val configuration = f.job.getProperty(GamiRecordJobProperty::class.java)!!
            GamiRecordJobProperty::class.java.getDeclaredField("baseUrl").also {
                it.isAccessible = true
                it.set(configuration, "ftp://invalid.example")
            }
            GamiRecordEventPublisher(clientFactory = { error("Invalid configuration must not construct HTTP") })
                .publish(f.job, f.listener)
            XApiPendingEventStore(f.job).find(event.completionId) shouldBe event
            f.requests.size shouldBe 0
            f.output.toString("UTF-8").contains("Invalid publisher URL") shouldBe true
        }

        scenario("A permanent failure does not prevent processing a healthy following event") {
            val f = fixture()
            val first = register(f)
            val second = register(f)
            val client = mockk<GamiRecordClient>()
            every { client.sendStatement(first.statementJson) } throws GamiRecordHttpException(422)
            every { client.sendStatement(second.statementJson) } returns "{}"
            GamiRecordEventPublisher(clientFactory = { client }, clock = { f.now.get() }).publish(f.job, f.listener)
            f.store.find(first.completionId)!!.status shouldBe PendingXApiEvent.Status.PENDING
            f.store.find(second.completionId)!!.status shouldBe PendingXApiEvent.Status.SENT
        }

        scenario("Batch size bounds requests and later cycles process the remaining events") {
            val f = fixture()
            repeat(GamiRecordEventPublisher.MAX_EVENTS_PER_JOB + 2) { register(f) }
            publisher(f).publish(f.job, f.listener)
            f.requests.size shouldBe GamiRecordEventPublisher.MAX_EVENTS_PER_JOB
            f.store.pending().size shouldBe 2
            publisher(f).publish(f.job, f.listener)
            f.store.pending() shouldBe emptyList()
            f.requests.size shouldBe GamiRecordEventPublisher.MAX_EVENTS_PER_JOB + 2
        }

        scenario("Interruption preserves the interrupt flag, leaves the event pending and releases the guard") {
            val f = fixture()
            val event = register(f)
            val client = mockk<GamiRecordClient>()
            every { client.sendStatement(any()) } throws InterruptedException("cancelled")
            try {
                GamiRecordEventPublisher(clientFactory = { client }).publish(f.job, f.listener)
                Thread.currentThread().isInterrupted shouldBe true
            } finally {
                Thread.interrupted()
            }
            f.store.find(event.completionId)!!.status shouldBe PendingXApiEvent.Status.PENDING
            publisher(f).publish(f.job, f.listener)
            f.store.find(event.completionId)!!.status shouldBe PendingXApiEvent.Status.SENT
        }

        scenario("Existing version-one files without retry metadata are recovered and published") {
            val f = fixture()
            val event = register(f)
            File(f.root, "gamirecord/pending-events.json").writeText(jacksonObjectMapper().writeValueAsString(mapOf(
                "version" to 1, "events" to listOf(mapOf(
                    "completionId" to event.completionId, "statementId" to event.statementId,
                    "statementJson" to event.statementJson, "status" to "PENDING"
                ))
            )))
            XApiPendingEventStore(f.job).find(event.completionId)!!.nextAttemptAt shouldBe 0L
            publisher(f).publish(f.job, f.listener)
            f.requests.toList() shouldBe listOf(event.statementJson)
            f.store.find(event.completionId)!!.status shouldBe PendingXApiEvent.Status.SENT
        }
    }
})
