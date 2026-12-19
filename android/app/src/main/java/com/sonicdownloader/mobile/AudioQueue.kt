package com.sonicdownloader.mobile

internal data class AudioTrack(val id: String, val title: String)

internal object AudioQueue {
    private val suffix = Regex(""" \(\d+\)$""")
    private val extensions = setOf("mp3", "m4a", "opus", "ogg", "oga", "wav", "aac", "flac")

    fun isAudio(name: String) = name.replace(suffix, "").substringAfterLast('.', "").lowercase() in extensions

    // Only the fresh Downloads/Sonic query supplies playable IDs and titles.
    fun select(ids: List<String>, library: List<AudioTrack>, shuffle: Boolean): List<AudioTrack> {
        val audio = library.filter { isAudio(it.title) }.associateBy { it.id }
        val ordered = ids.distinct().mapNotNull { audio[it] }
        return if (shuffle) ordered.shuffled() else ordered
    }
}
