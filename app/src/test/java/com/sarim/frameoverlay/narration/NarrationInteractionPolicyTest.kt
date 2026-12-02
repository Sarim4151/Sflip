package com.sarim.frameoverlay.narration

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NarrationInteractionPolicyTest {
    @Test fun modelSwitchIsAllowedWhenIdle() {
        assertTrue(
            NarrationInteractionPolicy.canChangeModel(
                isDownloading = false,
                isLoadingEngine = false,
                isSynthesizing = false,
                isAuditioning = false,
                isChunking = false,
                isImporting = false
            )
        )
    }

    @Test fun modelSwitchIsBlockedDuringChunkGeneration() {
        assertFalse(
            NarrationInteractionPolicy.canChangeModel(
                isDownloading = false,
                isLoadingEngine = false,
                isSynthesizing = false,
                isAuditioning = false,
                isChunking = true,
                isImporting = false
            )
        )
    }

    @Test fun modelSwitchIsBlockedDuringStudioImport() {
        assertFalse(
            NarrationInteractionPolicy.canChangeModel(
                isDownloading = false,
                isLoadingEngine = false,
                isSynthesizing = false,
                isAuditioning = false,
                isChunking = false,
                isImporting = true
            )
        )
    }

    @Test fun tabNavigationIsBlockedDuringNarrationWork() {
        assertFalse(NarrationInteractionPolicy.canNavigateAway(true, false))
    }

    @Test fun tabNavigationIsBlockedDuringStudioImport() {
        assertFalse(NarrationInteractionPolicy.canNavigateAway(false, true))
    }

    @Test fun tabNavigationIsAllowedWhenIdle() {
        assertTrue(NarrationInteractionPolicy.canNavigateAway(false, false))
    }
}
