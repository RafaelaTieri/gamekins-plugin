package org.gamekins.challenge

import hudson.FilePath
import hudson.model.AsyncPeriodicWork
import hudson.model.FreeStyleProject
import hudson.model.Run
import hudson.model.TaskListener
import hudson.model.User
import hudson.security.HudsonPrivateSecurityRealm
import hudson.tasks.Mailer
import io.kotest.core.spec.style.FeatureSpec
import io.kotest.matchers.shouldBe
import io.mockk.*
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.lib.PersonIdent
import org.gamekins.GamePublisherDescriptor
import org.gamekins.GameUserProperty
import org.gamekins.event.EventHandler
import org.gamekins.gamirecord.GamiRecordSourceReconciliation
import org.gamekins.util.Constants.Parameters
import org.gamekins.util.GitUtil
import org.gamekins.util.JUnitUtil
import org.junit.runner.Description
import org.jvnet.hudson.test.JenkinsRule
import java.io.File

/** Real temporary Git history, JUnit XML and Jenkins persistence, without scheduling builds. */
class TestChallengeContextTest : FeatureSpec({
    val rule = object : JenkinsRule() {
        init { testDescription = Description.createTestDescription(TestChallengeContextTest::class.java, "context") }
    }
    val weights = GamePublisherDescriptor.challenges.toMap()
    val repos = arrayListOf<Git>()
    var number = 0
    lateinit var participant: User
    lateinit var other: User
    val participantIdent = PersonIdent("Test participant", "test-participant@example.org")
    val otherIdent = PersonIdent("Other participant", "other-participant@example.org")
    beforeSpec {
        rule.before()
        rule.jenkins.getExtensionList(AsyncPeriodicWork::class.java)
            .filterIsInstance<GamiRecordSourceReconciliation>().forEach { it.cancel() }
        val realm = HudsonPrivateSecurityRealm(false)
        participant = realm.createAccount("test-participant", "fixture-password")
        participant.addProperty(Mailer.UserProperty(participantIdent.emailAddress))
        other = realm.createAccount("other-participant", "fixture-password")
        other.addProperty(Mailer.UserProperty(otherIdent.emailAddress))
        mockkStatic(EventHandler::class)
        every { EventHandler.addEvent(any()) } returns Unit
    }
    afterSpec {
        repos.forEach { it.close() }
        unmockkAll()
        GamePublisherDescriptor.challenges.clear()
        GamePublisherDescriptor.challenges.putAll(weights)
        rule.after()
    }
    data class Fixture(val job: FreeStyleProject, val parameters: Parameters, val git: Git,
                       val directory: File, val property: GameUserProperty, val baseline: String)
    fun junit(directory: File, count: Int) {
        File(directory, "target/surefire-reports/TEST-fixture.ExampleTest.xml").also {
            it.parentFile.mkdirs()
            it.writeText("<testsuite name='fixture.ExampleTest' tests='$count' failures='0' errors='0'>" +
                (1..count).joinToString("") { n -> "<testcase classname='fixture.ExampleTest' name='test$n'/>" } + "</testsuite>")
        }
    }
    fun commit(f: Fixture, path: String, content: String, author: PersonIdent): String {
        File(f.directory, path).also { it.parentFile.mkdirs(); it.writeText(content) }
        f.git.add().addFilepattern(path).call()
        return f.git.commit().setAuthor(author).setCommitter(author).setMessage("Fixture change").call().name
    }
    fun tests(count: Int) = "package fixture; public class ExampleTest {" + (1..count).joinToString("\n") {
        n -> "@org.junit.jupiter.api.Test void test$n() { org.junit.jupiter.api.Assertions.assertTrue(true); }"
    } + "}"
    val testPath = "src/test/java/fixture/ExampleTest.java"
    fun fixture(): Fixture {
        val job = rule.createFreeStyleProject("test-context-${++number}")
        val directory = File(job.rootDir, "fixture").also { it.mkdirs() }
        val git = Git.init().setDirectory(directory).call().also { repos.add(it) }
        val parameters = Parameters(projectName = job.fullName, branch = "feature", workspace = FilePath(directory),
            jacocoResultsPath = "**/target/site/jacoco/", jacocoCSVPath = "**/target/site/jacoco/jacoco.csv")
        val property = participant.getProperty(GameUserProperty::class.java)
        property.setParticipating(job.fullName, "Fixture team")
        val f = Fixture(job, parameters, git, directory, property, "")
        val baseline = commit(f, testPath, tests(1), participantIdent)
        git.checkout().setCreateBranch(true).setName("feature").call()
        junit(directory, 1)
        return f.copy(baseline = baseline)
    }
    fun challenge(f: Fixture, branch: String = f.parameters.branch, user: User = participant,
                  project: String = f.job.fullName, commit: String = f.baseline, count: Int = 1): TestChallenge =
        TestChallenge(Challenge.ChallengeGenerationData(Parameters(projectName = project, branch = branch,
            workspace = f.parameters.workspace), user, null, TaskListener.NULL, testCount = count, headCommitHash = commit))
    fun generate(f: Fixture, max: Int = 3): Int {
        // Isolate the type under test; the factory and both rejection/uniqueness filters remain real.
        GamePublisherDescriptor.challenges.clear()
        GamePublisherDescriptor.challenges[TestChallenge::class.java] = 1
        val files = GitUtil.getLastChangedSourceAndTestFiles("", f.parameters, TaskListener.NULL,
            GitUtil.mapUsersToGameUsers(User.getAll()))
        return ChallengeFactory.generateNewChallenges(participant, f.property, f.parameters,
            ArrayList(files), maxChallenges = max)
    }
    fun solved(f: Fixture, c: TestChallenge, parameters: Parameters = f.parameters): Boolean {
        val run = mockk<Run<*, *>>(relaxed = true)
        every { run.getAction(hudson.tasks.junit.TestResultAction::class.java) } returns null
        return c.isSolved(parameters, run, TaskListener.NULL)
    }

    feature("Context identity, independent of occurrence and progress") {
        scenario("Same participant, project and branch are equal despite different baselines") {
            val f = fixture()
            val a = challenge(f)
            val b = challenge(f, commit = "another-commit", count = 99)
            (a == b) shouldBe true
            a.hashCode() shouldBe b.hashCode()
            hashSetOf(a, b).size shouldBe 1
            (a.equals(null)) shouldBe false
            (a.equals("TestChallenge")) shouldBe false
        }
        scenario("Branch, project and participant distinguish targets") {
            val f = fixture()
            val a = challenge(f)
            listOf(challenge(f, branch = "other"), challenge(f, project = "another-job"),
                challenge(f, user = other)).forEach { (a == it) shouldBe false }
        }
        scenario("Updating baselines, completion and rejection timestamps do not change hash identity") {
            val f = fixture()
            val a = challenge(f)
            val values = hashSetOf(a)
            val hash = a.hashCode()
            a.setRejectedTime(123L)
            a.hashCode() shouldBe hash
            commit(f, testPath, tests(2), participantIdent)
            f.parameters.projectTests = 2
            a.update(f.parameters)
            a.hashCode() shouldBe hash
            values.contains(a) shouldBe true
            commit(f, testPath, tests(3), participantIdent)
            junit(f.directory, 3)
            solved(f, a) shouldBe true
            a.hashCode() shouldBe hash
            values.contains(a) shouldBe true
        }
    }
    feature("Historical rejection and storage remain scoped and persistent") {
        scenario("Another branch can generate while preserving an old rejection after reload") {
            val f = fixture()
            val rejected = challenge(f, branch = "old-branch")
            f.property.newChallenge(f.job.fullName, rejected)
            f.property.rejectChallenge(f.job.fullName, rejected, "Preserved reason")
            val rejectedAt = rejected.getSolved()
            participant.save()
            generate(f) shouldBe 1
            generate(f, max = 7) shouldBe 0
            f.property.getCurrentChallenges(f.job.fullName).size shouldBe 1
            participant.save()
            User.reload()
            participant = User.getById("test-participant", false)!!
            other = User.getById("other-participant", false)!!
            val restored = participant.getProperty(GameUserProperty::class.java)
            val history = restored.getRejectedChallenges(f.job.fullName).single()
            history.second shouldBe "Preserved reason"
            history.first.getSolved() shouldBe rejectedAt
            history.first.getParameters().branch shouldBe "old-branch"
            history.first shouldBe challenge(f, branch = "old-branch")
            history.first.hashCode() shouldBe challenge(f, branch = "old-branch").hashCode()
            restored.getCurrentChallenges(f.job.fullName).single().getParameters().branch shouldBe "feature"
        }
        scenario("Same-context rejection cannot be bypassed with another commit or a higher test count") {
            val f = fixture()
            val rejected = challenge(f)
            f.property.newChallenge(f.job.fullName, rejected)
            f.property.rejectChallenge(f.job.fullName, rejected, "Still rejected")
            commit(f, testPath, tests(2), participantIdent)
            junit(f.directory, 2)
            generate(f) shouldBe 0
            f.property.getCurrentChallenges(f.job.fullName).size shouldBe 0
            f.property.getRejectedChallenges(f.job.fullName).single().first shouldBe rejected
        }
        scenario("A stored task blocks its own context but not another branch") {
            for (same in listOf(true, false)) {
                val f = fixture()
                val stored = challenge(f, branch = if (same) "feature" else "old")
                f.property.newChallenge(f.job.fullName, stored)
                f.property.storeChallenge(f.job.fullName, stored)
                generate(f) shouldBe if (same) 0 else 1
                f.property.getStoredChallenges(f.job.fullName).toList() shouldBe listOf(stored)
            }
        }
        scenario("An active same-context task prevents duplication; another branch remains independent") {
            val f = fixture()
            val original = challenge(f, branch = "old")
            f.property.newChallenge(f.job.fullName, original)
            generate(f) shouldBe 1
            generate(f, max = 7) shouldBe 0
            f.property.getCurrentChallenges(f.job.fullName).map { it.getParameters().branch }.toSet() shouldBe setOf("old", "feature")
            val current = f.property.getCurrentChallenges(f.job.fullName)
                .filterIsInstance<TestChallenge>().single { it.getParameters().branch == "feature" }
            commit(f, testPath, tests(2), participantIdent)
            junit(f.directory, 2)
            solved(f, current) shouldBe true
            f.property.completeChallenge(f.job.fullName, current)
            f.property.getCurrentChallenges(f.job.fullName).toList() shouldBe listOf(original)
        }
        scenario("A rejection in one job does not prevent generation in another") {
            val first = fixture()
            val rejected = challenge(first)
            first.property.newChallenge(first.job.fullName, rejected)
            first.property.rejectChallenge(first.job.fullName, rejected, "Original job")
            val second = fixture()
            generate(second) shouldBe 1
            first.property.getRejectedChallenges(first.job.fullName).single().first shouldBe rejected
        }
        scenario("Completed history permits a new occurrence with a fresh baseline, not instant completion") {
            val f = fixture()
            generate(f, max = 1) shouldBe 1
            val first = f.property.getCurrentChallenges(f.job.fullName).single() as TestChallenge
            commit(f, testPath, tests(2), participantIdent)
            junit(f.directory, 2)
            solved(f, first) shouldBe true
            f.property.completeChallenge(f.job.fullName, first)
            generate(f, max = 1) shouldBe 1
            val next = f.property.getCurrentChallenges(f.job.fullName).single() as TestChallenge
            (first === next) shouldBe false
            (first == next) shouldBe true
            solved(f, next) shouldBe false
            f.property.getCompletedChallenges(f.job.fullName).toList() shouldBe listOf(first)
        }
    }
    feature("Original JUnit and Git completion rules") {
        scenario("Unchanged aggregate test count does not solve") {
            val f = fixture()
            val c = challenge(f)
            commit(f, testPath, tests(2), participantIdent)
            solved(f, c) shouldBe false
        }
        scenario("Increased report count without a post-generation test commit does not solve") {
            val f = fixture()
            junit(f.directory, 2)
            solved(f, challenge(f)) shouldBe false
        }
        scenario("A new test by another author does not solve for the participant") {
            val f = fixture()
            val c = challenge(f)
            commit(f, testPath, tests(2), otherIdent)
            junit(f.directory, 2)
            solved(f, c) shouldBe false
        }
        scenario("Source-only changes do not satisfy the participant test-file requirement") {
            val f = fixture()
            val c = challenge(f)
            commit(f, "src/main/java/fixture/Example.java", "package fixture; class Example {}", participantIdent)
            junit(f.directory, 2)
            solved(f, c) shouldBe false
        }
        scenario("A new JUnit test by the correct participant after generation solves") {
            val f = fixture()
            val c = challenge(f)
            commit(f, testPath, tests(2), participantIdent)
            junit(f.directory, 2)
            JUnitUtil.getTestCount(f.parameters.workspace) shouldBe 2
            solved(f, c) shouldBe true
            (c.getSolved() > 0) shouldBe true
        }
        scenario("Another branch does not solve even with a higher count and matching author") {
            val f = fixture()
            val c = challenge(f)
            commit(f, testPath, tests(2), participantIdent)
            junit(f.directory, 2)
            solved(f, c, Parameters(branch = "other", workspace = f.parameters.workspace)) shouldBe false
            c.getSolved() shouldBe 0
        }
    }
})
