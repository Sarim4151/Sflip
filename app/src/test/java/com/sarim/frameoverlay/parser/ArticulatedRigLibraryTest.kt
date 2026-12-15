package com.sarim.frameoverlay.parser

import com.sarim.frameoverlay.model.AnimationDrawingBlueprint
import com.sarim.frameoverlay.model.AnimationDrawingPartPlan
import com.sarim.frameoverlay.model.AnimationDrawingPoint
import com.sarim.frameoverlay.model.AnimationProductionPlan
import com.sarim.frameoverlay.model.AnimationStage
import com.sarim.frameoverlay.model.AnimationTransform2D
import com.sarim.frameoverlay.model.ColorRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.sin

/** Two-joint rig library: limb hierarchy, forward kinematics, and secondary motion. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ArticulatedRigLibraryTest {
    private val stage = AnimationStage(1920, 1080)

    private fun plan(script: String): AnimationProductionPlan {
        val plan = DeterministicSceneCardFallback.tryBuildPlan(script, 24, stage, 3f)
        assertNotNull("deterministic plan for: $script", plan)
        return plan!!
    }

    private fun blueprintWith(plan: AnimationProductionPlan, jointId: String): Pair<String, AnimationDrawingBlueprint> {
        val subject = plan.subjects.first { s -> s.drawingBlueprint?.joints?.any { it.id == jointId } == true }
        return subject.id to subject.drawingBlueprint!!
    }

    /** Range (max - min) of a joint's rotation over every key pose of a subject. */
    private fun rotationRange(plan: AnimationProductionPlan, subjectId: String, jointId: String): Float {
        val values = plan.actions.filter { it.subjectId == subjectId }
            .flatMap { a -> a.keyPoses.mapNotNull { it.jointTransforms[jointId]?.rotationDegrees } }
        return if (values.isEmpty()) 0f else values.max() - values.min()
    }

    private fun pointOn(jointId: String, p: AnimationDrawingPoint) =
        AnimationDrawingPartPlan("probe_$jointId", jointId, listOf(p), false, ColorRole.OUTLINE)

    private fun fk(bp: AnimationDrawingBlueprint, jointId: String, p: AnimationDrawingPoint, pose: Map<String, AnimationTransform2D>) =
        NativeScriptDrawingCompiler.transformLocalPoint(p, pointOn(jointId, p), bp.joints.associateBy { it.id }, pose, 1f, 1f)

    @Test
    fun humanRigDeclaresTwoJointArmsAndLegs() {
        val (_, bp) = blueprintWith(plan("A boy walks from the left to the right across a grey floor."), "left_shin")
        val parents = bp.joints.associate { it.id to it.parentId }
        assertEquals("left_leg", parents["left_shin"])
        assertEquals("right_leg", parents["right_shin"])
        assertEquals("left_arm", parents["left_forearm"])
        assertEquals("right_arm", parents["right_forearm"])
        assertTrue(bp.parts.any { it.id == "left_foot" && it.jointId == "left_shin" })
        assertTrue(bp.parts.any { it.id == "right_hand" && it.jointId == "right_forearm" })
    }

    @Test
    fun forwardKinematicsKeepsChildLimbsAttachedWhileTravelling() {
        val (_, bp) = blueprintWith(plan("A boy walks from the left to the right across a grey floor."), "left_shin")
        val joints = bp.joints.associateBy { it.id }
        val pose = buildMap {
            bp.joints.filter { it.parentId == null }.forEach { put(it.id, AnimationTransform2D(x = 0.4f, y = 0.05f, rotationDegrees = 6f)) }
            put("left_leg", AnimationTransform2D(x = 0f, y = 0f, rotationDegrees = -30f))
            put("left_shin", AnimationTransform2D(x = 0f, y = 0f, rotationDegrees = 45f))
            put("right_arm", AnimationTransform2D(x = 0f, y = 0f, rotationDegrees = 25f))
            put("right_forearm", AnimationTransform2D(x = 0f, y = 0f, rotationDegrees = -60f))
        }
        // The knee/elbow pivot must land in the same place whether it rides the upper or the lower bone.
        listOf("left_shin" to "left_leg", "right_forearm" to "right_arm").forEach { (child, parent) ->
            val pivot = AnimationDrawingPoint(joints.getValue(child).bindX, joints.getValue(child).bindY)
            val viaParent = fk(bp, parent, pivot, pose)
            val viaChild = fk(bp, child, pivot, pose)
            assertEquals("$child pivot x detached", viaParent.x, viaChild.x, 1e-4f)
            assertEquals("$child pivot y detached", viaParent.y, viaChild.y, 1e-4f)
        }
        // Root translation moves the whole rig rigidly, including the deepest joints.
        val rootOnly = bp.joints.filter { it.parentId == null }.associate { it.id to AnimationTransform2D(x = 0.4f, y = 0f) }
        val foot = fk(bp, "left_shin", AnimationDrawingPoint(0.43f, 0.93f), rootOnly)
        assertEquals(0.83f, foot.x, 1e-4f)
        assertEquals(0.93f, foot.y, 1e-4f)
    }

    @Test
    fun crouchKeepsFeetPlanted() {
        val (_, bp) = blueprintWith(plan("A boy walks from the left to the right across a grey floor."), "left_shin")
        val ids = bp.joints.map { it.id }
        val ankle = AnimationDrawingPoint(0.43f, 0.91f)
        val drop = ArticulatedPoseLibrary.crouchDrop(1f, ArticulatedPoseLibrary.HUMAN_LEG_LENGTH)
        val pose = ArticulatedPoseLibrary.crouch(ids, 1f, facing = 1f)
            .mapValues { AnimationTransform2D(x = 0f, y = 0f, rotationDegrees = it.value) }
            .toMutableMap()
        bp.joints.filter { it.parentId == null }.forEach { pose[it.id] = AnimationTransform2D(x = 0f, y = drop) }
        val posed = fk(bp, "left_shin", ankle, pose)
        assertEquals(ankle.x, posed.x, 0.005f)
        assertEquals(ankle.y, posed.y, 0.005f)
        val hip = bp.joints.first { it.id == "left_leg" }
        val posedHip = fk(bp, "left_leg", AnimationDrawingPoint(hip.bindX, hip.bindY), pose)
        assertTrue("hip must drop during crouch", posedHip.y - hip.bindY > 0.05f)
    }

    @Test
    fun walkAndRunFlexKneesAndElbows() {
        val walk = plan("A boy walks from the left to the right across a grey floor.")
        val (walker, _) = blueprintWith(walk, "left_shin")
        assertTrue(rotationRange(walk, walker, "left_shin") > 20f)
        assertTrue(rotationRange(walk, walker, "right_shin") > 20f)
        assertTrue(rotationRange(walk, walker, "left_forearm") > 3f)
        val run = plan("A girl runs from the left to the right across a grey floor.")
        val (runner, _) = blueprintWith(run, "left_shin")
        assertTrue(rotationRange(run, runner, "left_shin") > rotationRange(walk, walker, "left_shin"))
    }

    @Test
    fun quadrupedHasFourTwoJointLegs() {
        val cat = plan("A small orange cat walks across the grass, then jumps onto a rock.")
        val (catId, bp) = blueprintWith(cat, "front_lower")
        val parents = bp.joints.associate { it.id to it.parentId }
        assertEquals("front_leg", parents["front_lower"])
        assertEquals("back_leg", parents["back_lower"])
        assertEquals("front_leg_far", parents["front_lower_far"])
        assertEquals("back_leg_far", parents["back_lower_far"])
        assertTrue(rotationRange(cat, catId, "front_lower") > 15f)
        assertTrue(rotationRange(cat, catId, "back_leg_far") > 10f)
    }

    @Test
    fun birdWingtipsLagTheWing() {
        val bird = plan("A bird flies from a tree to a rooftop.")
        val (birdId, _) = blueprintWith(bird, "left_wingtip")
        assertTrue(rotationRange(bird, birdId, "left_wingtip") > 10f)
        val ids = listOf("left_wing", "left_wingtip")
        // Overlapping action: the wing peaks at phase pi/2, the tip later.
        val atWingPeak = ArticulatedPoseLibrary.wingFlap(ids, (Math.PI / 2).toFloat(), 40f)
        val later = ArticulatedPoseLibrary.wingFlap(ids, (Math.PI / 2 + 0.9).toFloat(), 40f)
        assertTrue(abs(later.getValue("left_wingtip")) > abs(atWingPeak.getValue("left_wingtip")))
        assertEquals(-40f, atWingPeak.getValue("left_wing"), 1e-3f)
    }

    @Test
    fun treeCanopyTopFollowsThrough() {
        val tree = plan("A tree sways in the wind while leaves fall.")
        val (treeId, bp) = blueprintWith(tree, "canopy_top")
        assertEquals("canopy", bp.joints.first { it.id == "canopy_top" }.parentId)
        assertTrue(rotationRange(tree, treeId, "canopy") > 5f)
        assertTrue(rotationRange(tree, treeId, "canopy_top") > 3f)
        val sway = ArticulatedPoseLibrary.canopySway(listOf("canopy", "canopy_top"), 0.25f, 1f, 7.5f)
        assertEquals(7.5f, sway.getValue("canopy"), 1e-3f)
        assertEquals(sin(Math.PI / 2 - 0.7).toFloat() * 4.5f, sway.getValue("canopy_top"), 1e-3f)
    }

    @Test
    fun pickUpBendsKneesInsteadOfSquashingTheBody() {
        val pick = plan("A boy picks up a red ball.")
        val (boy, _) = blueprintWith(pick, "left_shin")
        assertTrue("pick-up must bend the knees", rotationRange(pick, boy, "left_shin") > 40f)
        assertTrue("pick-up must reach with the arm", rotationRange(pick, boy, "right_arm") > 30f)
    }

    @Test
    fun articulatedScriptsCompileAndPassQa() {
        listOf(
            "A boy walks from the left to the right across a grey floor.",
            "A small orange cat walks across the grass, then jumps onto a rock.",
            "A bird flies from a tree to a rooftop.",
            "A tree sways in the wind while leaves fall.",
            "A girl waves at a dog.",
            "A boy picks up a red ball.",
        ).forEach { script ->
            val p = plan(script)
            val project = NativeScriptDrawingCompiler.compile(p, includeContactShadows = true)
            val qa = GeneratedAnimationVerifier.verify(p, project, script)
            assertTrue("QA failed for '$script': ${qa.failures}", qa.passed)
        }
    }

    @Test
    fun humanFaceHasEyesPupilsBrowsAndGenderedHair() {
        fun parts(script: String) = blueprintWith(plan(script), "left_shin").second.parts
        val girl = parts("A girl waves at a dog.")
        listOf("left_eye", "right_eye", "left_pupil", "right_pupil", "left_brow", "left_cheek", "back_hair").forEach { id ->
            assertTrue("missing $id", girl.any { it.id == id && it.jointId in setOf("head", "eyes", "gaze", "hair") })
        }
        val girlHairBottom = girl.first { it.id == "back_hair" }.points.maxOf { it.y }
        val boyHairBottom = parts("A boy walks from the left to the right across a grey floor.").first { it.id == "back_hair" }.points.maxOf { it.y }
        assertTrue("girl hair reaches the shoulders ($girlHairBottom vs $boyHairBottom)", girlHairBottom > boyHairBottom + 0.05f)
        assertEquals("depth orders are unique", girl.size, girl.map { it.depthOrder }.distinct().size)
    }

    @Test
    fun storyWordsDressTheCharacterAndColoursStayOnTheirNoun() {
        val clothes = setOf("cape", "beard", "hat", "skirt")
        fun outfit(script: String) = blueprintWith(plan(script), "left_shin").second.parts.map { it.id }.filter { it in clothes }.toSet()
        assertEquals(setOf("cape", "beard", "hat"), outfit("An old wizard walks across the grass."))
        assertEquals(setOf("skirt"), outfit("A woman in a blue dress waves at a dog."))
        assertEquals(setOf("cape"), outfit("A girl in a red cape walks to a tree."))
        assertEquals(emptySet<String>(), outfit("A boy walks from the left to the right across a grey floor."))
        // "red" belongs to the cape, not to the tree the girl walks to.
        val treeParts = plan("A girl in a red cape walks to a tree.").subjects
            .first { s -> s.drawingBlueprint?.joints?.any { it.id == "canopy" } == true }.drawingBlueprint!!.parts
        assertTrue(treeParts.none { it.fillRole == ColorRole.RED })
    }

    @Test
    fun manyStoryWordsGetTheirOwnDrawnBody() {
        fun names(script: String) = plan(script).subjects.map { it.name }.toSet()
        fun parts(script: String, name: String) = plan(script).subjects.first { it.name == name }.drawingBlueprint!!.parts.map { it.id }
        // Each word is named as written and drawn with the closest body: legs walk, wings flap, fins swim.
        assertTrue(names("A bear walks to a duck.").containsAll(setOf("Bear", "Duck")))
        assertTrue(names("A mother waves at a robot.").containsAll(setOf("Mother", "Robot")))
        assertTrue("front_lower" in parts("A lion runs across the grass.", "Lion"))
        assertTrue("left_wing" in parts("A swan flies over the pond.", "Swan"))
        assertTrue("left_upper_wing" in parts("A bee flies to a rose.", "Bee"))
        // Robot: human rig, metal head, antenna, no hair.
        val robot = parts("A robot walks to the right.", "Robot")
        assertTrue("antenna" in robot && "left_shin" in robot && "hair_cap" !in robot)
        // Dragon: quadruped legs plus wings.
        val dragon = parts("A green dragon walks to a rock.", "Dragon")
        assertTrue("wing" in dragon && "front_lower" in dragon)
    }

    @Test
    fun spokenLinesMoveTheMouthAndSetHowLongTheSceneLasts() {
        val talk = plan("A girl says \"Hello there, my good old friend, how are you today?\" to a boy.")
        val girl = talk.subjects.first { it.drawingBlueprint?.parts?.any { p -> p.id == "mouth_gape" } == true }
        assertTrue("human has a jaw wedge", girl.drawingBlueprint!!.parts.any { it.id == "mouth_gape" })
        assertTrue("mouth opens and closes while talking", rotationRange(talk, girl.id, "jaw") > 20f)
        // 11 spoken words need about 4.9 s, more than the 2 s default.
        assertTrue("scene lasts as long as the line", talk.totalFrames >= 24 * 4)
        // An explicit time in the script still wins.
        assertEquals(24 * 3, plan("A girl says \"Hello there, my good old friend, how are you today?\" for 3 seconds.").totalFrames)
    }

    @Test
    fun onlyTheSpeakerTalksAndTheListenerStandsStill() {
        val p = plan("A girl says \"Hello there, my good old friend!\" to a boy.")
        val talkers = p.subjects.filter { s -> rotationRange(p, s.id, "jaw") > 20f }
        assertEquals("exactly one mouth moves", 1, talkers.size)
        val listener = p.subjects.first { it.drawingBlueprint?.parts?.any { x -> x.id == "mouth_gape" } == true && it !in talkers }
        assertTrue("listener does not walk away", p.actions.filter { it.subjectId == listener.id }.none { it.actionName.contains("move") || it.actionName.contains("walk") })
    }

    @Test
    fun missesAreNotesAndOnlyApprovedLessonsChangeTheDrawing() {
        WordLessons.reset()
        try {
            val script = "A waterfall flies up."
            assertTrue("unknown word is not drawn", DeterministicSceneCardFallback.tryBuildPlan(script, 24, stage, 3f) == null)
            assertEquals("the miss is noted", 1, WordLessons.misses["waterfall"])
            assertTrue("a note alone changes nothing", DeterministicSceneCardFallback.tryBuildPlan(script, 24, stage, 3f) == null)
            WordLessons.approve("waterfall", "rocket")
            val learned = plan(script)
            assertTrue("approved word is drawn, named by the story word, with a rocket body", learned.subjects.any { it.name == "Waterfall" })
            assertTrue("miss list cleared", "waterfall" !in WordLessons.misses)
        } finally {
            WordLessons.reset()
        }
    }

    @Test
    fun everyBodyTheLocalAiMayPickIsDrawnAndATaughtWordGetsThatBody() {
        val notDrawn = DeterministicSceneCardFallback.bodyWords.filterNot { DeterministicSceneCardFallback.knows(it) }
        assertTrue("bodies the parser cannot draw: $notDrawn", notDrawn.isEmpty())
        WordLessons.reset()
        try {
            WordLessons.approve("mammoth", "elephant", "test", 3.5f)
            val p = plan("A boy walks to a mammoth.")
            val mammoth = p.subjects.first { it.name == "Mammoth" }
            assertTrue("the elephant body, trunk and all", mammoth.drawingBlueprint!!.parts.any { it.id == "trunk" })
            val card = DeterministicSceneCardFallback.tryBuildCard("A boy walks to a mammoth.", 24, 3f)!!.scenes[0].subjects
            val ratio = card.first { it.name == "Mammoth" }.height / card.first { it.name == "Boy" }.height
            assertTrue("the lesson's own height: 3.5 m mammoth beside a 1.3 m boy ($ratio)", ratio in 2.4f..3.0f)
            assertEquals("names are not taught", null, DeterministicSceneCardFallback.unknownStoryNoun("Bob", "Bob waves to a mammoth."))
            assertEquals("known words are not taught", null, DeterministicSceneCardFallback.unknownStoryNoun("the boy", "A boy waves."))
            assertEquals("chimera", DeterministicSceneCardFallback.unknownStoryNoun("The Chimera", "The Chimera roars."))
        } finally {
            WordLessons.reset()
        }
    }

    @Test
    fun scienceAndComicWordsAreDrawnAccurately() {
        fun subject(script: String, name: String) = plan(script).subjects.first { it.name == name }
        fun parts(script: String, name: String) = subject(script, name).drawingBlueprint!!.parts.map { it.id }
        // Atom: nucleus plus three orbits with electrons.
        val atom = parts("An atom spins in the dark.", "Atom")
        assertTrue("nucleus" in atom && listOf("orbit_0", "orbit_1", "orbit_2", "electron_0").all { it in atom })
        assertTrue("nucleus" in parts("A cell floats to the right.", "Cell"))
        assertTrue("spike_0" in parts("A virus moves to the right.", "Virus"))
        // Only ringed planets get a ring: Earth has none, Saturn has one.
        assertTrue("ring" !in parts("The earth moves to the right.", "Earth"))
        assertTrue("ring" in parts("Saturn moves to the right.", "Saturn"))
        // Superhero: a person with a cape; alien: a person; monster: a four-legged beast.
        val hero = parts("A superhero runs to the right.", "Superhero")
        assertTrue("cape" in hero && "left_shin" in hero)
        assertTrue("left_shin" in parts("A scientist walks to a table.", "Scientist"))
        assertTrue("front_lower" in parts("A monster walks to the right.", "Monster"))
        assertTrue("A spaceship flies up.", plan("A rocket and a spaceship fly up.").subjects.any { it.name == "Spaceship" })
    }

    @Test
    fun lessonsAreVersionedPromotedOnlyByVerifiedStoriesAndCanBeRolledBack() {
        WordLessons.reset()
        try {
            WordLessons.approve("waterfall", "rocket")
            val v1 = WordLessons.version
            assertEquals(WordLessons.Status.EXPERIMENTAL, WordLessons.lessons["waterfall"]!!.status)
            WordLessons.recordVerifiedStory("A cat walks to a tree.")
            assertEquals("a story without the word promotes nothing", WordLessons.Status.EXPERIMENTAL, WordLessons.lessons["waterfall"]!!.status)
            WordLessons.recordVerifiedStory("A waterfall flies up.")
            assertEquals(WordLessons.Status.VERIFIED, WordLessons.lessons["waterfall"]!!.status)
            WordLessons.approve("airplane", "rocket")
            WordLessons.rollback(v1)
            assertTrue("later lesson undone", "airplane" !in WordLessons.lessons)
            assertEquals("earlier lesson kept, back to its state at v1", WordLessons.Status.EXPERIMENTAL, WordLessons.lessons["waterfall"]!!.status)
            assertTrue("rollback is itself recorded", WordLessons.history.last().action == "rollback")
        } finally {
            WordLessons.reset()
        }
    }

    @Test
    fun peopleBlinkEveryFewSecondsAndOpenAgain() {
        val p = plan("A girl walks to a tree for 5 seconds.")
        val girl = p.subjects.first { it.drawingBlueprint?.joints?.any { j -> j.id == "eyes" } == true }
        assertTrue("eyes and pupils ride the eyes joint", girl.drawingBlueprint!!.parts.filter { it.id.endsWith("_eye") || it.id.endsWith("_pupil") }.all { it.jointId == "eyes" || it.jointId == "gaze" } && girl.drawingBlueprint!!.joints.first { it.id == "gaze" }.parentId == "eyes")
        val poses = p.actions.filter { it.subjectId == girl.id }.flatMap { it.keyPoses }
        val closed = poses.filter { (it.jointTransforms["eyes"]?.scaleY ?: 1f) < 0.5f }.map { it.frameIndex }.distinct()
        assertTrue("blinks happen in 5 s: $closed", closed.size in 3..9)
        assertTrue("eyes are open most of the time", poses.count { it.jointTransforms["eyes"] == null } > poses.size * 0.8)
    }

    @Test
    fun everyCreatureHasRoundEyesAndBlinks() {
        val scripts = listOf(
            "A dog walks to a tree for 5 seconds.", "A cat walks to a rock for 5 seconds.", "A bird flies to a tree for 5 seconds.",
            "A fish swims to the right for 5 seconds.", "A horse runs to the right for 5 seconds.", "A green dragon walks to a rock for 5 seconds.",
            "A bear walks to a tree for 5 seconds.", "A robot walks to the right for 5 seconds.", "A superhero runs to the right for 5 seconds.",
        )
        for (script in scripts) {
            val p = plan(script)
            val actor = p.subjects.first { s -> s.drawingBlueprint?.parts?.any { it.id == "eye" || it.id == "left_eye" } == true }
            val bp = actor.drawingBlueprint!!
            assertTrue("$script: has an eyes joint", bp.joints.any { it.id == "eyes" })
            assertTrue("$script: no line eyes left", bp.parts.none { it.id == "eye" && !it.closed })
            val closed = p.actions.filter { it.subjectId == actor.id }.flatMap { it.keyPoses }
                .filter { (it.jointTransforms["eyes"]?.scaleY ?: 1f) < 0.5f }
            assertTrue("$script: blinks", closed.isNotEmpty())
        }
    }

    @Test
    fun animalsCanBeTheSpeaker() {
        val p = plan("A fox says \"Where is the river?\" to a girl.")
        val fox = p.subjects.first { it.name.equals("Fox", true) }
        assertTrue("fox talks", p.actions.any { it.subjectId == fox.id && it.actionName.contains("converse") })
        val girl = p.subjects.first { s -> s.id != fox.id && s.drawingBlueprint?.parts?.any { it.id == "mouth_gape" } == true }
        assertTrue("girl listens, mouth still", rotationRange(p, girl.id, "jaw") < 1f)
    }

    @Test
    fun theRightOneTalks() {
        fun jaw(p: AnimationProductionPlan, name: String) = rotationRange(p, p.subjects.first { it.name == name }.id, "jaw")
        // Reported speech: the pronoun's person talks; the one talked about does not.
        val reported = plan("The girl smiles at the dog. The dog is hungry, she says.")
        assertTrue("girl talks", jaw(reported, "Girl") > 10f)
        assertTrue("dog is only talked about", jaw(reported, "Dog") < 1f)
        // Two people on one body: the second one named can be the speaker.
        val second = plan("A boy waves to a girl. The girl says \"Hello there, my friend!\"")
        assertTrue("girl talks", jaw(second, "Girl") > 10f)
        assertTrue("boy listens", jaw(second, "Boy") < 1f)
        // "it tells its mother": the fox talks, the mother listens.
        val tells = plan("A fox runs to its mother. Then it tells its mother a story.")
        assertTrue("fox talks", jaw(tells, "Fox") > 10f)
        assertTrue("mother listens", jaw(tells, "Mother") < 1f)
    }

    @Test
    fun animalsTalkWithAMovingMouth() {
        val p = plan("A fox says \"Where is the river?\" to a girl.")
        val fox = p.subjects.first { it.name.equals("Fox", true) }
        assertTrue(fox.drawingBlueprint!!.parts.any { it.id == "mouth_gape" && it.jointId == "jaw" })
        assertTrue("fox mouth flaps", rotationRange(p, fox.id, "jaw") > 10f)
    }

    @Test
    fun capesTrailWhenTheHeroMovesAndHangStillWhenStanding() {
        val run = plan("A superhero runs to the right.")
        val hero = run.subjects.first { it.name == "Superhero" }
        assertTrue("cape trails while running", rotationRange(run, hero.id, "cape") > 3f)
        val stand = plan("A superhero stands in the city.")
        val still = stand.subjects.first { it.name == "Superhero" }
        assertTrue("still hero: cape does not move", rotationRange(stand, still.id, "cape") < 0.1f)
    }

    @Test
    fun sittingCharactersSitDownAndStayStill() {
        fun pose(script: String): Map<String, com.sarim.frameoverlay.model.AnimationTransform2D> {
            val p = plan(script)
            val boy = p.subjects.first { it.name == "Boy" || it.drawingBlueprint!!.parts.any { part -> part.id == "left_shin" } }
            return p.actions.filter { it.subjectId == boy.id }.flatMap { it.keyPoses }.last().jointTransforms
        }
        val sit = pose("A boy sits near a tree.")
        val stand = pose("A boy stands near a tree.")
        assertTrue("thigh forward", abs(sit["left_leg"]?.rotationDegrees ?: 0f) > 60f)
        assertTrue("hips lower than standing", sit.getValue("root").y > stand.getValue("root").y + 0.1f)
        assertTrue("standing legs straight", abs(stand["left_leg"]?.rotationDegrees ?: 0f) < 5f)
    }

    @Test
    fun animalsSitWithBackLegsFolded() {
        val p = plan("A dog sits near a tree.")
        val dog = p.subjects.first { it.name == "Dog" }
        val last = p.actions.filter { it.subjectId == dog.id }.flatMap { it.keyPoses }.last().jointTransforms
        assertTrue("back leg folded", abs(last["back_lower"]?.rotationDegrees ?: 0f) > 90f)
        assertTrue("body tipped", abs(last.getValue("root").rotationDegrees) > 15f)
    }

    @Test
    fun cameraWordsBecomeTheShotsCameraMove() {
        assertEquals("zoom in", DeterministicSceneCardFallback.cameraIntentFor("The camera zooms in on the fox."))
        assertEquals("pan left", DeterministicSceneCardFallback.cameraIntentFor("Pan left"))
        assertEquals("wide shot", DeterministicSceneCardFallback.cameraIntentFor("Wide shot of the valley."))
        assertEquals("shake", DeterministicSceneCardFallback.cameraIntentFor("The camera shakes."))
        val p = plan("A fox walks to a tree. The camera zooms in.")
        assertTrue(p.shots.joinToString { it.cameraIntent.orEmpty() }, p.shots.any { it.cameraIntent == "zoom in" })
        assertTrue("camera words are not drawn as a character", p.subjects.none { it.name.contains("camera", true) })
        // Auto camera: a feeling with no camera words pushes in; a plain action holds.
        assertTrue(plan("The girl is sad near a tree.").shots.any { it.cameraIntent == "zoom in" })
        assertTrue(plan("A fox walks to a tree.").shots.none { it.cameraIntent == "zoom in" })
    }

    @Test
    fun explosionsLightningAndMicroscopesAreDrawn() {
        fun parts(script: String, name: String) = plan(script).subjects.first { it.name == name }.drawingBlueprint!!.parts.map { it.id }
        assertTrue("burst_outer" in parts("An explosion lights up the city.", "Explosion"))
        assertTrue("bolt" in parts("Lightning strikes a tree.", "Lightning"))
        assertTrue("tube" in parts("A scientist walks to a microscope.", "Microscope"))
    }

    @Test
    fun reachingRaisesTheArmAndWeatherKeepsFalling() {
        fun arm(script: String): List<Float> {
            val p = plan(script)
            val girl = p.subjects.first { it.drawingBlueprint!!.parts.any { part -> part.id == "left_shin" } }
            return p.actions.filter { it.subjectId == girl.id }.flatMap { it.keyPoses }.map { abs(it.jointTransforms["right_arm"]?.rotationDegrees ?: 0f) }
        }
        val up = arm("A girl reaches up for an apple near a tree.")
        assertTrue("arm rises from rest", up.first() < 5f && up.last() > 140f)
        assertTrue("forward reach is lower", arm("A girl reaches toward a dog.").last() in 60f..100f)
        for ((script, name) in listOf("It is snowing on a house." to "snow", "Autumn leaves fall near a tree." to "falling leaves")) {
            val p = plan(script)
            val w = p.subjects.first { it.drawingBlueprint!!.parts.any { part -> part.id.startsWith("flake_") || part.id.startsWith("leaf_") } }
            val ys = p.actions.filter { it.subjectId == w.id }.flatMap { it.keyPoses }.map { it.jointTransforms.getValue("root").y }
            assertTrue("$name keeps moving", ys.distinct().size > 10)
        }
    }

    @Test
    fun scriptModelLoadsOnlyWhenThePhoneHasRoom() {
        val mib = 1024L * 1024L
        assertNull("6 GB phone, 2 GB free: small model fits", LocalScriptBrain.memoryShortfall(2048 * mib, 465 * mib))
        assertNull("INT8 fits in 2 GB free", LocalScriptBrain.memoryShortfall(2048 * mib, 965 * mib))
        val reason = LocalScriptBrain.memoryShortfall(1200 * mib, 965 * mib)
        assertNotNull("INT8 refused with 1.2 GB free", reason)
        assertTrue(reason!!, reason.contains("smaller model"))
    }

    @Test
    fun vehiclesAndPropsThatWereRefusedAreNowDrawnAndMove() {
        fun parts(script: String, name: String) = plan(script).subjects.first { it.name == name }.drawingBlueprint!!.parts.map { it.id }
        assertTrue("hull" in parts("A boat sails to the right.", "Boat"))
        assertTrue("boiler" in parts("A train moves to the right.", "Train"))
        assertTrue("front_wheel" in parts("A bicycle rides to the right.", "Bicycle"))
        assertTrue("wing" in parts("An airplane flies up.", "Airplane"))
        assertTrue("rotor_blades" in parts("A helicopter flies to the right.", "Helicopter"))
        assertTrue("blade" in parts("A sword lies on the ground.", "Sword"))
        // Each weapon is drawn as itself, not as a sword.
        assertTrue("shield_boss" in parts("A shield lies on the ground.", "Shield"))
        assertTrue("axe_head" in parts("An axe lies on the ground.", "Axe"))
        assertTrue("hammer_head" in parts("A hammer lies on the ground.", "Hammer"))
        assertTrue("spear_head" in parts("A spear lies on the ground.", "Spear"))
        assertTrue("wand_tip" in parts("A wand lies on the ground.", "Wand"))
        // A bench is a bench, named so, and "walks to the bench" ends beside it.
        assertTrue("back_plank_top" in parts("A girl sits on the bench.", "Bench"))
        val toBench = DeterministicSceneCardFallback.tryBuildCard("A boy walks to the bench.", 24, 3f)!!.scenes[0].subjects
        val benchX = toBench.first { it.name == "Bench" }.x
        val endX = toBench.first { it.name == "Boy" }.actions.last { it.toX != null }.toX!!
        assertTrue("boy ends beside the bench ($endX vs $benchX)", abs(endX - benchX) < 0.2f)
        assertTrue("pages" in parts("A girl picks up a book.", "Book"))
        assertTrue("sound_hole" in parts("A boy walks to a guitar.", "Guitar"))
        assertTrue("screen" in parts("A girl walks to a computer.", "Computer"))
        val boat = plan("A boat sails to the right.")
        val b = boat.subjects.first { it.name == "Boat" }
        val xs = boat.actions.filter { it.subjectId == b.id }.flatMap { it.keyPoses }.map { it.jointTransforms.getValue("root").x }
        assertTrue("boat moves", xs.max() - xs.min() > 0.1f)
        val heli = plan("A helicopter flies to the right.")
        val h = heli.subjects.first { it.name == "Helicopter" }
        assertTrue("rotor blurs", heli.actions.filter { it.subjectId == h.id }.flatMap { it.keyPoses }.mapNotNull { it.jointTransforms["rotor"]?.scaleX }.distinct().size > 5)
    }

    @Test
    fun feelingsShowOnTheFaceOfTheRightCharacter() {
        fun brow(p: AnimationProductionPlan, who: String): List<AnimationDrawingPoint> =
            p.subjects.first { it.name == who }.drawingBlueprint!!.parts.first { it.id == "left_brow" }.points
        val sad = plan("A girl cries near a tree.")
        val b = brow(sad, "Girl")
        assertTrue("sad: inner brow end is higher than the outer", b.last().y < b.first().y)
        val angry = brow(plan("A boy is angry near a tree."), "Boy")
        assertTrue("angry: inner brow end is lower than the outer", angry.last().y > angry.first().y)
        // Only the boy is angry; the girl keeps a neutral brow.
        val both = plan("A boy is angry. A teacher walks to a tree.")
        assertTrue(brow(both, "Boy").last().y > brow(both, "Boy").first().y)
        assertTrue("teacher neutral", abs(brow(both, "Teacher").last().y - brow(both, "Teacher").first().y) < 0.01f)
        val eye = { p: AnimationProductionPlan -> p.subjects.first { it.name == "Boy" }.drawingBlueprint!!.parts.first { it.id == "left_eye" }.points.let { pts -> pts.maxOf { it.y } - pts.minOf { it.y } } }
        assertTrue("scared eyes are wider", eye(plan("A boy is scared near a tree.")) > eye(plan("A boy walks near a tree.")) * 1.15f)
    }

    @Test
    fun atomsSpinFireFlickersDnaTurnsAndFlasksAreGlass() {
        fun transforms(script: String, name: String, joint: String): List<com.sarim.frameoverlay.model.AnimationTransform2D> {
            val p = plan(script)
            val s = p.subjects.first { it.name == name }
            return p.actions.filter { it.subjectId == s.id }.flatMap { it.keyPoses }.mapNotNull { it.jointTransforms[joint] }
        }
        assertTrue("atom spins", transforms("An atom floats in the dark.", "Atom", "spin").map { it.rotationDegrees }.distinct().size > 10)
        val fire = transforms("A fire burns near a tree.", "Fire", "flame")
        assertTrue("fire flickers", fire.map { it.scaleY }.let { it.max() - it.min() > 0.1f })
        assertTrue("dna turns", transforms("The DNA floats in a cell.", "Dna", "helix").map { it.scaleX }.let { it.max() - it.min() > 0.5f })
        val flask = plan("A scientist walks to a flask.").subjects.first { it.name == "Flask" }.drawingBlueprint!!.parts.map { it.id }
        assertTrue(flask.toString(), "glass" in flask && "liquid" in flask)
    }

    @Test
    fun storiesWithSeveralScenesPlayInOrderAndKeepEachCharactersLook() {
        val story = """
            Scene 1: A red fox walks to a tree.
            Scene 2: It jumps over a rock.
            Cut to: A girl says "Hello fox!" to a fox.
        """.trimIndent()
        val p = MultiSceneStoryPlanner.tryBuildPlan(story, 24, stage, 2f)
        assertNotNull("three scenes build", p)
        p!!
        assertEquals(3, p.scenes.size)
        val sorted = p.scenes.sortedBy { it.startFrame }
        assertEquals(0, sorted.first().startFrame)
        sorted.zipWithNext().forEach { (a, b) -> assertEquals("scenes are back to back", a.endFrameExclusive, b.startFrame) }
        assertEquals(p.totalFrames, sorted.last().endFrameExclusive)
        // Scene 2's "It" is the fox from scene 1, so scene 2 has a fox that jumps.
        val scene2 = sorted[1]
        val fox2 = p.subjects.first { it.id in scene2.subjectIds && it.name.equals("Fox", true) }
        assertTrue("fox moves in scene 2", p.actions.filter { it.subjectId == fox2.id && it.sceneId == scene2.id }.flatMap { it.keyPoses }.map { it.jointTransforms["root"]?.y ?: 0f }.let { ys -> ys.max() - ys.min() > 0.05f })
        // The fox keeps scene 1's red body even where the text does not repeat "red".
        val fox1 = p.subjects.first { it.id in sorted[0].subjectIds && it.name.equals("Fox", true) }
        val fox3 = p.subjects.first { it.id in sorted[2].subjectIds && it.name.equals("Fox", true) }
        fun fills(s: com.sarim.frameoverlay.model.AnimationSubjectPlan) = s.drawingBlueprint!!.parts.associate { it.id to it.fillRole }
        fills(fox1).forEach { (part, role) -> if (part in fills(fox3)) assertEquals("fox $part colour", role, fills(fox3)[part]) }
        // Each scene's actions stay inside that scene.
        p.actions.forEach { a -> val sc = p.scenes.first { it.id == a.sceneId }; assertTrue(a.startFrame >= sc.startFrame && a.endFrameExclusive <= sc.endFrameExclusive) }
        // It compiles into real frames.
        val project = NativeScriptDrawingCompiler.compile(p)
        assertEquals(p.totalFrames, project.frames.size)
    }

    @Test
    fun groupsDrawSeveralBeingsAndForestsDrawTreesOnGreenGround() {
        val flock = plan("Three birds fly over the river.")
        val birds = flock.subjects.filter { it.name.startsWith("Bird") }
        assertEquals(listOf("Bird", "Bird 2", "Bird 3"), birds.map { it.name })
        assertEquals("birds start apart", 3, birds.map { it.drawingBlueprint!!.anchorX }.distinct().size)
        assertEquals(4, plan("A herd of cows walks to a tree.").subjects.count { it.name.startsWith("Cow") })
        assertTrue("forest has a tree", plan("A girl walks in the forest.").subjects.any { it.name == "Tree" || it.name == "Forest" })
    }

    @Test
    fun theBiggestModelThatFitsIsChosen() {
        val dir = java.nio.file.Files.createTempDirectory("models").toFile()
        val small = java.io.File(dir, "a.litertlm").apply { writeBytes(ByteArray(1000)) }
        val big = java.io.File(dir, "b.litertlm").apply { writeBytes(ByteArray(3000)) }
        val gb = 1024L * 1024L * 1024L
        assertEquals(big, LocalScriptBrain.chooseModel(listOf(small, big), 8 * gb))
        assertEquals("no model fits, smallest is kept so the load reports why", small, LocalScriptBrain.chooseModel(listOf(small, big), 1000L))
        assertEquals("script-brain-int8.litertlm", LocalScriptBrain.slotName("Qwen-INT8.litertlm"))
        assertEquals("script-brain.litertlm", LocalScriptBrain.slotName("Qwen-mixed48.litertlm"))
    }

    @Test
    fun fadeToBlackBetweenScenesIsAnEditableTopLayer() {
        val p = MultiSceneStoryPlanner.tryBuildPlan("A fox walks to a tree.\n\nFade to\n\nA bird flies over the river.", 24, stage, 3f)!!
        assertEquals(listOf("fade", "cut"), p.scenes.map { it.transitionOut })
        val project = NativeScriptDrawingCompiler.compile(p)
        val end = p.scenes[0].endFrameExclusive
        assertEquals(1f, project.fades.getValue(end - 1), 0.001f)
        assertTrue("next scene fades back in", project.fades.getValue(end) < 1f && project.fades.getValue(end) > 0f)
        assertTrue("middle of the scene stays clear", project.fades[end / 2] == null)
        val stack = KinetiFrameProjectImporter.buildImportLayerStack(project)
        assertEquals("sflip-fade", stack.last().id)
        assertEquals(project.fades.keys, stack.last().populatedFrames)
        assertTrue("no fade without the word", NativeScriptDrawingCompiler.compile(MultiSceneStoryPlanner.tryBuildPlan("A fox walks to a tree.\n\nA bird flies over the river.", 24, stage, 3f)!!).fades.isEmpty())
    }

    @Test
    fun twoPeopleOrTwoAnimalsOfOneBodyAreTwoCharacters() {
        val names = plan("A boy and a girl walk to a tree.").subjects.map { it.name }
        assertTrue(names.toString(), "Boy" in names && "Girl" in names)
        val pets = plan("A cat chases a fox in the garden.").subjects.map { it.name }
        assertTrue(pets.toString(), "Cat" in pets && "Fox" in pets)
        val wizard = plan("A boy is scared. A wizard walks to a castle.").subjects.map { it.name }
        assertTrue(wizard.toString(), "Boy" in wizard && "Wizard" in wizard)
        assertEquals("the same word twice is one character", 1, plan("The boy walks. The boy jumps.").subjects.count { it.name == "Boy" })
    }

    @Test
    fun manyMoreStoryWordsAreDrawn() {
        for ((script, name) in listOf(
            "An elephant walks to a tree." to "Elephant", "A ghost floats in the castle." to "Ghost", "A snake moves on the sand." to "Snake",
            "A spider walks near a rock." to "Spider", "An octopus swims in the sea." to "Octopus", "A firefighter walks to a house." to "Firefighter",
            "A turtle walks to the river." to "Turtle", "A girl walks to a lighthouse." to "Lighthouse", "A boy picks up a pumpkin." to "Pumpkin",
            "A volcano stands near the sea." to "Volcano", "A submarine moves in the ocean." to "Submarine", "A girl plays the piano." to "Piano",
        )) {
            val p = DeterministicSceneCardFallback.tryBuildPlan(script, 24, stage, 3f)
            assertNotNull(script, p)
            assertTrue("$script -> ${p!!.subjects.map { it.name }}", p.subjects.any { it.name.equals(name, ignoreCase = true) || it.name.contains(name, ignoreCase = true) })
        }
    }

    @Test
    fun thePainterIsToldWhenAFaceTalksBlinksAndWhatItFeels() {
        val project = NativeScriptDrawingCompiler.compile(plan("A sad girl says \"I lost my kite\" near a tree."))
        val notes = project.faceNotes.values
        assertTrue(notes.take(3).toString(), notes.any { "Girl: talking, mouth open" in it } && notes.any { "Girl: mouth closed" in it })
        assertTrue("feeling is in every note", notes.all { "sad face" in it })
        val long = NativeScriptDrawingCompiler.compile(plan("A boy stands near a tree for 6 seconds."))
        assertTrue("blinks are told too", long.faceNotes.values.any { "eyes closed, blinking" in it } && long.faceNotes.values.any { "eyes open" in it })
    }

    @Test
    fun qualityChecksCatchColourDriftAndBackgroundFlicker() {
        val p = plan("A fox walks to a tree.")
        val good = NativeScriptDrawingCompiler.compile(p)
        val ok = GeneratedAnimationVerifier.verify(p, good)
        for (name in listOf("continuity_colours_steady", "continuity_parts_kept", "background_steady")) {
            assertTrue("$name ran and passed", ok.checks.any { it.name == name && it.passed })
        }
        // A fox whose body turns another colour on frame 5 is caught.
        val fox = p.subjects.first { it.name == "Fox" }.id
        val drift = good.copy(frames = good.frames.mapIndexed { i, f ->
            if (i != 5) f else f.copy(foregroundFills = f.foregroundFills.map { fill ->
                if (fill.targetContourId?.startsWith("$fox:") == true) fill.copy(colorRole = com.sarim.frameoverlay.model.ColorRole.RED) else fill
            })
        })
        assertTrue(GeneratedAnimationVerifier.verify(p, drift).failures.any { it.startsWith("continuity_colours_steady") })
        // A background that jumps on frame 7 is caught.
        val bgId = p.subjects.first { "scene_bg_" in it.id }.id
        val flicker = good.copy(frames = good.frames.mapIndexed { i, f ->
            if (i != 7) f else f.copy(
                backgroundStrokes = f.backgroundStrokes.map { s -> if (s.contourId?.startsWith("$bgId:") == true) s.copy(points = s.points.map { pt -> android.graphics.PointF(pt.x, (pt.y + 0.02f).coerceAtMost(1f)) }) else s },
                foregroundStrokes = f.foregroundStrokes.map { s -> if (s.contourId?.startsWith("$bgId:") == true) s.copy(points = s.points.map { pt -> android.graphics.PointF(pt.x, (pt.y + 0.02f).coerceAtMost(1f)) }) else s },
            )
        })
        assertTrue(GeneratedAnimationVerifier.verify(p, flicker).failures.any { it.startsWith("background_steady") })
        // Auto-repair fixes both and says what it did; a clean project is left alone.
        val both = flicker.copy(frames = flicker.frames.mapIndexed { i, f -> if (i == 5) drift.frames[5] else f })
        val (fixed, notes) = GeneratedAnimationVerifier.repair(p, both)
        assertEquals(2, notes.size)
        val after = GeneratedAnimationVerifier.verify(p, fixed)
        assertTrue(after.failures.toString(), after.failures.none { it.startsWith("continuity_colours_steady") || it.startsWith("background_steady") })
        assertTrue(GeneratedAnimationVerifier.repair(p, good).second.isEmpty())
    }

    @Test
    fun aTailSwingsOnAndSettlesAfterTheBodyStops() {
        val bp = plan("A dog walks to a tree.").subjects.first { s -> s.drawingBlueprint!!.joints.any { it.id == "tail" } }.drawingBlueprint!!
        val samples = (0 until 40).map { i ->
            SampledStagePose(i, 0.5f, 0.6f, secondaryJointRotations = if (i < 10) mapOf("tail" to 12f) else emptyMap())
        }
        val tail = MotionGeneratorRegistry.toKeyPosePlans(samples, bp).map { it.jointTransforms["tail"]?.rotationDegrees ?: 0f }
        val after = tail.drop(10)
        assertTrue("swings past rest", after.any { it < -0.5f })
        assertTrue("settles", abs(after.last()) < 0.5f)
        assertTrue("does not snap", abs(after.first()) > 5f)
    }

    @Test
    fun elephantsSnakesAndOctopusesHaveTheirOwnBodies() {
        fun parts(script: String, name: String) = plan(script).subjects.first { it.name == name }.drawingBlueprint!!.parts.map { it.id }
        assertTrue(parts("An elephant walks to a tree.", "Elephant").containsAll(listOf("trunk", "ear_big", "tusk")))
        assertTrue(parts("A snake slides to a tree.", "Snake").containsAll(listOf("tongue", "tail", "body")))
        assertTrue(parts("An octopus swims in the sea.", "Octopus").containsAll(listOf("tentacle_0", "tentacle_3", "head")))
        for (script in listOf("An elephant walks to a tree.", "A snake slides to a tree.", "An octopus swims in the sea.")) {
            val p = plan(script)
            val report = GeneratedAnimationVerifier.verify(p, NativeScriptDrawingCompiler.compile(p))
            assertTrue("$script: ${report.failures}", report.passed)
        }
    }

    @Test
    fun movingAcrossWithNoSideStillTravels() {
        val p = plan("A fish moves across the grass.")
        val r = GeneratedAnimationVerifier.verify(p, NativeScriptDrawingCompiler.compile(p))
        assertTrue(r.failures.toString(), r.passed)
    }

    @Test
    fun nightHasMoonAndStarsAndSunsetHasALowSun() {
        fun bg(script: String) = plan(script).subjects.first { "scene_bg_" in it.id }.drawingBlueprint!!.parts.map { it.id }
        val night = bg("A fox walks to a tree at night.")
        assertTrue("moon" in night && night.any { it.startsWith("star_") } && night.none { it.startsWith("cloud_") })
        assertTrue("low_sun" in bg("A girl walks home at sunset near a house."))
        assertTrue(bg("A fox walks to a tree.").none { it == "moon" || it == "low_sun" })
    }

    @Test
    fun beachesDesertsAndSnowHaveTheirOwnGround() {
        fun bg(script: String) = plan(script).subjects.first { "scene_bg_" in it.id }.drawingBlueprint!!.parts
        val beach = bg("A girl walks on the beach.")
        assertTrue("sea_band" in beach.map { it.id } && beach.none { it.id.startsWith("grass_tuft") })
        assertEquals(ColorRole.HIGHLIGHT, beach.first { it.id == "ground" }.fillRole)
        assertEquals(ColorRole.CLOUD, bg("A fox walks across the snowy tundra.").first { it.id == "ground" }.fillRole)
    }

    @Test
    fun aHappyDogWagsItsTail() {
        fun tail(script: String): Set<Float> {
            val p = plan(script)
            val dog = p.subjects.first { it.name == "Dog" }
            return p.actions.filter { it.subjectId == dog.id }.flatMap { it.keyPoses }.mapNotNull { it.jointTransforms["tail"]?.rotationDegrees }.toSet()
        }
        assertTrue("wagging", tail("A happy dog sits near a tree.").size > 5)
        assertTrue("wags its tail", tail("A dog wags its tail near a tree.").size > 5)
        assertTrue("a calm sitting dog keeps its tail still", tail("A dog sits near a tree.").size <= 1)
    }

    @Test
    fun twoPeopleLookAtEachOther() {
        val p = plan("A boy talks to a girl.")
        val gaze = p.subjects.filter { s -> s.drawingBlueprint!!.joints.any { it.id == "gaze" } }.associate { s ->
            s.drawingBlueprint!!.anchorX to p.actions.first { it.subjectId == s.id }.keyPoses.first().jointTransforms["gaze"]!!.x
        }.toSortedMap()
        assertEquals(2, gaze.size)
        assertTrue("left one looks right, right one looks left: $gaze", gaze.values.first() > 0f && gaze.values.last() < 0f)
        assertTrue("alone = no gaze", plan("A girl walks to a tree.").actions.flatMap { it.keyPoses }.none { "gaze" in it.jointTransforms })
    }

    @Test
    fun eachPersonWearsOnlyTheirOwnLooks() {
        fun hairOf(script: String, name: String): Float {
            val hair = plan(script).subjects.first { it.name == name }.drawingBlueprint!!.parts.first { it.id == "back_hair" }
            return hair.points.maxOf { it.y }
        }
        assertTrue("boy short, girl long", hairOf("A boy talks to a girl in a park.", "Boy") < hairOf("A boy talks to a girl in a park.", "Girl"))
        fun outfit(script: String, name: String) = plan(script).subjects.first { it.name == name }.drawingBlueprint!!.parts.map { it.id }
        assertTrue("king has a cape", "cape" in outfit("A king talks to a princess.", "King"))
        assertTrue("king wears no skirt", "skirt" !in outfit("A king talks to a princess.", "King"))
        assertTrue("old wizard keeps his beard", "beard" in outfit("An old wizard walks across the grass.", "Wizard"))
        val pair = plan("A boy talks to a girl in a park.").subjects.filter { it.name == "Boy" || it.name == "Girl" }
        assertEquals("boy and girl wear different colours", 2, pair.map { s -> s.drawingBlueprint!!.parts.first { it.id == "torso" }.fillRole }.distinct().size)
    }

    @Test
    fun theMouthFollowsTheSpokenWords() {
        val shapes = MotionGeneratorRegistry.mouthShapes("Mama, who?", 30)
        assertTrue("closes on m", shapes.take(2).all { it.first < 15f })
        assertTrue("opens wide on a", shapes.any { it.first > 20f && it.second > 0.9f })
        assertTrue("rounds on o", shapes.any { it.second < 0.85f })
        assertTrue("shuts at the end", shapes.last().first < 5f)
        val p = plan("The girl says \"Hello moon\" to the boy.")
        val girl = p.subjects.first { it.name == "Girl" }
        val jaw = p.actions.first { it.subjectId == girl.id }.keyPoses.mapNotNull { it.jointTransforms["jaw"] }
        assertTrue("story speech rounds the mouth on the o sounds", jaw.any { it.scaleX < 0.85f })
    }

    @Test
    fun longHairAndEarsSwayAfterTheBodyStops() {
        for ((script, joint) in listOf("A girl walks to a tree." to "hair", "A dog walks to a tree." to "flop_ear", "A rabbit walks to a tree." to "ears")) {
            val bp = plan(script).subjects.first { s -> s.drawingBlueprint!!.joints.any { it.id == joint } }.drawingBlueprint!!
            assertTrue("$script: a part rides $joint", bp.parts.any { it.jointId == joint })
            val samples = (0 until 40).map { i -> SampledStagePose(i, 0.2f + 0.006f * minOf(i, 15), 0.6f) }
            val sway = MotionGeneratorRegistry.toKeyPosePlans(samples, bp).map { it.jointTransforms[joint]?.rotationDegrees ?: 0f }
            assertTrue("$script: sways while moving", sway.take(15).any { abs(it) > 3f })
            assertTrue("$script: overshoots after the stop", sway.drop(15).any { it * sway[14] < 0f })
            assertTrue("$script: settles", abs(sway.last()) < 0.5f)
        }
    }

    @Test
    fun richerBackdropsFollowTheStoryWords() {
        fun bg(script: String) = plan(script).subjects.first { "scene_bg_" in it.id }.drawingBlueprint!!.parts.map { it.id }
        val valley = bg("A girl walks through the valley.")
        assertTrue("mountain_range" in valley && valley.count { it.startsWith("snow_cap_") } == 4)
        assertTrue(bg("A rabbit hops in the meadow.").count { it.startsWith("flower_head_") } == 7)
        assertTrue("bed_frame" in bg("A boy sits in the bedroom."))
        assertTrue("counter" in bg("A cat walks in the kitchen."))
        assertTrue("bookshelf" in bg("A girl walks in the library."))
        assertTrue(bg("A fox walks to a tree.").none { it == "mountain_range" || it.startsWith("flower_") })
    }

    @Test
    fun mythicPlacesAndLandmarksHaveTheirOwnLook() {
        fun bg(script: String) = plan(script).subjects.first { "scene_bg_" in it.id }.drawingBlueprint!!.parts
        fun ids(script: String) = bg(script).map { it.id }
        assertEquals(6, ids("A girl sees a rainbow over the meadow.").count { it.startsWith("rainbow_") })
        val olympus = ids("Zeus walks on Mount Olympus.")
        assertTrue(olympus.toString(), "mountain_range" in olympus && "far_pediment" in olympus)
        val egypt = bg("A cat walks across the Egyptian desert.")
        assertTrue("far_pyramid_0" in egypt.map { it.id })
        assertEquals(ColorRole.HIGHLIGHT, egypt.first { it.id == "ground" }.fillRole)
        val under = bg("Orpheus walks through the underworld.")
        assertTrue(under.map { it.id }.toString(), "rock_spires" in under.map { it.id } && under.none { it.id == "far_hills" || it.id.startsWith("cloud_") || it.id.startsWith("grass_tuft") })
        assertEquals(ColorRole.STONE, under.first { it.id == "ground" }.fillRole)
        assertTrue("maze_doorway" in ids("Theseus walks into the labyrinth."))
        assertTrue("far_castle_wall" in ids("A princess walks through the kingdom."))
        assertTrue("ruin_column_0" in ids("A boy walks through the ancient ruins."))
        assertTrue("far_house_0" in ids("A dog runs through the village."))
        assertTrue(ids("A fox walks to a tree.").none { it.startsWith("rainbow_") || it.startsWith("far_") && it != "far_hills" || it == "rock_spires" })
        // Landmark props get their own silhouette, not a house.
        fun prop(script: String, name: String) = plan(script).subjects.first { it.name == name }.drawingBlueprint!!.parts.map { it.id }
        assertTrue(prop("A knight walks to the castle.", "Castle").containsAll(listOf("left_tower", "gate", "flag")))
        assertTrue("pediment" in prop("A girl walks to the temple.", "Temple"))
        assertTrue("pyramid_shade" in prop("A girl walks to the pyramid.", "Pyramid"))
        assertTrue("bridge_deck" in prop("A boy walks to the bridge.", "Bridge"))
        assertTrue("block_3" in prop("A superhero flies over the city.", "City"))
        assertTrue("roof" in prop("A girl walks to the house.", "House"))
        val p = plan("A knight walks to the castle.")
        val report = GeneratedAnimationVerifier.verify(p, NativeScriptDrawingCompiler.compile(p))
        assertTrue(report.failures.toString(), report.passed)
    }

    @Test
    fun firstShotOpensWithASettleUnlessTheCameraIsFixed() {
        assertEquals("opening shot", plan("A dog walks to a tree.").shots.first().cameraIntent)
        assertEquals(CameraIntentKind.FIXED, CameraIntentKind.parseOrNull(plan("A dog walks to a tree. Fixed camera.").shots.first().cameraIntent))
        val p = plan("A dog walks to a tree.")
        val report = GeneratedAnimationVerifier.verify(p, NativeScriptDrawingCompiler.compile(p))
        assertTrue(report.failures.toString(), report.passed)
    }

    @Test
    fun brushStreaksFollowTheShape() {
        assertEquals(GouachePaint.ALONG, GouachePaint.span(0, 20, 0, 100, 0x336699, false).stroke)
        assertEquals(GouachePaint.ACROSS, GouachePaint.span(0, 100, 0, 20, 0x336699, false).stroke)
        assertEquals(GouachePaint.ACROSS, GouachePaint.span(0, 20, 0, 100, 0x336699, true).stroke)
        assertTrue(GouachePaint.span(0, 50, 0, 50, 0x336699, false).stroke in setOf(GouachePaint.DIAGONAL_DOWN, GouachePaint.DIAGONAL_UP))
        assertEquals(GouachePaint.streakAt(7, 300, GouachePaint.ACROSS), GouachePaint.streakAt(300, 7, GouachePaint.ALONG), 0f)
        assertEquals(GouachePaint.streakAt(5, 10, GouachePaint.DIAGONAL_DOWN), GouachePaint.streakAt(6, 9, GouachePaint.DIAGONAL_DOWN) + 0f, 0.02f)
    }

    @Test
    fun flickerCheckSeesAJumpingPictureButNotAnIdenticalOne() {
        val a = android.graphics.Bitmap.createBitmap(40, 40, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF336699.toInt()) }
        val b = android.graphics.Bitmap.createBitmap(40, 40, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF336699.toInt()) }
        val c = android.graphics.Bitmap.createBitmap(40, 40, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF6699CC.toInt()) }
        assertEquals(0f, KinetiFrameProjectImporter.meanPixelDifference(a, b), 0f)
        assertTrue(KinetiFrameProjectImporter.meanPixelDifference(a, c) > 6f)
    }

    @Test
    fun aFlyingDragonBeatsItsWings() {
        val p = plan("A dragon flies from the left to the right over a house.")
        val dragon = p.subjects.first { it.name == "Dragon" }
        assertTrue(dragon.drawingBlueprint!!.parts.filter { it.id.startsWith("wing") }.all { it.jointId == "wings" })
        val angles = p.actions.filter { it.subjectId == dragon.id }.flatMap { a -> a.keyPoses.mapNotNull { it.jointTransforms["wings"]?.rotationDegrees } }
        assertTrue("wings flap both ways", angles.any { it > 10f } && angles.any { it < -10f })
    }

    @Test
    fun pondWaterShimmers() {
        val p = plan("A duck walks to the pond.")
        val pond = p.subjects.first { s -> s.drawingBlueprint!!.joints.any { it.id == "ripples" } }
        val xs = p.actions.filter { it.subjectId == pond.id }.flatMap { a -> a.keyPoses.mapNotNull { it.jointTransforms["ripples"]?.x } }
        assertTrue("ripples drift", xs.distinct().size > 5)
        val report = GeneratedAnimationVerifier.verify(p, NativeScriptDrawingCompiler.compile(p))
        assertTrue(report.failures.toString(), report.passed)
    }

    @Test
    fun runningAnimalsGallopAndWalkingAnimalsUseADiagonalGait() {
        val ids = listOf("front_leg", "front_leg_far", "back_leg", "back_leg_far")
        val phases = (0 until 24).map { it * 0.26f }
        fun sameSide(swing: Float) = phases.count { p ->
            val g = ArticulatedPoseLibrary.gait(ids, p, 1f, swing, 0f, 0f, 0f)
            (g.getValue("front_leg") * g.getValue("front_leg_far")) > 0f
        }
        assertTrue("walk: front legs mostly opposite", sameSide(22f) < 4)
        assertTrue("run: front legs mostly together", sameSide(36f) > 18)
    }

    @Test
    fun rainyStoriesGetAGreySkyAndDarkClouds() {
        val bg = plan("A boy walks home in the rain.").subjects.first { "scene_bg_" in it.id }.drawingBlueprint!!.parts
        assertEquals(ColorRole.STONE, bg.first { it.id == "sky" }.fillRole)
        assertTrue(bg.filter { it.id.startsWith("cloud_") }.all { it.fillRole == ColorRole.SHADOW } && bg.count { it.id.startsWith("cloud_") } == 9)
        assertEquals(ColorRole.SKY_BG, plan("A boy walks home.").subjects.first { "scene_bg_" in it.id }.drawingBlueprint!!.parts.first { it.id == "sky" }.fillRole)
    }

    @Test
    fun roomWordsGiveAWallAndFloorNotSkyAndGrass() {
        for (script in listOf("A cat walks in the kitchen.", "A boy sits in the bedroom.", "A girl walks in the library.")) {
            val bg = plan(script).subjects.first { "scene_bg_" in it.id }.drawingBlueprint!!.parts
            assertEquals(script, ColorRole.HIGHLIGHT, bg.first { it.id == "sky" }.fillRole)
            assertTrue(script, bg.first { it.id == "ground" }.fillRole != ColorRole.GROUND_PROP)
        }
    }

    @Test
    fun eachBeingOnlyDoesItsOwnVerbs() {
        fun acts(script: String) = plan(script).let { p -> p.actions.associate { a -> p.subjects.first { it.id == a.subjectId }.name to a.actionName } }
        val a = acts("The rabbit enters the forest. It sees a blue bird. The bird flies toward the river.")
        assertTrue(a.toString(), a["Rabbit"] != "fly" && a["Bird"] == "fly")
        val b = acts("A girl picks up a ball. She throws it to the dog.")
        assertTrue(b.toString(), b["Dog"] == "stop_and_hold")
        assertEquals("", DeterministicSceneCardFallback.ownSentences("A cat sees a dog.", "dog", listOf("cat", "dog")))
        assertEquals("A dog chases a cat.", DeterministicSceneCardFallback.ownSentences("A dog chases a cat.", "cat", listOf("dog", "cat")))
    }

    @Test
    fun stepsInSeparateSentencesHappenInOrder() {
        fun steps(script: String, name: String) = DeterministicSceneCardFallback.tryBuildCard(script, 24, 3f)!!.scenes[0].subjects.first { it.name == name }.actions.map { it.action }
        val fox = steps("A fox runs to the tree. Then it jumps over the rock.", "Fox")
        assertTrue(fox.toString(), fox.indexOf("run") in 0 until fox.indexOf("jump"))
        assertEquals(listOf("run", "stop_and_hold"), steps("A dog runs to the tree. Then it stops.", "Dog"))
        val p = plan("A fox runs to the tree. Then it jumps over the rock.")
        val r = GeneratedAnimationVerifier.verify(p, NativeScriptDrawingCompiler.compile(p))
        assertTrue(r.failures.toString(), r.passed)
    }

    @Test
    fun sceneMarkersMidLineAndCameraOnlySentencesStillMakeAnAnimation() {
        // "Cut to:" / "Meanwhile," right after a sentence end split the story; before, the whole story gave no plan.
        assertEquals(listOf("A dog walks to the park.", "The dog plays with a ball."), MultiSceneStoryPlanner.splitScenes("A dog walks to the park. Cut to: The dog plays with a ball."))
        assertEquals(2, MultiSceneStoryPlanner.splitScenes("A boy walks to school. Meanwhile, his dog waits at home.").size)
        assertEquals(2, MultiSceneStoryPlanner.splitScenes("The fox runs home. The next day the fox says hello.").size)
        assertEquals("a word inside a sentence is not a marker", 1, MultiSceneStoryPlanner.splitScenes("The cat comes back later. It sleeps.").size)
        assertNotNull(MultiSceneStoryPlanner.tryBuildPlan("A dog walks to the park. Cut to: The dog plays with a ball.", 24, stage, 3f))
        assertNotNull(MultiSceneStoryPlanner.tryBuildPlan("A boy walks to school. Meanwhile, his dog waits at home.", 24, stage, 3f))
        // A story that is one camera sentence keeps its content: only the camera words are taken out.
        val zoom = plan("Zoom in on the sleeping baby in the bedroom.")
        assertTrue(zoom.shots.any { it.cameraIntent == "zoom in" })
        assertTrue(zoom.subjects.joinToString { it.name }, zoom.subjects.any { it.name.contains("Baby", true) })
        val pan = plan("The camera pans across a forest as a deer walks.")
        assertTrue(pan.shots.any { it.cameraIntent == "pan right" })
        assertTrue(pan.subjects.joinToString { it.name }, pan.subjects.any { it.name == "Deer" })
        assertTrue("camera is not a character", pan.subjects.none { it.name.contains("camera", true) })
    }

    @Test
    fun storyVerbsMoveTheRightThings() {
        fun travel(p: AnimationProductionPlan, name: String): Float {
            val sub = p.subjects.first { it.name == name }
            val xs = p.actions.filter { it.subjectId == sub.id }.flatMap { it.keyPoses }.mapNotNull { it.jointTransforms["root"]?.x }
            return if (xs.isEmpty()) 0f else xs.max() - xs.min()
        }
        // One character with a travel verb and no side goes across (it walked on the spot before).
        assertTrue(travel(plan("A dog walks to the park."), "Dog") > 0.5f)
        assertTrue(travel(plan("A girl walks home."), "Girl") > 0.5f)
        // Verbs with no travel words stay in place (they slid across the scene before).
        // Dancers dance on the spot: a small side step, arms up and pumping (they slid across before, then stood still).
        val ball = plan("A princess and a knight dance in the castle.")
        listOf("Princess", "Knight").forEach { who ->
            val sub = ball.subjects.first { it.name == who }
            assertEquals(who, "dance", ball.actions.first { it.subjectId == sub.id }.actionName)
            assertTrue("$who stays near its spot", travel(ball, who) < 0.5f)
            val arm = ball.actions.filter { it.subjectId == sub.id }.flatMap { it.keyPoses }.mapNotNull { it.jointTransforms["right_arm"]?.rotationDegrees }
            assertTrue("$who arm pumps up", arm.isNotEmpty() && arm.min() < -100f && arm.max() > -80f)
        }
        assertEquals("dance", plan("A girl dances.").actions.first().actionName)
        assertEquals(0f, travel(plan("A scientist looks at an atom in the lab."), "Scientist"), 0.01f)
        assertEquals(0f, travel(plan("A girl reads a book in her room."), "Girl"), 0.01f)
        // Things move only as the sentence's subject: the apple, book and wand stay put; a rolling ball still rolls.
        assertEquals(0f, travel(plan("A girl reaches up for an apple."), "Apple"), 0.01f)
        assertEquals(0f, travel(plan("A girl reads a book in her room."), "Book"), 0.01f)
        val wizard = plan("A wizard waves his wand in the library.")
        // The wand is in his hand (drawn on the forearm), not a loose prop.
        assertTrue(wizard.subjects.none { it.name == "Wand" } && wizard.subjects.first { it.name == "Wizard" }.drawingBlueprint!!.parts.any { it.id == "wand" })
        assertEquals("waves where he stands", 0f, travel(wizard, "Wizard"), 0.01f)
        assertTrue(travel(plan("A ball rolls off the table and falls to the floor."), "Ball") > 0.5f)
        // A gallop is a run (it slid before).
        val horse = plan("A horse gallops across the meadow.")
        assertEquals("run", horse.actions.first { it.subjectId == horse.subjects.first { s -> s.name == "Horse" }.id }.actionName)
        // The sun rises: it climbs, under an orange sky.
        val dawn = plan("The sun rises over the hills.")
        val sun = dawn.subjects.first { it.name == "Sun" }
        val ys = dawn.actions.filter { it.subjectId == sun.id }.flatMap { it.keyPoses }.mapNotNull { it.jointTransforms["root"]?.y }
        assertTrue(ys.joinToString(), ys.size >= 2 && ys.first() > ys.last() + 0.5f)
    }

    @Test
    fun multiSceneBackdropsStayStillUnderTheCamera() {
        // Joined scenes rename backdrops ("s1_scene_bg_1"); they rode the opening zoom, so every scene needed a
        // "background held steady" repair that froze the backdrop out of line with the characters.
        val p = MultiSceneStoryPlanner.tryBuildPlan("A dog walks to the park. Cut to: The dog plays with a ball.", 24, stage, 3f)!!
        val (_, notes) = GeneratedAnimationVerifier.repair(p, NativeScriptDrawingCompiler.compile(p))
        assertTrue(notes.joinToString(), notes.none { "background held steady" in it })
    }

    @Test
    fun mythBeingsLookLikeThemselves() {
        fun bp(script: String, name: String) = plan(script).subjects.first { it.name == name }.drawingBlueprint!!
        fun ids(script: String, name: String) = bp(script, name).parts.map { it.id }.toSet()
        // Myth animals: the body of their kind plus what marks them out.
        val pegasus = bp("A pegasus flies over the hills.", "Pegasus")
        assertTrue(pegasus.joints.any { it.id == "wings" } && pegasus.parts.any { it.id == "wing" } && pegasus.parts.any { it.id == "mane" })
        assertTrue("horn" in ids("A unicorn walks through the forest.", "Unicorn"))
        assertTrue("person_head" in ids("A centaur runs across the field.", "Centaur"))
        assertTrue(ids("A griffin flies over the mountains.", "Griffin").containsAll(listOf("beak", "wing")))
        assertTrue("headdress" in ids("A sphinx sits in the desert.", "Sphinx"))
        assertTrue(ids("Cerberus guards the gate.", "Cerberus").containsAll(listOf("head_back", "head_low")))
        assertTrue("tail_flame" in ids("A phoenix flies across the sky.", "Phoenix"))
        assertTrue(ids("A hydra hisses in the swamp.", "Hydra").containsAll(listOf("neck_0", "head_1")))
        assertTrue("tentacle_0" in ids("A kraken rises from the sea.", "Kraken"))
        val ghost = bp("A ghost floats across the hall.", "Ghost")
        assertTrue("ghost hovers: hem above the box bottom", ghost.joints.any { it.id == "ripples" } && ghost.parts.first { it.id == "sheet" }.points.maxOf { it.y } < 0.8f)
        // Myth people: the person rig, so every pose still works, plus their marks.
        val medusa = bp("Medusa walks into the temple.", "Medusa")
        assertTrue(medusa.parts.count { it.id.startsWith("snake_") && it.jointId == "hair" } == 7 && medusa.parts.none { it.id == "hair_cap" })
        assertEquals("one eye", 1, bp("A cyclops walks to the cave.", "Cyclops").parts.count { it.jointId == "eyes" })
        assertTrue(ids("A minotaur runs through the maze.", "Minotaur").containsAll(listOf("left_horn", "right_horn", "muzzle")))
        assertTrue(ids("A genie floats out of the lamp.", "Genie").let { "smoke_tail" in it && "left_leg" !in it })
        assertTrue(ids("A mermaid swims to the rock.", "Mermaid").let { "tail_fin" in it && "left_leg" !in it })
        assertTrue(ids("A fairy flies to the flower.", "Fairy").containsAll(listOf("left_wing", "right_wing", "left_ear")))
        assertTrue("crown" in ids("A king walks into the hall.", "King"))
        assertTrue("beard" in ids("A dwarf walks into the mine.", "Dwarf"))
        assertEquals(ColorRole.FOLIAGE, bp("A zombie walks slowly.", "Zombie").parts.first { it.id == "head" }.fillRole)
        assertTrue(ids("The mummy walks out of the tomb.", "Mummy").any { it.startsWith("bandage") })
        // Words that only look mythical: a bare "Mummy" is a mother, "giant" before a thing is a size, a fairy tale has no fairy.
        assertTrue(ids("Mummy hugs the baby.", "Mummy").none { it.startsWith("bandage") })
        assertTrue(plan("A giant tree grows in the garden.").subjects.none { it.name == "Giant" })
        assertTrue(plan("In a fairy tale, a girl walks home.").subjects.none { it.name == "Fairy" })
        // Wings beat in flight.
        val fly = plan("A fairy flies to the flower.")
        assertTrue(rotationRange(fly, fly.subjects.first { it.name == "Fairy" }.id, "left_wing") > 20f)
        val peg = plan("A pegasus flies over the hills.")
        assertTrue(rotationRange(peg, peg.subjects.first { it.name == "Pegasus" }.id, "wings") > 20f)
    }

    @Test
    fun godsAndHeroesCarryTheirEmblems() {
        fun bp(script: String, name: String) = plan(script).subjects.first { it.name == name }.drawingBlueprint!!
        fun ids(script: String, name: String) = bp(script, name).parts.map { it.id }.toSet()
        val zeus = bp("Zeus stands on the mountain.", "Zeus")
        assertTrue(zeus.parts.map { it.id }.containsAll(listOf("lightning_bolt", "beard", "crown")) && zeus.joints.any { it.id == "flame" && it.parentId == "right_forearm" })
        assertTrue("trident_head" in ids("Poseidon walks along the beach.", "Poseidon"))
        assertTrue(ids("Thor walks to the hall.", "Thor").containsAll(listOf("hammer_head", "helmet", "helmet_wing_l", "cape")))
        assertTrue(ids("Athena walks into the temple.", "Athena").containsAll(listOf("helmet_crest", "spear_head", "shield")))
        val anubis = bp("Anubis walks into the tomb.", "Anubis")
        assertTrue(anubis.parts.first { it.id == "head" }.fillRole == ColorRole.SHADOW && anubis.parts.none { it.id == "hair_cap" } && anubis.parts.any { it.id == "snout" })
        assertTrue("sun_disc" in ids("Ra rises over the desert.", "Ra"))
        assertTrue("nemes" in ids("The pharaoh walks to the pyramid.", "Pharaoh"))
        assertTrue(ids("Odin walks to the hall.", "Odin").let { "eye_patch" in it && "left_eye" !in it })
        assertTrue(bp("Icarus flies toward the sun.", "Icarus").joints.any { it.id == "left_wing" })
        // "Apollo 11" is a mission, not the god.
        assertTrue(plan("The Apollo 11 rocket flies to the moon.").subjects.none { it.name == "Apollo" })
        // Things a person holds go in their hand, not on the ground; a sword alone is still a prop.
        val knight = plan("A knight raises his sword and a shield.")
        assertTrue(knight.subjects.none { it.name == "Sword" || it.name == "Shield" })
        assertTrue(knight.subjects.first { it.name == "Knight" }.drawingBlueprint!!.parts.map { it.id }.containsAll(listOf("sword_blade", "shield")))
        val witch = plan("The prince waves. The witch holds a torch.")
        assertTrue("torch_flame" in witch.subjects.first { it.name == "Witch" }.drawingBlueprint!!.parts.map { it.id })
        assertTrue("torch_flame" !in witch.subjects.first { it.name == "Prince" }.drawingBlueprint!!.parts.map { it.id })
        assertTrue(plan("A sword lies on the ground.").subjects.any { it.name == "Sword" })
    }

    @Test
    fun aSceneKeepsTrueSizes() {
        fun subjects(script: String) = DeterministicSceneCardFallback.tryBuildCard(script, 24, 3f)!!.scenes[0].subjects
        fun ratio(script: String, big: String, small: String): Float {
            val s = subjects(script)
            return s.first { it.name == big }.height / s.first { it.name == small }.height
        }
        assertTrue("elephant beside a man", ratio("A man walks to an elephant.", "Elephant", "Man") in 1.6f..2.1f)
        assertTrue("giant dwarfs a boy", ratio("A giant talks to a boy.", "Giant", "Boy") >= 3f)
        assertTrue("giraffe over a girl", ratio("A girl waves to a giraffe.", "Giraffe", "Girl") >= 2.5f)
        assertTrue("cat over a mouse", ratio("A cat chases a mouse.", "Cat", "Mouse") >= 2.5f)
        assertTrue("girl over a fairy", ratio("A fairy flies to a girl.", "Girl", "Fairy") >= 5f)
        assertTrue("dragon over a knight", ratio("A knight walks to a dragon.", "Dragon", "Knight") >= 2f)
        assertTrue("castle behind a knight", ratio("A knight walks to the castle.", "Castle", "Knight") >= 1.6f)
        assertTrue("mother over her son", ratio("A boy runs to his mother.", "Mother", "Boy") in 1.2f..1.5f)
        assertTrue("a huge dog is bigger than a dog", ratio("A girl walks a huge dog.", "Dog", "Girl") > ratio("A girl walks a dog.", "Dog", "Girl"))
        // Whoever is tallest keeps its usual readable size; a being alone is unchanged.
        assertEquals(0.34f, subjects("A man walks to a dog.").first { it.name == "Man" }.height, 0.001f)
        assertEquals(0.18f, subjects("A dog runs to the right.").first { it.name == "Dog" }.height, 0.001f)
        // Big and small stand on the same ground line, inside the frame.
        val scene = subjects("A man walks to an elephant.")
        val feet = scene.filter { it.name == "Man" || it.name == "Elephant" }.map { it.y + (SubjectConstructorRegistry.bottomLocalYFor(it.shape) - 0.5f) * it.height }
        assertEquals(feet[0], feet[1], 0.01f)
        scene.forEach { assertTrue("${it.name} inside the frame", it.x - it.width / 2 >= 0f && it.x + it.width / 2 <= 1f) }
        // "walks to an elephant" stops just beside it, and a small being never starts inside a big one.
        val man = scene.first { it.name == "Man" }
        val elephant = scene.first { it.name == "Elephant" }
        val stop = man.actions.last { it.toX != null }.toX!!
        assertTrue("man stops beside the elephant ($stop)", stop + man.width / 2 <= elephant.x - elephant.width / 2 + 0.01f && stop > elephant.x - elephant.width / 2 - 0.15f)
        val wave = subjects("A girl waves to a giraffe.")
        val (girl, giraffe) = wave.first { it.name == "Girl" } to wave.first { it.name == "Giraffe" }
        assertTrue("girl not hidden behind the giraffe", abs(girl.x - giraffe.x) >= (girl.width + giraffe.width) / 2)
        plan("A man walks to an elephant.")
    }
}
