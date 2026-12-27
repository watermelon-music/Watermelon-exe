package com.watermelon.music.data.queue

import com.watermelon.music.data.cloud.CloudClient
import com.watermelon.music.data.social.attempt
import com.watermelon.music.domain.model.Song
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.decodeFromJsonElement
import java.util.concurrent.ConcurrentHashMap

/**
 * Songs that several other listeners play as well as this one, worked out by the cloud every
 * night. Empty while too few people share a song; suggestions work without it.
 */
object PlayedTogether {
    @Serializable
    private data class Row(val id: String, val title: String = "", val artist: String? = null, val cover_url: String? = null)

    private val VIDEO_ID = Regex("[A-Za-z0-9_-]{11}")
    /** Answers for this session: the lists change once a day. */
    private val known = ConcurrentHashMap<String, List<Song>>()

    suspend fun with(song: Song): List<Song> {
        if (!VIDEO_ID.matches(song.id)) return emptyList()
        known[song.id]?.let { return it }
        return withTimeoutOrNull(5_000) {
            attempt {
                val cloud = CloudClient.shared
                cloud.json.decodeFromJsonElement<List<Row>>(cloud.get("/v1/songs/${song.id}/together"))
                    .map { Song(it.id, it.title, it.artist.orEmpty(), it.cover_url?.ifBlank { null } ?: "https://i.ytimg.com/vi/${it.id}/hqdefault.jpg", "0:00") }
                    .also { known[song.id] = it }
            }.getOrNull()
        }.orEmpty()
    }
}
