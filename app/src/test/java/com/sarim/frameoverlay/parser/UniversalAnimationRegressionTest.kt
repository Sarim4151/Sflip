package com.sarim.frameoverlay.parser

import android.graphics.Color
import com.sarim.frameoverlay.model.AnimationProductionPlanValidator
import com.sarim.frameoverlay.model.AnimationStage
import com.sarim.frameoverlay.model.ColorRole
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.math.abs

/**
 * Diverse 15-category universal script-to-2D-animation regression suite plus negation-trap,
 * severity-tier gating, exposure-run deduplication, prompt hygiene, and model-profile tests.
 */
@RunWith(RobolectricTestRunner::class)
class UniversalAnimationRegressionTest {
    private val stage = AnimationStage(1920, 1080)

    private fun compileAndVerify(card: AnimationSceneCard, fps: Int = 24, script: String? = null): Pair<AnimationVerificationReport, Int> {
        val plan = AnimationSceneCardPlanAssembler.assemble(card, fps, stage)
        AnimationProductionPlanValidator.requireValid(plan)
        val project = NativeScriptDrawingCompiler.compile(plan)
        val report = GeneratedAnimationVerifier.verify(plan, project, sourceScript = script)
        return report to project.frames.size
    }

    // --- Category 1: Vertical bounce in place + negation trap ("do not move left to right") ---
    @Test
    fun category01_negatedHorizontalBounceStaysStrictlyVertical() {
        val modelCopyBaitJson = """
            {
              "schemaVersion": 1,
              "title": "Red Ball Bounce",
              "scenes": [{
                "title": "Bounce",
                "description": "A red ball bounces once.",
                "durationSeconds": 2.0,
                "background": {"skyColor": "SKY_BG", "groundColor": "STONE", "groundY": 0.55},
                "subjects": [{
                  "id": "ball",
                  "name": "Red ball",
                  "description": "A round red rubber ball.",
                  "shape": "CIRCLE",
                  "color": "RED",
                  "x": 0.20,
                  "y": 0.55,
                  "width": 0.24,
                  "height": 0.15,
                  "motionName": "bounce",
                  "motionIntent": "move",
                  "direction": "LEFT_TO_RIGHT",
                  "keyframes": [
                    {"progress": 0.0, "x": 0.20, "y": 0.55},
                    {"progress": 1.0, "x": 0.80, "y": 0.55}
                  ]
                }]
              }]
            }
        """.trimIndent()
        val negatedScript =
            "A red ball falls straight down onto a flat grey floor, bounces once, and stops. " +
                "Do not move left to right. Keep it strictly vertical against a plain grey background. 2 seconds."
        val constraints = ActionSemanticsRegistry.extractScriptMotionConstraints(negatedScript)
        assertTrue(constraints.forbidHorizontalMovement)
        assertEquals(0, constraints.explicitHorizontalDirection)
        assertFalse(constraints.hasExplicitHorizontalBounceCue)

        val plan = LocalScriptBrain.buildPlanFromSceneCardResponse(modelCopyBaitJson, negatedScript, 24, stage, 2.0f)
        val project = NativeScriptDrawingCompiler.compile(plan)
        val report = GeneratedAnimationVerifier.verify(plan, project, sourceScript = negatedScript)
        assertTrue("Negated vertical bounce must pass QA: ${report.failures}", report.passed)

        val ballLayer = project.layerNames.entries.single { it.value.endsWith("subject") }.key
        val xs = project.frames.indices.map { f ->
            val box = GeneratedAnimationVerifier.layerBoundingBox(project, f, ballLayer)!!
            (box[0] + box[2]) * 0.5f
        }
        assertTrue("Ball X must stay locked vertically (span=${xs.max() - xs.min()}).", (xs.max() - xs.min()) <= 0.01f)
    }

    // --- Category 2: Walking left to right ---
    @Test
    fun category02_characterWalksLeftToRightWithLimbArticulation() {
        val script = "A blue boy walks from the left to the right across a flat grey floor, then stops. 2 seconds."
        val plan = requireNotNull(DeterministicSceneCardFallback.tryBuildPlan(script, 24, stage, 2.0f))
        val project = NativeScriptDrawingCompiler.compile(plan)
        val report = GeneratedAnimationVerifier.verify(plan, project, sourceScript = script)
        assertTrue("Walk L->R failed QA: ${report.failures}", report.passed)
        val layer = project.layerNames.entries.single { it.value.endsWith("subject") }.key
        val startBox = GeneratedAnimationVerifier.layerBoundingBox(project, 0, layer)!!
        val endBox = GeneratedAnimationVerifier.layerBoundingBox(project, 47, layer)!!
        assertTrue((endBox[0] + endBox[2]) > (startBox[0] + startBox[2]) + 0.4f)
    }

