package com.sarim.frameoverlay.parser

import android.graphics.Color
import android.graphics.PointF
import com.sarim.frameoverlay.model.AnimationDrawingPoint
import com.sarim.frameoverlay.model.AnimationFrame
import com.sarim.frameoverlay.model.AnimationProductionPlanValidator
import com.sarim.frameoverlay.model.AnimationStage
import com.sarim.frameoverlay.model.ColorRole
import com.sarim.frameoverlay.model.FillTarget
import com.sarim.frameoverlay.model.NormalizedStroke
import com.sarim.frameoverlay.model.StrokeLayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.math.abs

private data class RenderedBoxBounds(
    val minX: Int,
    val maxX: Int,
    val minY: Int,
    val maxY: Int,
    val pixelCount: Int,
) {
    val width: Int get() = maxX - minX + 1
    val height: Int get() = maxY - minY + 1
    val centerX: Float get() = (minX + maxX) * 0.5f
}

/**
 * Comprehensive regression and acceptance test suite for Sflip's hybrid script-to-animation
 * pipeline: compact scene card -> semantic reconciliation -> semantic scene graph & spatial solver
 * -> deterministic subject constructors -> deterministic motion engine -> NativeScriptDrawingCompiler
 * -> GeneratedAnimationVerifier -> KinetiFrameProjectImporter.
 */
@RunWith(RobolectricTestRunner::class)
class ScriptToAnimationRegressionTest {
    private val blueBoxScript =
        "A blue rectangular box slides from the left to the right across a flat grey floor, then stops. Fixed camera, 2 seconds."

    private val stage1080p = AnimationStage(1920, 1080)

    /** Exact semantic failure observed from script-brain.litertlm on CMF Phone 1. */
    private val brokenBlueBoxModelOutput = """
        {
          "schemaVersion": 1,
          "title": "Box slide",
          "unsupportedSubjects": [],
          "scenes": [{
            "title": "Box slides",
            "description": "A box on a floor.",
            "durationSeconds": 2.0,
            "background": {"skyColor": "SKY_BG", "groundColor": "STONE", "groundY": 0.78},
            "subjects": [{
              "id": "box_1",
              "name": "box",
              "description": "a box",
              "shape": "RECTANGLE",
              "color": "RED",
              "x": 0.5,
              "y": 0.5,
              "width": 0.18,
              "height": 0.18,
              "motionName": "slide",
              "motionIntent": "slide across floor",
              "keyframes": [
                {"progress": 0.0, "x": 0.5, "y": 0.5, "rotationDegrees": 0, "scaleX": 1, "scaleY": 1},
                {"progress": 1.0, "x": 0.5, "y": 0.5, "rotationDegrees": 0, "scaleX": 1, "scaleY": 1}
              ]
            }]
          }]
        }
    """.trimIndent()

