package com.watermelon.music.ui.radio

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.watermelon.music.data.AppSettings
import com.watermelon.music.data.remote.RadioBrowserApi
import com.watermelon.music.data.repository.MusicCatalogRepository
import com.watermelon.music.domain.importer.MusicFilter
import com.watermelon.music.domain.model.Country
import com.watermelon.music.domain.model.Song
import com.watermelon.music.ui.components.*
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

    val current by player.currentSong.collectAsState()
    val playing by player.isPlaying.collectAsState()

    BoxWithConstraints(Modifier.fillMaxSize().background(Colors.background)) {
        // Whole rows only, so no row ends with a gap.
        val columns = ((maxWidth - 56.dp + GAP) / (170.dp + GAP)).toInt().coerceAtLeast(2)
        val wide = (columns / 2).coerceAtLeast(1)
        fun <T> List<T>.wholeRows(n: Int) = if (size <= n) this else take(size / n * n)

        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 28.dp, end = 28.dp, top = 24.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(GAP)) {
            item(key = "top") {
                Column {
                    ScreenTitle("Radio")
                    // Never-ending hits, continued by autoplay.
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Brush.horizontalGradient(listOf(Color(0xFF7A0F2B), Color(0xFF3B0F1B), Colors.card)))
                            .padding(horizontal = 24.dp, vertical = 22.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Image(painterResource("watermelon_icon.png"), null, Modifier.size(64.dp).clip(CircleShape))
                        Column(Modifier.weight(1f).padding(horizontal = 20.dp)) {
                            Text("Watermelon Radio", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                            Text("Today's hits, one after another", color = Color.White.copy(alpha = 0.75f), fontSize = 14.sp, modifier = Modifier.padding(top = 2.dp))
                        }
                        ActionButton("Play", icon = Icons.Default.PlayArrow, busy = starting) {
                            starting = true
                            scope.launch {
                                val hits = MusicCatalogRepository().search("trending music").filter { MusicFilter.isMusic(it.title, it.durationMs) }
                                if (hits.isEmpty()) AppUi.say("No connection. Check your internet and try again.") else player.playSong(hits.first(), hits)
                                starting = false
                            }
                        }
                    }
                    Spacer(Modifier.height(22.dp))
                    if (country == null) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item { Chip(if (language.radioKey == null) "Top stations" else "In ${language.label}", topic == null) { topic = null } }
                        items(TOPICS) { t -> Chip(t.first, topic == t) { topic = t } }
                    } else ActionButton("All countries", icon = Icons.Default.ArrowBack, kind = Kind.QUIET) { country = null }
                    Heading(
                        country?.let { "Top stations in ${it.name}" } ?: topic?.let { "${it.first} stations" }
                            ?: if (language.radioKey == null) "Top stations worldwide" else "Top stations in ${language.label}"
                    )
                }
            }
            val list = stations?.distinctBy { it.id }
            if (list == null) item(key = "loading") { Loading() }
            else if (list.isEmpty()) item(key = "none") {
                EmptyNote(Icons.Default.Radio, "No stations found", "Check your internet, or pick another topic.") { ActionButton("Try again") { attempt++ } }
            }
            else items(list.wholeRows(columns).chunked(columns), key = { it.first().id }) { row ->
                Cells(row, columns) { s ->
                    val chosen = current?.id == s.id
                    StationCard(s, chosen, playing) { if (chosen) player.togglePlayPause() else player.playRadio(s, list, isBroadcast = topic != null) }
                }
            }
            if (country == null && countries.isNotEmpty()) {
                item(key = "countries") { Heading("Browse by country") }
                items(countries.wholeRows(wide).chunked(wide), key = { "c-" + it.first().isoCode }) { row ->
                    Cells(row, wide) { c -> CountryCard(c) { topic = null; country = c } }
                }
            }
        }
    }
}

private val GAP = 16.dp

@Composable
private fun Heading(text: String) =
    Text(text, color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 22.dp))

/** One row of equally wide cells. */
@Composable
private fun <T> Cells(row: List<T>, columns: Int, cell: @Composable (T) -> Unit) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(GAP)) {
    row.forEach { Box(Modifier.weight(1f)) { cell(it) } }
    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
}

@Composable
private fun StationCard(station: Song, chosen: Boolean, playing: Boolean, onPlay: () -> Unit) {
    val pause = chosen && playing
    val mouse = remember { MutableInteractionSource() }
    val pointed by mouse.collectIsHoveredAsState()
    Column(
        Modifier.clip(RoundedCornerShape(16.dp)).background(if (chosen || pointed) Colors.raised else Colors.card).hoverable(mouse)
            .songClicks({ AppUi.menuFor = station }, onPlay).padding(12.dp)
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp))) {
            StationArt(station)
            if (chosen || pointed) Box(Modifier.align(Alignment.BottomEnd).padding(8.dp).size(36.dp).clip(CircleShape).background(Colors.red), Alignment.Center) {
                Icon(if (pause) Icons.Default.Pause else Icons.Default.PlayArrow, if (pause) "Pause" else "Play", tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }
        Text(
            station.title, color = if (chosen) Colors.soft else Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp)
        )
        Text(station.artist, color = Colors.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun CountryCard(country: Country, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Colors.card).clickable(onClick = onClick).padding(14.dp),
    Arrangement.spacedBy(14.dp), Alignment.CenterVertically
) {
    AsyncImage(
        "https://flagcdn.com/w160/${country.isoCode.lowercase()}.png", null, contentScale = ContentScale.Crop, filterQuality = FilterQuality.High,
        modifier = Modifier.size(54.dp, 36.dp).clip(RoundedCornerShape(6.dp)).background(Colors.raised)
    )
    Text(country.name, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    Icon(Icons.Default.ChevronRight, null, tint = Colors.muted)
}
