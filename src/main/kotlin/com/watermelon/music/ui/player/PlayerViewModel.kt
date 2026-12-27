package com.watermelon.music.ui.player

import com.watermelon.music.data.AppSettings
import com.watermelon.music.data.LibraryEngine
import com.watermelon.music.data.audio.SongFiles
import com.watermelon.music.data.cloud.CloudClient
import com.watermelon.music.data.devices.LinkCommand
import com.watermelon.music.data.devices.LinkSong
import com.watermelon.music.data.devices.LinkState
import com.watermelon.music.data.devices.LocalPlayer
import com.watermelon.music.data.devices.RemoteControl
import com.watermelon.music.data.listening.ListeningTracker
import com.watermelon.music.data.lyrics.LyricsRepository
import com.watermelon.music.data.queue.UpNext
import com.watermelon.music.data.signedInUser
import com.watermelon.music.data.social.attempt
import com.watermelon.music.data.social.friendly
import com.watermelon.music.domain.model.Lyrics
import com.watermelon.music.domain.model.Song
import com.watermelon.music.player.AudioPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class RepeatMode { OFF, ALL, ONE }

/** Lyrics of the current song: null [lyrics] with [loading] false means none were found. */
data class LyricsState(val songId: String? = null, val loading: Boolean = false, val lyrics: Lyrics? = null)

class PlayerViewModel(private val link: com.watermelon.music.data.devices.DeviceLink = CloudClient.shared.deviceLink()) {
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val upNext = UpNext()
    private val lyricsRepository = LyricsRepository()

    val currentSong = AudioPlayer.currentSong
    val isPlaying = AudioPlayer.isPlaying
    val progress = AudioPlayer.progress
    val currentPositionMs = AudioPlayer.currentPositionMs
    val durationMs = AudioPlayer.durationMs
    val volume = AudioPlayer.volume
    val library = LibraryEngine.library

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    /** The song that was asked for and is being fetched. */
    private val _preparing = MutableStateFlow<Song?>(null)
    val preparing: StateFlow<Song?> = _preparing.asStateFlow()

    private val _recommendedSongs = MutableStateFlow<List<Song>>(emptyList())
    val recommendedSongs: StateFlow<List<Song>> = _recommendedSongs.asStateFlow()

    /** songId → why it was suggested. */
    private val _reasons = MutableStateFlow<Map<String, String>>(emptyMap())
    val reasons: StateFlow<Map<String, String>> = _reasons

    private val _lyrics = MutableStateFlow(LyricsState())
    val lyrics: StateFlow<LyricsState> = _lyrics.asStateFlow()

    private val _currentQueue = MutableStateFlow<List<Song>>(emptyList())
    val currentQueue: StateFlow<List<Song>> = _currentQueue.asStateFlow()

    private val _currentIndex = MutableStateFlow(-1)
    val currentIndex: StateFlow<Int> = _currentIndex.asStateFlow()

    /** "song", "radio" or "broadcast". */
    private val _currentType = MutableStateFlow("song")
    val currentType: StateFlow<String> = _currentType.asStateFlow()

    private val _isShuffle = MutableStateFlow(false)
    val isShuffle: StateFlow<Boolean> = _isShuffle.asStateFlow()

    private val _repeat = MutableStateFlow(RepeatMode.OFF)
    val repeat: StateFlow<RepeatMode> = _repeat.asStateFlow()

    /** When the sleep timer stops the music, or null. */
    private val _sleepAt = MutableStateFlow<Long?>(null)
    val sleepAt: StateFlow<Long?> = _sleepAt.asStateFlow()

    /** Something the user should know, e.g. a song that couldn't be played. */
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()
    fun clearMessage() { _message.value = null }

    private var loading: Job? = null
    private var extras: Job? = null
    private var sleeping: Job? = null
    private var failures = 0
    /** The order before shuffling. */
    private var original: List<Song> = emptyList()

    init {
        AudioPlayer.setVolume(AppSettings.value.volume)
        AudioPlayer.onSongEnd = { scope.launch { ended() } }
        AudioPlayer.onFailed = { song -> scope.launch { failed(song, "Couldn't play ${song.title}") } }
    }