    @Test
    fun blueRectangularBoxAcceptanceTestReconcilesCompilesAndRendersDistinctMovingFrames() {
        val plan = LocalScriptBrain.buildPlanFromSceneCardResponse(
            rawResponse = brokenBlueBoxModelOutput,
            script = blueBoxScript,
            fps = 24,
            stage = stage1080p,
            defaultDurationSec = 2.0f,
        )
        AnimationProductionPlanValidator.requireValid(plan)
        assertEquals(24, plan.fps)
        assertEquals(48, plan.totalFrames)
        assertEquals(stage1080p, plan.stage)

        val boxSubject = plan.subjects.single { it.id == "box_1" }
        val boxBlueprint = requireNotNull(boxSubject.drawingBlueprint)
        assertTrue(
            "Normalized width (${boxBlueprint.scaleX}) must exceed height (${boxBlueprint.scaleY}).",
            boxBlueprint.scaleX > boxBlueprint.scaleY,
        )
        assertEquals(ColorRole.WATER, boxBlueprint.parts.single().fillRole)
        assertEquals(false, boxBlueprint.parts.single().smooth)

        val project = NativeScriptDrawingCompiler.compile(plan)
        val qa = GeneratedAnimationVerifier.verify(plan, project)
        assertTrue("Pre-import QA must pass: ${qa.failures}", qa.passed)
        assertEquals(48, project.frames.size)
        assertEquals(2, project.layerNames.size)

        val bgLayer = project.layerNames.entries.single { it.value.endsWith("background") }.key
        val boxLayer = project.layerNames.entries.single { it.value.endsWith("subject") }.key

        project.frames.forEachIndexed { idx, frame ->
            val boxStroke = frame.foregroundStrokes.single { it.layerIndex == boxLayer }
            assertEquals("Frame $idx rectangle must preserve 5 points (4 corners + close).", 5, boxStroke.points.size)
        }

        val firstBgPoints = project.frames.first().foregroundStrokes
            .filter { it.layerIndex == bgLayer }
            .map { s -> s.points.map { it.x to it.y } }
        assertTrue(
            "Background layer must stay completely static for a fixed camera.",
            project.frames.all { frame ->
                frame.foregroundStrokes.filter { it.layerIndex == bgLayer }
                    .map { s -> s.points.map { it.x to it.y } } == firstBgPoints
            },
        )

        val renderW = 480
        val renderH = 270
        val skyColor = Color.rgb(151, 207, 239)
        val floorColor = Color.rgb(130, 132, 137)
        val blueColor = Color.rgb(70, 144, 194)

        val bgBitmap = KinetiFrameProjectImporter.renderLayer(project.frames.first(), bgLayer, renderW, renderH)
        try {
            assertPaintedColor("Upper canvas must be sky blue, not grey.", skyColor, bgBitmap.getPixel(renderW / 2, 40))
            assertPaintedColor("Lower canvas must be flat grey floor.", floorColor, bgBitmap.getPixel(renderW / 2, 240))
            assertNotEquals(bgBitmap.getPixel(renderW / 2, 40), bgBitmap.getPixel(renderW / 2, 240))

            var skyPixels = 0
            var greyPixels = 0
            for (y in 0 until renderH) {
                for (x in 0 until renderW) {
                    val px = bgBitmap.getPixel(x, y)
                    if (isPaintedShade(skyColor, px)) skyPixels++ else if (isPaintedShade(floorColor, px)) greyPixels++
                }
            }
            // Painted far hills and clouds now cover part of the sky; a grey-sky regression would score ~0.
            assertTrue("Sky must cover upper majority ($skyPixels px).", skyPixels > renderW * renderH * 0.55)
            assertTrue("Grey floor must stay confined to bottom strip ($greyPixels px).", greyPixels in (renderW * renderH * 0.15).toInt()..(renderW * renderH * 0.30).toInt())
        } finally {
            bgBitmap.recycle()
        }

        fun measureBlueBox(frameIndex: Int): RenderedBoxBounds {
            val bmp = KinetiFrameProjectImporter.renderLayer(project.frames[frameIndex], boxLayer, renderW, renderH)
            try {
                var minX = renderW
                var maxX = -1
                var minY = renderH
                var maxY = -1
                var count = 0
                for (y in 0 until renderH) {
                    for (x in 0 until renderW) {
                        if (isPaintedShade(blueColor, bmp.getPixel(x, y))) {
                            count++
                            if (x < minX) minX = x
                            if (x > maxX) maxX = x
                            if (y < minY) minY = y
                            if (y > maxY) maxY = y
                        }
                    }
                }
                return RenderedBoxBounds(minX, maxX, minY, maxY, count)
            } finally {
                bmp.recycle()
            }
        }

        val startBounds = measureBlueBox(0)
        val midBounds = measureBlueBox(15)
        val lateMoveBounds = measureBlueBox(30)
        val holdStartBounds = measureBlueBox(40)
        val endBounds = measureBlueBox(47)

        assertTrue("Frame 0 must contain clearly visible blue fill pixels.", startBounds.pixelCount > 1_500)
        assertTrue(
            "Rendered box width (${startBounds.width}px) must exceed height (${startBounds.height}px).",
            startBounds.width > startBounds.height * 1.5f,
        )
        assertTrue("Box must start on left half.", startBounds.centerX < renderW * 0.30f)
        assertTrue("Box must stop on right half.", endBounds.centerX > renderW * 0.70f)
        assertTrue(startBounds.centerX < midBounds.centerX && midBounds.centerX < lateMoveBounds.centerX && lateMoveBounds.centerX < endBounds.centerX)
        assertEquals(holdStartBounds.minX, endBounds.minX)
        assertEquals(holdStartBounds.maxX, endBounds.maxX)
        assertTrue(GeneratedAnimationVerifier.isLayerHeld(project, boxLayer, 38, 47))

        val expectedFloorY = (0.78f * renderH).toInt()
        assertTrue(abs(startBounds.maxY - expectedFloorY) <= 8)

        val movingCenters = (0..36).map { idx ->
            project.frames[idx].foregroundStrokes.single { it.layerIndex == boxLayer }
                .points.map { it.x }.average().toFloat()
        }
        assertTrue(movingCenters.zipWithNext().all { (a, b) -> b > a + 0.0005f })
    }

