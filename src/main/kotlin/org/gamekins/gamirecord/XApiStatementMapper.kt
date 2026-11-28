package org.gamekins.gamirecord

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import hudson.tasks.Mailer
import org.gamekins.challenge.MethodCoverageChallenge
import org.gamekins.event.user.ChallengeSolvedEvent
import java.net.URI
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.util.UUID

/**
 * Maps supported completions to the GamiRecord xAPI contract without sending them.
 *
 * [methodCoverageChallengeIri] identifies the Method Coverage challenge registered in GamiRecord,
 * rather than its activity type. All three activity identifiers come from integration configuration.
 */
class XApiStatementMapper(
    private val applicationIri: String,
    private val projectIri: String,
    private val methodCoverageChallengeIri: String
) {
    private val jsonMapper = jacksonObjectMapper()

    init {
        for (iri in listOf(applicationIri, projectIri, methodCoverageChallengeIri)) {
            require(iri.isNotBlank() && URI(iri).isAbsolute) { "Activity IRI must be absolute: $iri" }
        }
    }

    /**
     * [completionId] must be globally unique per completion, persisted by the caller and reused
     * on retries, including after Jenkins restarts. The original model has no such identity:
     * creation times have millisecond precision, solved times are mutable and event times are
     * recreated with each event. None of those fields, nor user names/emails, identify a completion.
     * There is deliberately no overload that invents an identity from an event alone.
     *
     * Returns null for unsupported challenges. For supported challenges, missing email or an
     * unset completion time causes an explicit [IllegalArgumentException]. No email is invented.
     */
    fun map(event: ChallengeSolvedEvent, completionId: UUID): String? {
        val challenge = event.challenge as? MethodCoverageChallenge ?: return null
        val email = event.user.getProperty(Mailer.UserProperty::class.java)?.address?.trim()
        require(!email.isNullOrBlank()) { "Jenkins user must have an email to map a completion" }
        val solved = challenge.getSolved()
        require(solved > 0) { "Challenge must have a completion time" }

        return statement(completionId, "v1", solved, event.user.fullName, email, methodCoverageChallengeIri)
    }

    /** General value-snapshot path. Legacy Method Coverage keeps the literal v1 wire contract. */
    fun map(snapshot: GamiRecordCompletionSnapshot, completionId: UUID, challengeIri: String,
            email: String? = snapshot.actorEmail): String {
        require(snapshot.completedAt > 0) { "Challenge must have a completion time" }
        require(!email.isNullOrBlank()) { "Jenkins user must have an email to map a completion" }
        require(GamiRecordJobPropertyDescriptor.validateIri(challengeIri, true) == null) {
            "Challenge IRI must be absolute and must not contain credentials"
        }
        if (snapshot.type != GamiRecordChallengeType.METHOD_COVERAGE) {
            require(challengeIri != methodCoverageChallengeIri) { "A new type cannot use the Method Coverage IRI" }
            require(usableEmail(email)) { "Participant email is not usable" }
        }
        val version = if (snapshot.type == GamiRecordChallengeType.METHOD_COVERAGE) "v1" else "v2"
        return statement(completionId, version, snapshot.completedAt, snapshot.actorName, email, challengeIri)
    }

    private fun statement(completionId: UUID, version: String, solved: Long, actorName: String,
                          email: String, challengeIri: String): String {
        // A fixed namespace makes the derivation independent of mutable model/configuration fields.
        val statementId = UUID.nameUUIDFromBytes(
            "org.gamekins.gamirecord:challenge-completed:$version:$completionId".toByteArray(StandardCharsets.UTF_8)
        )
        val statement = mapOf(
            "id" to statementId.toString(),
            "actor" to mapOf(
                "objectType" to "Agent",
                "name" to actorName,
                "mbox" to "mailto:$email"
            ),
            "verb" to mapOf("id" to "http://adlnet.gov/expapi/verbs/completed"),
            "object" to activity(challengeIri, "https://github.com/RafaelaTieri/GamiRecord/xapi/activity-types/challenge"),
            "result" to mapOf("completion" to true, "success" to true),
            "timestamp" to Instant.ofEpochMilli(solved).toString(),
            "context" to mapOf(
                "contextActivities" to mapOf(
                    "grouping" to listOf(
                        activity(applicationIri, "https://github.com/RafaelaTieri/GamiRecord/xapi/activity-types/educational-application"),
                        activity(projectIri, "https://github.com/RafaelaTieri/GamiRecord/xapi/activity-types/project")
                    )
                )
            )
        )
        return jsonMapper.writeValueAsString(statement)
    }

    companion object {
        internal fun usableEmail(value: String?): Boolean =
            value != null && Regex("[^\\s@<>?#]+@[^\\s@<>?#]+").matches(value)
    }

    private fun activity(iri: String, type: String): Map<String, Any> = mapOf(
        "objectType" to "Activity",
        "id" to iri,
        "definition" to mapOf("type" to type)
    )
}
