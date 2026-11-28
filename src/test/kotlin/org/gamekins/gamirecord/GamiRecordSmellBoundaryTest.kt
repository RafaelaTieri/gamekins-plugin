package org.gamekins.gamirecord

import hudson.FilePath
import hudson.model.*
import hudson.security.HudsonPrivateSecurityRealm
import io.kotest.core.spec.style.FeatureSpec
import io.kotest.matchers.shouldBe
import io.mockk.*
import org.gamekins.GameUserProperty
import org.gamekins.challenge.SmellChallenge
import org.gamekins.event.EventHandler
import org.gamekins.file.SourceFileDetails
import org.gamekins.util.Constants.Parameters
import org.gamekins.util.JacocoUtil
import org.gamekins.util.PublisherUtil
import org.gamekins.util.SmellUtil
import org.junit.runner.Description
import org.jvnet.hudson.test.JenkinsRule
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream

/** Preserve the old local algorithm, without exporting ambiguous negative analysis evidence. */
class GamiRecordSmellBoundaryTest : FeatureSpec({
    val rule = object : JenkinsRule() {
        init { testDescription = Description.createTestDescription(GamiRecordSmellBoundaryTest::class.java, "smellBoundary") }
    }
    beforeSpec {
        rule.before()
        mockkStatic(JacocoUtil::class)
        mockkStatic(SmellUtil::class)
        mockkStatic(EventHandler::class)
        every { EventHandler.addEvent(any()) } returns Unit
    }
    afterSpec { unmockkAll(); rule.after() }
    feature("Smell requires an explicit successful-analysis signal before xAPI support") {
        for (errorLogged in listOf(false, true)) scenario("Empty issue list with analyzer error=$errorLogged remains unexported") {
            val job = rule.createFreeStyleProject("smell-$errorLogged")
            job.addProperty(GamiRecordJobProperty(true, "http://127.0.0.1:1", "urn:app:fixture", "urn:project:fixture",
                "urn:challenge:method"))
            val user = HudsonPrivateSecurityRealm(false).createAccount("smell-user-$errorLogged", "fixture-password")
            val property = user.getProperty(GameUserProperty::class.java)
            property.setParticipating(job.fullName, "Fixture team")
            val workspace = File(job.rootDir, "fixture").also { it.mkdirs() }
            val parameters = Parameters(projectName = job.fullName, branch = "main", workspace = FilePath(workspace),
                jacocoResultsPath = "**/target/site/jacoco/", jacocoCSVPath = "**/target/site/jacoco/jacoco.csv")
            every { JacocoUtil.calculateCurrentFilePath(any(), any(), any()) } returns FilePath(workspace)
            every { JacocoUtil.getCoverageInPercentageFromJacoco(any(), any()) } returns 0.1
            val details = SourceFileDetails(parameters, "src/main/java/fixture/Example.java")
            for (file in listOf(details.file, details.jacocoCSVFile, details.jacocoMethodFile, details.jacocoSourceFile)) {
                file.parentFile.mkdirs()
                file.writeText("class Example {}")
            }
            val challenge = SmellChallenge(details, CompletionFixtureIssue(details))
            val log = ByteArrayOutputStream()
            val stream = PrintStream(log)
            val listener = object : TaskListener { override fun getLogger(): PrintStream = stream }
            every { SmellUtil.getSmellsOfFile(any(), any()) } answers {
                if (errorLogged) secondArg<TaskListener>().logger.println("SonarLint ERROR: synthetic analysis failure")
                emptyList()
            }
            property.newChallenge(job.fullName, challenge)
            val run = mockk<Run<*, *>>()
            every { run.parent } returns job
            PublisherUtil::class.java.getDeclaredMethod("checkSolved", Run::class.java, GameUserProperty::class.java,
                Parameters::class.java, TaskListener::class.java).also { it.isAccessible = true }
                .invoke(PublisherUtil, run, property, parameters, listener) shouldBe 1
            // Existing isSolved cannot distinguish a healthy empty result from an error-shaped one.
            property.getCompletedChallenges(job.fullName).single() shouldBe challenge
            GamiRecordChallengeType.of(challenge) shouldBe null
            property.getGamiRecordCompletionSources().size shouldBe 0
            XApiPendingEventStore(job).pending().size shouldBe 0
            log.toString().contains("SmellChallenge is not exported") shouldBe true
        }
    }
})
