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
import org.gamekins.GameUserProperty
import org.htmlunit.html.DomElement
import org.junit.runner.Description
import org.jvnet.hudson.test.JenkinsRule
import org.jvnet.hudson.test.MockAuthorizationStrategy
import org.springframework.security.access.AccessDeniedException
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class GamiRecordBadgesUiTest : FeatureSpec({
    val rule = object : JenkinsRule() {
        init { testDescription = Description.createTestDescription(GamiRecordBadgesUiTest::class.java, "externalBadgesUi") }
    }
    val servers = mutableListOf<HttpServer>()
    var number = 0
    val badge = """{"badgeIri":"urn:badge:first","statementId":"statement","name":"<img src=x onerror=alert(1)>","description":"<script>unsafe</script>","projectIri":"urn:project:demo","applicationIri":"urn:app:demo"}"""
    data class Fixture(val job: FreeStyleProject, val user: User, val property: GameUserProperty,
                       val requests: AtomicInteger, val requestedActor: AtomicReference<String?>)
    beforeSpec {
        rule.before()
        rule.jenkins.securityRealm = hudson.security.HudsonPrivateSecurityRealm(false)
    }
    afterSpec { servers.forEach { it.stop(0) }; rule.after() }
    fun fixture(enabled: Boolean = true, rows: String = badge, email: String = "participant@example.org",
                responseMbox: String = "mailto:$email", status: Int = 200): Fixture {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).also { servers.add(it) }
        val requests = AtomicInteger()
        val requestedActor = AtomicReference<String?>()
        server.createContext("/badges/earned") { exchange ->
            requests.incrementAndGet()
            requestedActor.set(java.net.URLDecoder.decode(exchange.requestURI.rawQuery.removePrefix("mbox="), Charsets.UTF_8))
            val body = """{"mbox":"$responseMbox","total":${if(rows.isEmpty()) 0 else 1},"badges":[$rows]}"""
            val bytes = body.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
            exchange.close()
        }
        server.start()
        val job = rule.createFreeStyleProject("badges ${++number}")
        job.addProperty(GamiRecordJobProperty(enabled, "http://127.0.0.1:${server.address.port}",
            "urn:app:demo", "urn:project:demo", "urn:challenge:method"))
        val user = (rule.jenkins.securityRealm as hudson.security.HudsonPrivateSecurityRealm)
            .createAccount("badges-participant-$number", "test-password")
        user.addProperty(Mailer.UserProperty(email))
        val property = user.getProperty(GameUserProperty::class.java) ?: GameUserProperty().also { user.addProperty(it) }
        property.setParticipating(job.fullName, "---")
        user.save()
        return Fixture(job, user, property, requests, requestedActor)
    }
    fun query(f: Fixture, project: String = f.job.fullName): JSONObject {
        val response = rule.createWebClient().withJavaScriptEnabled(false).goTo(
            f.user.url + "/achievements/gamiRecordBadges?projectName=" + java.net.URLEncoder.encode(project, Charsets.UTF_8),
            "application/json")
        return JSONObject.fromObject(response.webResponse.contentAsString).getJSONObject("data")
    }
    feature("External badges on the existing participant Achievements page") {
        scenario("Profile presents only GamiRecord badges and leaves local achievement data unchanged") {
            val f = fixture()
            val before = f.property.getTotalCompletedAchievementCount(f.job.fullName)
            val originalBadges = f.property.getBadgeAchievements(f.job.fullName).toList()
            val page = rule.createWebClient().withJavaScriptEnabled(false).goTo(f.user.url + "/achievements/")
            for (id in listOf("badgeAchievements", "progressAchievements", "completedAchievements", "unsolvedAchievements")) {
                (page.querySelector<DomElement>("#$id") == null) shouldBe true
            }
            page.querySelector<DomElement>("#gamirecord-badges-title").textContent shouldBe "GamiRecord badges"
            page.querySelector<DomElement>("#gamirecord-badges").getAttribute("data-query-url")
                .endsWith(f.user.url + "/achievements/gamiRecordBadges") shouldBe true
            f.requests.get() shouldBe 0
            page.querySelector<DomElement>("#projects").textContent.contains(f.job.fullName) shouldBe true
            page.asXml().contains("Original Gamekins achievements") shouldBe false
            val result = query(f)
            result.getString("state") shouldBe "AVAILABLE"
            result.getJSONArray("badges").getJSONObject(0).getString("name") shouldBe "<img src=x onerror=alert(1)>"
            result.toString().contains("participant@example.org") shouldBe false
            result.toString().contains("statementId") shouldBe false
            f.property.getTotalCompletedAchievementCount(f.job.fullName) shouldBe before
            f.property.getBadgeAchievements(f.job.fullName).toList() shouldBe originalBadges
            query(f).getString("state") shouldBe "AVAILABLE"
            f.requests.get() shouldBe 1
        }
        scenario("Disabled integrations keep the selector and external status without local fallback") {
            val f = fixture(enabled = false)
            val page = rule.createWebClient().withJavaScriptEnabled(false).goTo(f.user.url + "/achievements/")
            (page.querySelector<DomElement>("#gamirecord-badges") != null) shouldBe true
            page.querySelector<DomElement>("#projects").textContent.contains(f.job.fullName) shouldBe true
            (page.querySelector<DomElement>("#completedAchievements") == null) shouldBe true
            query(f).getString("state") shouldBe "DISABLED"
            f.requests.get() shouldBe 0
        }
        scenario("A profile without participating projects has an explicit empty selector and no local rewards") {
            val f = fixture()
            f.property.removeParticipation(f.job.fullName)
            val page = rule.createWebClient().withJavaScriptEnabled(false).goTo(f.user.url + "/achievements/")
            page.querySelectorAll("#projects option").size shouldBe 0
            (page.querySelector<DomElement>("#no-badge-projects") != null) shouldBe true
            (page.querySelector<DomElement>("#badgeAchievements") == null) shouldBe true
            f.requests.get() shouldBe 0
        }
        scenario("Empty, missing email, missing job and unrelated participation are distinct") {
            query(fixture(rows = "")).getString("state") shouldBe "EMPTY"
            val missing = fixture(email = "")
            query(missing).getString("state") shouldBe "MISSING_EMAIL"
            missing.requests.get() shouldBe 0
            query(missing, "missing-job").getString("state") shouldBe "MISSING_CONFIGURATION"
            val other = rule.createFreeStyleProject("not-participating")
            query(missing, other.fullName).getString("state") shouldBe "NOT_PARTICIPANT"
        }
        scenario("Profile queries its own actor and rejects mismatched actors and badge contexts") {
            val owner = fixture(email = "profile-owner@example.org")
            query(owner).getString("state") shouldBe "AVAILABLE"
            owner.requestedActor.get() shouldBe "mailto:profile-owner@example.org"
            query(fixture(responseMbox = "mailto:someone-else@example.org")).getString("state") shouldBe "UNAVAILABLE"
            query(fixture(rows = badge.replace("urn:project:demo", "urn:project:other"))).getString("state") shouldBe "EMPTY"
            query(fixture(rows = badge.replace("urn:app:demo", "urn:app:other"))).getString("state") shouldBe "EMPTY"
        }
        scenario("Communication failure and incomplete configuration have no local achievement fallback") {
            val offline = fixture(status = 503)
            query(offline).getString("state") shouldBe "UNAVAILABLE"
            val incomplete = fixture()
            GamiRecordJobProperty::class.java.getDeclaredField("applicationIri").also {
                it.isAccessible = true
                it.set(incomplete.job.getProperty(GamiRecordJobProperty::class.java), "")
            }
            query(incomplete).getString("state") shouldBe "MISSING_CONFIGURATION"
            incomplete.requests.get() shouldBe 0
            val page = rule.createWebClient().withJavaScriptEnabled(false).goTo(offline.user.url + "/achievements/")
            (page.querySelector<DomElement>("#completedAchievements") == null) shouldBe true
        }
        scenario("Job read permission applies to profile metadata and direct badge queries") {
            val f = fixture()
            val blocked = (rule.jenkins.securityRealm as hudson.security.HudsonPrivateSecurityRealm)
                .createAccount("blocked-badges-reader", "test-password")
            rule.jenkins.authorizationStrategy = MockAuthorizationStrategy()
                .grant(Jenkins.READ).everywhere().toEveryone()
                .grant(Item.DISCOVER).onItems(f.job).toEveryone()
                .grant(Item.READ).onItems(f.job).to("allowed-reader")
            try {
                ACL.as2(blocked.impersonate2()).use {
                    f.property.getGamiRecordBadgeProjects() shouldBe emptyList()
                    f.property.getGamiRecordParticipantProjects() shouldBe emptyList()
                    shouldThrow<AccessDeniedException> { f.property.doGamiRecordBadges(f.job.fullName) }
                }
                f.requests.get() shouldBe 0
            } finally { rule.jenkins.authorizationStrategy = hudson.security.AuthorizationStrategy.UNSECURED }
        }
    }
})
