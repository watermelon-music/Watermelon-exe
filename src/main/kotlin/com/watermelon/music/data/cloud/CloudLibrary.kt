package com.watermelon.music.data.cloud

import com.watermelon.music.data.Playlist
import com.watermelon.music.data.social.Person
import com.watermelon.music.domain.model.PlaylistSource
import com.watermelon.music.domain.model.Song
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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
        cloud.json.decodeFromJsonElement(ListSerializer(PlaylistRow.serializer()), cloud.get("/v1/playlists")).map { it.toPlaylist() }

    suspend fun create(p: Playlist) {
        cloud.post("/v1/playlists", buildJsonObject {
            put("id", p.id); put("name", p.name); put("source", p.source.key)
            p.description?.let { put("description", it) }
            p.coverUrl?.let { put("cover_url", it) }
            p.sourceUrl?.let { put("source_url", it) }
            if (p.songs.isNotEmpty()) put("songs", songsJson(p.songs))
        })
    }

    suspend fun edit(id: String, name: String, description: String?) {
        cloud.patch("/v1/playlists/${enc(id)}", buildJsonObject { put("name", name); put("description", description) })
    }

    /** The code that goes into a share link; made once, then always the same. */
    suspend fun shareCode(id: String): String =
        cloud.post("/v1/playlists/${enc(id)}/share", buildJsonObject {}).jsonObject.getValue("share_code").jsonPrimitive.content

    /** Turns inviting friends on or off; the answer is the invite code while it is on. */
    suspend fun setCollaborative(id: String, on: Boolean): String? =
        cloud.post("/v1/playlists/${enc(id)}/collaborative", buildJsonObject { put("enabled", on) })
            .jsonObject["collab_code"]?.jsonPrimitive?.contentOrNull

    suspend fun join(id: String, code: String) {
        cloud.post("/v1/playlists/join", buildJsonObject { put("playlist_id", id); put("code", code) })
    }

    suspend fun copyShared(id: String, code: String?): Playlist = cloud.json.decodeFromJsonElement(
        PlaylistRow.serializer(),
        cloud.post("/v1/playlists/copy", buildJsonObject { put("playlist_id", id); put("share_code", code.orEmpty()) })
    ).toPlaylist()

    suspend fun replaceSongs(id: String, songs: List<Song>) {
        cloud.put("/v1/playlists/${enc(id)}/songs", buildJsonObject { put("songs", songsJson(songs)) })
    }

    suspend fun members(id: String): List<Member> {
        val reply = cloud.json.decodeFromJsonElement(MembersReply.serializer(), cloud.get("/v1/playlists/${enc(id)}/members"))
        return reply.people.map { Member(it.id, it.name, it.avatar_url, it.id == reply.owner_id) }.sortedByDescending { it.isOwner }
    }

    data class Member(val id: String, val name: String, val avatarUrl: String?, val isOwner: Boolean)

    suspend fun delete(id: String) { cloud.delete("/v1/playlists/${enc(id)}") }

    suspend fun addSong(playlistId: String, song: Song) {
        cloud.post("/v1/playlists/${enc(playlistId)}/songs", buildJsonObject { put("songs", songsJson(listOf(song))) })
    }

    suspend fun removeSong(playlistId: String, songId: String) {
        cloud.delete("/v1/playlists/${enc(playlistId)}/songs/${enc(songId)}")
    }

    private fun songsJson(songs: List<Song>) = buildJsonArray { songs.forEach { add(songJson(it)) } }

    private fun songJson(s: Song) = buildJsonObject {
        put("song_id", s.id); put("title", s.title); put("artist", s.artist)
        if (s.thumbnail.isNotBlank()) put("cover_url", s.thumbnail)
        // The phone plays from this address, so a song added here must carry one.
        val url = s.streamUrl?.takeIf { it.isNotBlank() } ?: if (VIDEO_ID.matches(s.id)) "https://www.youtube.com/watch?v=${s.id}" else null
        url?.let { put("audio_url", it) }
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
    private data class PlaylistRow(
        val id: String, val name: String = "", val songs: List<SongRow> = emptyList(), val description: String? = null,
        val cover_url: String? = null, val source: String? = null, val source_url: String? = null,
        val is_collaborative: Boolean = false, val collab_code: String? = null, val shared_with_me: Boolean = false
    ) {
        fun toPlaylist() = Playlist(
            id, name, songs.sortedBy { it.position }.map { it.toSong() }, description, cover_url,
            PlaylistSource.resolve(source, description), source_url, is_collaborative, collab_code, shared_with_me
        )
    }

    @Serializable
    private data class MembersReply(val owner_id: String, val people: List<Person> = emptyList())

    private companion object { val VIDEO_ID = Regex("[A-Za-z0-9_-]{11}") }
}