    /** This PC as the user's other devices see it, and the one the music was moved to. */
    val remote = RemoteControl(link, ThisPc(), scope)

    init {
        scope.launch { signedInUser().collect { uid -> link.stop(); remote.reset(); if (uid != null) link.start(scope) } }
        scope.launch { remote.message.collect { if (it != null) { _message.value = it; remote.clearMessage() } } }
    }

    /** The song that was moved here and is being loaded; null once it plays, fails or another is chosen. */
    private var arriving: Song? = null

    private inner class ThisPc : LocalPlayer {
        override fun state(): LinkState? {
            val song = _preparing.value ?: currentSong.value ?: return null
            val at = _currentIndex.value
            return LinkState(
                song.toLink().copy(url = null), if (_preparing.value == null) currentPositionMs.value else 0, isPlaying.value, volume.value, _currentType.value,
                next = at + 1 < _currentQueue.value.size || (_repeat.value == RepeatMode.ALL && at >= 0), previous = at >= 0
            )
        }
        override fun handover(): LinkCommand? {
            val song = currentSong.value ?: return null
            val queue = _currentQueue.value
            val command = command(song, queue, _currentIndex.value, _currentType.value)
            return command.copy(position = if (_currentType.value == "song") currentPositionMs.value else 0, playing = isPlaying.value)
        }
        override fun take(command: LinkCommand, startAt: () -> Long) {
            val songs = command.queue.map { it.toSong(live = command.type != "song") }
            val at = command.index.coerceIn(songs.indices)
            _currentType.value = command.type.takeIf { it == "radio" || it == "broadcast" } ?: "song"
            _isShuffle.value = false
            original = songs
            _currentQueue.value = songs
            AudioPlayer.expectNew()
            start(at, paused = !command.playing, startAt = if (_currentType.value == "song") startAt else ({ 0L }))
            arriving = songs[at]
        }
        override fun taken(command: LinkCommand): Boolean? {
            val song = arriving ?: return false
            // Not ===: a flow keeps its old object when the same song comes again.
            if (currentSong.value?.id != song.id || !AudioPlayer.isReady || (command.playing && !isPlaying.value)) return null
            arriving = null
            return true
        }
        override fun pause() { AudioPlayer.pause() }
        override fun resume() { if (!isPlaying.value) AudioPlayer.togglePlayPause() }
        override fun next() = playNext()
        override fun previous() = playPrevious()
        override fun seek(ms: Long) { durationMs.value.takeIf { it > 0 }?.let { AudioPlayer.seek(ms.toFloat() / it) } }
        override fun volume(value: Float) = setVolume(value)
    }

    /** Up to 100 songs around number [at] (more would be too big to send at once). */
    private fun command(song: Song, queue: List<Song>, at: Int, type: String): LinkCommand {
        val songs = queue.ifEmpty { listOf(song) }
        val index = at.takeIf { songs.getOrNull(it)?.id == song.id } ?: songs.indexOfFirst { it.id == song.id }.coerceAtLeast(0)
        val from = (index - 20).coerceAtLeast(0)
        return LinkCommand("play", queue = songs.drop(from).take(100).map { it.toLink() }, index = index - from, type = type)
    }

    private fun Song.toLink() = LinkSong(id, title, artist, thumbnail.ifBlank { null }, durationMs, streamUrl)
    private fun LinkSong.toSong(live: Boolean) =
        Song(id, title, artist, cover.orEmpty(), if (live) "LIVE" else (ms / 1000).let { "%d:%02d".format(it / 60, it % 60) }, url)

    private fun ended() {
        if (_repeat.value == RepeatMode.ONE) start(_currentIndex.value) else playNext(auto = true)
    }

    private fun failed(song: Song, why: String) {
        // The other device goes on playing it and says that it didn't work.
        if (arriving?.id == song.id) { arriving = null; return }
        _message.value = why
        // Go on with the next song, but don't run through the whole queue when nothing works.
        if (_currentType.value == "song" && ++failures <= 2 && _currentQueue.value.getOrNull(_currentIndex.value)?.id == song.id) playNext(auto = true)
    }

