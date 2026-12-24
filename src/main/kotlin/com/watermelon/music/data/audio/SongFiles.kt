package com.watermelon.music.data.audio

import com.watermelon.music.data.AppFiles
import com.watermelon.music.data.AppSettings
import com.watermelon.music.data.repository.MusicCatalogRepository
import com.watermelon.music.data.social.attempt
import com.watermelon.music.domain.model.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** Finds the YouTube video behind a song. */
object VideoIds {
    private val VIDEO_ID = Regex("[A-Za-z0-9_-]{11}")
    private val IN_URL = Regex("""(?:v=|youtu\.be/|shorts/)([A-Za-z0-9_-]{11})""")
    private val found = ConcurrentHashMap<String, String>()
    private val catalog = MusicCatalogRepository()

    /** Songs imported from Spotify or JioSaavn have no YouTube id: they are found by name, like on the phone. */
    suspend fun of(song: Song): String {
        val url = song.streamUrl.orEmpty()
        if (!url.startsWith("ytsearch:")) {
            IN_URL.find(url)?.let { return it.groupValues[1] }
            if (VIDEO_ID.matches(song.id)) return song.id
        }
        found[song.id]?.let { return it }
        val match = catalog.search("${song.title} ${song.artist}").firstOrNull() ?: throw IllegalStateException("No match found for ${song.title}")
        found[song.id] = match.id
        return match.id
    }
}

@Serializable
data class DownloadedSong(val song: Song, val at: Long, val bytes: Long)

/** Song files on this PC: a small cache of recent ones, and the ones the user downloaded. */
object SongFiles {
    private const val CACHE_FILES = 25
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val cacheDir get() = AppFiles.file("cache")
    private val downloadDir get() = AppFiles.file("downloads")
    private val index get() = AppFiles.file("downloads.json")
    private val busy = ConcurrentHashMap<String, Mutex>()

    private val _downloads = MutableStateFlow(load())
    val downloads: StateFlow<List<DownloadedSong>> = _downloads.asStateFlow()

    /** Songs being downloaded now. */
    private val _working = MutableStateFlow<Set<String>>(emptySet())
    val working: StateFlow<Set<String>> = _working.asStateFlow()

    private fun name(song: Song) = song.id.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".m4a"
    private fun saved(song: Song) = File(downloadDir, name(song))

    fun isDownloaded(id: String) = _downloads.value.any { it.song.id == id }

    /** The song's file: the download, the cached copy, or a fresh one. */
    suspend fun get(song: Song): File = busy.getOrPut(song.id) { Mutex() }.withLock {
        saved(song).takeIf { isDownloaded(song.id) && it.length() > 0 }?.let { return@withLock it }
        val cached = File(cacheDir, name(song))
        if (cached.length() == 0L) YtDlp.download(VideoIds.of(song), AppSettings.value.quality.format, cached)
        cached.setLastModified(System.currentTimeMillis())
        trim()
        cached
    }

    private fun trim() {
        cacheDir.listFiles().orEmpty().sortedByDescending { it.lastModified() }.drop(CACHE_FILES).forEach { it.delete() }
    }

    /** Keeps the song on this PC for listening without internet. [done] gets null, or the reason it failed. */
    fun download(song: Song, done: (Throwable?) -> Unit = {}) {
        if (isDownloaded(song.id) || song.id in _working.value) return
        _working.update { it + song.id }
        scope.launch {
            val result = attempt {
                val file = get(song)
                val target = saved(song)
                target.parentFile.mkdirs()
                file.copyTo(target, overwrite = true)
                change { it.filter { d -> d.song.id != song.id } + DownloadedSong(song, System.currentTimeMillis(), target.length()) }
            }
            _working.update { it - song.id }
            done(result.exceptionOrNull())
        }
    }

    /** Downloads one after another, so YouTube isn't asked for many songs at once. */
    fun downloadAll(songs: List<Song>, done: (saved: Int, failed: Int) -> Unit) {
        val todo = songs.filter { !isDownloaded(it.id) && it.id !in _working.value }
        _working.update { it + todo.map { s -> s.id } }
        scope.launch {
            var failed = 0
            for (song in todo) {
                val ok = attempt {
                    val file = get(song)
                    val target = saved(song)
                    target.parentFile.mkdirs()
                    file.copyTo(target, overwrite = true)
                    change { it.filter { d -> d.song.id != song.id } + DownloadedSong(song, System.currentTimeMillis(), target.length()) }
                }.isSuccess
                if (!ok) failed++
                _working.update { it - song.id }
            }
            done(todo.size - failed, failed)
        }
    }

    fun remove(song: Song) {
        change { it.filter { d -> d.song.id != song.id } }
        saved(song).delete()
    }

    @Synchronized private fun change(edit: (List<DownloadedSong>) -> List<DownloadedSong>) {
        _downloads.value = edit(_downloads.value)
        AppFiles.write(index, json.encodeToString(_downloads.value))
    }

    private fun load(): List<DownloadedSong> = runCatching {
        index.takeIf { it.exists() }?.let { json.decodeFromString<List<DownloadedSong>>(it.readText()) }
            ?.filter { saved(it.song).length() > 0 }
    }.getOrNull().orEmpty()
}
