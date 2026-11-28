package org.gamekins.gamirecord

import hudson.BulkChange
import hudson.FilePath
import hudson.model.FreeStyleProject
import hudson.model.Run
import hudson.model.TaskListener
import hudson.model.User
import hudson.tasks.Mailer
import hudson.util.StreamTaskListener
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.sun.net.httpserver.HttpServer
import io.kotest.core.spec.style.FeatureSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import org.gamekins.migration.seedHistoricalLocalScore
import org.gamekins.migration.historicalLocalScore
import org.gamekins.GameUserProperty
import org.gamekins.challenge.Challenge
import org.gamekins.challenge.DummyChallenge
import org.gamekins.challenge.MethodCoverageChallenge
import org.gamekins.file.SourceFileDetails
import org.gamekins.util.Constants.Parameters
import org.gamekins.util.JacocoUtil
import org.gamekins.util.PublisherUtil
import org.jsoup.Jsoup
import org.junit.runner.Description
import org.jvnet.hudson.test.JenkinsRule
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class GamiRecordCompletionRecorderTest : FeatureSpec({
    val rule = object : JenkinsRule() {
        init { testDescription = Description.createTestDescription(GamiRecordCompletionRecorderTest::class.java, "diskRecovery") }
    }
    val output = ByteArrayOutputStream()
    val listener = StreamTaskListener(output, StandardCharsets.UTF_8)
    var number = 0

    data class Fixture(
        val job: FreeStyleProject, val user: User, val property: GameUserProperty,
        val run: Run<*, *>, val parameters: Parameters, val challenge: MethodCoverageChallenge
    )

    beforeSpec {
        rule.before()
        rule.jenkins.getExtensionList(hudson.model.AsyncPeriodicWork::class.java)
            .filterIsInstance<GamiRecordSourceReconciliation>().forEach { it.cancel() }
        mockkStatic(JacocoUtil::class)
    }
    afterSpec {
        unmockkAll()
        rule.after()
    }

    fun fixture(enabled: Boolean = true, email: String? = "participant@example.org"): Fixture {
        val job = rule.createFreeStyleProject("capture-${++number}")
        job.addProperty(GamiRecordJobProperty(enabled, "http://127.0.0.1:1", "https://example.org/app",
            "https://example.org/project", "https://example.org/method"))
        val user = hudson.security.HudsonPrivateSecurityRealm(false)
            .createAccount("capture-user-$number", "fixture-password")
        user.fullName = "Participant"
        if (email != null) user.addProperty(Mailer.UserProperty(email))
        val property = GameUserProperty()
        user.addProperty(property)
        property.reset(job.fullName)
        val workspace = File(job.rootDir, "fixture").also { it.mkdirs() }
        val report = FilePath(File(workspace, "report.html").also { it.writeText("<html></html>") })
        val parameters = Parameters(projectName = job.fullName, branch = "main", workspace = FilePath(workspace),
            jacocoResultsPath = "**/target/site/jacoco/", jacocoCSVPath = "**/target/site/jacoco/jacoco.csv")
        every { JacocoUtil.calculateCurrentFilePath(any(), any(), any()) } returns report
        every { JacocoUtil.generateDocument(any()) } returns Jsoup.parse("<html></html>")
        every { JacocoUtil.calculateCoveredLines(any(), any()) } returns 0
        every { JacocoUtil.getCoverageInPercentageFromJacoco(any(), any()) } returns 0.0
        every { JacocoUtil.getJacocoFileInMultiBranchProject(any(), any(), any(), any()) } returns report
        every { JacocoUtil.getMethodEntries(any()) } returns arrayListOf(JacocoUtil.CoverageMethod("example()", 10, 0, "L1"))
        val details = SourceFileDetails(parameters, "src/main/java/demo/Example.java")
        val challenge = MethodCoverageChallenge(Challenge.ChallengeGenerationData(parameters, user, details,
            TaskListener.NULL, method = JacocoUtil.CoverageMethod("example()", 10, 10, "L1")))
        property.newChallenge(job.fullName, challenge)
        val run = mockk<Run<*, *>>()
        every { run.parent } returns job
        user.save()
        return Fixture(job, user, property, run, parameters, challenge)
    }

    fun checkSolved(fixture: Fixture): Int {
        val method = PublisherUtil::class.java.getDeclaredMethod("checkSolved", Run::class.java,
            GameUserProperty::class.java, Parameters::class.java, TaskListener::class.java)
        method.isAccessible = true
        return method.invoke(PublisherUtil, fixture.run, fixture.property, fixture.parameters, listener) as Int
    }

    fun reload(fixture: Fixture): GameUserProperty {
        User.reload()
        return User.getById(fixture.user.id, false)!!.getProperty(GameUserProperty::class.java)
    }

    fun legacyScore(property: GameUserProperty, projectName: String): Int {
        val field = GameUserProperty::class.java.getDeclaredField("score").also { it.isAccessible = true }
        return (field.get(property) as Map<*, *>)[projectName] as Int
    }

    feature("Captured completions and durable reconciliation") {
        scenario("Isolated worker recovers a durable completion after HTTP outage, reload and disable-enable") {
            // Run first: this isolated Jenkins has just this source/job when the worker enumerates it.
            val f = fixture()
            val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
            val status = AtomicInteger(503)
            val requests = CopyOnWriteArrayList<String>()
            server.createContext("/statements") { exchange ->
                requests.add(exchange.requestBody.readBytes().toString(StandardCharsets.UTF_8))
                exchange.sendResponseHeaders(status.get(), -1)
                exchange.close()
            }
            server.start()
            fun configure(enabled: Boolean) {
                f.job.removeProperty(GamiRecordJobProperty::class.java)
                f.job.addProperty(GamiRecordJobProperty(enabled, "http://127.0.0.1:${server.address.port}",
                    "https://example.org/app", "https://example.org/project", "https://example.org/method"))
            }
            val now = AtomicLong(1_700_000_000_000L)
            val worker = GamiRecordSourceReconciliation(GamiRecordEventPublisher(clock = { now.get() }))
            val execute = GamiRecordSourceReconciliation::class.java.getDeclaredMethod("execute", TaskListener::class.java)
                .also { it.isAccessible = true }
            fun cycle() { execute.invoke(worker, listener) }
            try {
                configure(true)
                checkSolved(f) shouldBe 1
                requests.size shouldBe 0 // Completion persistence does not call the API.
                val source = f.property.getGamiRecordCompletionSources().single()
                val originalJson = source.statementJson!!
                val started = now.get()
                cycle()
                val pending = XApiPendingEventStore(f.job).find(source.completionId)!!
                pending.status shouldBe PendingXApiEvent.Status.PENDING
                pending.nextAttemptAt shouldBe started + GamiRecordEventPublisher.TRANSIENT_DELAY
                requests.toList() shouldBe listOf(originalJson)
                val restored = reload(f)
                restored.historicalLocalScore(f.job.fullName) shouldBe 0 // No local reward after cutover.
                restored.getGamiRecordCompletionSources().single().completionId shouldBe source.completionId
                XApiPendingEventStore(f.job).find(source.completionId) shouldBe pending
                // A real empty Freestyle build exercises Jenkins execution while the endpoint fails.
                // The coverage calculation above is mocked; this is not a new production demo build.
                val build = f.job.scheduleBuild2(0).get(30, TimeUnit.SECONDS)
                build.result shouldBe hudson.model.Result.SUCCESS
                requests.size shouldBe 1
                configure(false)
                cycle()
                XApiPendingEventStore(f.job).find(source.completionId) shouldBe pending
                requests.size shouldBe 1
                configure(true)
                status.set(204)
                now.set(pending.nextAttemptAt - 1)
                cycle()
                requests.size shouldBe 1
                now.incrementAndGet()
                cycle()
                cycle()
                requests.toList() shouldBe listOf(originalJson, originalJson)
                val sent = XApiPendingEventStore(f.job).find(source.completionId)!!
                sent.status shouldBe PendingXApiEvent.Status.SENT
                sent.statementId shouldBe pending.statementId
                sent.statementJson shouldBe originalJson
                XApiPendingEventStore(f.job).pending().size shouldBe 0
                val finalProperty = reload(f)
                finalProperty.historicalLocalScore(f.job.fullName) shouldBe 0 // No local reward after cutover.
                finalProperty.getGamiRecordCompletionSources().size shouldBe 1
                val result = mapOf("category" to "isolated JenkinsRule + real loopback HTTP + controlled clock",
                    "attempts" to requests.size, "httpFailures" to 1, "httpSuccesses" to 1,
                    "events" to 1, "recoveredEvents" to 1, "sentEvents" to 1,
                    "sourceCount" to 1, "completionId" to source.completionId.toString(),
                    "statementId" to sent.statementId.toString(),
                    "payloadSha256" to MessageDigest.getInstance("SHA-256").digest(originalJson.toByteArray(StandardCharsets.UTF_8))
                        .joinToString("") { "%02x".format(it) },
                    "payloadUnchanged" to true, "scoreBefore" to 0,
                    "scoreAfter" to finalProperty.historicalLocalScore(f.job.fullName), "buildResult" to build.result.toString(),
                    "buildDurationMillis" to build.duration, "failureClock" to started,
                    "retryDeadline" to pending.nextAttemptAt, "recoveryClock" to now.get(),
                    "logicalDelayMillis" to now.get() - started, "realFiveMinuteWait" to false,
                    "restartMethod" to "User.reload plus fresh disk store; no controller process restart")
                File("target/gamirecord-resilience").mkdirs()
                File("target/gamirecord-resilience/outage-recovery.json").writeText(jacksonObjectMapper().writeValueAsString(result))
            } finally { server.stop(0) }
        }

        scenario("Source reconciliation during an in-flight publication cannot corrupt or revert SENT") {
            val f = fixture()
            checkSolved(f) shouldBe 1
            val source = f.property.getGamiRecordCompletionSources().single()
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
                val publishing = executor.submit {
                    GamiRecordEventPublisher(clientFactory = { client }).publish(f.job, listener)
                }
                entered.await(5, TimeUnit.SECONDS) shouldBe true
                executor.submit {
                    GamiRecordCompletionRecorder().reconcile(f.property, f.job, listener)
                }.get(2, TimeUnit.SECONDS)
                release.countDown()
                publishing.get(10, TimeUnit.SECONDS)
                GamiRecordCompletionRecorder().reconcile(f.property, f.job, listener)
                val result = XApiPendingEventStore(f.job).find(source.completionId)!!
                result.status shouldBe PendingXApiEvent.Status.SENT
                result.statementJson shouldBe source.statementJson
                f.property.getGamiRecordCompletionSources().size shouldBe 1
                f.property.historicalLocalScore(f.job.fullName) shouldBe 0 // No local reward after cutover.
                io.mockk.verify(exactly = 1) { client.sendStatement(source.statementJson!!) }
                File("target/gamirecord-resilience").mkdirs()
                File("target/gamirecord-resilience/concurrent-reconciliation.json").writeText(jacksonObjectMapper().writeValueAsString(
                    mapOf("category" to "isolated JenkinsRule; mock transport blocked by latch", "attempts" to 1,
                        "sourceCount" to 1, "sentEvents" to 1, "payloadUnchanged" to true, "scoreUnchanged" to true)))
            } finally { release.countDown(); executor.shutdownNow() }
        }

        scenario("Enabled PublisherUtil flow saves origin, completion and unchanged points in one user snapshot") {
            val f = fixture()
            checkSolved(f) shouldBe 1
            f.property.historicalLocalScore(f.job.fullName) shouldBe 0 // No local reward after cutover.
            legacyScore(f.property, f.job.fullName) shouldBe 0
            val source = f.property.getGamiRecordCompletionSources().single()
            source.userId shouldBe f.user.id
            source.jobFullName shouldBe f.job.fullName
            (source.challenge === f.challenge) shouldBe true
            val queued = XApiPendingEventStore(f.job).pending().single()
            queued.completionId shouldBe source.completionId
            queued.statementJson shouldBe source.statementJson
            val restored = reload(f)
            restored.getGamiRecordCompletionSources().single().completionId shouldBe source.completionId
            restored.getGamiRecordCompletionSources().single().statementJson shouldBe source.statementJson
            restored.getCompletedChallenges(f.job.fullName).size shouldBe 1
            restored.getCurrentChallenges(f.job.fullName).size shouldBe 0
            restored.historicalLocalScore(f.job.fullName) shouldBe 0 // No local reward after cutover.
            legacyScore(restored, f.job.fullName) shouldBe 0
        }

        scenario("Disabled integration preserves completion without local rewards, a source or queue") {
            val f = fixture(enabled = false)
            checkSolved(f) shouldBe 1
            f.property.getGamiRecordCompletionSources() shouldBe emptyList()
            f.property.historicalLocalScore(f.job.fullName) shouldBe 0 // No local reward after cutover.
            XApiPendingEventStore(f.job).pending() shouldBe emptyList()
        }

        scenario("Unsupported challenges including DummyChallenge use the original flow without capture") {
            val f = fixture()
            val recorder = GamiRecordCompletionRecorder()
            recorder.checkAndComplete(f.run, f.property, f.parameters,
                DummyChallenge(f.parameters, "nothing developed"), listener) shouldBe null
            recorder.checkAndComplete(f.run, f.property, f.parameters, mockk<Challenge>(), listener) shouldBe null
            f.property.getGamiRecordCompletionSources() shouldBe emptyList()
        }

        scenario("A failed queue write after user persistence is repaired from disk without new IDs or points") {
            val f = fixture()
            val blockedDirectory = File(f.job.rootDir, "gamirecord").also { it.writeText("blocked") }
            GamiRecordCompletionRecorder().checkAndComplete(f.run, f.property, f.parameters, f.challenge, listener) shouldBe true
            val source = f.property.getGamiRecordCompletionSources().single()
            val restored = reload(f)
            restored.getGamiRecordCompletionSources().single().statementJson shouldBe source.statementJson
            blockedDirectory.delete() shouldBe true
            GamiRecordCompletionRecorder().reconcile(restored, f.job, listener)
            GamiRecordCompletionRecorder().reconcile(restored, f.job, listener)
            val queued = XApiPendingEventStore(f.job).pending().single()
            queued.completionId shouldBe source.completionId
            queued.statementJson shouldBe source.statementJson
            restored.historicalLocalScore(f.job.fullName) shouldBe 0 // No local reward after cutover.
        }

        scenario("Background recovery finds persisted sources after user reload") {
            val f = fixture()
            val blocker = File(f.job.rootDir, "gamirecord").also { it.writeText("blocked") }
            checkSolved(f) shouldBe 1
            val source = f.property.getGamiRecordCompletionSources().single()
            reload(f)
            blocker.delete() shouldBe true
            val execute = GamiRecordSourceReconciliation::class.java.getDeclaredMethod("execute", TaskListener::class.java)
                .also { it.isAccessible = true }
            val client = mockk<GamiRecordClient>()
            every { client.sendStatement(any()) } returns "{}"
            execute.invoke(GamiRecordSourceReconciliation(GamiRecordEventPublisher(clientFactory = { client })), listener)
            XApiPendingEventStore(f.job).find(source.completionId)!!.statementJson shouldBe source.statementJson
            XApiPendingEventStore(f.job).find(source.completionId)!!.status shouldBe PendingXApiEvent.Status.SENT
        }

        scenario("Missing email reserves and persists an identity, then maps once after correction") {
            val f = fixture(email = "")
            checkSolved(f) shouldBe 1
            val source = f.property.getGamiRecordCompletionSources().single()
            source.statementJson shouldBe null
            f.property.historicalLocalScore(f.job.fullName) shouldBe 0 // No local reward after cutover.
            XApiPendingEventStore(f.job).pending() shouldBe emptyList()
            val restored = reload(f)
            val user = restored.getUser()
            user.addProperty(Mailer.UserProperty("corrected@example.org"))
            GamiRecordCompletionRecorder().reconcile(restored, f.job, listener)
            val mapped = restored.getGamiRecordCompletionSources().single()
            mapped.completionId shouldBe source.completionId
            (mapped.statementJson != null) shouldBe true
            val json = mapped.statementJson
            user.fullName = "Changed name"
            user.addProperty(Mailer.UserProperty("changed@example.org"))
            GamiRecordCompletionRecorder().reconcile(restored, f.job, listener)
            restored.getGamiRecordCompletionSources().single().statementJson shouldBe json
            XApiPendingEventStore(f.job).pending().single().statementJson shouldBe json
        }

        scenario("A failed user save cannot enqueue an unconfirmed source and does not repeat scoring") {
            val f = fixture()
            val recorder = GamiRecordCompletionRecorder(persistUser = { throw IOException("injected") })
            recorder.checkAndComplete(f.run, f.property, f.parameters, f.challenge, listener) shouldBe true
            val source = f.property.getGamiRecordCompletionSources().single()
            f.property.gamiRecordSourcesNeedSave shouldBe true
            XApiPendingEventStore(f.job).pending() shouldBe emptyList()
            recorder.checkAndComplete(f.run, f.property, f.parameters, f.challenge, listener) shouldBe false
            GamiRecordCompletionRecorder().reconcile(f.property, f.job, listener)
            f.property.gamiRecordSourcesNeedSave shouldBe false
            XApiPendingEventStore(f.job).pending().single().completionId shouldBe source.completionId
            f.property.historicalLocalScore(f.job.fullName) shouldBe 0 // No local reward after cutover.
        }

        scenario("A crash before any successful user save leaves no durable completion or queue") {
            val f = fixture()
            GamiRecordCompletionRecorder(persistUser = { throw IOException("injected") })
                .checkAndComplete(f.run, f.property, f.parameters, f.challenge, listener) shouldBe true
            val restored = reload(f)
            restored.getGamiRecordCompletionSources() shouldBe emptyList()
            restored.getCompletedChallenges(f.job.fullName).size shouldBe 0
            restored.getCurrentChallenges(f.job.fullName).size shouldBe 1
            restored.historicalLocalScore(f.job.fullName) shouldBe 0
            XApiPendingEventStore(f.job).pending() shouldBe emptyList()
        }

        scenario("An exception after a committed user save recovers the original completion identity") {
            val f = fixture()
            GamiRecordCompletionRecorder(persistUser = { it.save(); throw IOException("after commit") })
                .checkAndComplete(f.run, f.property, f.parameters, f.challenge, listener) shouldBe true
            val source = f.property.getGamiRecordCompletionSources().single()
            val restored = reload(f)
            GamiRecordCompletionRecorder().reconcile(restored, f.job, listener)
            XApiPendingEventStore(f.job).pending().single().completionId shouldBe source.completionId
            restored.historicalLocalScore(f.job.fullName) shouldBe 0 // No local reward after cutover.
        }

        scenario("BulkChange cannot masquerade as a successful durable user save") {
            val f = fixture()
            val bulk = BulkChange(f.user)
            try {
                checkSolved(f) shouldBe 1
                f.property.gamiRecordSourcesNeedSave shouldBe true
                XApiPendingEventStore(f.job).pending() shouldBe emptyList()
                bulk.commit()
            } finally {
                bulk.abort()
            }
            GamiRecordCompletionRecorder().reconcile(f.property, f.job, listener)
            XApiPendingEventStore(f.job).pending().size shouldBe 1
        }

        scenario("Repeated reconciliation keeps SENT status and does not import old completions") {
            val f = fixture()
            // An original, already-completed challenge has no source; do not infer one from history.
            f.challenge.setSolved(1700000000000L)
            f.property.completeChallenge(f.job.fullName, f.challenge)
            f.property.seedHistoricalLocalScore(f.job.fullName, f.challenge.getScore())
            f.user.save()
            GamiRecordCompletionRecorder().reconcile(f.property, f.job, listener)
            XApiPendingEventStore(f.job).pending() shouldBe emptyList()
            f.property.getGamiRecordCompletionSources() shouldBe emptyList()

            val other = fixture()
            checkSolved(other) shouldBe 1
            val id = other.property.getGamiRecordCompletionSources().single().completionId
            XApiPendingEventStore(other.job).markSent(id)
            GamiRecordCompletionRecorder().reconcile(other.property, other.job, listener)
            XApiPendingEventStore(other.job).find(id)!!.status shouldBe PendingXApiEvent.Status.SENT
            XApiPendingEventStore(other.job).pending() shouldBe emptyList()
        }

        scenario("Overlapping captures of one challenge produce one identity without local rewards") {
            val f = fixture()
            val executor = Executors.newFixedThreadPool(2)
            try {
                val calls = (1..2).map { executor.submit(Callable {
                    GamiRecordCompletionRecorder().checkAndComplete(f.run, f.property, f.parameters, f.challenge, listener)
                }) }
                calls.map { it.get(30, TimeUnit.SECONDS) }.count { it == true } shouldBe 1
                f.property.getGamiRecordCompletionSources().size shouldBe 1
                XApiPendingEventStore(f.job).pending().size shouldBe 1
                legacyScore(f.property, f.job.fullName) shouldBe 0
            } finally {
                executor.shutdownNow()
            }
        }

        scenario("Distinct instances with equal targets keep distinct IDs without local rewards") {
            val f = fixture()
            val other = MethodCoverageChallenge(Challenge.ChallengeGenerationData(f.parameters, f.user,
                f.challenge.details, TaskListener.NULL,
                method = JacocoUtil.CoverageMethod("example()", 10, 10, "L1")))
            (other == f.challenge) shouldBe true
            f.property.newChallenge(f.job.fullName, other)
            checkSolved(f) shouldBe 2
            f.property.getGamiRecordCompletionSources().map { it.completionId }.toSet().size shouldBe 2
            XApiPendingEventStore(f.job).pending().size shouldBe 2
            legacyScore(f.property, f.job.fullName) shouldBe 0
        }

        scenario("Recovery respects disabling and preserves captured IRIs after configuration changes") {
            val f = fixture()
            val blocker = File(f.job.rootDir, "gamirecord").also { it.writeText("blocked") }
            checkSolved(f) shouldBe 1
            val original = f.property.getGamiRecordCompletionSources().single()
            blocker.delete() shouldBe true
            f.job.removeProperty(GamiRecordJobProperty::class.java)
            f.job.addProperty(GamiRecordJobProperty(false))
            GamiRecordCompletionRecorder().reconcile(f.property, f.job, listener)
            XApiPendingEventStore(f.job).pending() shouldBe emptyList()
            f.job.removeProperty(GamiRecordJobProperty::class.java)
            f.job.addProperty(GamiRecordJobProperty(true, "http://127.0.0.1:1", "urn:changed:app",
                "urn:changed:project", "urn:changed:challenge"))
            GamiRecordCompletionRecorder().reconcile(f.property, f.job, listener)
            XApiPendingEventStore(f.job).pending().single().statementJson shouldBe original.statementJson
        }
    }
})
