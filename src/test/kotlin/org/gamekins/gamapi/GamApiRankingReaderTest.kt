package org.gamekins.gamapi

import hudson.model.Job
import io.kotest.core.spec.style.FeatureSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong

class GamApiRankingReaderTest : FeatureSpec({
    val first = "12345678-1234-4234-8234-123456789abc"
    val second = "87654321-1234-4234-8234-123456789abc"
    fun configuration(id: String? = first, enabled: Boolean = true, url: String = "http://localhost:3000") =
        GamApiJobProperty(enabled, url, "urn:app:demo", "urn:project:demo", "urn:challenge:method").also { it.projectId = id }
    fun job(configuration: GamApiJobProperty?): Job<*, *> = mockk<Job<*, *>>().also {
        every { it.getProperty(GamApiJobProperty::class.java) } returns configuration
    }
    val entries = listOf(GamApiClient.RankingEntry(1, "Participant", 2.0))

    feature("Job-scoped project ranking reader") {
        scenario("Disabled and missing project settings do not perform remote calls") {
            val reader = GamApiRankingReader(clientFactory = { error("No request expected") })
            reader.read(job(null)).state shouldBe GamApiRankingReader.State.DISABLED
            reader.read(job(configuration(enabled = false))).state shouldBe GamApiRankingReader.State.DISABLED
            reader.read(job(configuration(id = null))).state shouldBe GamApiRankingReader.State.MISSING_PROJECT
        }
        scenario("Malformed identifiers loaded from XML do not perform remote calls") {
            val configuration = configuration()
            GamApiJobProperty::class.java.getDeclaredField("projectId").also {
                it.isAccessible = true
                it.set(configuration, "../../other")
            }
            GamApiRankingReader(clientFactory = { error("No request expected") }).read(job(configuration)).state shouldBe
                GamApiRankingReader.State.UNAVAILABLE
        }
        scenario("A missing URL loaded from XML is incomplete configuration and never constructs a client") {
            val configuration = configuration()
            GamApiJobProperty::class.java.getDeclaredField("baseUrl").also {
                it.isAccessible = true
                it.set(configuration, "")
            }
            GamApiRankingReader(clientFactory = { error("No request expected") }).read(job(configuration)).state shouldBe
                GamApiRankingReader.State.MISSING_CONFIGURATION
        }
        scenario("Available and genuinely empty rankings have distinct states") {
            val client = mockk<GamApiClient>()
            every { client.getProjectRanking(first) } returns GamApiClient.ProjectRanking(first, "First", entries)
            every { client.getProjectRanking(second) } returns GamApiClient.ProjectRanking(second, "Second", emptyList())
            val reader = GamApiRankingReader(clientFactory = { client })
            reader.read(job(configuration())).state shouldBe GamApiRankingReader.State.AVAILABLE
            reader.read(job(configuration(second))).state shouldBe GamApiRankingReader.State.EMPTY
        }
        scenario("Cache is separated by API URL and project even when jobs use the same project IRI") {
            val firstClient = mockk<GamApiClient>()
            val secondClient = mockk<GamApiClient>()
            every { firstClient.getProjectRanking(first) } returns GamApiClient.ProjectRanking(first, "First", entries)
            every { firstClient.getProjectRanking(second) } returns GamApiClient.ProjectRanking(second, "Second",
                listOf(GamApiClient.RankingEntry(1, "Other", 6.0)))
            every { secondClient.getProjectRanking(first) } returns GamApiClient.ProjectRanking(first, "Other API", emptyList())
            val reader = GamApiRankingReader(clientFactory = { if (it.endsWith(":3000")) firstClient else secondClient })
            repeat(2) { reader.read(job(configuration())).entries shouldBe entries }
            reader.read(job(configuration(second))).entries.first().points shouldBe 6.0
            reader.read(job(configuration(url = "http://localhost:3001"))).state shouldBe GamApiRankingReader.State.EMPTY
            verify(exactly = 1) { firstClient.getProjectRanking(first) }
            verify(exactly = 1) { firstClient.getProjectRanking(second) }
            verify(exactly = 1) { secondClient.getProjectRanking(first) }
        }
        scenario("Failure cache expires and stale success is not displayed during an outage") {
            val now = AtomicLong(0)
            val client = mockk<GamApiClient>()
            every { client.getProjectRanking(first) } returns GamApiClient.ProjectRanking(first, "First", entries)
            val reader = GamApiRankingReader(clientFactory = { client }, clock = { now.get() })
            val job = job(configuration())
            reader.read(job).state shouldBe GamApiRankingReader.State.AVAILABLE
            every { client.getProjectRanking(first) } throws IOException("private details")
            now.addAndGet(GamApiRankingReader.CACHE_MILLIS + 1)
            repeat(2) {
                reader.read(job).state shouldBe GamApiRankingReader.State.UNAVAILABLE
                reader.read(job).entries shouldBe emptyList()
            }
            verify(exactly = 2) { client.getProjectRanking(first) }
            every { client.getProjectRanking(first) } returns GamApiClient.ProjectRanking(first, "First", emptyList())
            now.addAndGet(GamApiRankingReader.CACHE_MILLIS + 1)
            reader.read(job).state shouldBe GamApiRankingReader.State.EMPTY
        }
        scenario("Interruptions preserve the thread cancellation flag") {
            val client = mockk<GamApiClient>()
            every { client.getProjectRanking(first) } throws InterruptedException()
            try {
                GamApiRankingReader(clientFactory = { client }).read(job(configuration())).state shouldBe
                    GamApiRankingReader.State.UNAVAILABLE
                Thread.currentThread().isInterrupted shouldBe true
            } finally { Thread.interrupted() }
        }
    }
})
