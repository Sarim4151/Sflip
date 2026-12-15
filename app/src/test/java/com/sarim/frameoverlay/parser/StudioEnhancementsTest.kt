package com.sarim.frameoverlay.parser

import com.sarim.frameoverlay.model.AnimationLayerRouting
import com.sarim.frameoverlay.model.AnimationStage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Unit and Robolectric tests covering Sflip's studio enhancements:
 * - Animate on 2s (classic 2D cadence halving unique cel drawings while preserving resting pose)
 * - Grounded contact shadows on a dedicated editable layer right above Background
 * - Deterministic Kotlin coreference & ambiguity analyzer
 * - Fast low-res storyboard preview strip (pre-import verification)
 * - 3-script on-device benchmark suite & ultra-compact Pass-1 cast extraction prompt
 */
@RunWith(RobolectricTestRunner::class)
class StudioEnhancementsTest {
    private val stage = AnimationStage(1920, 1080)

    @Test
    fun animateOnTwosHalvesUniqueDrawingCountWhilePreservingFinalRestingPose() {
        val script = "A blue rectangular box slides from the left to the right across a flat grey floor, then stops. Fixed camera, 2 seconds."
        val plan = requireNotNull(DeterministicSceneCardFallback.tryBuildPlan(script, 24, stage, 2.0f))

        val onesProject = NativeScriptDrawingCompiler.compile(plan, animateOnTwos = false, includeContactShadows = false)
        val twosProject = NativeScriptDrawingCompiler.compile(plan, animateOnTwos = true, includeContactShadows = false)

        assertEquals(onesProject.frames.size, twosProject.frames.size)
        // layerNames is keyed by 1-based native layer index.
        val boxLayer = twosProject.layerNames.entries
            .firstOrNull { !it.value.contains("background", ignoreCase = true) }?.key
        assertTrue("Expected subject layer in project: ${twosProject.layerNames}", boxLayer != null)

        // LayerContent is a data class, so equality is an exact per-cel geometry signature.
        val onesSignatures = onesProject.frames.map { frame ->
            AnimationLayerRouting.contentForLayer(frame, boxLayer!!)
        }
        val twosSignatures = twosProject.frames.map { frame ->
            AnimationLayerRouting.contentForLayer(frame, boxLayer!!)
        }

        val onesDistinct = onesSignatures.distinct().size
        val twosDistinct = twosSignatures.distinct().size
        assertTrue(
            "Animate on 2s should meaningfully reduce unique cel drawings (ones=$onesDistinct, twos=$twosDistinct)",
            twosDistinct < onesDistinct && twosDistinct <= (onesDistinct / 2) + 2,
        )
        // Even/odd pairs should share identical geometry on 2s (except possibly final resting frame)
        assertEquals(twosSignatures[0], twosSignatures[1])
        assertEquals(twosSignatures[2], twosSignatures[3])
        // Final frame must preserve the exact resting pose of the 1s animation
        assertEquals(onesSignatures.last(), twosSignatures.last())

        val qa = GeneratedAnimationVerifier.verify(plan, twosProject, script)
        assertTrue("Animate on 2s output must still pass vector QA: ${qa.failures}", qa.passed)
    }

    @Test
    fun contactShadowsProjectOntoGroundAndShrinkWithElevation() {
        val script = "A small red ball falls straight down onto a flat grey floor, bounces once, and stops. Fixed camera, 2 seconds."
        val plan = requireNotNull(DeterministicSceneCardFallback.tryBuildPlan(script, 24, stage, 2.0f))

        val project = NativeScriptDrawingCompiler.compile(plan, animateOnTwos = false, includeContactShadows = true)
        val shadowLayerIndex = project.layerNames.entries
            .single { it.value.contains("Contact Shadows", ignoreCase = true) }.key
        val topBackgroundLayer = project.layerNames.entries
            .filter { it.value.endsWith("background", ignoreCase = true) }
            .maxOf { it.key }
        assertEquals(
            "Contact Shadows layer should sit directly above the topmost Background layer: ${project.layerNames}",
            topBackgroundLayer + 1,
            shadowLayerIndex,
        )

        val firstFrameShadows = AnimationLayerRouting.contentForLayer(project.frames.first(), shadowLayerIndex)
        assertTrue("Expected shadow fill geometry on first frame", firstFrameShadows.fills.isNotEmpty())

        val widthsByFrame = project.frames.map { frame ->
            // Fills are single seed points; the shadow ellipse geometry lives in its contour stroke.
            val contours = AnimationLayerRouting.contentForLayer(frame, shadowLayerIndex).strokes
            val xs = contours.flatMap { stroke -> stroke.points.map { it.x } }
            if (xs.isEmpty()) 0f else (xs.maxOrNull() ?: 0f) - (xs.minOrNull() ?: 0f)
        }
        val minShadowWidth = widthsByFrame.minOrNull() ?: 0f
        val maxShadowWidth = widthsByFrame.maxOrNull() ?: 0f
        assertTrue(
            "Contact shadow should widen near ground impact and narrow when elevated (min=$minShadowWidth, max=$maxShadowWidth)",
            maxShadowWidth > minShadowWidth * 1.15f,
        )

        val qa = GeneratedAnimationVerifier.verify(plan, project, script)
        assertTrue("Contact shadow layer must not break subject-layer mapping or QA: ${qa.failures}", qa.passed)
    }

