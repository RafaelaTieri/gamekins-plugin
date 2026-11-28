package org.gamekins.challenge

import hudson.FilePath
import hudson.model.Run
import hudson.model.TaskListener
import hudson.model.User
import io.kotest.core.spec.style.FeatureSpec
import io.kotest.matchers.shouldBe
import io.mockk.mockk
import org.gamekins.file.SourceFileDetails
import org.gamekins.util.Constants.Parameters
import org.gamekins.util.JacocoUtil
import java.io.File
import java.nio.file.Files

/** Real JaCoCo HTML/CSV parsing, JavaParser and GumTree; no build or external service. */
class BranchCoverageRegressionTest : FeatureSpec({
    val directories = arrayListOf<File>()
    afterSpec { directories.forEach { it.deleteRecursively() } }
    val source = """
        package fixture;
        public class Target {
            public static String classify(int number) {
                if (number > 0) {
                    return "positive";
                }
                return "other";
            }
        }
    """.trimIndent()
    data class Fixture(val directory: File, val parameters: Parameters, val challenge: BranchCoverageChallenge,
                       val report: File, val java: File, val run: Run<*, *>)
    fun report(file: File, status: String, title: String, number: Int = 4,
               content: String = "if (number &gt; 0) {", extra: String = "") {
        file.writeText("""<!DOCTYPE html><html><head><title>Target.java</title></head><body><pre class="source lang-java linenums">
<span class="$status" id="L$number" title="$title">$content</span>
$extra
</pre></body></html>""")
    }
    fun fixture(status: String = "pc bpc", title: String = "1 of 2 branches missed."): Fixture {
        val directory = Files.createTempDirectory("gamekins-branch-").toFile().also { directories.add(it) }
        val java = File(directory, "src/main/java/fixture/Target.java").also { it.parentFile.mkdirs(); it.writeText(source) }
        val report = File(directory, "target/site/jacoco/fixture/Target.java.html").also { it.parentFile.mkdirs() }
        report(report, status, title)
        File(report.parentFile, "Target.html").writeText("<html></html>")
        File(directory, "target/site/jacoco/jacoco.csv").writeText(
            "GROUP,PACKAGE,CLASS,INSTRUCTION_MISSED,INSTRUCTION_COVERED,BRANCH_MISSED,BRANCH_COVERED,LINE_MISSED,LINE_COVERED,COMPLEXITY_MISSED,COMPLEXITY_COVERED,METHOD_MISSED,METHOD_COVERED\n" +
                "fixture,fixture,Target,3,9,1,1,1,4,1,1,0,1\n")
        val params = Parameters(projectName = "fixture", branch = "feature", workspace = FilePath(directory),
            jacocoResultsPath = "**/target/site/jacoco/", jacocoCSVPath = "**/target/site/jacoco/jacoco.csv")
        val details = SourceFileDetails(params, "src/main/java/fixture/Target.java")
        val data = Challenge.ChallengeGenerationData(params, mockk<User>(), details, TaskListener.NULL,
            line = JacocoUtil.generateDocument(FilePath(report)).selectFirst("#L4"))
        val run = mockk<Run<*, *>>(relaxed = true)
        return Fixture(directory, params, BranchCoverageChallenge(data), report, java, run)
    }
    fun solved(f: Fixture) = f.challenge.isSolved(f.parameters, f.run, TaskListener.NULL)
    fun solvable(f: Fixture) = f.challenge.isSolvable(f.parameters, f.run, TaskListener.NULL)

    feature("Real JaCoCo branch transitions") {
        scenario("1 of 2 to 2 of 2: decode greater-than and retain a solvable fully covered target") {
            val f = fixture()
            report(f.report, "fc bfc", "All 2 branches covered.")
            solvable(f) shouldBe true
            solved(f) shouldBe true
            f.challenge.getMaxCoveredBranchesIfFullyCovered() shouldBe 2
        }
        scenario("1 of 2 stays 1 of 2") {
            val f = fixture()
            solved(f) shouldBe false
            solvable(f) shouldBe true
            f.challenge.getSolved() shouldBe 0
        }
        scenario("0 of 2 to 1 of 2 satisfies the original at-least-one-more rule") {
            val f = fixture("nc bnc", "All 2 branches missed.")
            report(f.report, "pc bpc", "1 of 2 branches missed.")
            solved(f) shouldBe true
            f.challenge.getMaxCoveredBranchesIfFullyCovered() shouldBe 0
        }
        scenario("0 of 2 stays uncovered") {
            val f = fixture("nc bnc", "All 2 branches missed.")
            solved(f) shouldBe false
            solvable(f) shouldBe true
        }
        scenario("A lost report line is not completion") {
            val f = fixture()
            f.report.writeText("<html><body></body></html>")
            solved(f) shouldBe false
            solvable(f) shouldBe false
        }
        scenario("Moving an unchanged condition is tracked with real GumTree mapping") {
            val f = fixture()
            f.java.writeText(source.replace("    public static", "\n    public static"))
            report(f.report, "fc bfc", "All 2 branches covered.", number = 5)
            solved(f) shouldBe true
        }
        scenario("Changing the mapped condition is invalidation, not coverage progress") {
            val f = fixture()
            f.java.writeText(source.replace("number > 0", "number >= 0"))
            report(f.report, "fc bfc", "All 2 branches covered.", content = "if (number &gt;= 0) {")
            solved(f) shouldBe false
            solvable(f) shouldBe false
        }
        scenario("Deleting the condition and reusing its line number must not complete") {
            val f = fixture()
            f.java.writeText("package fixture; public class Target { public static String classify(int number) { return \"positive\"; } }")
            report(f.report, "fc", "", content = "return &quot;positive&quot;;")
            solved(f) shouldBe false
            solvable(f) shouldBe false
        }
        scenario("A same-text line elsewhere cannot replace the mapped line") {
            val f = fixture()
            report(f.report, "fc bfc", "All 2 branches covered.", number = 7)
            solved(f) shouldBe false
            solvable(f) shouldBe false
        }
        scenario("A different branch cannot solve or mutate this target") {
            val f = fixture()
            report(f.report, "fc bfc", "All 2 branches covered.")
            val other = Parameters(projectName = "fixture", branch = "other", workspace = FilePath(f.directory))
            f.challenge.isSolved(other, f.run, TaskListener.NULL) shouldBe false
            f.challenge.isSolvable(other, f.run, TaskListener.NULL) shouldBe true
            f.challenge.getSolved() shouldBe 0
        }
        scenario("Removed branch metadata and reduced branch totals are not completion") {
            for (title in listOf("", "All 1 branches covered.", "All 4 branches covered.", "invalid counter")) {
                val f = fixture()
                report(f.report, "fc", title)
                solved(f) shouldBe false
                solvable(f) shouldBe false
            }
        }
        scenario("An existing escaped lineContent from XML is normalized on evaluation") {
            val f = fixture()
            BranchCoverageChallenge::class.java.getDeclaredField("lineContent").also { it.isAccessible = true }
                .set(f.challenge, "        if (number &gt; 0) {\r\n")
            report(f.report, "fc bfc", "All 2 branches covered.")
            solved(f) shouldBe true
        }
        scenario("Rechecking a legitimately solved target preserves its completion timestamp") {
            val f = fixture()
            report(f.report, "fc bfc", "All 2 branches covered.")
            solved(f) shouldBe true
            val time = f.challenge.getSolved()
            solved(f) shouldBe true
            f.challenge.getSolved() shouldBe time
        }
        scenario("Instruction fc with partial branch coverage still requires a real branch increment") {
            val f = fixture("fc bpc", "1 of 2 branches missed.")
            f.challenge.maxCoveredBranches shouldBe 2
            solved(f) shouldBe false
            report(f.report, "bfc fc", "All 2 branches covered.")
            solved(f) shouldBe true
        }
        scenario("Publisher completion persists one v2 statement and remains idempotent after reload") {
            val rule = object : org.jvnet.hudson.test.JenkinsRule() {
                init { testDescription = org.junit.runner.Description.createTestDescription(
                    BranchCoverageRegressionTest::class.java, "branchCompletion") }
            }
            rule.before()
            try {
                rule.jenkins.getExtensionList(hudson.model.AsyncPeriodicWork::class.java)
                    .filterIsInstance<org.gamekins.gamirecord.GamiRecordSourceReconciliation>().forEach { it.cancel() }
                io.mockk.mockkStatic(org.gamekins.event.EventHandler::class)
                io.mockk.every { org.gamekins.event.EventHandler.addEvent(any()) } returns Unit
                val job = rule.createFreeStyleProject("fixture")
                job.addProperty(org.gamekins.gamirecord.GamiRecordJobProperty(true, "http://127.0.0.1:1",
                    "urn:app:fixture", "urn:project:fixture", "urn:challenge:method").also {
                    it.branchCoverageChallengeIri = "urn:challenge:branch"
                })
                val user = hudson.security.HudsonPrivateSecurityRealm(false).createAccount("branch-fixture", "fixture-password")
                user.addProperty(hudson.tasks.Mailer.UserProperty("branch-fixture@example.org"))
                val property = user.getProperty(org.gamekins.GameUserProperty::class.java)
                property.setParticipating(job.fullName, "Fixture team")
                val f = fixture()
                io.mockk.every { f.run.parent } returns job
                property.newChallenge(job.fullName, f.challenge)
                fun check(name: String, p: org.gamekins.GameUserProperty, parameters: Parameters = f.parameters): Any? =
                    org.gamekins.util.PublisherUtil::class.java.getDeclaredMethod(name, Run::class.java,
                        org.gamekins.GameUserProperty::class.java, Parameters::class.java, TaskListener::class.java)
                        .also { it.isAccessible = true }.invoke(org.gamekins.util.PublisherUtil, f.run, p, parameters, TaskListener.NULL)
                check("checkSolved", property) shouldBe 0
                check("checkSolvable", property)
                property.getCurrentChallenges("fixture").size shouldBe 1
                report(f.report, "fc bfc", "All 2 branches covered.")
                check("checkSolved", property, Parameters(projectName = "fixture", branch = "other", workspace = f.parameters.workspace)) shouldBe 0
                check("checkSolved", property) shouldBe 1
                check("checkSolvable", property)
                property.getCurrentChallenges("fixture").size shouldBe 0
                property.getRejectedChallenges("fixture").size shouldBe 0
                val origin = property.getGamiRecordCompletionSources().single()
                val payload = origin.statementJson!!
                val json = com.fasterxml.jackson.module.kotlin.jacksonObjectMapper().readTree(payload)
                json["object"]["id"].asText() shouldBe "urn:challenge:branch"
                json["verb"]["id"].asText() shouldBe "http://adlnet.gov/expapi/verbs/completed"
                val store = org.gamekins.gamirecord.XApiPendingEventStore(job)
                store.pending().single().statementJson shouldBe payload
                check("checkSolved", property) shouldBe 0
                User.reload()
                val restored = User.getById(user.id, false)!!.getProperty(org.gamekins.GameUserProperty::class.java)
                check("checkSolved", restored) shouldBe 0
                org.gamekins.gamirecord.GamiRecordCompletionRecorder().reconcile(restored, job, TaskListener.NULL)
                restored.getCompletedChallenges("fixture").size shouldBe 1
                restored.getGamiRecordCompletionSources().single().completionId shouldBe origin.completionId
                restored.getGamiRecordCompletionSources().single().statementJson shouldBe payload
                store.pending().size shouldBe 1
                job.builds.size shouldBe 0
            } finally {
                io.mockk.unmockkAll()
                rule.after()
            }
        }
    }
})
