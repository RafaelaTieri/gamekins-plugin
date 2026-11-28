package org.gamekins.gamirecord

import hudson.model.Job

/** Only used by the job leaderboard's read endpoint; never by builds or event publication. */
class GamiRecordRankingReader internal constructor(
    private val clientFactory: (String) -> GamiRecordClient = { GamiRecordClient(it) },
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 }
) {
    enum class State { AVAILABLE, EMPTY, DISABLED, MISSING_PROJECT, MISSING_CONFIGURATION, UNAVAILABLE }

    data class Result(val state: State, val entries: List<GamiRecordClient.RankingEntry> = emptyList()) {
        val text: String get() = when (state) {
            State.AVAILABLE -> "Top 10 participants in this GamiRecord project"
            State.EMPTY -> "No rewarded participants in this GamiRecord project"
            State.DISABLED -> "Integration disabled"
            State.MISSING_PROJECT -> "Configure the GamiRecord project ID in this job to load its ranking"
            State.MISSING_CONFIGURATION -> "Configure the GamiRecord base URL in this job to load its ranking"
            State.UNAVAILABLE -> "GamiRecord project ranking unavailable"
        }
    }

    private data class Key(val baseUrl: String, val projectId: String)
    private data class Entry(val result: Result, val expiresAt: Long)
    private val cache = LinkedHashMap<Key, Entry>()
    private val locks = Array(64) { Any() }

    fun read(job: Job<*, *>): Result {
        val configuration = job.getProperty(GamiRecordJobProperty::class.java)
        if (configuration?.enabled != true) return Result(State.DISABLED)
        if (configuration.baseUrl.isBlank()) return Result(State.MISSING_CONFIGURATION)
        val projectId = configuration.projectId.orEmpty()
        if (projectId.isBlank()) return Result(State.MISSING_PROJECT)
        if (GamiRecordJobPropertyDescriptor.validateProjectId(projectId) != null) return Result(State.UNAVAILABLE)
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
        internal val shared = GamiRecordRankingReader()
    }
}
