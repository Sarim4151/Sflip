package com.sarim.frameoverlay.narration

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class NarrationFrameMapperTest {
    @Test
    fun mapsPcmSamplesToFrameBoundariesWithoutMillisecondRounding() {
        val result = NarrationFrameMapper.align(
            NarrationAudioTiming(48_000, 96_000, listOf(
                NarrationWordTiming("Hello", 0, 24_000, 0.98f),
                NarrationWordTiming("world.", 24_000, 96_000, 0.95f)
            )),
            24, 48
        )
        assertEquals(0, result.startFrame)
        assertEquals(48, result.endFrameExclusive)
        assertEquals(0, result.words[0].startFrame)
        assertEquals(12, result.words[0].endFrameExclusive)
        assertEquals(12, result.words[1].startFrame)
        assertEquals(48, result.words[1].endFrameExclusive)
    }

    @Test
    fun offsetsChunkIntoItsSceneFrameRange() {
        val result = NarrationFrameMapper.align(
            NarrationAudioTiming(24_000, 24_000, listOf(NarrationWordTiming("Action", 0, 24_000))),
            24, 72, offsetFrame = 24
        )
        assertEquals(24, result.startFrame)
        assertEquals(48, result.endFrameExclusive)
        assertEquals(24, result.words.single().startFrame)
        assertEquals(48, result.words.single().endFrameExclusive)
    }

    @Test
    fun roundsShortWordUpToAtLeastOneFrame() {
        val result = NarrationFrameMapper.align(
            NarrationAudioTiming(48_000, 100, listOf(NarrationWordTiming("A", 1, 20))),
            24, 1
        )
        assertEquals(0, result.words.single().startFrame)
        assertEquals(1, result.words.single().endFrameExclusive)
    }

    @Test
    fun rejectsOverlappingOrOutOfOrderWords() {
        assertThrows(IllegalArgumentException::class.java) {
            NarrationFrameMapper.align(
                NarrationAudioTiming(24_000, 24_000, listOf(
                    NarrationWordTiming("first", 0, 12_000),
                    NarrationWordTiming("second", 11_000, 20_000)
                )),
                24, 24
            )
        }
    }

    @Test
    fun rejectsWordsBeyondAudioDuration() {
        assertThrows(IllegalArgumentException::class.java) {
            NarrationFrameMapper.align(
                NarrationAudioTiming(24_000, 10_000, listOf(NarrationWordTiming("late", 9_000, 10_001))),
                24, 24
            )
        }
    }

    @Test
    fun rejectsChunkThatWouldOverflowAnimationInsteadOfSilentlyTruncating() {
        assertThrows(IllegalArgumentException::class.java) {
            NarrationFrameMapper.align(
                NarrationAudioTiming(24_000, 48_000, listOf(NarrationWordTiming("too long", 0, 48_000))),
                24, 24, offsetFrame = 1
            )
        }
    }

    @Test
    fun mapsModelWordSecondsToFramesAndExtendsTimelineForLongerNarration() {
        val result = alignModelWordTimingsToFrames(
            wordTimings = listOf(
                EstimatedNarrationWordTiming("Hello", 0, 5, 0.25f, 0.5f),
                EstimatedNarrationWordTiming("world", 6, 11, 1.0f, 1.5f)
            ),
            sampleRateHz = 24_000,
            sampleCount = 48_000,
            animationFps = 24,
            animationFrameCount = 24
        )
        assertEquals(0, result.startFrame)
        assertEquals(48, result.endFrameExclusive)
        assertEquals(6, result.words[0].startFrame)
        assertEquals(12, result.words[0].endFrameExclusive)
        assertEquals(24, result.words[1].startFrame)
        assertEquals(36, result.words[1].endFrameExclusive)
    }

    @Test
    fun rejectsModelWordTimestampOutsideGeneratedAudio() {
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            alignModelWordTimingsToFrames(
                wordTimings = listOf(EstimatedNarrationWordTiming("late", 0, 4, 0.9f, 1.1f)),
                sampleRateHz = 24_000,
                sampleCount = 24_000,
                animationFps = 24,
                animationFrameCount = 24
            )
        }
    }

}
