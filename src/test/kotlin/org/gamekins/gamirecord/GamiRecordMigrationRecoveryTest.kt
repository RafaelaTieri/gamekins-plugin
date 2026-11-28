package org.gamekins.gamirecord

import hudson.FilePath
import hudson.model.FreeStyleProject
import hudson.model.Run
import hudson.model.TaskListener
import hudson.model.User
import hudson.security.HudsonPrivateSecurityRealm
import hudson.tasks.Mailer
import io.kotest.core.spec.style.FeatureSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import org.gamekins.migration.seedHistoricalLocalScore
import org.gamekins.migration.historicalLocalScore
import org.gamekins.GameUserProperty
import org.gamekins.challenge.Challenge
import org.gamekins.challenge.MethodCoverageChallenge
import org.gamekins.event.EventHandler
import org.gamekins.file.SourceFileDetails
import org.gamekins.util.Constants.Parameters
import org.gamekins.util.JacocoUtil
import org.gamekins.util.PublisherUtil
import org.gamekins.util.PropertyUtil
import org.jsoup.Jsoup
import org.junit.runner.Description
import org.jvnet.hudson.test.JenkinsRule
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong

/** Uses temporary JenkinsRule homes, mocked transport and reports; never schedules a build. */
class GamiRecordMigrationRecoveryTest : FeatureSpec({
    val rule = object : JenkinsRule() {
        init { testDescription = Description.createTestDescription(GamiRecordMigrationRecoveryTest::class.java, "migration") }
    }
    var number = 0
    data class Fixture(val job: FreeStyleProject, val user: User, val property: GameUserProperty,
                       val run: Run<*, *>, val parameters: Parameters, val challenge: MethodCoverageChallenge)
    beforeSpec {
        rule.before()
        mockkStatic(JacocoUtil::class)
        mockkStatic(EventHandler::class)
        every { EventHandler.addEvent(any()) } returns Unit
    }
    afterSpec { unmockkAll(); rule.after() }

    fun fixture(enabled: Boolean = true, email: String = "participant@example.org"): Fixture {
        val job = rule.createFreeStyleProject("migration-${++number}")
        // No URL of any real service, even if an automatic worker happens to enumerate this job.
        job.addProperty(GamiRecordJobProperty(enabled, "http://127.0.0.1:1", "urn:fixture:app",
            "urn:fixture:project", "urn:fixture:method"))
        // A real Gamekins participant needs account Details, even with SecurityRealm.None.
        // Only this temporary Jenkins receives the synthetic account; no global realm is changed.
        val user = HudsonPrivateSecurityRealm(false).createAccount("migration-user-$number", "fixture-only-password")
        PropertyUtil.realUser(user) shouldBe true
        user.addProperty(Mailer.UserProperty(email))
        val property = GameUserProperty()
        user.addProperty(property)
        property.setParticipating(job.fullName, "team")
        val workspace = File(job.rootDir, "fixture").also { it.mkdirs() }
        val report = FilePath(File(workspace, "report.html").also { it.writeText("<html></html>") })
        val parameters = Parameters(projectName = job.fullName, branch = "main", workspace = FilePath(workspace),
            jacocoResultsPath = "**/target/site/jacoco/", jacocoCSVPath = "**/target/site/jacoco/jacoco.csv")
        every { JacocoUtil.calculateCurrentFilePath(any(), any(), any()) } returns report
        every { JacocoUtil.generateDocument(any()) } returns Jsoup.parse("<html></html>")
        every { JacocoUtil.calculateCoveredLines(any(), any()) } returns 0
        every { JacocoUtil.getCoverageInPercentageFromJacoco(any(), any()) } returns 0.1
        every { JacocoUtil.getJacocoFileInMultiBranchProject(any(), any(), any(), any()) } returns report
        // Only an improvement: nine lines remain uncovered. No claim of full method coverage.
        every { JacocoUtil.getMethodEntries(any()) } returns arrayListOf(JacocoUtil.CoverageMethod("example()", 10, 9, "L1"))
        val details = SourceFileDetails(parameters, "src/main/java/fixture/Example.java")
        val challenge = MethodCoverageChallenge(Challenge.ChallengeGenerationData(parameters, user, details,
            TaskListener.NULL, method = JacocoUtil.CoverageMethod("example()", 10, 10, "L1")))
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
        val loaded = User.getById(f.user.id, false)!!
        PropertyUtil.realUser(loaded) shouldBe true
        return loaded.getProperty(GameUserProperty::class.java)
    }

    feature("Operational completion and recovery must survive the reward migration") {
        scenario("Coverage improvement persists completion and one source; unchanged coverage stays active") {
            val f = fixture()
            f.property.seedHistoricalLocalScore(f.job.fullName, 73) // Pre-cutover XML snapshot.
            every { JacocoUtil.getMethodEntries(any()) } returns arrayListOf(JacocoUtil.CoverageMethod("example()", 10, 10, "L1"))
            complete(f) shouldBe 0
            f.property.getCurrentChallenges(f.job.fullName).size shouldBe 1
            f.property.getGamiRecordCompletionSources().size shouldBe 0
            every { JacocoUtil.getMethodEntries(any()) } returns arrayListOf(JacocoUtil.CoverageMethod("example()", 10, 9, "L1"))
            complete(f) shouldBe 1
            complete(f) shouldBe 0
            val source = f.property.getGamiRecordCompletionSources().single()
            val restored = reload(f)
            restored.getCurrentChallenges(f.job.fullName).size shouldBe 0
            restored.getCompletedChallenges(f.job.fullName).size shouldBe 1
            restored.getGamiRecordCompletionSources().single().completionId shouldBe source.completionId
            restored.getGamiRecordCompletionSources().single().statementJson shouldBe source.statementJson
            XApiPendingEventStore(f.job).pending().single().statementJson shouldBe source.statementJson
            restored.historicalLocalScore(f.job.fullName) shouldBe 73 // Preserve the frozen snapshot, not a derived reward.
            f.job.builds.size shouldBe 0
        }

        scenario("Queue failure after the user save recovers the same JSON then retries it unchanged") {
            val f = fixture()
            val blocker = File(f.job.rootDir, "gamirecord").also { it.writeText("blocked") }
            complete(f) shouldBe 1
            val source = f.property.getGamiRecordCompletionSources().single()
            val restored = reload(f)
            blocker.delete() shouldBe true
            val recorder = GamiRecordCompletionRecorder()
            repeat(2) { recorder.reconcile(restored, f.job, TaskListener.NULL) }
            val event = XApiPendingEventStore(f.job).pending().single()
            event.completionId shouldBe source.completionId
            event.statementJson shouldBe source.statementJson
            val client = mockk<GamiRecordClient>()
            val now = AtomicLong(1700000000000L)
            every { client.sendStatement(event.statementJson) } throws IOException("injected")
            val publisher = GamiRecordEventPublisher(clientFactory = { client }, clock = { now.get() })
            publisher.publish(f.job, TaskListener.NULL)
            val deferred = XApiPendingEventStore(f.job).find(source.completionId)!!
            deferred.status shouldBe PendingXApiEvent.Status.PENDING
            deferred.nextAttemptAt shouldBe now.get() + 300000L
            publisher.publish(f.job, TaskListener.NULL)
            verify(exactly = 1) { client.sendStatement(event.statementJson) }
            now.set(deferred.nextAttemptAt)
            every { client.sendStatement(event.statementJson) } returns "{}"
            publisher.publish(f.job, TaskListener.NULL)
            repeat(2) { recorder.reconcile(restored, f.job, TaskListener.NULL) }
            publisher.publish(f.job, TaskListener.NULL)
            verify(exactly = 2) { client.sendStatement(event.statementJson) }
            val sent = XApiPendingEventStore(f.job).find(source.completionId)!!
            sent.status shouldBe PendingXApiEvent.Status.SENT
            sent.statementId shouldBe event.statementId
            sent.statementJson shouldBe event.statementJson
            restored.getGamiRecordCompletionSources().size shouldBe 1
            f.job.builds.size shouldBe 0
        }

        scenario("A failed user save cannot enqueue a completion not confirmed on disk") {
            val f = fixture()
            GamiRecordCompletionRecorder(persistUser = { throw IOException("injected") })
                .checkAndComplete(f.run, f.property, f.parameters, f.challenge, TaskListener.NULL) shouldBe true
            XApiPendingEventStore(f.job).pending() shouldBe emptyList()
            val restored = reload(f)
            restored.getCurrentChallenges(f.job.fullName).size shouldBe 1
            restored.getCompletedChallenges(f.job.fullName).size shouldBe 0
            restored.getGamiRecordCompletionSources() shouldBe emptyList()
        }

        scenario("Missing email preserves an identity through reload and freezes the first valid payload") {
            val f = fixture(email = "")
            complete(f) shouldBe 1
            val source = f.property.getGamiRecordCompletionSources().single()
            source.statementJson shouldBe null
            XApiPendingEventStore(f.job).pending() shouldBe emptyList()
            val restored = reload(f)
            (restored.getUser().getProperty(GameUserProperty::class.java) === restored) shouldBe true
            restored.getUser().addProperty(Mailer.UserProperty("corrected@example.org"))
            val recorder = GamiRecordCompletionRecorder()
            recorder.reconcile(restored, f.job, TaskListener.NULL)
            val mapped = restored.getGamiRecordCompletionSources().single()
            mapped.completionId shouldBe source.completionId
            (mapped.statementJson != null) shouldBe true
            File(restored.getUser().userFolder, "config.xml").readText().contains(source.completionId.toString()) shouldBe true
            restored.getUser().addProperty(Mailer.UserProperty("changed@example.org"))
            File(restored.getUser().userFolder, "config.xml").readText().contains(source.completionId.toString()) shouldBe true
            f.job.removeProperty(GamiRecordJobProperty::class.java)
            f.job.addProperty(GamiRecordJobProperty(true, "http://127.0.0.1:1", "urn:changed:app",
                "urn:changed:project", "urn:changed:method"))
            recorder.reconcile(restored, f.job, TaskListener.NULL)
            val secondReload = reload(f)
            secondReload.getGamiRecordCompletionSources().single().statementJson shouldBe mapped.statementJson
            XApiPendingEventStore(f.job).pending().single().statementJson shouldBe mapped.statementJson
        }

        scenario("Disabled integration keeps original completion and never imports it on re-enable") {
            val f = fixture(enabled = false)
            complete(f) shouldBe 1
            f.user.save()
            val restored = reload(f)
            restored.historicalLocalScore(f.job.fullName) shouldBe 0 // No local reward after cutover.
            f.job.removeProperty(GamiRecordJobProperty::class.java)
            f.job.addProperty(GamiRecordJobProperty(true, "http://127.0.0.1:1", "urn:fixture:app",
                "urn:fixture:project", "urn:fixture:method"))
            repeat(2) { GamiRecordCompletionRecorder().reconcile(restored, f.job, TaskListener.NULL) }
            restored.getGamiRecordCompletionSources() shouldBe emptyList()
            XApiPendingEventStore(f.job).pending() shouldBe emptyList()
            f.job.builds.size shouldBe 0
        }

        scenario("Equal method targets are distinct completions and keep their own identities after reload") {
            val f = fixture()
            val other = MethodCoverageChallenge(Challenge.ChallengeGenerationData(f.parameters, f.user,
                f.challenge.details, TaskListener.NULL, method = JacocoUtil.CoverageMethod("example()", 10, 10, "L1")))
            (other == f.challenge) shouldBe true
            f.property.newChallenge(f.job.fullName, other)
            complete(f) shouldBe 2
            val sources = reload(f).getGamiRecordCompletionSources()
            sources.map { it.completionId }.toSet().size shouldBe 2
            XApiPendingEventStore(f.job).pending().map { it.statementId }.toSet().size shouldBe 2
            sources.forEach { XApiPendingEventStore(f.job).find(it.completionId)!!.statementJson shouldBe it.statementJson }
        }
    }
})