    // --- Category 3: Running and stopping ---
    @Test
    fun category03_animalRunsAndStopsWithTrailingHold() {
        val script = "A brown dog runs across a green field and stops beside a tree. 2 seconds."
        val plan = requireNotNull(DeterministicSceneCardFallback.tryBuildPlan(script, 24, stage, 2.0f))
        val project = NativeScriptDrawingCompiler.compile(plan)
        val report = GeneratedAnimationVerifier.verify(plan, project, sourceScript = script)
        assertTrue("Run & stop failed QA: ${report.failures}", report.passed)
        val dogLayer = project.layerNames.entries.single { it.value.startsWith("Dog") }.key
        assertTrue(GeneratedAnimationVerifier.isLayerHeld(project, dogLayer, 40, 47))
    }

    // --- Category 4: Cat chasing butterfly in garden ---
    @Test
    fun category04_catChasesButterflyInGarden() {
        val script = "A small orange cat chases a yellow butterfly across a green field toward a stone. 2 seconds."
        val plan = requireNotNull(DeterministicSceneCardFallback.tryBuildPlan(script, 24, stage, 2.0f))
        val project = NativeScriptDrawingCompiler.compile(plan)
        val report = GeneratedAnimationVerifier.verify(plan, project, sourceScript = script)
        assertTrue("Cat & butterfly chase failed QA: ${report.failures}", report.passed)
        assertTrue(plan.subjects.any { it.kind == "butterfly" })
        assertTrue(plan.subjects.any { it.id == "cat" })
        val bflyLayer = project.layerNames.entries.single { it.value.startsWith("Butterfly") }.key
        assertTrue((report.metrics.distinctFrameCountsByLayer[bflyLayer] ?: 0) >= 15)
    }

    // --- Category 5: Character picks up, carries, and places object (AttachmentConstraint) ---
    @Test
    fun category05_characterPicksUpCarriesAndPlacesObjectUsingAttachment() {
        val card = AnimationSceneCard(
            schemaVersion = 1,
            title = "Pick up and carry box",
            scenes = listOf(
                AnimationSceneCardScene(
                    title = "Carry box",
                    description = "A person picks up a red box, walks right, and places it down.",
                    durationSeconds = 2.0f,
                    background = AnimationSceneCardBackground(ColorRole.HIGHLIGHT, ColorRole.WOOD, 0.80f),
                    attachments = listOf(
                        AttachmentConstraint(
                            childId = "box",
                            parentId = "person",
                            jointId = "right_arm",
                            offsetX = 0.06f,
                            offsetY = -0.02f,
                            startProgress = 0.25f,
                            endProgress = 0.78f,
                        ),
                    ),
                    subjects = listOf(
                        AnimationSceneCardSubject(
                            id = "person", name = "Person", description = "A blue character",
                            shape = AnimationSceneCardShape.HUMAN, color = ColorRole.FABRIC,
                            x = 0.24f, y = 0.64f, width = 0.14f, height = 0.34f,
                            motionName = "walk", motionIntent = "Picks up box and walks right",
                            keyframes = emptyList(),
                            actions = listOf(
                                AnimationSceneCardAction("pick_up", 0.0f, 0.25f, fromX = 0.24f, fromY = 0.64f, toX = 0.24f, toY = 0.64f),
                                AnimationSceneCardAction("walk", 0.25f, 0.78f, fromX = 0.24f, fromY = 0.64f, toX = 0.70f, toY = 0.64f),
                                AnimationSceneCardAction("place", 0.78f, 1.0f, fromX = 0.70f, fromY = 0.64f, toX = 0.70f, toY = 0.64f),
                            ),
                        ),
                        AnimationSceneCardSubject(
                            id = "box", name = "Red box", description = "A small red square box",
                            shape = AnimationSceneCardShape.BOX, color = ColorRole.RED,
                            x = 0.30f, y = 0.75f, width = 0.09f, height = 0.09f,
                            motionName = "stop_and_hold", motionIntent = "Carried by person",
                            keyframes = emptyList(),
                        ),
                    ),
                ),
            ),
        )
        val plan = AnimationSceneCardPlanAssembler.assemble(card, 24, stage)
        val project = NativeScriptDrawingCompiler.compile(plan)
        val report = GeneratedAnimationVerifier.verify(plan, project)
        assertTrue("Attachment carry failed QA: ${report.failures}", report.passed)
        val boxLayer = project.layerNames.entries.single { it.value.startsWith("Red box") }.key
        val boxStart = GeneratedAnimationVerifier.layerBoundingBox(project, 0, boxLayer)!!
        val boxCarried = GeneratedAnimationVerifier.layerBoundingBox(project, 34, boxLayer)!!
        val boxEnd = GeneratedAnimationVerifier.layerBoundingBox(project, 47, boxLayer)!!
        assertTrue("Carried box must move rightward with parent.", boxCarried[0] > boxStart[0] + 0.30f)
        assertTrue("Placed box must stay near destination after release.", boxEnd[0] > boxStart[0] + 0.30f)
    }

