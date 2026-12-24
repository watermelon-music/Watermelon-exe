package com.watermelon.music.ui.radio

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.watermelon.music.data.AppSettings
import com.watermelon.music.data.remote.RadioBrowserApi
import com.watermelon.music.data.repository.MusicCatalogRepository
import com.watermelon.music.domain.model.Country
import com.watermelon.music.domain.model.Song
import com.watermelon.music.ui.components.*
import com.watermelon.music.ui.home.SongCard
import com.watermelon.music.ui.library.Chip
import com.watermelon.music.ui.player.PlayerViewModel
import kotlinx.coroutines.launch

private val TOPICS = listOf("News" to "news", "Sports" to "sports", "Comedy" to "comedy", "Talk" to "talk", "Tech" to "technology", "Business" to "business", "Education" to "education")

@Composable
fun RadioScreen(player: PlayerViewModel) {
    val settings by AppSettings.data.collectAsState()
    val language = settings.contentLanguage
    val scope = rememberCoroutineScope()
    var topic by remember { mutableStateOf<Pair<String, String>?>(null) }
    var country by remember { mutableStateOf<Country?>(null) }
    var stations by remember { mutableStateOf<List<Song>?>(null) }
    var countries by remember { mutableStateOf<List<Country>>(emptyList()) }
    var attempt by remember { mutableStateOf(0) }
    var starting by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { countries = RadioBrowserApi.getTopCountries(30) }
    LaunchedEffect(topic, country, language, attempt) {
        stations = null
        stations = when {
            country != null -> RadioBrowserApi.getStationsByCountryCode(country!!.isoCode, 40)
            topic != null -> RadioBrowserApi.getStationsByTag(topic!!.second, 40)
            language.radioKey != null -> RadioBrowserApi.getStationsByLanguage(language.radioKey, 40)
            else -> RadioBrowserApi.getTopGlobalStations(40)
        }
    }

    LazyVerticalGrid(
        GridCells.Adaptive(160.dp), Modifier.fillMaxSize().background(Colors.background),
        contentPadding = PaddingValues(start = 28.dp, end = 28.dp, top = 24.dp, bottom = 28.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                ScreenTitle("Radio") {
                    // Never-ending hits, continued by autoplay.
                    ActionButton("Play Watermelon Radio", icon = Icons.Default.PlayArrow, busy = starting) {
                        starting = true
                        scope.launch {
                            val hits = MusicCatalogRepository().search("trending music")
                            if (hits.isEmpty()) AppUi.say("No connection. Check your internet and try again.") else player.playSong(hits.first(), hits)
                            starting = false
                        }
                    }
                }
                if (country == null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip(if (language.radioKey == null) "Top stations" else "In ${language.label}", topic == null) { topic = null }
                    TOPICS.forEach { t -> Chip(t.first, topic == t) { topic = t } }
                } else ActionButton("All countries", icon = Icons.Default.ArrowBack, kind = Kind.QUIET) { country = null }
                Text(
                    country?.let { "Top stations in ${it.name}" } ?: topic?.let { "${it.first} stations" } ?: if (language.radioKey == null) "Top stations worldwide" else "Top stations in ${language.label}",
                    color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 20.dp)
                )
            }
        }
        val list = stations
        if (list == null) item(span = { GridItemSpan(maxLineSpan) }) { Loading() }
        else if (list.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            EmptyNote(Icons.Default.Radio, "No stations found", "Check your internet, or pick another topic.") { ActionButton("Try again") { attempt++ } }
        }
        else items(list.distinctBy { it.id }, key = { it.id }) { s -> SongCard(s, live = true) { player.playRadio(s, list, isBroadcast = topic != null) } }
        if (country == null && countries.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) { Text("Browse by country", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp)) }
            items(countries, key = { "c-" + it.isoCode }) { c ->
                Row(Modifier.clip(RoundedCornerShape(14.dp)).background(Colors.card).clickable { topic = null; country = c }.padding(12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Cover("https://flagcdn.com/w160/${c.isoCode.lowercase()}.png", 34.dp, CircleShape, Icons.Default.Public)
                    Text(c.name, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
