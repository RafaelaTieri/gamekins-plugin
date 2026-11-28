package org.gamekins.gamirecord

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import hudson.FilePath
import hudson.model.*
import hudson.security.HudsonPrivateSecurityRealm
import hudson.tasks.Mailer
import io.kotest.core.spec.style.FeatureSpec
import io.kotest.matchers.shouldBe
import io.mockk.*
import org.gamekins.GameUserProperty
import org.gamekins.challenge.*
import org.gamekins.event.EventHandler
import org.gamekins.file.SourceFileDetails
import org.gamekins.migration.historicalLocalScore
import org.gamekins.migration.seedHistoricalLocalScore
import org.gamekins.util.Constants.Parameters
import org.gamekins.util.JacocoUtil
import org.gamekins.util.PublisherUtil
import org.jsoup.Jsoup
import org.junit.runner.Description
import org.jvnet.hudson.test.JenkinsRule
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong

/** The first incremental type: real verification and temporary persistence, without builds. */
class GamiRecordClassCompletionTest : FeatureSpec({
    val rule = object : JenkinsRule() {
        init { testDescription = Description.createTestDescription(GamiRecordClassCompletionTest::class.java, "classCompletion") }
    }
    var number = 0
    var covered = 0
    val json = jacksonObjectMapper()
    data class Fixture(val job: FreeStyleProject, val user: User, val property: GameUserProperty,
                       val run: Run<*, *>, val parameters: Parameters, val challenge: ClassCoverageChallenge)
    beforeSpec {
        rule.before()
        mockkStatic(JacocoUtil::class)
        mockkStatic(EventHandler::class)
        every { EventHandler.addEvent(any()) } returns Unit
    }
    afterSpec { unmockkAll(); rule.after() }
    fun config(enabled: Boolean = true, iri: String? = "urn:challenge:class") =
        GamiRecordJobProperty(enabled, "http://127.0.0.1:1", "urn:app:fixture", "urn:project:fixture", "urn:challenge:method")
            .also { it.classCoverageChallengeIri = iri }
    fun fixture(enabled: Boolean = true, iri: String? = "urn:challenge:class", email: String = "participant@example.org"): Fixture {
        val job = rule.createFreeStyleProject("class-${++number}")
        job.addProperty(config(enabled, iri))
        val user = HudsonPrivateSecurityRealm(false).createAccount("class-user-$number", "fixture-password")
        user.addProperty(Mailer.UserProperty(email))
        val property = user.getProperty(GameUserProperty::class.java)
        property.setParticipating(job.fullName, "Fixture team")
        property.seedHistoricalLocalScore(job.fullName, 73)
        val workspace = File(job.rootDir, "fixture").also { it.mkdirs() }
        val report = FilePath(File(workspace, "report.html").also { it.writeText("<html></html>") })
        val parameters = Parameters(projectName = job.fullName, branch = "main", workspace = FilePath(workspace),
            jacocoResultsPath = "**/target/site/jacoco/", jacocoCSVPath = "**/target/site/jacoco/jacoco.csv")
        every { JacocoUtil.calculateCurrentFilePath(any(), any(), any()) } returns report
        every { JacocoUtil.generateDocument(any()) } returns Jsoup.parse("<html></html>")
        every { JacocoUtil.calculateCoveredLines(any(), any()) } answers { if (secondArg<String>() == "fc") covered else 0 }
        every { JacocoUtil.getCoverageInPercentageFromJacoco(any(), any()) } returns 0.1
        every { JacocoUtil.getJacocoFileInMultiBranchProject(any(), any(), any(), any()) } returns report
        covered = 0
        val details = SourceFileDetails(parameters, "src/main/java/fixture/Example.java")
        val challenge = ClassCoverageChallenge(Challenge.ChallengeGenerationData(parameters, user, details, TaskListener.NULL))
        property.newChallenge(job.fullName, challenge)
        val run = mockk<Run<*, *>>()
        every { run.parent } returns job
        user.save()
        return Fixture(job, user, property, run, parameters, challenge)
    }
    fun complete(f: Fixture): Int = PublisherUtil::class.java.getDeclaredMethod("checkSolved", Run::class.java,
        GameUserProperty::class.java, Parameters::class.java, TaskListener::class.java).also { it.isAccessible = true }
        .invoke(PublisherUtil, f.run, f.property, f.parameters, TaskListener.NULL) as Int
    fun reload(f: Fixture): GameUserProperty {
        User.reload()
        return User.getById(f.user.id, false)!!.getProperty(GameUserProperty::class.java)
    }
    feature("Class Coverage uses its real improvement condition and its own configured Challenge") {
        scenario("Only an improvement completes once, persists its source and never grants local rewards") {
            val f = fixture()
            complete(f) shouldBe 0
            covered = 1
            complete(f) shouldBe 1
            complete(f) shouldBe 0
            val source = f.property.getGamiRecordCompletionSources().single()
            source.snapshot!!.type shouldBe GamiRecordChallengeType.CLASS_COVERAGE
            source.blockedReason shouldBe null
            val statement = json.readTree(source.statementJson)
            statement["object"]["id"].asText() shouldBe "urn:challenge:class"
            statement["context"]["contextActivities"]["grouping"][1]["id"].asText() shouldBe "urn:project:fixture"
            statement["result"].has("score") shouldBe false
            statement["result"].has("extensions") shouldBe false
            val restored = reload(f)
            restored.getCompletedChallenges(f.job.fullName).size shouldBe 1
            restored.getGamiRecordCompletionSources().single().statementJson shouldBe source.statementJson
            XApiPendingEventStore(f.job).pending().single().completionId shouldBe source.completionId
            restored.historicalLocalScore(f.job.fullName) shouldBe 73
            restored.getCompletedAchievements(f.job.fullName).size shouldBe 0
            f.job.builds.size shouldBe 0
        }
        scenario("Missing IRI survives reload and materializes with the original frozen occurrence after configuration") {
            val f = fixture(iri = null)
            covered = 1
            complete(f) shouldBe 1
            val source = f.property.getGamiRecordCompletionSources().single()
            source.blockedReason shouldBe "MISSING_CHALLENGE_IRI"
            source.statementJson shouldBe null
            XApiPendingEventStore(f.job).pending().size shouldBe 0
            val restored = reload(f)
            val loadedSource = restored.getGamiRecordCompletionSources().single()
            (loadedSource.completedChallenge as ClassCoverageChallenge).setSolved(source.snapshot!!.completedAt + 999999)
            restored.getUser().fullName = "Changed after completion"
            f.job.removeProperty(GamiRecordJobProperty::class.java)
            f.job.addProperty(config())
            repeat(2) { GamiRecordCompletionRecorder().reconcile(restored, f.job, TaskListener.NULL) }
            val event = XApiPendingEventStore(f.job).pending().single()
            event.completionId shouldBe source.completionId
            val statement = json.readTree(event.statementJson)
            statement["timestamp"].asText() shouldBe java.time.Instant.ofEpochMilli(source.snapshot!!.completedAt).toString()
            statement["actor"]["name"].asText() shouldBe source.snapshot!!.actorName
            XApiPendingEventStore(f.job).markSent(source.completionId)
            GamiRecordCompletionRecorder().reconcile(restored, f.job, TaskListener.NULL)
            XApiPendingEventStore(f.job).find(source.completionId)!!.status shouldBe PendingXApiEvent.Status.SENT
        }
        scenario("Queue failure is repaired after reload and network retries preserve byte-identical JSON") {
            val f = fixture()
            val blocker = File(f.job.rootDir, "gamirecord").also { it.writeText("injected queue failure") }
            covered = 1
            complete(f) shouldBe 1
            val source = f.property.getGamiRecordCompletionSources().single()
            val restored = reload(f)
            blocker.delete() shouldBe true
            repeat(2) { GamiRecordCompletionRecorder().reconcile(restored, f.job, TaskListener.NULL) }
            val client = mockk<GamiRecordClient>()
            val clock = AtomicLong(1700000000000L)
            every { client.sendStatement(source.statementJson!!) } throws IOException("injected")
            val publisher = GamiRecordEventPublisher(clientFactory = { client }, clock = { clock.get() })
            publisher.publish(f.job, TaskListener.NULL)
            val deferred = XApiPendingEventStore(f.job).find(source.completionId)!!
            deferred.status shouldBe PendingXApiEvent.Status.PENDING
            clock.set(deferred.nextAttemptAt)
            every { client.sendStatement(source.statementJson!!) } returns "{}"
            publisher.publish(f.job, TaskListener.NULL)
            publisher.publish(f.job, TaskListener.NULL)
            verify(exactly = 2) { client.sendStatement(source.statementJson!!) }
            XApiPendingEventStore(f.job).find(source.completionId)!!.statementJson shouldBe source.statementJson
        }
        scenario("A failed user snapshot cannot enqueue the unsaved completion") {
            val f = fixture()
            covered = 1
            GamiRecordCompletionRecorder(persistUser = { throw IOException("injected") })
                .checkAndComplete(f.run, f.property, f.parameters, f.challenge, TaskListener.NULL) shouldBe true
            XApiPendingEventStore(f.job).pending().size shouldBe 0
            val restored = reload(f)
            restored.getCurrentChallenges(f.job.fullName).size shouldBe 1
            restored.getGamiRecordCompletionSources().size shouldBe 0
            restored.historicalLocalScore(f.job.fullName) shouldBe 73
        }
        scenario("Missing email reserves the occurrence and recovers without replacing its identity") {
            val f = fixture(email = "")
            covered = 1
            complete(f) shouldBe 1
            val source = f.property.getGamiRecordCompletionSources().single()
            source.statementJson shouldBe null
            val restored = reload(f)
            restored.getUser().addProperty(Mailer.UserProperty("fixed@example.org"))
            GamiRecordCompletionRecorder().reconcile(restored, f.job, TaskListener.NULL)
            XApiPendingEventStore(f.job).pending().single().completionId shouldBe source.completionId
        }
        scenario("A missing mapping cannot silently reassign the captured Application or Project") {
            val f = fixture(iri = null)
            covered = 1
            complete(f) shouldBe 1
            val original = f.property.getGamiRecordCompletionSources().single()
            val p = reload(f)
            f.job.removeProperty(GamiRecordJobProperty::class.java)
            f.job.addProperty(GamiRecordJobProperty(true, "http://127.0.0.1:1", "urn:other:app",
                "urn:other:project", "urn:challenge:method").also { it.classCoverageChallengeIri = "urn:challenge:class" })
            GamiRecordCompletionRecorder().reconcile(p, f.job, TaskListener.NULL)
            p.getGamiRecordCompletionSources().single().blockedReason shouldBe "CONFIGURATION_SCOPE_CHANGED"
            XApiPendingEventStore(f.job).pending().size shouldBe 0
            f.job.removeProperty(GamiRecordJobProperty::class.java)
            f.job.addProperty(config())
            GamiRecordCompletionRecorder().reconcile(p, f.job, TaskListener.NULL)
            XApiPendingEventStore(f.job).pending().single().completionId shouldBe original.completionId
        }
        scenario("Invalid identifiers bypassing setters stay blocked and recover after a valid configuration") {
            for (invalid in listOf("relative/path", "urn:challenge:method")) {
                val f = fixture(iri = null)
                // Synthetic equivalent of malformed persisted XML; never edit a real config file.
                GamiRecordJobProperty::class.java.getDeclaredField("classCoverageChallengeIri")
                    .also { it.isAccessible = true }.set(f.job.getProperty(GamiRecordJobProperty::class.java), invalid)
                covered = 1
                complete(f) shouldBe 1
                val original = f.property.getGamiRecordCompletionSources().single()
                original.blockedReason shouldBe "INVALID_CHALLENGE_IRI"
                original.statementJson shouldBe null
                val p = reload(f)
                f.job.removeProperty(GamiRecordJobProperty::class.java)
                f.job.addProperty(config())
                GamiRecordCompletionRecorder().reconcile(p, f.job, TaskListener.NULL)
                XApiPendingEventStore(f.job).pending().single().completionId shouldBe original.completionId
            }
        }
        scenario("Different participants and projects keep distinct bindings and isolated outboxes") {
            val first = fixture(email = "first@example.org")
            val secondUser = HudsonPrivateSecurityRealm(false).createAccount("same-job-second-$number", "fixture-password")
            secondUser.addProperty(Mailer.UserProperty("second@example.org"))
            val secondProperty = secondUser.getProperty(GameUserProperty::class.java)
            secondProperty.setParticipating(first.job.fullName, "Fixture team")
            val secondChallenge = ClassCoverageChallenge(Challenge.ChallengeGenerationData(first.parameters,
                secondUser, first.challenge.details, TaskListener.NULL))
            secondProperty.newChallenge(first.job.fullName, secondChallenge)
            val second = Fixture(first.job, secondUser, secondProperty, first.run, first.parameters, secondChallenge)
            covered = 1
            complete(first) shouldBe 1
            complete(second) shouldBe 1
            val a = first.property.getGamiRecordCompletionSources().single()
            val b = second.property.getGamiRecordCompletionSources().single()
            (a.userId == b.userId) shouldBe false
            (a.completionId == b.completionId) shouldBe false
            json.readTree(a.statementJson)["actor"]["mbox"].asText() shouldBe "mailto:first@example.org"
            json.readTree(b.statementJson)["actor"]["mbox"].asText() shouldBe "mailto:second@example.org"
            XApiPendingEventStore(first.job).pending().size shouldBe 2
            val other = fixture(email = "other@example.org")
            other.job.removeProperty(GamiRecordJobProperty::class.java)
            other.job.addProperty(GamiRecordJobProperty(true, "http://127.0.0.1:1", "urn:app:fixture",
                "urn:project:other", "urn:challenge:method").also { it.classCoverageChallengeIri = "urn:challenge:class" })
            covered = 1
            complete(other) shouldBe 1
            val c = other.property.getGamiRecordCompletionSources().single()
            c.projectIri shouldBe "urn:project:other"
            GamiRecordCompletionRecorder().reconcile(first.property, other.job, TaskListener.NULL)
            XApiPendingEventStore(other.job).pending().size shouldBe 1
            XApiPendingEventStore(first.job).pending().size shouldBe 2
        }
        scenario("Dummy placeholders and successful runs without an active BuildChallenge have no origin") {
            val f = fixture()
            f.property.getCurrentChallenges(f.job.fullName).clear()
            f.property.newChallenge(f.job.fullName, DummyChallenge(f.parameters, "fixture"))
            complete(f) shouldBe 0
            f.property.getGamiRecordCompletionSources().size shouldBe 0
            every { f.run.result } returns Result.SUCCESS
            GamiRecordCompletionRecorder().checkAndComplete(f.run, f.property, f.parameters,
                BuildChallenge(f.parameters), TaskListener.NULL) shouldBe false
            f.property.getGamiRecordCompletionSources().size shouldBe 0
        }
        scenario("Overlapping verifications of the same active instance reserve only one completion") {
            val f = fixture()
            covered = 1
            val executor = java.util.concurrent.Executors.newFixedThreadPool(2)
            try {
                val calls = (1..2).map { executor.submit(java.util.concurrent.Callable {
                    GamiRecordCompletionRecorder().checkAndComplete(f.run, f.property, f.parameters,
                        f.challenge, TaskListener.NULL)
                }) }
                calls.map { it.get(30, java.util.concurrent.TimeUnit.SECONDS) }.count { it == true } shouldBe 1
                f.property.getGamiRecordCompletionSources().size shouldBe 1
                XApiPendingEventStore(f.job).pending().size shouldBe 1
                f.property.historicalLocalScore(f.job.fullName) shouldBe 73
            } finally { executor.shutdownNow() }
        }
        scenario("Enabling the new type never imports completed history without an origin") {
            val f = fixture(enabled = false)
            covered = 1
            complete(f) shouldBe 1
            f.user.save()
            val p = reload(f)
            f.job.removeProperty(GamiRecordJobProperty::class.java)
            f.job.addProperty(config())
            repeat(2) { GamiRecordCompletionRecorder().reconcile(p, f.job, TaskListener.NULL) }
            p.getCompletedChallenges(f.job.fullName).size shouldBe 1
            p.getGamiRecordCompletionSources().size shouldBe 0
            XApiPendingEventStore(f.job).pending().size shouldBe 0
        }
    }
})
