package org.gamekins.gamirecord

import com.fasterxml.jackson.core.JsonParser
import com.fasterxml.jackson.core.JsonProcessingException
import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import hudson.model.Job
import hudson.util.AtomicFileWriter
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.util.UUID

/**
 * A per-job disk outbox for a single Jenkins controller JVM. Every operation reloads the file
 * under a shared lock, including operations on different store instances for the same job.
 * No HTTP, automatic capture, or changes to Gamekins state take place here.
 */
class XApiPendingEventStore internal constructor(
    jobRoot: File,
    private val writerFactory: (Path) -> AtomicFileWriter = { AtomicFileWriter(it, StandardCharsets.UTF_8) }
) {
    constructor(job: Job<*, *>) : this(job.rootDir)

    private val file = File(jobRoot, "gamirecord/pending-events.json").canonicalFile.toPath()
    private val lock = locks[Math.floorMod(file.hashCode(), locks.size)]
    private val jsonMapper = jacksonObjectMapper()
        .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
        .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
        .disable(JsonParser.Feature.INCLUDE_SOURCE_IN_LOCATION)

    /**
     * The caller must reuse a globally unique completionId for retries. A conflicting payload or
     * statement ID is rejected, never overwritten. SENT records are retained for deduplication.
     * Returns only after the snapshot has been committed, or when the identical record exists.
     * Storage failures propagate as IOException; there is no in-memory success before saving.
     */
    @Throws(IOException::class)
    fun register(completionId: UUID, statementJson: String): PendingXApiEvent = synchronized(lock) {
        val statementId = statementId(statementJson)
        val snapshot = read()
        val existing = snapshot.events.find { it.completionId == completionId }
        if (existing != null) {
            require(existing.statementId == statementId && existing.statementJson == statementJson) {
                "Completion already registered with a different statement"
            }
            return@synchronized existing
        }
        require(snapshot.events.none { it.statementId == statementId }) {
            "Statement already registered for another completion"
        }
        val event = PendingXApiEvent(completionId, statementId, statementJson, PendingXApiEvent.Status.PENDING)
        write(snapshot.copy(events = snapshot.events + event))
        event
    }

    @Throws(IOException::class)
    fun find(completionId: UUID): PendingXApiEvent? = synchronized(lock) {
        read().events.find { it.completionId == completionId }
    }

    @Throws(IOException::class)
    fun pending(): List<PendingXApiEvent> = synchronized(lock) {
        read().events.filter { it.status == PendingXApiEvent.Status.PENDING }
    }

    @Throws(IOException::class)
    fun nextPublishAt(): Long = synchronized(lock) { read().nextPublishAt }

    /** Endpoint throttling also applies to events added after a 429 response. */
    @Throws(IOException::class)
    fun deferJob(nextPublishAt: Long) = synchronized(lock) {
        require(nextPublishAt >= 0)
        val snapshot = read()
        if (nextPublishAt > snapshot.nextPublishAt) write(snapshot.copy(nextPublishAt = nextPublishAt))
    }

    /** Persist retry eligibility without changing the statement or reverting a SENT record. */
    @Throws(IOException::class)
    fun defer(completionId: UUID, nextAttemptAt: Long): PendingXApiEvent? = synchronized(lock) {
        require(nextAttemptAt >= 0)
        val snapshot = read()
        val existing = snapshot.events.find { it.completionId == completionId } ?: return@synchronized null
        if (existing.status == PendingXApiEvent.Status.SENT || existing.nextAttemptAt >= nextAttemptAt) {
            return@synchronized existing
        }
        val deferred = existing.copy(nextAttemptAt = nextAttemptAt)
        write(snapshot.copy(events = snapshot.events.map { if (it.completionId == completionId) deferred else it }))
        deferred
    }

    /** Call only after the HTTP publisher confirms acceptance. A missing record returns null. */
    @Throws(IOException::class)
    fun markSent(completionId: UUID): PendingXApiEvent? = synchronized(lock) {
        val snapshot = read()
        val existing = snapshot.events.find { it.completionId == completionId } ?: return@synchronized null
        if (existing.status == PendingXApiEvent.Status.SENT) return@synchronized existing
        val sent = existing.copy(status = PendingXApiEvent.Status.SENT, nextAttemptAt = 0L)
        write(snapshot.copy(events = snapshot.events.map { if (it.completionId == completionId) sent else it }))
        sent
    }

    private fun read(): Snapshot {
        val content = try {
            Files.readString(file, StandardCharsets.UTF_8)
        } catch (e: NoSuchFileException) {
            return Snapshot(1, emptyList())
        }
        try {
            val snapshot = jsonMapper.readValue(content, Snapshot::class.java)
                ?: throw IllegalArgumentException()
            require(snapshot.version == 1)
            require(snapshot.nextPublishAt >= 0)
            val records: List<PendingXApiEvent?> = snapshot.events
            require(records.none { it == null })
            require(snapshot.events.map { it.completionId }.distinct().size == snapshot.events.size)
            require(snapshot.events.map { it.statementId }.distinct().size == snapshot.events.size)
            snapshot.events.forEach {
                require(statementId(it.statementJson) == it.statementId && it.nextAttemptAt >= 0)
            }
            return snapshot
        } catch (e: JsonProcessingException) {
            // Do not include Jackson's source snippets, names, or email addresses in diagnostics.
            throw IOException("Invalid GamiRecord outbox format; existing file was preserved")
        } catch (e: IllegalArgumentException) {
            throw IOException("Invalid GamiRecord outbox contents; existing file was preserved")
        }
    }

    private fun write(snapshot: Snapshot) {
        val content = jsonMapper.writeValueAsString(snapshot)
        Files.createDirectories(file.parent)
        val writer = writerFactory(file)
        try {
            writer.write(content)
            writer.commit()
        } finally {
            writer.abort()
        }
    }

    private fun statementId(statementJson: String): UUID {
        try {
            val statement = jsonMapper.readTree(statementJson)
            require(statement != null && statement.isObject)
            val id = statement.get("id")
            require(id != null && id.isTextual)
            val uuid = UUID.fromString(id.asText())
            require(uuid.toString() == id.asText())
            return uuid
        } catch (e: JsonProcessingException) {
            throw IllegalArgumentException("Statement must be a JSON object with a canonical UUID id")
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("Statement must be a JSON object with a canonical UUID id")
        }
    }

    internal data class Snapshot(val version: Int, val events: List<PendingXApiEvent>, val nextPublishAt: Long = 0L)

    companion object {
        // Bounded shared lock table: no cached job objects and no unbounded lock registry.
        private val locks = Array(64) { Any() }
    }
}
