package com.sarim.frameoverlay.narration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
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
}
