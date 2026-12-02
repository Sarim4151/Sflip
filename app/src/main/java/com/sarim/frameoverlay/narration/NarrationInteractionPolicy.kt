package com.sarim.frameoverlay.narration

/** Centralized gates for model switching and leaving the narration workspace. */
object NarrationInteractionPolicy {
    fun canChangeModel(
        isDownloading: Boolean,
        isLoadingEngine: Boolean,
        isSynthesizing: Boolean,
        isAuditioning: Boolean,
        isChunking: Boolean,
        isImporting: Boolean
    ): Boolean =
        !isDownloading && !isLoadingEngine && !isSynthesizing &&
            !isAuditioning && !isChunking && !isImporting

    fun canNavigateAway(
        isNarrationBusy: Boolean,
        isImportingToStudio: Boolean
    ): Boolean = !isNarrationBusy && !isImportingToStudio
}
