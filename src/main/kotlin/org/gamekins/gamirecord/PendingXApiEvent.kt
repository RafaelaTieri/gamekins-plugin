package org.gamekins.gamirecord

import java.util.UUID

/** Immutable snapshot. Only the store may persist a status change; the JSON is never regenerated. */
data class PendingXApiEvent(
    val completionId: UUID,
    val statementId: UUID,
    val statementJson: String,
    val status: Status,
    val nextAttemptAt: Long = 0L
) {
    enum class Status { PENDING, SENT }
}
