package com.watermelon.music.data

import com.watermelon.music.data.cloud.CloudClient
import com.watermelon.music.data.queue.UpNext
import com.watermelon.music.data.queue.UpNextRanker
import com.watermelon.music.data.repository.ArtistCatalog
import com.watermelon.music.data.repository.MusicCatalogRepository
import com.watermelon.music.data.social.attempt
import com.watermelon.music.domain.importer.MusicFilter
import com.watermelon.music.domain.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@Serializable
data class TasteArtist(val name: String, val url: String? = null, val imageUrl: String? = null)

/** A ready-to-play mix. */
@Serializable
data class Mix(val title: String, val subtitle: String, val images: List<String>, val songs: List<Song>)

@Serializable
data class MoreLike(val artist: TasteArtist, val mixes: List<Mix>)

@Serializable
data class DailyTaste(val date: String, val dailyMix: Mix? = null, val artists: List<TasteArtist> = emptyList(), val moreLikes: List<MoreLike> = emptyList())

@Serializable
data class HeardSong(val song_id: String, val title: String = "", val artist: String? = null, val cover_url: String? = null, val listened_ms: Long = 0, val played_at: String) {
    val song get() = Song(song_id, title, artist.orEmpty(), cover_url?.ifBlank { null } ?: if (song_id.length == 11) "https://i.ytimg.com/vi/$song_id/hqdefault.jpg" else "", "0:00")
    val at: Instant get() = Instant.parse(played_at)
}

/**
 * "Made for you", "Your favourite artists" and "More like …", built once a day on this PC from what
 * the user played on all their devices and what they like.
 */
