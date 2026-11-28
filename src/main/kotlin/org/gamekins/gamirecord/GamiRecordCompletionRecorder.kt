package org.gamekins.gamirecord

import hudson.BulkChange
import hudson.model.Job
import hudson.model.Run
import hudson.model.TaskListener
import hudson.model.User
import org.gamekins.GameUserProperty
import org.gamekins.challenge.Challenge
import org.gamekins.challenge.MethodCoverageChallenge
import org.gamekins.challenge.SmellChallenge
import org.gamekins.event.user.ChallengeSolvedEvent
import org.gamekins.util.Constants.Parameters
import java.io.IOException
import java.util.UUID

/** Captures only newly solved active challenges; reconciliation never scans historical challenges. */
class GamiRecordCompletionRecorder internal constructor(
    private val storeFactory: (Job<*, *>) -> XApiPendingEventStore = { XApiPendingEventStore(it) },
    private val persistUser: (User) -> Unit = { it.save() }
) {
    /** null delegates to the original flow; true means a new local completion, false means none. */
    fun checkAndComplete(
        run: Run<*, *>, property: GameUserProperty, parameters: Parameters,
        challenge: Challenge, listener: TaskListener
    ): Boolean? {
        val type = GamiRecordChallengeType.of(challenge)
        if (type == null) {
            if (challenge is SmellChallenge && run.parent.getProperty(GamiRecordJobProperty::class.java)?.enabled == true) {
                listener.logger.println("[Gamekins GamiRecord] SmellChallenge is not exported: analyzer success is not represented; original verification only")
            }
            return null
        }
        val job = run.parent
        val configuration = job.getProperty(GamiRecordJobProperty::class.java)
        if (configuration?.enabled != true) return null
        val user = property.getUser()
        return synchronized(user) {
            // Iterators can hold stale snapshots when builds overlap. Equality identifies a target,
            // not a challenge instance, so use reference identity while it is active.
            if (property.getCurrentChallenges(parameters.projectName).none { it === challenge } ||
                property.getGamiRecordCompletionSources().any { it.challenge === challenge }) {
                return@synchronized false
            }
            if (!challenge.isSolved(parameters, run, listener)) return@synchronized false
            val source = mapIfPossible(GamiRecordCompletionSource(
                UUID.randomUUID(), user.id, job.fullName, parameters.projectName, parameters.branch,
                challenge as? MethodCoverageChallenge, configuration.applicationIri, configuration.projectIri,
                configuration.methodCoverageChallengeIri,
                completedChallenge = challenge.takeUnless { it is MethodCoverageChallenge },
                snapshot = GamiRecordCompletionSnapshot.capture(type, challenge, user),
                challengeIri = configuration.challengeIri(type).takeIf { configuration.validChallengeIri(type, it) }
            ), user, configuration)
            if (!property.recordGamiRecordCompletion(source)) return@synchronized false
            reconcile(property, job, listener)
            true
        }
    }

    /** Replays source records, not Gamekins events. Safe to repeat after a crash or queue failure. */
    fun reconcile(property: GameUserProperty, job: Job<*, *>, listener: TaskListener) {
        val user = property.getUser()
        synchronized(user) {
            val configuration = job.getProperty(GamiRecordJobProperty::class.java)
            if (configuration?.enabled != true) return
            val sources = property.getGamiRecordCompletionSources().filter {
                it.jobFullName == job.fullName && it.userId == user.id
            }
            if (sources.isEmpty()) return
            for (source in sources.filter { it.statementJson == null }) {
                val mapped = mapIfPossible(source, user, configuration)
                if (mapped.statementJson != source.statementJson || mapped.challengeIri != source.challengeIri ||
                    mapped.blockedReason != source.blockedReason) property.updateGamiRecordCompletionSource(mapped)
                if (mapped.statementJson == null) listener.error(
                    "[Gamekins GamiRecord] Source ${source.completionId} blocked: ${mapped.blockedReason}")
            }
            try {
                if (property.gamiRecordSourcesNeedSave) {
                    // User.save() otherwise silently skips writing inside BulkChange.
                    if (BulkChange.contains(user)) throw IOException("User save is deferred by BulkChange")
                    persistUser(user)
                    property.confirmGamiRecordSourcesSaved()
                }
            } catch (e: IOException) {
                // Keep the entire transition and its identity in memory. Other user saves also
                // include the source; the next reconciliation retries confirmation before queuing.
                listener.error("[Gamekins GamiRecord] User snapshot not confirmed; source retained for reconciliation")
                return
            }
            for (source in property.getGamiRecordCompletionSources().filter {
                it.jobFullName == job.fullName && it.userId == user.id && it.statementJson != null
            }) {
                try {
                    storeFactory(job).register(source.completionId, source.statementJson!!)
                } catch (e: IOException) {
                    listener.error("[Gamekins GamiRecord] Queue write failed for source ${source.completionId}; source retained")
                } catch (e: IllegalArgumentException) {
                    listener.error("[Gamekins GamiRecord] Queue conflicts with source ${source.completionId}; source retained")
                }
            }
        }
    }

    private fun mapIfPossible(source: GamiRecordCompletionSource, user: User,
                              configuration: GamiRecordJobProperty): GamiRecordCompletionSource {
        if (source.statementJson != null) return source
        return try {
            val mapper = XApiStatementMapper(source.applicationIri, source.projectIri, source.methodCoverageChallengeIri)
            val snapshot = source.snapshot
            if (snapshot == null) {
                // A Method source without an optional value snapshot uses its captured IRIs.
                source.copy(statementJson = mapper.map(
                    ChallengeSolvedEvent(source.projectName, source.branch, user, requireNotNull(source.challenge)),
                    source.completionId), blockedReason = null)
            } else {
                if (source.userId.isBlank()) return source.copy(blockedReason = "MISSING_PARTICIPANT_ID")
                val iri = source.challengeIri ?: run {
                    if (configuration.applicationIri != source.applicationIri ||
                        configuration.projectIri != source.projectIri) {
                        return source.copy(blockedReason = "CONFIGURATION_SCOPE_CHANGED")
                    }
                    configuration.challengeIri(snapshot.type)
                }
                if (iri.isBlank()) return source.copy(blockedReason = "MISSING_CHALLENGE_IRI")
                if (source.challengeIri == null && !configuration.validChallengeIri(snapshot.type, iri) ||
                    GamiRecordJobPropertyDescriptor.validateIri(iri, true) != null ||
                    snapshot.type != GamiRecordChallengeType.METHOD_COVERAGE && iri == source.methodCoverageChallengeIri) {
                    return source.copy(blockedReason = "INVALID_CHALLENGE_IRI")
                }
                val email = snapshot.actorEmail?.takeIf {
                    if (snapshot.type == GamiRecordChallengeType.METHOD_COVERAGE) it.isNotBlank()
                    else XApiStatementMapper.usableEmail(it)
                }
                    ?: user.getProperty(hudson.tasks.Mailer.UserProperty::class.java)?.address?.trim()
                source.copy(challengeIri = iri, statementJson = mapper.map(snapshot, source.completionId, iri, email),
                    blockedReason = null)
            }
        } catch (e: Exception) {
            // Never log participant data or replace an occurrence after a materialization failure.
            source.copy(blockedReason = "ACTOR_OR_MAPPING_DATA_INVALID")
        }
    }
}