    @Test
    fun variedTestScriptsAThroughHCompileAndPassQualityGate() {
        val scripts = linkedMapOf(
            "Test A (Red ball 3 bounces from table)" to "A red ball falls from a table, bounces three times on a grey floor, and stops.",
            "Test B (Blue box slide)" to blueBoxScript,
            "Test C (Boy walks to tree and waves)" to "A boy walks from the left side of the screen to a tree, stops, and waves.",
            "Test D (Brown dog runs beside tree)" to "A brown dog runs across a green field and stops beside a tree.",
            "Test E (Red car drives and turns)" to "A red car drives from left to right on a road and then turns toward the background.",
            "Test F (Bird flies tree to roof while cat watches)" to "A bird flies from a tree and lands on a roof while a cat watches from the ground.",
            "Test G (Person opens door enters room closes door)" to "A person opens a door, walks into the room, and closes the door.",
            "Test H (Clouds move while tree sways)" to "Clouds move slowly across the sky while a tree sways in the wind.",
        )
        scripts.forEach { (label, script) ->
            val plan = DeterministicSceneCardFallback.tryBuildPlan(script, 24, stage1080p, 2.0f)
            assertNotNull("$label must produce a deterministic scene-card plan.", plan)
            val validPlan = requireNotNull(plan)
            AnimationProductionPlanValidator.requireValid(validPlan)
            val project = NativeScriptDrawingCompiler.compile(validPlan)
            assertEquals("$label should generate 48 frames at 24fps.", 48, project.frames.size)
            val report = GeneratedAnimationVerifier.verify(validPlan, project, sourceScript = script)
            assertTrue("$label failed QA: ${report.failures}", report.passed)
            val maxDistinct = report.metrics.distinctFrameCountsByLayer.values.maxOrNull() ?: 0
            assertTrue("$label must have animated changing frames (maxDistinct=$maxDistinct).", maxDistinct >= 15)
        }
    }

    @Test
    fun multiSubjectIntentIsScopedPerEntityAndOverridesContradictoryModelDefaults() {
        val script = "A red ball bounces vertically while a blue rectangular box slides from left to right across a flat grey floor, then stops. Fixed camera, 2 seconds."
        val response = """
            {
              "schemaVersion": 1,
              "title": "Ball and box",
              "unsupportedSubjects": [],
              "scenes": [{
                "title": "Ball and box",
                "description": "A ball bounces while a box slides.",
                "durationSeconds": 2.0,
                "background": {"skyColor": "STONE", "groundColor": "STONE", "groundY": 0.78},
                "subjects": [
                  {
                    "id": "ball_1", "name": "ball", "description": "a ball",
                    "shape": "BALL", "color": "BLACK",
                    "x": 0.5, "y": 0.5, "width": 0.11, "height": 0.11,
                    "motionName": "stop_and_hold", "motionIntent": "remains stationary",
                    "keyframes": [
                      {"progress": 0.0, "x": 0.5, "y": 0.5},
                      {"progress": 1.0, "x": 0.5, "y": 0.5}
                    ]
                  },
                  {
                    "id": "box_1", "name": "box", "description": "a box",
                    "shape": "RECTANGLE", "color": "RED",
                    "x": 0.5, "y": 0.5, "width": 0.18, "height": 0.18,
                    "motionName": "stop_and_hold", "motionIntent": "remains stationary",
                    "keyframes": [
                      {"progress": 0.0, "x": 0.5, "y": 0.5},
                      {"progress": 1.0, "x": 0.5, "y": 0.5}
                    ]
                  }
                ]
              }]
            }
        """.trimIndent()

        val plan = LocalScriptBrain.buildPlanFromSceneCardResponse(response, script, 24, stage1080p, 2f)
        val ball = plan.subjects.single { it.id == "ball_1" }
        val box = plan.subjects.single { it.id == "box_1" }
        assertEquals(ColorRole.RED, ball.drawingBlueprint!!.parts.first { it.fillRole != null }.fillRole)
        assertEquals(ColorRole.WATER, box.drawingBlueprint!!.parts.single().fillRole)
        assertTrue(box.drawingBlueprint!!.scaleX > box.drawingBlueprint!!.scaleY)

        val ballAction = plan.actions.single { it.subjectId == "ball_1" }
        val boxAction = plan.actions.single { it.subjectId == "box_1" }
        assertTrue(ballAction.keyPoses.maxOf { it.jointTransforms.getValue("root").y } -
            ballAction.keyPoses.minOf { it.jointTransforms.getValue("root").y } > 0.05f)
        assertTrue(boxAction.keyPoses.last().jointTransforms.getValue("root").x >
            boxAction.keyPoses.first().jointTransforms.getValue("root").x + 0.2f)
        val project = NativeScriptDrawingCompiler.compile(plan)
        val qa = GeneratedAnimationVerifier.verify(plan, project, sourceScript = script)
        assertTrue("Multi-subject QA failed: ${qa.failures}", qa.passed)

        val firstBoxPose = boxAction.keyPoses.first()
        val lastBoxPose = boxAction.keyPoses.last()
        val stationaryBoxAction = boxAction.copy(
            actionName = "stop_and_hold",
            motionIntent = "remains stationary",
            keyPoses = listOf(firstBoxPose, lastBoxPose.copy(jointTransforms = firstBoxPose.jointTransforms)),
        )
        val invalidPlan = plan.copy(actions = plan.actions.map {
            if (it.subjectId == "box_1") stationaryBoxAction else it
        })
        val invalidProject = NativeScriptDrawingCompiler.compile(invalidPlan)
        val invalidQa = GeneratedAnimationVerifier.verify(invalidPlan, invalidProject, sourceScript = script)
        assertTrue(
            "Per-subject semantic QA did not reject the stationary box: ${invalidQa.failures}",
            invalidQa.failures.any { it.contains("script_motion_kind_box_1") },
        )

        val background = plan.subjects.single { it.id.startsWith("scene_bg_") }
        val fills = background.drawingBlueprint!!.parts.associate { it.id to it.fillRole }
        assertNotEquals(fills["sky"], fills["ground"])
    }

