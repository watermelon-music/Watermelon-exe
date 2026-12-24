package com.watermelon.music.data.social

import com.watermelon.music.data.AuthRepository
import com.watermelon.music.data.LibraryEngine
import com.watermelon.music.data.Playlist
import com.watermelon.music.data.cloud.CloudClient
import com.watermelon.music.domain.blend.BlendMixer
import com.watermelon.music.domain.model.BlendInfo
import com.watermelon.music.domain.model.BlendTasteSong
import com.watermelon.music.domain.model.PlaylistSource
import com.watermelon.music.domain.model.Song
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.time.Duration
import java.time.Instant
import java.util.UUID

/**
 * Blends, with the phone app's rules: each member keeps their own copy, mixed from both people's
 * tastes and rebuilt weekly. Tastes are shared only while the user is in a Blend.
 */
object BlendEngine {
    private const val HISTORY_DAYS = 90L
    private const val TASTE_HOURS = 24L
    private val cloud = CloudClient.shared
    private val auth = AuthRepository()
    private val mutex = Mutex()

    /** Whose taste was shared from this PC, and when. */
    @Volatile private var shared: Pair<String, Instant>? = null
    /** The user whose taste was taken back because they are in no Blend. */
    @Volatile private var withdrawn: String? = null

    @Serializable
    private data class Row(
        val id: String, val user_a: String, val user_b: String, val playlist_a: String? = null, val playlist_b: String? = null,
        val refreshed_a: String? = null, val refreshed_b: String? = null, val deleted_at: String? = null
    ) {
        fun partnerOf(me: String) = if (user_a == me) user_b else user_a
        fun copyOf(me: String) = if (user_a == me) playlist_a else playlist_b
        fun refreshedAt(me: String) = (if (user_a == me) refreshed_a else refreshed_b)
            ?.let { runCatching { java.time.OffsetDateTime.parse(it).toInstant() }.getOrNull() }
    }

    @Serializable
    private data class TasteRow(
        val song_id: String, val title: String = "", val artist: String = "", val cover_url: String? = null,
        val audio_url: String? = null, val weight: Int = 1
    )

    @Serializable
    private data class PlayRow(val song_id: String, val title: String = "", val artist: String? = null, val cover_url: String? = null)

    fun checkCanCreate() {
        if (LibraryEngine.atLimit()) throw IllegalStateException(
            "You can have up to ${PlaylistSource.CREATED_LIMIT} playlists and Blends. Delete one first."
        )
    }

    suspend fun inviteLink(): String? = auth.getCurrentUserId()?.let { "${SocialEngine.SHARE_ROOT}/blend/$it" }

    /** Starts (or opens) the Blend with [partnerId]; the answer is the id of this user's copy. */
    suspend fun create(partnerId: String): Result<String> = mutex.withLock {
        attempt {
            val me = auth.getCurrentUserId() ?: throw IllegalStateException("Sign in to create a Blend")
            if (partnerId == me) throw IllegalArgumentException("You can't Blend with yourself. Send the link to a friend.")
            val partner = person(partnerId) ?: throw IllegalStateException("No Watermelon user found for that Blend")
            LibraryEngine.sync()
            val existing = blends().firstOrNull { it.deleted_at == null && it.partnerOf(me) == partnerId }
            val copy = existing?.copyOf(me)?.takeIf { it in owned() }
            if (copy != null) copy else {
                checkCanCreate()
                // Checked before anything is saved, so a failure doesn't leave a half-made Blend.
                val mine = myTaste()
                if (mine.isEmpty()) throw IllegalStateException(TOO_LITTLE)
                val blend = existing ?: cloud.json.decodeFromJsonElement(
                    Row.serializer(), cloud.post("/v1/blends", buildJsonObject { put("partner_id", partnerId) })
                )
                share(me, mine)
                build(blend, me, mine, tasteOf(partnerId), partner)
            }
        }
    }

