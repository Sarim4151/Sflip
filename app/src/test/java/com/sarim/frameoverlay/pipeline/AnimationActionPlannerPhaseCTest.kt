package com.sarim.frameoverlay.pipeline

import com.sarim.frameoverlay.generation.ArtworkGenerationProviderKind
import com.sarim.frameoverlay.generation.CharacterDesignSpec
import com.sarim.frameoverlay.generation.CharacterIdentityRecord
import com.sarim.frameoverlay.generation.CharacterPaletteSwatch
import com.sarim.frameoverlay.generation.CharacterSheetKind
import com.sarim.frameoverlay.generation.EnvironmentDesignSpec
import com.sarim.frameoverlay.generation.EnvironmentKitRecord
import com.sarim.frameoverlay.generation.EnvironmentLayerRole
import com.sarim.frameoverlay.generation.EnvironmentLayerSpec
import com.sarim.frameoverlay.generation.EnvironmentMotionType
import com.sarim.frameoverlay.generation.PropSpec
import com.sarim.frameoverlay.generation.StoredCharacterAsset
import com.sarim.frameoverlay.generation.StoredEnvironmentAsset
import com.sarim.frameoverlay.model.AnimationProductionPlanValidator
import com.sarim.frameoverlay.model.AnimationStage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AnimationActionPlannerPhaseCTest {

    private fun sampleCharacter(): CharacterIdentityRecord = CharacterIdentityRecord(
        spec = CharacterDesignSpec(
            id = "young-scientist",
            name = "Ren",
            hair = "messy black hair",
            facialFeatures = "bright expressive dark eyes",
            clothing = "off-white lab coat over blue shirt",
        ),
        paletteSwatches = listOf(CharacterPaletteSwatch("primary", 0xFFF0ECE0.toInt())),
        assets = mapOf(
            CharacterSheetKind.FRONT_VIEW to StoredCharacterAsset(
                assetId = "young-scientist-front-view",
                sheetKind = CharacterSheetKind.FRONT_VIEW,
                relativePath = "characters/young-scientist/front_view.png",
                mimeType = "image/png",
                widthPx = 512,
                heightPx = 512,
                sha256 = "a".repeat(64),
                providerKind = ArtworkGenerationProviderKind.CLOUD_GEMINI,
                providerId = "cloud-gemini-image",
                modelId = "gemini-2.5-flash-image-preview",
                aiDisclosure = "AI-generated via Gemini",
            ),
        ),
    )

    private fun sampleEnvironment(): EnvironmentKitRecord = EnvironmentKitRecord(
        spec = EnvironmentDesignSpec(
            id = "magical-forest",
            name = "Magical Forest",
            layers = listOf(
                EnvironmentLayerSpec("sky", "Twilight Sky", EnvironmentLayerRole.SKY, 0, "Deep twilight forest sky", false, EnvironmentMotionType.STATIC),
                EnvironmentLayerSpec("trees", "Swaying Trees", EnvironmentLayerRole.TREES_FOLIAGE, 1, "Mossy forest trees with moving leaves", true, EnvironmentMotionType.WIND_SWAY),
                EnvironmentLayerSpec("spores", "Glowing Spores", EnvironmentLayerRole.LIGHTING_ATMOSPHERE, 2, "Floating bioluminescent pollen", true, EnvironmentMotionType.PARTICLE_FLOAT),
            ),
            props = listOf(
                PropSpec("glowing-flower", "Glowing Flower", "Luminous crystal blossom", true, EnvironmentMotionType.LIGHT_PULSE),
            ),
        ),
        layerAssets = mapOf(
            "sky" to StoredEnvironmentAsset("magical-forest-layer-sky", "sky", false, "sky", "environments/magical-forest/layers/sky.png", "image/png", 1280, 720, "b".repeat(64), ArtworkGenerationProviderKind.CLOUD_GEMINI, "cloud-gemini-image", "gemini-2.5-flash-image-preview", "AI-generated"),
            "trees" to StoredEnvironmentAsset("magical-forest-layer-trees", "trees", false, "trees_foliage", "environments/magical-forest/layers/trees.png", "image/png", 1280, 720, "c".repeat(64), ArtworkGenerationProviderKind.CLOUD_GEMINI, "cloud-gemini-image", "gemini-2.5-flash-image-preview", "AI-generated"),
            "spores" to StoredEnvironmentAsset("magical-forest-layer-spores", "spores", false, "lighting_atmosphere", "environments/magical-forest/layers/spores.png", "image/png", 1280, 720, "d".repeat(64), ArtworkGenerationProviderKind.CLOUD_GEMINI, "cloud-gemini-image", "gemini-2.5-flash-image-preview", "AI-generated"),
        ),
        propAssets = emptyMap(),
    )

    @Test
    fun parsesScientistMagicalForestBriefIntoWalkKneelExamineReachWithEightPoseWalkCycleAndAnimatedEnvironment() {
        val brief = "Create a beautiful anime-style young scientist with messy black hair, an off-white lab coat, " +
            "and a blue shirt. He enters a magical forest, walks towards a glowing flower, kneels down, " +
            "examines it, becomes surprised, and gently touches it."

        val result = AnimationActionPlanner.buildProductionPlan(
            planId = "scientist-forest-1",
            title = "Scientist & Glowing Flower",
            brief = brief,
            character = sampleCharacter(),
            environment = sampleEnvironment(),
            fps = 12,
            totalFrames = 96,
            stage = AnimationStage(1280, 720),
            cadence = TimingCadence.TWOS,
        )

        // Must pass strict AnimationProductionPlanValidator
        AnimationProductionPlanValidator.requireValid(result.plan)

        // Must detect all 4 story beats: walk, kneel, examine/surprise, reach/touch
        val actionNames = result.plan.actions.map { it.actionName }
        assertEquals(listOf("walk_cycle", "kneel_down", "examine_and_react", "reach_and_touch"), actionNames)

        // Every planned key pose now carries a non-empty, action-specific drawing guide.
        val plannedKeyPoses = result.plan.actions.flatMap { it.keyPoses }
        assertTrue(plannedKeyPoses.isNotEmpty())
        assertTrue(plannedKeyPoses.all { it.jointTransforms.size == 14 })
        assertTrue("Different poses must carry distinct landmark geometry",
            plannedKeyPoses.map { it.jointTransforms }.distinct().size > 4)

        // Walk cycle must expand into full Contact/Down/Passing/Up poses (not a static sliding image)
        val walkPoses = result.poseBeats.filter { it.poseDescription.contains("walk ") }
        assertEquals(8, walkPoses.size)
        val walkPrinciples = walkPoses.map { it.principle }.toSet()
        assertTrue(AnimationPrincipleTag.CONTACT in walkPrinciples)
        assertTrue(AnimationPrincipleTag.DOWN in walkPrinciples)
        assertTrue(AnimationPrincipleTag.PASSING in walkPrinciples)
        assertTrue(AnimationPrincipleTag.UP in walkPrinciples)

        // Character cels must have multiple successive scheduled drawings (not 1 static image across 96 frames)
        val charCels = result.plan.cels.filter { it.layerId == "layer-char-young-scientist" }
        assertTrue("Expected >10 successive character cels, got ${charCels.size}", charCels.size > 10)

        // Animated environment layers (WIND_SWAY trees + PARTICLE_FLOAT spores) emit animated multi-cel cycles
        assertTrue("Expected animated environment beats", result.environmentBeats.size >= 16)
        assertTrue(result.environmentBeats.any { it.motionType == EnvironmentMotionType.WIND_SWAY })
        assertTrue(result.environmentBeats.any { it.motionType == EnvironmentMotionType.PARTICLE_FLOAT })
    }

    @Test
    fun longFormBriefSlicesCleanlyIntoSafeThousandFrameNativeSegments() {
        val result = AnimationActionPlanner.buildProductionPlan(
            planId = "long-form-forest",
            title = "Extended Forest Sequence",
            brief = "He walks through the forest, kneels down, examines the glowing flower, and touches it.",
            character = sampleCharacter(),
            environment = sampleEnvironment(),
            fps = 12,
            totalFrames = 2_400,
            stage = AnimationStage(1280, 720),
            cadence = TimingCadence.THREES,
        )

        AnimationProductionPlanValidator.requireValid(result.plan)
        val segments = result.timelineSegments
        assertTrue("2400 frames requires at least 3 native segments", segments.size >= 3)
        assertEquals(0, segments.first().startFrame)
        assertEquals(2_400, segments.last().endFrameExclusive)
        segments.forEachIndexed { idx, seg ->
            assertTrue("Segment $idx exceeds 1000-frame CelExposureIndex limit", seg.frameCount in 1..AutomaticFrameScheduler.NATIVE_CEL_EXPOSURE_MAX_FRAMES)
            if (idx > 0) {
                assertEquals("Segments must be contiguous", segments[idx - 1].endFrameExclusive, seg.startFrame)
            }
        }
    }
}
