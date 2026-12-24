package com.watermelon.music.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Icon
import androidx.compose.material.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.watermelon.music.data.LibraryEngine
import com.watermelon.music.data.Playlist
import com.watermelon.music.data.audio.SongFiles
import com.watermelon.music.data.cloud.CloudLibrary
import com.watermelon.music.data.social.BlendEngine
import com.watermelon.music.data.social.SocialEngine
import com.watermelon.music.data.social.attempt
import com.watermelon.music.data.social.friendly
import com.watermelon.music.domain.importer.MusicFilter
import com.watermelon.music.domain.model.BlendInfo
import com.watermelon.music.domain.model.PlaylistSource
import com.watermelon.music.domain.model.Song
import com.watermelon.music.navigation.NavController
import com.watermelon.music.navigation.Screen
import com.watermelon.music.ui.components.*
import com.watermelon.music.ui.listening.copyText
import com.watermelon.music.ui.player.PlayerViewModel
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant

@Composable
fun LibraryScreen(player: PlayerViewModel, nav: NavController) {
    val library by LibraryEngine.library.collectAsState()
    val downloads by SongFiles.downloads.collectAsState()
    var stations by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { LibraryEngine.syncWithCloud() }

    Column(Modifier.fillMaxSize().background(Colors.background).padding(start = 28.dp, end = 28.dp, top = 24.dp)) {
        ScreenTitle("Your Library") {
            ActionButton("New playlist", icon = Icons.Default.Add) { AppUi.creating = true }
            ActionButton("Blend", icon = Icons.Default.Group, kind = Kind.QUIET) { AppUi.blending = true }
            ActionButton("Add from link", icon = Icons.Default.Link, kind = Kind.QUIET) { AppUi.importing = true }
        }
        Row(Modifier.padding(bottom = 18.dp), Arrangement.spacedBy(10.dp)) {
            Chip("Music", !stations) { stations = false }
            Chip("Radio stations", stations) { stations = true }
        }
        if (stations) Stations(library.likedRadios, library.likedBroadcasts, player)
        else LazyVerticalGrid(
            GridCells.Adaptive(168.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 28.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp), verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            item { Tile("Liked songs", songs(library.likedSongs.size), { nav.navigate(Screen.LikedSongs) }) { Emblem(Icons.Default.Favorite, Colors.red, Color(0xFF7A0D22)) } }
            item { Tile("Downloads", songs(downloads.size), { nav.navigate(Screen.Downloads) }) { Emblem(Icons.Default.Download, Colors.green, Color(0xFF11492D)) } }
            items(library.playlists, key = { it.id }) { p ->
                Tile(p.name, listOf(origin(p), songs(p.songs.size)).filter { it.isNotEmpty() }.joinToString(" · "), { nav.navigate(Screen.Playlist(p.id)) }) { PlaylistCover(p) }
            }
        }
    }
}

private fun songs(n: Int) = if (n == 1) "1 song" else "$n songs"
private fun origin(p: Playlist) = when {
    p.isSharedWithMe -> "Shared with you"
    p.source == PlaylistSource.CREATED -> ""
    else -> p.source.label
}

@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text, color = if (selected) Color.White else Colors.muted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(CircleShape).background(if (selected) Colors.red else Colors.card).clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 9.dp)
    )
}

@Composable
private fun Tile(title: String, detail: String, onClick: () -> Unit, art: @Composable () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(8.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp))) { art() }
        Text(title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp))
        Text(detail, color = Colors.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Emblem(icon: androidx.compose.ui.graphics.vector.ImageVector, from: Color, to: Color) =
    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(from, to))), Alignment.Center) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.fillMaxSize(0.34f))
    }

