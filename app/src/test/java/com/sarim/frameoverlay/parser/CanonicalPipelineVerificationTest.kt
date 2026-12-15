package com.sarim.frameoverlay.parser

import com.sarim.frameoverlay.model.AnimationProductionPlanValidator
import com.sarim.frameoverlay.model.AnimationStage
import com.sarim.frameoverlay.model.ColorRole
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Canonical architecture verification tests covering docs/SFLIP_CANONICAL_ANIMATION_ARCHITECTURE.md:
 * - Section 6: Zero silent fallback substitution on empty/malformed model responses
 * - Section 8: Distinct model lifecycle stages and failure categories (timeout != incompatible)
 * - Section 9: Pixel-level raster visibility and frame-mutation verification before studio import
 * - Stage B: Canonical multi-beat single-entity identity ("blue ball falls, bounces twice, rolls left")
 */
@RunWith(RobolectricTestRunner::class)
class CanonicalPipelineVerificationTest {
    private val stage = AnimationStage(1920, 1080)

    @Test
    fun invalidTransitionOutFormatsActualSceneNumberWithoutLiteralTemplate() {
        val json = """
            {
              "schemaVersion": 1,
              "title": "Bad transition",
              "scenes": [{
                "title": "S1",
                "durationSeconds": 1.0,
                "transitionOut": "STAR_WIPE",
                "background": {"skyColor": "SKY_BG", "groundColor": "STONE", "groundY": 0.78},
                "subjects": [{
                  "id": "box",
                  "name": "Blue box",
                  "description": "A blue box",
                  "shape": "RECTANGLE",
                  "color": "WATER",
                  "x": 0.5, "y": 0.7, "width": 0.24, "height": 0.14,
                  "motionName": "hold", "motionIntent": "Stay still"
                }]
              }]
            }
        """.trimIndent()
        val err = runCatching { AnimationSceneCardParser.decode(json) }.exceptionOrNull()
        assertNotNull(err)
        assertTrue("Expected interpolated scene number: ${err?.message}", err?.message.orEmpty().contains("Scene 1 "))
        assertFalse("Must not contain literal template syntax.", err?.message.orEmpty().contains("\${sceneIndex"))
    }

    @Test
    fun sceneCardPromptTrimIndentStripsLeadingIndentationCleanly() {
        val prompt = LocalScriptBrain.buildSceneCardPrompt(
            script = "A blue ball bounces twice.",
            fps = 24,
            stage = stage,
            defaultDurationSec = 2.0f,
        )
        assertFalse("First line must not retain 8-space indent bloat.", prompt.startsWith("        "))
        assertTrue("Prompt should stay compact (< 3000 chars), got ${prompt.length}.", prompt.length < 3_000)
    }

    @Test
    fun malformedAndEmptyModelResponsesThrowTypedExceptionWithoutSilentFallback() {
        val blueBoxScript = "A blue rectangular box slides from the left to the right across a flat grey floor, then stops. 2 seconds."
        listOf("", "not json at all", "{\"schemaVersion\": 1, \"scenes\": [").forEach { badRaw ->
            val err = runCatching {
                LocalScriptBrain.buildPlanFromSceneCardResponse(
                    rawResponse = badRaw,
                    script = blueBoxScript,
                    fps = 24,
                    stage = stage,
                    defaultDurationSec = 2.0f,
                )
            }.exceptionOrNull()
            assertTrue("Expected LocalModelStageException for raw='$badRaw', got $err", err is LocalModelStageException)
            val typed = err as LocalModelStageException
            assertEquals(LocalModelStage.MALFORMED_MODEL_OUTPUT, typed.stage)
            assertEquals(LocalModelFailureCategory.MALFORMED_OUTPUT, typed.category)
            assertEquals(LocalModelStage.MALFORMED_MODEL_OUTPUT, LocalScriptBrain.statusSnapshot().stage)
        }
    }