    @Test
    fun differentSubjectTypesKeepTheirOwnMotionAndAppearanceIntent() {
        val script = "A red-shirted boy waves while a brown dog runs from left to right. Fixed camera, 2 seconds."
        val response = """
            {
              "schemaVersion": 1,
              "title": "Boy and dog",
              "unsupportedSubjects": [],
              "scenes": [{
                "title": "Boy and dog",
                "description": "A boy waves while a dog runs.",
                "durationSeconds": 2.0,
                "background": {"skyColor": "SKY_BG", "groundColor": null, "groundY": 0.78},
                "subjects": [
                  {
                    "id": "boy_1", "name": "boy", "description": "a boy in a red shirt", "styleHint": "boy",
                    "shape": "HUMAN", "color": "WHITE",
                    "x": 0.3, "y": 0.6, "width": 0.14, "height": 0.18,
                    "motionName": "stop_and_hold", "motionIntent": "remains stationary",
                    "keyframes": [
                      {"progress": 0.0, "x": 0.3, "y": 0.6},
                      {"progress": 1.0, "x": 0.3, "y": 0.6}
                    ]
                  },
                  {
                    "id": "dog_1", "name": "dog", "description": "a brown dog", "styleHint": "dog",
                    "shape": "ANIMAL", "color": "WHITE",
                    "x": 0.5, "y": 0.6, "width": 0.18, "height": 0.16,
                    "motionName": "stop_and_hold", "motionIntent": "remains stationary",
                    "keyframes": [
                      {"progress": 0.0, "x": 0.5, "y": 0.6},
                      {"progress": 1.0, "x": 0.5, "y": 0.6}
                    ]
                  }
                ]
              }]
            }
        """.trimIndent()

        val plan = LocalScriptBrain.buildPlanFromSceneCardResponse(response, script, 24, stage1080p, 2f)
        val boy = plan.subjects.single { it.id == "boy_1" }
        val dog = plan.subjects.single { it.id == "dog_1" }
        assertEquals(ColorRole.RED, boy.drawingBlueprint!!.parts.first { it.fillRole != null }.fillRole)
        assertEquals(ColorRole.WOOD, dog.drawingBlueprint!!.parts.first { it.fillRole != null }.fillRole)
        val boyAction = plan.actions.single { it.subjectId == "boy_1" }
        assertEquals("wave", boyAction.actionName)
        val armAngles = boyAction.keyPoses.mapNotNull { it.jointTransforms["right_arm"]?.rotationDegrees }
        assertTrue(armAngles.maxOrNull()!! - armAngles.minOrNull()!! > 10f)
        val dogAction = plan.actions.single { it.subjectId == "dog_1" }
        assertEquals("run", dogAction.actionName)
        assertTrue(dogAction.keyPoses.last().jointTransforms.getValue("root").x >
            dogAction.keyPoses.first().jointTransforms.getValue("root").x + 0.2f)
    }

    @Test
    fun prepositionalSupportObjectsDoNotInheritTheActorsMotion() {
        val ball = AnimationSceneCardSubject(
            id = "ball", name = "ball", description = "a red ball",
            shape = AnimationSceneCardShape.BALL, color = ColorRole.RED,
            x = 0.4f, y = 0.4f, width = 0.1f, height = 0.1f,
            motionName = "bounce", motionIntent = "bounces", keyframes = emptyList(),
        )
        val table = AnimationSceneCardSubject(
            id = "table", name = "table", description = "a table",
            shape = AnimationSceneCardShape.ENVIRONMENT_OBJECT, color = ColorRole.WOOD,
            x = 0.5f, y = 0.7f, width = 0.3f, height = 0.1f,
            motionName = "stop_and_hold", motionIntent = "stationary", keyframes = emptyList(),
        )
        val script = "A red ball falls from a table, bounces three times on a grey floor, and stops."
        val subjects = listOf(ball, table)
        val ballScope = AnimationSceneCardScriptNormalizer.subjectScriptScope(ball, subjects, script)
        val tableScope = AnimationSceneCardScriptNormalizer.subjectScriptScope(table, subjects, script)
        assertTrue(ballScope.motionText.contains("falls"))
        assertTrue(ballScope.motionText.contains("bounces"))
        assertFalse(tableScope.motionText.contains("falls"))
        assertFalse(tableScope.motionText.contains("bounces"))
    }

