package com.watermelon.music.ui.artist

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.Icon
import androidx.compose.material.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.watermelon.music.data.repository.Artist
import com.watermelon.music.data.repository.ArtistCatalog
import com.watermelon.music.data.social.attempt
import com.watermelon.music.domain.model.Song
import com.watermelon.music.navigation.Screen
import com.watermelon.music.ui.components.*
import com.watermelon.music.ui.player.PlayerViewModel

private fun followers(n: Long) = when {
    n >= 1_000_000 -> "%.1fM followers".format(n / 1_000_000.0)
    n >= 1_000 -> "%.0fK followers".format(n / 1_000.0)
    else -> "$n followers"
}

@Composable
fun ArtistScreen(screen: Screen.Artist, player: PlayerViewModel) {
    val name = ArtistCatalog.mainName(screen.name)
    var artist by remember(screen) { mutableStateOf<Artist?>(null) }
    var songs by remember(screen) { mutableStateOf<List<Song>?>(null) }
    LaunchedEffect(screen) { songs = ArtistCatalog.songs(name) }
    LaunchedEffect(screen) {
        artist = screen.url?.let { Artist(it, name) } ?: ArtistCatalog.find(name)
        artist?.let { a -> attempt { ArtistCatalog.details(a) }.onSuccess { artist = it.copy(name = name) } }
    }
    val current by player.currentSong.collectAsState()

    LazyColumn(Modifier.fillMaxSize().background(Colors.background), contentPadding = PaddingValues(bottom = 28.dp)) {
        item {
            Box(Modifier.fillMaxWidth().height(320.dp)) {
                val a = artist
                (a?.bannerUrl ?: a?.imageUrl)?.let { AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.3f), Colors.background))))
                Row(Modifier.align(Alignment.BottomStart).padding(28.dp), Arrangement.spacedBy(22.dp), Alignment.CenterVertically) {
                    Cover(a?.imageUrl, 140.dp, CircleShape, Icons.Default.Person)
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(name, color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (a?.verified == true) { Spacer(Modifier.width(10.dp)); Icon(Icons.Default.Verified, "Verified", tint = Colors.soft, modifier = Modifier.size(26.dp)) }
                        }
                        if (a != null && a.subscribers > 0) Text(followers(a.subscribers), color = Color.White.copy(alpha = 0.8f), fontSize = 15.sp)
                        songs?.takeIf { it.isNotEmpty() }?.let { list ->
                            Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(10.dp)) {
                                ActionButton("Play", icon = Icons.Default.PlayArrow) { player.playSong(list.first(), list) }
                                ActionButton("Shuffle", icon = Icons.Default.Shuffle, kind = Kind.QUIET) { if (!player.isShuffle.value) player.toggleShuffle(); player.playSong(list.random(), list) }
                            }
                        }
                    }
                }
            }
        }
        val list = songs
        if (list == null) item { Loading() }
        else if (list.isEmpty()) item { EmptyNote(Icons.Default.MusicOff, "No songs found", "Check your internet connection and try again.") }
        else itemsIndexed(list, key = { _, s -> s.id }) { i, s -> SongRow(s, Modifier.padding(horizontal = 18.dp), i + 1, current?.id == s.id) { player.playSong(s, list) } }
        artist?.bio?.trim()?.takeIf { it.isNotEmpty() }?.let { bio ->
            item {
                Column(Modifier.padding(horizontal = 28.dp, vertical = 24.dp).widthIn(max = 760.dp)) {
                    Text("About", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text(bio, color = Colors.muted, fontSize = 14.sp, lineHeight = 21.sp, maxLines = 12, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                }
            }
        }
    }
}
