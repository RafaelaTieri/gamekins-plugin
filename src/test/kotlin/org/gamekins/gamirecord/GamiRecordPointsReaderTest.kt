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
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

class GamiRecordPointsReaderTest : FeatureSpec({
    fun configuration(url: String = "http://localhost:3000", enabled: Boolean = true) =
        GamiRecordJobProperty(enabled, url, "urn:app:gamekins", "urn:project:demo", "urn:challenge:method")
    fun job(settings: GamiRecordJobProperty? = configuration()): Job<*, *> = mockk<Job<*, *>>().also {
        every { it.getProperty(GamiRecordJobProperty::class.java) } returns settings
    }
    fun user(email: String? = " participant+tag@example.org "): User = mockk<User>().also { user ->
        val property = email?.let { address -> mockk<Mailer.UserProperty>().also {
            every { it.address } returns address
            every { it.hasExplicitlyConfiguredAddress() } returns address.isNotBlank()
        } }
        every { user.getProperty(Mailer.UserProperty::class.java) } returns property
    }

    feature("GamiRecord UI states and short-lived cache") {
        scenario("Successful reads use the same trimmed mbox as statement mapping") {
            val client = mockk<GamiRecordClient>()
            every { client.getAccumulatedPoints("mailto:participant+tag@example.org") } returns 4.0
            val result = GamiRecordPointsReader(clientFactory = { client }).read(job(), user())
            result.state shouldBe GamiRecordPointsReader.State.AVAILABLE
            result.points shouldBe 4.0
            result.text shouldBe "4"
        }

        scenario("Disabled and absent configurations do not inspect the user or create a client") {
            val reader = GamiRecordPointsReader(clientFactory = { error("No client expected") })
            for (job in listOf(job(configuration(enabled = false)), job(null))) {
                reader.read(job, mockk<User>()).state shouldBe GamiRecordPointsReader.State.DISABLED
            }
        }

        scenario("Missing property, empty and blank email are explicit nonnumeric states") {
            val reader = GamiRecordPointsReader(clientFactory = { error("No client expected") })
            for (email in listOf(null, "", "  ")) {
                val result = reader.read(job(), user(email))
                result.state shouldBe GamiRecordPointsReader.State.MISSING_EMAIL
                result.points shouldBe null
                result.text shouldBe "No email configured"
            }
        }

        scenario("An inferred Mailer fallback is not treated as a configured participant email") {
            val user = mockk<User>()
            val mail = mockk<Mailer.UserProperty>()
            every { user.getProperty(Mailer.UserProperty::class.java) } returns mail
            every { mail.address } returns "inferred@example.org"
            every { mail.hasExplicitlyConfiguredAddress() } returns false
            GamiRecordPointsReader(clientFactory = { error("No client expected") }).read(job(), user).state shouldBe
                    GamiRecordPointsReader.State.MISSING_EMAIL
        }

        scenario("Unavailable service is cached briefly and is never presented as zero") {
            val now = AtomicLong(0)
            val client = mockk<GamiRecordClient>()
            every { client.getAccumulatedPoints(any()) } throws IOException("private details")
            val reader = GamiRecordPointsReader(clientFactory = { client }, clock = { now.get() })
            val job = job()
            val user = user()
            repeat(2) {
                val result = reader.read(job, user)
                result.state shouldBe GamiRecordPointsReader.State.UNAVAILABLE
                result.points shouldBe null
                result.text shouldBe "Unavailable"
            }
            verify(exactly = 1) { client.getAccumulatedPoints(any()) }
            now.addAndGet(GamiRecordPointsReader.CACHE_MILLIS + 1)
            every { client.getAccumulatedPoints(any()) } returns 0.0
            reader.read(job, user).text shouldBe "0"
            verify(exactly = 2) { client.getAccumulatedPoints(any()) }
        }

        scenario("An expired successful value is not displayed as a current value during an outage") {
            val now = AtomicLong(0)
            val client = mockk<GamiRecordClient>()
            every { client.getAccumulatedPoints(any()) } returns 4.0
            val reader = GamiRecordPointsReader(clientFactory = { client }, clock = { now.get() })
            val job = job()
            val user = user()
            reader.read(job, user).points shouldBe 4.0
            every { client.getAccumulatedPoints(any()) } throws IOException("unavailable")
            now.addAndGet(GamiRecordPointsReader.CACHE_MILLIS + 1)
            reader.read(job, user).state shouldBe GamiRecordPointsReader.State.UNAVAILABLE
            reader.read(job, user).points shouldBe null
        }

        scenario("Cache identity uses endpoint and mbox and changes when the profile email changes") {
            val client = mockk<GamiRecordClient>()
            every { client.getAccumulatedPoints(any()) } returns 4.0
            val reader = GamiRecordPointsReader(clientFactory = { client })
            reader.read(job(configuration("http://localhost:3000/")), user("a@example.org"))
            reader.read(job(), user("a@example.org"))
            verify(exactly = 1) { client.getAccumulatedPoints("mailto:a@example.org") }
            reader.read(job(configuration("http://localhost:3001")), user("a@example.org"))
            reader.read(job(), user("b@example.org"))
            verify(exactly = 3) { client.getAccumulatedPoints(any()) }
        }

        scenario("Concurrent requests for the same actor share one remote call") {
            val client = mockk<GamiRecordClient>()
            val entered = CountDownLatch(1)
            val release = CountDownLatch(1)
            every { client.getAccumulatedPoints(any()) } answers {
                entered.countDown()
                release.await(10, TimeUnit.SECONDS) shouldBe true
                4.0
            }
            val reader = GamiRecordPointsReader(clientFactory = { client })
            val job = job()
            val user = user()
            val executor = Executors.newFixedThreadPool(2)
            try {
                val first = executor.submit(Callable { reader.read(job, user) })
                entered.await(5, TimeUnit.SECONDS) shouldBe true
                val second = executor.submit(Callable { reader.read(job, user) })
                release.countDown()
                first.get(10, TimeUnit.SECONDS).points shouldBe 4.0
                second.get(10, TimeUnit.SECONDS).points shouldBe 4.0
                verify(exactly = 1) { client.getAccumulatedPoints(any()) }
            } finally {
                release.countDown()
                executor.shutdownNow()
            }
        }

        scenario("Interrupted reads preserve cancellation without caching a success") {
            val client = mockk<GamiRecordClient>()
            every { client.getAccumulatedPoints(any()) } throws InterruptedException("cancelled")
            try {
                GamiRecordPointsReader(clientFactory = { client }).read(job(), user()).state shouldBe GamiRecordPointsReader.State.UNAVAILABLE
                Thread.currentThread().isInterrupted shouldBe true
            } finally {
                Thread.interrupted()
            }
        }
    }
})
