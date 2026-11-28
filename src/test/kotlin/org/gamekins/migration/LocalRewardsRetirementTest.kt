package org.gamekins.migration

import hudson.model.FreeStyleProject
import hudson.model.Result
import hudson.model.Run
import hudson.model.TaskListener
import hudson.model.User
import hudson.security.HudsonPrivateSecurityRealm
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FeatureSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.htmlunit.html.DomElement
import jenkins.model.Jenkins
import io.mockk.*
import net.sf.json.JSONObject
import org.gamekins.*
import org.gamekins.achievement.Achievement
import org.gamekins.challenge.BuildChallenge
import org.gamekins.event.EventHandler
import org.gamekins.event.user.*
import org.gamekins.gamirecord.GamiRecordJobProperty
import org.gamekins.property.GameJobProperty
import org.gamekins.questtask.SolveAchievementQuestTask
import org.gamekins.questtask.SolveChallengesQuestTask
import org.gamekins.util.ActionUtil
import org.gamekins.util.Constants.Parameters
import org.gamekins.util.PropertyUtil
import org.gamekins.util.PublisherUtil
import org.junit.runner.Description
import org.jvnet.hudson.test.JenkinsRule

/** Temporary homes only; no builds, real transport, or real controller writes. */
class LocalRewardsRetirementTest : FeatureSpec({
    val rule = object : JenkinsRule() {
        init { testDescription = Description.createTestDescription(LocalRewardsRetirementTest::class.java, "retirement") }
    }
    var number = 0
    data class Fixture(val job: FreeStyleProject, val user: User, val property: GameUserProperty)
    beforeSpec {
        rule.before()
        rule.jenkins.securityRealm = HudsonPrivateSecurityRealm(false)
    }
    afterSpec { unmockkAll(); rule.after() }

    fun achievement(title: String = "Historical reward") = Achievement("frozen-icon", "old-icon", "org.gamekins.util.AchievementUtil::solveXChallenges",
        "Historical description", title, false, hashMapOf("solveNumber" to "1"))
    fun fixture(enabled: Boolean = true): Fixture {
        val job = rule.createFreeStyleProject("retired-${++number}")
        job.addProperty(GamiRecordJobProperty(enabled, "http://127.0.0.1:1", "urn:app:fixture",
            "urn:project:fixture", "urn:challenge:fixture"))
        job.addProperty(GameJobProperty(job, true, true, true, false, 3, 1, 2, false, 50, "", false))
        val user = (rule.jenkins.securityRealm as HudsonPrivateSecurityRealm).createAccount("retired-$number", "fixture-only")
        val property = user.getProperty(GameUserProperty::class.java) ?: GameUserProperty().also { user.addProperty(it) }
        property.setParticipating(job.fullName, "Fixture team")
        property.seedHistoricalLocalScore(job.fullName, 73)
        return Fixture(job, user, property)
    }
    fun client(f: Fixture) = rule.createWebClient().withJavaScriptEnabled(false).also {
        it.login(f.user.id, "fixture-only")
    }

    feature("Retired reward contracts have explicit behavior") {
        scenario("Grant and derived balance APIs fail explicitly without changing frozen fields") {
            val f = fixture()
            shouldThrow<UnsupportedOperationException> { f.property.addScore(f.job.fullName, 5) }
            shouldThrow<UnsupportedOperationException> { f.property.getScore(f.job.fullName) }
            shouldThrow<UnsupportedOperationException> { ActionUtil.getUserDetails(f.job) }
            shouldThrow<UnsupportedOperationException> { ActionUtil.getTeamDetails(f.job) }
            shouldThrow<UnsupportedOperationException> { FolderLeaderboardAction(f.job).getUserDetails() }
            f.property.historicalLocalScore(f.job.fullName) shouldBe 73
        }
        scenario("All seven legacy reward endpoints return HTTP 410 and an explicit retirement code") {
            val f = fixture()
            val client = client(f)
            client.options.isThrowExceptionOnFailingStatusCode = false
            for (endpoint in listOf("getScore", "getCompletedAchievements", "getUnsolvedAchievements",
                "getBadgeAchievements", "getProgressAchievements", "getUsers", "getTeams")) {
                val response = client.goTo("gamekins/$endpoint?job=${f.job.fullName}", "application/json").webResponse
                response.statusCode shouldBe 410
                val json = JSONObject.fromObject(response.contentAsString)
                json.getString("error") shouldBe "LOCAL_REWARDS_RETIRED"
                json.has("score") shouldBe false
            }
        }
        scenario("Operational challenge and task JSON omits local scores without losing state") {
            val f = fixture()
            f.property.newChallenge(f.job.fullName, BuildChallenge(Parameters(projectName = f.job.fullName)))
            f.property.newQuestTask(f.job.fullName, SolveChallengesQuestTask(2, BuildChallenge::class.java))
            val client = client(f)
            for ((endpoint, field) in listOf("getCurrentChallenges" to "currentChallenges",
                "getCurrentQuestTasks" to "currentQuestTasks")) {
                val response = client.goTo("gamekins/$endpoint?job=${f.job.fullName}", "application/json").webResponse
                response.statusCode shouldBe 200
                val item = JSONObject.fromObject(response.contentAsString)
                    .getJSONArray(field).getJSONObject(0)
                item.has("score") shouldBe false
                item.isEmpty() shouldBe false
            }
        }
        scenario("Transfer recipients retain participant identity and team without reward projections") {
            val f = fixture()
            val participants = ActionUtil.getParticipants(f.job)
            participants.map { it.userId } shouldBe listOf(f.user.id)
            participants.single().teamName shouldBe "Fixture team"
            JSONObject.fromObject(participants.single()).has("score") shouldBe false
            PropertyUtil.realUser(f.user) shouldBe true
        }
    }

    feature("Historical data survives the cutover without an automatic migration") {
        scenario("Reload freezes removed definitions, completed rewards, and legacy active tasks") {
            val f = fixture()
            val unsolved = achievement()
            val completed = achievement("Previously awarded")
            f.property.getUnsolvedAchievements(f.job.fullName).add(unsolved)
            f.property.completeAchievement(f.job.fullName, completed) // Synthetic historical snapshot only.
            val task = SolveAchievementQuestTask(f.user, f.job.fullName)
            f.property.newQuestTask(f.job.fullName, task)
            val before = Jenkins.XSTREAM2.toXML(task)
            f.user.save()
            User.reload()
            val restored = User.getById(f.user.id, false)!!.getProperty(GameUserProperty::class.java)
            restored.getUnsolvedAchievements(f.job.fullName).any { it.title == unsolved.title } shouldBe true
            restored.getCompletedAchievements(f.job.fullName).single().title shouldBe completed.title
            restored.historicalLocalScore(f.job.fullName) shouldBe 73
            Jenkins.XSTREAM2.toXML(restored.getCurrentQuestTasks(f.job.fullName).single()) shouldBe before
            restored.getCompletedQuestTasks(f.job.fullName).size shouldBe 0
        }
        scenario("Statistics export labels the frozen snapshot and never derives a current local balance") {
            val f = fixture()
            f.property.completeAchievement(f.job.fullName, achievement())
            val xml = f.property.printToXML(f.job.fullName, "")
            xml.contains("rewardAuthority=\"GamiRecord\"") shouldBe true
            xml.contains("<HistoricalLocalRewards frozen=\"true\" storedScore=\"73\"/>") shouldBe true
            xml.contains("<HistoricalLocalAchievements") shouldBe true
            xml.substringBefore(">").contains("score=") shouldBe false
        }
        scenario("Challenges view keeps descriptions and progress while omitting reward badges") {
            val f = fixture()
            f.property.newChallenge(f.job.fullName, BuildChallenge(Parameters(projectName = f.job.fullName)))
            f.property.newQuestTask(f.job.fullName, SolveChallengesQuestTask(2, BuildChallenge::class.java))
            val page = client(f).goTo(f.job.url + "challenges")
            page.querySelector<DomElement>("#completedTable") shouldNotBe null
            page.asXml().contains("badge badge-success") shouldBe false
            page.asXml().contains("Let the Build run successfully") shouldBe true
        }
        scenario("Full checkUser saves completion and task progress with no local reward fallback") {
            for (enabled in listOf(true, false)) {
                val f = fixture(enabled)
                val parameters = Parameters(projectName = f.job.fullName, currentChallengesCount = 0, currentQuestsCount = 0)
                f.property.newChallenge(f.job.fullName, BuildChallenge(parameters))
                f.property.newQuestTask(f.job.fullName, SolveChallengesQuestTask(1, BuildChallenge::class.java))
                val pending = SolveAchievementQuestTask(f.user, f.job.fullName)
                f.property.newQuestTask(f.job.fullName, pending)
                f.property.getUnsolvedAchievements(f.job.fullName).add(achievement())
                val historicalCount = f.property.getCompletedAchievements(f.job.fullName).size
                val run = mockk<Run<*, *>>()
                every { run.parent } returns f.job
                every { run.result } returns Result.SUCCESS
                mockkStatic(EventHandler::class)
                every { EventHandler.addEvent(any()) } returns Unit
                try {
                    val result = PublisherUtil.checkUser(f.user, run, arrayListOf(), parameters, Result.SUCCESS, TaskListener.NULL)
                    result["solved"] shouldBe 1
                    result["solvedQuestTasks"] shouldBe 1
                    result["solvedAchievements"] shouldBe 0
                    f.property.historicalLocalScore(f.job.fullName) shouldBe 73
                    f.property.getCompletedAchievements(f.job.fullName).size shouldBe historicalCount
                    f.property.getCurrentQuestTasks(f.job.fullName).single() shouldBe pending
                    pending.solved shouldBe 0L
                    verify(exactly = 0) { EventHandler.addEvent(ofType<AchievementSolvedEvent>()) }
                    verify(exactly = 0) { EventHandler.addEvent(ofType<AchievementProgressedEvent>()) }
                    verify(exactly = 0) { EventHandler.addEvent(ofType<BadgeEarnedEvent>()) }
                    f.property.getGamiRecordCompletionSources().size shouldBe if (enabled) 1 else 0
                    if (enabled) f.property.getGamiRecordCompletionSources().single().blockedReason shouldBe "MISSING_CHALLENGE_IRI"
                } finally { unmockkStatic(EventHandler::class) }
                User.reload()
                val restored = User.getById(f.user.id, false)!!.getProperty(GameUserProperty::class.java)
                restored.getCompletedChallenges(f.job.fullName).size shouldBe 1
                restored.historicalLocalScore(f.job.fullName) shouldBe 73
            }
        }
    }
})