/** The playlist's own picture, or its first songs' covers. */
@Composable
fun PlaylistCover(p: Playlist) {
    val covers = p.songs.map { it.thumbnail }.filter { it.isNotBlank() }.distinct().take(4)
    Box(Modifier.fillMaxSize().background(Colors.raised), Alignment.Center) {
        Icon(Icons.Default.LibraryMusic, null, tint = Colors.muted, modifier = Modifier.fillMaxSize(0.3f))
        if (covers.size < 4) (p.coverUrl ?: covers.firstOrNull())?.let { AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        else Column(Modifier.fillMaxSize()) {
            covers.chunked(2).forEach { pair ->
                Row(Modifier.weight(1f).fillMaxWidth()) { pair.forEach { AsyncImage(it, null, Modifier.weight(1f).fillMaxHeight(), contentScale = ContentScale.Crop) } }
            }
        }
    }
}

@Composable
private fun Stations(radios: List<Song>, broadcasts: List<Song>, player: PlayerViewModel) {
    val all = radios + broadcasts
    if (all.isEmpty()) { EmptyNote(Icons.Default.Radio, "No stations yet", "Tap the heart while a station plays to keep it here."); return }
    val current by player.currentSong.collectAsState()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 28.dp)) {
        items(all, key = { it.id }) { s ->
            val radio = radios.any { it.id == s.id }
            SongRow(s, playing = current?.id == s.id, trailing = {
                IconAction(Icons.Default.Favorite, "Remove", tint = Colors.red) { if (radio) LibraryEngine.toggleLikeRadio(s) else LibraryEngine.toggleLikeBroadcast(s) }
            }) { player.playRadio(s, all, isBroadcast = !radio) }
        }
    }
}

/** Title, buttons and songs: used by playlists, liked songs, downloads and mixes. */
@Composable
fun SongListPage(
    title: String, detail: String, songs: List<Song>, player: PlayerViewModel, art: @Composable () -> Unit,
    actions: @Composable RowScope.() -> Unit = {}, header: @Composable () -> Unit = {},
    onRemove: ((Song) -> Unit)? = null, empty: @Composable () -> Unit
) {
    val current by player.currentSong.collectAsState()
    LazyColumn(Modifier.fillMaxSize().background(Colors.background), contentPadding = PaddingValues(start = 28.dp, end = 28.dp, top = 24.dp, bottom = 28.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(bottom = 20.dp), Arrangement.spacedBy(24.dp), Alignment.Bottom) {
                Box(Modifier.size(190.dp).clip(RoundedCornerShape(18.dp))) { art() }
                Column(Modifier.weight(1f)) {
                    Text(title, color = Color.White, fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(detail, color = Colors.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp, bottom = 16.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (songs.isNotEmpty()) {
                            ActionButton("Play", icon = Icons.Default.PlayArrow) { player.playSong(songs.first(), songs) }
                            ActionButton("Shuffle", icon = Icons.Default.Shuffle, kind = Kind.QUIET) {
                                if (!player.isShuffle.value) player.toggleShuffle()
                                player.playSong(songs.random(), songs)
                            }
                        }
                        actions()
                    }
                }
            }
            header()
        }
        if (songs.isEmpty()) item { empty() }
        itemsIndexed(songs, key = { _, s -> s.id }) { i, s ->
            SongRow(s, number = i + 1, playing = current?.id == s.id, trailing = {
                if (onRemove != null) IconAction(Icons.Default.RemoveCircleOutline, "Remove") { onRemove(s) }
            }) { player.playSong(s, songs) }
        }
    }
}

@Composable
fun DownloadAll(songs: List<Song>) {
    val downloads by SongFiles.downloads.collectAsState()
    val working by SongFiles.working.collectAsState()
    if (songs.isEmpty()) return
    val saved = songs.count { s -> downloads.any { it.song.id == s.id } }
    val busy = songs.any { it.id in working }
    if (saved == songs.size) Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Default.DownloadDone, null, tint = Colors.green, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(6.dp))
        Text("Downloaded", color = Colors.green, fontSize = 14.sp)
    } else ActionButton(if (busy) "$saved of ${songs.size}" else "Download", icon = Icons.Default.Download, kind = Kind.QUIET, busy = busy) {
        SongFiles.downloadAll(songs) { ok, failed -> AppUi.say(if (failed == 0) "$ok songs downloaded" else "$ok songs downloaded, $failed didn't work. Try those again later.") }
    }
}

@Composable
fun LikedSongsScreen(player: PlayerViewModel) {
    val library by LibraryEngine.library.collectAsState()
    SongListPage(
        "Liked songs", songs(library.likedSongs.size), library.likedSongs, player,
        art = { Emblem(Icons.Default.Favorite, Colors.red, Color(0xFF7A0D22)) },
        actions = { DownloadAll(library.likedSongs) }, onRemove = { LibraryEngine.toggleLike(it) },
        empty = { EmptyNote(Icons.Default.FavoriteBorder, "No liked songs yet", "Tap the heart on a song to keep it here.") }
    )
}