    @Test
    fun stopAndHoldTokenIsRecognizedWithoutMaskingAnActiveMotion() {
        assertEquals(MotionKind.STOP_AND_HOLD, MotionKind.infer("stop_and_hold"))
        assertEquals(MotionKind.SLIDE, MotionKind.infer("stop_and_hold, then the box slides left to right"))
    }

    @Test
    fun malformedModelOutputDoesNotSilentlySwitchToTheDeterministicRoute() {
        val error = runCatching {
            LocalScriptBrain.buildPlanFromSceneCardResponse(
                rawResponse = "not valid JSON",
                script = blueBoxScript,
                fps = 24,
                stage = stage1080p,
                defaultDurationSec = 2f,
            )
        }.exceptionOrNull()
        assertTrue(error?.message.orEmpty().contains("No deterministic fallback was substituted"))
    }

    @Test
    fun sameColorSkyAndGroundAreAutomaticallySeparated() {
        val allGreyCard = brokenBlueBoxModelOutput.replace("\"skyColor\": \"SKY_BG\"", "\"skyColor\": \"STONE\"")
        val decoded = AnimationSceneCardParser.decode(allGreyCard)
        val reconciled = AnimationSceneCardScriptNormalizer.reconcile(decoded, blueBoxScript, 24)
        val bg = reconciled.card.scenes.single().background
        assertEquals(ColorRole.STONE, bg.groundColor)
        assertNotEquals(bg.groundColor, bg.skyColor)
        assertEquals(ColorRole.SKY_BG, bg.skyColor)
        assertTrue(reconciled.repairs.any { it.contains("separated skyColor") })
    }

    @Test
    fun emptyKeyframesAndReversedDirectionAreRepairedFromScript() {
        val emptyKeysJson = """
            {
              "schemaVersion": 1,
              "title": "Empty keys",
              "scenes": [{
                "title": "Scene 1",
                "durationSeconds": 1.0,
                "background": {"skyColor": "SKY_BG", "groundColor": "STONE", "groundY": 0.78},
                "subjects": [{
                  "id": "box_1",
                  "name": "box",
                  "description": "a plain box",
                  "shape": "RECTANGLE",
                  "color": "RED",
                  "x": 0.5,
                  "y": 0.5,
                  "width": 0.18,
                  "height": 0.18,
                  "motionName": "scene_motion",
                  "motionIntent": "on floor"
                }]
              }]
            }
        """.trimIndent()
        val reconciled = AnimationSceneCardScriptNormalizer.reconcile(
            AnimationSceneCardParser.decode(emptyKeysJson),
            blueBoxScript,
            24,
        )
        val scene = reconciled.card.scenes.single()
        assertEquals(2.0f, scene.durationSeconds, 0.001f)
        val box = scene.subjects.single()
        assertEquals(ColorRole.WATER, box.color)
        assertTrue(box.width > box.height)
        assertTrue(box.keyframes.first().x < box.keyframes.last().x)

        val reversedJson = brokenBlueBoxModelOutput
            .replaceFirst("\"x\": 0.5, \"y\": 0.5, \"rotationDegrees\": 0", "\"x\": 0.8, \"y\": 0.5, \"rotationDegrees\": 0")
            .replaceFirst("\"x\": 0.5, \"y\": 0.5, \"rotationDegrees\": 0", "\"x\": 0.2, \"y\": 0.5, \"rotationDegrees\": 0")
        val fixedDir = AnimationSceneCardScriptNormalizer.reconcile(
            AnimationSceneCardParser.decode(reversedJson),
            blueBoxScript,
            24,
        ).card.scenes.single().subjects.single()
        assertTrue(fixedDir.keyframes.first().x < fixedDir.keyframes.last().x)
    }

    @Test
    fun rightToLeftSlideMovesRightToLeftAndHolds() {
        val rtlScript = "A green rectangular box slides from the right to the left across a flat grey floor, then stops. Fixed camera, 2 seconds."
        val plan = LocalScriptBrain.buildPlanFromSceneCardResponse(brokenBlueBoxModelOutput, rtlScript, 24, stage1080p, 2f)
        val project = NativeScriptDrawingCompiler.compile(plan)
        assertEquals(48, project.frames.size)
        val boxLayer = project.layerNames.entries.single { it.value.endsWith("subject") }.key
        fun cx(frame: Int) = project.frames[frame].foregroundStrokes.single { it.layerIndex == boxLayer }.points.map { it.x }.average().toFloat()
        assertEquals(ColorRole.FOLIAGE, project.frames.first().foregroundFills.single { it.layerIndex == boxLayer }.colorRole)
        assertTrue(cx(0) > 0.70f)
        assertTrue(cx(47) < 0.30f)
        assertTrue(cx(10) < cx(0) && cx(25) < cx(10))
        assertEquals(cx(40), cx(47), 0.0001f)
    }