    // --- Category 6: Two characters conversing with gestures & facingLeft mirror ---
    @Test
    fun category06_twoCharactersConverseFacingEachOther() {
        val card = AnimationSceneCard(
            schemaVersion = 1,
            title = "Conversation",
            scenes = listOf(
                AnimationSceneCardScene(
                    title = "Chat",
                    description = "Two characters face each other and talk with gestures.",
                    durationSeconds = 1.5f,
                    background = AnimationSceneCardBackground(ColorRole.SKY_BG, ColorRole.GROUND_PROP, 0.80f),
                    subjects = listOf(
                        AnimationSceneCardSubject(
                            id = "alex", name = "Alex", description = "Person in blue",
                            shape = AnimationSceneCardShape.HUMAN, color = ColorRole.WATER,
                            x = 0.34f, y = 0.64f, width = 0.14f, height = 0.34f,
                            motionName = "converse", motionIntent = "Talks expressively",
                            keyframes = emptyList(), expression = "talking", facingLeft = false,
                        ),
                        AnimationSceneCardSubject(
                            id = "sam", name = "Sam", description = "Person in red",
                            shape = AnimationSceneCardShape.HUMAN, color = ColorRole.RED,
                            x = 0.66f, y = 0.64f, width = 0.14f, height = 0.34f,
                            motionName = "wave", motionIntent = "Waves and listens",
                            keyframes = emptyList(), expression = "happy", facingLeft = true,
                        ),
                    ),
                ),
            ),
        )
        val (report, frames) = compileAndVerify(card)
        assertEquals(36, frames)
        assertTrue("Conversation failed QA: ${report.failures}", report.passed)
        assertTrue(report.metrics.distinctFrameCountsByLayer.values.count { it >= 10 } >= 2)
    }

    // --- Category 7: Car driving on road ---
    @Test
    fun category07_carDrivesDownRoadWithSpinningWheels() {
        val script = "A blue car drives from left to right on a road and stops. 2 seconds."
        val plan = requireNotNull(DeterministicSceneCardFallback.tryBuildPlan(script, 24, stage, 2.0f))
        val project = NativeScriptDrawingCompiler.compile(plan)
        val report = GeneratedAnimationVerifier.verify(plan, project, sourceScript = script)
        assertTrue("Car on road failed QA: ${report.failures}", report.passed)
        assertTrue(plan.subjects.any { it.id == "road_strip" })
    }

    // --- Category 8: Bird flying and landing on a branch ---
    @Test
    fun category08_birdFliesAndLandsOnBranch() {
        val script = "A blue bird flies to a branch and lands. 2 seconds."
        val plan = requireNotNull(DeterministicSceneCardFallback.tryBuildPlan(script, 24, stage, 2.0f))
        val project = NativeScriptDrawingCompiler.compile(plan)
        val report = GeneratedAnimationVerifier.verify(plan, project, sourceScript = script)
        assertTrue("Bird landing on branch failed QA: ${report.failures}", report.passed)
        assertTrue(plan.subjects.any { it.kind == "branch" })
        val birdLayer = project.layerNames.entries.single { it.value.startsWith("Bird") }.key
        assertTrue(GeneratedAnimationVerifier.isLayerHeld(project, birdLayer, 41, 47))
    }