class HomeTaste(private val cloud: CloudClient = CloudClient.shared, private val catalog: MusicCatalogRepository = MusicCatalogRepository()) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val upNext = UpNext()

    private fun file(uid: String) = AppFiles.file("home-$uid.json")

    fun cached(uid: String): DailyTaste? = runCatching { json.decodeFromString<DailyTaste>(file(uid).readText()) }.getOrNull()

    /** Everything played in the last 90 days (up to 500 plays), newest first. */
    suspend fun plays(): List<HeardSong> =
        cloud.json.decodeFromJsonElement(ListSerializer(HeardSong.serializer()), cloud.get("/v1/listen/recent?since=${Instant.now().minus(Duration.ofDays(90))}"))

    suspend fun today(uid: String, plays: List<HeardSong>, liked: List<Song>): DailyTaste? = withContext(Dispatchers.IO) {
        val date = LocalDate.now().toString()
        cached(uid)?.takeIf { it.date == date && it.artists.isNotEmpty() }?.let { return@withContext it }
        attempt { build(date, plays, liked) }.getOrNull()?.takeIf { it.artists.isNotEmpty() }
            ?.also { AppFiles.write(file(uid), json.encodeToString(it)) } ?: cached(uid)
    }

    private suspend fun build(date: String, plays: List<HeardSong>, liked: List<Song>): DailyTaste = coroutineScope {
        val names = favouriteArtists(plays, liked, Instant.now())
        val mix = async { dailyMix(plays) }
        val artists = names.map { n -> async { ArtistCatalog.find(n).let { TasteArtist(n, it?.url, it?.imageUrl) } } }.awaitAll()
        // Two different favourites a day.
        val pool = artists.take(6)
        val day = LocalDate.parse(date).dayOfYear
        val seeds = if (pool.isEmpty()) emptyList() else listOf(pool[day % pool.size], pool[(day + pool.size / 2) % pool.size]).distinct()
        DailyTaste(date, mix.await(), artists, seeds.mapNotNull { attempt { moreLike(it) }.getOrNull() })
    }

    /** Yesterday's artists and repeated songs, with more by the same artists. */
    private suspend fun dailyMix(plays: List<HeardSong>): Mix? = coroutineScope {
        val zone = ZoneId.systemDefault()
        val byDay = plays.filter { it.listened_ms >= 30_000 }.groupBy { it.at.atZone(zone).toLocalDate() }
        val heard = byDay.filterKeys { it < LocalDate.now() }.maxByOrNull { it.key }?.value ?: return@coroutineScope null
        val top = heard.groupingBy { ArtistCatalog.mainName(it.artist.orEmpty()) }.eachCount().filterKeys { it.isNotBlank() }.entries.sortedByDescending { it.value }.take(3).map { it.key }
        val again = heard.groupBy { it.song_id }.values.sortedByDescending { it.size }.take(5).map { it.first().song }
        val more = top.map { a -> async { catalog.search("$a songs").take(8) } }.awaitAll()
        val songs = (again + (0 until 8).flatMap { i -> more.mapNotNull { it.getOrNull(i) } })
            .filter { MusicFilter.isMusic(it.title, it.durationMs) }.distinctBy { it.id }.distinctBy { UpNextRanker.titleKey(it.title) }.take(30)
        if (songs.size < 5) null else Mix("Your daily mix", top.joinToString(", "), songs.map { it.thumbnail }.filter { it.isNotBlank() }.take(3), songs)
    }

    private suspend fun moreLike(seed: TasteArtist): MoreLike? = coroutineScope {
        val essentials = ArtistCatalog.songs(seed.name).take(20)
        if (essentials.isEmpty()) return@coroutineScope null
        val key = UpNextRanker.artistKey(seed.name)
        val others = essentials.take(2).map { s -> async { attempt { upNext.find(s, emptySet(), 20) }.getOrDefault(emptyList()) } }.awaitAll().flatten()
            .filter { UpNextRanker.artistKey(it.artist) != key }.distinctBy { it.id }
        val otherNames = others.map { ArtistCatalog.mainName(it.artist) }.filter { it.isNotBlank() }.distinct()
        val photos = otherNames.take(3).map { n -> async { ArtistCatalog.photo(n) } }.awaitAll().filterNotNull()
        val own = listOfNotNull(seed.imageUrl)
        val radio = (0 until 15).flatMap { i -> listOfNotNull(essentials.getOrNull(i).takeIf { i < 6 }, others.getOrNull(i * 2), others.getOrNull(i * 2 + 1)) }.distinctBy { it.id }.take(30)
        MoreLike(seed, listOfNotNull(
            Mix("${seed.name} Radio", (listOf(seed.name) + otherNames.take(3)).joinToString(", "), own + photos.take(2), radio).takeIf { radio.size >= 6 },
            Mix("${seed.name} Essentials", "The best of ${seed.name}", own, essentials),
            Mix("Similar vibes", otherNames.take(4).joinToString(", "), photos, others.take(30)).takeIf { others.size >= 6 }
        ))
    }

    companion object {
        /** Songs played again and again, liked songs, and ones not heard for a while. No searches needed. */
        fun ownMixes(plays: List<HeardSong>, liked: List<Song>, now: Instant): List<Mix> {
            fun mix(title: String, subtitle: String, songs: List<Song>) =
                Mix(title, subtitle, emptyList(), songs).takeIf { songs.size >= 5 }
            val heard = plays.filter { it.listened_ms >= 30_000 && MusicFilter.isMusic(it.title) }.groupBy { it.song_id }.values
            val repeat = heard.filter { it.size >= 2 }.sortedByDescending { it.size }.take(30).map { it.first().song }
            val old = heard.filter { p -> p.all { Duration.between(it.at, now).toDays() >= 14 } }.sortedByDescending { it.size }.take(30).map { it.first().song }
            return listOfNotNull(
                mix("On repeat", "The songs you play the most", repeat),
                mix("Your favourites", "Songs you liked, shuffled", liked.shuffled()),
                mix("Play it again", "Songs you haven't heard for a while", old)
            ).take(2)
        }

        /** Minutes heard, with the last two weeks counting double, plus points for likes. */
        fun favouriteArtists(plays: List<HeardSong>, liked: List<Song>, now: Instant): List<String> {
            val scores = HashMap<String, Double>()
            val names = HashMap<String, String>()
            fun add(raw: String?, points: Double) {
                val name = ArtistCatalog.mainName(raw.orEmpty())
                val key = name.lowercase()
                if (key.isBlank() || key == "unknown artist" || key == "various artists") return
                scores.merge(key, points, Double::plus)
                names.putIfAbsent(key, name)
            }
            plays.filter { it.listened_ms >= 30_000 }.forEach {
                add(it.artist, (it.listened_ms / 60_000.0).coerceAtMost(8.0) * if (Duration.between(it.at, now).toDays() < 14) 2 else 1)
            }
            liked.forEach { add(it.artist, 3.0) }
            return scores.entries.sortedByDescending { it.value }.take(10).map { names.getValue(it.key) }
        }
    }
}