    @Test
    fun stationaryObjectRemainsCompletelyStationaryAcrossAllFrames() {
        val staticScript = "A blue rectangular box stays still on a flat grey floor. Fixed camera, 1 second."
        val plan = LocalScriptBrain.buildPlanFromSceneCardResponse(
            brokenBlueBoxModelOutput.replace("\"durationSeconds\": 2.0", "\"durationSeconds\": 1.0")
                .replace("\"motionName\": \"slide\"", "\"motionName\": \"stop_and_hold\""),
            staticScript,
            24,
            stage1080p,
            1f,
        )
        val project = NativeScriptDrawingCompiler.compile(plan)
        assertEquals(24, project.frames.size)
        val boxLayer = project.layerNames.entries.single { it.value.endsWith("subject") }.key
        assertTrue(GeneratedAnimationVerifier.isLayerHeld(project, boxLayer, 0, 23))
    }

    @Test
    fun nestedPolygonsAndOpenDetailStrokesNeverHijackFillSelection() {
        val sky = NormalizedStroke(
            points = listOf(PointF(0f, 0f), PointF(1f, 0f), PointF(1f, 1f), PointF(0f, 1f), PointF(0f, 0f)),
            layer = StrokeLayer.FOREGROUND, colorRole = ColorRole.OUTLINE, layerIndex = 1,
        )
        val ground = NormalizedStroke(
            points = listOf(PointF(0f, 0.78f), PointF(1f, 0.78f), PointF(1f, 1f), PointF(0f, 1f), PointF(0f, 0.78f)),
            layer = StrokeLayer.FOREGROUND, colorRole = ColorRole.OUTLINE, layerIndex = 1,
        )
        val openCrack = NormalizedStroke(
            points = listOf(PointF(0.45f, 0.85f), PointF(0.55f, 0.85f), PointF(0.55f, 0.93f), PointF(0.46f, 0.92f)),
            layer = StrokeLayer.FOREGROUND, colorRole = ColorRole.OUTLINE, layerIndex = 1,
        )
        val frame = AnimationFrame(
            foregroundStrokes = listOf(sky, ground, openCrack),
            foregroundFills = listOf(
                FillTarget(PointF(0.5f, 0.3f), StrokeLayer.FOREGROUND, ColorRole.SKY_BG, layerIndex = 1),
                FillTarget(PointF(0.5f, 0.89f), StrokeLayer.FOREGROUND, ColorRole.STONE, layerIndex = 1),
            ),
        )
        val bmp = KinetiFrameProjectImporter.renderLayer(frame, 1, 200, 100)
        try {
            assertPaintedColor(Color.rgb(151, 207, 239), bmp.getPixel(100, 25))
            assertPaintedColor(Color.rgb(130, 132, 137), bmp.getPixel(30, 90))
        } finally {
            bmp.recycle()
        }
    }

    @Test
    fun primitiveCornerPreservationHoldsForRectanglesTrianglesAndMultiSidedPolygons() {
        val hexCard = AnimationSceneCard(
            schemaVersion = 1,
            title = "Polygons",
            scenes = listOf(
                AnimationSceneCardScene(
                    title = "Shapes",
                    description = "Hexagon and rounded rect",
                    durationSeconds = 0.5f,
                    background = AnimationSceneCardBackground(ColorRole.SKY_BG, null, 0.78f),
                    subjects = listOf(
                        AnimationSceneCardSubject(
                            id = "hex", name = "Hexagon", description = "A yellow hexagon",
                            shape = AnimationSceneCardShape.POLYGON, color = ColorRole.ACCENT,
                            x = 0.3f, y = 0.5f, width = 0.2f, height = 0.2f,
                            motionName = "hold", motionIntent = "stay still", keyframes = emptyList(), sides = 6,
                        ),
                        AnimationSceneCardSubject(
                            id = "rrect", name = "Rounded box", description = "A blue rounded rectangle",
                            shape = AnimationSceneCardShape.ROUNDED_RECTANGLE, color = ColorRole.WATER,
                            x = 0.7f, y = 0.5f, width = 0.24f, height = 0.14f,
                            motionName = "hold", motionIntent = "stay still", keyframes = emptyList(), cornerRadius = 0.2f,
                        ),
                    ),
                ),
            ),
        )
        val project = NativeScriptDrawingCompiler.compile(
            AnimationSceneCardPlanAssembler.assemble(hexCard, 12, stage1080p),
        )
        val hexLayer = project.layerNames.entries.single { it.value.startsWith("Hexagon") }.key
        val rrectLayer = project.layerNames.entries.single { it.value.startsWith("Rounded box") }.key
        assertEquals(7, project.frames.first().foregroundStrokes.single { it.layerIndex == hexLayer }.points.size)
        assertTrue(project.frames.first().foregroundStrokes.single { it.layerIndex == rrectLayer }.points.size > 8)
    }

