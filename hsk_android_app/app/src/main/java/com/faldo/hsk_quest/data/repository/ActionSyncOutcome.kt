package com.faldo.hsk_quest.data.repository

/**
 * Outcome of flushing a single queued local-first mutation to the backend.
 */
sealed class ActionSyncOutcome {
    data object Synced : ActionSyncOutcome()
    data class RejectedPermanent(val httpCode: Int, val reason: String) : ActionSyncOutcome()
    data object Unauthorized : ActionSyncOutcome()
    data class TransientFailure(val reason: String) : ActionSyncOutcome()
}
