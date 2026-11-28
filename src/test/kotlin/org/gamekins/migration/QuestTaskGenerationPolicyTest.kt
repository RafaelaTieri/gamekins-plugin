package org.gamekins.migration

import hudson.model.Run
import hudson.model.TaskListener
import hudson.model.User
import io.kotest.core.spec.style.FeatureSpec
import io.kotest.matchers.shouldBe
import io.mockk.*
import org.gamekins.GameUserProperty
import org.gamekins.challenge.Challenge
import org.gamekins.event.Event
import org.gamekins.event.EventHandler
import org.gamekins.event.user.QuestTaskGeneratedEvent
import org.gamekins.event.user.QuestTaskProgressEvent
import org.gamekins.event.user.QuestTaskSolvedEvent
import org.gamekins.gamirecord.GamiRecordBadgesReader
import org.gamekins.questtask.*
import org.gamekins.util.Constants.Parameters
import org.gamekins.util.PropertyUtil
import org.gamekins.util.PublisherUtil
import kotlin.random.Random

class QuestTaskGenerationPolicyTest : FeatureSpec({
    val events = arrayListOf<Event>()
    beforeSpec {
        mockkStatic(User::class)
        mockkStatic(PropertyUtil::class)
        every { PropertyUtil.realUser(any()) } returns true
        mockkStatic(EventHandler::class)
        every { EventHandler.addEvent(any()) } answers { events.add(firstArg()); Unit }
        mockkObject(Random)
    }
    beforeTest { events.clear() }
    afterSpec { unmockkAll() }

    data class Fixture(val user: User, val property: GameUserProperty, val parameters: Parameters)
    fun fixture(): Fixture {
        val user = mockk<User>()
        every { user.id } returns "generation-fixture"
        every { user.fullName } returns "Generation fixture"
        every { user.displayName } returns "Generation fixture"
        val property = spyk(GameUserProperty())
        every { user.getProperty(GameUserProperty::class.java) } returns property
        GameUserProperty::class.java.getDeclaredMethod("setUser", User::class.java)
            .also { it.isAccessible = true }.invoke(property, user)
        property.setParticipating("project", "team")
        every { User.getAll() } returns listOf(user)
        return Fixture(user, property, Parameters(projectName = "project", branch = "main"))
    }
    fun storedScore(f: Fixture): Int {
        val field = GameUserProperty::class.java.getDeclaredField("score").also { it.isAccessible = true }
        return (field.get(f.property) as Map<*, *>)["project"] as Int
    }
    fun pool(f: Fixture): List<Class<*>> {
        val choose = QuestTaskFactory::class.java.getDeclaredMethod("chooseQuestTaskType", String::class.java)
            .also { it.isAccessible = true }
        var index = 0
        var bound = 0
        every { Random.nextInt(any()) } answers { bound = firstArg(); index }
        choose.invoke(QuestTaskFactory, f.parameters.projectName)
        // Enumerate every legal draw; do not depend on HashMap iteration order or probability.
        return (0 until bound).map {
            index = it
            choose.invoke(QuestTaskFactory, f.parameters.projectName) as Class<*>
        }
    }
    fun selectIndependentTask(f: Fixture) {
        val choices = pool(f)
        val index = choices.indexOf(SolveChallengesWithoutRejectionQuestTask::class.java)
        every { Random.nextInt(any()) } answers {
            when (val bound = firstArg<Int>()) {
                10 -> 1 // Existing random goal: two challenges.
                choices.size -> index
                else -> error("Unexpected random bound $bound")
            }
        }
    }
    fun checkTasks(f: Fixture): Int {
        val run = mockk<Run<*, *>>() // No build is scheduled; no job/network data is available.
        return PublisherUtil::class.java.getDeclaredMethod("checkQuestTasks", Run::class.java,
            GameUserProperty::class.java, Parameters::class.java, TaskListener::class.java)
            .also { it.isAccessible = true }.invoke(PublisherUtil, run, f.property, f.parameters, TaskListener.NULL) as Int
    }
    fun completeChallenge(f: Fixture) {
        val challenge = mockk<Challenge>()
        every { challenge.getSolved() } returns System.currentTimeMillis() + 1000
        every { challenge.getScore() } returns 2
        f.property.newChallenge("project", challenge)
        f.property.completeChallenge("project", challenge)
    }

    feature("Future generation excludes local achievement goals and preserves the other task types") {
        val ordinaryWeights = mapOf<Class<*>, Int>(AddMoreTestsQuestTask::class.java to 5,
            CoverMoreBranchesQuestTask::class.java to 5, CoverMoreLinesQuestTask::class.java to 5,
            SolveChallengesQuestTask::class.java to 7, SolveChallengesWithoutRejectionQuestTask::class.java to 2)
        scenario("Every single-participant draw selects an independent task with unchanged relative weights") {
            val choices = pool(fixture())
            choices.groupingBy { it }.eachCount() shouldBe ordinaryWeights
            choices.contains(SolveAchievementQuestTask::class.java) shouldBe false
        }
        scenario("Multiple participants retain send and receive tasks without restoring the legacy type") {
            val f = fixture()
            val other = mockk<User>()
            every { other.getProperty(GameUserProperty::class.java) } returns f.property
            every { User.getAll() } returns listOf(f.user, other)
            pool(f).groupingBy { it }.eachCount() shouldBe ordinaryWeights + mapOf(
                ReceiveChallengeQuestTask::class.java to 2, SendChallengeQuestTask::class.java to 2)
        }
        scenario("The public factory generates a task without reading achievements or awarding anything") {
            val f = fixture()
            selectIndependentTask(f)
            every { f.property.getCompletedAchievements(any()) } throws AssertionError("No local achievement dependency")
            QuestTaskFactory.generateNewQuestTasks(f.user, f.property, f.parameters, TaskListener.NULL, 1) shouldBe 1
            val task = f.property.getCurrentQuestTasks("project").single()
            (task is SolveChallengesWithoutRejectionQuestTask) shouldBe true
            task.numberGoal shouldBe 2
            task.currentNumber shouldBe 0
            task.solved shouldBe 0L
            events.filterIsInstance<QuestTaskGeneratedEvent>().size shouldBe 1
            storedScore(f) shouldBe 0
            f.property.historicalLocalScore("project") shouldBe 0
            f.property.getGamiRecordCompletionSources() shouldBe emptyList()
        }
        scenario("An active legacy task occupies its original slot and is not replaced to free capacity") {
            val f = fixture()
            val legacy = SolveAchievementQuestTask(f.user, "project")
            f.property.newQuestTask("project", legacy)
            val before = legacy.printToXML("")
            QuestTaskFactory.generateNewQuestTasks(f.user, f.property, f.parameters, TaskListener.NULL, 1) shouldBe 0
            f.property.getCurrentQuestTasks("project").toList() shouldBe listOf(legacy)
            legacy.printToXML("") shouldBe before
            storedScore(f) shouldBe 0
            events.size shouldBe 0
        }
        scenario("Free capacity receives an independent task while retaining the legacy instance untouched") {
            val f = fixture()
            val legacy = SolveAchievementQuestTask(f.user, "project")
            f.property.newQuestTask("project", legacy)
            val before = legacy.printToXML("")
            selectIndependentTask(f)
            every { f.property.getCompletedAchievements(any()) } throws AssertionError("No new legacy task")
            QuestTaskFactory.generateNewQuestTasks(f.user, f.property, f.parameters, TaskListener.NULL, 2) shouldBe 1
            val tasks = f.property.getCurrentQuestTasks("project")
            (tasks.first() === legacy) shouldBe true
            (tasks.last() is SolveChallengesWithoutRejectionQuestTask) shouldBe true
            legacy.printToXML("") shouldBe before
            storedScore(f) shouldBe 0
            events.filterIsInstance<QuestTaskSolvedEvent>().size shouldBe 0
        }
        scenario("Other tasks progress and complete through PublisherUtil without achievements or badge HTTP") {
            val f = fixture()
            selectIndependentTask(f)
            every { f.property.getCompletedAchievements(any()) } throws AssertionError("No local achievement dependency")
            val reader = GamiRecordBadgesReader.shared
            mockkObject(reader)
            every { reader.read(any(), any()) } throws AssertionError("No synchronous badge request")
            try {
                QuestTaskFactory.generateNewQuestTasks(f.user, f.property, f.parameters, TaskListener.NULL, 1) shouldBe 1
                checkTasks(f) shouldBe 0
                completeChallenge(f)
                checkTasks(f) shouldBe 0
                f.property.getCurrentQuestTasks("project").single().currentNumber shouldBe 1
                events.filterIsInstance<QuestTaskProgressEvent>().size shouldBe 1
                completeChallenge(f)
                checkTasks(f) shouldBe 1
                checkTasks(f) shouldBe 0
                f.property.getCurrentQuestTasks("project").size shouldBe 0
                f.property.getCompletedQuestTasks("project").single().numberGoal shouldBe 2
                storedScore(f) shouldBe 0 // Operational completion without a local reward.
                events.filterIsInstance<QuestTaskSolvedEvent>().size shouldBe 1
                verify(exactly = 0) { reader.read(any(), any()) }
            } finally { unmockkObject(reader) }
        }
    }
})
