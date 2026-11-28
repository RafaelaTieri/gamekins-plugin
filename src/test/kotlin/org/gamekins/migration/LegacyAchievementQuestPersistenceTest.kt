package org.gamekins.migration

import hudson.model.Result
import hudson.model.Run
import hudson.model.TaskListener
import hudson.model.User
import hudson.security.HudsonPrivateSecurityRealm
import io.kotest.core.spec.style.FeatureSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import org.gamekins.GameUserProperty
import org.gamekins.achievement.Achievement
import org.gamekins.challenge.BuildChallenge
import org.gamekins.challenge.quest.Quest
import org.gamekins.challenge.quest.QuestStep
import org.gamekins.event.Event
import org.gamekins.event.EventHandler
import org.gamekins.event.user.QuestTaskSolvedEvent
import org.gamekins.questtask.QuestTaskFactory
import org.gamekins.questtask.SolveAchievementQuestTask
import org.gamekins.questtask.SolveChallengesQuestTask
import org.gamekins.util.Constants.Parameters
import org.gamekins.util.PropertyUtil
import org.gamekins.util.PublisherUtil
import org.junit.runner.Description
import org.jvnet.hudson.test.JenkinsRule

/** No automatic migration: load old tasks and exercise their original operational parent bindings. */
class LegacyAchievementQuestPersistenceTest : FeatureSpec({
    val rule = object : JenkinsRule() {
        init { testDescription = Description.createTestDescription(LegacyAchievementQuestPersistenceTest::class.java, "legacyTasks") }
    }
    val events = arrayListOf<Event>()
    var number = 0
    beforeSpec {
        rule.before()
        mockkStatic(EventHandler::class)
        every { EventHandler.addEvent(any()) } answers { events.add(firstArg()); Unit }
    }
    beforeTest { events.clear() }
    afterSpec { unmockkAll(); rule.after() }

    data class Fixture(val ownerId: String, val otherId: String, val project: String, val otherProject: String)
    fun property(id: String): GameUserProperty = User.getById(id, false)!!.getProperty(GameUserProperty::class.java)
    fun reload(f: Fixture): GameUserProperty {
        User.reload()
        PropertyUtil.realUser(User.getById(f.ownerId, false)!!) shouldBe true
        return property(f.ownerId)
    }
    fun achievement(title: String): Achievement = Achievement("fixture-badge", "fixture-unsolved",
        "org.gamekins.util.AchievementUtil::solveXChallenges", "Synthetic achievement", title, false,
        hashMapOf("solveNumber" to "1"))
    fun field(task: SolveAchievementQuestTask, name: String): Any? =
        SolveAchievementQuestTask::class.java.getDeclaredField(name).also { it.isAccessible = true }.get(task)
    fun recorded(task: SolveAchievementQuestTask): List<Achievement> =
        (field(task, "achievements") as List<*>).map { it as Achievement }
    fun state(task: SolveAchievementQuestTask): List<Any?> = listOf(task.created, task.solved, task.numberGoal,
        task.currentNumber, field(task, "startNumberOfAchievements"), recorded(task).map { it.printToXML("") })
    fun storedScore(property: GameUserProperty, project: String): Int =
        (GameUserProperty::class.java.getDeclaredField("score").also { it.isAccessible = true }
            .get(property) as Map<*, *>)[project] as Int
    fun invokeCheck(name: String, property: GameUserProperty, project: String): Int {
        val run = mockk<Run<*, *>>()
        every { run.result } returns Result.FAILURE // Keep the unfinished quest's next BuildChallenge pending.
        return PublisherUtil::class.java.getDeclaredMethod(name, Run::class.java, GameUserProperty::class.java,
            Parameters::class.java, TaskListener::class.java).also { it.isAccessible = true }
            .invoke(PublisherUtil, run, property, Parameters(projectName = project, branch = "main"), TaskListener.NULL) as Int
    }
    fun completedBuild(property: GameUserProperty, project: String): BuildChallenge {
        val parameters = Parameters(projectName = project, branch = "main")
        val challenge = BuildChallenge(parameters)
        val run = mockk<Run<*, *>>()
        every { run.result } returns Result.SUCCESS
        challenge.isSolved(parameters, run, TaskListener.NULL) shouldBe true
        property.newChallenge(project, challenge)
        property.completeChallenge(project, challenge)
        // Completing a challenge no longer grants points.
        return challenge
    }
    fun fixture(): Fixture {
        val project = rule.createFreeStyleProject("legacy-${++number}").fullName
        val otherProject = rule.createFreeStyleProject("other-$number").fullName
        val realm = HudsonPrivateSecurityRealm(false)
        val owner = realm.createAccount("legacy-owner-$number", "fixture-password")
        val other = realm.createAccount("legacy-other-$number", "fixture-password")
        val p = owner.getProperty(GameUserProperty::class.java)
        val otherProperty = other.getProperty(GameUserProperty::class.java)
        p.setParticipating(project, "team")
        p.setParticipating(otherProject, "team")
        otherProperty.setParticipating(project, "team")
        p.seedHistoricalLocalScore(project, 1) // Frozen pre-cutover snapshot.
        repeat(2) { p.completeAchievement(project, achievement("Existing $it")) }
        repeat(3) { otherProperty.completeAchievement(project, achievement("Other user $it")) }
        val tasks = (User.XSTREAM.fromXML(javaClass.getResource("/gamirecord/legacy-achievement-tasks-v1.xml")!!.readText()) as List<*>)
            .map { it as SolveAchievementQuestTask }
        p.newQuestTask(project, tasks[0])
        repeat(2) { p.completeAchievement(otherProject, achievement("Other project $it")) }
        p.completeAchievement(otherProject, recorded(tasks[1]).single())
        p.completeQuestTask(otherProject, tasks[1])
        p.seedHistoricalLocalScore(otherProject, tasks[1].getScore()) // Existing historical reward, not migration compensation.
        val independent = SolveChallengesQuestTask(2, BuildChallenge::class.java)
        p.newQuestTask(project, independent)
        val first = completedBuild(p, project)
        val run = mockk<Run<*, *>>()
        independent.isSolved(Parameters(projectName = project), run, TaskListener.NULL, owner) shouldBe false
        independent.currentNumber shouldBe 1
        val quest = Quest("Unfinished fixture quest", arrayListOf(QuestStep("Done", first),
            QuestStep("Remaining", BuildChallenge(Parameters(projectName = project, branch = "main")))))
        Quest::class.java.getDeclaredField("currentStep").also { it.isAccessible = true }.setInt(quest, 1)
        p.newQuest(project, quest)
        owner.save()
        other.save()
        return Fixture(owner.id, other.id, project, otherProject)
    }

    feature("Legacy field layout and history remain readable without reinterpreting local achievements") {
        scenario("Frozen active and completed records retain their baselines, timestamps and achievement history") {
            val f = fixture()
            val before = property(f.ownerId)
            val active = before.getCurrentQuestTasks(f.project).filterIsInstance<SolveAchievementQuestTask>().single()
            val completed = before.getCompletedQuestTasks(f.otherProject).filterIsInstance<SolveAchievementQuestTask>().single()
            active.created shouldBe 1700000000000L
            field(active, "startNumberOfAchievements") shouldBe 2
            active.solved shouldBe 0L
            completed.solved shouldBe 1700000000200L
            recorded(completed).single().title shouldBe "Legacy recorded achievement"
            recorded(completed).single().printToXML("").contains("solved=\"1700000000100\"") shouldBe true
            val activeState = state(active)
            val completedState = state(completed)
            val p = reload(f)
            p.getUser().id shouldBe f.ownerId
            state(p.getCurrentQuestTasks(f.project).filterIsInstance<SolveAchievementQuestTask>().single()) shouldBe activeState
            state(p.getCompletedQuestTasks(f.otherProject).filterIsInstance<SolveAchievementQuestTask>().single()) shouldBe completedState
            p.getCurrentQuestTasks(f.project).filterIsInstance<SolveChallengesQuestTask>().single().currentNumber shouldBe 1
            p.getCurrentQuests(f.project).single().getCurrentStepNumber() shouldBe 1
            storedScore(p, f.project) shouldBe 1
            storedScore(p, f.otherProject) shouldBe 1
            events.size shouldBe 0
        }
        scenario("Reload and future generation neither replace pending legacy goals nor compensate or reset progress") {
            val f = fixture()
            val p = reload(f)
            val legacy = p.getCurrentQuestTasks(f.project).filterIsInstance<SolveAchievementQuestTask>().single()
            val before = state(legacy)
            QuestTaskFactory.generateNewQuestTasks(p.getUser(), p, Parameters(projectName = f.project), TaskListener.NULL, 2) shouldBe 0
            repeat(2) {
                invokeCheck("checkQuestTasks", p, f.project) shouldBe 0
                invokeCheck("checkQuests", p, f.project) shouldBe 0
            }
            state(legacy) shouldBe before
            p.getCurrentQuests(f.project).single().getCurrentStepNumber() shouldBe 1
            p.getCurrentQuestTasks(f.project).filterIsInstance<SolveChallengesQuestTask>().single().currentNumber shouldBe 1
            storedScore(p, f.project) shouldBe 1
            p.getCompletedQuestTasks(f.project).size shouldBe 0
            events.size shouldBe 0
            p.getUser().save()
            state(reload(f).getCurrentQuestTasks(f.project).filterIsInstance<SolveAchievementQuestTask>().single()) shouldBe before
        }
        scenario("Achievements of another user or project cannot complete the owner's pending task") {
            val f = fixture()
            val p = reload(f)
            p.getCompletedAchievements(f.project).size shouldBe 2
            property(f.otherId).getCompletedAchievements(f.project).size shouldBe 3
            p.getCompletedAchievements(f.otherProject).size shouldBe 3
            invokeCheck("checkQuestTasks", p, f.otherProject) shouldBe 0
            invokeCheck("checkQuestTasks", p, f.project) shouldBe 0
            p.getCurrentQuestTasks(f.project).filterIsInstance<SolveAchievementQuestTask>().single().solved shouldBe 0L
            storedScore(p, f.project) shouldBe 1
            events.filterIsInstance<QuestTaskSolvedEvent>().size shouldBe 0
        }
        scenario("Legacy condition can read a synthetic historical achievement without granting new points") {
            val f = fixture()
            val p = reload(f)
            p.completeAchievement(f.project, achievement("New owner achievement"))
            invokeCheck("checkQuestTasks", p, f.project) shouldBe 1
            invokeCheck("checkQuestTasks", p, f.project) shouldBe 0
            val legacy = p.getCompletedQuestTasks(f.project).filterIsInstance<SolveAchievementQuestTask>().single()
            field(legacy, "startNumberOfAchievements") shouldBe 2
            recorded(legacy).single().title shouldBe "New owner achievement"
            storedScore(p, f.project) shouldBe 1
            events.filterIsInstance<QuestTaskSolvedEvent>().size shouldBe 1
            val before = state(legacy)
            p.getUser().save()
            val restored = reload(f)
            state(restored.getCompletedQuestTasks(f.project).filterIsInstance<SolveAchievementQuestTask>().single()) shouldBe before
            storedScore(restored, f.project) shouldBe 1
        }
        scenario("Other tasks can finish while a legacy task remains pending, without cross-project effects") {
            val f = fixture()
            val p = reload(f)
            completedBuild(p, f.project)
            invokeCheck("checkQuestTasks", p, f.project) shouldBe 1
            p.getCompletedQuestTasks(f.project).single().javaClass shouldBe SolveChallengesQuestTask::class.java
            p.getCurrentQuestTasks(f.project).single().javaClass shouldBe SolveAchievementQuestTask::class.java
            p.getCurrentQuestTasks(f.project).single().solved shouldBe 0L
            storedScore(p, f.project) shouldBe 1 // Frozen historical balance; no new grants.
            storedScore(p, f.otherProject) shouldBe 1
            events.filterIsInstance<QuestTaskSolvedEvent>().size shouldBe 1
        }
    }
})