    // --- Category 9: Rain falling while clouds move ---
    @Test
    fun category09_rainFallsWhileCloudsDrift() {
        val script = "Clouds move slowly across the sky while rain falls over a green field. 2 seconds."
        val plan = requireNotNull(DeterministicSceneCardFallback.tryBuildPlan(script, 24, stage, 2.0f))
        val project = NativeScriptDrawingCompiler.compile(plan)
        val report = GeneratedAnimationVerifier.verify(plan, project, sourceScript = script)
        assertTrue("Rain & clouds failed QA: ${report.failures}", report.passed)
        assertTrue(plan.subjects.any { it.kind == "rain" })
        val rainLayer = project.layerNames.entries.single { it.value.startsWith("Rain") }.key
        assertTrue((report.metrics.distinctFrameCountsByLayer[rainLayer] ?: 0) >= 12)
    }

    // --- Category 10: Character entering one room and exiting into another (multi-scene) ---
    @Test
    fun category10_characterEntersOneRoomAndExitsIntoAnother() {
        val hero = AnimationSceneCardSubject(
            id = "hero", name = "Hero", description = "Traveler in blue coat",
            shape = AnimationSceneCardShape.HUMAN, color = ColorRole.FABRIC,
            x = 0.20f, y = 0.64f, width = 0.14f, height = 0.34f,
            motionName = "walk", motionIntent = "Walks across hallway",
            keyframes = listOf(
                AnimationSceneCardKeyframe(0f, 0.18f, 0.64f, 0f, 1f, 1f),
                AnimationSceneCardKeyframe(1f, 0.82f, 0.64f, 0f, 1f, 1f),
            ),
        )
        val card = AnimationSceneCard(
            schemaVersion = 1,
            title = "Two rooms",
            scenes = listOf(
                AnimationSceneCardScene(
                    title = "Hallway", description = "Enters first room", durationSeconds = 1.0f,
                    background = AnimationSceneCardBackground(ColorRole.HIGHLIGHT, ColorRole.WOOD, 0.80f),
                    subjects = listOf(hero),
                    transitionOut = SceneTransitionKind.CUT,
                ),
                AnimationSceneCardScene(
                    title = "Living room", description = "Walks past sofa", durationSeconds = 1.0f,
                    background = AnimationSceneCardBackground(ColorRole.METAL, ColorRole.STONE, 0.80f),
                    subjects = listOf(
                        hero.copy(
                            keyframes = listOf(
                                AnimationSceneCardKeyframe(0f, 0.16f, 0.64f, 0f, 1f, 1f),
                                AnimationSceneCardKeyframe(0.8f, 0.64f, 0.64f, 0f, 1f, 1f),
                                AnimationSceneCardKeyframe(1f, 0.64f, 0.64f, 0f, 1f, 1f),
                            ),
                        ),
                        AnimationSceneCardSubject(
                            id = "sofa", name = "Sofa", description = "Green sofa",
                            shape = AnimationSceneCardShape.FURNITURE, color = ColorRole.FOLIAGE,
                            x = 0.72f, y = 0.70f, width = 0.28f, height = 0.20f,
                            motionName = "stop_and_hold", motionIntent = "Rests in room",
                            keyframes = emptyList(), styleHint = "sofa",
                        ),
                    ),
                ),
            ),
        )
        val (report, frames) = compileAndVerify(card)
        assertEquals(48, frames)
        assertTrue("Two-room transition failed QA: ${report.failures}", report.passed)
        assertTrue(report.checks.any { it.name == "multi_scene_continuity" && it.passed })
    }

    // --- Category 11: Multi-shot camera framing & parallax ---
    @Test
    fun category11_multiShotCameraFramingAppliesParallaxAndZoom() {
        val tree = AnimationSceneCardSubject(
            id = "tree", name = "Tree", description = "Oak tree",
            shape = AnimationSceneCardShape.TREE, color = ColorRole.FOLIAGE,
            x = 0.50f, y = 0.58f, width = 0.22f, height = 0.44f,
            motionName = "stop_and_hold", motionIntent = "Stands in garden",
            keyframes = emptyList(),
        )
        val card = AnimationSceneCard(
            schemaVersion = 1,
            title = "Camera shots",
            scenes = listOf(
                AnimationSceneCardScene(
                    title = "Zoom in", description = "Push in on tree", durationSeconds = 1.0f,
                    background = AnimationSceneCardBackground(ColorRole.SKY_BG, ColorRole.GROUND_PROP, 0.80f),
                    subjects = listOf(tree),
                    cameraIntent = "zoom_in",
                ),
                AnimationSceneCardScene(
                    title = "Wide shot", description = "Wide garden view", durationSeconds = 1.0f,
                    background = AnimationSceneCardBackground(ColorRole.SKY_BG, ColorRole.GROUND_PROP, 0.80f),
                    subjects = listOf(tree),
                    cameraIntent = "wide_shot",
                ),
            ),
        )
        val plan = AnimationSceneCardPlanAssembler.assemble(card, 24, stage)
        val project = NativeScriptDrawingCompiler.compile(plan)
        val treeLayer = project.layerNames.entries.single { it.value.startsWith("Tree") }.key
        val zoomStart = GeneratedAnimationVerifier.layerBoundingBox(project, 0, treeLayer)!!
        val zoomEnd = GeneratedAnimationVerifier.layerBoundingBox(project, 23, treeLayer)!!
        val wideShot = GeneratedAnimationVerifier.layerBoundingBox(project, 30, treeLayer)!!
        assertTrue("zoom_in must enlarge apparent tree width.", (zoomEnd[2] - zoomEnd[0]) > (zoomStart[2] - zoomStart[0]) + 0.03f)
        assertTrue("wide_shot must shrink apparent tree width.", (wideShot[2] - wideShot[0]) < (zoomStart[2] - zoomStart[0]) - 0.02f)
    }

