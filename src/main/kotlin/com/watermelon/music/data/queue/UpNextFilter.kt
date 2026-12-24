package com.watermelon.music.data.queue

import com.watermelon.music.domain.model.Song

/**
 * Keeps YouTube's "Up next" like YouTube Music / Spotify radio: different songs, not the same
 * song again as a remix, slowed/reverb, lo-fi, cover, karaoke… and not long mixes or shorts.
 */
object UpNextFilter {
    private val variantWords = listOf(
        "remix", "slowed", "reverb", "sped up", "speed up", "lofi", "lo-fi", "lo fi", "8d", "nightcore",
        "cover", "karaoke", "instrumental", "mashup", "reprise", "bass boosted", "ringtone", "status",
        "whatsapp", "jukebox", "nonstop", "non-stop", "unplugged", "female version", "male version"
    )

    fun filter(current: Song, candidates: List<Song>, max: Int = 20): List<Song> {
        val currentCore = core(current.title)
        val currentLower = current.title.lowercase()
        val seenCores = mutableSetOf(currentCore)
        val perArtist = mutableMapOf<String, Int>()
        return candidates.asSequence()
            .filter { it.id != current.id }
            .filter { it.durationMs == 0L || it.durationMs in 60_000L..600_000L } // songs, not shorts or hour-long mixes
            .filter { com.watermelon.music.domain.importer.MusicFilter.isMusic(it.title, it.durationMs) } // no podcasts, trailers, vlogs…
            .filter { c -> variantWords.none { w -> w in c.title.lowercase() && w !in currentLower } }
            .filter { c -> core(c.title).let { it.isNotEmpty() && seenCores.add(it) } } // drops other versions of this song
            .filter { c -> (perArtist.merge(c.artist.lowercase(), 1, Int::plus) ?: 1) <= 2 }
            .take(max)
            .toList()
    }

    /** "Tum Hi Ho (Lyrics) | Aashiqui 2 - Arijit Singh" -> "tum hi ho" */
    private fun core(title: String): String =
        title.lowercase()
            .substringBefore('|')
            .replace(Regex("[(\\[][^)\\]]*[)\\]]"), "")
            .split(" - ", " – ").first()
            .replace(Regex("\\s+(ft|feat)\\.?\\s.*$"), "")
            .replace(Regex("[^\\p{L}\\p{N} ]"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
}
