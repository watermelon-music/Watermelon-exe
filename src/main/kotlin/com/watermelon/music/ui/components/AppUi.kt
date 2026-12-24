package com.watermelon.music.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Icon
import androidx.compose.material.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.watermelon.music.data.LibraryEngine
import com.watermelon.music.data.audio.SongFiles
import com.watermelon.music.data.social.BlendEngine
import com.watermelon.music.data.social.Request
import com.watermelon.music.data.social.SocialEngine
import com.watermelon.music.data.social.friendly
import com.watermelon.music.domain.model.PlaylistSource
import com.watermelon.music.domain.model.Song
import com.watermelon.music.navigation.NavController
import com.watermelon.music.navigation.Screen
import com.watermelon.music.ui.listening.copyText
import com.watermelon.music.ui.player.PlayerViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Dialogs and messages any screen can open. */
object AppUi {
    var typing by mutableStateOf(false)
    /** Goes up when the name or photo changes, so the title bar loads it again. */
    var profileVersion by mutableStateOf(0)
    var menuFor by mutableStateOf<Song?>(null)
    var addToPlaylist by mutableStateOf<Song?>(null)
    var creating by mutableStateOf(false)
    var importing by mutableStateOf(false)
    var blending by mutableStateOf(false)
    var inboxOpen by mutableStateOf(false)
    var message by mutableStateOf<String?>(null)
        private set

    fun say(text: String) { message = text }
    fun quiet() { message = null }

    fun closeAll() { menuFor = null; addToPlaylist = null; creating = false; importing = false; blending = false; inboxOpen = false }
}

@Composable
fun AppOverlays(player: PlayerViewModel, nav: NavController) {
    val problem by LibraryEngine.problem.collectAsState()
    val fromPlayer by player.message.collectAsState()
    LaunchedEffect(problem) { problem?.let { AppUi.say(it); LibraryEngine.clearProblem() } }
    LaunchedEffect(fromPlayer) { fromPlayer?.let { AppUi.say(it); player.clearMessage() } }
    LaunchedEffect(nav.currentScreen.isAuth) { if (nav.currentScreen.isAuth) AppUi.closeAll() }

    AppUi.menuFor?.let { SongMenu(it, player, nav) }
    AppUi.addToPlaylist?.let { AddToPlaylist(it) }
    if (AppUi.creating) CreatePlaylist()
    if (AppUi.importing) ImportLink(nav)
    if (AppUi.blending) StartBlend()
    if (AppUi.inboxOpen) InboxSheet(nav)

    Box(Modifier.fillMaxSize().padding(bottom = 110.dp), Alignment.BottomCenter) {
        var shown by remember { mutableStateOf("") }
        val message = AppUi.message
        LaunchedEffect(message) { if (message != null) { shown = message; delay(4500); AppUi.quiet() } }
        AnimatedVisibility(message != null, enter = fadeIn() + slideInVertically { it / 2 }, exit = fadeOut() + slideOutVertically { it / 2 }) {
            Text(
                shown, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.widthIn(max = 560.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFF2B2B2B))
                    .clickable { AppUi.quiet() }.padding(horizontal = 20.dp, vertical = 13.dp)
            )
        }
    }
}

@Composable
private fun MenuRow(icon: ImageVector, text: String, tint: Color = Color.White, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Text(text, color = Color.White, fontSize = 15.sp)
    }
}

