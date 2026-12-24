package com.watermelon.music.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.watermelon.music.data.*
import com.watermelon.music.data.cloud.CloudClient
import com.watermelon.music.data.queue.UpNextRanker
import com.watermelon.music.data.repository.MusicCatalogRepository
import com.watermelon.music.data.social.attempt
import com.watermelon.music.domain.importer.MusicFilter
import com.watermelon.music.domain.model.ContentLanguage
import com.watermelon.music.domain.model.HOME_CATEGORIES
import com.watermelon.music.domain.model.Song
import com.watermelon.music.navigation.NavController
import com.watermelon.music.navigation.Screen
import com.watermelon.music.ui.components.*
import com.watermelon.music.ui.player.PlayerViewModel
import com.watermelon.music.ui.radio.StationArt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime

@Serializable
data class Announcement(val id: Long, val message: String, val created_at: String? = null) {
    /** News for people: not a command for the phone apps ("[REFRESH] …"), and not older than a week. */
    fun isNews(now: Instant): Boolean = !message.startsWith("[") &&
        runCatching { Duration.between(OffsetDateTime.parse(created_at).toInstant(), now).toDays() < 7 }.getOrDefault(false)
}

@Serializable
private data class PublicConfig(val broadcasts: List<Announcement> = emptyList(), val remote_config: RemoteConfig? = null)

@Serializable
private data class RemoteConfig(val maintenance_mode: Boolean = false)

@Serializable
private data class HomeRows(val date: String, val language: String, val hits: List<Song>, val inLanguage: List<Song>, val genres: Map<String, List<Song>>, val version: Int = 0)

/** Goes up when rows are made differently, so today's old ones are made again. */
private const val ROWS_VERSION = 2
/** Enough songs to reach across a wide window. */
private const val ROW_SIZE = 16

private val ROWS get() = AppFiles.file("home-rows.json")

/** Kept while the app is open, so going back to Home doesn't load everything again. */
class HomeViewModel {
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val catalog = MusicCatalogRepository()
    private val taste = HomeTaste()
    private var rows: Job? = null

    var hits by mutableStateOf<List<Song>>(emptyList()); private set
    var language by mutableStateOf<Pair<String, List<Song>>?>(null); private set
    var genres by mutableStateOf<Map<String, List<Song>>>(emptyMap()); private set
    var recent by mutableStateOf<List<Song>>(emptyList()); private set
    var mine by mutableStateOf<DailyTaste?>(null); private set
    /** Mixes made from this account's own plays and likes. */
    var own by mutableStateOf<List<Mix>>(emptyList()); private set
    var announcements by mutableStateOf<List<Announcement>>(emptyList()); private set
    var maintenance by mutableStateOf(false); private set
    var loading by mutableStateOf(true); private set
    /** The language the rows were made for. */
    var shownFor: ContentLanguage? = null; private set

    init {
        load()
        checkNews()
        scope.launch { signedInUser().collectLatest { uid -> recent = emptyList(); own = emptyList(); mine = null; if (uid != null) personal(uid) } }
    }

    /** Today's rows are kept on this PC, so opening the app again needs no new searches. */
    fun load() {
        rows?.cancel()
        rows = scope.launch {
            val today = LocalDate.now().toString()
            val chosen = AppSettings.value.contentLanguage
            shownFor = chosen
            val saved = withContext(Dispatchers.IO) { runCatching { Json.decodeFromString<HomeRows>(ROWS.readText()) }.getOrNull() }
            if (saved != null && saved.date == today && saved.language == chosen.name && saved.version == ROWS_VERSION && saved.hits.isNotEmpty()) {
                hits = saved.hits; genres = saved.genres; loading = false
                language = if (saved.inLanguage.isEmpty()) null else "Top in ${chosen.label}" to saved.inLanguage
                return@launch
            }
            loading = true
            hits = row("latest hit songs music", "top songs this week")
            loading = false
            val lang = AppSettings.value.contentLanguage
            if (lang.homeQuery == null) language = null
            lang.homeQuery?.let { q -> language = "Top in ${lang.label}" to row(q) }
            // One after another: many searches at once make YouTube refuse.
            for (c in HOME_CATEGORIES) row(c.query, *c.more.toTypedArray()).takeIf { it.isNotEmpty() }?.let { genres = genres + (c.id to it) }
            // Kept only when complete, so a bad connection isn't remembered all day.
            if (hits.isNotEmpty() && genres.size == HOME_CATEGORIES.size) {
                val rows = HomeRows(today, lang.name, hits, language?.second.orEmpty(), genres, ROWS_VERSION)
                withContext(Dispatchers.IO) { runCatching { AppFiles.write(ROWS, Json.encodeToString(rows)) } }
            }
        }
    }

