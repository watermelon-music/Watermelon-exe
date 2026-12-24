package com.watermelon.music.data.repository

import com.watermelon.music.data.AppFiles
import com.watermelon.music.data.queue.UpNextRanker
import com.watermelon.music.data.remote.youtube.LocalAudioExtractor
import com.watermelon.music.data.social.attempt
import com.watermelon.music.domain.importer.ArtworkUrls
import com.watermelon.music.domain.importer.MusicFilter
import com.watermelon.music.domain.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.ChannelInfoItem

@Serializable
data class Artist(
    val url: String, val name: String, val imageUrl: String? = null, val bannerUrl: String? = null,
    val bio: String? = null, val subscribers: Long = 0, val verified: Boolean = false
)

/** Artist pages and photos from YouTube. What was found is kept on this PC. */
object ArtistCatalog {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val file get() = AppFiles.file("artists.json")
    private val known: MutableMap<String, Artist> by lazy {
        runCatching { json.decodeFromString<Map<String, Artist>>(file.readText()) }.getOrDefault(emptyMap()).toMutableMap()
    }
    private val gate = Semaphore(4)
    private val catalog = MusicCatalogRepository()

    /** "DIVINE - Topic", "DIVINEVEVO" and "Divine, Karan Aujla" are all "DIVINE". */
    fun mainName(name: String): String {
        var s = name
        for (sep in listOf(",", " & ", " feat", " ft.", " x ")) s = s.substringBefore(sep)
        return s.replace(Regex("(?i)\\s*-\\s*topic$"), "").replace(Regex("VEVO$"), "").replace(Regex("(?i)\\s+official$"), "").trim()
    }

    suspend fun search(query: String): List<Artist> = withContext(Dispatchers.IO) {
        LocalAudioExtractor.ensureNewPipeInitialized()
        val youtube = ServiceList.YouTube
        val extractor = youtube.getSearchExtractor(youtube.searchQHFactory.fromQuery(query, listOf("channels"), ""))
        extractor.fetchPage()
        extractor.initialPage.items.filterIsInstance<ChannelInfoItem>().map {
            Artist(it.url, it.name.removeSuffix(" - Topic"), ArtworkUrls.hiRes(it.thumbnails.firstOrNull()?.url, 720), null, it.description, it.subscriberCount.coerceAtLeast(0), it.isVerified)
        }
    }

    /** The artist's own page: the best match for the name, or null. */
    suspend fun find(rawName: String): Artist? {
        val name = mainName(rawName)
        val key = name.lowercase()
        if (key.isBlank() || key == "unknown artist") return null
        synchronized(known) { known[key] }?.let { return it }
        val found = gate.withPermit { attempt { search(name) }.getOrNull() } ?: return null
        val same = found.filter { UpNextRanker.artistKey(it.name) == UpNextRanker.artistKey(name) }
        // Several channels can share a name; the real one is verified or has the most followers.
        val best = same.sortedWith(compareByDescending<Artist> { it.verified }.thenByDescending { it.subscribers }).firstOrNull()
            ?: found.firstOrNull { it.name.contains(name, ignoreCase = true) } ?: return null
        synchronized(known) {
            known[key] = best
            runCatching { AppFiles.write(file, json.encodeToString<Map<String, Artist>>(known)) }
        }
        return best
    }

    suspend fun photo(name: String): String? = find(name)?.imageUrl

    /** Banner, description and followers, which the search doesn't give. */
    suspend fun details(artist: Artist): Artist = withContext(Dispatchers.IO) {
        LocalAudioExtractor.ensureNewPipeInitialized()
        val info = ChannelInfo.getInfo(ServiceList.YouTube, artist.url)
        artist.copy(
            imageUrl = ArtworkUrls.hiRes(info.avatars.maxByOrNull { it.height }?.url, 720) ?: artist.imageUrl,
            bannerUrl = info.banners.maxByOrNull { it.width }?.url, bio = info.description?.ifBlank { null } ?: artist.bio,
            subscribers = maxOf(info.subscriberCount, artist.subscribers), verified = info.isVerified || artist.verified
        )
    }

    suspend fun songs(name: String): List<Song> {
        val main = mainName(name)
        val found = catalog.search("$main songs", 40).filter { MusicFilter.isMusic(it.title, it.durationMs) }.distinctBy { UpNextRanker.titleKey(it.title) }
        return found.filter { it.artist.contains(main, ignoreCase = true) || it.title.contains(main, ignoreCase = true) }.ifEmpty { found }
    }
}