@Composable
private fun SongMenu(song: Song, player: PlayerViewModel, nav: NavController) {
    val library by LibraryEngine.library.collectAsState()
    val downloads by SongFiles.downloads.collectAsState()
    val live = song.duration == "LIVE"
    val close = { AppUi.menuFor = null }
    fun act(block: () -> Unit) { close(); block() }

    Sheet(song.title.let { if (it.length > 60) it.take(60) + "…" else it }, close, 380.dp) {
        Text(song.artist, color = Colors.muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Column {
            MenuRow(Icons.Default.PlayArrow, "Play") { act { if (live) player.playRadio(song) else player.playSong(song) } }
            val liked = (library.likedSongs + library.likedRadios).any { it.id == song.id }
            MenuRow(if (liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder, if (liked) "Remove from favourites" else "Add to favourites", if (liked) Colors.red else Color.White) {
                act { if (live) LibraryEngine.toggleLikeRadio(song) else LibraryEngine.toggleLike(song) }
            }
            if (!live) {
                MenuRow(Icons.AutoMirrored.Filled.PlaylistAdd, "Add to a playlist") { act { AppUi.addToPlaylist = song } }
                MenuRow(Icons.Default.SkipNext, "Play next") { act { player.playAfterCurrent(song); AppUi.say("Plays next") } }
                MenuRow(Icons.AutoMirrored.Filled.QueueMusic, "Add to queue") { act { player.addToQueue(song); AppUi.say("Added to the queue") } }
                if (downloads.any { it.song.id == song.id }) {
                    MenuRow(Icons.Default.DownloadDone, "Remove download", Colors.green) { act { SongFiles.remove(song); AppUi.say("Download removed") } }
                } else {
                    MenuRow(Icons.Default.Download, "Download") { act { startDownload(song) } }
                }
                MenuRow(Icons.Default.Person, "Go to artist") { act { nav.navigate(Screen.Artist(song.artist)) } }
                if (Regex("[A-Za-z0-9_-]{11}").matches(song.id)) MenuRow(Icons.Default.Link, "Copy link") {
                    act { copyText("https://music.youtube.com/watch?v=${song.id}"); AppUi.say("Link copied") }
                }
            }
        }
    }
}

fun startDownload(song: Song) {
    AppUi.say("Downloading ${song.title}")
    SongFiles.download(song) { e -> AppUi.say(if (e == null) "${song.title} is downloaded" else "Not downloaded: ${friendly(e)}") }
}

@Composable
private fun AddToPlaylist(song: Song) {
    val library by LibraryEngine.library.collectAsState()
    var name by remember { mutableStateOf("") }
    val close = { AppUi.addToPlaylist = null }
    Sheet("Add to a playlist", close) {
        val open = library.playlists.filter { it.source != PlaylistSource.BLEND }
        if (open.isNotEmpty()) LazyColumn(Modifier.heightIn(max = 300.dp)) {
            items(open, key = { it.id }) { p ->
                val has = p.songs.any { it.id == song.id }
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(enabled = !has) {
                        LibraryEngine.addSongToPlaylist(p.id, song); close(); AppUi.say("Added to ${p.name}")
                    }.padding(8.dp), verticalAlignment = Alignment.CenterVertically
                ) {
                    Cover(p.coverUrl ?: p.songs.firstOrNull()?.thumbnail, 42.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(p.name, color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    if (has) Text("Already in it", color = Colors.muted, fontSize = 13.sp)
                }
            }
        }
        val create = {
            if (name.isNotBlank()) {
                if (!LibraryEngine.atLimit()) AppUi.say("Added to $name")
                LibraryEngine.createPlaylist(name, song)
                close()
            }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Field(name, { name = it }, "New playlist name", Modifier.weight(1f), create)
            ActionButton("Create", enabled = name.isNotBlank(), onClick = create)
        }
    }
}

@Composable
private fun CreatePlaylist() {
    var name by remember { mutableStateOf("") }
    val close = { AppUi.creating = false }
    val create = { if (name.isNotBlank()) { LibraryEngine.createPlaylist(name); close() } }
    Sheet("New playlist", close) {
        Text("${LibraryEngine.createdCount()} of ${PlaylistSource.CREATED_LIMIT} used. Imported playlists are unlimited.", color = Colors.muted, fontSize = 13.sp)
        Field(name, { name = it }, "Playlist name", onDone = create)
        Row(Modifier.fillMaxWidth(), Arrangement.End) { ActionButton("Create", enabled = name.isNotBlank(), onClick = create) }
    }
}

@Composable
private fun ImportLink(nav: NavController) {
    val scope = rememberCoroutineScope()
    var link by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val go: () -> Unit = {
        if (link.isNotBlank() && !busy) {
            busy = true; error = null
            scope.launch {
                SocialEngine.open(link).onSuccess {
                    AppUi.importing = false
                    AppUi.say(it.message)
                    nav.navigate(Screen.Playlist(it.playlistId))
                }.onFailure { error = friendly(it) }
                busy = false
            }
        }
    }
    Sheet("Add from a link", { if (!busy) AppUi.importing = false }) {
        Text(
            "Paste a playlist link from Spotify, YouTube, YouTube Music or JioSaavn, or a Watermelon link from a friend.",
            color = Colors.muted, fontSize = 14.sp, lineHeight = 20.sp
        )
        Field(link, { link = it; error = null }, "https://…", onDone = go)
        error?.let { Text(it, color = Colors.soft, fontSize = 13.sp) }
        Row(Modifier.fillMaxWidth(), Arrangement.End) { ActionButton(if (busy) "Adding…" else "Add", enabled = link.isNotBlank(), busy = busy, onClick = go) }
    }
}

/** Sends a request to a username; used for Blends and for sharing a playlist. */
@Composable
fun InviteByName(button: String, send: suspend (String) -> Result<Unit>) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    val go: () -> Unit = {
        if (name.isNotBlank() && !busy) {
            busy = true; note = null
            scope.launch {
                send(name).onSuccess { note = "Request sent to @${name.trim().removePrefix("@")}" to true; name = "" }
                    .onFailure { note = friendly(it) to false }
                busy = false
            }
        }
    }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Field(name, { name = it; note = null }, "Friend's username", Modifier.weight(1f), go)
        ActionButton(button, enabled = name.isNotBlank(), busy = busy, onClick = go)
    }
    note?.let { (text, ok) -> Text(text, color = if (ok) Colors.green else Colors.soft, fontSize = 13.sp) }
}

@Composable
private fun StartBlend() {
    val scope = rememberCoroutineScope()
    Sheet("Start a Blend", { AppUi.blending = false }) {
        Text(
            "One playlist from both of you. It uses the songs you like and play, and changes every week.",
            color = Colors.muted, fontSize = 14.sp, lineHeight = 20.sp
        )
        InviteByName("Send") { SocialEngine.inviteToBlend(it) }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Text("Or send your friend a link", color = Colors.muted, fontSize = 14.sp, modifier = Modifier.weight(1f))
            ActionButton("Copy link", icon = Icons.Default.Link, kind = Kind.QUIET) {
                scope.launch { BlendEngine.inviteLink()?.let { copyText(it); AppUi.say("Blend link copied") } }
            }
        }
    }
}