    /** Announcements, and whether the service is closed for maintenance. */
    fun checkNews() {
        scope.launch {
            attempt { CloudClient.shared.let { it.json.decodeFromJsonElement(PublicConfig.serializer(), it.get("/v1/public/config")) } }.onSuccess {
                announcements = it.broadcasts.filter { a -> a.isNews(Instant.now()) }.take(3)
                maintenance = it.remote_config?.maintenance_mode == true
            }
        }
    }

    /** Songs for one row: the next search is only made while there aren't enough yet. */
    private suspend fun row(vararg queries: String): List<Song> {
        val found = LinkedHashMap<String, Song>()
        for (q in queries) {
            // A few from each extra search, so one artist doesn't take the whole row.
            catalog.search(q, 20).filter { MusicFilter.isMusic(it.title, it.durationMs) }.distinctBy { UpNextRanker.titleKey(it.title) }
                .take(if (q == queries.first()) ROW_SIZE else 6).forEach { found.putIfAbsent(UpNextRanker.titleKey(it.title), it) }
            if (found.size >= ROW_SIZE) break
        }
        return found.values.distinctBy { it.id }.take(ROW_SIZE)
    }

    private suspend fun personal(uid: String) {
        mine = taste.cached(uid)
        val plays = attempt { taste.plays() }.getOrNull() ?: return
        recent = plays.filter { it.listened_ms >= 30_000 && MusicFilter.isMusic(it.title) }.distinctBy { it.song_id }.take(20).map { it.song }
        own = HomeTaste.ownMixes(plays, LibraryEngine.library.value.likedSongs, Instant.now())
        taste.today(uid, plays, LibraryEngine.library.value.likedSongs)?.let { mine = it }
    }
}

@Composable
fun HomeScreen(model: HomeViewModel, player: PlayerViewModel, nav: NavController) {
    val settings by AppSettings.data.collectAsState()
    LaunchedEffect(settings.contentLanguage) { if (model.shownFor != null && model.shownFor != settings.contentLanguage) model.load() }

    LazyColumn(Modifier.fillMaxSize().background(Colors.background), contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(28.dp)) {
        // Holds the top in place while rows load in above the first one.
        item(key = "top") { Spacer(Modifier.height(0.dp)) }
        items(model.announcements.filter { it.id !in settings.seenBroadcasts }, key = { "a${it.id}" }) { a ->
            Row(Modifier.padding(horizontal = 28.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Colors.card).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Campaign, null, tint = Colors.soft, modifier = Modifier.size(24.dp)); Spacer(Modifier.width(14.dp))
                Text(a.message, color = Color.White, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.weight(1f))
                IconAction(Icons.Default.Close, "Dismiss") { AppSettings.change { it.copy(seenBroadcasts = it.seenBroadcasts + a.id) } }
            }
        }
        if (model.recent.isNotEmpty()) songRow("Continue listening", model.recent, player)
        (listOfNotNull(model.mine?.dailyMix) + model.own).takeIf { it.isNotEmpty() }?.let { mixes -> item(key = "mix") { MixRow("Made for you", mixes, player) } }
        model.mine?.artists?.takeIf { it.isNotEmpty() }?.let { artists ->
            item(key = "artists") {
                Shelf("Your favourite artists") {
                    items(artists, key = { it.name }) { a -> ArtistBubble(a.name, a.imageUrl) { nav.navigate(Screen.Artist(a.name, a.url)) } }
                }
            }
        }
        if (model.hits.isNotEmpty()) songRow("Top hits", model.hits, player)
        else if (!model.loading) item(key = "offline") {
            EmptyNote(Icons.Default.WifiOff, "Couldn't load music", "Check your internet. Your downloads still play.") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ActionButton("Try again") { model.load() }
                    ActionButton("Open downloads", kind = Kind.QUIET) { nav.navigate(Screen.Downloads) }
                }
            }
        } else item(key = "loading") { Loading() }
        model.mine?.moreLikes?.forEach { m -> item(key = "more-${m.artist.name}") { MixRow("More like ${m.artist.name}", m.mixes, player) } }
        model.language?.let { (title, songs) -> if (songs.isNotEmpty()) songRow(title, songs, player) }
        HOME_CATEGORIES.forEach { c -> model.genres[c.id]?.let { songRow(c.title, it, player) } }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.songRow(title: String, songs: List<Song>, player: PlayerViewModel) = item(key = title) {
    Shelf(title) { items(songs, key = { it.id }) { s -> SongCard(s, Modifier.width(168.dp)) { player.playSong(s, songs) } } }
}

