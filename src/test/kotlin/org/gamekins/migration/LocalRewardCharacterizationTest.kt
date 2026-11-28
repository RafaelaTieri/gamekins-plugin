package org.gamekins.migration

import hudson.model.Job
import hudson.model.Run
import hudson.model.TaskListener
import hudson.model.User
import io.kotest.core.spec.style.FeatureSpec
import io.kotest.matchers.shouldBe
import io.kotest.assertions.throwables.shouldThrow
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import org.gamekins.GameUserProperty
import org.gamekins.achievement.Achievement
import org.gamekins.achievement.BadgeAchievement
import org.gamekins.achievement.ProgressAchievement
import org.gamekins.challenge.Challenge
import org.gamekins.challenge.ChallengeFactory
import org.gamekins.challenge.DummyChallenge
import org.gamekins.challenge.quest.Quest
import org.gamekins.challenge.quest.QuestStep
import org.gamekins.event.Event
import org.gamekins.event.EventHandler
import org.gamekins.event.user.*
import org.gamekins.file.FileDetails
import org.gamekins.gamirecord.GamiRecordJobProperty
import org.gamekins.questtask.SolveAchievementQuestTask
import org.gamekins.questtask.SolveChallengesQuestTask
import org.gamekins.util.Constants.Parameters
import org.gamekins.util.PropertyUtil
import org.gamekins.util.PublisherUtil