    // --- Category 12: Shape transformation / morph ---
    @Test
    fun category12_shapeMorphInterpolatesClosedContourSmoothly() {
        val card = AnimationSceneCard(
            schemaVersion = 1,
            title = "Morph",
            scenes = listOf(
                AnimationSceneCardScene(
                    title = "Box to circle", description = "A blue box morphs into a circle.",
                    durationSeconds = 1.0f,
                    background = AnimationSceneCardBackground(ColorRole.HIGHLIGHT, ColorRole.STONE, 0.82f),
                    subjects = listOf(
                        AnimationSceneCardSubject(
                            id = "shape_1", name = "Morphing shape", description = "A blue square morphing into a circle",
                            shape = AnimationSceneCardShape.RECTANGLE, color = ColorRole.WATER,
                            x = 0.50f, y = 0.50f, width = 0.24f, height = 0.24f,
                            motionName = "morph", motionIntent = "Morphs into a circle",
                            keyframes = emptyList(),
                            morphTargetShape = AnimationSceneCardShape.CIRCLE,
                        ),
                    ),
                ),
            ),
        )
        val (report, frames) = compileAndVerify(card)
        assertEquals(24, frames)
        assertTrue("Shape morph failed QA: ${report.failures}", report.passed)
        assertTrue((report.metrics.distinctFrameCountsByLayer.values.maxOrNull() ?: 0) >= 18)
    }

    // --- Category 13: Character reacting to unexpected event ---
    @Test
    fun category13_characterReactsWithSurprisedExpressionAndHop() {
        val card = AnimationSceneCard(
            schemaVersion = 1,
            title = "Surprise reaction",
            scenes = listOf(
                AnimationSceneCardScene(
                    title = "Spark pop", description = "A spark bursts and the character reacts.",
                    durationSeconds = 1.0f,
                    background = AnimationSceneCardBackground(ColorRole.SKY_BG, ColorRole.STONE, 0.80f),
                    subjects = listOf(
                        AnimationSceneCardSubject(
                            id = "char_1", name = "Person", description = "Surprised person",
                            shape = AnimationSceneCardShape.HUMAN, color = ColorRole.FABRIC,
                            x = 0.42f, y = 0.64f, width = 0.14f, height = 0.34f,
                            motionName = "react", motionIntent = "Startled jump reaction",
                            keyframes = emptyList(), expression = "surprised",
                        ),
                        AnimationSceneCardSubject(
                            id = "spark_1", name = "Spark", description = "Bright yellow spark burst",
                            shape = AnimationSceneCardShape.ENVIRONMENT_OBJECT, color = ColorRole.ACCENT,
                            x = 0.65f, y = 0.46f, width = 0.14f, height = 0.14f,
                            motionName = "scale", motionIntent = "Expands quickly",
                            keyframes = listOf(
                                AnimationSceneCardKeyframe(0f, 0.65f, 0.46f, 0f, 0.3f, 0.3f),
                                AnimationSceneCardKeyframe(1f, 0.65f, 0.46f, 0f, 1.4f, 1.4f),
                            ),
                            styleHint = "spark", depthPlane = DepthPlane.EFFECT.name,
                        ),
                    ),
                ),
            ),
        )
        val (report, _) = compileAndVerify(card)
        assertTrue("Surprise reaction failed QA: ${report.failures}", report.passed)
    }

