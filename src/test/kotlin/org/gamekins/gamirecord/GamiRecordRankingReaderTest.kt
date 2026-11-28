package org.gamekins.gamirecord

import hudson.model.Job
import io.kotest.core.spec.style.FeatureSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong

class GamiRecordRankingReaderTest : FeatureSpec({
    val first = "12345678-1234-4234-8234-123456789abc"
    val second = "87654321-1234-4234-8234-123456789abc"
    fun configuration(id: String? = first, enabled: Boolean = true, url: String = "http://localhost:3000") =
        GamiRecordJobProperty(enabled, url, "urn:app:demo", "urn:project:demo", "urn:challenge:method").also { it.projectId = id }
    fun job(configuration: GamiRecordJobProperty?): Job<*, *> = mockk<Job<*, *>>().also {
        every { it.getProperty(GamiRecordJobProperty::class.java) } returns configuration
    }
    val entries = listOf(GamiRecordClient.RankingEntry(1, "Participant", 2.0))

    feature("Job-scoped project ranking reader") {
        scenario("Disabled and missing project settings do not perform remote calls") {
            val reader = GamiRecordRankingReader(clientFactory = { error("No request expected") })
            reader.read(job(null)).state shouldBe GamiRecordRankingReader.State.DISABLED
            reader.read(job(configuration(enabled = false))).state shouldBe GamiRecordRankingReader.State.DISABLED
            reader.read(job(configuration(id = null))).state shouldBe GamiRecordRankingReader.State.MISSING_PROJECT
        }
        scenario("Malformed identifiers loaded from XML do not perform remote calls") {
            val configuration = configuration()
            GamiRecordJobProperty::class.java.getDeclaredField("projectId").also {
                it.isAccessible = true
                it.set(configuration, "../../other")
            }
            GamiRecordRankingReader(clientFactory = { error("No request expected") }).read(job(configuration)).state shouldBe
                GamiRecordRankingReader.State.UNAVAILABLE
        }
        scenario("A missing URL loaded from XML is incomplete configuration and never constructs a client") {
            val configuration = configuration()
            GamiRecordJobProperty::class.java.getDeclaredField("baseUrl").also {
                it.isAccessible = true
                it.set(configuration, "")
            }
            GamiRecordRankingReader(clientFactory = { error("No request expected") }).read(job(configuration)).state shouldBe
                GamiRecordRankingReader.State.MISSING_CONFIGURATION
        }
        scenario("Available and genuinely empty rankings have distinct states") {
            val client = mockk<GamiRecordClient>()
            every { client.getProjectRanking(first) } returns GamiRecordClient.ProjectRanking(first, "First", entries)
            every { client.getProjectRanking(second) } returns GamiRecordClient.ProjectRanking(second, "Second", emptyList())
            val reader = GamiRecordRankingReader(clientFactory = { client })
            reader.read(job(configuration())).state shouldBe GamiRecordRankingReader.State.AVAILABLE
            reader.read(job(configuration(second))).state shouldBe GamiRecordRankingReader.State.EMPTY
        }
        scenario("Cache is separated by API URL and project even when jobs use the same project IRI") {
            val firstClient = mockk<GamiRecordClient>()
            val secondClient = mockk<GamiRecordClient>()
            every { firstClient.getProjectRanking(first) } returns GamiRecordClient.ProjectRanking(first, "First", entries)
            every { firstClient.getProjectRanking(second) } returns GamiRecordClient.ProjectRanking(second, "Second",
                listOf(GamiRecordClient.RankingEntry(1, "Other", 6.0)))
            every { secondClient.getProjectRanking(first) } returns GamiRecordClient.ProjectRanking(first, "Other API", emptyList())
            val reader = GamiRecordRankingReader(clientFactory = { if (it.endsWith(":3000")) firstClient else secondClient })
            repeat(2) { reader.read(job(configuration())).entries shouldBe entries }
            reader.read(job(configuration(second))).entries.first().points shouldBe 6.0
            reader.read(job(configuration(url = "http://localhost:3001"))).state shouldBe GamiRecordRankingReader.State.EMPTY
            verify(exactly = 1) { firstClient.getProjectRanking(first) }
            verify(exactly = 1) { firstClient.getProjectRanking(second) }
            verify(exactly = 1) { secondClient.getProjectRanking(first) }
        }
        scenario("Failure cache expires and stale success is not displayed during an outage") {
            val now = AtomicLong(0)
            val client = mockk<GamiRecordClient>()
            every { client.getProjectRanking(first) } returns GamiRecordClient.ProjectRanking(first, "First", entries)
            val reader = GamiRecordRankingReader(clientFactory = { client }, clock = { now.get() })
            val job = job(configuration())
            reader.read(job).state shouldBe GamiRecordRankingReader.State.AVAILABLE
            every { client.getProjectRanking(first) } throws IOException("private details")
            now.addAndGet(GamiRecordRankingReader.CACHE_MILLIS + 1)
            repeat(2) {
                reader.read(job).state shouldBe GamiRecordRankingReader.State.UNAVAILABLE
                reader.read(job).entries shouldBe emptyList()
            }
            verify(exactly = 2) { client.getProjectRanking(first) }
            every { client.getProjectRanking(first) } returns GamiRecordClient.ProjectRanking(first, "First", emptyList())
            now.addAndGet(GamiRecordRankingReader.CACHE_MILLIS + 1)
            reader.read(job).state shouldBe GamiRecordRankingReader.State.EMPTY
        }
        scenario("Interruptions preserve the thread cancellation flag") {
            val client = mockk<GamiRecordClient>()
            every { client.getProjectRanking(first) } throws InterruptedException()
            try {
                GamiRecordRankingReader(clientFactory = { client }).read(job(configuration())).state shouldBe
                    GamiRecordRankingReader.State.UNAVAILABLE
                Thread.currentThread().isInterrupted shouldBe true
            } finally { Thread.interrupted() }
        }
    }
})
