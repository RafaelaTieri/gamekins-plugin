package org.gamekins.gamapi

import org.gamekins.challenge.MethodCoverageChallenge
import org.gamekins.challenge.Challenge
import java.util.UUID

/** Stored in the user's snapshot alongside the completed challenge; no local rewards. */
data class GamApiCompletionSource(
    val completionId: UUID,
    val userId: String,
    val jobFullName: String,
    val projectName: String,
    val branch: String,
    // Preserve the declared type: old XStream XML can omit the concrete class on this field.
    val challenge: MethodCoverageChallenge?,
    val applicationIri: String,
    val projectIri: String,
    val methodCoverageChallengeIri: String,
    val statementJson: String? = null,
    val completedChallenge: Challenge? = null,
    val snapshot: GamApiCompletionSnapshot? = null,
    val challengeIri: String? = null,
    val blockedReason: String? = null
) {
    internal fun challengeInstance(): Challenge = completedChallenge ?: requireNotNull(challenge)
}
