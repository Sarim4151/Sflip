package com.sarim.frameoverlay.pipeline

import android.graphics.Bitmap
import android.graphics.Color
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.donnclab.kinetiframe.KinetiFrameApplication
import com.donnclab.kinetiframe.core.document.CelExposureIndex
import com.donnclab.kinetiframe.core.document.Layer
import com.donnclab.kinetiframe.core.document.ProjectDocument
import com.donnclab.kinetiframe.core.document.StageDimensions
import com.donnclab.kinetiframe.core.document.TouchPoint
import com.donnclab.kinetiframe.presentation.studio.StudioViewModel
import com.donnclab.kinetiframe.studio.AnimationState
import com.donnclab.kinetiframe.studio.LayerState
import com.donnclab.kinetiframe.studio.StudioDirectories
import com.donnclab.kinetiframe.studio.StudioIntent
import com.donnclab.kinetiframe.studio.StudioState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = KinetiFrameApplication::class, manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.LEGACY)
class NativeStudioStrokeDispatcherTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun cleanupAttemptsEveryRecoveryActionAndPreservesPrimaryFailure() = runBlocking {
        val primary = IllegalStateException("stroke failed")
        val attempted = mutableListOf<String>()

        runBestEffortCleanup(
            primaryFailure = primary,
            actions = listOf(
                {
                    attempted += "idle"
                    throw IllegalStateException("idle wait failed")
                },
                {
                    attempted += "brush"
                    throw IllegalArgumentException("brush restore failed")
                },
                { attempted += "selection" },
            ),
        )

