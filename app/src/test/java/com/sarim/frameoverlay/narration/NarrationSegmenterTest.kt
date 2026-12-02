package com.sarim.frameoverlay.narration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
class NarrationSegmenterTest {
    @Test fun splitsSentencesAndPreservesOrder() {
        assertEquals(listOf("First sentence.", "Second sentence!", "Third sentence?"),
            NarrationSegmenter.split("First sentence. Second sentence!\nThird sentence?"))
    }
    @Test fun splitsLongSentencesAtWhitespaceWithoutDroppingWords() {
        val text = (1..30).joinToString(" ") { "word$it" } + "."
        val chunks = NarrationSegmenter.split(text, 60)
        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.length <= 60 })
        assertEquals(text, chunks.joinToString(" "))
    }
    @Test fun blankTextReturnsNoSegments() { assertTrue(NarrationSegmenter.split(" \n ").isEmpty()) }

    @Test fun cleanupDeletesOnlyGeneratedSegmentWavsInTheSegmentDirectory() {
        val root = Files.createTempDirectory("narration-segments").toFile()
        val segment = File(root, "segment_1_12345.wav").apply { writeText("generated") }
        val unrelated = File(root, "keep.wav").apply { writeText("keep") }
        val outsideDirectory = Files.createTempDirectory("narration-outside").toFile()
        val outside = File(outsideDirectory, "segment_2_12345.wav").apply { writeText("outside") }
        try {
            NarrationChunkFileCleanup.delete(listOf(segment, unrelated, outside), root)
            assertTrue(!segment.exists())
            assertTrue(unrelated.exists())
            assertTrue(outside.exists())
        } finally {
            root.deleteRecursively()
            outsideDirectory.deleteRecursively()
        }
    }
}
