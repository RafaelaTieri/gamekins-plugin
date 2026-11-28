package org.gamekins.gamirecord

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import hudson.model.User
import hudson.tasks.Mailer
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FeatureSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.gamekins.challenge.Challenge
import org.gamekins.challenge.MethodCoverageChallenge
import org.gamekins.event.user.ChallengeSolvedEvent
import java.util.UUID

class XApiStatementMapperTest : FeatureSpec({
    val applicationIri = "https://example.org/applications/gamekins"
    val projectIri = "https://example.org/projects/demo"
    val challengeIri = "https://example.org/challenges/method-coverage"
    val mapper = XApiStatementMapper(applicationIri, projectIri, challengeIri)
    val jsonMapper = jacksonObjectMapper()
    val completionId = UUID.fromString("b97f563d-0786-490e-a489-5318e76cf60f")

    fun user(email: String? = "rafaela@example.org"): User {
        val user = mockk<User>()
        every { user.fullName } returns "Rafaela \"Teste\"\nIntegração"
        val property = email?.let {
            mockk<Mailer.UserProperty>().also { property -> every { property.address } returns it }
        }
        every { user.getProperty(Mailer.UserProperty::class.java) } returns property
        return user
    }

    fun challenge(): MethodCoverageChallenge = mockk<MethodCoverageChallenge>().also {
        every { it.getSolved() } returns 1700000000000L
    }

    feature("GamiRecord statement mapping") {
        scenario("Produces the configured activities, Jenkins actor and completion JSON") {
            val event = ChallengeSolvedEvent("demo", "main", user(), challenge())
            val statement = jsonMapper.readTree(mapper.map(event, completionId)!!)

            UUID.fromString(statement["id"].asText()).version() shouldBe 3
            statement["actor"]["objectType"].asText() shouldBe "Agent"
            statement["actor"]["name"].asText() shouldBe "Rafaela \"Teste\"\nIntegração"
            statement["actor"]["mbox"].asText() shouldBe "mailto:rafaela@example.org"
            statement["verb"]["id"].asText() shouldBe "http://adlnet.gov/expapi/verbs/completed"
            statement["object"]["id"].asText() shouldBe challengeIri
            statement["object"]["objectType"].asText() shouldBe "Activity"
            statement["object"]["definition"]["type"].asText() shouldBe "https://github.com/RafaelaTieri/GamiRecord/xapi/activity-types/challenge"
            statement["timestamp"].asText() shouldBe "2023-11-14T22:13:20Z"
            statement["result"]["completion"].asBoolean() shouldBe true
            statement["result"]["success"].asBoolean() shouldBe true
            val grouping = statement["context"]["contextActivities"]["grouping"]
            grouping.size() shouldBe 2
            grouping[0]["id"].asText() shouldBe applicationIri
            grouping[0]["definition"]["type"].asText() shouldBe
                    "https://github.com/RafaelaTieri/GamiRecord/xapi/activity-types/educational-application"
            grouping[1]["id"].asText() shouldBe projectIri
            grouping[1]["definition"]["type"].asText() shouldBe "https://github.com/RafaelaTieri/GamiRecord/xapi/activity-types/project"
            mapper.map(event, completionId) shouldBe mapper.map(event, completionId)
        }

        scenario("Reconstructed events and changed mutable fields retain the completion UUID") {
            val first = ChallengeSolvedEvent("demo", "main", user(), challenge())
            val secondChallenge = challenge()
            every { secondChallenge.getSolved() } returns 1700000001000L
            val second = ChallengeSolvedEvent("renamed", "other", user("changed@example.org"), secondChallenge)
            val original = jsonMapper.readTree(mapper.map(first, completionId)!!)["id"]
            val reconstructedMapper = XApiStatementMapper(applicationIri, projectIri, challengeIri)
            jsonMapper.readTree(reconstructedMapper.map(second, completionId)!!)["id"] shouldBe original
        }

        scenario("Distinct completions of the same challenge receive different UUIDs") {
            val event = ChallengeSolvedEvent("demo", "main", user(), challenge())
            val otherId = UUID.fromString("b97f563d-0786-490e-a489-5318e76cf610")
            val first = jsonMapper.readTree(mapper.map(event, completionId)!!)["id"]
            val second = jsonMapper.readTree(mapper.map(event, otherId)!!)["id"]
            (first == second) shouldBe false
        }

        scenario("Missing mail property, empty and blank email are explicitly rejected") {
            for (email in listOf(null, "", "  ")) {
                val event = ChallengeSolvedEvent("demo", "main", user(email), challenge())
                shouldThrow<IllegalArgumentException> { mapper.map(event, completionId) }
                    .message shouldBe "Jenkins user must have an email to map a completion"
            }
        }

        scenario("Trims configured Jenkins email") {
            val event = ChallengeSolvedEvent("demo", "main", user(" rafaela@example.org "), challenge())
            jsonMapper.readTree(mapper.map(event, completionId)!!)["actor"]["mbox"].asText() shouldBe
                    "mailto:rafaela@example.org"
        }

        scenario("Unsupported types return null without requiring user data") {
            val event = ChallengeSolvedEvent("demo", "main", mockk<User>(), mockk<Challenge>())
            mapper.map(event, completionId) shouldBe null
        }

        scenario("Unsolved challenges are rejected") {
            val challenge = challenge()
            every { challenge.getSolved() } returns 0L
            val event = ChallengeSolvedEvent("demo", "main", user(), challenge)
            shouldThrow<IllegalArgumentException> { mapper.map(event, completionId) }
                .message shouldBe "Challenge must have a completion time"
        }

        scenario("All configured activity identifiers must be absolute") {
            for (invalid in listOf("", "relative/path")) {
                shouldThrow<IllegalArgumentException> { XApiStatementMapper(invalid, projectIri, challengeIri) }
                shouldThrow<IllegalArgumentException> { XApiStatementMapper(applicationIri, invalid, challengeIri) }
                shouldThrow<IllegalArgumentException> { XApiStatementMapper(applicationIri, projectIri, invalid) }
            }
        }
    }
})