        assertEquals(listOf("idle", "brush", "selection"), attempted)
        assertEquals(1, primary.suppressed.size)
        assertEquals("idle wait failed", primary.suppressed.single().message)
        assertEquals(1, primary.suppressed.single().suppressed.size)
        assertEquals("brush restore failed", primary.suppressed.single().suppressed.single().message)
    }

    @Test
    fun cleanupWithoutPrimaryFailureThrowsOnlyAfterAllActionsWereAttempted() {
        val attempted = mutableListOf<String>()

        val failure = assertThrows(IllegalStateException::class.java) {
            runBlocking {
                runBestEffortCleanup(
                    primaryFailure = null,
                    actions = listOf(
                        {
                            attempted += "brush"
                            throw IllegalStateException("brush restore failed")
                        },
                        {
                            attempted += "selection"
                            throw IllegalArgumentException("selection restore failed")
                        },
                    ),
                )
            }
        }

        assertEquals(listOf("brush", "selection"), attempted)
        assertEquals("brush restore failed", failure.message)
        assertEquals(1, failure.suppressed.size)
        assertEquals("selection restore failed", failure.suppressed.single().message)
    }

    @Test
    fun boundedBatchRejectsDuplicateIdsAndExcessiveTotalSamples() {
        val duplicate = listOf(command("same", 0), command("same", 0))
        assertThrows(IllegalArgumentException::class.java) {
            NativeStudioStrokeBatch("duplicate-ids", duplicate)
        }

        val densePoints = List(NativeStudioStrokeCommand.MAX_POINTS_PER_STROKE) { index ->
            TouchPoint(8f, 8f, timestamp = index.toLong())
        }
        val tooManySamples = (0 until 9).map { index ->
            command("dense-$index", 0, densePoints)
        }
        assertThrows(IllegalArgumentException::class.java) {
            NativeStudioStrokeBatch("oversized", tooManySamples)
        }
    }

    @Test
    fun nativeStrokeUsesEditorHistoryAndPersistsPixelsAcrossUndoRedoAndReopen() = runBlocking {
        val dispatcher = Dispatchers.Default
        Dispatchers.setMain(Dispatchers.Unconfined)
        val directory = temporary.newFolder("native-stroke-session")
        val editorStore = ViewModelStore()
        val reopenedStore = ViewModelStore()
        try {
            val ink = Layer(id = "ink", name = "Ink")
            val layers = listOf(ink)
            val frames = mapOf(0 to layers, 1 to layers)
            val initialState = StudioState(
                project = ProjectDocument(
                    id = "native-stroke-test",
                    stage = StageDimensions(64, 64),
                    layers = layers,
                ),
                animation = AnimationState(totalFrames = 2),
                layers = LayerState(
                    layers = layers,
                    frameLayers = frames,
                    activeLayerIndex = 0,
                ),
            )
            val editor = newEditor(editorStore, "editor", directory, dispatcher, initialState, shouldInitialize = false)

            val first = NativeStudioStrokeDispatcher(editor).execute(
                NativeStudioStrokeBatch(
                    "first-frame",
                    listOf(command("frame-zero-ink", 0, listOf(
                        TouchPoint(8f, 18f, timestamp = 1L),
                        TouchPoint(30f, 18f, timestamp = 2L),
                    ))),
                ),
            )
            assertEquals(1, first.changedCommandCount)
            assertTrue(first.receipts.single().pixelWriteDelta > 0L)
            assertTrue(first.receipts.single().pixelsChanged)

            editor.handleIntent(StudioIntent.Frame.HoldDrawing(first = 0, last = 1, source = 0))
            val held = editor.prepareProjectSave()
            val linked = editor.cacheManager.exposures().getValue("ink")
            assertEquals(linked.getValue(0), linked.getValue(1))

            editor.handleIntent(StudioIntent.Playback.SetCurrentFrame(1))
            editor.prepareProjectSave()
            val second = NativeStudioStrokeDispatcher(editor).execute(
                NativeStudioStrokeBatch(
                    "second-frame",
                    listOf(command("frame-one-new-ink", 1, listOf(
                        TouchPoint(8f, 42f, timestamp = 3L),
                        TouchPoint(48f, 42f, timestamp = 4L),
                    ))),
                ),
            )
            assertTrue(second.receipts.single().pixelsChanged)

            val frameZero = editor.cacheManager.getFrame("ink", 0)
            val frameOneAfterDraw = editor.cacheManager.getFrame("ink", 1)
            assertNotNull(frameZero)
            assertNotNull(frameOneAfterDraw)
            val frameZeroSnapshot = frameZero!!.copy(Bitmap.Config.ARGB_8888, false)
            assertFalse(frameZeroSnapshot.sameAs(frameOneAfterDraw))

            editor.handleIntent(StudioIntent.Draw.Undo)
            editor.hasUnsavedChanges()
            val frameOneAfterUndo = editor.cacheManager.getFrame("ink", 1)
            assertNotNull(frameOneAfterUndo)
            assertTrue(frameZeroSnapshot.sameAs(frameOneAfterUndo))

            editor.handleIntent(StudioIntent.Draw.Redo)
            editor.hasUnsavedChanges()
            val frameOneAfterRedo = editor.cacheManager.getFrame("ink", 1)
            assertNotNull(frameOneAfterRedo)
            assertFalse(frameZeroSnapshot.sameAs(frameOneAfterRedo))

            val saved = editor.prepareProjectSave()
            val reopenedLayers = saved.frameLayers[0] ?: saved.project.layers
            val reopenedState = StudioState(
                project = saved.project,
                animation = AnimationState(totalFrames = saved.totalFrames),
                layers = LayerState(
                    layers = reopenedLayers,
                    frameLayers = saved.frameLayers,
                    linkedCels = saved.linkedCels,
                    activeLayerIndex = saved.activeLayerIndex,
                ),
            )
            val persistedFrameZeroCel = editor.cacheManager.exposures().getValue("ink").getValue(0)
            val persistedFrameZeroKey = CelExposureIndex.storageKey("ink", persistedFrameZeroCel)
            assertTrue(File(directory, "frame_v2_${persistedFrameZeroKey}.png").isFile)
            assertTrue(File(directory, "frame_v2_ink_frame_1.png").isFile)
            val reopened = newEditor(reopenedStore, "reopened", directory, dispatcher, reopenedState)
            reopened.prepareProjectSave()
            val reopenedFrameZero = reopened.cacheManager.getFrame("ink", 0)
            val reopenedFrameOne = reopened.cacheManager.getFrame("ink", 1)
            assertNotNull(reopenedFrameZero)
            assertNotNull(reopenedFrameOne)
            assertTrue(frameZeroSnapshot.sameAs(reopenedFrameZero))
            assertFalse(reopenedFrameZero!!.sameAs(reopenedFrameOne))

            frameZeroSnapshot.recycle()
            assertEquals(2, held.totalFrames)
        } finally {
            editorStore.clear()
            reopenedStore.clear()
            Dispatchers.resetMain()
        }
    }

    private fun newEditor(
        store: ViewModelStore,
        key: String,
        directory: File,
        dispatcher: kotlinx.coroutines.CoroutineDispatcher,
        initialState: StudioState,
        shouldInitialize: Boolean = true,
    ): StudioViewModel {
        val factory = object : ViewModelProvider.Factory {
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                @Suppress("UNCHECKED_CAST")
                return StudioViewModel(
                    directories = StudioDirectories(directory),
                    engineDispatcher = dispatcher,
                    shouldInitialize = shouldInitialize,
                    initialEditorState = initialState,
                ) as T
            }
        }
        return ViewModelProvider(store, factory).get(key, StudioViewModel::class.java)
    }

    private fun command(
        id: String,
        frame: Int,
        points: List<TouchPoint> = listOf(
            TouchPoint(8f, 8f, timestamp = 1L),
            TouchPoint(24f, 8f, timestamp = 2L),
        ),
    ) = NativeStudioStrokeCommand(
        commandId = id,
        frameIndex = frame,
        layerId = "ink",
        points = points,
        color = Color.RED,
        sizePx = 6f,
    )
}