/** Operational characterization updated for the Stage 4 reward cutover. See docs/gamirecord-integration.md. */
class LocalRewardCharacterizationTest : FeatureSpec({
    val events = arrayListOf<Event>()
    beforeSpec {
        mockkStatic(PropertyUtil::class)
        every { PropertyUtil.realUser(any()) } returns true
        // Do not start notification threads or contact any external service.
        mockkStatic(EventHandler::class)
        every { EventHandler.addEvent(any()) } answers { events.add(firstArg()); Unit }
    }
    beforeTest { events.clear() }
    afterSpec { unmockkAll() }

    data class Fixture(val property: GameUserProperty, val user: User,
                       val run: Run<*, *>, val parameters: Parameters)
    fun fixture(): Fixture {
        val user = mockk<User>()
        every { user.id } returns "migration-fixture"
        every { user.fullName } returns "Migration participant"
        every { user.displayName } returns "Migration participant"
        val property = GameUserProperty()
        every { user.getProperty(GameUserProperty::class.java) } returns property
        GameUserProperty::class.java.getDeclaredMethod("setUser", User::class.java)
            .also { it.isAccessible = true }.invoke(property, user)
        property.setParticipating("project", "team")
        property.getUnsolvedAchievements("project").clear()
        property.getProgressAchievements("project").clear()
        property.getBadgeAchievements("project").clear()
        val job = mockk<Job<*, *>>()
        every { job.getProperty(GamiRecordJobProperty::class.java) } returns null
        val run = mockk<Run<*, *>>()
        every { run.parent } returns job
        return Fixture(property, user, run, Parameters(projectName = "project", branch = "main"))
    }
    fun legacyScore(f: Fixture): Int {
        val field = GameUserProperty::class.java.getDeclaredField("score").also { it.isAccessible = true }
        return (field.get(f.property) as Map<*, *>)["project"] as Int
    }
    fun challenge(points: Int = 2, solved: Boolean = true): Challenge = mockk<Challenge>(relaxed = true).also {
        every { it.getScore() } returns points
        every { it.isSolved(any(), any(), any()) } returns solved
        every { it.isSolvable(any(), any(), any()) } returns true
        every { it.getSolved() } returns if (solved) System.currentTimeMillis() + 1000 else 0
        every { it.toEscapedString() } returns "Fixture challenge"
    }
    fun invoke(name: String, f: Fixture): Int {
        // Keep production visibility unchanged while exercising the real methods and real user state.
        val types = if (name == "checkAchievements") arrayOf(GameUserProperty::class.java, Run::class.java,
            ArrayList::class.java, Parameters::class.java, TaskListener::class.java)
        else arrayOf(Run::class.java, GameUserProperty::class.java, Parameters::class.java, TaskListener::class.java)
        val args = if (name == "checkAchievements") arrayOf(f.property, f.run, arrayListOf<FileDetails>(),
            f.parameters, TaskListener.NULL) else arrayOf(f.run, f.property, f.parameters, TaskListener.NULL)
        return PublisherUtil::class.java.getDeclaredMethod(name, *types).also { it.isAccessible = true }
            .invoke(PublisherUtil, *args) as Int
    }
    fun achievement(title: String = "Fixture"): Achievement = Achievement("badge", "unsolved",
        "org.gamekins.util.AchievementUtil::solveXChallenges", "Complete a challenge", title, false,
        hashMapOf("solveNumber" to "1"))

    feature("Frozen local rewards at the reward cutover") {
        scenario("Historical score fields survive completion while old balance and grant APIs reject access") {
            val f = fixture()
            f.property.seedHistoricalLocalScore("project", 40)
            shouldThrow<UnsupportedOperationException> { f.property.addScore("project", 1) }
            legacyScore(f) shouldBe 40
            shouldThrow<UnsupportedOperationException> { f.property.getScore("project") }
            val c = challenge(3)
            f.property.newChallenge("project", c)
            f.property.completeChallenge("project", c)
            legacyScore(f) shouldBe 40 // Completion itself does not credit the field.
            shouldThrow<UnsupportedOperationException> { f.property.getScore("project") }
            val task = SolveChallengesQuestTask(2, Challenge::class.java)
            f.property.newQuestTask("project", task)
            f.property.completeQuestTask("project", task)
            legacyScore(f) shouldBe 40
            shouldThrow<UnsupportedOperationException> { f.property.getScore("project") }
        }

        scenario("checkSolved moves a real active challenge once without awarding local points") {
            val f = fixture()
            val c = challenge(3)
            f.property.newChallenge("project", c)
            invoke("checkSolved", f) shouldBe 1
            invoke("checkSolved", f) shouldBe 0
            f.property.getCurrentChallenges("project").size shouldBe 0
            f.property.getCompletedChallenges("project").toList() shouldBe listOf(c)
            legacyScore(f) shouldBe 0
            shouldThrow<UnsupportedOperationException> { f.property.getScore("project") }
            events.filterIsInstance<ChallengeSolvedEvent>().size shouldBe 1
            f.property.getGamiRecordCompletionSources() shouldBe emptyList()
        }

        scenario("Unsolved challenges retain their state and receive no credit") {
            val f = fixture()
            val c = challenge(solved = false)
            f.property.newChallenge("project", c)
            invoke("checkSolved", f) shouldBe 0
            f.property.getCurrentChallenges("project").toList() shouldBe listOf(c)
            f.property.getCompletedChallenges("project").size shouldBe 0
            legacyScore(f) shouldBe 0
            events.size shouldBe 0
        }

        scenario("DummyChallenge leaves active state without becoming a rewarded completion") {
            val f = fixture()
            f.property.newChallenge("project", DummyChallenge(f.parameters, "fixture"))
            invoke("checkSolved", f) shouldBe 0
            f.property.getCurrentChallenges("project").size shouldBe 0
            f.property.getCompletedChallenges("project").size shouldBe 0
            legacyScore(f) shouldBe 0
            f.property.getGamiRecordCompletionSources() shouldBe emptyList()
        }

        scenario("A stored challenge solved in storage is rejected without completion or reward") {
            val f = fixture()
            val c = challenge()
            f.property.newChallenge("project", c)
            f.property.storeChallenge("project", c)
            PublisherUtil::class.java.getDeclaredMethod("checkStoredSolved", Run::class.java,
                GameUserProperty::class.java, Parameters::class.java, TaskListener::class.java)
                .also { it.isAccessible = true }.invoke(PublisherUtil, f.run, f.property, f.parameters, TaskListener.NULL)
            f.property.getStoredChallenges("project").size shouldBe 0
            f.property.getCompletedChallenges("project").size shouldBe 0
            f.property.getRejectedChallenges("project").single().first shouldBe c
            legacyScore(f) shouldBe 0
            shouldThrow<UnsupportedOperationException> { f.property.getScore("project") }
            events.filterIsInstance<ChallengeUnsolvableEvent>().size shouldBe 1
            events.filterIsInstance<ChallengeSolvedEvent>().size shouldBe 0
            f.property.getGamiRecordCompletionSources() shouldBe emptyList()
        }

        scenario("Completed quests preserve steps without granting local points") {
            val f = fixture()
            val quest = Quest("Fixture", arrayListOf(QuestStep("", challenge(2)), QuestStep("", challenge(3))))
            f.property.newQuest("project", quest)
            invoke("checkQuests", f) shouldBe 1
            quest.getCurrentStepNumber() shouldBe 2
            f.property.getCurrentQuests("project").size shouldBe 0
            f.property.getCompletedQuests("project").toList() shouldBe listOf(quest)
            legacyScore(f) shouldBe 0
            shouldThrow<UnsupportedOperationException> { f.property.getScore("project") }
            events.filterIsInstance<QuestStepSolvedEvent>().size shouldBe 1
            events.filterIsInstance<QuestSolvedEvent>().size shouldBe 1
            f.property.getGamiRecordCompletionSources() shouldBe emptyList()
            invoke("checkQuests", f) shouldBe 0
            legacyScore(f) shouldBe 0
        }

        scenario("An unsolvable quest preserves completed steps without local compensation") {
            val f = fixture()
            val first = challenge(2)
            val blocked = challenge(3, solved = false)
            every { blocked.isSolvable(any(), any(), any()) } returns false
            val quest = Quest("Partial", arrayListOf(QuestStep("", first), QuestStep("", blocked)))
            f.property.newQuest("project", quest)
            invoke("checkQuests", f) shouldBe 0
            f.property.getUnfinishedQuests("project").toList() shouldBe listOf(quest)
            f.property.getCurrentQuests("project").size shouldBe 0
            legacyScore(f) shouldBe 0
            shouldThrow<UnsupportedOperationException> { f.property.getScore("project") }
            events.filterIsInstance<QuestUnsolvableEvent>().size shouldBe 1
        }

        scenario("Quest task progress and completion survive independently of the score field") {
            val f = fixture()
            val task = SolveChallengesQuestTask(2, Challenge::class.java)
            f.property.newQuestTask("project", task)
            val first = challenge()
            f.property.newChallenge("project", first)
            f.property.completeChallenge("project", first)
            invoke("checkQuestTasks", f) shouldBe 0
            task.currentNumber shouldBe 1
            legacyScore(f) shouldBe 0
            events.filterIsInstance<QuestTaskProgressEvent>().size shouldBe 1
            val second = challenge()
            f.property.newChallenge("project", second)
            f.property.completeChallenge("project", second)
            invoke("checkQuestTasks", f) shouldBe 1
            task.currentNumber shouldBe 2
            f.property.getCurrentQuestTasks("project").size shouldBe 0
            f.property.getCompletedQuestTasks("project").toList() shouldBe listOf(task)
            legacyScore(f) shouldBe 0
            shouldThrow<UnsupportedOperationException> { f.property.getScore("project") }
            events.filterIsInstance<QuestTaskSolvedEvent>().size shouldBe 1
            invoke("checkQuestTasks", f) shouldBe 0
            legacyScore(f) shouldBe 0
        }

        scenario("Local common, progress and badge awards remain frozen even when old conditions match") {
            val f = fixture()
            val c = challenge()
            f.property.newChallenge("project", c)
            f.property.completeChallenge("project", c)
            f.property.getUnsolvedAchievements("project").add(achievement())
            val progress = ProgressAchievement("badge", listOf(1, 3),
                "org.gamekins.util.AchievementUtil::getSolvedChallengesCount", "Count", "Progress", 0, "")
            val badge = BadgeAchievement(listOf("badge"), listOf(1.0),
                "org.gamekins.util.AchievementUtil::getSolvedChallengesSimultaneouslyCount",
                "Simultaneous", "Badge", mutableListOf(0), "", listOf("One"), true)
            f.property.getProgressAchievements("project").add(progress)
            f.property.getBadgeAchievements("project").add(badge)
            f.parameters.solved = 1
            invoke("checkAchievements", f) shouldBe 0
            f.property.getCompletedAchievements("project").size shouldBe 0
            f.property.getUnsolvedAchievements("project").size shouldBe 1
            progress.progress shouldBe 0
            badge.badgeCounts shouldBe listOf(0)
            f.property.getTotalCompletedAchievementCount("project") shouldBe 0
            legacyScore(f) shouldBe 0
            shouldThrow<UnsupportedOperationException> { f.property.getScore("project") }
            events.filterIsInstance<AchievementSolvedEvent>().size shouldBe 0
            events.filterIsInstance<AchievementProgressedEvent>().size shouldBe 0
            events.filterIsInstance<BadgeEarnedEvent>().size shouldBe 0
            invoke("checkAchievements", f) shouldBe 0 // Repeated checks never grant a badge.
            badge.badgeCounts shouldBe listOf(0)
            f.property.getTotalCompletedAchievementCount("project") shouldBe 0 // Counts occupied tiers.
        }

        scenario("SolveAchievementQuestTask needs a NEW common achievement in its own project") {
            val f = fixture()
            f.property.completeAchievement("project", achievement("Existing"))
            val task = SolveAchievementQuestTask(f.user, "project")
            task.isSolved(f.parameters, f.run, TaskListener.NULL, f.user) shouldBe false
            // Aggregate badge/progress counts are not what this task observes.
            f.property.getProgressAchievements("project").add(ProgressAchievement("badge", listOf(1),
                "org.gamekins.util.AchievementUtil::getSolvedChallengesCount", "Count", "Progress", 1, ""))
            f.property.seedHistoricalLocalScore("project", 99)
            f.property.setParticipating("other", "team")
            f.property.completeAchievement("other", achievement("Other project"))
            task.isSolved(f.parameters, f.run, TaskListener.NULL, f.user) shouldBe false
            f.property.completeAchievement("project", achievement("New"))
            task.isSolved(f.parameters, f.run, TaskListener.NULL, f.user) shouldBe true
            (task.solved > 0) shouldBe true
        }
    }

    feature("Operational generation invariants independent of rewards") {
        scenario("At the active challenge limit the real factory does not generate or award anything") {
            val f = fixture()
            val c = challenge(solved = false)
            f.property.newChallenge("project", c)
            ChallengeFactory.generateNewChallenges(f.user, f.property, f.parameters, arrayListOf(),
                maxChallenges = 1) shouldBe 0
            f.property.getCurrentChallenges("project").toList() shouldBe listOf(c)
            legacyScore(f) shouldBe 0
            events.size shouldBe 0
        }

        scenario("No changed files leaves the active list and historical rewards untouched") {
            val f = fixture()
            f.property.seedHistoricalLocalScore("project", 99)
            ChallengeFactory.generateNewChallenges(f.user, f.property, f.parameters, arrayListOf(),
                maxChallenges = 3) shouldBe 0
            f.property.getCurrentChallenges("project").size shouldBe 0
            events.filterIsInstance<ChallengeGeneratedEvent>().size shouldBe 0
            shouldThrow<UnsupportedOperationException> { f.property.getScore("project") }
            legacyScore(f) shouldBe 99
        }
    }
})
