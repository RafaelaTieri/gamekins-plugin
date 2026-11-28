package org.gamekins.gamapi

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import hudson.model.User
import hudson.tasks.Mailer
import io.kotest.core.spec.style.FeatureSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.gamekins.challenge.MethodCoverageChallenge
import org.gamekins.event.user.ChallengeSolvedEvent
import java.nio.file.Files
import java.util.UUID

/** Synthetic fixture: never imported from, or sent to, a real Jenkins/GamAPI/LRS. */
class XApiMigrationContractTest : FeatureSpec({
    val completionId = UUID.fromString("b97f563d-0786-490e-a489-5318e76cf60f")
    val expected = javaClass.getResource("/gamapi/method-coverage-v1.json")!!.readText().trimEnd()
    val jsonMapper = jacksonObjectMapper()

    feature("Existing v1 wire identity and immutable outbox contract") {
        scenario("A fixed completion keeps its literal UUID and complete original JSON") {
            val user = mockk<User>()
            val mail = mockk<Mailer.UserProperty>()
            val challenge = mockk<MethodCoverageChallenge>()
            every { user.fullName } returns "Migration participant"
            every { user.getProperty(Mailer.UserProperty::class.java) } returns mail
            every { mail.address } returns "participant@example.org"
            every { challenge.getSolved() } returns 1700000000000L
            val mapper = XApiStatementMapper("https://example.org/applications/gamekins",
                "https://example.org/projects/demo", "https://example.org/challenges/method-coverage")
            val actual = mapper.map(ChallengeSolvedEvent("fixture", "main", user, challenge), completionId)!!
            // Literal oracle: do not recompute the namespace/UUID in the expectation.
            jsonMapper.readTree(actual)["id"].asText() shouldBe "e105f2e0-d798-3748-ba08-6f3b57a13233"
            actual shouldBe expected
            jsonMapper.readTree(actual).has("score") shouldBe false
            jsonMapper.readTree(actual)["result"].has("extensions") shouldBe false
        }

        scenario("A version-one pending record is loaded and re-registered without rewriting its snapshot") {
            val root = Files.createTempDirectory("gamapi-migration-contract-").toFile()
            try {
                val file = root.resolve("gamapi/pending-events.json")
                file.parentFile.mkdirs()
                file.writeText(jsonMapper.writeValueAsString(mapOf("version" to 1, "events" to listOf(mapOf(
                    "completionId" to completionId.toString(),
                    "statementId" to "e105f2e0-d798-3748-ba08-6f3b57a13233",
                    "statementJson" to expected, "status" to "PENDING"
                )))))
                val originalBytes = file.readBytes().toList()
                val restored = XApiPendingEventStore(root).find(completionId)!!
                restored.nextAttemptAt shouldBe 0L
                restored.statementJson shouldBe expected
                XApiPendingEventStore(root).register(completionId, expected) shouldBe restored
                file.readBytes().toList() shouldBe originalBytes
                XApiPendingEventStore(root).markSent(completionId)
                XApiPendingEventStore(root).register(completionId, expected).status shouldBe PendingXApiEvent.Status.SENT
                XApiPendingEventStore(root).pending() shouldBe emptyList()
            } finally { root.deleteRecursively() }
        }
    }
})