    fun playSong(song: Song, queue: List<Song> = emptyList()) {
        val songs = queue.filter { it.duration != "LIVE" }.ifEmpty { listOf(song) }
        if (remote.playThere(command(song, songs, -1, "song"))) return
        failures = 0
        _currentType.value = "song"
        setQueue(song, songs)
    }

    fun playRadio(station: Song, queue: List<Song> = emptyList(), isBroadcast: Boolean = false) {
        val type = if (isBroadcast) "broadcast" else "radio"
        if (remote.playThere(command(station, queue, -1, type))) return
        _currentType.value = type
        setQueue(station, queue.ifEmpty { listOf(station) })
    }

    private fun setQueue(song: Song, queue: List<Song>) {
        val songs = if (queue.any { it.id == song.id }) queue.distinctBy { it.id } else listOf(song) + queue.distinctBy { it.id }
        original = songs
        val at = songs.indexOfFirst { it.id == song.id }
        if (_isShuffle.value) {
            _currentQueue.value = listOf(songs[at]) + (songs - songs[at]).shuffled()
            start(0)
        } else {
            _currentQueue.value = songs
            start(at)
        }
    }

    /** Plays the queue's song number [index]. Only the newest choice may start playing. */
    private fun start(index: Int, paused: Boolean = false, startAt: () -> Long = { 0L }) {
        val song = _currentQueue.value.getOrNull(index) ?: return
        arriving = null
        _currentIndex.value = index
        loading?.cancel()
        extras?.cancel()
        if (_currentType.value != "song") {
            ListeningTracker.stop()
            _isLoading.value = false
            _preparing.value = null
            _lyrics.value = LyricsState(song.id)
            _recommendedSongs.value = emptyList()
            AudioPlayer.play(song, song.streamUrl?.takeIf { it.isNotBlank() } ?: song.id, paused)
            return
        }
        _isLoading.value = true
        _preparing.value = song
        loading = scope.launch {
            val file = attempt { SongFiles.get(song) }
            _isLoading.value = false
            _preparing.value = null
            file.onSuccess {
                AudioPlayer.play(song, it.toURI().toString(), paused, startAt)
                ListeningTracker.track(song)
                failures = 0
            }.onFailure { failed(song, "${song.title}: ${friendly(it)}") }
        }
        extras = scope.launch {
            launch { loadLyrics(song) }
            launch { extendQueue(song) }
        }
    }

    private suspend fun loadLyrics(song: Song) {
        _lyrics.value = LyricsState(song.id, loading = true)
        _lyrics.value = LyricsState(song.id, lyrics = lyricsRepository.getLyrics(song.artist, song.title).getOrNull())
    }

    fun reloadLyrics() {
        val song = currentSong.value ?: return
        if (_currentType.value == "song") scope.launch { loadLyrics(song) }
    }

    /** Recommendations for this song; with autoplay on they also continue a queue that is about to end. */
    private suspend fun extendQueue(song: Song) {
        _recommendedSongs.value = emptyList()
        val picks = attempt { upNext.pick(song, _currentQueue.value.map { it.id }.toSet(), 12) }.getOrDefault(emptyList())
        val found = picks.map { it.song }
        // Songs still in the queue keep the reason they were added for.
        val queued = _currentQueue.value.mapTo(HashSet()) { it.id }
        _reasons.value = _reasons.value.filterKeys { it in queued } + picks.associate { it.song.id to it.reason }
        _recommendedSongs.value = found
        val left = _currentQueue.value.size - 1 - _currentIndex.value
        if (AppSettings.value.autoplay && _repeat.value == RepeatMode.OFF && left < 3) {
            val fresh = found.filter { f -> _currentQueue.value.none { it.id == f.id } }.take(8)
            _currentQueue.value += fresh
            original = original + fresh
        }
        // Fetch the next song early, so it starts without a wait.
        delay(4000)
        _currentQueue.value.getOrNull(_currentIndex.value + 1)?.let { next -> attempt { SongFiles.get(next) } }
    }