    /** Makes missing copies, rebuilds week-old ones and removes Blends the friend deleted. */
    suspend fun sync(force: Boolean = false): Result<Unit> = mutex.withLock {
        attempt { auth.getCurrentUserId()?.let { syncFor(it, force) } ?: Unit }
    }

    private suspend fun syncFor(me: String, force: Boolean) {
        val all = blends()
        for (b in all.filter { it.deleted_at != null }) {
            val copy = b.copyOf(me) ?: continue
            cloud.delete("/v1/playlists/$copy")
            setCopy(b, null)
            LibraryEngine.sync()
        }
        val live = all.filter { it.deleted_at == null }
        if (live.isEmpty()) {
            // In no Blend: stop sharing this user's taste.
            if (all.isNotEmpty() && withdrawn != me) { cloud.delete("/v1/taste"); withdrawn = me; shared = null }
            return
        }
        val mine = myTaste()
        val last = shared?.takeIf { it.first == me }?.second
        if (mine.isNotEmpty() && (force || last == null || Duration.between(last, Instant.now()).toHours() >= TASTE_HOURS)) share(me, mine)
        for (b in live) {
            val theirs = tasteOf(b.partnerOf(me))
            val copy = LibraryEngine.library.value.playlists.firstOrNull { it.id == b.copyOf(me) }
            if (copy == null) {
                // The list here may be out of date: ask the server before making a second copy.
                if (b.copyOf(me)?.let { exists(it) } == true || LibraryEngine.atLimit() || (mine.isEmpty() && theirs.isEmpty())) continue
                val partner = person(b.partnerOf(me)) ?: continue
                build(b, me, mine, theirs, partner)
                continue
            }
            val at = b.refreshedAt(me)
            val stale = at == null || Duration.between(at, Instant.now()).toDays() >= BlendInfo.REFRESH_DAYS
            val friendJoined = theirs.isNotEmpty() && !includes(copy.songs, theirs)
            if (!force && !stale && !friendJoined) continue
            val songs = BlendMixer.mix(mine, theirs)
            if (songs.isEmpty()) continue
            LibraryEngine.replaceSongs(copy.id, songs.map { it.toSong() })
            setCopy(b, copy.id)
        }
    }

    /** False only when the server says the playlist is gone; a failed connection throws. */
    private suspend fun exists(playlistId: String) = try {
        cloud.get("/v1/playlists/$playlistId")
        true
    } catch (e: com.watermelon.music.data.cloud.CloudHttpException) {
        if (e.code == 404) false else throw e
    }

    suspend fun info(playlistId: String): BlendInfo? = attempt {
        val me = auth.getCurrentUserId()
        val b = blends().firstOrNull { me != null && it.deleted_at == null && it.copyOf(me) == playlistId }
        if (me == null || b == null) null else {
            val people = people(listOf(me, b.partnerOf(me)))
            val mine = people.firstOrNull { it.id == me }
            val friend = people.firstOrNull { it.id == b.partnerOf(me) }
            val songs = LibraryEngine.library.value.playlists.firstOrNull { it.id == playlistId }?.songs.orEmpty()
            BlendInfo(
                b.id, playlistId, mine?.name ?: "You", mine?.avatar_url, b.partnerOf(me), friend?.name ?: "Friend", friend?.avatar_url,
                b.refreshedAt(me)?.toEpochMilli(), includes(songs, tasteOf(b.partnerOf(me)))
            )
        }
    }.getOrNull()

    /** Ends the Blend for both people; the friend gets a notice. */
    suspend fun delete(playlistId: String): Result<Unit> = mutex.withLock {
        attempt {
            val me = auth.getCurrentUserId() ?: throw IllegalStateException("Sign in first")
            val b = blends().firstOrNull { it.deleted_at == null && it.copyOf(me) == playlistId }
            if (b != null) cloud.post("/v1/blends/${b.id}/delete", buildJsonObject {}) else cloud.delete("/v1/playlists/$playlistId")
            LibraryEngine.sync()
        }
    }

