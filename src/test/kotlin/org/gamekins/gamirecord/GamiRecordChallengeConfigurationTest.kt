package org.gamekins.gamirecord

import hudson.model.Descriptor.FormException
import hudson.model.FreeStyleProject
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FeatureSpec
import io.kotest.matchers.shouldBe
import net.sf.json.JSONObject
import org.junit.runner.Description
import org.junit.runners.model.Statement
import org.jvnet.hudson.test.JenkinsRule

class GamiRecordChallengeConfigurationTest : FeatureSpec({
    val descriptor = GamiRecordJobPropertyDescriptor()
    fun field(type: GamiRecordChallengeType) = type.name.lowercase().split('_')
        .mapIndexed { index, word -> if (index == 0) word else word.replaceFirstChar { it.uppercase() } }
        .joinToString("") + "ChallengeIri"
    fun form() = JSONObject.fromObject(mapOf("enabled" to true, "baseUrl" to "http://127.0.0.1:1",
        "applicationIri" to "urn:app:fixture", "projectIri" to "urn:project:fixture",
        "methodCoverageChallengeIri" to "urn:challenge:method"))
    val types = GamiRecordChallengeType.values().filter { it != GamiRecordChallengeType.METHOD_COVERAGE }
    feature("Explicit distinct Challenge registrations") {
        scenario("New fields are optional and never default to an environment or to Method Coverage") {
            val old = descriptor.newInstance(null, form())
            old.methodCoverageChallengeIri shouldBe "urn:challenge:method"
            for (type in types) old.challengeIri(type) shouldBe ""
        }
        scenario("All new fields accept trimmed absolute IRIs and reject incompatible identifiers on save") {
            for (type in types) {
                val data = form()
                data[field(type)] = " urn:challenge:${type.name.lowercase()} "
                descriptor.newInstance(null, data).challengeIri(type) shouldBe "urn:challenge:${type.name.lowercase()}"
                for (invalid in listOf("relative/path", "https://bad host", "https://user:password@example.org",
                    "urn:challenge:method", "urn:app:fixture", "urn:project:fixture", "https://github.com/RafaelaTieri/GamiRecord/xapi/activity-types/challenge")) {
                    data[field(type)] = invalid
                    shouldThrow<FormException> { descriptor.newInstance(null, data) }
                }
            }
        }
        scenario("Two types cannot share a Challenge IRI, even through direct form submissions") {
            for (first in types) for (second in types.filter { it != first }) {
                val data = form()
                data[field(first)] = "urn:challenge:shared"
                data[field(second)] = "urn:challenge:shared"
                shouldThrow<FormException> { descriptor.newInstance(null, data) }
            }
        }
        scenario("Real form edits survive Save, Apply and reopening with all six setter fields") {
            val rule = object : JenkinsRule() {
                override fun createWebClient(): WebClient = super.createWebClient().also {
                    it.options.isThrowExceptionOnScriptError = false
                }
            }
            rule.apply(object : Statement() {
                override fun evaluate() {
                    val job = rule.createFreeStyleProject("edited-config")
                    val oldData = form()
                    oldData["projectId"] = "12345678-1234-4234-8234-123456789abc"
                    job.addProperty(descriptor.newInstance(null, oldData))
                    val client = rule.createWebClient()
                    val prefix = "descriptorByName/org.gamekins.gamirecord.GamiRecordJobProperty/"
                    for (type in types) {
                        val suffix = field(type).replaceFirstChar { it.uppercase() }
                        GamiRecordJobProperty::class.java.getMethod("set$suffix", String::class.java)
                            .isAnnotationPresent(org.kohsuke.stapler.DataBoundSetter::class.java) shouldBe true
                        client.goTo(prefix + "check$suffix?value=urn:fixture:probe").webResponse.statusCode shouldBe 200
                    }
                    fun assertStored(prefixValue: String) {
                        val actual = job.getProperty(GamiRecordJobProperty::class.java)
                        for (type in types) actual.challengeIri(type) shouldBe "$prefixValue:${type.name.lowercase()}"
                        actual.methodCoverageChallengeIri shouldBe "urn:challenge:method"
                        actual.applicationIri shouldBe "urn:app:fixture"
                        actual.projectIri shouldBe "urn:project:fixture"
                        actual.projectId shouldBe "12345678-1234-4234-8234-123456789abc"
                    }
                    var page = client.goTo(job.url + "configure")
                    var configForm = page.getFormByName("config")
                    for (type in types) {
                        val input = configForm.getInputByName<org.htmlunit.html.HtmlTextInput>("_.${field(type)}")
                        input.valueAttribute shouldBe ""
                        input.valueAttribute = "urn:saved:${type.name.lowercase()}"
                    }
                    rule.submit(configForm)
                    assertStored("urn:saved")
                    page = client.goTo(job.url + "configure")
                    configForm = page.getFormByName("config")
                    for (type in types) {
                        val input = configForm.getInputByName<org.htmlunit.html.HtmlTextInput>("_.${field(type)}")
                        input.valueAttribute shouldBe "urn:saved:${type.name.lowercase()}"
                        input.valueAttribute = "urn:applied:${type.name.lowercase()}"
                    }
                    configForm.getButtonByName("Apply").click<org.htmlunit.Page>()
                    client.waitForBackgroundJavaScript(1000)
                    assertStored("urn:applied")
                    rule.configRoundtrip(job)
                    assertStored("urn:applied")
                    job.save()
                    job.doReload()
                    assertStored("urn:applied")
                    val reopened = client.goTo(job.url + "configure").getFormByName("config")
                    for (type in types) reopened.getInputByName<org.htmlunit.html.HtmlTextInput>("_.${field(type)}")
                        .valueAttribute shouldBe "urn:applied:${type.name.lowercase()}"
                }
            }, Description.createTestDescription(GamiRecordChallengeConfigurationTest::class.java, "editedRoundtrip")).evaluate()
        }
        scenario("Jelly binding and job reload preserve every mapping while old XML remains compatible") {
            val rule = object : JenkinsRule() {
                override fun createWebClient(): WebClient = super.createWebClient().also {
                    it.options.isThrowExceptionOnScriptError = false
                }
            }
            rule.apply(object : Statement() {
                override fun evaluate() {
                    val job = rule.createFreeStyleProject("typed-config")
                    val data = form()
                    for (type in types) data[field(type)] = "urn:challenge:${type.name.lowercase()}"
                    data["projectId"] = "12345678-1234-4234-8234-123456789abc"
                    val configuration = descriptor.newInstance(null, data)
                    fun assertValues(actual: GamiRecordJobProperty) {
                        actual.enabled shouldBe true
                        actual.baseUrl shouldBe "http://127.0.0.1:1"
                        actual.applicationIri shouldBe "urn:app:fixture"
                        actual.projectIri shouldBe "urn:project:fixture"
                        actual.projectId shouldBe "12345678-1234-4234-8234-123456789abc"
                        actual.methodCoverageChallengeIri shouldBe "urn:challenge:method"
                        for (type in types) actual.challengeIri(type) shouldBe "urn:challenge:${type.name.lowercase()}"
                    }
                    fun assertForm() {
                        val page = rule.createWebClient().withJavaScriptEnabled(false).goTo(job.url + "configure")
                        val form = page.getFormByName("config")
                        for (type in types) {
                            form.getInputByName<org.htmlunit.html.HtmlTextInput>("_.${field(type)}").valueAttribute shouldBe
                                "urn:challenge:${type.name.lowercase()}"
                        }
                    }
                    job.addProperty(configuration)
                    job.save()
                    assertValues(job.getProperty(GamiRecordJobProperty::class.java))
                    for (type in types) job.configFile.asString().contains("<${field(type)}>urn:challenge:${type.name.lowercase()}</${field(type)}>") shouldBe true
                    assertForm()
                    rule.configRoundtrip(job)
                    assertValues(job.getProperty(GamiRecordJobProperty::class.java))
                    assertForm()
                    val restored = job.configFile.read() as FreeStyleProject
                    rule.assertEqualDataBoundBeans(configuration, restored.getProperty(GamiRecordJobProperty::class.java))
                    assertValues(restored.getProperty(GamiRecordJobProperty::class.java))
                    job.doReload()
                    assertValues(job.getProperty(GamiRecordJobProperty::class.java))
                    assertForm()
                    var oldXml = job.configFile.asString()
                    for (type in types) oldXml = oldXml.replace(Regex("<${field(type)}>[^<]*</${field(type)}>"), "")
                    val old = hudson.model.Items.XSTREAM.fromXML(oldXml) as FreeStyleProject
                    for (type in types) old.getProperty(GamiRecordJobProperty::class.java).challengeIri(type) shouldBe ""
                    old.getProperty(GamiRecordJobProperty::class.java).methodCoverageChallengeIri shouldBe "urn:challenge:method"
                }
            }, Description.createTestDescription(GamiRecordChallengeConfigurationTest::class.java, "mappingRoundtrip")).evaluate()
        }
    }
})