    fun playNext() = playNext(auto = false)

    private fun playNext(auto: Boolean) {
        val next = _currentIndex.value + 1
        when {
            next < _currentQueue.value.size -> start(next)
            _repeat.value == RepeatMode.ALL && _currentQueue.value.isNotEmpty() -> start(0)
            !auto -> _message.value = "This is the last song in the queue"
        }
    }

    fun playPrevious() {
        // Like other players: a few seconds in, "previous" goes back to the start of this song.
        if (currentPositionMs.value > 5000 && _currentType.value == "song") AudioPlayer.seek(0f)
        else if (_currentIndex.value > 0) start(_currentIndex.value - 1)
        else AudioPlayer.seek(0f)
    }

    fun playAt(index: Int) = start(index)

    fun playAfterCurrent(song: Song) = insert(song, _currentIndex.value + 1)
    fun addToQueue(song: Song) = insert(song, _currentQueue.value.size)

    private fun insert(song: Song, index: Int) {
        if (currentSong.value == null || _currentType.value != "song") { playSong(song); return }
        val current = _currentQueue.value.getOrNull(_currentIndex.value)
        if (current?.id == song.id) return
        val before = _currentQueue.value.take(index).count { it.id == song.id }
        val rest = _currentQueue.value.filter { it.id != song.id }
        val at = (index - before).coerceIn(0, rest.size)
        _currentQueue.value = rest.take(at) + song + rest.drop(at)
        original = original.filter { it.id != song.id } + song
        _currentIndex.value = _currentQueue.value.indexOfFirst { it.id == current?.id }
    }

    fun removeFromQueue(index: Int) {
        if (index == _currentIndex.value) return
        val gone = _currentQueue.value.getOrNull(index) ?: return
        _currentQueue.value = _currentQueue.value.filterIndexed { i, _ -> i != index }
        original = original.filter { it.id != gone.id }
        if (index < _currentIndex.value) _currentIndex.value -= 1
    }

    /** Mixes the songs still to come; turning it off puts them back in order. */
    fun toggleShuffle() {
        _isShuffle.value = !_isShuffle.value
        val queue = _currentQueue.value
        val at = _currentIndex.value
        val current = queue.getOrNull(at) ?: return
        if (_isShuffle.value) {
            original = queue
            _currentQueue.value = queue.take(at + 1) + queue.drop(at + 1).shuffled()
        } else {
            _currentQueue.value = original.ifEmpty { queue }
            _currentIndex.value = _currentQueue.value.indexOfFirst { it.id == current.id }.coerceAtLeast(0)
        }
    }

    fun cycleRepeat() { _repeat.value = RepeatMode.entries[(_repeat.value.ordinal + 1) % RepeatMode.entries.size] }

    /** Pauses the music after [minutes]; null turns the timer off. */
    fun setSleepTimer(minutes: Int?) {
        sleeping?.cancel()
        _sleepAt.value = minutes?.let { System.currentTimeMillis() + it * 60_000L }
        val at = _sleepAt.value ?: return
        sleeping = scope.launch {
            while (System.currentTimeMillis() < at) delay(1000)
            AudioPlayer.pause()
            _sleepAt.value = null
            _message.value = "Sleep timer: music paused"
        }
    }

    fun setVolume(vol: Float) {
        AudioPlayer.setVolume(vol)
        AppSettings.change { it.copy(volume = AudioPlayer.volume.value) }
    }

    fun seek(fraction: Float) = AudioPlayer.seek(fraction)

    fun toggleLike() {
        val song = currentSong.value ?: return
        when (_currentType.value) {
            "radio" -> LibraryEngine.toggleLikeRadio(song)
            "broadcast" -> LibraryEngine.toggleLikeBroadcast(song)
            else -> LibraryEngine.toggleLike(song)
        }
    }

    fun togglePlayPause() = AudioPlayer.togglePlayPause()

    /** Nobody is signed in any more: silence. */
    fun stop() {
        loading?.cancel()
        AudioPlayer.pause()
    }
}
