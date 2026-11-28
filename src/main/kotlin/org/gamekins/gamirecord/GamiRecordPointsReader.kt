package org.gamekins.gamirecord

import hudson.model.Job
import hudson.model.User
import hudson.tasks.Mailer
import java.math.BigDecimal

/** Read-only UI service. Cache and request coalescing never participate in build processing. */
class GamiRecordPointsReader internal constructor(
    private val clientFactory: (String) -> GamiRecordClient = { GamiRecordClient(it) },
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 }
) {
    enum class State { AVAILABLE, DISABLED, MISSING_EMAIL, UNAVAILABLE, NOT_PARTICIPANT }

    data class Result(val state: State, val points: Double? = null) {
        val text: String get() = when (state) {
            State.AVAILABLE -> BigDecimal.valueOf(points!!).stripTrailingZeros().toPlainString()
            State.DISABLED -> "Integration disabled"
            State.MISSING_EMAIL -> "No email configured"
            State.UNAVAILABLE -> "Unavailable"
            State.NOT_PARTICIPANT -> "Participant unavailable"
        }
    }

    private data class Key(val baseUrl: String, val mbox: String)
    private data class Entry(val result: Result, val expiresAt: Long)
    private val cache = LinkedHashMap<Key, Entry>()
    private val locks = Array(64) { Any() }

    fun read(job: Job<*, *>, user: User): Result {
        val configuration = job.getProperty(GamiRecordJobProperty::class.java)
        if (configuration?.enabled != true) return Result(State.DISABLED)
        val mail = user.getProperty(Mailer.UserProperty::class.java)
        // Mailer.getAddress() can invent a fallback from the login/default suffix. Do not query
        // an inferred actor when the participant has not configured their integration email.
        if (mail == null || !mail.hasExplicitlyConfiguredAddress()) return Result(State.MISSING_EMAIL)
        val email = mail.address?.trim()
        if (email.isNullOrBlank()) return Result(State.MISSING_EMAIL)
        val key = Key(configuration.baseUrl.trimEnd('/'), "mailto:$email")
        return synchronized(locks[Math.floorMod(key.hashCode(), locks.size)]) {
            synchronized(cache) { cache[key] }?.takeIf { it.expiresAt > clock() }?.let {
                return@synchronized it.result
            }
            val result = try {
                Result(State.AVAILABLE, clientFactory(key.baseUrl).getAccumulatedPoints(key.mbox))
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                return@synchronized Result(State.UNAVAILABLE)
            } catch (e: Exception) {
                // No remote messages, URLs or mailbox addresses are logged or returned to the UI.
                Result(State.UNAVAILABLE)
            }
            synchronized(cache) {
                cache[key] = Entry(result, clock() + CACHE_MILLIS)
                if (cache.size > MAX_ENTRIES) cache.remove(cache.keys.first())
            }
            result
        }
    }

    companion object {
        internal const val CACHE_MILLIS = 30_000L
        private const val MAX_ENTRIES = 256
        internal val shared = GamiRecordPointsReader()
    }
}
