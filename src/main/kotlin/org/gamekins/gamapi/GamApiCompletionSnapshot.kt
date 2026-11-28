package org.gamekins.gamapi

import hudson.model.User
import hudson.tasks.Mailer
import org.gamekins.challenge.Challenge

/** Values captured immediately after isSolved, before quests or later builds can mutate the model. */
data class GamApiCompletionSnapshot(
    val type: GamApiChallengeType,
    val completedAt: Long,
    val createdAt: Long,
    val actorName: String,
    val actorEmail: String?,
    val challengeBranch: String,
    val description: String,
    // Opaque existing model export, for local evidence only; never a score or xAPI metric.
    val modelEvidence: String?
) {
    companion object {
        internal fun capture(type: GamApiChallengeType, challenge: Challenge, user: User) =
            GamApiCompletionSnapshot(type, challenge.getSolved(), challenge.getCreated(), user.fullName,
                user.getProperty(Mailer.UserProperty::class.java)?.address?.trim(),
                challenge.getParameters().branch, challenge.toEscapedString(), challenge.printToXML("", ""))
    }
}
