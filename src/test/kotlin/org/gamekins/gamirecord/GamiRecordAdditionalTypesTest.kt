package org.gamekins.gamirecord

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.github.javaparser.ast.CompilationUnit
import com.github.javaparser.printer.lexicalpreservation.LexicalPreservingPrinter
import hudson.FilePath
import hudson.model.*
import hudson.security.HudsonPrivateSecurityRealm
import hudson.tasks.Mailer
import io.kotest.core.spec.style.FeatureSpec
import io.kotest.matchers.shouldBe
import io.mockk.*
import net.sf.json.JSONObject
import org.gamekins.gumTree.JavaParser
import org.gamekins.GameUserProperty
import org.gamekins.challenge.*
import org.gamekins.challenge.quest.Quest
import org.gamekins.challenge.quest.QuestStep
import org.gamekins.event.EventHandler
import org.gamekins.file.FileDetails
import org.gamekins.file.SourceFileDetails
import org.gamekins.file.TestFileDetails
import org.gamekins.migration.historicalLocalScore
import org.gamekins.migration.seedHistoricalLocalScore
import org.gamekins.util.*
import org.gamekins.util.Constants.Parameters
import org.jsoup.Jsoup
import org.junit.runner.Description
import org.jvnet.hudson.test.JenkinsRule
import org.sonarsource.sonarlint.core.analysis.api.*
import org.sonarsource.sonarlint.core.client.api.common.analysis.Issue
import org.sonarsource.sonarlint.core.commons.*
import java.io.File
import java.io.IOException
import java.util.Optional
import java.util.concurrent.atomic.AtomicLong

/** Real serializable Issue implementation: no MockK proxy is saved in the user's XML. */
class CompletionFixtureIssue(private val file: FileDetails) : Issue {
    override fun getSeverity() = IssueSeverity.MINOR
    override fun getType() = RuleType.CODE_SMELL
    override fun getRuleKey() = "java:fixture-rule"
    override fun getMessage() = "Synthetic issue"
    override fun getInputFile(): ClientInputFile = file
    override fun getTextRange(): TextRange? = null
    override fun flows(): List<Flow> = emptyList()
    override fun quickFixes(): List<QuickFix> = emptyList()
    override fun getRuleDescriptionContextKey(): Optional<String> = Optional.empty()
    override fun getVulnerabilityProbability(): Optional<VulnerabilityProbability> = Optional.empty()
}

