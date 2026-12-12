package dev.hyperlock.core.wallpaper

import java.util.UUID

enum class WallpaperAccess { ALLOWED, UNSUPPORTED, POLICY_DENIED, PERMISSION_MISSING, UNKNOWN }
enum class WallpaperKind { APPLY, RESTORE }
enum class WallpaperResult {
    PENDING, VERIFIED, INDETERMINATE, LOCK_CHANGED, BLOCKED, CONFIRMATION_REQUIRED,
    BASELINE_UNAVAILABLE, CONFLICT, ORIGINAL_REQUIRED, RESTORE_PENDING, RECOVERY_REQUIRED,
    JOURNAL_ERROR, NO_RESTORE, MANUALLY_REVIEWED,
}

data class WallpaperIds(val system: Int?, val lock: Int?) {
    val observable get() = system != null && system > 0 && lock != null && lock != 0
}

data class WallpaperRequest<I>(
    val kind: WallpaperKind,
    val image: I,
    val originalFingerprint: String,
    val expected: WallpaperIds,
    val confirmed: Boolean,
)

data class WallpaperRecord(
    val id: String,
    val kind: WallpaperKind,
    val before: WallpaperIds,
    val originalFingerprint: String,
    val result: WallpaperResult,
    val after: WallpaperIds? = null,
    val returnedId: Int? = null,
    val manuallyReviewed: Boolean = false,
)

interface WallpaperAdapter<I> {
    fun access(): WallpaperAccess
    fun readIds(): WallpaperIds
    fun originalFingerprint(image: I): String?
    fun setSystem(image: I): Int
}

interface WallpaperJournal {
    fun load(): WallpaperRecord?
    fun save(record: WallpaperRecord?)
}

data class WallpaperSnapshot(
    val access: WallpaperAccess,
    val ids: WallpaperIds,
    val journal: WallpaperRecord?,
    val journalReadable: Boolean,
)

class WallpaperPermissionGateway<I>(
    private val adapter: WallpaperAdapter<I>,
    private val journal: WallpaperJournal,
) {
    @Synchronized
    fun inspect(): WallpaperSnapshot {
        val record = runCatching { journal.load() }
        return WallpaperSnapshot(access(), readIds(), record.getOrNull(), record.isSuccess)
    }

    @Synchronized
    fun confirmManualReview(recordId: String, confirmed: Boolean): WallpaperResult {
        if (!confirmed) return WallpaperResult.CONFIRMATION_REQUIRED
        val previous = runCatching { journal.load() }.getOrElse { return WallpaperResult.JOURNAL_ERROR }
        if (previous == null || previous.id != recordId || previous.manuallyReviewed) return WallpaperResult.CONFLICT
        if (previous.result == WallpaperResult.VERIFIED) {
            if (previous.kind != WallpaperKind.APPLY) return WallpaperResult.NO_RESTORE
            val live = readIds()
            if (!live.observable) return WallpaperResult.BASELINE_UNAVAILABLE
            if (live == previous.after) return WallpaperResult.RESTORE_PENDING
        }
        return if (save(previous.copy(manuallyReviewed = true))) WallpaperResult.MANUALLY_REVIEWED
        else WallpaperResult.JOURNAL_ERROR
    }

    @Synchronized
    fun run(request: WallpaperRequest<I>): WallpaperResult {
        if (!request.confirmed) return WallpaperResult.CONFIRMATION_REQUIRED
        if (request.originalFingerprint.isBlank()) return WallpaperResult.ORIGINAL_REQUIRED
        val previous = runCatching { journal.load() }.getOrElse { return WallpaperResult.JOURNAL_ERROR }
        val active = previous?.takeUnless { it.manuallyReviewed }
        if (active != null && active.result != WallpaperResult.VERIFIED) return WallpaperResult.RECOVERY_REQUIRED
        val verifiedApply = active?.takeIf { it.kind == WallpaperKind.APPLY }
        when (request.kind) {
            WallpaperKind.APPLY -> if (verifiedApply != null) return WallpaperResult.RESTORE_PENDING
            WallpaperKind.RESTORE -> {
                verifiedApply ?: return WallpaperResult.NO_RESTORE
                if (verifiedApply.originalFingerprint != request.originalFingerprint) return WallpaperResult.ORIGINAL_REQUIRED
                if (verifiedApply.after != request.expected) return WallpaperResult.CONFLICT
                val actual = runCatching { adapter.originalFingerprint(request.image) }.getOrNull()
                if (actual != verifiedApply.originalFingerprint) return WallpaperResult.ORIGINAL_REQUIRED
            }
        }

        checkBaseline(request.expected)?.let { return it }
        val pending = WallpaperRecord(
            UUID.randomUUID().toString(), request.kind, request.expected,
            request.originalFingerprint, WallpaperResult.PENDING,
        )
        if (!save(pending)) return WallpaperResult.JOURNAL_ERROR
        checkBaseline(request.expected)?.let { return if (save(previous)) it else WallpaperResult.JOURNAL_ERROR }

        val returned = runCatching { adapter.setSystem(request.image) }.getOrNull()
        val after = readIds()
        val result = when {
            after.lock != null && after.lock != 0 && after.lock != pending.before.lock -> WallpaperResult.LOCK_CHANGED
            returned == null || returned <= 0 || returned != after.system || returned == pending.before.system ||
                !after.observable -> WallpaperResult.INDETERMINATE
            else -> WallpaperResult.VERIFIED
        }
        return if (save(pending.copy(result = result, after = after, returnedId = returned))) result
        else WallpaperResult.JOURNAL_ERROR
    }

    private fun checkBaseline(expected: WallpaperIds): WallpaperResult? {
        if (access() != WallpaperAccess.ALLOWED) return WallpaperResult.BLOCKED
        val live = readIds()
        if (!live.observable || !expected.observable) return WallpaperResult.BASELINE_UNAVAILABLE
        return if (live != expected) WallpaperResult.CONFLICT else null
    }

    private fun access() = runCatching { adapter.access() }.getOrDefault(WallpaperAccess.UNKNOWN)
    private fun readIds() = runCatching { adapter.readIds() }.getOrDefault(WallpaperIds(null, null))
    private fun save(record: WallpaperRecord?) = runCatching { journal.save(record) }.isSuccess
}
