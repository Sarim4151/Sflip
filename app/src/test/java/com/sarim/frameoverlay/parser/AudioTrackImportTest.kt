package com.sarim.frameoverlay.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AudioTrackImportTest {
    @Test
    fun backgroundMusicIsRestrictedToItsDedicatedLane() {
        val item = AudioTrackImport(
            uri = "content://audio/music",
            displayName = "theme.mp3",
            kind = AudioTrackKind.BACKGROUND_MUSIC,
            trackIndex = 0,
            startFrame = 0
        )
        assertEquals(AudioTrackKind.BACKGROUND_MUSIC, item.kind)
        assertEquals(0, item.trackIndex)
        assertEquals("User-provided", item.source)
        assertEquals("Unverified", item.license)
    }

    @Test
    fun soundEffectsCanUseEachIndependentEffectLane() {
        (1..5).forEach { lane ->
            val item = AudioTrackImport(
                uri = "content://audio/effect/$lane",
                displayName = "effect-$lane.wav",
                kind = AudioTrackKind.SOUND_EFFECT,
                trackIndex = lane,
                startFrame = lane * 24
            )
            assertEquals(lane, item.trackIndex)
            assertEquals(lane * 24, item.startFrame)
        }
    }

    @Test
    fun rejectsBackgroundMusicOnAnEffectLane() {
        assertThrows(IllegalArgumentException::class.java) {
            AudioTrackImport("content://audio/music", "theme.mp3", AudioTrackKind.BACKGROUND_MUSIC, 1, 0)
        }
    }

    @Test
    fun rejectsSoundEffectsOutsideEffectLanes() {
        listOf(0, 6, -1).forEach { lane ->
            assertThrows(IllegalArgumentException::class.java) {
                AudioTrackImport("content://audio/effect", "effect.wav", AudioTrackKind.SOUND_EFFECT, lane, 0)
            }
        }
    }

    @Test
    fun rejectsBlankUrisNamesRightsAndNegativeStartFrames() {
        assertThrows(IllegalArgumentException::class.java) {
            AudioTrackImport("", "theme.mp3", AudioTrackKind.BACKGROUND_MUSIC, 0, 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            AudioTrackImport("content://audio/music", " ", AudioTrackKind.BACKGROUND_MUSIC, 0, 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            AudioTrackImport("content://audio/music", "theme.mp3", AudioTrackKind.BACKGROUND_MUSIC, 0, -1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            AudioTrackImport("content://audio/music", "theme.mp3", AudioTrackKind.BACKGROUND_MUSIC, 0, 0, source = " ")
        }
        assertThrows(IllegalArgumentException::class.java) {
            AudioTrackImport("content://audio/music", "theme.mp3", AudioTrackKind.BACKGROUND_MUSIC, 0, 0, license = " ")
        }
    }
}