    @Test
    fun everyRegisteredPrimitiveSemanticAndCompositeConstructorValidatesCompilesAndRenders() {
        val sampleComponents = listOf(
            SubjectComponentSpec("base", "RECTANGLE", ColorRole.WOOD, 0.5f, 0.78f, 0.5f, 0.28f, depthOrder = 0),
            SubjectComponentSpec("stem", "RECTANGLE", ColorRole.METAL, 0.5f, 0.50f, 0.12f, 0.36f, depthOrder = 1),
            SubjectComponentSpec("shade", "TRIANGLE", ColorRole.ACCENT, 0.5f, 0.26f, 0.62f, 0.30f, depthOrder = 2),
        )
        AnimationSceneCardShape.entries.forEach { shape ->
            val subject = AnimationSceneCardSubject(
                id = "sub_${shape.name.lowercase()}",
                name = shape.name.lowercase(),
                description = "Test ${shape.name.lowercase()}",
                shape = shape,
                color = ColorRole.WATER,
                x = 0.5f, y = 0.5f, width = 0.26f, height = 0.22f,
                motionName = "hold", motionIntent = "remain visible", keyframes = emptyList(),
                components = if (shape == AnimationSceneCardShape.COMPOSITE) sampleComponents else emptyList(),
                approximationNote = if (shape == AnimationSceneCardShape.COMPOSITE) "Stylized 3-part lamp" else null,
            )
            val card = AnimationSceneCard(
                schemaVersion = 1,
                title = "Constructor ${shape.name}",
                scenes = listOf(
                    AnimationSceneCardScene(
                        title = "S1", description = "Test", durationSeconds = 0.5f,
                        background = AnimationSceneCardBackground(ColorRole.SKY_BG, ColorRole.STONE, 0.80f),
                        subjects = listOf(subject),
                    ),
                ),
            )
            val plan = AnimationSceneCardPlanAssembler.assemble(card, 12, stage1080p)
            AnimationProductionPlanValidator.requireValid(plan)
            val project = NativeScriptDrawingCompiler.compile(plan)
            val layer = project.layerNames.entries.single { it.value.endsWith("subject") }.key
            val bmp = KinetiFrameProjectImporter.renderLayer(project.frames.first(), layer, 160, 90)
            try {
                var opaque = 0
                for (y in 0 until 90) {
                    for (x in 0 until 160) {
                        if (Color.alpha(bmp.getPixel(x, y)) > 0) opaque++
                    }
                }
                assertTrue("Constructor $shape must render visible pixels (found $opaque).", opaque > 15)
            } finally {
                bmp.recycle()
            }
        }
    }

    @Test
    fun allMotionGeneratorsAndSequentialActionsProduceValidDistinctFrames() {
        MotionKind.entries.forEach { kind ->
            val samples = MotionGeneratorRegistry.generate(
                MotionSpec(
                    kind = kind,
                    startFrame = 0, endFrameExclusive = 24, fps = 24,
                    startX = 0.2f, startY = 0.4f, endX = 0.8f, endY = 0.7f,
                    holdFraction = 0.15f, groundY = 0.78f, stage = stage1080p,
                    secondaryJointIds = listOf("left_leg", "right_leg", "left_arm", "right_arm", "left_wing", "right_wing", "tail", "canopy", "door_panel"),
                    waypoints = listOf(
                        AnimationDrawingPoint(0.2f, 0.7f),
                        AnimationDrawingPoint(0.5f, 0.3f),
                        AnimationDrawingPoint(0.8f, 0.7f),
                    ),
                ),
            )
            assertEquals("Kind $kind must emit 24 frames.", 24, samples.size)
            assertEquals(24, samples.map { it.frameIndex }.distinct().size)
            if (kind == MotionKind.STOP_AND_HOLD) {
                assertTrue(samples.all { it.x == 0.2f && it.y == 0.4f })
            } else {
                val varied = samples.map {
                    listOf(it.x, it.y, it.rotationDegrees, it.scaleX, it.scaleY, it.secondaryJointRotations, it.secondaryJointScaleX)
                }.distinct().size
                assertTrue("Kind $kind must produce distinct intermediate poses (got $varied).", varied >= 10)
            }
            if (kind == MotionKind.ROLL) {
                assertTrue(abs(samples.last().rotationDegrees) > 180f)
            }
        }
    }

