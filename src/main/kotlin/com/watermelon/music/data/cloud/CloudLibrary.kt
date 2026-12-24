package com.watermelon.music.data.cloud

import com.watermelon.music.data.Playlist
import com.watermelon.music.domain.model.Song
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.net.URLEncoder

/** Likes changed on this PC that the server hasn't confirmed yet. */
@Serializable
data class PendingLikes(
    val songsAdded: List<Song> = emptyList(),
    val songsRemoved: Set<String> = emptySet(),
    val radiosAdded: List<Song> = emptyList(),
    val radiosRemoved: Set<String> = emptySet()
) {
    fun like(s: Song) = copy(songsAdded = songsAdded.filter { it.id != s.id } + s, songsRemoved = songsRemoved - s.id)
    fun unlike(id: String) = copy(songsAdded = songsAdded.filter { it.id != id }, songsRemoved = songsRemoved + id)
    fun likeRadio(s: Song) = copy(radiosAdded = radiosAdded.filter { it.id != s.id } + s, radiosRemoved = radiosRemoved - s.id)
    fun unlikeRadio(id: String) = copy(radiosAdded = radiosAdded.filter { it.id != id }, radiosRemoved = radiosRemoved + id)

    /** What is left after [sent] reached the server; changes made meanwhile stay. */
    fun minus(sent: PendingLikes) = PendingLikes(
        songsAdded - sent.songsAdded.toSet(), songsRemoved - sent.songsRemoved,
        radiosAdded - sent.radiosAdded.toSet(), radiosRemoved - sent.radiosRemoved
    )

    fun applySongs(server: List<Song>) =
        songsAdded.reversed().filter { a -> server.none { it.id == a.id } } + server.filter { it.id !in songsRemoved }

    fun applyRadios(server: List<Song>) =
        radiosAdded.reversed().filter { a -> server.none { it.id == a.id } } + server.filter { it.id !in radiosRemoved }
}

/** Liked songs, radio favourites and playlists on Cloudflare. */
class CloudLibrary(private val cloud: CloudClient = CloudClient.shared) {

    data class Likes(val songs: List<Song>, val radios: List<Song>)

    /** Sends only what changed here; the answer is the full list from all the user's devices. */
    suspend fun syncLikes(changes: PendingLikes, deviceId: String, version: String): Likes {
        val body = buildJsonObject {
            put("favorites", buildJsonArray { changes.songsAdded.forEach { add(songJson(it)) } })
            put("removed_favorites", buildJsonArray { changes.songsRemoved.forEach { add(JsonPrimitive(it)) } })
            put("radio_favorites", buildJsonArray {
                changes.radiosAdded.forEach { r ->
                    add(buildJsonObject {
                        put("station_uuid", r.id); put("name", r.title); put("country", r.artist)
                        r.streamUrl?.let { put("url", it) }
                        if (r.thumbnail.isNotBlank()) put("favicon", r.thumbnail)
                    })
                }
            })
            put("removed_radio", buildJsonArray { changes.radiosRemoved.forEach { add(JsonPrimitive(it)) } })
            // No "downloads": that list belongs to the phone, and leaving it out keeps it untouched.
            put("device", buildJsonObject { put("device_id", deviceId); put("model", "Windows PC"); put("app_version", version) })
        }
        val reply = cloud.json.decodeFromJsonElement(LikesReply.serializer(), cloud.post("/v1/library/sync", body))
        return Likes(
            reply.favorites.map { it.toSong() },
            reply.radio_favorites.map { Song(it.station_uuid, it.name.orEmpty(), it.country.orEmpty(), it.favicon.orEmpty(), "LIVE", it.url) }
        )
    }

    /** The first call for an account moves its Supabase playlists over (done by the server). */
    suspend fun playlists(): List<Playlist> =
        cloud.json.decodeFromJsonElement(ListSerializer(PlaylistRow.serializer()), cloud.get("/v1/playlists")).map { p ->
            Playlist(p.id, p.name, p.songs.sortedBy { it.position }.map { it.toSong() })
        }

    suspend fun create(id: String, name: String) {
        cloud.post("/v1/playlists", buildJsonObject { put("id", id); put("name", name) })
    }

    suspend fun delete(id: String) { cloud.delete("/v1/playlists/${enc(id)}") }

    suspend fun addSong(playlistId: String, song: Song) {
        cloud.post("/v1/playlists/${enc(playlistId)}/songs", buildJsonObject { put("songs", buildJsonArray { add(songJson(song)) }) })
    }

    suspend fun removeSong(playlistId: String, songId: String) {
        cloud.delete("/v1/playlists/${enc(playlistId)}/songs/${enc(songId)}")
    }

    private fun songJson(s: Song) = buildJsonObject {
        put("song_id", s.id); put("title", s.title); put("artist", s.artist)
        if (s.thumbnail.isNotBlank()) put("cover_url", s.thumbnail)
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    @Serializable
    private data class SongRow(
        val song_id: String, val title: String = "", val artist: String? = null, val cover_url: String? = null,
        val audio_url: String? = null, val position: Int = 0
    ) {
        fun toSong() = Song(song_id, title, artist.orEmpty(), cover_url.orEmpty(), "0:00", audio_url)
    }

    @Serializable
    private data class RadioRow(
        val station_uuid: String, val name: String? = null, val url: String? = null,
        val favicon: String? = null, val country: String? = null
    )

    @Serializable
    private data class LikesReply(val favorites: List<SongRow> = emptyList(), val radio_favorites: List<RadioRow> = emptyList())

    @Serializable
    private data class PlaylistRow(val id: String, val name: String = "", val songs: List<SongRow> = emptyList())
}
