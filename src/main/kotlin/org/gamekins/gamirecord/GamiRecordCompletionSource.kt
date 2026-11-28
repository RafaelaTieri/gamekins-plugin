package org.gamekins.gamirecord

import org.gamekins.challenge.MethodCoverageChallenge
import org.gamekins.challenge.Challenge
import java.util.UUID

/** Stored in the user's snapshot alongside the completed challenge; no local rewards. */
data class GamiRecordCompletionSource(
    val completionId: UUID,
    val userId: String,
    val jobFullName: String,
    val projectName: String,
    val branch: String,
    // Method Coverage has a typed reference; the other supported types use completedChallenge.
    val challenge: MethodCoverageChallenge?,
    val applicationIri: String,
    val projectIri: String,
    val methodCoverageChallengeIri: String,
    val statementJson: String? = null,
    val completedChallenge: Challenge? = null,
    val snapshot: GamiRecordCompletionSnapshot? = null,
    val challengeIri: String? = null,
    val blockedReason: String? = null
) {
    internal fun challengeInstance(): Challenge = completedChallenge ?: requireNotNull(challenge)
}
