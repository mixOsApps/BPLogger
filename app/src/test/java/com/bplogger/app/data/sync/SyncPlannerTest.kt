package com.bplogger.app.data.sync

import com.bplogger.app.data.db.BpRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers the two de-duplication decisions a sync makes.
 *
 * Getting either one wrong duplicates a blood-pressure reading — on the user's Google Sheet
 * pushing, or in their local history restoring — and nothing in the app would flag it.
 */
class SyncPlannerTest {

    private fun record(id: String, systolic: Int = 120, syncedAt: Long? = null) = BpRecord(
        id = id,
        systolic = systolic,
        diastolic = 80,
        heartRate = 70,
        timestamp = 1_700_000_000_000L,
        syncedAt = syncedAt
    )

    // ── Pushing ─────────────────────────────────────────────────

    @Test
    fun `a record already on the sheet is not pushed again`() {
        val local = listOf(record("a"), record("b"), record("c"))

        val toPush = SyncPlanner.recordsToPush(local, setOf("a", "b"))

        assertEquals(listOf("c"), toPush.map { it.id })
    }

    @Test
    fun `nothing is pushed when the sheet already has everything`() {
        val local = listOf(record("a"), record("b"))

        assertTrue(SyncPlanner.recordsToPush(local, setOf("a", "b")).isEmpty())
    }

    @Test
    fun `membership is decided by id, not by the local synced flag`() {
        // A record can be marked synced locally and still be missing from the sheet — for
        // instance after restoring a database backup onto a fresh sheet. The sheet is the
        // authority, so it must still be pushed.
        val local = listOf(record("a", syncedAt = 1_700_000_500_000L))

        assertEquals(listOf("a"), SyncPlanner.recordsToPush(local, emptySet()).map { it.id })
    }

    @Test
    fun `ids on the sheet that are not local do not suppress a push`() {
        // The sheet may hold records this device never had (another device, a manual edit).
        // They must not make the local record look already-synced.
        val local = listOf(record("a"))

        assertEquals(listOf("a"), SyncPlanner.recordsToPush(local, setOf("x", "y", "z")).map { it.id })
    }

    @Test
    fun `an empty local database pushes nothing`() {
        assertTrue(SyncPlanner.recordsToPush(emptyList(), setOf("a")).isEmpty())
    }

    @Test
    fun `an empty remote id set pushes everything`() {
        // Correct for a genuinely empty sheet — but see the note on fetchExistingIds: it
        // returns an empty set on *any* read error, which makes this path re-push the whole
        // history onto a sheet that already has it.
        val local = listOf(record("a"), record("b"))

        assertEquals(2, SyncPlanner.recordsToPush(local, emptySet()).size)
    }

    @Test
    fun `push order follows the local list`() {
        val local = listOf(record("c"), record("a"), record("b"))

        assertEquals(listOf("c", "a", "b"), SyncPlanner.recordsToPush(local, emptySet()).map { it.id })
    }

    // ── Restoring ───────────────────────────────────────────────

    @Test
    fun `a record already held locally is not restored again`() {
        val remote = listOf(record("a"), record("b"), record("c"))

        val toRestore = SyncPlanner.recordsToRestore(remote, setOf("b"))

        assertEquals(listOf("a", "c"), toRestore.map { it.id })
    }

    @Test
    fun `restoring onto a complete database is a no-op`() {
        val remote = listOf(record("a"), record("b"))

        assertTrue(SyncPlanner.recordsToRestore(remote, setOf("a", "b")).isEmpty())
    }

    @Test
    fun `restoring onto an empty database takes everything`() {
        val remote = listOf(record("a"), record("b"))

        assertEquals(2, SyncPlanner.recordsToRestore(remote, emptySet()).size)
    }

    // ── Round trip ──────────────────────────────────────────────

    @Test
    fun `a push followed by a restore moves nothing back`() {
        val local = listOf(record("a"), record("b"))
        val remoteIds = setOf("a")

        val pushed = SyncPlanner.recordsToPush(local, remoteIds)
        assertEquals(listOf("b"), pushed.map { it.id })

        // The sheet now holds a and b; restoring must not bring either one back.
        val remoteAfterPush = local
        val restored = SyncPlanner.recordsToRestore(remoteAfterPush, local.map { it.id }.toSet())
        assertTrue(restored.isEmpty())
    }
}