/** A titled row that scrolls sideways, with arrows for people without a touchpad. */
@Composable
fun Shelf(title: String, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    Column {
        Row(Modifier.fillMaxWidth().padding(start = 28.dp, end = 20.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            IconAction(Icons.Default.ChevronLeft, "Back", tint = if (list.canScrollBackward) Color.White else Colors.raised, size = 24.dp) { scope.launch { list.animateScrollToItem((list.firstVisibleItemIndex - 4).coerceAtLeast(0)) } }
            IconAction(Icons.Default.ChevronRight, "Forward", tint = if (list.canScrollForward) Color.White else Colors.raised, size = 24.dp) { scope.launch { list.animateScrollToItem(list.firstVisibleItemIndex + 4) } }
        }
        LazyRow(state = list, contentPadding = PaddingValues(horizontal = 28.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), content = content)
    }
}

@Composable
fun SongCard(song: Song, modifier: Modifier = Modifier, live: Boolean = false, onPlay: () -> Unit) {
    Column(modifier.songClicks({ AppUi.menuFor = song }, onPlay)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp)).background(Colors.raised), Alignment.Center) {
            if (live) StationArt(song)
            else {
                Icon(Icons.Default.MusicNote, null, tint = Colors.muted, modifier = Modifier.fillMaxSize(0.25f))
                if (song.thumbnail.isNotBlank()) AsyncImage(song.thumbnail, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
        }
        Text(song.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 9.dp))
        Text(song.artist, color = Colors.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun ArtistBubble(name: String, photo: String?, onClick: () -> Unit) {
    Column(Modifier.width(132.dp).clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Cover(photo, 116.dp, CircleShape, Icons.Default.Person)
        Text(name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp))
    }
}

/** Mixes side by side, as wide as the window; with arrows only when they don't fit. */
@Composable
private fun MixRow(title: String, mixes: List<Mix>, player: PlayerViewModel) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val fits = (maxWidth - 56.dp + 16.dp) / mixes.size - 16.dp >= 300.dp
    if (!fits) Shelf(title) { items(mixes, key = { it.title }) { m -> MixCard(m, Modifier.width(350.dp), player) } }
    else Column {
        Text(title, color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 28.dp, top = 4.dp, bottom = 16.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 28.dp), Arrangement.spacedBy(16.dp)) { mixes.forEach { MixCard(it, Modifier.weight(1f), player) } }
    }
}

@Composable
private fun MixCard(m: Mix, modifier: Modifier, player: PlayerViewModel) {
    val pictures = remember(m) { (m.images + m.songs.map { it.thumbnail }).filter { it.isNotBlank() }.distinct().take(3) }
    Row(
        modifier.height(116.dp).clip(RoundedCornerShape(16.dp)).background(Brush.linearGradient(listOf(Color(0xFF3B0F1B), Colors.card)))
            .clickable { player.playSong(m.songs.first(), m.songs) }.padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box { pictures.indices.reversed().forEach { i -> Cover(pictures[i], 72.dp, CircleShape, Icons.Default.Person, Modifier.padding(start = (i * 20).dp)) } }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(m.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(m.subtitle, color = Colors.muted, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
        }
        Icon(Icons.Default.PlayCircle, "Play", tint = Colors.red, modifier = Modifier.size(38.dp))
    }
}
