package com.watermelon.music.data

import com.watermelon.music.data.cloud.CloudLibrary
import com.watermelon.music.data.cloud.PendingLikes
import com.watermelon.music.data.listening.ListeningTracker
import com.watermelon.music.data.social.BlendEngine
import com.watermelon.music.data.social.SocialEngine
import com.watermelon.music.domain.model.PlaylistSource
import com.watermelon.music.domain.model.Song
import io.github.jan.supabase.gotrue.SessionStatus
import io.github.jan.supabase.gotrue.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

@Serializable
data class Playlist(
    val id: String, val name: String, val songs: List<Song> = emptyList(),
    val description: String? = null, val coverUrl: String? = null,
    val source: PlaylistSource = PlaylistSource.CREATED, val sourceUrl: String? = null,
    /** Friends with the invite can add and remove songs. */
    val isCollaborative: Boolean = false,
    /** Invite code; only the owner has it. */
    val collabCode: String? = null,
    /** A friend's playlist this user collaborates on. */
    val isSharedWithMe: Boolean = false
)

@Serializable
data class LibraryData(
    val likedSongs: List<Song> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val likedRadios: List<Song> = emptyList(),
    val likedBroadcasts: List<Song> = emptyList(),
    val pending: PendingLikes = PendingLikes()
)

/** The signed-in user's id, or null when signed out. Quiet while a login is only being refreshed. */
fun signedInUser(): Flow<String?> = SupabaseModule.client.auth.sessionStatus
    .filter { it is SessionStatus.Authenticated || it is SessionStatus.NotAuthenticated }
    .map { (it as? SessionStatus.Authenticated)?.let { s -> s.session.user?.id ?: SupabaseModule.client.auth.currentUserOrNull()?.id } }
    .distinctUntilChanged()

/**
 * The user's library. A copy is kept on this PC per account; Cloudflare holds the shared one that
 * the phone uses too. When the server can't be reached, the copy here stays as it is.
 */