    @Test
    fun inferenceTimeoutIsClassifiedAsTimeoutNotRuntimeIncompatible() = runTest {
        val hangingSession = object : LocalScriptInferenceSession {
            override fun send(prompt: String, callback: LocalScriptInferenceCallback) {}
            override fun cancel() {}
        }
        val err = runCatching {
            collectLocalScriptResponse(hangingSession, "test", timeoutMs = 15L, cancelSettleMs = 50L)
        }.exceptionOrNull()
        assertTrue("Expected LocalModelStageException on timeout, got $err", err is LocalModelStageException)
        val typed = err as LocalModelStageException
        assertEquals(LocalModelStage.INFERENCE_TIMED_OUT, typed.stage)
        assertEquals(LocalModelFailureCategory.INFERENCE_TIMEOUT, typed.category)
        assertTrue(typed.category != LocalModelFailureCategory.RUNTIME_INCOMPATIBLE)
    }

    @Test
    fun rasterSpotCheckPassesForRealMovingAnimationAndVerifiesVisiblePixelMutation() {
        val script = "A blue rectangular box slides from the left to the right across a flat grey floor, then stops. Fixed camera, 2 seconds."
        val plan = requireNotNull(DeterministicSceneCardFallback.tryBuildPlan(script, 24, stage, 2.0f))
        val project = NativeScriptDrawingCompiler.compile(plan)
        val vectorReport = GeneratedAnimationVerifier.verify(plan, project, sourceScript = script)
        assertTrue("Vector QA must pass: ${vectorReport.failures}", vectorReport.passed)

        val rasterReport = GeneratedAnimationVerifier.verifyRenderedOutput(plan, project, vectorReport)
        assertTrue("Raster QA must pass: ${rasterReport.failures}", rasterReport.passed)
        assertEquals(EvidenceStatus.PASSED, rasterReport.evidence.rasterRenderExecution)
        assertEquals(EvidenceStatus.PASSED, rasterReport.evidence.pixelFrameMutation)
        assertEquals(EvidenceStatus.PASSED, rasterReport.evidence.visualQa)
        assertTrue("At least one animated layer must mutate pixels.", rasterReport.mutatedAnimatedLayers.isNotEmpty())
        assertTrue("Every layer must render visible opaque pixels.", rasterReport.visibleOpaquePixelsByLayer.values.all { it > 0 })
    }

    @Test
    fun rasterSpotCheckRejectsFrozenAnimatedSubjectWithZeroPixelMutation() {
        val frozenSlideCard = AnimationSceneCard(
            schemaVersion = 1,
            title = "Frozen slide",
            scenes = listOf(
                AnimationSceneCardScene(
                    title = "Frozen",
                    description = "Slide action with static keyframes.",
                    durationSeconds = 1.0f,
                    background = AnimationSceneCardBackground(ColorRole.SKY_BG, ColorRole.STONE, 0.78f),
                    subjects = listOf(
                        AnimationSceneCardSubject(
                            id = "box",
                            name = "Blue box",
                            description = "A blue rectangular box",
                            shape = AnimationSceneCardShape.RECTANGLE,
                            color = ColorRole.WATER,
                            x = 0.50f, y = 0.70f, width = 0.24f, height = 0.14f,
                            motionName = "slide", motionIntent = "Slides left to right",
                            keyframes = listOf(
                                AnimationSceneCardKeyframe(0f, 0.50f, 0.70f, 0f, 1f, 1f),
                                AnimationSceneCardKeyframe(1f, 0.50f, 0.70f, 0f, 1f, 1f),
                            ),
                        ),
                    ),
                ),
            ),
        )
        val plan = AnimationSceneCardPlanAssembler.assemble(frozenSlideCard, 24, stage)
        val project = NativeScriptDrawingCompiler.compile(plan)
        val rasterReport = GeneratedAnimationVerifier.verifyRenderedOutput(plan, project)
        assertFalse("Frozen animated subject must fail raster pixel mutation check.", rasterReport.passed)
        assertTrue(rasterReport.failures.any { it.startsWith("raster_no_pixel_mutation_box:") })
        assertEquals(EvidenceStatus.FAILED, rasterReport.evidence.pixelFrameMutation)
    }

