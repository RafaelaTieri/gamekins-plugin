package org.gamekins.gamirecord

import com.sun.net.httpserver.HttpServer
import hudson.model.FreeStyleProject
import hudson.model.Item
import hudson.model.User
import hudson.security.ACL
import hudson.tasks.Mailer
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FeatureSpec
import io.kotest.matchers.shouldBe
import jenkins.model.Jenkins
import net.sf.json.JSONObject
import org.gamekins.migration.seedHistoricalLocalScore
import org.gamekins.migration.historicalLocalScore
import org.gamekins.GameUserProperty
import org.gamekins.LeaderboardAction
import org.gamekins.property.GameJobProperty
import org.gamekins.challenge.BuildChallenge
import org.gamekins.util.Constants.Parameters
import org.junit.runner.Description
import org.jvnet.hudson.test.JenkinsRule
import org.jvnet.hudson.test.MockAuthorizationStrategy
import org.htmlunit.html.DomElement
import org.springframework.security.access.AccessDeniedException
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicInteger

class GamiRecordPointsUiTest : FeatureSpec({
    val rule = object : JenkinsRule() {
        init { testDescription = Description.createTestDescription(GamiRecordPointsUiTest::class.java, "externalPointsUi") }
    }
    val servers = mutableListOf<HttpServer>()
    var number = 0

    data class Fixture(val job: FreeStyleProject, val user: User, val property: GameUserProperty,
        val requests: AtomicInteger)

    beforeSpec {
        rule.before()
        rule.jenkins.securityRealm = hudson.security.HudsonPrivateSecurityRealm(false)
    }
    afterSpec {
        servers.forEach { it.stop(0) }
        rule.after()
    }

    val projectId = "12345678-1234-4234-8234-123456789abc"
    val rankingBody = """{"projectId":"$projectId","projectName":"Demo","leaderboard":[{"position":1,"name":"<img id='unsafe-ranking'>","mbox":"mailto:private@example.org","points":2}]}"""
    fun fixture(enabled: Boolean = true, email: String? = "participant@example.org", body: String = "{\"points\":4}",
        ranking: String = rankingBody, rankingStatus: Int = 200, configuredProject: String? = null): Fixture {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).also { servers.add(it) }
        val requests = AtomicInteger()
        server.createContext("/statements/points/accumulated") { exchange ->
            requests.incrementAndGet()
            val bytes = body.toByteArray(StandardCharsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
            exchange.close()
        }
        server.createContext("/projects/$projectId/leaderboard") { exchange ->
            requests.incrementAndGet()
            val bytes = ranking.toByteArray(StandardCharsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(rankingStatus, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
            exchange.close()
        }
        server.start()
        val job = rule.createFreeStyleProject("points-${++number}")
        job.addProperty(GamiRecordJobProperty(enabled, "http://127.0.0.1:${server.address.port}",
            "urn:app:gamekins", "urn:project:demo", "urn:challenge:method").also { it.projectId = configuredProject })
        // Freestyle exposes the leaderboard through the original JobProperty actions.
        job.addProperty(GameJobProperty(job, true, true, false, false, 3, 1, 2, false, 50, "", false))
        val user = (rule.jenkins.securityRealm as hudson.security.HudsonPrivateSecurityRealm)
            .createAccount("participant-$number", "test-password")
        user.fullName = "Participant <em id='unsafe'>Unsafe</em>"
        if (email != null) user.addProperty(Mailer.UserProperty(email))
        val property = user.getProperty(GameUserProperty::class.java) ?: GameUserProperty().also { user.addProperty(it) }
        property.setParticipating(job.fullName, "---")
        repeat(8) {
            val challenge = BuildChallenge(Parameters(projectName = job.fullName))
            property.newChallenge(job.fullName, challenge)
            property.completeChallenge(job.fullName, challenge)
            property.seedHistoricalLocalScore(job.fullName, challenge.getScore())
        }
        user.save()
        return Fixture(job, user, property, requests)
    }

    fun query(fixture: Fixture, userId: String = fixture.user.id): JSONObject {
        val client = rule.createWebClient().withJavaScriptEnabled(false)
        val response = client.goTo(fixture.job.url + "leaderboard/gamiRecordPoints?userId=" + userId, "application/json")
        return JSONObject.fromObject(response.webResponse.contentAsString).getJSONObject("data")
    }

    fun ranking(fixture: Fixture): JSONObject {
        val response = rule.createWebClient().withJavaScriptEnabled(false)
            .goTo(fixture.job.url + "leaderboard/gamiRecordRanking", "application/json")
        return JSONObject.fromObject(response.webResponse.contentAsString).getJSONObject("data")
    }

    feature("External rewards are the only leaderboard presentation; legacy point endpoint is retained") {
        scenario("Page contains only project ranking and an unranked participant directory") {
            val f = fixture()
            val page = rule.createWebClient().withJavaScriptEnabled(false).goTo(f.job.url + "leaderboard")
            val table = page.querySelector<DomElement>("#gamirecord-ranking-table")
            val cell = page.querySelector<DomElement>(".gamirecord-points")
            (cell == null) shouldBe true
            table.textContent.contains("Project points") shouldBe true
            table.textContent.contains("Score") shouldBe false
            page.asXml().contains("GamiRecordPoints.js") shouldBe false
            page.asXml().contains("LeaderboardActionOnload.js") shouldBe false
            page.asXml().contains("Completed Achievements") shouldBe false
            page.querySelector<DomElement>("#project-participants").textContent.contains(f.user.fullName) shouldBe true
            page.querySelectorAll("#gamirecord-ranking-rows tr").size shouldBe 0
            page.asNormalizedText().contains("absence from this list does not mean zero points") shouldBe true
            (page.querySelector<DomElement>("#unsafe") == null) shouldBe true
            page.asXml().contains("participant@example.org") shouldBe false
            f.requests.get() shouldBe 0 // Rendering the page does not perform remote I/O.

            val result = query(f)
            result.getString("state") shouldBe "AVAILABLE"
            result.getString("text") shouldBe "4"
            result.toString().contains("participant@example.org") shouldBe false
            f.property.historicalLocalScore(f.job.fullName) shouldBe 8
            query(f).getString("text") shouldBe "4"
            f.requests.get() shouldBe 1
        }

        scenario("Disabled integration has an explicit ranking state and never restores local columns") {
            val f = fixture(enabled = false)
            val page = rule.createWebClient().withJavaScriptEnabled(false).goTo(f.job.url + "leaderboard")
            page.asXml().contains("GamiRecord points") shouldBe false
            page.asXml().contains("GamiRecord project ranking") shouldBe true
            page.asXml().contains("Completed Achievements") shouldBe false
            page.querySelector<DomElement>("#gamirecord-ranking-table").textContent.contains("Score") shouldBe false
            (page.querySelector<DomElement>(".gamirecord-points") == null) shouldBe true
            query(f).getString("state") shouldBe "DISABLED"
            ranking(f).getString("state") shouldBe "DISABLED"
            f.requests.get() shouldBe 0
            f.property.historicalLocalScore(f.job.fullName) shouldBe 8
        }
        scenario("Teams remain membership information without a computed team ranking") {
            val f = fixture()
            f.property.setParticipating(f.job.fullName, "<b id='unsafe-team'>Study team</b>")
            val page = rule.createWebClient().withJavaScriptEnabled(false).goTo(f.job.url + "leaderboard")
            page.querySelector<DomElement>("#project-participants").textContent.contains("Study team") shouldBe true
            (page.querySelector<DomElement>("#unsafe-team") == null) shouldBe true
            page.querySelectorAll("#main-panel table").size shouldBe 1
            f.property.historicalLocalScore(f.job.fullName) shouldBe 8
            f.requests.get() shouldBe 0
        }

        scenario("Missing email and invalid remote responses have explicit nonnumeric states") {
            val missing = fixture(email = "")
            query(missing).getString("state") shouldBe "MISSING_EMAIL"
            query(missing).getString("text") shouldBe "No email configured"
            missing.requests.get() shouldBe 0
            val invalid = fixture(body = "{\"unexpected\":true}")
            query(invalid).getString("state") shouldBe "UNAVAILABLE"
            query(invalid).getString("text") shouldBe "Unavailable"
            invalid.property.historicalLocalScore(invalid.job.fullName) shouldBe 8
        }

        scenario("Only participants can be queried and missing users are not created") {
            val f = fixture()
            User.getById("nonexistent-points-user", false) shouldBe null
            query(f, "nonexistent-points-user").getString("state") shouldBe "NOT_PARTICIPANT"
            User.getById("nonexistent-points-user", false) shouldBe null
            f.requests.get() shouldBe 0
        }

        scenario("Direct action access also enforces Job.READ before looking up external data") {
            val f = fixture()
            val blocked = (rule.jenkins.securityRealm as hudson.security.HudsonPrivateSecurityRealm)
                .createAccount("blocked-reader", "test-password")
            rule.jenkins.authorizationStrategy = MockAuthorizationStrategy()
                .grant(Jenkins.READ).everywhere().toEveryone()
                .grant(Item.READ).onItems(f.job).to("allowed-reader")
            try {
                ACL.as2(blocked.impersonate2()).use {
                    shouldThrow<AccessDeniedException> { LeaderboardAction(f.job).getParticipants() }
                    shouldThrow<AccessDeniedException> { LeaderboardAction(f.job).doGamiRecordPoints(f.user.id) }
                    shouldThrow<AccessDeniedException> { LeaderboardAction(f.job).doGamiRecordRanking() }
                }
                f.requests.get() shouldBe 0
            } finally {
                rule.jenkins.authorizationStrategy = hudson.security.AuthorizationStrategy.UNSECURED
            }
        }

        scenario("Project ranking is the only ranking without mailbox identifiers or internal score changes") {
            val f = fixture(configuredProject = projectId)
            val page = rule.createWebClient().withJavaScriptEnabled(false).goTo(f.job.url + "leaderboard")
            page.querySelector<DomElement>("table.bigtable").textContent.contains("Score") shouldBe false
            page.querySelector<DomElement>("#gamirecord-ranking-title").textContent shouldBe "GamiRecord project ranking"
            page.querySelector<DomElement>("#gamirecord-ranking-status").textContent.trim() shouldBe "Loading..."
            f.requests.get() shouldBe 0
            val result = ranking(f)
            result.getString("state") shouldBe "AVAILABLE"
            val entry = result.getJSONArray("entries").getJSONObject(0)
            entry.getInt("position") shouldBe 1
            entry.getString("name") shouldBe "<img id='unsafe-ranking'>"
            entry.getDouble("points") shouldBe 2.0
            entry.has("mbox") shouldBe false
            result.toString().contains("private@example.org") shouldBe false
            f.property.historicalLocalScore(f.job.fullName) shouldBe 8
            ranking(f).getString("state") shouldBe "AVAILABLE"
            f.requests.get() shouldBe 1
        }

        scenario("Ranking distinguishes missing configuration, disabled, empty, invalid and nonexistent projects") {
            val missing = fixture()
            ranking(missing).getString("state") shouldBe "MISSING_PROJECT"
            missing.requests.get() shouldBe 0
            val disabled = fixture(enabled = false, configuredProject = projectId)
            ranking(disabled).getString("state") shouldBe "DISABLED"
            disabled.requests.get() shouldBe 0
            val empty = fixture(configuredProject = projectId,
                ranking = """{"projectId":"$projectId","projectName":"Demo","leaderboard":[]}""")
            ranking(empty).getString("state") shouldBe "EMPTY"
            val invalid = fixture(configuredProject = projectId, ranking = "{}")
            ranking(invalid).getString("state") shouldBe "UNAVAILABLE"
            val nonexistent = fixture(configuredProject = projectId, rankingStatus = 404)
            ranking(nonexistent).getString("state") shouldBe "UNAVAILABLE"
        }
    }
})
