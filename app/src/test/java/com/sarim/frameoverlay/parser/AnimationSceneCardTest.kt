package com.sarim.frameoverlay.parser

import com.sarim.frameoverlay.model.AnimationStage
import com.sarim.frameoverlay.model.ColorRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AnimationSceneCardTest {
    private val twoSceneCard = """
        {
          "schemaVersion": 1,
          "title": "Box journey",
          "scenes": [
            {
              "title": "The box slides",
              "description": "A blue box slides across a flat floor.",
              "durationSeconds": 1.0,
              "background": {"skyColor": "SKY_BG", "groundColor": "STONE", "groundY": 0.78},
              "subjects": [
                {
                  "id": "blue_box",
                  "name": "Blue box",
                  "description": "A solid blue rectangular box with a dark outline.",
                  "shape": "RECTANGLE",
                  "color": "WATER",
                  "x": 0.2,
                  "y": 0.7,
                  "width": 0.18,
                  "height": 0.18,
                  "motionName": "slide",
                  "motionIntent": "Slides smoothly from left to right.",
                  "keyframes": [
                    {"progress": 0.0, "x": 0.2, "y": 0.7},
                    {"progress": 1.0, "x": 0.8, "y": 0.7}
                  ]
                }
              ]
            },
            {
              "title": "The box stops",
              "description": "The same box rests on the floor.",
              "durationSeconds": 1.0,
              "background": {"skyColor": "SKY_BG", "groundColor": "STONE", "groundY": 0.78},
              "subjects": [
                {
                  "id": "blue_box",
                  "name": "Blue box",
                  "description": "A solid blue rectangular box with a dark outline.",
                  "shape": "RECTANGLE",
                  "color": "WATER",
                  "x": 0.8,
                  "y": 0.7,
                  "width": 0.18,
                  "height": 0.18,
                  "motionName": "hold",
                  "motionIntent": "Remains still at the final position."
                }
              ]
            }
          ]
        }
    """.trimIndent()

    @Test
    fun duplicateEntityIdWithinOneSceneIsRejectedBeforePlanAssembly() {
        val card = AnimationSceneCardParser.decode(twoSceneCard)
        val firstScene = card.scenes.first()
        val duplicated = card.copy(
            scenes = listOf(
                firstScene.copy(subjects = firstScene.subjects + firstScene.subjects.single()),
                card.scenes.last(),
            ),
        )
        val result = runCatching { AnimationSceneCardParser.validateStableSubjects(duplicated) }
        assertTrue(
            "A scene must not declare the same entity twice; that creates duplicate subject/action identities.",
            result.isFailure,
        )
    }

    @Test
    fun parsesCompactMultiSceneCardAndAssemblesValidatedPlan() {
        val card = AnimationSceneCardParser.decode(twoSceneCard)
        val plan = AnimationSceneCardPlanAssembler.assemble(card, 24, AnimationStage(1920, 1080))
        assertEquals("Box journey", plan.name)
        assertEquals(48, plan.totalFrames)
        assertEquals(2, plan.scenes.size)
        assertEquals(3, plan.subjects.size)
        assertEquals(2, plan.actions.size)
        assertEquals(2, plan.shots.size)
        assertTrue(plan.scenes.all { scene -> scene.subjectIds.any { id -> plan.subjects.any { it.id == id && it.layerRole.name == "BACKGROUND" } } })
        assertEquals(ColorRole.WATER, plan.subjects.single { it.id == "blue_box" }.drawingBlueprint!!.parts.single().fillRole)
    }

    @Test
    fun spatialRelationsAndCameraKeyframesSurvivePlanAssemblyAndDriveRenderedFrames() {
        val json = """
            {"schemaVersion":1,"title":"Ball on table","scenes":[{"title":"Establishing shot","description":"A ball sits on a table while the camera pans right.","durationSeconds":2.0,"cameraIntent":"fixed","cameraKeyframes":[{"progress":0.0,"panX":0.0,"panY":0.0,"zoom":1.0},{"progress":1.0,"panX":0.2,"panY":0.0,"zoom":1.0}],"background":{"skyColor":"SKY_BG","groundColor":"STONE","groundY":0.8},"relations":[{"subjectId":"ball","targetId":"table","relation":"ON"}],"subjects":[{"id":"ball","name":"Red ball","description":"A red round ball","shape":"BALL","color":"RED","x":0.2,"y":0.2,"width":0.12,"height":0.12,"motionName":"hold","motionIntent":"Stay still","keyframes":[{"progress":0.0,"x":0.2,"y":0.2},{"progress":1.0,"x":0.2,"y":0.2}]},{"id":"table","name":"Wooden table","description":"A brown wooden table","shape":"FURNITURE","color":"WOOD","x":0.6,"y":0.7,"width":0.3,"height":0.16,"motionName":"hold","motionIntent":"Stay still","keyframes":[{"progress":0.0,"x":0.6,"y":0.7},{"progress":1.0,"x":0.6,"y":0.7}]}]}]}
        """.trimIndent()
        val card = AnimationSceneCardParser.decode(json)
        val plan = AnimationSceneCardPlanAssembler.assemble(card, 24, AnimationStage(1920, 1080))
        assertEquals(1, plan.scenes.single().spatialRelations.size)
        assertEquals("ON", plan.scenes.single().spatialRelations.single().relation)
        assertEquals(2, plan.shots.single().cameraKeyframes.size)
        val roundTrip = AnimationProductionPlanJsonParser.parse(AnimationProductionPlanJsonParser.toJson(plan).toString())
        assertEquals(plan.scenes.single().spatialRelations, roundTrip.scenes.single().spatialRelations)
        assertEquals(plan.shots.single().cameraKeyframes, roundTrip.shots.single().cameraKeyframes)
        val ball = plan.subjects.single { it.id == "ball" }
        val firstPose = plan.actions.single { it.subjectId == "ball" }.keyPoses.first().jointTransforms.getValue("root")
        assertEquals("ON relation centers the ball over its support target.", 0.6f, firstPose.x * ball.drawingBlueprint!!.scaleX + ball.drawingBlueprint.anchorX, 0.03f)
        val ballPoses = plan.actions.single { it.subjectId == "ball" }.keyPoses
        assertTrue("Spatial placement must remain true through authored keyframes.", ballPoses.all { pose ->
            kotlin.math.abs(pose.jointTransforms.getValue("root").x * ball.drawingBlueprint!!.scaleX + ball.drawingBlueprint.anchorX - 0.6f) < 0.03f
        })
        val project = NativeScriptDrawingCompiler.compile(plan)
        val ballLayer = project.layerNames.entries.single { it.value.startsWith("Red ball") }.key
        fun centerX(frame: Int): Float = GeneratedAnimationVerifier.layerBoundingBox(project, frame, ballLayer)!!.let { (it[0] + it[2]) * 0.5f }
        assertTrue("Explicit camera keyframes must affect compiled subject pixels even when cameraIntent is fixed.", centerX(47) > centerX(0) + 0.08f)
    }

    @Test
    fun compilesMovingBoxIntoSeparateEditableFrameLayers() {
        val card = AnimationSceneCardParser.decode(twoSceneCard)
        val plan = AnimationSceneCardPlanAssembler.assemble(card, 24, AnimationStage(1920, 1080))
        val project = NativeScriptDrawingCompiler.compile(plan)
        assertEquals(48, project.frames.size)
        val boxLayer = project.layerNames.entries.single { it.value.startsWith("Blue box") }.key
        fun centerX(frameIndex: Int): Float {
            val points = project.frames[frameIndex].foregroundStrokes.first { it.layerIndex == boxLayer }.points
            return points.map { it.x }.average().toFloat()
        }
        assertTrue("The box should move from left to right.", centerX(23) > centerX(0))
        assertEquals("A rectangle should retain four crisp corners plus its closing point.", 5,
            project.frames.first().foregroundStrokes.first { it.layerIndex == boxLayer }.points.size)
        assertEquals("The second scene should hold the final position.", centerX(47), centerX(46), 0.0001f)
    }

    @Test
    fun nestedGroundFillDoesNotPaintOverTheFullCanvasSky() {
        val plan = AnimationSceneCardPlanAssembler.assemble(
            AnimationSceneCardParser.decode(twoSceneCard), 24, AnimationStage(1920, 1080)
        )
        val project = NativeScriptDrawingCompiler.compile(plan)
        val backgroundLayer = project.layerNames.entries.single {
            it.value.startsWith("The box slides background")
        }.key
        val bitmap = KinetiFrameProjectImporter.renderLayer(project.frames.first(), backgroundLayer, 640, 360)
        try {
            assertPaintedColor(android.graphics.Color.rgb(151, 207, 239), bitmap.getPixel(320, 65))
            assertPaintedColor(android.graphics.Color.rgb(130, 132, 137), bitmap.getPixel(320, 320))
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    fun explicitScriptColorAndLeftToRightSlideOverrideContradictoryStaticModelFields() {
        val staticRedCard = twoSceneCard
            .replace("\"color\": \"WATER\"", "\"color\": \"RED\"")
            .replace("\"x\": 0.2", "\"x\": 0.5")
            .replace("\"x\": 0.8", "\"x\": 0.5")
        val decoded = AnimationSceneCardParser.decode(staticRedCard)
        val corrected = AnimationSceneCardScriptNormalizer.normalize(
            decoded,
            "A blue rectangular box slides from the left to the right across a flat grey floor, then stops."
        )
        val box = corrected.scenes.first().subjects.single()
        assertEquals(ColorRole.WATER, box.color)
        assertEquals(3, box.keyframes.size)
        assertEquals(0.2f, box.keyframes[0].x, 0.0001f)
        assertEquals(0.8f, box.keyframes[1].x, 0.0001f)
        assertEquals(0.8f, box.keyframes[2].x, 0.0001f)
    }

    @Test
    fun circleConstructorPreservesPixelCircularityAcrossStageAspectRatios() {
        val json = """
            {
              "schemaVersion": 1,
              "title": "Circle",
              "scenes": [{
                "title": "Circle",
                "durationSeconds": 1.0,
                "background": {"skyColor": "SKY_BG"},
                "subjects": [{
                  "id": "circle",
                  "name": "Blue circle",
                  "description": "A simple blue circle.",
                  "shape": "CIRCLE",
                  "color": "WATER",
                  "x": 0.5,
                  "y": 0.5,
                  "width": 0.2,
                  "height": 0.2
                }]
              }]
            }
        """.trimIndent()
        listOf(AnimationStage(1920, 1080), AnimationStage(1080, 1920), AnimationStage(1080, 1080)).forEach { stage ->
            val plan = AnimationSceneCardPlanAssembler.assemble(AnimationSceneCardParser.decode(json), 24, stage)
            val points = plan.subjects.single { it.id == "circle" }.drawingBlueprint!!.parts.single().points
            val pixelWidth = (points.maxOf { it.x } - points.minOf { it.x }) * plan.subjects.single { it.id == "circle" }.drawingBlueprint!!.scaleX * stage.widthPx
            val pixelHeight = (points.maxOf { it.y } - points.minOf { it.y }) * plan.subjects.single { it.id == "circle" }.drawingBlueprint!!.scaleY * stage.heightPx
            assertEquals("Circle should remain round at " + stage.widthPx + "x" + stage.heightPx, pixelWidth, pixelHeight, pixelWidth * 0.01f)
        }
    }

    @Test
    fun contradictoryModelDirectionIsRepairedToAStationaryVerticalBounce() {
        val json = """
            {
              "schemaVersion": 1,
              "title": "Red Ball Bounce",
              "scenes": [{
                "title": "Ball bounce",
                "description": "A red ball bounces once on a grey floor.",
                "durationSeconds": 2.0,
                "background": {"skyColor": "SKY_BG", "groundColor": "STONE", "groundY": 0.78},
                "subjects": [{
                  "id": "ball",
                  "name": "Red ball",
                  "description": "A bright red round ball.",
                  "shape": "BALL",
                  "color": "RED",
                  "x": 0.2,
                  "y": 0.55,
                  "width": 0.14,
                  "height": 0.14,
                  "motionName": "bounce",
                  "motionIntent": "move",
                  "direction": "LEFT_TO_RIGHT",
                  "keyframes": [
                    {"progress": 0.0, "x": 0.2, "y": 0.55},
                    {"progress": 1.0, "x": 0.8, "y": 0.55}
                  ]
                }]
              }]
            }
        """.trimIndent()
        val card = AnimationSceneCardParser.decode(json)
        val script = "A red ball sits on a flat grey floor, bounces once, rises into the air, falls back down, and settles. Keep the camera fixed."
        val normalized = AnimationSceneCardScriptNormalizer.reconcile(card, script)
        val ball = normalized.card.scenes.single().subjects.single()
        assertTrue(normalized.repairs.any { it.contains("vertical one-bounce arc") })
        assertEquals("STATIONARY", ball.direction)
        assertEquals(0.2f, ball.keyframes.minOf { it.x }, 0.0001f)
        assertEquals(0.2f, ball.keyframes.maxOf { it.x }, 0.0001f)
        assertTrue(ball.keyframes.maxOf { it.y } - ball.keyframes.minOf { it.y } > 0.05f)

        val plan = AnimationSceneCardPlanAssembler.assemble(normalized.card, 24, AnimationStage(1920, 1080))
        val project = NativeScriptDrawingCompiler.compile(plan)
        val report = GeneratedAnimationVerifier.verify(plan, project)
        assertTrue("Expected a valid vertical bounce: ${report.failures}", report.passed)
    }

    @Test
    fun contradictoryWalkTimelineFallsBackToScriptRequestedJumpDuringPlanAssembly() {
        val card = AnimationSceneCard(
            schemaVersion = 1,
            title = "Red ball jump",
            scenes = listOf(
                AnimationSceneCardScene(
                    title = "Jump in place",
                    description = "A red ball jumps in place on a grey floor.",
                    durationSeconds = 2.0f,
                    background = AnimationSceneCardBackground(ColorRole.SKY_BG, ColorRole.STONE, 0.78f),
                    subjects = listOf(
                        AnimationSceneCardSubject(
                            id = "ball",
                            name = "Red ball",
                            description = "A bright red round ball.",
                            shape = AnimationSceneCardShape.BALL,
                            color = ColorRole.RED,
                            x = 0.5f,
                            y = 0.60f,
                            width = 0.14f,
                            height = 0.14f,
                            motionName = "walk",
                            motionIntent = "Walks across the floor.",
                            keyframes = emptyList(),
                            actions = listOf(
                                AnimationSceneCardAction(
                                    action = "walk",
                                    startProgress = 0f,
                                    endProgress = 1f,
                                    fromX = 0.2f,
                                    toX = 0.8f,
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        )
        val script = "A red ball jumps in place on a grey floor."
        val normalized = AnimationSceneCardScriptNormalizer.reconcile(card, script)
        val ball = normalized.card.scenes.single().subjects.single()

        assertTrue(normalized.repairs.any { it.contains("rejected explicit action timeline") })
        assertTrue("Contradictory model walk actions must be discarded.", ball.actions.isEmpty())
        assertEquals("jump", ball.motionName)
        assertTrue(ball.motionIntent.contains("jumps", ignoreCase = true))
        assertTrue("Rejected model wording must not survive in the fallback intent.", !ball.motionIntent.contains("walk", ignoreCase = true))

        val plan = AnimationSceneCardPlanAssembler.assemble(
            normalized.card,
            24,
            AnimationStage(1920, 1080),
        )
        val action = plan.actions.single()
        assertEquals("jump", action.actionName)
        val rootPoses = action.keyPoses.mapNotNull { it.jointTransforms["root"] }
        assertTrue("The assembled jump must produce a vertical arc.", rootPoses.maxOf { it.y } - rootPoses.minOf { it.y } > 0.03f)
        assertTrue("An in-place jump must not inherit the model's horizontal walk.", rootPoses.maxOf { it.x } - rootPoses.minOf { it.x } < 0.01f)
    }

    @Test
    fun sameGreyBackgroundAndFloorAreSeparatedAndLightGreyIsPreserved() {
        val card = AnimationSceneCardParser.decode(twoSceneCard)
        val normalized = AnimationSceneCardScriptNormalizer.normalize(
            card,
            "A blue rectangular box slides from left to right across a darker grey floor against a light grey background."
        )
        val background = normalized.scenes.first().background
        assertEquals(ColorRole.METAL, background.skyColor)
        assertEquals(ColorRole.STONE, background.groundColor)
        assertTrue(background.skyColor != background.groundColor)
    }

    @Test
    fun genericGreyBackgroundAndGreyFloorAreNeverTheSameFill() {
        val card = AnimationSceneCardParser.decode(twoSceneCard)
        val normalized = AnimationSceneCardScriptNormalizer.normalize(
            card,
            "A blue rectangular box slides from left to right across a grey floor against a plain grey background."
        )
        val background = normalized.scenes.first().background
        assertEquals(ColorRole.STONE, background.groundColor)
        assertTrue(background.skyColor != background.groundColor)
    }

    @Test
    fun rejectsUnknownShapesInsteadOfSubstitutingPlaceholderGeometry() {
        val invalid = twoSceneCard.replace("\"RECTANGLE\"", "\"PERSON_SHAPE\"")
        val error = runCatching { AnimationSceneCardParser.decode(invalid) }.exceptionOrNull()
        assertTrue(error?.message.orEmpty().contains("Unsupported drawing shape"))
    }

    @Test
    fun preservesUnsupportedSubjectsAndAssemblerRefusesPlaceholderGeneration() {
        val invalid = twoSceneCard.replace(
            "\"title\": \"Box journey\",",
            "\"title\": \"Box journey\",\n  \"unsupportedSubjects\": [\"human figure\"],",
        )
        val card = AnimationSceneCardParser.decode(invalid)
        assertEquals(listOf("human figure"), card.unsupportedSubjects)
        val error = runCatching {
            AnimationSceneCardPlanAssembler.assemble(card, 24, AnimationStage(1920, 1080))
        }.exceptionOrNull()
        assertTrue(error?.message.orEmpty().contains("not yet supported"))
    }

    @Test
    fun rejectsSubjectIdsReservedForGeneratedBackgrounds() {
        val invalid = twoSceneCard.replace("\"id\": \"blue_box\"", "\"id\": \"scene_bg_1\"")
        val error = runCatching { AnimationSceneCardParser.decode(invalid) }.exceptionOrNull()
        assertTrue(error?.message.orEmpty().contains("reserved for generated scene backgrounds"))
    }

    @Test
    fun rejectsMotionKeyframesThatDoNotStartAtZero() {
        val invalid = twoSceneCard.replaceFirst("\"progress\": 0.0", "\"progress\": 0.5")
        val error = runCatching { AnimationSceneCardParser.decode(invalid) }.exceptionOrNull()
        assertTrue(error != null)
    }
}
