package org.gamekins.gamirecord

import com.cloudbees.hudson.plugins.folder.Folder
import hudson.model.FreeStyleProject
import hudson.model.Item
import hudson.security.ACL
import hudson.security.AuthorizationStrategy
import hudson.security.HudsonPrivateSecurityRealm
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FeatureSpec
import io.kotest.matchers.shouldBe
import jenkins.model.Jenkins
import org.gamekins.FolderLeaderboardAction
import org.gamekins.LeaderboardAction
import org.gamekins.property.GameJobProperty
import org.junit.runner.Description
import org.jvnet.hudson.test.JenkinsRule
import org.jvnet.hudson.test.MockAuthorizationStrategy
import org.springframework.security.access.AccessDeniedException

class GamiRecordFolderUiTest : FeatureSpec({
    val rule = object : JenkinsRule() {
        init { testDescription = Description.createTestDescription(GamiRecordFolderUiTest::class.java, "projectDirectory") }
    }
    beforeSpec {
        rule.before()
        rule.jenkins.securityRealm = HudsonPrivateSecurityRealm(false)
    }
    afterSpec { rule.after() }
    fun enableLeaderboard(job: FreeStyleProject) {
        job.addProperty(GameJobProperty(job, true, true, false, false, 3, 1, 2, false, 50, "", false))
    }

    feature("Folders navigate to project rankings without computing aggregate or team rewards") {
        scenario("Folder page lists nested readable project leaderboards and contains no score table") {
            val folder = rule.createProject(Folder::class.java, "rankings")
            folder.addAction(FolderLeaderboardAction(folder))
            val child = folder.createProject(FreeStyleProject::class.java, "project")
            enableLeaderboard(child)
            val nested = folder.createProject(Folder::class.java, "nested")
            val branch = nested.createProject(FreeStyleProject::class.java, "branch")
            enableLeaderboard(branch)
            folder.createProject(FreeStyleProject::class.java, "without-gamekins")
            val outside = rule.createFreeStyleProject("outside")
            enableLeaderboard(outside)
            FolderLeaderboardAction(folder).getProjects().map { it.fullName } shouldBe listOf(branch.fullName, child.fullName)
            val page = rule.createWebClient().withJavaScriptEnabled(false).goTo(folder.url + "leaderboard/")
            page.querySelectorAll("#project-rankings a").size shouldBe 2
            page.asXml().contains(child.url + "leaderboard/") shouldBe true
            page.asXml().contains(outside.url + "leaderboard/") shouldBe false
            page.querySelectorAll("#main-panel table").size shouldBe 0
            page.asNormalizedText().contains("rankings aggregated across projects are not available") shouldBe true
        }
        scenario("Directory honors both parent and child read permissions") {
            val folder = rule.createProject(Folder::class.java, "restricted-rankings")
            val visible = folder.createProject(FreeStyleProject::class.java, "visible")
            val hidden = folder.createProject(FreeStyleProject::class.java, "hidden")
            enableLeaderboard(visible)
            enableLeaderboard(hidden)
            val realm = rule.jenkins.securityRealm as HudsonPrivateSecurityRealm
            val viewer = realm.createAccount("directory-viewer", "fixture-password")
            val blocked = realm.createAccount("directory-blocked", "fixture-password")
            rule.jenkins.authorizationStrategy = MockAuthorizationStrategy()
                .grant(Jenkins.READ).everywhere().toEveryone()
                .grant(Item.READ).onItems(folder, visible).to("directory-viewer")
            try {
                ACL.as2(viewer.impersonate2()).use {
                    FolderLeaderboardAction(folder).getProjects().map { it.fullName } shouldBe listOf(visible.fullName)
                }
                ACL.as2(blocked.impersonate2()).use {
                    shouldThrow<AccessDeniedException> { FolderLeaderboardAction(folder).getProjects() }
                }
            } finally { rule.jenkins.authorizationStrategy = AuthorizationStrategy.UNSECURED }
        }
        scenario("Empty folders still explain the unavailable aggregate and offer no artificial ranking") {
            val folder = rule.createProject(Folder::class.java, "empty-rankings")
            folder.addAction(FolderLeaderboardAction(folder))
            val page = rule.createWebClient().withJavaScriptEnabled(false).goTo(folder.url + "leaderboard/")
            page.asNormalizedText().contains("No readable projects") shouldBe true
        }
    }
})