@Composable
fun DownloadsScreen(player: PlayerViewModel) {
    val downloads by SongFiles.downloads.collectAsState()
    val working by SongFiles.working.collectAsState()
    val list = downloads.sortedByDescending { it.at }
    val size = "%.0f MB".format(list.sumOf { it.bytes } / 1_048_576.0)
    SongListPage(
        "Downloads", if (list.isEmpty()) "Play your music without internet" else "${songs(list.size)} · $size on this PC", list.map { it.song }, player,
        art = { Emblem(Icons.Default.Download, Colors.green, Color(0xFF11492D)) }, onRemove = { SongFiles.remove(it) },
        header = { if (working.isNotEmpty()) Text("Downloading ${songs(working.size)}…", color = Colors.green, fontSize = 14.sp, modifier = Modifier.padding(bottom = 12.dp)) },
        empty = { EmptyNote(Icons.Default.Download, "No downloads yet", "Choose Download in a song's menu, or on a playlist.") }
    )
}

@Composable
fun PlaylistScreen(id: String, player: PlayerViewModel, nav: NavController) {
    val library by LibraryEngine.library.collectAsState()
    val p = library.playlists.firstOrNull { it.id == id }
    if (p == null) {
        // Deleted, or still on its way from the server.
        LaunchedEffect(id) { LibraryEngine.sync(); if (LibraryEngine.library.value.playlists.none { it.id == id }) nav.navigate(Screen.Library) }
        Loading(); return
    }
    val scope = rememberCoroutineScope()
    var dialog by remember(id) { mutableStateOf<String?>(null) }
    var blend by remember(id) { mutableStateOf<BlendInfo?>(null) }
    val isBlend = p.source == PlaylistSource.BLEND
    LaunchedEffect(id, p.songs.size) { if (isBlend) blend = BlendEngine.info(id) }

    SongListPage(
        p.name, listOf(p.description?.takeIf { it.isNotBlank() } ?: origin(p), songs(p.songs.size)).filter { it.isNotEmpty() }.joinToString(" · "), p.songs, player,
        art = { PlaylistCover(p) },
        actions = {
            DownloadAll(p.songs)
            if (!p.isSharedWithMe && !isBlend) {
                ActionButton("Share", icon = Icons.Default.Share, kind = Kind.QUIET) { dialog = "share" }
                IconAction(Icons.Default.Edit, "Rename", tint = Color.White) { dialog = "rename" }
            } else if (p.isCollaborative) IconAction(Icons.Default.Group, "People", tint = Color.White) { dialog = "people" }
            IconAction(Icons.Default.Delete, if (p.isSharedWithMe) "Leave" else "Delete", tint = Color.White) { dialog = "delete" }
        },
        header = {
            blend?.let { BlendHeader(it) }
            val other = p.songs.filter { !MusicFilter.isMusic(it.title, it.durationMs) }
            if (p.source.isImport && other.isNotEmpty()) Row(
                Modifier.fillMaxWidth().padding(bottom = 14.dp).clip(RoundedCornerShape(14.dp)).background(Colors.card).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("${other.size} of these don't look like songs", color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f))
                ActionButton("Remove them", kind = Kind.QUIET) {
                    scope.launch {
                        attempt { LibraryEngine.replaceSongs(p.id, p.songs - other.toSet()) }
                            .onSuccess { AppUi.say("${other.size} removed") }.onFailure { AppUi.say(friendly(it)) }
                    }
                }
            }
        },
        onRemove = if (isBlend) null else { s -> LibraryEngine.removeSongFromPlaylist(p.id, s.id) },
        empty = { EmptyNote(Icons.Default.LibraryMusic, "Nothing here yet", "Search for a song and choose \"Add to a playlist\" in its menu.") }
    )
    when (dialog) {
        "rename" -> Rename(p) { dialog = null }
        "share" -> Share(p) { dialog = null }
        "people" -> Sheet("People", { dialog = null }) { Members(p) }
        "delete" -> {
            val (title, text) = when {
                p.isSharedWithMe -> "Leave this playlist?" to "It disappears from your library. The others keep it, and get a notice."
                isBlend -> "Delete this Blend?" to "It is deleted for both of you, and your friend gets a notice."
                else -> "Delete \"${p.name}\"?" to "This can't be undone."
            }
            Confirm(title, text, if (p.isSharedWithMe) "Leave" else "Delete", { dialog = null }) {
                if (isBlend) BlendEngine.delete(p.id).onSuccess { nav.navigate(Screen.Library) }.onFailure { AppUi.say(friendly(it)) }.isSuccess
                else { LibraryEngine.deletePlaylist(p.id); nav.navigate(Screen.Library); true }
            }
        }
    }
}

