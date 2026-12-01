/**
 * Validates the age and origin of a FlipaClip accessibility observation.
 * UI descriptors are short-lived observations; never reuse them after the screen may have changed.
 */
object FlipaClipUiSnapshotGuard {
    const val MAX_AGE_MS = 2_000L
    const val FLIPACLIP_PACKAGE = "com.vblast.flipaclip"

    fun isFreshFlipaClip(
        snapshot: FlipaClipUiSnapshot,
        nowEpochMs: Long = System.currentTimeMillis(),
        maxAgeMs: Long = MAX_AGE_MS
    ): Boolean {
        if (snapshot.packageName != FLIPACLIP_PACKAGE || snapshot.truncated) return false
        if (nowEpochMs <= 0L || maxAgeMs < 0L) return false
        val capturedAt = snapshot.capturedAtEpochMs
        return capturedAt > 0L && capturedAt <= nowEpochMs &&
            nowEpochMs - capturedAt <= maxAgeMs
    }
}

