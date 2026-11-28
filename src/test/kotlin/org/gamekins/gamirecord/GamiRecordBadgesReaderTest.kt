package org.gamekins.gamirecord

import hudson.model.Job
import hudson.model.User
import hudson.tasks.Mailer
import io.kotest.core.spec.style.FeatureSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong

class GamiRecordBadgesReaderTest : FeatureSpec({
    fun settings(project: String = "urn:project:first", app: String = "urn:app:demo", enabled: Boolean = true,
        url: String = "http://localhost:3000") = GamiRecordJobProperty(enabled, url, app, project, "urn:challenge:method")
    fun job(configuration: GamiRecordJobProperty? = settings()): Job<*, *> = mockk<Job<*, *>>().also {
        every { it.getProperty(GamiRecordJobProperty::class.java) } returns configuration
    }
    fun user(email: String? = " participant+tag@example.org ", explicit: Boolean = true): User = mockk<User>().also { user ->
        val mail = email?.let { mockk<Mailer.UserProperty>().also { mail ->
            every { mail.address } returns email
            every { mail.hasExplicitlyConfiguredAddress() } returns explicit
        } }
        every { user.getProperty(Mailer.UserProperty::class.java) } returns mail
    }
    fun badge(project: String? = "urn:project:first", app: String? = "urn:app:demo") =
        GamiRecordClient.EarnedBadge("urn:badge:earned", "First", null, null, "statement", project, app)

    feature("Job and actor scoped external badges") {
        scenario("Disabled or missing configuration does not look up identities or make requests") {
            val reader = GamiRecordBadgesReader(clientFactory = { error("Unexpected request") })
            reader.read(job(null), mockk()).state shouldBe GamiRecordBadgesReader.State.DISABLED
            reader.read(job(settings(enabled = false)), mockk()).state shouldBe GamiRecordBadgesReader.State.DISABLED
            val corrupt = settings()
            GamiRecordJobProperty::class.java.getDeclaredField("projectIri").also { it.isAccessible = true; it.set(corrupt, "") }
            reader.read(job(corrupt), mockk()).state shouldBe GamiRecordBadgesReader.State.MISSING_CONFIGURATION
        }
        scenario("Absent, inferred, blank or invalid email is an explicit unavailable identity state") {
            val reader = GamiRecordBadgesReader(clientFactory = { error("Unexpected request") })
            for (user in listOf(user(null), user(""), user("  "), user("invalid"), user(explicit = false))) {
                reader.read(job(), user).state shouldBe GamiRecordBadgesReader.State.MISSING_EMAIL
            }
        }
        scenario("Only exact project and application matches are displayed, excluding unscoped history") {
            val client = mockk<GamiRecordClient>()
            every { client.getEarnedBadges("mailto:participant+tag@example.org") } returns listOf(
                badge(), badge("urn:project:other"), badge(app = "urn:app:other"), badge(null), badge(app = null))
            val result = GamiRecordBadgesReader(clientFactory = { client }).read(job(), user())
            result.state shouldBe GamiRecordBadgesReader.State.AVAILABLE
            result.badges shouldBe listOf(badge())
        }
        scenario("No matching badges is distinct from a failed query") {
            val client = mockk<GamiRecordClient>()
            every { client.getEarnedBadges(any()) } returns listOf(badge("urn:project:other"))
            GamiRecordBadgesReader(clientFactory = { client }).read(job(), user()).state shouldBe GamiRecordBadgesReader.State.EMPTY
            every { client.getEarnedBadges(any()) } throws IOException("private diagnostics")
            GamiRecordBadgesReader(clientFactory = { client }).read(job(), user()).state shouldBe GamiRecordBadgesReader.State.UNAVAILABLE
        }
        scenario("Cache keys include API, actor, project and application") {
            val client = mockk<GamiRecordClient>()
            every { client.getEarnedBadges(any()) } returns listOf(badge(), badge("urn:project:other"))
            val reader = GamiRecordBadgesReader(clientFactory = { client })
            repeat(2) { reader.read(job(), user()).badges shouldBe listOf(badge()) }
            reader.read(job(settings(project = "urn:project:other")), user()).badges shouldBe listOf(badge("urn:project:other"))
            reader.read(job(settings(app = "urn:app:other")), user()).state shouldBe GamiRecordBadgesReader.State.EMPTY
            reader.read(job(settings(url = "http://localhost:3001")), user())
            reader.read(job(), user("other@example.org"))
            verify(exactly = 5) { client.getEarnedBadges(any()) }
        }
        scenario("Failures are cached briefly and an expired success is not shown during an outage") {
            val client = mockk<GamiRecordClient>()
            val now = AtomicLong(0)
            every { client.getEarnedBadges(any()) } returns listOf(badge())
            val reader = GamiRecordBadgesReader(clientFactory = { client }, clock = { now.get() })
            reader.read(job(), user()).state shouldBe GamiRecordBadgesReader.State.AVAILABLE
            every { client.getEarnedBadges(any()) } throws IOException("offline")
            now.addAndGet(GamiRecordBadgesReader.CACHE_MILLIS + 1)
            repeat(2) { reader.read(job(), user()).state shouldBe GamiRecordBadgesReader.State.UNAVAILABLE }
            verify(exactly = 2) { client.getEarnedBadges(any()) }
            every { client.getEarnedBadges(any()) } returns emptyList()
            now.addAndGet(GamiRecordBadgesReader.CACHE_MILLIS + 1)
            reader.read(job(), user()).state shouldBe GamiRecordBadgesReader.State.EMPTY
        }
        scenario("Interruption preserves cancellation") {
            val client = mockk<GamiRecordClient>()
            every { client.getEarnedBadges(any()) } throws InterruptedException()
            try {
                GamiRecordBadgesReader(clientFactory = { client }).read(job(), user()).state shouldBe GamiRecordBadgesReader.State.UNAVAILABLE
                Thread.currentThread().isInterrupted shouldBe true
            } finally { Thread.interrupted() }
        }
    }
})