    // --- Category 14: Multi-subject simultaneous interaction (water ripple + bird + fish) ---
    @Test
    fun category14_pondSceneWithFishAndWaterRendersOpaquePixels() {
        val card = AnimationSceneCard(
            schemaVersion = 1,
            title = "Pond",
            scenes = listOf(
                AnimationSceneCardScene(
                    title = "Swim", description = "Orange fish swims across pond.",
                    durationSeconds = 1.0f,
                    background = AnimationSceneCardBackground(ColorRole.SKY_BG, ColorRole.GROUND_PROP, 0.72f),
                    subjects = listOf(
                        AnimationSceneCardSubject(
                            id = "pond", name = "Pond", description = "Blue pond water",
                            shape = AnimationSceneCardShape.ENVIRONMENT_OBJECT, color = ColorRole.WATER,
                            x = 0.50f, y = 0.80f, width = 0.70f, height = 0.22f,
                            motionName = "stop_and_hold", motionIntent = "Calm water",
                            keyframes = emptyList(), styleHint = "water", depthPlane = DepthPlane.MIDGROUND.name,
                        ),
                        AnimationSceneCardSubject(
                            id = "fish", name = "Fish", description = "Orange goldfish",
                            shape = AnimationSceneCardShape.ANIMAL, color = ColorRole.ACCENT,
                            x = 0.28f, y = 0.80f, width = 0.14f, height = 0.10f,
                            motionName = "swim", motionIntent = "Swims left to right",
                            keyframes = listOf(
                                AnimationSceneCardKeyframe(0f, 0.26f, 0.80f, 0f, 1f, 1f),
                                AnimationSceneCardKeyframe(1f, 0.74f, 0.80f, 0f, 1f, 1f),
                            ),
                            styleHint = "fish",
                        ),
                    ),
                ),
            ),
        )
        val plan = AnimationSceneCardPlanAssembler.assemble(card, 24, stage)
        val project = NativeScriptDrawingCompiler.compile(plan)
        val report = GeneratedAnimationVerifier.verify(plan, project)
        assertTrue("Pond fish scene failed QA: ${report.failures}", report.passed)
        val pondLayer = project.layerNames.entries.single { it.value.startsWith("Pond") }.key
        val bmp = KinetiFrameProjectImporter.renderLayer(project.frames.first(), pondLayer, 160, 90)
        try {
            assertEquals(Color.rgb(70, 144, 194), bmp.getPixel(40, 76))
        } finally {
            bmp.recycle()
        }
    }

    // --- Category 15: Multi-scene continuity + semantic contradiction gating + verifier severity ---
    @Test
    fun category15_verifierSeparatesCriticalBlockingFailuresFromWarnings() {
        val badBgCard = AnimationSceneCard(
            schemaVersion = 1,
            title = "Same color bg",
            scenes = listOf(
                AnimationSceneCardScene(
                    title = "S1", description = "Grey on grey", durationSeconds = 0.5f,
                    background = AnimationSceneCardBackground(ColorRole.STONE, ColorRole.STONE, 0.78f),
                    subjects = listOf(
                        AnimationSceneCardSubject(
                            id = "box", name = "Box", description = "Blue rectangular box",
                            shape = AnimationSceneCardShape.RECTANGLE, color = ColorRole.WATER,
                            x = 0.2f, y = 0.7f, width = 0.24f, height = 0.14f,
                            motionName = "slide", motionIntent = "Slides right",
                            keyframes = listOf(
                                AnimationSceneCardKeyframe(0f, 0.2f, 0.7f, 0f, 1f, 1f),
                                AnimationSceneCardKeyframe(1f, 0.8f, 0.7f, 0f, 1f, 1f),
                            ),
                        ),
                    ),
                ),
            ),
        )
        val (report, _) = compileAndVerify(badBgCard, fps = 12)
        assertFalse("Identical sky and ground must fail critically.", report.passed)
        assertTrue(report.criticalFailures.any { it.startsWith("background_floor_separation:") })
        val bgCheck = report.checks.single { it.name == "background_floor_separation" }
        assertEquals(VerificationSeverity.CRITICAL, bgCheck.severityLevel)
    }

