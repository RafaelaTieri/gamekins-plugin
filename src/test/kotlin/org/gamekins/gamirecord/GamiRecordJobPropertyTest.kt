package org.gamekins.gamirecord

import hudson.model.Descriptor.FormException
import hudson.model.FreeStyleProject
import hudson.util.FormValidation
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FeatureSpec
import io.kotest.matchers.shouldBe
import net.sf.json.JSONObject
import org.junit.runner.Description
import org.junit.runners.model.Statement
import org.jvnet.hudson.test.JenkinsRule

class GamiRecordJobPropertyTest : FeatureSpec({
    val baseUrl = "http://localhost:3000/api"
    val applicationIri = "https://example.org/applications/gamekins"
    val projectIri = "https://example.org/projects/demo"
    val challengeIri = "https://example.org/challenges/method-coverage"
    val descriptor = GamiRecordJobPropertyDescriptor()

    fun form(enabled: Boolean = true): JSONObject = JSONObject.fromObject(mapOf(
        "enabled" to enabled,
        "baseUrl" to baseUrl,
        "applicationIri" to applicationIri,
        "projectIri" to projectIri,
        "methodCoverageChallengeIri" to challengeIri
    ))

    feature("Per-job GamiRecord settings") {
        scenario("Defaults are disabled with no environment-specific values") {
            val configuration = GamiRecordJobProperty()
            configuration.enabled shouldBe false
            configuration.baseUrl shouldBe ""
            configuration.applicationIri shouldBe ""
            configuration.projectIri shouldBe ""
            configuration.methodCoverageChallengeIri shouldBe ""
            configuration.projectId shouldBe null
            descriptor.newInstance(null, JSONObject()).enabled shouldBe false
        }

        scenario("Disabling allows missing required values") {
            for (field in listOf("baseUrl", "applicationIri", "projectIri", "methodCoverageChallengeIri")) {
                val data = form(false)
                data[field] = ""
                descriptor.newInstance(null, data).enabled shouldBe false
            }
            descriptor.doCheckBaseUrl(null, false).kind shouldBe FormValidation.Kind.OK
            descriptor.doCheckApplicationIri(null, false).kind shouldBe FormValidation.Kind.OK
        }

        scenario("Every field is required on save when enabled") {
            for (field in listOf("baseUrl", "applicationIri", "projectIri", "methodCoverageChallengeIri")) {
                for (value in listOf("", "  ", "relative/path", "https://bad host")) {
                    val data = form()
                    data[field] = value
                    shouldThrow<FormException> { descriptor.newInstance(null, data) }
                }
            }
            shouldThrow<IllegalArgumentException> { GamiRecordJobProperty(enabled = true) }
        }

        scenario("Base URL accepts HTTP(S) API prefixes and rejects incompatible URLs") {
            for (value in listOf(baseUrl, "https://gamirecord.example.org", "https://gamirecord.example.org/v1/")) {
                descriptor.doCheckBaseUrl(value, true).kind shouldBe FormValidation.Kind.OK
            }
            for (value in listOf("ftp://example.org", "https:example.org", "https://example.org?key=secret",
                "https://example.org#fragment", "http://localhost:99999")) {
                descriptor.doCheckBaseUrl(value, true).kind shouldBe FormValidation.Kind.ERROR
                val data = form()
                data["baseUrl"] = value
                shouldThrow<FormException> { descriptor.newInstance(null, data) }
            }
        }

        scenario("Credentials in URLs are rejected even when disabled") {
            for (enabled in listOf(false, true)) {
                for (field in listOf("baseUrl", "applicationIri", "projectIri", "methodCoverageChallengeIri")) {
                    val data = form(enabled)
                    data[field] = "https://user:password@example.org/api"
                    shouldThrow<FormException> { descriptor.newInstance(null, data) }
                }
            }
        }

        scenario("UI validation agrees with server validation and accepts absolute IRIs") {
            for (check in listOf(descriptor::doCheckApplicationIri, descriptor::doCheckProjectIri,
                descriptor::doCheckMethodCoverageChallengeIri)) {
                check(null, true).kind shouldBe FormValidation.Kind.ERROR
                check("relative/path", true).kind shouldBe FormValidation.Kind.ERROR
                check("https://example.org/atividade/integração", true).kind shouldBe FormValidation.Kind.OK
                check("urn:gamekins:project:demo", true).kind shouldBe FormValidation.Kind.OK
            }
        }

        scenario("Values are trimmed and compatible with the existing client and mapper") {
            val configuration = GamiRecordJobProperty(true, " $baseUrl ", " $applicationIri ",
                " $projectIri ", " $challengeIri ")
            configuration.baseUrl shouldBe baseUrl
            configuration.applicationIri shouldBe applicationIri
            configuration.projectIri shouldBe projectIri
            configuration.methodCoverageChallengeIri shouldBe challengeIri
            GamiRecordClient(configuration.baseUrl)
            XApiStatementMapper(configuration.applicationIri, configuration.projectIri,
                configuration.methodCoverageChallengeIri)
        }

        scenario("Project UUID is optional, normalized and validated independently from its IRI") {
            descriptor.newInstance(null, form()).projectId shouldBe null
            descriptor.doCheckProjectId(null).kind shouldBe FormValidation.Kind.OK
            val data = form()
            data["projectId"] = " 12345678-1234-4234-8234-123456789ABC "
            descriptor.newInstance(null, data).projectId shouldBe "12345678-1234-4234-8234-123456789abc"
            for (invalid in listOf(projectIri, "../other", "1-1-1-1-1", "invalid")) {
                descriptor.doCheckProjectId(invalid).kind shouldBe FormValidation.Kind.ERROR
                data["projectId"] = invalid
                shouldThrow<FormException> { descriptor.newInstance(null, data) }
            }
        }

        scenario("Jenkins renders and binds the form and reloads settings from job XML") {
            val rule = object : JenkinsRule() {
                override fun createWebClient(): WebClient = super.createWebClient().also {
                    // Existing Gamekins job UI loads Bootstrap's no-prototype.js, which throws
                    // in HtmlUnit. Keep JavaScript/form binding active, but tolerate that error.
                    it.options.isThrowExceptionOnScriptError = false
                }
            }
            rule.apply(object : Statement() {
                override fun evaluate() {
                    val job = rule.createFreeStyleProject("gamirecord-config")
                    job.getProperty(GamiRecordJobProperty::class.java) shouldBe null

                    // Existing jobs render the new section with disabled defaults.
                    rule.configRoundtrip(job)
                    job.getProperty(GamiRecordJobProperty::class.java).enabled shouldBe false

                    val configuration = GamiRecordJobProperty(true, baseUrl, applicationIri, projectIri, challengeIri)
                    configuration.projectId = "12345678-1234-4234-8234-123456789abc"
                    job.addProperty(configuration)
                    rule.configRoundtrip(job)
                    rule.assertEqualDataBoundBeans(configuration, job.getProperty(GamiRecordJobProperty::class.java))

                    // Read the persisted file using Jenkins' XStream, as on controller startup.
                    val restored = job.configFile.read() as FreeStyleProject
                    rule.assertEqualDataBoundBeans(configuration, restored.getProperty(GamiRecordJobProperty::class.java))

                    // Simulate existing config.xml files saved before the optional field existed.
                    val oldXml = job.configFile.asString().replace(Regex("<projectId>[^<]*</projectId>"), "")
                    val legacy = hudson.model.Items.XSTREAM.fromXML(oldXml) as FreeStyleProject
                    legacy.getProperty(GamiRecordJobProperty::class.java).projectId shouldBe null
                    legacy.getProperty(GamiRecordJobProperty::class.java).enabled shouldBe true

                    val disabled = GamiRecordJobProperty(false, baseUrl, applicationIri, projectIri, challengeIri)
                    job.removeProperty(GamiRecordJobProperty::class.java)
                    job.addProperty(disabled)
                    rule.configRoundtrip(job)
                    val restoredDisabled = job.configFile.read() as FreeStyleProject
                    rule.assertEqualDataBoundBeans(disabled, restoredDisabled.getProperty(GamiRecordJobProperty::class.java))
                }
            }, Description.createTestDescription(GamiRecordJobPropertyTest::class.java, "configurationRoundtrip"))
                .evaluate()
        }
    }
})