    private suspend fun build(b: Row, me: String, mine: List<BlendTasteSong>, theirs: List<BlendTasteSong>, partner: Person): String {
        val songs = BlendMixer.mix(mine, theirs).map { it.toSong() }
        if (songs.isEmpty()) throw IllegalStateException(TOO_LITTLE)
        val made = Playlist(
            UUID.randomUUID().toString(), "${person(me)?.name ?: "You"} + ${partner.name}", songs, "Blend with ${partner.name}",
            songs.first().thumbnail, PlaylistSource.BLEND, "blend:${b.id}"
        )
        LibraryEngine.savePlaylist(made)
        setCopy(b, made.id)
        return made.id
    }

    private fun owned() = LibraryEngine.library.value.playlists.map { it.id }.toSet()

    internal fun includes(songs: List<Song>, theirs: List<BlendTasteSong>): Boolean {
        val ids = theirs.map { it.songId }.toSet()
        val keys = theirs.map { BlendMixer.key(it) }.toSet()
        return songs.any { it.id in ids || BlendMixer.key(it.toTaste()) in keys }
    }

    /** Likes and the last 90 days from all the user's devices, so this PC doesn't replace the phone's fuller picture. */
    private suspend fun myTaste(): List<BlendTasteSong> {
        val since = Instant.now().minus(Duration.ofDays(HISTORY_DAYS))
        val plays = cloud.json.decodeFromJsonElement(ListSerializer(PlayRow.serializer()), cloud.get("/v1/listen/recent?since=$since"))
        return BlendMixer.taste(
            LibraryEngine.library.value.likedSongs.map { it.toTaste() },
            plays.map { BlendTasteSong(it.song_id, it.title, it.artist.orEmpty(), it.cover_url, null, 0) }
        )
    }

    private suspend fun share(me: String, taste: List<BlendTasteSong>) {
        val rows = taste.map { TasteRow(it.songId, it.title, it.artist, it.coverUrl, it.audioUrl, it.weight) }
        cloud.put("/v1/taste", buildJsonObject { put("songs", cloud.json.encodeToJsonElement(ListSerializer(TasteRow.serializer()), rows)) })
        shared = me to Instant.now()
        withdrawn = null
    }

    private suspend fun tasteOf(user: String): List<BlendTasteSong> = attempt {
        cloud.json.decodeFromJsonElement(
            ListSerializer(TasteRow.serializer()), cloud.get("/v1/taste/$user").jsonObject["songs"] ?: JsonArray(emptyList())
        ).map { BlendTasteSong(it.song_id, it.title, it.artist, it.cover_url, it.audio_url, it.weight) }
    }.getOrDefault(emptyList())

    private suspend fun blends() = cloud.json.decodeFromJsonElement(ListSerializer(Row.serializer()), cloud.get("/v1/blends"))

    private suspend fun setCopy(b: Row, playlistId: String?) {
        cloud.patch("/v1/blends/${b.id}/my-copy", buildJsonObject { put("playlist_id", playlistId?.let { JsonPrimitive(it) } ?: JsonNull) })
    }

    private suspend fun person(id: String) = people(listOf(id)).firstOrNull()

    private suspend fun people(ids: List<String>): List<Person> = cloud.json.decodeFromJsonElement(
        ListSerializer(Person.serializer()),
        cloud.post("/v1/people", buildJsonObject { put("ids", buildJsonArray { ids.forEach { add(JsonPrimitive(it)) } }) })
    )

    private fun Song.toTaste() = BlendTasteSong(id, title, artist, thumbnail.ifBlank { null }, streamUrl, 0)
    private fun BlendTasteSong.toSong() = Song(songId, title, artist, coverUrl.orEmpty(), "0:00", audioUrl)

    private const val TOO_LITTLE = "Not enough listening yet. Play and like a few songs, then try again."
}
