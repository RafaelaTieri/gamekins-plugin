package org.gamekins.gamapi

import hudson.model.Job
import hudson.model.User
import hudson.tasks.Mailer

/** Read-only grants from GamAPI, scoped to the job selected on the participant's Achievements page. */
class GamApiBadgesReader internal constructor(
    private val clientFactory: (String) -> GamApiClient = { GamApiClient(it) },
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 }
) {
    enum class State { AVAILABLE, EMPTY, DISABLED, MISSING_CONFIGURATION, MISSING_EMAIL, UNAVAILABLE, NOT_PARTICIPANT }
    data class Result(val state: State, val badges: List<GamApiClient.EarnedBadge> = emptyList()) {
        val text: String get() = when (state) {
            State.AVAILABLE -> "Badges awarded by GamAPI for the selected project and application"
            State.EMPTY -> "No GamAPI badges for the selected project and application"
            State.DISABLED -> "Integration disabled"
            State.MISSING_CONFIGURATION -> "Select a configured GamAPI job to load its badges"
            State.MISSING_EMAIL -> "No valid email configured"
            State.UNAVAILABLE -> "GamAPI badges unavailable"
            State.NOT_PARTICIPANT -> "Participant unavailable"
        }
    }
    private data class Key(val baseUrl: String, val mbox: String, val projectIri: String, val applicationIri: String)
    private data class Entry(val result: Result, val expiresAt: Long)
    private val cache = LinkedHashMap<Key, Entry>()
    private val locks = Array(64) { Any() }

    fun read(job: Job<*, *>, user: User): Result {
        val configuration = job.getProperty(GamApiJobProperty::class.java)
        if (configuration?.enabled != true) return Result(State.DISABLED)
        if (configuration.baseUrl.isBlank() || configuration.projectIri.isBlank() || configuration.applicationIri.isBlank()) {
            return Result(State.MISSING_CONFIGURATION)
        }
        val mail = user.getProperty(Mailer.UserProperty::class.java)
        if (mail?.hasExplicitlyConfiguredAddress() != true) return Result(State.MISSING_EMAIL)
        val mbox = "mailto:${mail.address?.trim().orEmpty()}"
        if (!mbox.matches(Regex("mailto:[^\\s@]+@[^\\s@]+"))) return Result(State.MISSING_EMAIL)
        val key = Key(configuration.baseUrl.trimEnd('/'), mbox, configuration.projectIri, configuration.applicationIri)
        return synchronized(locks[Math.floorMod(key.hashCode(), locks.size)]) {
            synchronized(cache) { cache[key] }?.takeIf { it.expiresAt > clock() }?.let {
                return@synchronized it.result
            }
            val result = try {
                val badges = clientFactory(key.baseUrl).getEarnedBadges(key.mbox).filter {
                    it.projectIri == key.projectIri && it.applicationIri == key.applicationIri
                }
                Result(if (badges.isEmpty()) State.EMPTY else State.AVAILABLE, badges)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                return@synchronized Result(State.UNAVAILABLE)
            } catch (e: Exception) {
                Result(State.UNAVAILABLE) // Do not expose remote bodies, URLs or mailbox identifiers.
            }
            synchronized(cache) {
                cache[key] = Entry(result, clock() + CACHE_MILLIS)
                if (cache.size > 256) cache.remove(cache.keys.first())
            }
            result
        }
    }
    companion object {
        internal const val CACHE_MILLIS = 30_000L
        internal val shared = GamApiBadgesReader()
    }
}
