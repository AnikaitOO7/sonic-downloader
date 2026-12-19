package com.sonicdownloader.mobile

import org.junit.Assert.*
import org.junit.Test

class AudioQueueTest {
    private val songs = listOf(AudioTrack("a", "North.MP3"), AudioTrack("b", "East.wav (2)"))
    private val library = songs + listOf(AudioTrack("c", "South.mp4"), AudioTrack("d", "West.mp3.exe"))

    @Test fun resolvesOnlyLibraryAudioInRequestedOrder() {
        val ids = listOf("missing", "b", "b", "c", "d", "a", "https://example.org/song.mp3")
        assertEquals(songs.reversed(), AudioQueue.select(ids, library, false))
    }

    @Test fun shuffleContainsEachRequestedTrackOnce() {
        val result = AudioQueue.select(listOf("b", "c", "a", "b"), library, true)
        assertEquals(songs.size, result.size)
        assertEquals(songs.toSet(), result.toSet())
    }

    @Test fun removedFilesDoNotFallBackToUnselectedTracks() {
        assertTrue(AudioQueue.select(listOf("gone"), library, true).isEmpty())
    }
}