@Composable
private fun InboxSheet(nav: NavController) {
    val scope = rememberCoroutineScope()
    val box by SocialEngine.inbox.collectAsState()
    var busy by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { SocialEngine.refresh() }
    fun run(id: String, done: String?, block: suspend () -> Result<Unit>) {
        busy = id
        scope.launch { block().onSuccess { done?.let(AppUi::say) }.onFailure { AppUi.say(friendly(it)) }; busy = null }
    }
    Sheet("Notifications", { AppUi.inboxOpen = false }, 500.dp) {
        if (box.incoming.isEmpty() && box.outgoing.isEmpty() && box.notices.isEmpty()) {
            EmptyNote(Icons.Default.NotificationsNone, "You're all caught up", "Blend and playlist requests from friends show up here.")
            return@Sheet
        }
        LazyColumn(Modifier.heightIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(box.incoming, key = { it.id }) { r ->
                Person(r.other_avatar, r.name, if (r.isBlend) "wants to make a Blend with you" else "invites you to \"${r.playlist_name ?: "a playlist"}\"") {
                    ActionButton("Accept", busy = busy == r.id) {
                        run(r.id, if (r.isBlend) "Your Blend is ready in the Library" else "You joined the playlist") {
                            SocialEngine.respond(r, true).onSuccess { AppUi.inboxOpen = false; nav.navigate(Screen.Library) }
                        }
                    }
                    IconAction(Icons.Default.Close, "Decline") { run(r.id, null) { SocialEngine.respond(r, false) } }
                }
            }
            items(box.notices, key = { it.id }) { n ->
                Person(n.from_avatar, n.text.orEmpty(), null) { IconAction(Icons.Default.Close, "Dismiss") { run(n.id, null) { SocialEngine.clearNotices(listOf(n.id)) } } }
            }
            if (box.outgoing.isNotEmpty()) item { Text("Sent by you", color = Colors.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp)) }
            items(box.outgoing, key = { it.id }) { r: Request ->
                Person(r.other_avatar, r.name, if (r.isBlend) "Blend request, waiting" else "Invited to \"${r.playlist_name ?: "a playlist"}\", waiting") {
                    ActionButton("Cancel", kind = Kind.QUIET, busy = busy == r.id) { run(r.id, null) { SocialEngine.cancel(r) } }
                }
            }
        }
        if (box.notices.size > 1) Row(Modifier.fillMaxWidth(), Arrangement.End) {
            ActionButton("Clear all", kind = Kind.QUIET) { run("all", null) { SocialEngine.clearNotices(box.notices.map { it.id }) } }
        }
    }
}

@Composable
fun Person(photo: String?, name: String, detail: String?, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Colors.raised).padding(12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Cover(photo, 42.dp, CircleShape, Icons.Default.Person)
        Column(Modifier.weight(1f)) {
            Text(name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            if (detail != null) Text(detail, color = Colors.muted, fontSize = 13.sp)
        }
        trailing()
    }
}