    // --- Test: 3-keyframe trailing hold invokes procedural bounce/walk physics ---
    @Test
    fun threeKeyframeTrailingHoldStillGeneratesArticulatedWalkGait() {
        val walkCard = AnimationSceneCard(
            schemaVersion = 1,
            title = "Walk with hold",
            scenes = listOf(
                AnimationSceneCardScene(
                    title = "S1", description = "Walks and holds", durationSeconds = 1.0f,
                    background = AnimationSceneCardBackground(ColorRole.SKY_BG, ColorRole.STONE, 0.80f),
                    subjects = listOf(
                        AnimationSceneCardSubject(
                            id = "walker", name = "Walker", description = "Blue character",
                            shape = AnimationSceneCardShape.HUMAN, color = ColorRole.WATER,
                            x = 0.20f, y = 0.64f, width = 0.14f, height = 0.34f,
                            motionName = "walk", motionIntent = "Walks left to right then holds",
                            keyframes = listOf(
                                AnimationSceneCardKeyframe(0.0f, 0.20f, 0.64f, 0f, 1f, 1f),
                                AnimationSceneCardKeyframe(0.8f, 0.80f, 0.64f, 0f, 1f, 1f),
                                AnimationSceneCardKeyframe(1.0f, 0.80f, 0.64f, 0f, 1f, 1f),
                            ),
                        ),
                    ),
                ),
            ),
        )
        val plan = AnimationSceneCardPlanAssembler.assemble(walkCard, 24, stage)
        val poses = plan.actions.single().keyPoses
        assertTrue(
            "3-keyframe walk + hold must articulate left_leg via procedural gait generator.",
            poses.any { abs(it.jointTransforms["left_leg"]?.rotationDegrees ?: 0f) > 10f },
        )
    }

    // --- Test: Prompt compactness & zero literal numeric copy-bait ---
    @Test
    fun sceneCardPromptIsCompactAndFreeOfNumericCopyBait() {
        val prompt = LocalScriptBrain.buildSceneCardPrompt(
            script = "A red ball bounces once on a grey floor.",
            fps = 24,
            stage = stage,
            defaultDurationSec = 2.0f,
        )
        assertTrue("Prompt should be compact (< 3000 chars), got ${prompt.length}.", prompt.length < 3_000)
        assertFalse("Prompt must not embed 0.20 copy-bait.", "0.20" in prompt)
        assertFalse("Prompt must not embed 0.80 copy-bait.", "0.80" in prompt)
        assertFalse("Prompt must not embed 0.24 copy-bait.", "0.24" in prompt)
        assertFalse("Prompt must not embed 0.15 copy-bait.", "0.15" in prompt)
    }

    // --- Test: LocalModelProfile detection for INT8 vs mixed48_h1024 ---
    @Test
    fun modelProfileClassifiesInt8CompatibleAndMixed48RequiresNewerRuntime() {
        val tmpMixed = File.createTempFile("test-", ".litertlm")
        val tmpInt8 = File.createTempFile("test-", ".litertlm")
        try {
            val mixedProfile = LocalScriptBrain.inspectModelFile(tmpMixed, "Qwen3.5-0.8B_mixed48_h1024.litertlm")
            assertEquals(LocalModelCompatibility.REQUIRES_NEWER_RUNTIME, mixedProfile.compatibility)
            assertEquals("0.20.0+", mixedProfile.requiredRuntime)

            val int8Profile = LocalScriptBrain.inspectModelFile(tmpInt8, "Qwen3.5-0.8B_int8.litertlm")
            assertEquals(LocalModelCompatibility.COMPATIBLE, int8Profile.compatibility)
            assertEquals(LocalScriptBrain.PINNED_LITERTLM_RUNTIME, int8Profile.requiredRuntime)
        } finally {
            tmpMixed.delete()
            tmpInt8.delete()
        }
    }

    // --- Test: Native exposure-run deduplication logic ---
    @Test
    fun computeIdenticalRunsCollapsesStaticBackgroundAndTrailingHold() {
        val frames = (0 until 48).toList()
        val staticRuns = KinetiFrameProjectImporter.computeIdenticalRuns(frames) { _, _ -> true }
        assertEquals(1, staticRuns.size)
        assertEquals(0, staticRuns.single().startFrame)
        assertEquals(47, staticRuns.single().endFrameInclusive)
        assertEquals(47, staticRuns.single().heldTailCount)

        // 38 distinct moving frames followed by a 10-frame hold (38..47)
        val moveHoldRuns = KinetiFrameProjectImporter.computeIdenticalRuns(frames) { prev, cur ->
            prev >= 38 && cur >= 38
        }
        assertEquals(39, moveHoldRuns.size)
        assertEquals(38, moveHoldRuns.last().startFrame)
        assertEquals(47, moveHoldRuns.last().endFrameInclusive)
        assertEquals(9, moveHoldRuns.last().heldTailCount)
        assertNotEquals(staticRuns.size, moveHoldRuns.size)
    }

