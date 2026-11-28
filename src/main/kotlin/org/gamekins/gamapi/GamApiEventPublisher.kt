package org.gamekins.gamapi

import hudson.model.Job
import hudson.model.TaskListener
import java.io.IOException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.concurrent.locks.ReentrantLock

/** Called by the existing background work, never by the challenge/build processing thread. */
class GamApiEventPublisher internal constructor(
    private val clientFactory: (String) -> GamApiClient = { GamApiClient(it) },
    private val storeFactory: (Job<*, *>) -> XApiPendingEventStore = { XApiPendingEventStore(it) },
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    fun publish(job: Job<*, *>, listener: TaskListener) {
        if (Thread.currentThread().isInterrupted) return
        val configuration = job.getProperty(GamApiJobProperty::class.java)
        if (configuration?.enabled != true) return
        if (GamApiJobPropertyDescriptor.validateBaseUrl(configuration.baseUrl, true) != null) {
            listener.error("[Gamekins GamAPI] Invalid publisher URL configuration; pending events retained")
            return
        }
        val key = try {
            job.rootDir.canonicalFile.toPath()
        } catch (e: IOException) {
            listener.error("[Gamekins GamAPI] Cannot resolve queue location; pending events retained")
            return
        }
        val lock = locks[Math.floorMod(key.hashCode(), locks.size)]
        // Do not wait for a second cycle, and do not hold User or outbox storage locks during HTTP.
        if (!lock.tryLock()) return
        try {
            val store = storeFactory(job)
            if (store.nextPublishAt() > clock()) return
            val eligible = store.pending().filter { it.nextAttemptAt <= clock() }.take(MAX_EVENTS_PER_JOB)
            if (eligible.isEmpty()) return
            val client = clientFactory(configuration.baseUrl)
            for (event in eligible) {
                if (Thread.currentThread().isInterrupted ||
                    job.getProperty(GamApiJobProperty::class.java)?.enabled != true) return
                // Reload status: a prior cycle or administrative action may already have confirmed it.
                val current = store.find(event.completionId) ?: continue
                if (current.status != PendingXApiEvent.Status.PENDING || current.nextAttemptAt > clock()) continue
                try {
                    client.sendStatement(current.statementJson)
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    listener.error("[Gamekins GamAPI] Publication interrupted; unconfirmed event retained")
                    return
                } catch (e: GamApiHttpException) {
                    listener.error("[Gamekins GamAPI] HTTP ${e.statusCode} for statement ${current.statementId}; pending retained")
                    val delay = if (e.statusCode in 400..499 && e.statusCode != 429) CLIENT_ERROR_DELAY else TRANSIENT_DELAY
                    val at = maxOf(clock() + delay, retryAfter(e.retryAfter) ?: 0L)
                    defer(store, current, at, listener)
                    if (e.statusCode == 429 || (e.statusCode == 503 && e.retryAfter != null)) {
                        store.deferJob(at)
                        return
                    }
                    continue
                } catch (e: IOException) {
                    listener.error("[Gamekins GamAPI] Network or timeout failure for statement ${current.statementId}; pending retained")
                    defer(store, current, clock() + TRANSIENT_DELAY, listener)
                    continue
                } catch (e: IllegalArgumentException) {
                    listener.error("[Gamekins GamAPI] Invalid HTTP request for statement ${current.statementId}; pending retained")
                    defer(store, current, clock() + CLIENT_ERROR_DELAY, listener)
                    continue
                }
                // GamApiClient returns normally only for 2xx. A failed status write must not be
                // mistaken for a failed HTTP request: acceptance can be real but unconfirmed locally.
                try {
                    if (store.markSent(current.completionId) == null) {
                        listener.error("[Gamekins GamAPI] Accepted statement is missing from queue; inspect storage")
                    }
                } catch (e: IOException) {
                    listener.error("[Gamekins GamAPI] Accepted statement ${current.statementId} could not be confirmed on disk; retry may occur")
                }
            }
        } catch (e: IOException) {
            listener.error("[Gamekins GamAPI] Queue access failed; pending events retained")
        } finally {
            lock.unlock()
        }
    }

    private fun defer(store: XApiPendingEventStore, event: PendingXApiEvent, at: Long, listener: TaskListener) {
        try {
            store.defer(event.completionId, at)
        } catch (e: IOException) {
            listener.error("[Gamekins GamAPI] Retry schedule could not be persisted; event remains recoverable")
        }
    }

    private fun retryAfter(value: String?): Long? {
        if (value == null) return null
        val seconds = value.trim().toLongOrNull()
        if (seconds != null) {
            if (seconds < 0) return null
            return try {
                Math.addExact(clock(), Math.multiplyExact(seconds, 1000L))
            } catch (e: ArithmeticException) {
                null
            }
        }
        return try {
            ZonedDateTime.parse(value.trim(), DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
        } catch (e: DateTimeParseException) {
            null
        }
    }

    companion object {
        internal const val MAX_EVENTS_PER_JOB = 10
        internal const val TRANSIENT_DELAY = 5 * 60_000L
        internal const val CLIENT_ERROR_DELAY = 60 * 60_000L
        private val locks = Array(64) { ReentrantLock() }
    }
}
