package com.watermelon.music.data.queue

import com.watermelon.music.data.LibraryEngine
import com.watermelon.music.data.audio.VideoIds
import com.watermelon.music.data.listening.ListeningTracker
import com.watermelon.music.data.listening.PlayEntry
import com.watermelon.music.data.listening.PlayLog
import com.watermelon.music.data.remote.youtube.LocalAudioExtractor
import com.watermelon.music.data.repository.MusicCatalogRepository
import com.watermelon.music.data.social.attempt
import com.watermelon.music.domain.importer.MusicFilter
import com.watermelon.music.domain.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.StreamInfoItem

/** Finds good next songs: YouTube's own suggestions and the artist's songs, ranked by this user's taste. */
class UpNext(private val catalog: MusicCatalogRepository = MusicCatalogRepository()) {

    suspend fun find(current: Song, exclude: Set<String>, count: Int): List<Song> = coroutineScope {
        val related = async { withTimeoutOrNull(25_000) { attempt { related(current) }.getOrNull() }.orEmpty() }
        val sameArtist = async { withTimeoutOrNull(25_000) { catalog.search("${current.artist} songs") }.orEmpty() }
        val plays = ListeningTracker.recent()
        UpNextRanker.rank(
            current, related.await(), sameArtist.await().filter { MusicFilter.isMusic(it.title, it.durationMs) }, emptyList(),
            signals(current, plays, LibraryEngine.library.value.likedSongs.map { it.id }.toSet()),
            // Songs heard lately are left out, so the queue stays fresh.
            exclude + plays.takeLast(30).map { it.songId }, count
        )
    }

    private suspend fun related(song: Song): List<Song> = withContext(Dispatchers.IO) {
        LocalAudioExtractor.ensureNewPipeInitialized()
        // Only the page is read: StreamInfo would also want the audio, which YouTube often refuses here.
        val page = ServiceList.YouTube.getStreamExtractor("https://www.youtube.com/watch?v=${VideoIds.of(song)}")
        page.fetchPage()
        UpNextFilter.filter(song, page.relatedItems?.items.orEmpty().filterIsInstance<StreamInfoItem>().mapNotNull { it.toSong() })
    }

    private fun StreamInfoItem.toSong(): Song? {
        val id = Regex("""(?:v=|youtu\.be/)([A-Za-z0-9_-]{11})""").find(url)?.groupValues?.get(1) ?: return null
        val s = duration.coerceAtLeast(0)
        return Song(
            id, name, uploaderName?.removeSuffix(" - Topic") ?: "Unknown Artist",
            "https://i.ytimg.com/vi/$id/hqdefault.jpg", "%d:%02d".format(s / 60, s % 60)
        )
    }

    companion object {
        /** What this PC's plays say about the user: songs they move on to, artists they like, songs they skip. */
        fun signals(current: Song, plays: List<PlayEntry>, liked: Set<String>): UpNextRanker.Signals {
            val (skipped, heard) = plays.takeLast(300).partition { it.listenedMs < PlayLog.MIN_PLAY_MS }
            return UpNextRanker.Signals(
                transitions = heard.zipWithNext().filter { it.first.songId == current.id }.groupingBy { it.second.songId }.eachCount(),
                likedIds = liked,
                artistPlays = heard.groupingBy { UpNextRanker.artistKey(it.artist) }.eachCount(),
                skippedIds = skipped.map { it.songId }.toSet() - heard.map { it.songId }.toSet(),
                artistSkips = skipped.groupingBy { UpNextRanker.artistKey(it.artist) }.eachCount()
            )
        }
    }
}