@Composable
private fun BlendHeader(b: BlendInfo) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(bottom = 14.dp).clip(RoundedCornerShape(16.dp)).background(Colors.card).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Cover(b.myAvatarUrl, 44.dp, CircleShape, Icons.Default.Person)
        Cover(b.partnerAvatarUrl, 44.dp, CircleShape, Icons.Default.Person, Modifier.offset(x = (-12).dp))
        Column(Modifier.weight(1f)) {
            Text("${b.myName} + ${b.partnerName}", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            val left = b.lastRefreshedAt?.let { BlendInfo.REFRESH_DAYS - Duration.between(Instant.ofEpochMilli(it), Instant.now()).toDays() }
            Text(
                if (!b.includesPartner) "Mostly your songs until ${b.partnerName} opens Watermelon"
                else when { left == null || left <= 0 -> "New songs soon"; left == 1L -> "New songs tomorrow"; else -> "New songs in $left days" },
                color = Colors.muted, fontSize = 13.sp
            )
        }
        ActionButton("Refresh now", icon = Icons.Default.Refresh, kind = Kind.QUIET, busy = busy) {
            busy = true
            scope.launch { BlendEngine.sync(force = true).onSuccess { AppUi.say("Your Blend is up to date") }.onFailure { AppUi.say(friendly(it)) }; busy = false }
        }
    }
}

@Composable
private fun Rename(p: Playlist, close: () -> Unit) {
    var name by remember { mutableStateOf(p.name) }
    var about by remember { mutableStateOf(p.description.orEmpty()) }
    val save = { if (name.isNotBlank()) { LibraryEngine.rename(p.id, name.trim(), about.trim().ifBlank { null }); close() } }
    Sheet("Edit playlist", close) {
        Field(name, { name = it }, "Name", onDone = save)
        Field(about, { about = it }, "Description (optional)", onDone = save)
        Row(Modifier.fillMaxWidth(), Arrangement.End) { ActionButton("Save", enabled = name.isNotBlank(), onClick = save) }
    }
}

@Composable
private fun Share(p: Playlist, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf<String?>(null) }
    fun run(id: String, block: suspend () -> Result<String?>, done: (String?) -> Unit) {
        busy = id
        scope.launch { block().onSuccess(done).onFailure { AppUi.say(friendly(it)) }; busy = null }
    }
    Sheet("Share \"${p.name}\"", close, 480.dp) {
        Line("Send a copy", "Anyone with the link can add these songs to their own library.") {
            ActionButton("Copy link", icon = Icons.Default.Link, kind = Kind.QUIET, busy = busy == "copy") {
                run("copy", { SocialEngine.shareLink(p.id) }) { copyText(it.orEmpty()); AppUi.say("Link copied") }
            }
        }
        Line("Make it together", if (p.isCollaborative) "Friends you invite can add and remove songs." else "Let friends add and remove songs.") {
            ActionButton(if (p.isCollaborative) "Turn off" else "Turn on", kind = if (p.isCollaborative) Kind.QUIET else Kind.PRIMARY, busy = busy == "collab") {
                run("collab", { SocialEngine.setCollaborative(p.id, !p.isCollaborative) }) {}
            }
        }
        if (p.isCollaborative) {
            InviteByName("Invite") { SocialEngine.inviteToPlaylist(p.id, it) }
            p.collabCode?.let { code -> ActionButton("Copy invite link", icon = Icons.Default.Link, kind = Kind.QUIET) { copyText(SocialEngine.inviteLink(p.id, code)); AppUi.say("Invite link copied") } }
            Members(p)
        }
    }
}

@Composable
private fun Line(title: String, text: String, trailing: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(text, color = Colors.muted, fontSize = 13.sp)
        }
        trailing()
    }
}

@Composable
private fun Members(p: Playlist) {
    var people by remember(p.id) { mutableStateOf<List<CloudLibrary.Member>?>(null) }
    LaunchedEffect(p.id, p.isCollaborative) { SocialEngine.members(p.id).onSuccess { people = it }.onFailure { people = emptyList() } }
    people?.forEach { Person(it.avatarUrl, it.name, if (it.isOwner) "Owner" else "Can edit") }
}
