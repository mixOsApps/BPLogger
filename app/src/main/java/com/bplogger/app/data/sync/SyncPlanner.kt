package com.bplogger.app.data.sync

import com.bplogger.app.data.db.BpRecord

/**
 * The de-duplication decisions behind a sync, kept free of Android and network types so they
 * can be tested directly.
 *
 * Both directions key off the record id. A wrong answer here is expensive in a way the user
 * notices: pushing a record twice duplicates a reading on their Google Sheet, and restoring one
 * twice duplicates it in their local history.
 */
object SyncPlanner {

    /** Local records that are not on the sheet yet. */
    fun recordsToPush(local: List<BpRecord>, remoteIds: Set<String>): List<BpRecord> =
        local.filter { it.id !in remoteIds }

    /** Sheet records that are not in the local database yet. */
    fun recordsToRestore(remote: List<BpRecord>, localIds: Set<String>): List<BpRecord> =
        remote.filter { it.id !in localIds }
}
