package com.watermelon.music.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Icon
import androidx.compose.material.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.watermelon.music.data.AppSettings
import com.watermelon.music.data.remote.RadioBrowserApi
import com.watermelon.music.data.repository.Artist
import com.watermelon.music.data.repository.ArtistCatalog
import com.watermelon.music.data.repository.MusicCatalogRepository
import com.watermelon.music.data.social.attempt
import com.watermelon.music.domain.importer.PlaylistLinks
import com.watermelon.music.domain.model.Song
import com.watermelon.music.navigation.NavController
import com.watermelon.music.navigation.Screen
import com.watermelon.music.ui.components.*
import com.watermelon.music.ui.home.ArtistBubble
import com.watermelon.music.ui.home.SongCard
import com.watermelon.music.ui.library.Chip
import com.watermelon.music.ui.player.PlayerViewModel
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

private data class Results(val songs: List<Song> = emptyList(), val artists: List<Artist> = emptyList(), val stations: List<Song> = emptyList())

@Composable
fun SearchScreen(player: PlayerViewModel, nav: NavController, query: String, onQuery: (String) -> Unit) {
    val catalog = remember { MusicCatalogRepository() }
    val settings by AppSettings.data.collectAsState()
    var tab by remember { mutableStateOf(0) }
    var results by remember { mutableStateOf<Results?>(null) }
    val text = query.trim()

    LaunchedEffect(text) {
        results = null
        if (text.isEmpty()) return@LaunchedEffect
        delay(450) // wait until typing stops
        results = coroutineScope {
            val songs = async { catalog.search(text, 30) }
            val artists = async { attempt { ArtistCatalog.search(text).take(12) }.getOrDefault(emptyList()) }
            val stations = async { RadioBrowserApi.searchStations(text, 20) }
            Results(songs.await(), artists.await(), stations.await())
        }
        AppSettings.change { s -> s.copy(recentSearches = (listOf(text) + s.recentSearches.filter { !text.startsWith(it, true) && !it.equals(text, true) }).take(10)) }
    }

    Column(Modifier.fillMaxSize().background(Colors.background).padding(start = 28.dp, end = 28.dp, top = 24.dp)) {
        if (text.isEmpty()) {
            if (settings.recentSearches.isEmpty()) EmptyNote(Icons.Default.Search, "Find your music", "Search for songs, artists and radio stations.")
            else {
                ScreenTitle("Recent searches") { ActionButton("Clear", kind = Kind.QUIET) { AppSettings.change { it.copy(recentSearches = emptyList()) } } }
                LazyColumn {
                    items(settings.recentSearches, key = { it }) { past ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { onQuery(past) }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.History, null, tint = Colors.muted, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(14.dp))
                            Text(past, color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f))
                            IconAction(Icons.Default.Close, "Forget", size = 16.dp) { AppSettings.change { it.copy(recentSearches = it.recentSearches - past) } }
                        }
                    }
                }
            }
            return@Column
        }
        if (PlaylistLinks.findSupportedLink(text) != null || PlaylistLinks.sharedPlaylist(text) != null || "/blend/" in text) {
            EmptyNote(Icons.Default.Link, "That's a link", "Add the playlist to your library.") { ActionButton("Add from link") { onQuery(""); AppUi.importing = true } }
            return@Column
        }
        Row(Modifier.padding(bottom = 18.dp), Arrangement.spacedBy(10.dp)) {
            listOf("Songs", "Artists", "Radio").forEachIndexed { i, name -> Chip(name, tab == i) { tab = i } }
        }
        val r = results
        when {
            r == null -> Loading()
            tab == 0 && r.songs.isEmpty() || tab == 1 && r.artists.isEmpty() || tab == 2 && r.stations.isEmpty() ->
                EmptyNote(Icons.Default.SearchOff, "Nothing found for \"$text\"", "Check the spelling or your internet connection.")
            tab == 0 -> {
                val current by player.currentSong.collectAsState()
                LazyColumn(contentPadding = PaddingValues(bottom = 28.dp)) {
                    items(r.songs.distinctBy { it.id }, key = { it.id }) { s -> SongRow(s, playing = current?.id == s.id) { player.playSong(s, listOf(s)) } }
                }
            }
            tab == 1 -> LazyVerticalGrid(GridCells.Adaptive(150.dp), contentPadding = PaddingValues(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                items(r.artists.distinctBy { it.url }, key = { it.url }) { a -> ArtistBubble(a.name, a.imageUrl) { nav.navigate(Screen.Artist(a.name, a.url)) } }
            }
            else -> LazyVerticalGrid(
                GridCells.Adaptive(160.dp), contentPadding = PaddingValues(bottom = 28.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(18.dp)
            ) { items(r.stations.distinctBy { it.id }, key = { it.id }) { s -> SongCard(s, live = true) { player.playRadio(s, r.stations) } } }
        }
    }
}
