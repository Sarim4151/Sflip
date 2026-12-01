package com.sarim.frameoverlay.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FlipaClipHybridWorkflowPlannerTest {
 private fun scene(duration: Long = 5000L, fps: Int = 24) = FlipaClipSceneSpec(duration, fps, listOf(FlipaClipLayerSpec("bg", "Background", LayerRole.BACKGROUND), FlipaClipLayerSpec("character", "Character", LayerRole.CHARACTER), FlipaClipLayerSpec("fx", "Effects", LayerRole.EFFECTS)), listOf(FlipaClipCelSpec("bg", 0, "bg-art", 119), FlipaClipCelSpec("character", 12, "pose-a", 23), FlipaClipCelSpec("character", 24, "pose-b"), FlipaClipCelSpec("fx", 24, "flare", 47)))
 @Test fun calculatesDurationBasedFrameCountWithoutTwentyFourFrameCap() { val p=(FlipaClipHybridWorkflowPlanner.plan(scene(),24) as FlipaClipPlanResult.Success).plan; assertEquals(120,p.requiredFrameCount); assertTrue(p.operations.contains(FlipaClipWorkflowOperation.AddTimelineFrames(96))) }
 @Test fun roundsPartialFramesUp() { val p=(FlipaClipHybridWorkflowPlanner.plan(scene(1001L,24),0) as FlipaClipPlanResult.Success).plan; assertEquals(25,p.requiredFrameCount) }
 @Test fun separatesLayerSetupTimelineExpansionAndExposure() { val ops=(FlipaClipHybridWorkflowPlanner.plan(scene(),24) as FlipaClipPlanResult.Success).plan.operations; val inventory=FlipaClipWorkflowOperation.VerifyLayerInventory(listOf("bg","character","fx")); assertTrue(ops.indexOf(FlipaClipWorkflowOperation.EnterClassicForLayerSetup)<ops.indexOf(inventory)); assertTrue(ops.indexOf(inventory)<ops.indexOf(FlipaClipWorkflowOperation.AddTimelineFrames(96))); assertTrue(ops.indexOf(FlipaClipWorkflowOperation.AddTimelineFrames(96))<ops.indexOf(FlipaClipWorkflowOperation.EnterStudioForAnimation)); assertTrue(ops.contains(FlipaClipWorkflowOperation.ExtendExposure("bg",0,119))); assertTrue(ops.contains(FlipaClipWorkflowOperation.VerifyCelExposure("bg",0,119))) }
 @Test fun skipsFrameExpansionWhenCapacityAlreadyExists() { val p=(FlipaClipHybridWorkflowPlanner.plan(scene(),160) as FlipaClipPlanResult.Success).plan; assertTrue(p.operations.none { it is FlipaClipWorkflowOperation.AddTimelineFrames }) }
 @Test fun rejectsDuplicateLayersUnknownCelsAndInvalidHolds() { val s=scene().copy(layers=listOf(FlipaClipLayerSpec("same","One",LayerRole.BACKGROUND),FlipaClipLayerSpec("same","Two",LayerRole.CHARACTER)),cels=listOf(FlipaClipCelSpec("missing",0,"x",200))); val r=FlipaClipHybridWorkflowPlanner.plan(s,0); assertTrue(r is FlipaClipPlanResult.Invalid); assertTrue((r as FlipaClipPlanResult.Invalid).reasons.size>=3) }
 @Test fun rejectsUnsupportedFpsAndNegativeExistingFrameCount() { assertTrue(FlipaClipHybridWorkflowPlanner.plan(scene(fps=31),0) is FlipaClipPlanResult.Invalid); assertTrue(FlipaClipHybridWorkflowPlanner.plan(scene(),-1) is FlipaClipPlanResult.Invalid) }
}