    @Test
    fun coreferenceResolverLinksUnambiguousPronounsAndFlagsAmbiguity() {
        val clearScript = "A small orange cat walks into the garden, then it sits still."
        val clearAnalysis = ScriptCoreferenceResolver.analyze(clearScript)
        assertEquals(1, clearAnalysis.entities.size)
        assertTrue("Expected resolved reference 'it' -> 'cat'", clearAnalysis.resolvedReferences.any { it.token == "it" && it.targetNoun == "cat" })
        assertTrue("Unambiguous pronoun should produce zero warnings", clearAnalysis.ambiguityWarnings.isEmpty())

        val ambiguousScript = "A boy meets a girl near a tree, and he waves while she smiles, then it falls."
        val ambiguousAnalysis = ScriptCoreferenceResolver.analyze(ambiguousScript)
        assertTrue(
            "Expected pronoun resolution for gendered pronouns 'he'/'she'",
            ambiguousAnalysis.resolvedReferences.any { it.token == "he" && it.targetNoun == "boy" } &&
                ambiguousAnalysis.resolvedReferences.any { it.token == "she" && it.targetNoun == "girl" },
        )

        val twoObjectsScript = "A red ball rolls past a blue box, then it bounces."
        val twoObjectsAnalysis = ScriptCoreferenceResolver.analyze(twoObjectsScript)
        assertTrue(
            "Expected ambiguity warning when 'it' follows two inanimate objects",
            twoObjectsAnalysis.ambiguityWarnings.isNotEmpty(),
        )
    }

    @Test
    fun storyboardPreviewGeneratorRendersDistinctThumbnailsWithVisibleArtwork() {
        val script = "A blue rectangular box slides from the left to the right across a flat grey floor, then stops. Fixed camera, 2 seconds."
        val plan = requireNotNull(DeterministicSceneCardFallback.tryBuildPlan(script, 24, stage, 2.0f))
        val project = NativeScriptDrawingCompiler.compile(plan, animateOnTwos = false, includeContactShadows = true)

        val strip = StoryboardPreviewGenerator.renderStrip(project, maxThumbnails = 5, width = 240, height = 135)
        try {
            assertEquals(5, strip.size)
            assertEquals(0, strip.first().frameIndex)
            assertEquals(project.frames.lastIndex, strip.last().frameIndex)
            strip.forEach { sample ->
                assertEquals(240, sample.bitmap.width)
                assertEquals(135, sample.bitmap.height)
                var opaqueCount = 0
                for (y in 0 until sample.bitmap.height step 4) {
                    for (x in 0 until sample.bitmap.width step 4) {
                        if ((sample.bitmap.getPixel(x, y) ushr 24) > 0) opaqueCount++
                    }
                }
                assertTrue("Expected visible rendered pixels in preview frame ${sample.frameIndex}", opaqueCount > 50)
            }
            // First and last frames must differ visually since the box slid across the floor
            val firstBmp = strip.first().bitmap
            val lastBmp = strip.last().bitmap
            var diffPixels = 0
            for (y in 0 until firstBmp.height step 4) {
                for (x in 0 until firstBmp.width step 4) {
                    if (firstBmp.getPixel(x, y) != lastBmp.getPixel(x, y)) diffPixels++
                }
            }
            assertTrue("Expected visual motion difference between first and last storyboard frame", diffPixels > 10)
        } finally {
            strip.forEach { if (!it.bitmap.isRecycled) it.bitmap.recycle() }
        }
    }

    @Test
    fun benchmarkSuiteProvidesThreeCanonicalScriptsCoveringSingleMultiAndNegatedConstraints() {
        val suite = LocalScriptBrain.benchmarkSuite()
        assertEquals(3, suite.size)
        assertEquals(3, suite.map { it.id }.distinct().size)
        assertTrue(suite.any { it.script.contains("Do not move left to right", ignoreCase = true) })
        assertTrue(suite.any { it.script.contains("blue rectangular box", ignoreCase = true) })
        assertTrue(suite.any { it.script.contains("boy", ignoreCase = true) && it.script.contains("tree", ignoreCase = true) })
    }

    @Test
    fun castExtractionPromptIsUltraCompactAndFreeOfCopyBait() {
        val prompt = LocalScriptBrain.buildCastExtractionPrompt(
            "A small orange cat walks into a garden, notices a butterfly, and jumps onto a stone.",
        )
        assertTrue("Cast extraction prompt must stay compact (< 600 chars)", prompt.length < 600)
        assertTrue("Cast extraction prompt should ask for JSON subjects", prompt.contains("\"subjects\""))
        assertFalse("Must not leak example copy-bait like 'red ball'", prompt.contains("red ball", ignoreCase = true))
        assertFalse("Must not leak example copy-bait like 'blue box'", prompt.contains("blue box", ignoreCase = true))
    }
}
