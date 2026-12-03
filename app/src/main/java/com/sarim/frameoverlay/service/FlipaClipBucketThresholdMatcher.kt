package com.sarim.frameoverlay.service

/**
 * Read-only discovery for FlipaClip's Paint Bucket fill-threshold control.
 *
 * The official UI describes a percentage indicator that is adjusted by a
 * press-and-hold vertical drag. Discovery alone does not authorize a gesture:
 * callers must not guess a drag distance or convert an unknown percentage
 * indicator into a generic slider.
 */
object FlipaClipBucketThresholdMatcher {
    private val thresholdLabels = setOf(
        "threshold", "fillthreshold", "bucketthreshold",
        "percentage", "fillpercentage", "bucketpercentage"
    )
    private val bucketToolLabels = setOf("bucket", "paintbucket", "fill")

    fun findControl(
        snapshot: FlipaClipUiSnapshot,
        nowEpochMs: Long = System.currentTimeMillis(),
        maxSnapshotAgeMs: Long = FlipaClipUiSnapshotGuard.MAX_AGE_MS
    ): FlipaClipControlDescriptor? {
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot, nowEpochMs, maxSnapshotAgeMs)) {
            return null
        }

        // A selected Paint Bucket is required to disambiguate generic percentage
        // controls from layer opacity or unrelated settings.
        val selectedBucket = snapshot.controls.filter { control ->
            control.packageName == FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE &&
                control.kind == FlipaClipControlKind.TOOL &&
                control.enabled &&
                normalize(control.label) in bucketToolLabels &&
                (control.selected || control.checked)
        }
        if (selectedBucket.size != 1) return null

        return snapshot.controls.asSequence()
            .filter { control ->
                if (control.packageName != FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE ||
                    !control.enabled ||
                    control.kind != FlipaClipControlKind.BUCKET_PROPERTY ||
                    normalize(control.label) !in thresholdLabels
                ) return@filter false

                val longPressAvailable = control.longClickable && ACTION_LONG_CLICK in control.actionIds
                val numericProgressAvailable = control.rangeInfo?.let { range ->
                    range.type in 0..2 &&
                        range.min.isFinite() && range.max.isFinite() && range.current.isFinite() &&
                        range.min < range.max && range.current in range.min..range.max &&
                        ACTION_SET_PROGRESS in control.actionIds
                } == true
                longPressAvailable || numericProgressAvailable
            }
            .singleOrNull()
    }

    /** Numeric slider only. The uncalibrated long-press vertical-drag path is never returned here. */
    fun findNumericSlider(
        snapshot: FlipaClipUiSnapshot,
        nowEpochMs: Long = System.currentTimeMillis(),
        maxSnapshotAgeMs: Long = FlipaClipUiSnapshotGuard.MAX_AGE_MS
    ): FlipaClipControlDescriptor? = findControl(snapshot, nowEpochMs, maxSnapshotAgeMs)
        ?.takeIf { ACTION_SET_PROGRESS in it.actionIds && it.rangeInfo != null }

    /** Accept percentage input only when the live control explicitly exposes a 0..100 range. */
    fun validatedPercent(control: FlipaClipControlDescriptor, percent: Float): Float? {
        val range = control.rangeInfo ?: return null
        if (ACTION_SET_PROGRESS !in control.actionIds ||
            range.type !in 0..2 ||
            !range.min.isFinite() || !range.max.isFinite() || !range.current.isFinite() ||
            range.min != 0f || range.max != 100f ||
            range.current !in 0f..100f ||
            !percent.isFinite() || percent !in 0f..100f
        ) return null
        return percent
    }

    /** Confirms the same numeric threshold slider reached the requested percentage. */
    fun hasAppliedPercent(
        before: FlipaClipUiSnapshot,
        after: FlipaClipUiSnapshot,
        requestedPercent: Float,
        nowEpochMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(before, nowEpochMs) ||
            !FlipaClipUiSnapshotGuard.isFreshFlipaClip(after, nowEpochMs)
        ) return false
        val old = findNumericSlider(before, nowEpochMs) ?: return false
        val current = findNumericSlider(after, nowEpochMs) ?: return false
        val oldRange = old.rangeInfo ?: return false
        val newRange = current.rangeInfo ?: return false
        if (old.key != current.key || old.hierarchyPath != current.hierarchyPath ||
            old.bounds != current.bounds || old.actionIds != current.actionIds ||
            oldRange.type != newRange.type || oldRange.min != newRange.min ||
            oldRange.max != newRange.max || validatedPercent(old, requestedPercent) == null
        ) return false
        return kotlin.math.abs(newRange.current - requestedPercent) <= 0.5f
    }

    private fun normalize(value: String): String =
        value.lowercase().filter(Char::isLetterOrDigit)

    private const val ACTION_LONG_CLICK = 32
    private const val ACTION_SET_PROGRESS = 0x01020001
}