    @Test
    fun canonicalBlueBallFallsBouncesTwiceAndRollsLeftWithStableIdentityAndVisiblePixels() {
        val card = AnimationSceneCard(
            schemaVersion = 1,
            title = "Blue ball bounce and roll",
            scenes = listOf(
                AnimationSceneCardScene(
                    title = "Bounce and roll left",
                    description = "A blue ball falls onto the ground, bounces twice, and rolls to the left.",
                    durationSeconds = 2.0f,
                    background = AnimationSceneCardBackground(ColorRole.SKY_BG, ColorRole.STONE, 0.80f),
                    subjects = listOf(
                        AnimationSceneCardSubject(
                            id = "blue_ball",
                            name = "Blue ball",
                            description = "A solid blue round ball",
                            shape = AnimationSceneCardShape.BALL,
                            color = ColorRole.WATER,
                            x = 0.74f, y = 0.22f, width = 0.12f, height = 0.12f,
                            motionName = "bounce",
                            motionIntent = "Falls onto the ground, bounces twice, and rolls to the left",
                            keyframes = emptyList(),
                            bounceCount = 2,
                            actions = listOf(
                                AnimationSceneCardAction(
                                    action = "bounce",
                                    startProgress = 0.0f,
                                    endProgress = 0.62f,
                                    fromX = 0.74f, fromY = 0.22f,
                                    toX = 0.74f, toY = 0.74f,
                                    bounceCount = 2,
                                ),
                                AnimationSceneCardAction(
                                    action = "roll",
                                    startProgress = 0.62f,
                                    endProgress = 0.90f,
                                    fromX = 0.74f, fromY = 0.74f,
                                    toX = 0.24f, toY = 0.74f,
                                    direction = "RIGHT_TO_LEFT",
                                ),
                                AnimationSceneCardAction(
                                    action = "stop_and_hold",
                                    startProgress = 0.90f,
                                    endProgress = 1.0f,
                                    fromX = 0.24f, fromY = 0.74f,
                                    toX = 0.24f, toY = 0.74f,
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        )
        val script = "A blue ball falls onto the ground, bounces twice, and rolls to the left."
        val plan = AnimationSceneCardPlanAssembler.assemble(card, 24, stage)
        AnimationProductionPlanValidator.requireValid(plan)
        assertEquals("Exactly one subject entity (plus background) must exist.", 2, plan.subjects.size)
        val ball = plan.subjects.single { it.id == "blue_ball" }
        assertEquals(ColorRole.WATER, ball.drawingBlueprint!!.parts.first().fillRole)

        val project = NativeScriptDrawingCompiler.compile(plan)
        val vectorReport = GeneratedAnimationVerifier.verify(plan, project, sourceScript = script)
        assertTrue("Vector QA must pass: ${vectorReport.failures}", vectorReport.passed)
        val rasterReport = GeneratedAnimationVerifier.verifyRenderedOutput(plan, project, vectorReport)
        assertTrue("Raster QA must pass: ${rasterReport.failures}", rasterReport.passed)

        val ballLayer = project.layerNames.entries.single { it.value.startsWith("Blue ball") }.key
        val startBox = GeneratedAnimationVerifier.layerBoundingBox(project, 0, ballLayer)!!
        val endBox = GeneratedAnimationVerifier.layerBoundingBox(project, 47, ballLayer)!!
        assertTrue("Ball must end well to the left of its start position.", (endBox[0] + endBox[2]) < (startBox[0] + startBox[2]) - 0.6f)
        assertTrue("Ball must hold final position.", GeneratedAnimationVerifier.isLayerHeld(project, ballLayer, 44, 47))
    }
}
