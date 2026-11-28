package org.gamekins.gamirecord

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import hudson.model.Job
import hudson.model.User
import hudson.tasks.Mailer
import hudson.util.AtomicFileWriter
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FeatureSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.gamekins.challenge.MethodCoverageChallenge
import org.gamekins.event.user.ChallengeSolvedEvent
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class XApiPendingEventStoreTest : FeatureSpec({
    val testRoot = File("target/gamirecord-outbox-tests").canonicalFile.toPath()
    Files.createDirectories(testRoot)
    val roots = mutableListOf<File>()
    val mapper = XApiStatementMapper("https://example.org/app", "https://example.org/project",
        "https://example.org/challenge/method")
    val jsonMapper = jacksonObjectMapper()

    fun root(): File = Files.createTempDirectory(testRoot, "job-").toFile().also { roots.add(it) }
    fun dataFile(root: File): File = File(root, "gamirecord/pending-events.json")
    fun statement(completionId: UUID): String {
        val user = mockk<User>()
        val mail = mockk<Mailer.UserProperty>()
        val challenge = mockk<MethodCoverageChallenge>()
        every { user.fullName } returns "Test Participant"
        every { user.getProperty(Mailer.UserProperty::class.java) } returns mail
        every { mail.address } returns "participant@example.org"
        every { challenge.getSolved() } returns 1700000000000L
        return mapper.map(ChallengeSolvedEvent("demo", "main", user, challenge), completionId)!!
    }
    fun failCommit(root: File, afterCommit: Boolean = false): XApiPendingEventStore =
        XApiPendingEventStore(root) { path ->
            object : AtomicFileWriter(path, StandardCharsets.UTF_8) {
                override fun commit() {
                    if (afterCommit) super.commit()
                    throw IOException("Injected commit failure")
                }
            }
        }

    afterSpec {
        roots.forEach {
            require(it.canonicalFile.toPath().startsWith(testRoot) && it.canonicalFile.toPath() != testRoot)
            it.deleteRecursively()
        }
    }

    feature("Persistent per-job xAPI outbox") {
        scenario("The new outbox never reads or migrates the previous integration directory") {
            val root = root()
            // Synthetic historical directory in this temporary job, never the real Jenkins home.
            val historical = File(root, "gamapi/pending-events.json")
            historical.parentFile.mkdirs()
            historical.writeText("historical bytes that are not a current outbox")
            val original = historical.readBytes().toList()
            val id = UUID.randomUUID()
            val store = XApiPendingEventStore(root)
            store.pending() shouldBe emptyList()
            store.register(id, statement(id))
            dataFile(root).isFile shouldBe true
            historical.readBytes().toList() shouldBe original
            XApiPendingEventStore(root).find(id)!!.completionId shouldBe id
        }

        scenario("Persists a complete mapper payload and stable IDs across fresh store instances") {
            val root = root()
            val id = UUID.randomUUID()
            val json = statement(id)
            val store = XApiPendingEventStore(root)
            store.pending() shouldBe emptyList()
            val event = store.register(id, json)
            event.completionId shouldBe id
            event.statementId.toString() shouldBe jsonMapper.readTree(json)["id"].asText()
            event.statementJson shouldBe json
            event.status shouldBe PendingXApiEvent.Status.PENDING
            dataFile(root).isFile shouldBe true
            val restored = XApiPendingEventStore(root)
            restored.find(id) shouldBe event
            restored.pending() shouldBe listOf(event)
        }

        scenario("Retries return the original record without rewriting it") {
            val root = root()
            val id = UUID.randomUUID()
            val json = statement(id)
            val store = XApiPendingEventStore(root)
            val original = store.register(id, json)
            val bytes = dataFile(root).readBytes().toList()
            // A retry must not attempt a write, even if the writer would now fail.
            failCommit(root).register(id, json) shouldBe original
            XApiPendingEventStore(root).pending() shouldBe listOf(original)
            dataFile(root).readBytes().toList() shouldBe bytes
        }

        scenario("A completion cannot change payload and a statement cannot belong to two completions") {
            val root = root()
            val id = UUID.randomUUID()
            val json = statement(id)
            val store = XApiPendingEventStore(root)
            val original = store.register(id, json)
            shouldThrow<IllegalArgumentException> { store.register(id, json + " ") }
            shouldThrow<IllegalArgumentException> { store.register(id, statement(UUID.randomUUID())) }
            shouldThrow<IllegalArgumentException> { store.register(UUID.randomUUID(), json) }
            store.pending() shouldBe listOf(original)
        }

        scenario("Marking sent is persistent, idempotent and keeps the payload for deduplication") {
            val root = root()
            val id = UUID.randomUUID()
            val json = statement(id)
            val store = XApiPendingEventStore(root)
            val original = store.register(id, json)
            val sent = store.markSent(id)
            sent shouldBe original.copy(status = PendingXApiEvent.Status.SENT)
            val restored = XApiPendingEventStore(root)
            restored.pending() shouldBe emptyList()
            restored.find(id) shouldBe sent
            restored.markSent(id) shouldBe sent
            restored.register(id, json) shouldBe sent
            restored.markSent(UUID.randomUUID()) shouldBe null
        }

        scenario("Public job constructor isolates identical completion IDs between jobs") {
            val firstRoot = root()
            val secondRoot = root()
            val firstJob = mockk<Job<*, *>>()
            val secondJob = mockk<Job<*, *>>()
            every { firstJob.rootDir } returns firstRoot
            every { secondJob.rootDir } returns secondRoot
            val first = XApiPendingEventStore(firstJob)
            val second = XApiPendingEventStore(secondJob)
            val id = UUID.randomUUID()
            val json = statement(id)
            first.register(id, json)
            second.pending() shouldBe emptyList()
            second.register(id, json)
            first.markSent(id)
            second.find(id)!!.status shouldBe PendingXApiEvent.Status.PENDING
            XApiPendingEventStore(firstJob).pending() shouldBe emptyList()
        }

        scenario("Invalid JSON or invalid IDs are rejected without creating a file or exposing the payload") {
            val root = root()
            val store = XApiPendingEventStore(root)
            for (json in listOf("", "null", "[]", "{}", "{\"id\":\"secret@example.org\"}",
                "{\"id\":123}", statement(UUID.randomUUID()) + " {}")) {
                val error = shouldThrow<IllegalArgumentException> { store.register(UUID.randomUUID(), json) }
                error.message!!.contains("secret@example.org") shouldBe false
            }
            dataFile(root).exists() shouldBe false
        }

        scenario("An initial disk failure throws and can be retried with the same identity") {
            val root = root()
            val blocker = File(root, "gamirecord")
            blocker.writeText("not a directory")
            val id = UUID.randomUUID()
            val json = statement(id)
            shouldThrow<IOException> { XApiPendingEventStore(root).register(id, json) }
            blocker.delete() shouldBe true
            XApiPendingEventStore(root).pending() shouldBe emptyList()
            XApiPendingEventStore(root).register(id, json).completionId shouldBe id
        }

        scenario("Failed atomic replacement preserves the previous snapshot and removes temporary files") {
            val root = root()
            val store = XApiPendingEventStore(root)
            val firstId = UUID.randomUUID()
            val original = store.register(firstId, statement(firstId))
            val bytes = dataFile(root).readBytes().toList()
            val secondId = UUID.randomUUID()
            val secondJson = statement(secondId)
            shouldThrow<IOException> { failCommit(root).register(secondId, secondJson) }
            dataFile(root).readBytes().toList() shouldBe bytes
            File(root, "gamirecord").list()!!.toList() shouldBe listOf("pending-events.json")
            store.find(secondId) shouldBe null
            store.pending() shouldBe listOf(original)
            store.register(secondId, secondJson).completionId shouldBe secondId
            store.pending().size shouldBe 2
        }

        scenario("A failed sent-status write never reports success or changes pending status") {
            val root = root()
            val id = UUID.randomUUID()
            val json = statement(id)
            val store = XApiPendingEventStore(root)
            val original = store.register(id, json)
            shouldThrow<IOException> { failCommit(root).markSent(id) }
            XApiPendingEventStore(root).pending() shouldBe listOf(original)
            store.markSent(id)!!.status shouldBe PendingXApiEvent.Status.SENT
        }

        scenario("An exception after a committed write is recovered by retrying the same identity") {
            val root = root()
            val id = UUID.randomUUID()
            val json = statement(id)
            shouldThrow<IOException> { failCommit(root, afterCommit = true).register(id, json) }
            val restored = XApiPendingEventStore(root)
            restored.register(id, json).completionId shouldBe id
            restored.pending().size shouldBe 1
        }

        scenario("Corrupt, truncated and incompatible snapshots fail closed without overwriting evidence") {
            val root = root()
            val store = XApiPendingEventStore(root)
            val id = UUID.randomUUID()
            val original = store.register(id, statement(id))
            val file = dataFile(root)
            val valid = file.readText()
            for (invalid in listOf("", "null", "{", "{\"version\":2,\"events\":[]}",
                "{\"version\":1,\"events\":[null]}", valid.replace("PENDING", "UNKNOWN"))) {
                file.writeText(invalid)
                shouldThrow<IOException> { store.pending() }
                shouldThrow<IOException> { store.find(id) }
                shouldThrow<IOException> { store.register(id, original.statementJson) }
                shouldThrow<IOException> { store.markSent(id) }
                file.readText() shouldBe invalid
            }
            file.writeText(valid)
            XApiPendingEventStore(root).pending() shouldBe listOf(original)
        }

        scenario("Duplicate identities and mismatched statement IDs in persisted data are rejected") {
            val root = root()
            val store = XApiPendingEventStore(root)
            val id = UUID.randomUUID()
            val event = store.register(id, statement(id))
            val file = dataFile(root)
            for (events in listOf(listOf(event, event),
                listOf(event.copy(statementId = UUID.randomUUID())),
                listOf(event, event.copy(completionId = UUID.randomUUID())))) {
                file.writeText(jsonMapper.writeValueAsString(mapOf("version" to 1, "events" to events)))
                shouldThrow<IOException> { store.pending() }
            }
        }

        scenario("Orphaned temporary files do not replace the last committed snapshot") {
            val root = root()
            val store = XApiPendingEventStore(root)
            val id = UUID.randomUUID()
            val original = store.register(id, statement(id))
            File(root, "gamirecord/interrupted.tmp").writeText("unfinished write")
            XApiPendingEventStore(root).pending() shouldBe listOf(original)
        }

        scenario("Concurrent duplicate and distinct registrations across store instances lose no records") {
            val root = root()
            val ids = List(12) { UUID.randomUUID() }
            val payloads = ids.associateWith { statement(it) }
            val start = CountDownLatch(1)
            val executor = Executors.newFixedThreadPool(6)
            try {
                val tasks = (ids + ids).map { id -> executor.submit(Callable {
                    start.await(10, TimeUnit.SECONDS) shouldBe true
                    XApiPendingEventStore(root).register(id, payloads.getValue(id))
                }) }
                start.countDown()
                tasks.forEach { future ->
                    val record = future.get(30, TimeUnit.SECONDS)
                    record.statementJson shouldBe payloads.getValue(record.completionId)
                }
                val restored = XApiPendingEventStore(root).pending()
                restored.size shouldBe ids.size
                restored.map { it.completionId }.toSet() shouldBe ids.toSet()
            } finally {
                executor.shutdownNow()
            }
        }

        scenario("Concurrent re-registration and status changes cannot revert a sent record") {
            val root = root()
            val id = UUID.randomUUID()
            val json = statement(id)
            XApiPendingEventStore(root).register(id, json)
            val executor = Executors.newFixedThreadPool(4)
            try {
                val tasks = (1..16).map { index -> executor.submit(Callable {
                    val store = XApiPendingEventStore(root)
                    if (index % 2 == 0) store.markSent(id) else store.register(id, json)
                }) }
                tasks.forEach { it.get(30, TimeUnit.SECONDS) }
                XApiPendingEventStore(root).find(id)!!.status shouldBe PendingXApiEvent.Status.SENT
                XApiPendingEventStore(root).pending() shouldBe emptyList()
            } finally {
                executor.shutdownNow()
            }
        }
    }
})