object LibraryEngine {
    private const val LIMIT = "You can create up to ${PlaylistSource.CREATED_LIMIT} playlists (Blends count too). Imported playlists are unlimited."
    private const val EVERY = 15 * 60 * 1000L
    private const val MIN_GAP = 20_000L
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }
    private val authRepo = AuthRepository()
    private val cloud = CloudLibrary()
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val syncing = Mutex()
    @Volatile private var owner: String? = null
    @Volatile private var lastSync = 0L

    private val _library = MutableStateFlow(LibraryData())
    val library: StateFlow<LibraryData> = _library.asStateFlow()

    /** Why the last playlist change wasn't saved, in words for the user; null when all is well. */
    private val _problem = MutableStateFlow<String?>(null)
    val problem: StateFlow<String?> = _problem.asStateFlow()

    init {
        scope.launch {
            signedInUser().collectLatest { uid ->
                switchTo(uid)
                SocialEngine.clear()
                if (uid != null) while (true) { sync(); SocialEngine.refresh(); BlendEngine.sync(); delay(EVERY) }
            }
        }
    }

    @Synchronized private fun switchTo(uid: String?) {
        owner = null
        _library.value = if (uid == null) LibraryData() else load(uid)
        owner = uid
    }

    /** Loads everything from the server and waits for it. */
    suspend fun sync() = syncing.withLock {
        val uid = owner ?: return@withLock
        lastSync = System.currentTimeMillis()
        try {
            val sending = _library.value.pending
            val likes = cloud.syncLikes(sending, ListeningTracker.deviceId, AppVersion.NAME)
            val playlists = cloud.playlists()
            change(uid) { now ->
                val left = now.pending.minus(sending)
                now.copy(
                    likedSongs = left.applySongs(likes.songs), likedRadios = left.applyRadios(likes.radios),
                    playlists = playlists, likedBroadcasts = authRepo.fetchFavoriteBroadcasts(), pending = left
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            println("Library sync failed: ${e.message}")
        }
    }

    /** Sync now, unless it happened a few seconds ago. */
    fun syncWithCloud() {
        if (System.currentTimeMillis() - lastSync > MIN_GAP) scope.launch { sync() }
    }

    fun isSongLiked(songId: String): Boolean = _library.value.let { l ->
        (l.likedSongs + l.likedRadios + l.likedBroadcasts).any { it.id == songId }
    }

    private fun same(a: Song, b: Song) = a.id == b.id || (!a.streamUrl.isNullOrEmpty() && a.streamUrl == b.streamUrl)

    fun toggleLike(song: Song) {
        change { l ->
            if (l.likedSongs.any { it.id == song.id })
                l.copy(likedSongs = l.likedSongs.filter { it.id != song.id }, pending = l.pending.unlike(song.id))
            else l.copy(likedSongs = listOf(song) + l.likedSongs, pending = l.pending.like(song))
        }
        scope.launch { sync() }
    }

    fun toggleLikeRadio(station: Song) {
        change { l ->
            val liked = l.likedRadios.filter { same(it, station) }
            if (liked.isNotEmpty()) l.copy(
                likedRadios = l.likedRadios - liked.toSet(),
                pending = liked.fold(l.pending) { p, s -> p.unlikeRadio(s.id) }
            ) else l.copy(likedRadios = listOf(station) + l.likedRadios, pending = l.pending.likeRadio(station))
        }
        scope.launch { sync() }
    }

    fun toggleLikeBroadcast(station: Song) {
        change { l ->
            val liked = l.likedBroadcasts.filter { same(it, station) }
            l.copy(likedBroadcasts = if (liked.isNotEmpty()) l.likedBroadcasts - liked.toSet() else l.likedBroadcasts + station)
        }
        authRepo.saveFavoriteBroadcasts(_library.value.likedBroadcasts)
    }

    /** Created playlists and Blends share one limit; imports and friends' playlists are unlimited. */
    fun createdCount() = _library.value.playlists.count { it.source.countsTowardLimit && !it.isSharedWithMe }
    fun atLimit() = createdCount() >= PlaylistSource.CREATED_LIMIT

    fun createPlaylist(name: String, firstSong: Song? = null) {
        if (atLimit()) { _problem.value = LIMIT; return }
        val made = Playlist(UUID.randomUUID().toString(), name.trim(), listOfNotNull(firstSong))
        playlists("The playlist wasn't created", { listOf(made) + it }) { cloud.create(made) }
    }

    /** Saves a complete playlist (an import or a Blend) and waits until the server has it. */
    suspend fun savePlaylist(made: Playlist) {
        cloud.create(made)
        change { it.copy(playlists = listOf(made) + it.playlists) }
        sync()
    }

    suspend fun replaceSongs(playlistId: String, songs: List<Song>) {
        cloud.replaceSongs(playlistId, songs)
        change { l -> l.copy(playlists = l.playlists.map { if (it.id == playlistId) it.copy(songs = songs) else it }) }
    }

    fun rename(playlistId: String, name: String, description: String?) = playlists("The name wasn't changed", { all ->
        all.map { if (it.id == playlistId) it.copy(name = name, description = description) else it }
    }) { cloud.edit(playlistId, name, description) }

    fun clearProblem() { _problem.value = null }

    fun addSongToPlaylist(playlistId: String, song: Song) = playlists("The song wasn't added", { all ->
        all.map { p -> if (p.id == playlistId && p.songs.none { it.id == song.id }) p.copy(songs = p.songs + song) else p }
    }) { cloud.addSong(playlistId, song) }

    fun deletePlaylist(playlistId: String) = playlists("The playlist wasn't deleted", { all ->
        all.filter { it.id != playlistId }
    }) { cloud.delete(playlistId) }

    fun removeSongFromPlaylist(playlistId: String, songId: String) = playlists("The song wasn't removed", { all ->
        all.map { p -> if (p.id == playlistId) p.copy(songs = p.songs.filter { it.id != songId }) else p }
    }) { cloud.removeSong(playlistId, songId) }

    /** Shows a playlist change at once and saves it on the server; a change that fails is taken back. */
    private fun playlists(whenItFails: String, edit: (List<Playlist>) -> List<Playlist>, save: suspend () -> Unit) {
        val uid = owner ?: return
        val before = _library.value.playlists
        change(uid) { it.copy(playlists = edit(it.playlists)) }
        scope.launch {
            // Same lock as a sync, so an older answer can't undo this change on screen.
            val failure = syncing.withLock { runCatching { save() }.exceptionOrNull() }
            _problem.value = failure?.let { "$whenItFails: ${it.message ?: "no connection"}" }
            if (failure != null) change(uid) { it.copy(playlists = before) }
            sync()
        }
    }

    /** [uid]: whose library the change is for; ignored if they signed out meanwhile. */
    @Synchronized private fun change(uid: String? = owner, edit: (LibraryData) -> LibraryData) {
        if (uid == null || uid != owner) return
        _library.value = edit(_library.value)
        runCatching { AppFiles.write(AppFiles.file("library-$uid.json"), json.encodeToString(_library.value)) }
            .onFailure { println("Library not saved: ${it.message}") }
    }

    private fun load(uid: String): LibraryData = runCatching {
        AppFiles.file("library-$uid.json").takeIf { it.exists() }?.let { json.decodeFromString<LibraryData>(it.readText()) }
    }.getOrNull() ?: LibraryData()
}
