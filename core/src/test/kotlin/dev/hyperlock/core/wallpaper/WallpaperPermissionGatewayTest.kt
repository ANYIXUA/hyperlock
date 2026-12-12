package dev.hyperlock.core.wallpaper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class WallpaperPermissionGatewayTest {
    @Test fun journalsBeforeWritingAndVerifiesAgainstFreshId() {
        val f = Fixture()
        f.adapter.onWrite = { assertEquals(WallpaperResult.PENDING, f.journal.entry?.result) }

        assertEquals(WallpaperResult.VERIFIED, f.gateway.run(f.apply))
        assertEquals(WallpaperIds(11, 20), f.journal.entry?.after)
        assertNotEquals(f.journal.entry?.before, f.journal.entry?.after)
    }

    @Test fun requiresConfirmationRecoverableBaselineAndAllAccessChecks() {
        val f = Fixture()
        assertEquals(WallpaperResult.CONFIRMATION_REQUIRED, f.gateway.run(f.apply.copy(confirmed = false)))
        assertEquals(WallpaperResult.ORIGINAL_REQUIRED, f.gateway.run(f.apply.copy(originalFingerprint = "")))
        for (access in WallpaperAccess.entries.filter { it != WallpaperAccess.ALLOWED }) {
            f.adapter.status = access
            assertEquals(WallpaperResult.BLOCKED, f.gateway.run(f.apply))
        }
        f.adapter.status = WallpaperAccess.ALLOWED
        f.adapter.ids = WallpaperIds(10, null)
        assertEquals(WallpaperResult.BASELINE_UNAVAILABLE, f.gateway.run(f.apply.copy(expected = f.adapter.ids)))
        assertEquals(0, f.adapter.writes)
    }

    @Test fun rejectsExternalChangesAndRechecksJustBeforeWrite() {
        val f = Fixture()
        f.adapter.ids = WallpaperIds(10, 30)
        assertEquals(WallpaperResult.CONFLICT, f.gateway.run(f.apply))
        f.adapter.ids = f.apply.expected
        f.journal.onSave = { f.adapter.status = WallpaperAccess.POLICY_DENIED }
        assertEquals(WallpaperResult.BLOCKED, f.gateway.run(f.apply))
        assertEquals(0, f.adapter.writes)
        assertEquals(null, f.journal.entry)
    }

    @Test fun refusesToWriteWhenPendingJournalCannotBePersisted() {
        val f = Fixture()
        f.journal.writable = false
        assertEquals(WallpaperResult.JOURNAL_ERROR, f.gateway.run(f.apply))
        assertEquals(0, f.adapter.writes)
    }

    @Test fun unknownOrMismatchedReadbackBlocksNewWritesAfterRestart() {
        for ((returnedId, after) in listOf(0 to WallpaperIds(11, 20), 11 to WallpaperIds(12, 20),
            11 to WallpaperIds(11, null), 10 to WallpaperIds(10, 20))) {
            val f = Fixture()
            f.adapter.returnedId = returnedId
            f.adapter.after = after
            assertEquals(WallpaperResult.INDETERMINATE, f.gateway.run(f.apply))
            val restarted = WallpaperPermissionGateway(f.adapter, f.journal)
            assertEquals(WallpaperResult.RECOVERY_REQUIRED, restarted.run(f.apply.copy(expected = after)))
            assertEquals(1, f.adapter.writes)
        }
    }

    @Test fun restartTreatsPendingAsUnresolvedWhenFinalJournalSaveFails() {
        val f = Fixture()
        f.adapter.onWrite = { f.journal.writable = false }
        assertEquals(WallpaperResult.JOURNAL_ERROR, f.gateway.run(f.apply))
        val restarted = WallpaperPermissionGateway(f.adapter, f.journal)
        assertEquals(WallpaperResult.PENDING, restarted.inspect().journal?.result)
        assertEquals(WallpaperResult.RECOVERY_REQUIRED, restarted.run(f.apply.copy(expected = f.adapter.ids)))
        assertEquals(1, f.adapter.writes)
    }

    @Test fun changedLockIdStopsAutomaticRecoveryEvenWithMatchingSystemId() {
        val f = Fixture()
        f.adapter.after = WallpaperIds(11, 21)
        assertEquals(WallpaperResult.LOCK_CHANGED, f.gateway.run(f.apply))
        assertEquals(WallpaperResult.RECOVERY_REQUIRED, f.gateway.run(f.restore()))
        assertEquals(1, f.adapter.writes)
    }

    @Test fun restoreRequiresSameOriginalAndUnchangedObservedState() {
        val f = Fixture()
        assertEquals(WallpaperResult.VERIFIED, f.gateway.run(f.apply))
        assertEquals(WallpaperResult.RESTORE_PENDING, f.gateway.run(f.apply.copy(expected = f.adapter.ids)))
        assertEquals(WallpaperResult.ORIGINAL_REQUIRED, f.gateway.run(f.restore().copy(originalFingerprint = "other")))
        f.adapter.ids = WallpaperIds(11, 21)
        assertEquals(WallpaperResult.CONFLICT, f.gateway.run(f.restore()))
        f.adapter.ids = WallpaperIds(11, 20)
        f.adapter.after = WallpaperIds(13, 20)
        f.adapter.returnedId = 13
        assertEquals(WallpaperResult.VERIFIED, f.gateway.run(f.restore()))
        assertEquals("original", f.adapter.lastImage)
        assertEquals(WallpaperKind.RESTORE, f.journal.entry?.kind)
    }

    @Test fun matchingRequestFingerprintDoesNotAuthorizeADifferentRestoreImage() {
        val f = Fixture()
        assertEquals(WallpaperResult.VERIFIED, f.gateway.run(f.apply))
        assertEquals(WallpaperResult.ORIGINAL_REQUIRED, f.gateway.run(f.restore().copy(image = "unrelated")))
        assertEquals(1, f.adapter.writes)
    }

    @Test fun manualReviewPreservesEvidenceAndDisablesPreviousRestoreWithoutWriting() {
        val f = Fixture()
        assertEquals(WallpaperResult.VERIFIED, f.gateway.run(f.apply))
        val record = checkNotNull(f.journal.entry)
        assertEquals(WallpaperResult.CONFIRMATION_REQUIRED, f.gateway.confirmManualReview(record.id, false))
        assertEquals(WallpaperResult.RESTORE_PENDING, f.gateway.confirmManualReview(record.id, true))
        f.adapter.ids = WallpaperIds(15, 25)
        assertEquals(WallpaperResult.CONFLICT, f.gateway.confirmManualReview("different record", true))
        assertEquals(WallpaperResult.MANUALLY_REVIEWED, f.gateway.confirmManualReview(record.id, true))
        assertEquals(record.copy(manuallyReviewed = true), f.journal.entry)
        assertEquals(WallpaperResult.NO_RESTORE, f.gateway.run(f.restore()))
        assertEquals(1, f.adapter.writes)
    }

    private class Fixture {
        val adapter = FakeAdapter()
        val journal = FakeJournal()
        val gateway = WallpaperPermissionGateway(adapter, journal)
        val apply = WallpaperRequest(WallpaperKind.APPLY, "new", "original", adapter.ids, true)

        fun restore() = WallpaperRequest(WallpaperKind.RESTORE, "original", "original", adapter.ids, true)
    }

    private class FakeAdapter : WallpaperAdapter<String> {
        var ids = WallpaperIds(10, 20)
        var after = WallpaperIds(11, 20)
        var status = WallpaperAccess.ALLOWED
        var returnedId = 11
        var writes = 0
        var lastImage: String? = null
        var onWrite = {}
        override fun access() = status
        override fun readIds() = ids
        override fun originalFingerprint(image: String) = image
        override fun setSystem(image: String): Int {
            onWrite()
            writes++
            lastImage = image
            ids = after
            return returnedId
        }
    }

    private class FakeJournal : WallpaperJournal {
        var entry: WallpaperRecord? = null
        var writable = true
        var onSave = {}
        override fun load() = entry
        override fun save(record: WallpaperRecord?) {
            check(writable)
            entry = record
            onSave()
        }
    }
}
