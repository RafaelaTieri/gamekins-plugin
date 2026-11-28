package org.gamekins.gamapi

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import hudson.model.TaskListener
import hudson.model.User
import hudson.security.HudsonPrivateSecurityRealm
import hudson.tasks.Mailer
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FeatureSpec
import io.kotest.matchers.shouldBe
import org.gamekins.GameUserProperty
import org.gamekins.challenge.MethodCoverageChallenge
import org.junit.runner.Description
import org.jvnet.hudson.test.JenkinsRule
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

class GamApiSourceCompatibilityTest : FeatureSpec({
    val rule = object : JenkinsRule() {
        init { testDescription = Description.createTestDescription(GamApiSourceCompatibilityTest::class.java, "sourceCompatibility") }
    }
    beforeSpec { rule.before() }
    afterSpec { rule.after() }
    val json = jacksonObjectMapper()
    val completionId = UUID.fromString("b97f563d-0786-490e-a489-5318e76cf60f")
    val expected = javaClass.getResource("/gamapi/method-coverage-v1.json")!!.readText().trimEnd()
    val mapper = XApiStatementMapper("https://example.org/applications/gamekins", "https://example.org/projects/demo",
        "https://example.org/challenges/method-coverage")

    feature("Legacy XML and versioned identities") {
        scenario("An old typed challenge field without a class attribute still materializes the exact v1 JSON") {
            val xml = javaClass.getResource("/gamapi/completion-source-method-v1.xml")!!.readText()
            xml.contains("<challenge>") shouldBe true
            val source = User.XSTREAM.fromXML(xml) as GamApiCompletionSource
            (source.challenge is MethodCoverageChallenge) shouldBe true
            source.snapshot shouldBe null
            source.completedChallenge shouldBe null
            val job = rule.createFreeStyleProject("legacy-source")
            job.addProperty(GamApiJobProperty(true, "http://127.0.0.1:1", source.applicationIri, source.projectIri,
                source.methodCoverageChallengeIri))
            val user = HudsonPrivateSecurityRealm(false).createAccount("legacy-source-user", "fixture-password")
            user.fullName = "Migration participant"
            user.addProperty(Mailer.UserProperty("participant@example.org"))
            val property = user.getProperty(GameUserProperty::class.java)
            property.setParticipating(job.fullName, "Fixture team")
            val attached = source.copy(userId = user.id, jobFullName = job.fullName, projectName = job.fullName)
            GameUserProperty::class.java.getDeclaredField("gamApiCompletionSources").also { it.isAccessible = true }
                .set(property, CopyOnWriteArrayList(listOf(attached)))
            property.completeChallenge(job.fullName, requireNotNull(source.challenge)) // Historical fixture only.
            user.save()
            GamApiCompletionRecorder().reconcile(property, job, TaskListener.NULL)
            val event = XApiPendingEventStore(job).pending().single()
            event.completionId shouldBe completionId
            event.statementJson shouldBe expected
            property.getGamApiCompletionSources().single().snapshot shouldBe null
            XApiPendingEventStore(job).markSent(completionId)
            User.reload()
            val restored = User.getById(user.id, false)!!.getProperty(GameUserProperty::class.java)
            (restored.getCompletedChallenges(job.fullName).single() === restored.getGamApiCompletionSources().single().challenge) shouldBe true
            repeat(2) { GamApiCompletionRecorder().reconcile(restored, job, TaskListener.NULL) }
            XApiPendingEventStore(job).find(completionId)!!.statementJson shouldBe expected
            XApiPendingEventStore(job).find(completionId)!!.status shouldBe PendingXApiEvent.Status.SENT
        }
        scenario("A Method snapshot and a legacy event share the unchanged literal v1 contract") {
            val snapshot = GamApiCompletionSnapshot(GamApiChallengeType.METHOD_COVERAGE, 1700000000000L,
                1699999999000L, "Migration participant", "participant@example.org", "main", "Fixture", "Fixture")
            mapper.map(snapshot, completionId, "https://example.org/challenges/method-coverage") shouldBe expected
        }
        scenario("New types use a fixed v2 identity without local metrics or invented full coverage") {
            for (type in GamApiChallengeType.values().filter { it != GamApiChallengeType.METHOD_COVERAGE }) {
                val snapshot = GamApiCompletionSnapshot(type, 1700000000000L, 1699999999000L,
                    "Migration participant", "participant@example.org", "main", "Improvement", "Opaque evidence")
                val statement = json.readTree(mapper.map(snapshot, completionId, "urn:challenge:${type.name}"))
                statement["id"].asText() shouldBe "df2abff3-41b7-3e91-9a85-eac81822468f"
                statement["result"].size() shouldBe 2
                statement.has("extensions") shouldBe false
                statement.toString().contains("Opaque evidence") shouldBe false
                shouldThrow<IllegalArgumentException> {
                    mapper.map(snapshot, completionId, "https://example.org/challenges/method-coverage")
                }
            }
        }
    }
})