/** Each supported increment exercises the original verifier against simulated tool observations. */
class GamiRecordAdditionalTypesTest : FeatureSpec({
    val rule = object : JenkinsRule() {
        init { testDescription = Description.createTestDescription(GamiRecordAdditionalTypesTest::class.java, "additionalTypes") }
    }
    val json = jacksonObjectMapper()
    val descriptor = GamiRecordJobPropertyDescriptor()
    var number = 0
    var conditionMet = false
    var observedTests = 10
    beforeSpec {
        rule.before()
        rule.jenkins.getExtensionList(AsyncPeriodicWork::class.java)
            .filterIsInstance<GamiRecordSourceReconciliation>().forEach { it.cancel() }
        mockkStatic(JacocoUtil::class)
        mockkStatic(EventHandler::class)
        mockkStatic(JavaParser::class)
        mockkStatic(LexicalPreservingPrinter::class)
        mockkStatic(org.gamekins.gumTree.GumTree::class)
        mockkStatic(JUnitUtil::class)
        mockkStatic(GitUtil::class)
        mockkStatic(MutationUtil::class)
        every { EventHandler.addEvent(any()) } returns Unit
        every { JavaParser.parse(any(), any(), any()) } returns mockk<CompilationUnit>()
        every { LexicalPreservingPrinter.setup(any()) } returns null
        every { LexicalPreservingPrinter.print(any()) } returns "package fixture; class Example {}"
        every { org.gamekins.gumTree.GumTree.findMapping(any(), any(), any(), any(), any()) } returns 0
        every { JUnitUtil.getTestCount(any(), any()) } answers { observedTests }
        every { GitUtil.getLastChangedTestsOfUser(any(), any(), any(), any(), any()) } answers {
            if (conditionMet) listOf(mockk<TestFileDetails>()) else emptyList()
        }
        every { MutationUtil.executePIT(any(), any(), any()) } returns true
    }
    afterSpec { unmockkAll(); rule.after() }
    fun field(type: GamiRecordChallengeType): String = type.name.lowercase().split('_')
        .mapIndexed { index, word -> if (index == 0) word else word.replaceFirstChar { it.uppercase() } }
        .joinToString("") + "ChallengeIri"
    fun configured(type: GamiRecordChallengeType, projectIri: String, iri: String? = "urn:challenge:${type.name.lowercase()}",
                   enabled: Boolean = true): GamiRecordJobProperty = descriptor.newInstance(null, JSONObject.fromObject(mapOf(
        "enabled" to enabled, "baseUrl" to "http://127.0.0.1:1", "applicationIri" to "urn:app:fixture",
        "projectIri" to projectIri, "methodCoverageChallengeIri" to "urn:challenge:method",
        field(type) to iri.orEmpty())))
    data class Fixture(val type: GamiRecordChallengeType, val job: FreeStyleProject, val user: User,
        val property: GameUserProperty, val run: Run<*, *>, val parameters: Parameters,
        val details: SourceFileDetails, val challenge: Challenge)
    fun mutation(killed: Boolean) = MutationUtil.MutationData(killed,
        if (killed) MutationUtil.MutationStatus.KILLED else MutationUtil.MutationStatus.SURVIVED,
        1, "Example.java", "fixture.Example", "example", "()V", 1, MutationUtil.Mutator.MATH,
        if (killed) "fixture.ExampleTest.example" else "", "Synthetic mutant", "class Example {}")
    fun challenge(type: GamiRecordChallengeType, parameters: Parameters, user: User, details: SourceFileDetails): Challenge {
        val baselineClass = if (type.name == "BRANCH_COVERAGE") "pc bpc" else "nc"
        val data = Challenge.ChallengeGenerationData(parameters, user, details, TaskListener.NULL,
            line = Jsoup.parse("<span id='L1' class='$baselineClass' title='2 of 4 branches missed.'>if (true) work();</span>")
                .selectFirst("span"), testCount = 10, headCommitHash = "fixture-commit")
        // String cases allow each production type to be enabled and verified in its own increment.
        return when (type.name) {
            "LINE_COVERAGE" -> LineCoverageChallenge(data)
            "BRANCH_COVERAGE" -> BranchCoverageChallenge(data)
            "TEST" -> TestChallenge(data)
            "BUILD" -> BuildChallenge(parameters)
            "MUTATION" -> MutationChallenge(details, mutation(false))
            else -> error("Type covered by the separate Method/Class suites")
        }
    }
    fun fixture(type: GamiRecordChallengeType, iri: String? = "urn:challenge:${type.name.lowercase()}",
                email: String = "participant@example.org", enabled: Boolean = true): Fixture {
        conditionMet = false
        observedTests = 10
        every { org.gamekins.gumTree.GumTree.findMapping(any(), any(), any(), any(), any()) } returns
            if (type == GamiRecordChallengeType.BRANCH_COVERAGE) 1 else 0
        val job = rule.createFreeStyleProject("additional-${++number}")
        job.addProperty(configured(type, "urn:project:${job.name}", iri, enabled))
        val user = HudsonPrivateSecurityRealm(false).createAccount("additional-user-$number", "fixture-password")
        user.addProperty(Mailer.UserProperty(email))
        val property = user.getProperty(GameUserProperty::class.java)
        property.setParticipating(job.fullName, "Fixture team")
        property.seedHistoricalLocalScore(job.fullName, 73)
        val workspace = File(job.rootDir, "fixture").also { it.mkdirs() }
        val report = FilePath(File(workspace, "report.html").also { it.writeText("<html></html>") })
        val parameters = Parameters(projectName = job.fullName, branch = "main", workspace = FilePath(workspace),
            jacocoResultsPath = "**/target/site/jacoco/", jacocoCSVPath = "**/target/site/jacoco/jacoco.csv")
        every { JacocoUtil.calculateCurrentFilePath(any(), any(), any()) } returns report
        every { JacocoUtil.generateDocument(any()) } answers {
            val cls = if (conditionMet || type.name == "BRANCH_COVERAGE") "pc bpc" else "nc bnc"
            val missed = if (conditionMet) 1 else 2
            Jsoup.parse("<span id='L1' class='$cls' title='$missed of 4 branches missed.'>if (true) work();</span>")
        }
        every { JacocoUtil.calculateCoveredLines(any(), any()) } returns 0
        every { JacocoUtil.getCoverageInPercentageFromJacoco(any(), any()) } returns 0.1
        every { JacocoUtil.getJacocoFileInMultiBranchProject(any(), any(), any(), any()) } returns report
        every { JacocoUtil.getLinesInRange(any(), any(), any()) } returns org.gamekins.util.Pair("", "")
        val details = SourceFileDetails(parameters, "src/main/java/fixture/Example.java")
        for (file in listOf(details.file, details.jacocoCSVFile, details.jacocoMethodFile, details.jacocoSourceFile)) {
            file.parentFile.mkdirs()
            file.writeText("fixture")
        }
        val challenge = challenge(type, parameters, user, details)
        property.newChallenge(job.fullName, challenge)
        every { MutationUtil.getMutant(any(), any()) } answers { mutation(conditionMet) }
        val run = mockk<Run<*, *>>()
        every { run.parent } returns job
        every { run.result } answers { if (conditionMet) Result.SUCCESS else Result.FAILURE }
        user.save()
        return Fixture(type, job, user, property, run, parameters, details, challenge)
    }
    fun sameCreatedAt(challenge: Challenge) {
        var owner: Class<*>? = challenge.javaClass
        while (owner != null) {
            val current = owner
            val field = runCatching { current.getDeclaredField("created") }.getOrNull()
            if (field != null) {
                field.isAccessible = true
                field.setLong(challenge, 1699999999000L)
                return
            }
            owner = current.superclass
        }
        error("Expected the existing model creation field")
    }
    fun improve() { conditionMet = true; observedTests = 11 }
    fun check(name: String, f: Fixture, property: GameUserProperty = f.property): Any? = PublisherUtil::class.java
        .getDeclaredMethod(name, Run::class.java, GameUserProperty::class.java, Parameters::class.java, TaskListener::class.java)
        .also { it.isAccessible = true }.invoke(PublisherUtil, f.run, property, f.parameters, TaskListener.NULL)
    fun reload(f: Fixture): GameUserProperty {
        User.reload()
        return User.getById(f.user.id, false)!!.getProperty(GameUserProperty::class.java)
    }
    val types = GamiRecordChallengeType.values().filter { it.name !in listOf("METHOD_COVERAGE", "CLASS_COVERAGE") }
    for (type in types) feature("Verified ${type.name} completion") {
        scenario("${type.name}: actual condition, persistent identity, correct IRI and repeat-safe completion") {
            val f = fixture(type)
            check("checkSolved", f) shouldBe 0
            improve()
            check("checkSolved", f) shouldBe 1
            check("checkSolved", f) shouldBe 0
            val source = f.property.getGamiRecordCompletionSources().single()
            source.snapshot!!.type shouldBe type
            source.statementJson shouldBe XApiPendingEventStore(f.job).pending().single().statementJson
            val statement = json.readTree(source.statementJson)
            statement["object"]["id"].asText() shouldBe "urn:challenge:${type.name.lowercase()}"
            statement["verb"]["id"].asText() shouldBe "http://adlnet.gov/expapi/verbs/completed"
            statement["result"]["completion"].asBoolean() shouldBe true
            statement["result"].has("score") shouldBe false
            statement["result"].has("extensions") shouldBe false
            val restored = reload(f)
            restored.getGamiRecordCompletionSources().single().snapshot shouldBe source.snapshot
            restored.getGamiRecordCompletionSources().single().completionId shouldBe source.completionId
            restored.historicalLocalScore(f.job.fullName) shouldBe 73
            restored.getCompletedAchievements(f.job.fullName).size shouldBe 0
            f.job.builds.size shouldBe 0
        }
        scenario("${type.name}: missing IRI, reload, frozen timestamp, queue failure, retry and SENT reconciliation") {
            val f = fixture(type, iri = null)
            improve()
            check("checkSolved", f) shouldBe 1
            val original = f.property.getGamiRecordCompletionSources().single()
            original.blockedReason shouldBe "MISSING_CHALLENGE_IRI"
            XApiPendingEventStore(f.job).pending().size shouldBe 0
            val p = reload(f)
            p.getGamiRecordCompletionSources().single().challengeInstance().setRejectedTime(original.snapshot!!.completedAt + 99999)
            f.job.removeProperty(GamiRecordJobProperty::class.java)
            f.job.addProperty(configured(type, "urn:project:${f.job.name}"))
            val blocker = File(f.job.rootDir, "gamirecord").also { it.writeText("injected") }
            GamiRecordCompletionRecorder().reconcile(p, f.job, TaskListener.NULL)
            val frozen = p.getGamiRecordCompletionSources().single().statementJson!!
            blocker.delete() shouldBe true
            val restored = reload(f)
            repeat(2) { GamiRecordCompletionRecorder().reconcile(restored, f.job, TaskListener.NULL) }
            val event = XApiPendingEventStore(f.job).pending().single()
            event.completionId shouldBe original.completionId
            event.statementJson shouldBe frozen
            json.readTree(frozen)["timestamp"].asText() shouldBe java.time.Instant.ofEpochMilli(original.snapshot!!.completedAt).toString()
            val client = mockk<GamiRecordClient>()
            val clock = AtomicLong(1700000000000L)
            every { client.sendStatement(frozen) } throws IOException("injected")
            val publisher = GamiRecordEventPublisher(clientFactory = { client }, clock = { clock.get() })
            publisher.publish(f.job, TaskListener.NULL)
            clock.set(XApiPendingEventStore(f.job).find(original.completionId)!!.nextAttemptAt)
            every { client.sendStatement(frozen) } returns "{}"
            publisher.publish(f.job, TaskListener.NULL)
            repeat(2) { GamiRecordCompletionRecorder().reconcile(restored, f.job, TaskListener.NULL) }
            publisher.publish(f.job, TaskListener.NULL)
            verify(exactly = 2) { client.sendStatement(frozen) }
            XApiPendingEventStore(f.job).find(original.completionId)!!.status shouldBe PendingXApiEvent.Status.SENT
        }
        scenario("${type.name}: unusable actor is recoverable and its first valid JSON remains frozen") {
            val f = fixture(type, email = "invalid-email")
            improve()
            check("checkSolved", f) shouldBe 1
            val original = f.property.getGamiRecordCompletionSources().single()
            original.statementJson shouldBe null
            val p = reload(f)
            p.getUser().addProperty(Mailer.UserProperty("corrected@example.org"))
            GamiRecordCompletionRecorder().reconcile(p, f.job, TaskListener.NULL)
            val frozen = p.getGamiRecordCompletionSources().single().statementJson!!
            p.getUser().addProperty(Mailer.UserProperty("later@example.org"))
            GamiRecordCompletionRecorder().reconcile(p, f.job, TaskListener.NULL)
            XApiPendingEventStore(f.job).pending().single().statementJson shouldBe frozen
            json.readTree(frozen)["actor"]["mbox"].asText() shouldBe "mailto:corrected@example.org"
        }
        scenario("${type.name}: equal targets are distinct occurrences and user-save failure does not queue unsaved facts") {
            val f = fixture(type)
            val second = challenge(type, f.parameters, f.user, f.details)
            (second == f.challenge) shouldBe true
            sameCreatedAt(f.challenge)
            sameCreatedAt(second)
            f.challenge.getCreated() shouldBe second.getCreated()
            f.property.newChallenge(f.job.fullName, second)
            improve()
            check("checkSolved", f) shouldBe 2
            val sources = f.property.getGamiRecordCompletionSources()
            sources.map { it.completionId }.toSet().size shouldBe 2
            sources.map { json.readTree(it.statementJson)["id"].asText() }.toSet().size shouldBe 2
            val failed = fixture(type)
            improve()
            GamiRecordCompletionRecorder(persistUser = { throw IOException("injected") })
                .checkAndComplete(failed.run, failed.property, failed.parameters, failed.challenge, TaskListener.NULL) shouldBe true
            XApiPendingEventStore(failed.job).pending().size shouldBe 0
            reload(failed).getGamiRecordCompletionSources().size shouldBe 0
        }
        scenario("${type.name}: stored, rejected, quest-only and disabled completions never create origins") {
            val stored = fixture(type)
            stored.property.storeChallenge(stored.job.fullName, stored.challenge)
            improve()
            check("checkStoredSolved", stored)
            stored.property.getRejectedChallenges(stored.job.fullName).size shouldBe 1
            stored.property.getGamiRecordCompletionSources().size shouldBe 0
            val rejected = fixture(type)
            rejected.property.rejectChallenge(rejected.job.fullName, rejected.challenge, "fixture")
            improve()
            check("checkSolved", rejected) shouldBe 0
            rejected.property.getGamiRecordCompletionSources().size shouldBe 0
            val quest = fixture(type)
            quest.property.getCurrentChallenges(quest.job.fullName).clear()
            quest.property.newQuest(quest.job.fullName, Quest("Fixture", arrayListOf(QuestStep("", quest.challenge))))
            improve()
            check("checkQuests", quest) shouldBe 1
            quest.property.getGamiRecordCompletionSources().size shouldBe 0
            val disabled = fixture(type, enabled = false)
            improve()
            check("checkSolved", disabled) shouldBe 1
            disabled.property.getGamiRecordCompletionSources().size shouldBe 0
            disabled.property.historicalLocalScore(disabled.job.fullName) shouldBe 73
        }
        scenario("${type.name}: an active challenge shared with a quest has only one frozen statement") {
            val f = fixture(type)
            f.property.newQuest(f.job.fullName, Quest("Shared", arrayListOf(QuestStep("", f.challenge))))
            improve()
            check("checkSolved", f) shouldBe 1
            val original = f.property.getGamiRecordCompletionSources().single()
            check("checkQuests", f) shouldBe 1
            GamiRecordCompletionRecorder().reconcile(f.property, f.job, TaskListener.NULL)
            XApiPendingEventStore(f.job).pending().single().statementJson shouldBe original.statementJson
            f.property.getGamiRecordCompletionSources().size shouldBe 1
        }
    }
})