    // --- Test: Static wide shot keeps FIXED camera intent and static framing shots still enforce bounce axis ---
    @Test
    fun staticWideShotParsesAsFixedAndWideShotDoesNotBypassBounceAxisCheck() {
        assertEquals(CameraIntentKind.FIXED, CameraIntentKind.parseOrNull("static wide shot"))
        assertEquals(CameraIntentKind.FIXED, CameraIntentKind.parseOrNull("fixed camera"))
        assertEquals(CameraIntentKind.WIDE_SHOT, CameraIntentKind.parseOrNull("wide_shot"))
        assertEquals(CameraIntentKind.PAN_RIGHT, CameraIntentKind.parseOrNull("pan right"))

        val driftingWideBounce = AnimationSceneCard(
            schemaVersion = 1,
            title = "Wide shot drifting bounce",
            scenes = listOf(
                AnimationSceneCardScene(
                    title = "S1", description = "Ball bounces in place", durationSeconds = 1.0f,
                    background = AnimationSceneCardBackground(ColorRole.SKY_BG, ColorRole.STONE, 0.78f),
                    cameraIntent = "wide_shot",
                    subjects = listOf(
                        AnimationSceneCardSubject(
                            id = "ball", name = "Red ball", description = "Round red ball",
                            shape = AnimationSceneCardShape.BALL, color = ColorRole.RED,
                            x = 0.20f, y = 0.30f, width = 0.12f, height = 0.12f,
                            motionName = "bounce", motionIntent = "Bounces once in place",
                            keyframes = listOf(
                                AnimationSceneCardKeyframe(0f, 0.20f, 0.30f, 0f, 1f, 1f),
                                AnimationSceneCardKeyframe(1f, 0.80f, 0.72f, 0f, 1f, 1f),
                            ),
                        ),
                    ),
                ),
            ),
        )
        val (report, _) = compileAndVerify(driftingWideBounce, fps = 24)
        assertFalse("Static wide_shot must still enforce vertical bounce axis.", report.passed)
        assertTrue(report.criticalFailures.any { it.startsWith("bounce_horizontal_stability_ball:") })
    }

    // --- Test: Non-bounce in-place action (jump) clamps model-hallucinated horizontal drift ---
    @Test
    fun nonBounceInPlaceActionClampsHallucinatedHorizontalDrift() {
        val driftingJumpJson = """
            {
              "schemaVersion": 1,
              "title": "Jump",
              "scenes": [{
                "title": "Jump",
                "description": "A blue box jumps in place.",
                "durationSeconds": 1.0,
                "background": {"skyColor": "SKY_BG", "groundColor": "STONE", "groundY": 0.78},
                "subjects": [{
                  "id": "box_1",
                  "name": "Blue box",
                  "description": "A blue rectangular box.",
                  "shape": "RECTANGLE",
                  "color": "WATER",
                  "x": 0.50,
                  "y": 0.71,
                  "width": 0.24,
                  "height": 0.14,
                  "motionName": "jump",
                  "motionIntent": "jumps up and down",
                  "direction": "LEFT_TO_RIGHT",
                  "keyframes": [
                    {"progress": 0.0, "x": 0.20, "y": 0.71},
                    {"progress": 1.0, "x": 0.80, "y": 0.71}
                  ]
                }]
              }]
            }
        """.trimIndent()
        val script = "A blue rectangular box jumps in place. Do not move left to right. 1 second."
        val plan = LocalScriptBrain.buildPlanFromSceneCardResponse(driftingJumpJson, script, 24, stage, 1.0f)
        val project = NativeScriptDrawingCompiler.compile(plan)
        val report = GeneratedAnimationVerifier.verify(plan, project, sourceScript = script)
        assertTrue("Clamped in-place jump must pass QA: ${report.failures}", report.passed)
        val boxLayer = project.layerNames.entries.single { it.value.endsWith("subject") }.key
        val xs = project.frames.indices.map { f ->
            val b = GeneratedAnimationVerifier.layerBoundingBox(project, f, boxLayer)!!
            (b[0] + b[2]) * 0.5f
        }
        assertTrue("In-place jump X must stay locked (span=${xs.max() - xs.min()}).", (xs.max() - xs.min()) <= 0.01f)
    }
}
