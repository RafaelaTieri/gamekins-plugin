package org.gamekins.gamapi

import hudson.model.Job

/** Only used by the job leaderboard's read endpoint; never by builds or event publication. */
class GamApiRankingReader internal constructor(
    private val clientFactory: (String) -> GamApiClient = { GamApiClient(it) },
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 }
) {
    enum class State { AVAILABLE, EMPTY, DISABLED, MISSING_PROJECT, MISSING_CONFIGURATION, UNAVAILABLE }

    data class Result(val state: State, val entries: List<GamApiClient.RankingEntry> = emptyList()) {
        val text: String get() = when (state) {
            State.AVAILABLE -> "Top 10 participants in this GamAPI project"
            State.EMPTY -> "No rewarded participants in this GamAPI project"
            State.DISABLED -> "Integration disabled"
            State.MISSING_PROJECT -> "Configure the GamAPI project ID in this job to load its ranking"
            State.MISSING_CONFIGURATION -> "Configure the GamAPI base URL in this job to load its ranking"
            State.UNAVAILABLE -> "GamAPI project ranking unavailable"
        }
    }

    private data class Key(val baseUrl: String, val projectId: String)
    private data class Entry(val result: Result, val expiresAt: Long)
    private val cache = LinkedHashMap<Key, Entry>()
    private val locks = Array(64) { Any() }

    fun read(job: Job<*, *>): Result {
        val configuration = job.getProperty(GamApiJobProperty::class.java)
        if (configuration?.enabled != true) return Result(State.DISABLED)
        if (configuration.baseUrl.isBlank()) return Result(State.MISSING_CONFIGURATION)
        val projectId = configuration.projectId.orEmpty()
        if (projectId.isBlank()) return Result(State.MISSING_PROJECT)
        if (GamApiJobPropertyDescriptor.validateProjectId(projectId) != null) return Result(State.UNAVAILABLE)
        val key = Key(configuration.baseUrl.trimEnd('/'), projectId)
        return synchronized(locks[Math.floorMod(key.hashCode(), locks.size)]) {
            synchronized(cache) { cache[key] }?.takeIf { it.expiresAt > clock() }?.let {
                return@synchronized it.result
            }
            val result = try {
                val ranking = clientFactory(key.baseUrl).getProjectRanking(key.projectId)
                Result(if (ranking.entries.isEmpty()) State.EMPTY else State.AVAILABLE, ranking.entries)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                return@synchronized Result(State.UNAVAILABLE)
            } catch (e: Exception) {
                // Do not expose remote response bodies, participant identifiers or diagnostics.
                Result(State.UNAVAILABLE)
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
        internal val shared = GamApiRankingReader()
    }
}
