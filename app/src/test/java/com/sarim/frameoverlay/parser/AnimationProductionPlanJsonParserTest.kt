package com.sarim.frameoverlay.parser

import com.sarim.frameoverlay.model.AnimationActionPlan
import com.sarim.frameoverlay.model.AnimationAssetOrigin
import com.sarim.frameoverlay.model.AnimationAssetPlan
import com.sarim.frameoverlay.model.AnimationAudioClipPlan
import com.sarim.frameoverlay.model.AnimationCelPlan
import com.sarim.frameoverlay.model.AnimationKeyPosePlan
import com.sarim.frameoverlay.model.AnimationLayerPlan
import com.sarim.frameoverlay.model.AnimationMethod
import com.sarim.frameoverlay.model.AnimationProductionPlan
import com.sarim.frameoverlay.model.AnimationScenePlan
import com.sarim.frameoverlay.model.AnimationShotPlan
import com.sarim.frameoverlay.model.AnimationStage
import com.sarim.frameoverlay.model.AnimationSubjectPlan
import com.sarim.frameoverlay.model.AnimationTransform2D
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AnimationProductionPlanJsonParserTest {

    private fun samplePlan() = AnimationProductionPlan(
        id = "plan-portrait-1",
        name = "Lantern Moth",
        fps = 12,
        stage = AnimationStage(1080, 1920),
        totalFrames = 24,
        styleProfile = "hand-drawn 2D anime, warm lantern lighting",
        scenes = listOf(AnimationScenePlan("scene-1", "Lantern Alley", 0, 24)),
        shots = listOf(AnimationShotPlan("shot-1", "scene-1", 0, 24, "Medium shot of lantern and moth", "slow push-in")),
        subjects = listOf(
            AnimationSubjectPlan(
                id = "moth-1",
                name = "Brass Moth",
                kind = "creature",
                species = "mechanical moth",
                visualIdentity = "Four amber-veined wings, brass thorax, glowing blue eyes.",
                animationMethod = AnimationMethod.FRAME_BY_FRAME,
                continuityLocks = listOf("wing pattern", "eye glow"),
            )
        ),
        assets = listOf(
            AnimationAssetPlan(
                id = "cel-art-1",
                role = "original-character-cel",
                mimeType = "image/png",
                origin = AnimationAssetOrigin.USER_CREATED,
                relativePath = "cels/moth-01.png",
            ),
            AnimationAssetPlan(
                id = "bgm-1",
                role = "background-music",
                mimeType = "audio/wav",
                origin = AnimationAssetOrigin.USER_CREATED,
                relativePath = "audio/night-bgm.wav",
            ),
        ),
        layers = listOf(
            AnimationLayerPlan("layer-bg", "Background", 0, "background"),
            AnimationLayerPlan("layer-moth", "Brass Moth", 1, "character", "moth-1"),
        ),
        cels = listOf(
            AnimationCelPlan("cel-1", "layer-moth", 0, 12, "moth-1", assetId = "cel-art-1"),
            AnimationCelPlan("cel-2", "layer-moth", 12, 24, "moth-1", artworkBrief = "Wings sweep downward with soft motion blur."),
        ),
        actions = listOf(
            AnimationActionPlan(
                id = "hover-1",
                sceneId = "scene-1",
                shotId = "shot-1",
                subjectId = "moth-1",
                startFrame = 0,
                endFrameExclusive = 24,
                actionName = "hover",
                motionIntent = "Gentle vertical bob with delayed wing tips.",
                method = AnimationMethod.FRAME_BY_FRAME,
                keyPoses = listOf(
                    AnimationKeyPosePlan(
                        frameIndex = 0,
                        description = "Wings raised",
                        expression = "alert",
                        artworkAssetId = "cel-art-1",
                        jointTransforms = mapOf("left-wing" to AnimationTransform2D(1.5f, -2.0f, rotationDegrees = 18f)),
                    ),
                ),
            )
        ),
        audioClips = listOf(
            AnimationAudioClipPlan("clip-bgm", "bgm-1", 0, 24, 0, "Background Music: Night Alley")
        ),
    )

    @Test
    fun roundTripsProductionPlanJsonPreservingAllFields() {
        val original = samplePlan()
        val jsonText = AnimationProductionPlanJsonParser.toJson(original).toString(2)
        assertTrue(AnimationProductionPlanJsonParser.isProductionPlanJson(jsonText))
        val parsed = AnimationProductionPlanJsonParser.parse(jsonText)
        assertEquals(original, parsed)
    }

    @Test
    fun decodeSeparatesValidJsonSyntaxFromInvalidSceneSchema() {
        val modelJson = """
            {
              "schemaVersion": 1,
              "id": "local_script_plan",
              "name": "Script Animation",
              "fps": 24,
              "stage": {"widthPx": 1920, "heightPx": 1080},
              "totalFrames": 12,
              "scenes": [{
                "sceneId": "scene_001",
                "shotId": "shot_001",
                "duration": 1.0,
                "shots": []
              }]
            }
        """.trimIndent()

        val decoded = AnimationProductionPlanJsonParser.decode(modelJson)
        assertEquals("", decoded.scenes.single().id)
        assertEquals("", decoded.scenes.single().title)
        assertEquals(-1, decoded.scenes.single().startFrame)
        assertEquals(-1, decoded.scenes.single().endFrameExclusive)

        try {
            AnimationProductionPlanJsonParser.parse(modelJson)
            fail("Expected schema validation to reject the model's alternate scene fields.")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("BLANK_SCENE_ID"))
            assertTrue(expected.message.orEmpty().contains("BLANK_SCENE_TITLE"))
            assertTrue(expected.message.orEmpty().contains("INVALID_FRAME_RANGE"))
        }
    }

    @Test
    fun distinguishesLegacyVectorProjectJsonFromProductionPlanJson() {
        val legacyVectorJson = """{"name":"Legacy","fps":24,"frames":[]}"""
        assertFalse(AnimationProductionPlanJsonParser.isProductionPlanJson(legacyVectorJson))
        assertFalse(AnimationProductionPlanJsonParser.isProductionPlanJson("plain script text"))
    }

    @Test
    fun failsClosedWhenPlanViolatesValidatorInvariants() {
        val invalid = samplePlan().copy(fps = 0)
        val jsonText = AnimationProductionPlanJsonParser.toJson(invalid).toString()
        try {
            AnimationProductionPlanJsonParser.parse(jsonText)
            fail("Expected invalid FPS production plan to fail closed.")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("INVALID_FPS"))
        }
    }

    @Test
    fun summarizeDistinguishesPendingBriefsFromNativeImportReadyPlans() {
        val pendingPlan = samplePlan()
        val pendingSummary = AnimationProductionPlanJsonParser.summarize(pendingPlan)
        assertEquals(1, pendingSummary.readyAssetCelCount)
        assertEquals(1, pendingSummary.pendingBriefCelCount)
        assertEquals(22, pendingSummary.heldExposureFrames)
        assertFalse(pendingSummary.nativeImportReady)
        assertTrue(pendingSummary.nativeImportBlockReason.orEmpty().contains("artwork asset"))

        val readyPlan = pendingPlan.copy(
            cels = listOf(pendingPlan.cels.first())
        )
        val readySummary = AnimationProductionPlanJsonParser.summarize(readyPlan)
        assertEquals(1, readySummary.readyAssetCelCount)
        assertEquals(0, readySummary.pendingBriefCelCount)
        assertTrue(readySummary.nativeImportReady)
    }
}
