package com.sarim.frameoverlay.generation

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import android.graphics.Bitmap
import com.donnclab.kinetiframe.core.document.Layer
import com.sarim.frameoverlay.model.AnimationFrame
import com.sarim.frameoverlay.model.AnimationProject
import com.sarim.frameoverlay.parser.AnimationSceneCardShape
import com.sarim.frameoverlay.parser.DeterministicSceneCardFallback
import com.sarim.frameoverlay.parser.KinetiFrameProjectImporter
import com.sarim.frameoverlay.parser.WordLessons
import org.junit.Assert.assertNull
import java.net.InetSocketAddress
import android.graphics.PointF
import com.sarim.frameoverlay.model.ColorRole
import com.sarim.frameoverlay.model.FillTarget
import com.sarim.frameoverlay.model.StrokeLayer

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LaptopPainterTest {
    private val png = java.io.ByteArrayOutputStream().also { out ->
        Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF3366AA.toInt()) }.compress(Bitmap.CompressFormat.PNG, 100, out)
    }.toByteArray()
    private var lastJob = ""
    private var lastDescribe = ""
    private var describeDown = false
    private var describeReply = "{\"scene\":\"a stone castle roof at dawn\",\"characters\":[{\"name\":\"Dragon\",\"look\":\"grey scales, red wings\"}],\"reader\":\"fake ollama\"}"
    private var paintJobs = 0
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { ex ->
            val ok = ex.requestHeaders.getFirst("X-Sflip-Code") == "123456"
            val body = when {
                !ok -> "{\"error\":\"wrong pairing code\"}".toByteArray()
                ex.requestURI.path == "/health" -> "{\"painter\":\"fake GPU\"}".toByteArray()
                ex.requestURI.path == "/describe" -> {
                    lastDescribe = String(ex.requestBody.readBytes())
                    if (describeDown) "{\"error\":\"Ollama is not answering\"}".toByteArray().also { ex.sendResponseHeaders(503, it.size.toLong()); ex.responseBody.use { o -> o.write(it) }; return@createContext }
                    describeReply.toByteArray()
                }
                else -> { lastJob = String(ex.requestBody.readBytes()); paintJobs++; png }
            }
            ex.sendResponseHeaders(if (ok) 200 else 403, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        start()
    }
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val address get() = "127.0.0.1:${server.address.port}"
    private val request = ArtworkGenerationRequest(ArtworkGenerationPurpose.ENVIRONMENT_LAYER, "a forest at dawn", 256, 128, seed = 5)

    @After fun stop() = server.stop(0)

    @Test
    fun laptopAiTeachesAWordTheParserCannotDraw() = runBlocking {
        WordLessons.reset()
        try {
            val script = "A manticore chases a knight across the dunes. Bob cheers."
            fun subjects() = DeterministicSceneCardFallback.tryBuildCard(script, 24, 3f)!!.scenes[0].subjects
            assertTrue("not drawn before", subjects().none { it.name == "Manticore" })
            LaptopPainter.save(context, LaptopPainter.Config(address, "123456"))
            describeReply = """{"scene":"desert dunes at dusk","characters":[{"name":"the manticore","look":"lion with bat wings and a scorpion tail","like":"lion","height_m":2.1},""" +
                """{"name":"knight","look":"silver armour","like":"man","height_m":1.8},{"name":"Bob","look":"a farmer","like":"man","height_m":1.8},{"name":"cloud","like":"zeppelin!"}],"reader":"fake ollama"}"""
            val note = StoryBackdropPainter.teachWords(context, script)!!
            assertTrue(note, note == "Laptop AI taught new words: manticore like lion (2.10 m).")
            assertTrue("the phone's drawable bodies go to the reader", lastDescribe.contains("\"bodies\"") && lastDescribe.contains("elephant"))
            val manticore = subjects().first { it.name == "Manticore" }
            val knight = subjects().first { it.name == "Knight" }
            assertTrue("lion body", manticore.shape == AnimationSceneCardShape.ANIMAL && manticore.description.contains("lion"))
            assertTrue("2.1 m beside a 1.75 m knight", (manticore.height / knight.height) in 1.1f..1.3f)
            assertEquals(WordLessons.Status.EXPERIMENTAL, WordLessons.lessons["manticore"]!!.status)
            WordLessons.save(context); WordLessons.load(context)
            assertTrue("an unchecked story leaves no lesson behind", "manticore" !in WordLessons.lessons && WordLessons.history.none { it.word == "manticore" })
            StoryBackdropPainter.teachWords(context, script)
            WordLessons.recordVerifiedStory(script)
            WordLessons.save(context); WordLessons.load(context)
            val kept = WordLessons.lessons["manticore"]!!
            assertTrue("kept once a story with it passed the checks", kept.status == WordLessons.Status.VERIFIED && kept.heightM == 2.1f && kept.source.startsWith("laptop AI"))
        } finally {
            WordLessons.reset()
            LaptopPainter.save(context, null)
        }
    }

    @Test
    fun laptopPaintsWhenPairedAndSaysSo() = runBlocking {
        LaptopPainter.save(context, LaptopPainter.Config(address, "123456"))
        val result = LocalOnDeviceGenerationProvider(context).generate(request).getOrThrow()
        assertEquals("laptop: fake GPU", result.modelId)
        assertTrue(result.imageBytes.contentEquals(png))
        assertTrue(lastJob, lastJob.contains("a forest at dawn") && lastJob.contains("gouache") && lastJob.contains("\"width\":256"))
    }

    @Test
    fun wrongCodeOrNoLaptopIsReportedNotHidden() = runBlocking {
        LaptopPainter.save(context, LaptopPainter.Config(address, "000000"))
        val error = LocalOnDeviceGenerationProvider(context).generate(request).exceptionOrNull() as ArtworkGenerationException
        assertEquals(ArtworkGenerationErrorCode.LOCAL_RUNTIME_UNAVAILABLE, error.code)
        assertTrue(error.message!!, error.message!!.contains("wrong pairing code") && error.message!!.contains("No painting model installed"))
        LaptopPainter.save(context, null)
        val phoneOnly = LocalOnDeviceGenerationProvider(context).generate(request).exceptionOrNull()!!.message!!
        assertTrue(phoneOnly, !phoneOnly.contains("Laptop"))
    }

    private fun project(vararg names: String) =
        AnimationProject("t", frames = listOf(AnimationFrame()), layerNames = names.withIndex().associate { it.index + 1 to it.value })

    @Test
    fun storyBackdropComesFromThePainterAndIsReported() = runBlocking {
        val oneScene = project("Sky • background", "Girl • character")
        val none = StoryBackdropPainter.paint(context, "A girl walks in a forest.", oneScene)
        assertNull(none.backdrop)
        assertTrue(none.status, none.status.contains("No painter"))
        LaptopPainter.save(context, LaptopPainter.Config(address, "123456"))
        describeDown = true // raw-word path: the laptop's story reader has its own tests below
        val painted = StoryBackdropPainter.paint(context, "A girl walks in a forest.", oneScene)
        assertEquals(64, painted.backdrop!!.width)
        assertTrue(painted.status, painted.status.contains("laptop: fake GPU"))
        val job = org.json.JSONObject(lastJob)
        // Cast names leave the backdrop prompt and join the negative prompt, so the scenery stays empty.
        assertTrue(job.getString("prompt"), job.getString("prompt").contains("setting of: A walks in a forest."))
        assertTrue(job.getString("negative"), job.getString("negative").contains(", Girl"))
        val twoScenes = StoryBackdropPainter.paint(context, "x", project("Sky • background", "Room • background"))
        assertEquals("one painting per background layer", setOf(1, 2), twoScenes.backdrops.keys)
    }

    @Test
    fun backdropReplacesExactlyOneUnbrokenBackgroundLayerAndCropsWithoutStretching() {
        fun layer(id: String, name: String, frames: Set<Int>) = Layer(name = name, id = id, populatedFrames = frames)
        val ok = listOf(layer("main", "Paper", setOf(0, 1, 2)), layer("sflip-layer-1", "Sky • background", setOf(0, 1)), layer("sflip-layer-2", "Girl • character", setOf(1)))
        assertEquals(setOf("sflip-layer-1"), KinetiFrameProjectImporter.backdropLayerIds(ok, 3, setOf(1)))
        val two = ok + layer("sflip-layer-3", "Room • background", setOf(2))
        assertEquals(setOf("sflip-layer-1", "sflip-layer-3"), KinetiFrameProjectImporter.backdropLayerIds(two, 3, setOf(1, 3)))
        assertTrue("a character layer is never replaced", runCatching { KinetiFrameProjectImporter.backdropLayerIds(two, 3, setOf(2)) }.isFailure)
        assertTrue(runCatching { KinetiFrameProjectImporter.backdropLayerIds(listOf(layer("sflip-layer-1", "Sky • background", setOf(0, 2))), 3, setOf(1)) }.isFailure)
        // A square painting covers a wide stage: centre kept, sides cropped, colour intact.
        val square = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF3366AA.toInt()) }
        val wide = KinetiFrameProjectImporter.coverCrop(square, 160, 90)
        assertEquals(160, wide.width)
        assertEquals(0xFF3366AA.toInt(), wide.getPixel(80, 45))
        assertEquals(0xFF3366AA.toInt(), wide.getPixel(0, 0))
    }

    @Test
    fun everyFrameIsRepaintedFromItsPoseSketchOnTheLaptopOnly() = runBlocking {
        assertNull("no laptop: no frame-by-frame painter", StoryBackdropPainter.framePainter(context, "A boy runs.", project("Park • background", "Boy • subject", "Contact Shadows • ground")))
        val sketch = Bitmap.createBitmap(128, 72, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF00FF00.toInt()) }
        val guided = ArtworkGenerationRequest(
            ArtworkGenerationPurpose.ANIMATION_KEY_CEL, "frame", 128, 72,
            referenceImages = listOf(ArtworkReferenceImage(LocalOnDeviceGenerationProvider.GUIDE_ROLE, "image/png", png)),
        )
        val phone = LocalOnDeviceGenerationProvider(context).generate(guided).exceptionOrNull() as ArtworkGenerationException
        assertEquals(ArtworkGenerationErrorCode.UNSUPPORTED_BY_PROVIDER, phone.code)
        LaptopPainter.save(context, LaptopPainter.Config(address, "123456"))
        val painted = StoryBackdropPainter.framePainter(context, "A boy runs.", project("Park • background", "Boy • subject", "Contact Shadows • ground"))!!(sketch, 0)
        assertEquals(64, painted.width)
        val tooLong = AnimationProject("t", frames = List(1001) { AnimationFrame() }, layerNames = mapOf(1 to "Park • background"))
        assertNull("over the hold limit: no frame painter, so Start does not fail late", StoryBackdropPainter.framePainter(context, "A boy runs.", tooLong))
        assertNull(StoryBackdropPainter.paint(context, "A boy runs.", tooLong).backdrop)
        assertTrue(lastJob.contains("guide_png") && lastJob.contains("\"strength\"") && lastJob.contains("\"width\":128") && org.json.JSONObject(lastJob).getString("prompt").contains("frame of Boy: A boy runs."))
        assertTrue("every frame of a story shares one look key", org.json.JSONObject(lastJob).getString("identity").startsWith("look:"))
    }

    @Test
    fun onlyPixelsNearTheCharacterTakeThePaintSoTheBackgroundStaysSteady() {
        val w = 64; val h = 32
        val backdrop = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF2060A0.toInt()) }
        val painted = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFE0A040.toInt()) }
        val overlay = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        for (x in 28..35) for (y in 12..19) overlay.setPixel(x, y, 0xFF000000.toInt())
        val out = KinetiFrameProjectImporter.keepPaintNearCharacters(backdrop, painted, overlay, radius = 3)
        assertEquals(0xFFE0A040.toInt(), out.getPixel(31, 15)) // on the character: painted
        assertEquals(0xFF2060A0.toInt(), out.getPixel(2, 2)) // far away: the one backdrop
        val edge = out.getPixel(40, 15) // feathered edge: a mix of both
        assertTrue(edge != 0xFFE0A040.toInt() && edge != 0xFF2060A0.toInt())
    }

    @Test
    fun onlyMovingCharactersTakeNewPaintStillOnesKeepTheirFirstPainting() {
        val w = 64; val h = 32
        fun solid(c: Int) = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(c) }
        fun box(x0: Int) = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { for (x in x0..x0 + 5) for (y in 12..19) setPixel(x, y, 0xFF000000.toInt()) }
        val backdrop = solid(0xFF2060A0.toInt())
        val previous = solid(0xFF2060A0.toInt()).apply { for (x in 4..9) for (y in 12..19) setPixel(x, y, 0xFF10A010.toInt()); for (x in 50..55) for (y in 12..19) setPixel(x, y, 0xFFA01010.toInt()) }
        val newPaint = solid(0xFFE0A040.toInt()) // the laptop repainted everything this frame
        // Walker moves from x=4 to x=24; the sitter at x=50 does not move.
        val out = KinetiFrameProjectImporter.repaintMovingOnly(previous, backdrop, newPaint, box(24), box(4), box(50), radius = 2)
        assertEquals("walker drawn anew", 0xFFE0A040.toInt(), out.getPixel(26, 15))
        assertEquals("still character keeps its first painting", 0xFFA01010.toInt(), out.getPixel(52, 15))
        assertEquals("old walker spot back to the backdrop", 0xFF2060A0.toInt(), out.getPixel(6, 15))
        assertEquals("background untouched", 0xFF2060A0.toInt(), out.getPixel(40, 2))
    }

    @Test
    fun laptopReadsTheStoryAndThePaintersUseWhatItUnderstood() = runBlocking {
        LaptopPainter.save(context, LaptopPainter.Config(address, "123456"))
        val proj = project("Sky • background", "Dragon • subject")
        val story = "A dragon lands on a castle roof at dawn."
        val painted = StoryBackdropPainter.paint(context, story, proj)
        assertTrue(lastDescribe, lastDescribe.contains("castle roof"))
        assertTrue(painted.status, painted.status.contains("Story read by fake ollama"))
        val backdropJob = org.json.JSONObject(lastJob)
        assertTrue(backdropJob.getString("prompt"), backdropJob.getString("prompt").contains("setting of: a stone castle roof at dawn"))
        assertTrue(backdropJob.getString("negative").contains("Dragon"))
        val sketch = Bitmap.createBitmap(128, 72, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF00FF00.toInt()) }
        StoryBackdropPainter.framePainter(context, story, proj)!!(sketch, 0)
        val frameJob = org.json.JSONObject(lastJob).getString("prompt")
        assertTrue(frameJob, frameJob.contains("stone castle roof at dawn") && frameJob.contains("Dragon: grey scales, red wings"))
    }

    @Test
    fun ifTheLaptopCannotReadTheStoryItIsReportedAndRawWordsAreUsed() = runBlocking {
        LaptopPainter.save(context, LaptopPainter.Config(address, "123456"))
        describeDown = true
        val painted = StoryBackdropPainter.paint(context, "A fox sleeps under a pine tree.", project("Sky • background", "Fox • subject"))
        assertTrue(painted.status, painted.status.contains("Laptop did not read the story") && painted.status.contains("Ollama is not answering"))
        assertTrue(org.json.JSONObject(lastJob).getString("prompt").contains("sleeps under a pine tree"))
    }

    private fun sky(layer: Int) = FillTarget(PointF(0.5f, 0.1f), StrokeLayer.BACKGROUND, ColorRole.SKY_BG, layerIndex = layer)

    @Test
    fun everySceneGetsItsOwnBackdropAndEachFrameUsesItsScenesWords() = runBlocking {
        LaptopPainter.save(context, LaptopPainter.Config(address, "123456"))
        describeDown = true
        // Scene 1 (frames 0-1) on layer 1, scene 2 (frames 2-3) on layer 3.
        val frames = listOf(1, 1, 3, 3).map { AnimationFrame(backgroundFills = listOf(sky(it))) }
        val proj = AnimationProject("t", frames = frames, layerNames = mapOf(1 to "Forest • background", 2 to "Fox • subject", 3 to "Cave • background"))
        val story = "Scene 1: A fox runs through a sunny forest.\nScene 2: The fox sleeps in a dark cave."
        assertEquals(listOf(1 to 0..1, 3 to 2..3), KinetiFrameProjectImporter.backgroundRanges(proj))
        val painted = StoryBackdropPainter.paint(context, story, proj)
        assertEquals(setOf(1, 3), painted.backdrops.keys)
        assertTrue(painted.status, painted.status.contains("Scene 1:") && painted.status.contains("Scene 2:"))
        assertTrue(lastJob, org.json.JSONObject(lastJob).getString("prompt").contains("dark cave"))
        val sketch = Bitmap.createBitmap(128, 72, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF00FF00.toInt()) }
        val painter = StoryBackdropPainter.framePainter(context, story, proj)!!
        painter(sketch, 0)
        assertTrue(lastJob, org.json.JSONObject(lastJob).getString("prompt").contains("sunny forest"))
        painter(sketch, 3)
        assertTrue(lastJob, org.json.JSONObject(lastJob).getString("prompt").contains("dark cave"))
    }

    @Test
    fun interruptedPaintingResumesWithoutRepaintingFinishedFramesAndIdenticalSketchesArePaintedOnce() = runBlocking {
        LaptopPainter.save(context, LaptopPainter.Config(address, "123456"))
        describeDown = true
        val proj = project("Park • background", "Boy • subject")
        val pose1 = Bitmap.createBitmap(128, 72, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF00FF00.toInt()) }
        val pose2 = Bitmap.createBitmap(128, 72, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF0000FF.toInt()) }
        StoryBackdropPainter.framePainter(context, "A boy waves.", proj)!!(pose1, 0)
        assertEquals(1, paintJobs)
        // Start is run again after the phone lost the laptop: a fresh painter reuses the finished frame.
        val again = StoryBackdropPainter.framePainter(context, "A boy waves.", proj)!!
        again(pose1, 0)
        assertEquals("finished frame came from the disk cache", 1, paintJobs)
        again(pose2, 1)
        assertEquals("a new pose is painted", 2, paintJobs)
        // Identical frames in a run are painted once by the importer.
        val runs = KinetiFrameProjectImporter.computeIdenticalRuns(listOf(0, 1, 2, 3)) { a, b -> (a < 2) == (b < 2) }
        assertEquals(2, runs.size)
    }

    @Test
    fun laptopOffIsAClearErrorNotASilentSwitch() = runBlocking {
        LaptopPainter.save(context, LaptopPainter.Config("127.0.0.1:1", "123456"))
        val sketch = Bitmap.createBitmap(128, 72, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF123456.toInt()) }
        val error = runCatching { StoryBackdropPainter.framePainter(context, "A boy waves.", project("Park • background", "Boy • subject"))!!(sketch, 0) }.exceptionOrNull()!!
        assertTrue(error.message!!, error.message!!.contains("Painting a frame failed") && error.message!!.contains("keep the laptop painter on"))
        val backdrop = runCatching { StoryBackdropPainter.paint(context, "A boy waves.", project("Park • background", "Boy • subject")) }.exceptionOrNull()!!
        assertTrue(backdrop.message!!, backdrop.message!!.contains("Background painting failed"))
    }

    @Test
    fun mythBeingsAndPlacesArePaintedWithTheirClassicLook() = runBlocking {
        assertTrue(MythLexicon.look("Ra")!!.contains("falcon"))
        assertNull("ordinary beings get no myth look", MythLexicon.look("Rabbit"))
        assertEquals(listOf("Zeus (grey-bearded king of the gods in white robes holding a lightning bolt)", "Boy"), MythLexicon.withLooks(listOf("Zeus", "Boy")))
        assertEquals("", MythLexicon.setting("A fox walks to a tree."))
        LaptopPainter.save(context, LaptopPainter.Config(address, "123456"))
        describeDown = true
        val story = "Cerberus guards the gate of the underworld."
        val proj = project("Underworld • background", "Cerberus • subject")
        StoryBackdropPainter.paint(context, story, proj)
        assertTrue(lastJob, org.json.JSONObject(lastJob).getString("prompt").contains("the underworld: dark misty cavern"))
        val sketch = Bitmap.createBitmap(128, 72, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF445566.toInt()) }
        StoryBackdropPainter.framePainter(context, story, proj)!!(sketch, 0)
        val job = org.json.JSONObject(lastJob)
        assertTrue(lastJob, job.getString("prompt").contains("Cerberus (huge three-headed black dog)") && job.getString("negative").contains("comic book style"))
    }

    @Test
    fun fadesDarkenPaintedFramesAndThePainterIsToldWhatEachFaceDoes() = runBlocking {
        val painted = Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF33AA33.toInt()) }
        assertEquals(android.graphics.Color.BLACK, KinetiFrameProjectImporter.finishPainted(painted, 1f).getPixel(5, 5))
        assertEquals("no fade leaves the paint as it is", 0xFF33AA33.toInt(), KinetiFrameProjectImporter.finishPainted(painted, null).getPixel(5, 5))
        LaptopPainter.save(context, LaptopPainter.Config(address, "123456"))
        val sketch = Bitmap.createBitmap(128, 72, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF00FF00.toInt()) }
        val talking = project("Park • background", "Boy • subject").copy(faceNotes = mapOf(0 to "Boy: talking, mouth open, eyes open, sad face"))
        StoryBackdropPainter.framePainter(context, "A boy cries and says hello.", talking)!!(sketch, 0)
        assertTrue(org.json.JSONObject(lastJob).getString("prompt").startsWith("faces painted as: Boy: talking, mouth open, eyes open, sad face."))
    }
}
