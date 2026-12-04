package com.sarim.frameoverlay.parser

import android.graphics.Bitmap
import android.graphics.Color
import com.donnclab.kinetiframe.KinetiFrameApplication
import com.donnclab.kinetiframe.actors.domain.PerformanceEvaluator
import com.donnclab.kinetiframe.core.actor.document.ActorManifest
import com.donnclab.kinetiframe.core.actor.motion.CurveInterpolation
import com.donnclab.kinetiframe.core.actor.motion.PerformancePlayback
import com.donnclab.kinetiframe.core.contracts.StoreResult
import com.donnclab.kinetiframe.studio.render.CompositorOptions
import com.donnclab.kinetiframe.studio.render.FrameCacheManager
import com.donnclab.kinetiframe.studio.render.ProjectFrameCompositor
import com.sarim.frameoverlay.model.AnimationActionPlan
import com.sarim.frameoverlay.model.AnimationAssetOrigin
import com.sarim.frameoverlay.model.AnimationAssetPlan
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
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = KinetiFrameApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KinetiFrameRiggedActorAdapterTest {

    private fun hasColorNear(pixels: IntArray, target: Int, tolerance: Int = 2): Boolean {
        val tr = Color.red(target)
        val tg = Color.green(target)
        val tb = Color.blue(target)
        return pixels.any { px ->
            Color.alpha(px) >= 250 &&
                kotlin.math.abs(Color.red(px) - tr) <= tolerance &&
                kotlin.math.abs(Color.green(px) - tg) <= tolerance &&
                kotlin.math.abs(Color.blue(px) - tb) <= tolerance
        }
    }

    private fun writeSolidPng(file: File, width: Int, height: Int, color: Int) {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        try {
            FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally {
            bitmap.recycle()
        }
    }

    private fun dragonRigDefinition() = KinetiFrameRigDefinition(
        schemaVersion = KinetiFrameRigDefinition.CURRENT_SCHEMA_VERSION,
        templateId = ActorManifest.CUSTOM_TEMPLATE_ID,
        displayName = "Sky Dragon",
        bones = listOf(
            KinetiFrameRigBoneSpec(
                id = "dragon_core",
                name = "Dragon Core",
                parentId = null,
                length = 120f,
                x = 160f,
                y = 120f,
                drawOrder = 1,
                artworkAssetId = "dragon-body",
                pivotX = 24f,
                pivotY = 24f,
                variants = listOf(
                    KinetiFrameRigVariantSpec(
                        id = "roar",
                        name = "Roar Pose",
                        artworkAssetId = "dragon-body-roar",
                        pivotX = 24f,
                        pivotY = 24f,
                    ),
                ),
            ),
            KinetiFrameRigBoneSpec(
                id = "wing_fin_left",
                name = "Left Wing Fin",
                parentId = "dragon_core",
                length = 90f,
                x = 20f,
                y = -15f,
                rotationDegrees = -10f,
                drawOrder = 2,
                artworkAssetId = "dragon-wing",
                pivotX = 8f,
                pivotY = 16f,
            ),
        ),
        placement = KinetiFrameRigPlacementSpec(
            zIndex = 5,
            playback = PerformancePlayback.END_HOLD,
            poseInterpolation = CurveInterpolation.LINEAR,
        ),
    )

    private fun mixedDragonPlan() = AnimationProductionPlan(
        id = "mixed-dragon-1",
        name = "Sky Dragon Flight",
        fps = 12,
        stage = AnimationStage(320, 240),
        totalFrames = 6,
        scenes = listOf(AnimationScenePlan("scene-1", "Cloud Glider", 0, 6)),
        shots = listOf(AnimationShotPlan("shot-1", "scene-1", 0, 6, "Dragon glides across sky")),
        subjects = listOf(
            AnimationSubjectPlan(
                id = "dragon-1",
                name = "Aurelia",
                kind = "creature",
                species = "dragon",
                visualIdentity = "Crimson scaled sky dragon with articulated wings.",
                animationMethod = AnimationMethod.HYBRID,
                rigDefinitionAssetId = "dragon-rig-json",
            ),
        ),
        assets = listOf(
            AnimationAssetPlan("sky-bg", "background-cel", "image/png", AnimationAssetOrigin.USER_CREATED, relativePath = "bg/sky.png"),
            AnimationAssetPlan("dragon-rig-json", "rig-definition", "application/json", AnimationAssetOrigin.USER_CREATED, relativePath = "rigs/dragon.json"),
            AnimationAssetPlan("dragon-body", "rig-part", "image/png", AnimationAssetOrigin.USER_CREATED, relativePath = "rigs/body.png"),
            AnimationAssetPlan("dragon-body-roar", "rig-variant", "image/png", AnimationAssetOrigin.USER_CREATED, relativePath = "rigs/body-roar.png"),
            AnimationAssetPlan("dragon-wing", "rig-part", "image/png", AnimationAssetOrigin.USER_CREATED, relativePath = "rigs/wing.png"),
        ),
        layers = listOf(
            AnimationLayerPlan("bg-layer", "Sky Background", 0, "background"),
        ),
        cels = listOf(
            AnimationCelPlan("bg-cel-1", "bg-layer", 0, 6, assetId = "sky-bg"),
        ),
        actions = listOf(
            AnimationActionPlan(
                id = "dragon-glide",
                sceneId = "scene-1",
                shotId = "shot-1",
                subjectId = "dragon-1",
                startFrame = 0,
                endFrameExclusive = 6,
                actionName = "glide and roar",
                motionIntent = "Dragon glides right with wing downstroke and switches to roar artwork.",
                method = AnimationMethod.RIGGED,
                keyPoses = listOf(
                    AnimationKeyPosePlan(
                        frameIndex = 0,
                        description = "Gliding start pose",
                        jointTransforms = mapOf(
                            "dragon_core" to AnimationTransform2D(x = 0f, y = 0f, rotationDegrees = 0f),
                            "wing_fin_left" to AnimationTransform2D(x = 0f, y = 0f, rotationDegrees = -25f),
                        ),
                    ),
                    AnimationKeyPosePlan(
                        frameIndex = 4,
                        description = "Roar and wing downstroke",
                        expression = "roar",
                        jointTransforms = mapOf(
                            "dragon_core" to AnimationTransform2D(x = 60f, y = -12f, rotationDegrees = 8f),
                            "wing_fin_left" to AnimationTransform2D(x = 0f, y = 0f, rotationDegrees = 35f),
                        ),
                    ),
                ),
            ),
        ),
    )

    @Test
    fun importsMixedRiggedNonHumanActorAndRasterCelsWithReopenAndNativeCompositeRender() = runBlocking {
        val app = RuntimeEnvironment.getApplication() as KinetiFrameApplication
        val root = Files.createTempDirectory("sflip-mixed-rig").toFile()
        val skyPng = File(root, "sky.png")
        val bodyPng = File(root, "body.png")
        val bodyRoarPng = File(root, "body-roar.png")
        val wingPng = File(root, "wing.png")
        val rigJson = File(root, "dragon.json")

        writeSolidPng(skyPng, 320, 240, Color.rgb(30, 60, 140))
        writeSolidPng(bodyPng, 48, 48, Color.RED)
        writeSolidPng(bodyRoarPng, 48, 48, Color.YELLOW)
        writeSolidPng(wingPng, 64, 32, Color.GREEN)
        rigJson.writeText(KinetiFrameRigDefinitionParser.toJson(dragonRigDefinition()).toString(2), Charsets.UTF_8)

        val resolver = AnimationAssetResolver { asset ->
            when (asset.id) {
                "sky-bg" -> skyPng
                "dragon-rig-json" -> rigJson
                "dragon-body" -> bodyPng
                "dragon-body-roar" -> bodyRoarPng
                "dragon-wing" -> wingPng
                else -> error("Unexpected asset: ${asset.id}")
            }
        }

        var importedProjectId: String? = null
        val createdActors = mutableListOf<String>()
        try {
            val result = KinetiFrameProductionPlanImporter.importPlan(app, mixedDragonPlan(), resolver)
            importedProjectId = result.projectId
            assertEquals(1, result.importedCels)
            assertEquals(5, result.heldExposureFrames)
            assertEquals(1, result.importedActors)
            assertEquals(1, result.importedPerformances)
            assertEquals(1, result.importedActorPlacements)

            val reopened = when (val openResult = app.container.projectOpener.open(result.projectId, null)) {
                is StoreResult.Value -> openResult.value
                is StoreResult.Failure -> throw AssertionError(openResult.message, openResult.cause)
            }
            assertEquals(1, reopened.project.actorPlacements.size)
            val placement = reopened.project.actorPlacements.values.single()
            createdActors += placement.actorId
            assertEquals(0, placement.startFrame)
            assertEquals(6, placement.durationFrames)
            assertEquals(5, placement.zIndex)

            val (manifest, revision) = when (val loaded = app.container.actors.load(placement.actorId)) {
                is StoreResult.Value -> loaded.value
                is StoreResult.Failure -> throw AssertionError(loaded.message, loaded.cause)
            }
            assertEquals(ActorManifest.CUSTOM_TEMPLATE_ID, manifest.templateId)
            assertEquals(setOf("dragon_core", "wing_fin_left"), revision.sceneGraph.bones.keys)
            assertTrue(revision.artworkAssetPaths.containsKey("dragon_core"))
            assertTrue(revision.artworkAssetPaths.containsKey("dragon_core#roar"))
            assertTrue(revision.artworkAssetPaths.containsKey("wing_fin_left"))

            val performance = when (val loaded = app.container.performances.load(result.projectId, placement.performanceId)) {
                is StoreResult.Value -> loaded.value
                is StoreResult.Failure -> throw AssertionError(loaded.message, loaded.cause)
            }
            assertEquals(2, performance.poseKeys.size)
            assertEquals(1, performance.artworkKeys.size)
            assertEquals(mapOf("dragon_core" to "roar"), performance.artworkKeys.single().selections)
            assertEquals(1, performance.rootMotionCurves.size)
            assertEquals("dragon_core", performance.rootMotionCurves.single().rootId)
            assertEquals(2, performance.rootMotionCurves.single().points.size)

            // Verify PerformanceEvaluator evaluates the artwork swap and pose rotation at frame 4
            val frame4Micros = 4L * 1_000_000L / 12
            val posedAt4 = PerformanceEvaluator.pose(performance, frame4Micros, revision.sceneGraph)
            assertEquals(35f, posedAt4.bones.getValue("wing_fin_left").localTransform.rotationDegrees, 0.01f)
            assertEquals(
                revision.sceneGraph.bones.getValue("dragon_core").artworkVariants.getValue("roar").binding.assetId,
                posedAt4.bones.getValue("dragon_core").textureBinding?.assetId,
            )

            // Verify ACTUAL native ProjectFrameCompositor renders mixed raster background + rigged actor
            val projectDir = app.container.projectOpener.projectDirectory(result.projectId)
            val cache = FrameCacheManager(
                cacheDir = File(projectDir, "frames"),
                scope = this,
                maxRamBytes = 8 * 1024 * 1024,
            )
            cache.restoreExposures(reopened.linkedCels, reopened.totalFrames)
            val actorRenderer = app.container.actorRendering.newRenderer()
            val compositor = ProjectFrameCompositor(
                project = reopened.project,
                frameLayers = reopened.frameLayers,
                cacheManager = cache,
                actorRenderer = actorRenderer,
                backgroundBitmap = null,
                options = CompositorOptions(paper = true),
            )
            try {
                val frame0 = compositor.composite(0).copy(Bitmap.Config.ARGB_8888, false)
                val frame4 = compositor.composite(4).copy(Bitmap.Config.ARGB_8888, false)
                try {
                    val pixels0 = IntArray(frame0.width * frame0.height).also {
                        frame0.getPixels(it, 0, frame0.width, 0, 0, frame0.width, frame0.height)
                    }
                    val pixels4 = IntArray(frame4.width * frame4.height).also {
                        frame4.getPixels(it, 0, frame4.width, 0, 0, frame4.width, frame4.height)
                    }
                    val bgFrame = cache.getFrame("bg-layer", 0)
                    assertTrue("Expected bg-layer frame 0 to load from disk cache", bgFrame != null)
                    val skyColor = Color.rgb(30, 60, 140)
                    val sample0 = pixels0.distinct().take(8).joinToString { "#%08X".format(it) }
                    val sample4 = pixels4.distinct().take(8).joinToString { "#%08X".format(it) }
                    assertTrue("Frame 0 must contain raster sky background (sample=$sample0)", hasColorNear(pixels0, skyColor))
                    assertTrue("Frame 0 must contain rigged dragon red body (sample=$sample0)", hasColorNear(pixels0, Color.RED))
                    assertTrue("Frame 4 must swap dragon body to yellow roar variant (sample=$sample4)", hasColorNear(pixels4, Color.YELLOW))
                    assertFalse("Frame 0 and Frame 4 must render distinct animated frames", pixels0.contentEquals(pixels4))
                } finally {
                    frame0.recycle()
                    frame4.recycle()
                }
            } finally {
                compositor.release()
            }
        } finally {
            importedProjectId?.let { app.container.projectCatalog.delete(it) }
            KinetiFrameRiggedActorAdapter.rollbackActors(app.container, createdActors)
            root.deleteRecursively()
        }
    }

    @Test
    fun createsAuthoredActorRevisionWhileKeepingPreviousRevisionImmutable() {
        val app = RuntimeEnvironment.getApplication() as KinetiFrameApplication
        val root = Files.createTempDirectory("sflip-actor-rev").toFile()
        val bodyPng = File(root, "body.png")
        val bodyRoarPng = File(root, "body-roar.png")
        val wingPng = File(root, "wing.png")
        writeSolidPng(bodyPng, 32, 32, Color.RED)
        writeSolidPng(bodyRoarPng, 32, 32, Color.YELLOW)
        writeSolidPng(wingPng, 32, 32, Color.GREEN)

        val subject = mixedDragonPlan().subjects.single()
        val artworkFiles = mapOf(
            "dragon-body" to bodyPng,
            "dragon-body-roar" to bodyRoarPng,
            "dragon-wing" to wingPng,
        )
        var actorId: String? = null
        try {
            val initial = KinetiFrameRiggedActorAdapter.createActorAndRevision(
                container = app.container,
                subject = subject,
                definition = dragonRigDefinition(),
                artworkFiles = artworkFiles,
                nowEpochMs = 1_000L,
            )
            actorId = initial.manifest.actorId

            val updatedDef = dragonRigDefinition().copy(
                bones = dragonRigDefinition().bones + KinetiFrameRigBoneSpec(
                    id = "tail_tip",
                    name = "Tail Tip",
                    parentId = "dragon_core",
                    length = 70f,
                    x = -40f,
                    y = 10f,
                    artworkAssetId = "dragon-wing",
                    pivotX = 4f,
                    pivotY = 4f,
                ),
            )
            val (updatedManifest, updatedRevision) = KinetiFrameRiggedActorAdapter.createActorRevision(
                container = app.container,
                actorId = initial.manifest.actorId,
                definition = updatedDef,
                artworkFiles = artworkFiles,
                nowEpochMs = 2_000L,
            )

            assertNotEquals(initial.revision.revisionId, updatedRevision.revisionId)
            assertEquals(updatedRevision.revisionId, updatedManifest.currentRevisionId)
            assertTrue("tail_tip" in updatedRevision.sceneGraph.bones)

            val oldRevision = when (val loaded = app.container.actors.loadRevision(initial.manifest.actorId, initial.revision.revisionId)) {
                is StoreResult.Value -> loaded.value
                is StoreResult.Failure -> throw AssertionError(loaded.message, loaded.cause)
            }
            assertFalse("tail_tip" in oldRevision.sceneGraph.bones)
        } finally {
            actorId?.let { KinetiFrameRiggedActorAdapter.rollbackActors(app.container, listOf(it)) }
            root.deleteRecursively()
        }
    }

    @Test
    fun failsClosedAndRollsBackWhenRiggedActionReferencesUnknownJointId() = runBlocking {
        val app = RuntimeEnvironment.getApplication() as KinetiFrameApplication
        val root = Files.createTempDirectory("sflip-bad-joint").toFile()
        val skyPng = File(root, "sky.png")
        val bodyPng = File(root, "body.png")
        val bodyRoarPng = File(root, "body-roar.png")
        val wingPng = File(root, "wing.png")
        val rigJson = File(root, "dragon.json")

        writeSolidPng(skyPng, 64, 64, Color.BLUE)
        writeSolidPng(bodyPng, 32, 32, Color.RED)
        writeSolidPng(bodyRoarPng, 32, 32, Color.YELLOW)
        writeSolidPng(wingPng, 32, 32, Color.GREEN)
        rigJson.writeText(KinetiFrameRigDefinitionParser.toJson(dragonRigDefinition()).toString(2), Charsets.UTF_8)

        val resolver = AnimationAssetResolver { asset ->
            when (asset.id) {
                "sky-bg" -> skyPng
                "dragon-rig-json" -> rigJson
                "dragon-body" -> bodyPng
                "dragon-body-roar" -> bodyRoarPng
                "dragon-wing" -> wingPng
                else -> error("Unexpected asset: ${asset.id}")
            }
        }
        val beforeActors = (app.container.actors.list() as StoreResult.Value).value.map { it.actorId }.toSet()
        val badPlan = mixedDragonPlan().let { base ->
            base.copy(
                actions = base.actions.map { action ->
                    action.copy(
                        keyPoses = listOf(
                            AnimationKeyPosePlan(
                                frameIndex = 0,
                                description = "Invalid joint test",
                                jointTransforms = mapOf("nonexistent_bone" to AnimationTransform2D(0f, 0f, 15f)),
                            ),
                        ),
                    )
                },
            )
        }
        try {
            KinetiFrameProductionPlanImporter.importPlan(app, badPlan, resolver)
            fail("Expected unknown joint ID to fail closed.")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("nonexistent_bone"))
        } finally {
            val afterActors = (app.container.actors.list() as StoreResult.Value).value.map { it.actorId }.toSet()
            assertEquals("Failed import must roll back newly created actors", beforeActors, afterActors)
            root.deleteRecursively()
        }
    }

    @Test
    fun rigDefinitionParserRejectsHierarchyCyclesAndMissingArtwork() {
        val cyclicJson = """
            {
              "schemaVersion": 1,
              "templateId": "custom-v1",
              "bones": [
                { "id": "a", "name": "A", "parentId": "b", "length": 50, "artworkAssetId": "art-a" },
                { "id": "b", "name": "B", "parentId": "a", "length": 50 }
              ]
            }
        """.trimIndent()
        try {
            KinetiFrameRigDefinitionParser.parse(cyclicJson)
            fail("Expected cyclic rig to be rejected.")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().isNotBlank())
        }

        val noArtJson = """
            {
              "schemaVersion": 1,
              "templateId": "custom-v1",
              "bones": [
                { "id": "root", "name": "Root", "parentId": null, "length": 50 }
              ]
            }
        """.trimIndent()
        try {
            KinetiFrameRigDefinitionParser.parse(noArtJson)
            fail("Expected rig with no original artwork to be rejected.")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("artwork"))
        }
    }
}