    @Test
    fun continuityTrackerAndSpatialLayoutSolverBehaveDeterministically() {
        val table = AnimationSceneCardSubject(
            id = "table", name = "Table", description = "Wood table",
            shape = AnimationSceneCardShape.FURNITURE, color = ColorRole.WOOD,
            x = 0.30f, y = 0.68f, width = 0.24f, height = 0.24f,
            motionName = "stop_and_hold", motionIntent = "static", keyframes = emptyList(), styleHint = "table",
        )
        val onTable = SpatialLayoutSolver.resolve(AnimationSceneCardShape.BALL, 0.10f, 0.10f, table, SpatialRelation.ON, 0.78f)
        assertTrue("Ball ON table must sit higher than table center.", onTable.y < table.y)
        val beside = SpatialLayoutSolver.resolve(AnimationSceneCardShape.HUMAN, 0.14f, 0.34f, table, SpatialRelation.BESIDE, 0.78f)
        assertTrue("Human BESIDE left table should stand to its right.", beside.x > table.x)

        val card = AnimationSceneCard(
            schemaVersion = 1, title = "Continuity",
            scenes = listOf(
                AnimationSceneCardScene("S1", "", 1f, AnimationSceneCardBackground(ColorRole.SKY_BG, ColorRole.STONE, 0.78f), listOf(table)),
                AnimationSceneCardScene("S2", "", 1f, AnimationSceneCardBackground(ColorRole.SKY_BG, ColorRole.STONE, 0.78f), listOf(table.copy(color = ColorRole.RED))),
            ),
        )
        assertFalse(ContinuityTracker.analyze(card).driftWarnings.isEmpty())
        val explicit = listOf(AppearanceChangeEvent(1, "table", "Painted red", newColor = ColorRole.RED))
        assertTrue(ContinuityTracker.analyze(card, explicit).driftWarnings.isEmpty())
    }

    @Test
    fun colorAliasesMarkdownFencesAndTrailingCommasRecoverCleanly() {
        val fenced = """
            ```json
            {
              "schemaVersion": 1,
              "title": "Fenced blue box",
              "scenes": [{
                "title": "Slide",
                "durationSeconds": 2.0,
                "background": {"skyColor": "SKY_BLUE", "groundColor": "GREY", "groundY": 0.78,},
                "subjects": [{
                  "id": "b1",
                  "name": "blue box",
                  "description": "a blue rectangular box",
                  "shape": "RECTANGLE",
                  "color": "BLUE",
                  "x": 0.2, "y": 0.7, "width": 0.24, "height": 0.14,
                  "motionName": "slide", "motionIntent": "slides left to right",
                },],
              },],
            }
            ```
        """.trimIndent()
        val plan = LocalScriptBrain.buildPlanFromSceneCardResponse(fenced, blueBoxScript, 24, stage1080p, 2f)
        assertEquals(48, plan.totalFrames)
        assertEquals(ColorRole.WATER, plan.subjects.single { it.id == "b1" }.drawingBlueprint!!.parts.single().fillRole)
    }

    @Test
    fun unsupportedScriptsAndInvalidCardsFailClearly() {
        assertNull(DeterministicSceneCardFallback.tryBuildPlan("A giant dragon flies over a waterfall.", 24, stage1080p, 2f))
        // Camera words are supported now: the box still slides and the camera pans (was null when camera words were unsupported).
        val panned = DeterministicSceneCardFallback.tryBuildPlan("A blue box slides left to right as the camera pans right.", 24, stage1080p, 2f)
        assertTrue(panned?.shots.orEmpty().any { it.cameraIntent == "pan right" })

        val badColor = brokenBlueBoxModelOutput.replace("\"color\": \"RED\"", "\"color\": \"ULTRAVIOLET\"")
        assertTrue(runCatching { AnimationSceneCardParser.decode(badColor) }.exceptionOrNull()?.message.orEmpty().contains("Unsupported"))

        val badShape = brokenBlueBoxModelOutput.replace("\"shape\": \"RECTANGLE\"", "\"shape\": \"DRAGON_SHAPE\"")
        assertTrue(runCatching { AnimationSceneCardParser.decode(badShape) }.exceptionOrNull()?.message.orEmpty().contains("Unsupported drawing shape"))

        val withUnsupported = brokenBlueBoxModelOutput.replace("\"unsupportedSubjects\": []", "\"unsupportedSubjects\": [\"camera movement\"]")
        val err = runCatching {
            LocalScriptBrain.buildPlanFromSceneCardResponse(withUnsupported, blueBoxScript, 24, stage1080p, 2f)
        }.exceptionOrNull()
        assertTrue(err?.message.orEmpty().contains("not yet supported"))
    }

    @Test
    fun existingRedBallAcceptanceFactoryStillProducesValid48FrameBounce() {
        val redBallScript = "A small red ball falls from above, squashes on the floor, bounces once to a lower height, and settles motionless on the grey ground. Fixed camera, 2 seconds."
        val plan = requireNotNull(RedBallBouncePlanFactory.createIfSupported(redBallScript, 24, stage1080p, 2f))
        val project = NativeScriptDrawingCompiler.compile(plan)
        assertEquals(48, project.frames.size)
        val ballLayer = project.layerNames.entries.single { it.value.startsWith("Red ball") }.key
        val frame0 = KinetiFrameProjectImporter.renderLayer(project.frames.first(), ballLayer, 320, 180)
        try {
            assertPaintedColor(Color.rgb(220, 38, 38), frame0.getPixel(160, 32))
        } finally {
            frame0.recycle()
        }
    }
}
