package org.gamekins.challenge

import hudson.model.TaskListener
import hudson.model.User
import hudson.tasks.Mailer
import io.kotest.core.spec.style.FeatureSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.*
import org.gamekins.GamePublisherDescriptor
import org.gamekins.GameUserProperty
import org.gamekins.event.EventHandler
import org.gamekins.file.FileDetails
import org.gamekins.file.SourceFileDetails
import org.gamekins.util.Constants.Parameters
import org.gamekins.util.GitUtil
import org.gamekins.util.PropertyUtil
import java.io.IOException

class ChallengeGenerationFailureTest : FeatureSpec({
    val types = GamePublisherDescriptor.challenges.toMap()
    beforeTest {
        mockkStatic(PropertyUtil::class)
        every { PropertyUtil.realUser(any()) } returns true
        mockkStatic(EventHandler::class)
        every { EventHandler.addEvent(any()) } just Runs
    }
    afterTest {
        unmockkAll()
        GamePublisherDescriptor.challenges.clear()
        GamePublisherDescriptor.challenges.putAll(types)
    }
    data class Fixture(val user: User, val property: GameUserProperty, val files: ArrayList<FileDetails>)
    fun fixture(): Fixture {
        val user = mockk<User>()
        every { user.id } returns "generation-fixture"
        every { user.fullName } returns "Generation fixture"
        every { user.displayName } returns "Generation fixture"
        every { user.getProperty(Mailer.UserProperty::class.java) } returns null
        val property = GameUserProperty()
        every { user.getProperty(GameUserProperty::class.java) } returns property
        GameUserProperty::class.java.getDeclaredMethod("setUser", User::class.java)
            .also { it.isAccessible = true }.invoke(property, user)
        property.setParticipating("project", "team")
        val details = mockk<SourceFileDetails>()
        every { details.changedByUsers } returns hashSetOf(GitUtil.GameUser(user))
        every { details.coverage } returns 1.0
        every { details.filesExists() } returns true
        every { details.fileName } returns "Subject"
        every { details.packageName } returns "example"
        return Fixture(user, property, arrayListOf(details))
    }
    val parameters = Parameters(projectName = "project")
    fun stubGeneration() { mockkStatic(ChallengeFactory::class) }
    fun realChallenge(name: String): Challenge = mockk<TestChallenge>(relaxed = true).also {
        every { it.toString() } returns name
        every { it.toEscapedString() } returns name
    }

    feature("Only real unique challenges enter active state") {
        scenario("A valid challenge is registered and emits exactly one event") {
            val f = fixture()
            val challenge = realChallenge("new")
            stubGeneration()
            every { ChallengeFactory.generateChallenge(any(), any(), any(), any()) } returns challenge
            ChallengeFactory.generateNewChallenges(f.user, f.property, parameters, f.files, maxChallenges = 1) shouldBe 1
            f.property.getCurrentChallenges("project").toList() shouldBe listOf(challenge)
            verify(exactly = 1) { EventHandler.addEvent(any()) }
        }
        scenario("A Dummy sentinel is never registered and stops all remaining empty slots") {
            val f = fixture()
            stubGeneration()
            every { ChallengeFactory.generateChallenge(any(), any(), any(), any()) } returns DummyChallenge(parameters, "no candidate")
            ChallengeFactory.generateNewChallenges(f.user, f.property, parameters, f.files, maxChallenges = 7) shouldBe 0
            f.property.getCurrentChallenges("project").size shouldBe 0
            verify(exactly = 1) { ChallengeFactory.generateChallenge(any(), any(), any(), any()) }
            verify(exactly = 0) { EventHandler.addEvent(any()) }
        }
        scenario("Infrastructure failure stops generation without persisting an error placeholder") {
            val f = fixture()
            stubGeneration()
            every { ChallengeFactory.generateChallenge(any(), any(), any(), any()) } throws IOException("cannot start Maven")
            ChallengeFactory.generateNewChallenges(f.user, f.property, parameters, f.files, maxChallenges = 7) shouldBe 0
            f.property.getCurrentChallenges("project").size shouldBe 0
            verify(exactly = 1) { ChallengeFactory.generateChallenge(any(), any(), any(), any()) }
            verify(exactly = 0) { EventHandler.addEvent(any()) }
        }
        scenario("Duplicate exhaustion preserves all original states, including historical placeholders") {
            val f = fixture()
            val current = realChallenge("existing")
            val historical = DummyChallenge(parameters, "historical")
            val stored = realChallenge("stored")
            val completed = realChallenge("completed")
            val rejected = realChallenge("rejected")
            f.property.newChallenge("project", current)
            f.property.newChallenge("project", historical)
            f.property.newChallenge("project", stored)
            f.property.storeChallenge("project", stored)
            f.property.newChallenge("project", completed)
            f.property.completeChallenge("project", completed)
            f.property.newChallenge("project", rejected)
            f.property.rejectChallenge("project", rejected, "fixture")
            stubGeneration()
            every { ChallengeFactory.generateChallenge(any(), any(), any(), any()) } returns realChallenge("existing")
            ChallengeFactory.generateNewChallenges(f.user, f.property, parameters, f.files, maxChallenges = 7) shouldBe 0
            f.property.getCurrentChallenges("project").toList() shouldBe listOf(current, historical)
            f.property.getStoredChallenges("project").toList() shouldBe listOf(stored)
            f.property.getCompletedChallenges("project").toList() shouldBe listOf(completed)
            f.property.getRejectedChallenges("project").map { it.first } shouldBe listOf(rejected)
            verify(exactly = 3) { ChallengeFactory.generateChallenge(any(), any(), any(), any()) }
            verify(exactly = 0) { EventHandler.addEvent(any()) }
        }
        scenario("100 percent coverage with only coverage types immediately yields no eligible challenge") {
            val f = fixture()
            GamePublisherDescriptor.challenges.clear()
            GamePublisherDescriptor.challenges[MethodCoverageChallenge::class.java] = 1
            ChallengeFactory.generateChallenge(f.user, parameters, TaskListener.NULL, f.files)
                .shouldBeInstanceOf<DummyChallenge>()
            ChallengeFactory.generateNewChallenges(f.user, f.property, parameters, f.files, maxChallenges = 7) shouldBe 0
            f.property.getCurrentChallenges("project").size shouldBe 0
            verify(exactly = 0) { EventHandler.addEvent(any()) }
        }
        scenario("No configured positive weights also means no candidate, not a random bound exception") {
            val f = fixture()
            GamePublisherDescriptor.challenges.clear()
            ChallengeFactory.generateChallenge(f.user, parameters, TaskListener.NULL, f.files)
                .shouldBeInstanceOf<DummyChallenge>()
        }
        scenario("100 percent coverage does not exclude a valid mutation challenge") {
            val f = fixture()
            GamePublisherDescriptor.challenges.clear()
            GamePublisherDescriptor.challenges[MutationChallenge::class.java] = 1
            stubGeneration()
            val mutation = mockk<MutationChallenge>(relaxed = true)
            every { mutation.builtCorrectly } returns true
            every { ChallengeFactory.generateMutationChallenge(any(), any(), any(), any()) } returns mutation
            ChallengeFactory.generateChallenge(f.user, parameters, TaskListener.NULL, f.files) shouldBe mutation
            verify(exactly = 1) { ChallengeFactory.generateMutationChallenge(any(), any(), any(), any()) }
        }
        scenario("No surviving mutant does not discard a valid test-count candidate for the same file") {
            val f = fixture()
            GamePublisherDescriptor.challenges.clear()
            GamePublisherDescriptor.challenges[MutationChallenge::class.java] = 1
            GamePublisherDescriptor.challenges[TestChallenge::class.java] = 1
            val mutationIndex = GamePublisherDescriptor.challenges.keys.indexOf(MutationChallenge::class.java)
            mockkObject(kotlin.random.Random)
            every { kotlin.random.Random.nextInt(any()) } answers { if (firstArg<Int>() == 2) mutationIndex else 0 }
            every { kotlin.random.Random.nextDouble() } returns 0.5
            stubGeneration()
            mockkObject(ChallengeFactory)
            every { ChallengeFactory.generateMutationChallenge(any(), any(), any(), any()) } returns null
            val test = mockk<TestChallenge>(relaxed = true)
            every { test.builtCorrectly } returns true
            every { ChallengeFactory.generateTestChallenge(any(), any(), any()) } returns test
            ChallengeFactory.generateChallenge(f.user, parameters, TaskListener.NULL, f.files) shouldBe test
            verify(exactly = 1) { ChallengeFactory.generateMutationChallenge(any(), any(), any(), any()) }
            verify(exactly = 1) { ChallengeFactory.generateTestChallenge(any(), any(), any()) }
        }
        scenario("An exhausted mutation-only file is not sent through PIT repeatedly to fill empty slots") {
            val f = fixture()
            GamePublisherDescriptor.challenges.clear()
            GamePublisherDescriptor.challenges[MutationChallenge::class.java] = 1
            stubGeneration()
            every { ChallengeFactory.generateMutationChallenge(any(), any(), any(), any()) } returns null
            ChallengeFactory.generateNewChallenges(f.user, f.property, parameters, f.files, maxChallenges = 7) shouldBe 0
            f.property.getCurrentChallenges("project").size shouldBe 0
            verify(exactly = 1) { ChallengeFactory.generateMutationChallenge(any(), any(), any(), any()) }
        }
        scenario("Store or Reject replacement with no changed files does not insert a placeholder") {
            val f = fixture()
            val directory = java.nio.file.Files.createTempDirectory("gamekins-replacement-").toFile()
            try {
                val params = Parameters(projectName = "project", branch = "main", workspace = hudson.FilePath(directory))
                val challenge = realChallenge("existing")
                every { challenge.getParameters() } returns params
                mockkStatic(User::class)
                every { User.getAll() } returns listOf()
                mockkStatic(org.gamekins.util.PublisherUtil::class)
                every { org.gamekins.util.PublisherUtil.retrieveLastChangedSourceAndTestFiles(any()) } returns arrayListOf()
                org.gamekins.util.ActionUtil.generateChallengeAfterRejection(challenge, f.user, f.property,
                    mockk<hudson.model.AbstractItem>()) shouldBe ": No additional Challenge generated"
                f.property.getCurrentChallenges("project").size shouldBe 0
                verify(exactly = 0) { EventHandler.addEvent(any()) }
            } finally { directory.deleteRecursively() }
        }
    }
})
