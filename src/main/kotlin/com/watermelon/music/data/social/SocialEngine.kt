package com.watermelon.music.data.social

import com.watermelon.music.data.LibraryEngine
import com.watermelon.music.data.Playlist
import com.watermelon.music.data.cloud.CloudClient
import com.watermelon.music.data.cloud.CloudLibrary
import com.watermelon.music.data.cloud.CloudSignedOutException
import com.watermelon.music.data.cloud.CloudHttpException
import com.watermelon.music.data.importer.PlaylistLinkImporter
import com.watermelon.music.domain.importer.PlaylistLinks
import com.watermelon.music.domain.importer.Usernames
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID

/** A person's public name and photo. */
@Serializable
data class Person(val id: String, val username: String? = null, val display_name: String? = null, val avatar_url: String? = null) {
    val name get() = display_name?.takeIf { it.isNotBlank() } ?: username?.takeIf { it.isNotBlank() } ?: "Friend"
}

/** A waiting Blend or playlist invitation, to this user or from them. */
@Serializable
data class Request(
    val id: String, val kind: String, val other_user: String, val other_name: String? = null, val other_username: String? = null,
    val other_avatar: String? = null, val playlist_id: String? = null, val playlist_name: String? = null
) {
    val name get() = other_name?.takeIf { it.isNotBlank() } ?: other_username?.let { "@$it" } ?: "A friend"
    val isBlend get() = kind == "blend"
}

/** Something a friend did that concerns this user. */
@Serializable
data class Notice(
    val id: String, val kind: String, val from_name: String? = null, val from_avatar: String? = null, val playlist_name: String? = null
) {
    val text: String? get() {
        val who = from_name ?: "Someone"
        val list = playlist_name ?: "a playlist"
        return when (kind) {
            "blend_deleted" -> "$who deleted your Blend"
            "collab_left" -> "$who left \"$list\""
            "collab_deleted" -> "$who deleted \"$list\""
            else -> null
        }
    }
}

@Serializable
data class Inbox(val incoming: List<Request> = emptyList(), val outgoing: List<Request> = emptyList(), val notices: List<Notice> = emptyList()) {
    val waiting get() = incoming.size + notices.size
}

/** What the user is told when something goes wrong. */
fun friendly(e: Throwable): String = when (e) {
    is CloudHttpException, is IllegalStateException, is IllegalArgumentException -> e.message ?: "Something went wrong. Try again."
    is java.io.IOException -> "No connection. Check your internet and try again."
    else -> "Something went wrong. Try again."
}

/** Runs [block]; a cancelled screen stays cancelled instead of showing an error. */
suspend fun <T> attempt(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    println("Failed: ${e.message}")
    Result.failure(e)
}

/** Requests, notices, shared playlists and imports. */
object SocialEngine {
    const val SHARE_ROOT = "https://watermelon-api-oxx2.onrender.com"
    private val cloud = CloudClient.shared
    private val library = CloudLibrary()
    private val importer = PlaylistLinkImporter()

    private val _inbox = MutableStateFlow(Inbox())
    val inbox: StateFlow<Inbox> = _inbox.asStateFlow()

    suspend fun refresh() {
        attempt { cloud.json.decodeFromJsonElement(Inbox.serializer(), cloud.get("/v1/inbox")) }
            .onSuccess { box -> _inbox.value = box.copy(notices = box.notices.filter { it.text != null }) }
            .onFailure { if (it is CloudSignedOutException) clear() }
    }

    fun clear() { _inbox.value = Inbox() }

    private fun username(text: String): String {
        if (!Usernames.looksLikeUsername(text)) throw IllegalStateException("Type your friend's username")
        return Usernames.clean(text)
    }

    suspend fun inviteToBlend(friend: String) = attempt {
        cloud.post("/v1/requests/blend", buildJsonObject { put("username", username(friend)) })
        refresh()
    }

    suspend fun inviteToPlaylist(playlistId: String, friend: String) = attempt {
        cloud.post("/v1/requests/collab", buildJsonObject { put("playlist_id", playlistId); put("username", username(friend)) })
        refresh()
        LibraryEngine.sync()
    }

    /** Answers a request; accepting a Blend also makes this user's copy of it. */
    suspend fun respond(request: Request, accept: Boolean) = attempt {
        if (accept && request.isBlend) BlendEngine.checkCanCreate()
        cloud.post("/v1/requests/${request.id}/respond", buildJsonObject { put("accept", accept) })
        _inbox.value = _inbox.value.let { b -> b.copy(incoming = b.incoming.filter { it.id != request.id }) }
        if (accept && request.isBlend) BlendEngine.create(request.other_user).getOrThrow()
        else if (accept) LibraryEngine.sync()
        Unit
    }

    suspend fun cancel(request: Request) = attempt { cloud.delete("/v1/requests/${request.id}"); refresh() }

    suspend fun clearNotices(ids: List<String>) = attempt {
        if (ids.isNotEmpty()) {
            cloud.post("/v1/notices/clear", buildJsonObject { put("ids", buildJsonArray { ids.forEach { add(JsonPrimitive(it)) } }) })
            _inbox.value = _inbox.value.let { b -> b.copy(notices = b.notices.filter { it.id !in ids }) }
        }
    }

    suspend fun shareLink(playlistId: String) = attempt { "$SHARE_ROOT/playlist/$playlistId?c=${library.shareCode(playlistId)}" }

    /** Turns friends' editing on or off. The answer is the invite link while it is on. */
    suspend fun setCollaborative(playlistId: String, on: Boolean) = attempt {
        val code = library.setCollaborative(playlistId, on)
        LibraryEngine.sync()
        code?.let { inviteLink(playlistId, it) }
    }

    fun inviteLink(playlistId: String, code: String) = "$SHARE_ROOT/playlist/$playlistId?c=$code&collab=1"

    suspend fun members(playlistId: String) = attempt { library.members(playlistId) }

    /** Opens any supported link: a friend's playlist, an invite, a Blend, or a playlist from another service. */
    suspend fun open(link: String): Result<Opened> = attempt {
        val text = link.trim()
        val invite = PlaylistLinks.collabInvite(text)
        val shared = PlaylistLinks.sharedPlaylist(text)
        when {
            invite != null -> {
                library.join(invite.first, invite.second)
                LibraryEngine.sync()
                Opened(invite.first, "You joined the playlist")
            }
            shared != null -> {
                val p = library.copyShared(shared.first, shared.second)
                LibraryEngine.sync()
                Opened(p.id, "\"${p.name}\" was added to your library")
            }
            "/blend/" in text -> {
                val friend = PlaylistLinks.blendPartnerId(text) ?: throw IllegalStateException("This Blend link isn't complete")
                Opened(BlendEngine.create(friend).getOrThrow(), "Your Blend is ready")
            }
            else -> import(text)
        }
    }

    private suspend fun import(text: String): Opened {
        val found = PlaylistLinks.findSupportedLink(text)
            ?: throw IllegalStateException("Paste a YouTube, YouTube Music, Spotify, JioSaavn or Watermelon link")
        val read = importer.import(found).getOrThrow()
        if (read.songs.isEmpty()) throw IllegalStateException("No songs found in this playlist")
        val made = Playlist(UUID.randomUUID().toString(), read.name, read.songs, read.description, read.coverUrl, read.source, read.sourceUrl)
        LibraryEngine.savePlaylist(made)
        val left = if (read.skippedNonMusic > 0) ". ${read.skippedNonMusic} left out because they aren't songs" else ""
        return Opened(made.id, "${read.songs.size} songs imported$left")
    }

    data class Opened(val playlistId: String, val message: String)
}
