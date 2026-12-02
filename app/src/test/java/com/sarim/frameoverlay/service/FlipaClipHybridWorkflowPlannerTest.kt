package com.sarim.frameoverlay.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FlipaClipHybridWorkflowPlannerTest {
    private fun scene(duration: Long = 5000L, fps: Int = 24) = FlipaClipSceneSpec(
        duration, fps,
        listOf(
            FlipaClipLayerSpec("bg", "Background", LayerRole.BACKGROUND),
            FlipaClipLayerSpec("character", "Character", LayerRole.CHARACTER),
            FlipaClipLayerSpec("fx", "Effects", LayerRole.EFFECTS)
        ),
        listOf(
            FlipaClipCelSpec("bg", 0, "bg-art", 119),
            FlipaClipCelSpec("character", 12, "pose-a", 23),
            FlipaClipCelSpec("character", 24, "pose-b"),
            FlipaClipCelSpec("fx", 24, "flare", 47)
        )
    )

    @Test fun calculatesDurationBasedFrameCountWithoutTwentyFourFrameCap() {
        val p = (FlipaClipHybridWorkflowPlanner.plan(scene(), 24) as FlipaClipPlanResult.Success).plan
        assertEquals(120, p.requiredFrameCount)
        assertTrue(p.operations.contains(FlipaClipWorkflowOperation.AddTimelineFrames(96)))
    }

    @Test fun roundsPartialFramesUp() {
        val partialScene = scene(1001L, 24).copy(cels = emptyList())
        val p = (FlipaClipHybridWorkflowPlanner.plan(partialScene, 0) as FlipaClipPlanResult.Success).plan
        assertEquals(25, p.requiredFrameCount)
    }

    @Test fun saturatesVeryLongDurationsWithoutArithmeticOverflow() {
        val longScene = scene(Long.MAX_VALUE, 30).copy(cels = emptyList())
        val p = (FlipaClipHybridWorkflowPlanner.plan(longScene, 0) as FlipaClipPlanResult.Success).plan
        assertEquals(Int.MAX_VALUE, p.requiredFrameCount)
    }

    @Test fun separatesLayerSetupTimelineExpansionAndExposure() {
        val ops = (FlipaClipHybridWorkflowPlanner.plan(scene(), 24) as FlipaClipPlanResult.Success).plan.operations
        val inventory = FlipaClipWorkflowOperation.VerifyLayerInventory(listOf("bg", "character", "fx"))
        assertTrue(ops.indexOf(FlipaClipWorkflowOperation.EnterClassicForLayerSetup) < ops.indexOf(inventory))
        assertTrue(ops.indexOf(inventory) < ops.indexOf(FlipaClipWorkflowOperation.AddTimelineFrames(96)))
        assertTrue(ops.indexOf(FlipaClipWorkflowOperation.AddTimelineFrames(96)) < ops.indexOf(FlipaClipWorkflowOperation.EnterStudioForAnimation))
        assertTrue(ops.contains(FlipaClipWorkflowOperation.ExtendExposure("bg", 0, 119)))
        assertTrue(ops.contains(FlipaClipWorkflowOperation.VerifyCelExposure("bg", 0, 119)))
    }

    @Test fun skipsFrameExpansionWhenCapacityAlreadyExists() {
        val p = (FlipaClipHybridWorkflowPlanner.plan(scene(), 160) as FlipaClipPlanResult.Success).plan
        assertTrue(p.operations.none { it is FlipaClipWorkflowOperation.AddTimelineFrames })
    }

    @Test fun rejectsDuplicateLayersUnknownCelsAndInvalidHolds() {
        val s = scene().copy(
            layers = listOf(
                FlipaClipLayerSpec("same", "One", LayerRole.BACKGROUND),
                FlipaClipLayerSpec("same", "Two", LayerRole.CHARACTER)
            ),
            cels = listOf(FlipaClipCelSpec("missing", 0, "x", 200))
        )
        val r = FlipaClipHybridWorkflowPlanner.plan(s, 0)
        assertTrue(r is FlipaClipPlanResult.Invalid)
        assertTrue((r as FlipaClipPlanResult.Invalid).reasons.size >= 3)
    }

    @Test fun rejectsOverlappingExposureIntervalsOnTheSameLayer() {
        val overlapping = scene().copy(
            cels = listOf(
                FlipaClipCelSpec("character", 0, "pose-a", holdThroughFrame = 12),
                FlipaClipCelSpec("character", 12, "pose-b")
            )
        )
        val result = FlipaClipHybridWorkflowPlanner.plan(overlapping, 120)
        assertTrue(result is FlipaClipPlanResult.Invalid)
        assertTrue((result as FlipaClipPlanResult.Invalid).reasons.any { it.contains("overlapping cel exposures") })
    }

    @Test fun allowsAdjacentNonOverlappingExposureIntervalsOnTheSameLayer() {
        val adjacent = scene().copy(
            cels = listOf(
                FlipaClipCelSpec("character", 0, "pose-a", holdThroughFrame = 11),
                FlipaClipCelSpec("character", 12, "pose-b")
            )
        )
        assertTrue(FlipaClipHybridWorkflowPlanner.plan(adjacent, 120) is FlipaClipPlanResult.Success)
    }

    @Test fun rejectsUnsupportedFpsAndNegativeExistingFrameCount() {
        assertTrue(FlipaClipHybridWorkflowPlanner.plan(scene(fps = 31), 0) is FlipaClipPlanResult.Invalid)
        assertTrue(FlipaClipHybridWorkflowPlanner.plan(scene(), -1) is FlipaClipPlanResult.Invalid)
    }

    @Test fun explicitDuplicateCelIsNotConfusedWithTimelineFramesOrExposure() {
        val duplicateScene = scene().copy(
            cels = listOf(
                FlipaClipCelSpec("character", 0, "pose-a"),
                FlipaClipCelSpec("character", 8, "pose-a", duplicateFromFrameIndex = 0)
            )
        )
        val ops = (FlipaClipHybridWorkflowPlanner.plan(duplicateScene, 120) as FlipaClipPlanResult.Success).plan.operations
        assertTrue(ops.contains(FlipaClipWorkflowOperation.DrawCel("character", 0, "pose-a")))
        assertTrue(ops.contains(FlipaClipWorkflowOperation.DuplicateCel("character", 0, 8, "pose-a")))
        assertFalse(ops.any { it is FlipaClipWorkflowOperation.AddTimelineFrames })
        assertFalse(ops.any { it is FlipaClipWorkflowOperation.ExtendExposure })
    }

    @Test fun rejectsMissingFutureOrDifferentDrawingDuplicateSources() {
        val base = scene().copy(cels = listOf(FlipaClipCelSpec("character", 8, "pose-b", duplicateFromFrameIndex = 0)))
        val missing = FlipaClipHybridWorkflowPlanner.plan(base, 120)
        assertTrue(missing is FlipaClipPlanResult.Invalid)
        val wrongDrawing = base.copy(cels = listOf(
            FlipaClipCelSpec("character", 0, "pose-a"),
            FlipaClipCelSpec("character", 8, "pose-b", duplicateFromFrameIndex = 0)
        ))
        assertTrue(FlipaClipHybridWorkflowPlanner.plan(wrongDrawing, 120) is FlipaClipPlanResult.Invalid)
        val future = base.copy(cels = listOf(
            FlipaClipCelSpec("character", 8, "pose-a", duplicateFromFrameIndex = 12),
            FlipaClipCelSpec("character", 12, "pose-a")
        ))
        assertTrue(FlipaClipHybridWorkflowPlanner.plan(future, 120) is FlipaClipPlanResult.Invalid)
    }
}
