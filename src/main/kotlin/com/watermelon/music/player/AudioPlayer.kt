package com.watermelon.music.player

import javafx.scene.media.Media
import javafx.scene.media.MediaPlayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.watermelon.music.domain.model.Song

object AudioPlayer {
    private var mediaPlayer: MediaPlayer? = null
    
    var onSongEnd: (() -> Unit)? = null
    /** The file or station couldn't be played. */
    var onFailed: ((Song) -> Unit)? = null
    
    private val _currentSong = MutableStateFlow<Song?>(null)
    val currentSong: StateFlow<Song?> = _currentSong.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _progress = MutableStateFlow(0f)
    val progress: StateFlow<Float> = _progress.asStateFlow()
    
    private val _currentPositionMs = MutableStateFlow(0L)
    val currentPositionMs: StateFlow<Long> = _currentPositionMs.asStateFlow()

    private val _durationMs = MutableStateFlow(0L)
    val durationMs: StateFlow<Long> = _durationMs.asStateFlow()

    private val _volume = MutableStateFlow(1f)
    val volume: StateFlow<Float> = _volume.asStateFlow()

    // Initialize JavaFX toolkit without launching an application
    init {
        try {
            System.setProperty("http.agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36")
            com.sun.javafx.application.PlatformImpl.startup {}
        } catch (e: Exception) {
            // Already initialized or fails
        }
    }

    /** The current song is loaded: it plays, or would at once. */
    @Volatile var isReady = false
        private set

    /** Another song (or the same one again) is about to be loaded: what is loaded now no longer counts. */
    fun expectNew() { isReady = false }

    /** [startAt] is asked when the file is ready (0 = from the beginning); with [paused] it waits for Play. */
    fun play(song: Song, audioUrl: String, paused: Boolean = false, startAt: () -> Long = { 0L }) {
        isReady = false
        mediaPlayer?.stop()
        mediaPlayer?.dispose()
        mediaPlayer = null
        _isPlaying.value = false
        _progress.value = 0f
        _currentPositionMs.value = 0L
        _durationMs.value = 0L

        try {
            println("🍉 Playing ${song.title}")
            val media = Media(audioUrl)
            media.onError = Runnable {
                println("🍉 Media Error: ${media.error?.message}")
            }
            
            mediaPlayer = MediaPlayer(media).apply {
                volume = _volume.value.toDouble()
                setOnError {
                    println("🍉 MediaPlayer Error: ${error?.message}")
                    if (mediaPlayer === this) { _isPlaying.value = false; onFailed?.invoke(song) }
                }
                // A station that never answers gives no error of its own.
                val starting = this
                java.util.Timer(true).schedule(object : java.util.TimerTask() {
                    override fun run() {
                        if (mediaPlayer === starting && starting.status == MediaPlayer.Status.UNKNOWN) { mediaPlayer = null; starting.dispose(); onFailed?.invoke(song) }
                    }
                }, 25_000)
                setOnReady {
                    totalDuration?.toMillis()?.takeIf { it.isFinite() && it > 0 }?.let { _durationMs.value = it.toLong() }
                    val from = startAt()
                    if (from > 0) {
                        seek(javafx.util.Duration(from.toDouble()))
                        _currentPositionMs.value = from
                        if (_durationMs.value > 0) _progress.value = from.toFloat() / _durationMs.value
                    }
                    if (!paused) play()
                    _isPlaying.value = !paused
                    isReady = true
                }
                setOnEndOfMedia {
                    _isPlaying.value = false
                    _progress.value = 1f
                    onSongEnd?.invoke()
                }
                currentTimeProperty().addListener { _, _, newValue ->
                    val total = totalDuration.toMillis()
                    if (total > 0) {
                        val currentMs = newValue.toMillis().toLong()
                        _currentPositionMs.value = currentMs
                        _progress.value = (currentMs.toFloat() / total.toFloat())
                    }
                }
            }
            _currentSong.value = song
        } catch (e: Exception) {
            println("🍉 AudioPlayer Exception: ${e.message}")
            e.printStackTrace()
            onFailed?.invoke(song)
        }
    }

    fun pause() {
        mediaPlayer?.pause()
        _isPlaying.value = false
    }

    fun togglePlayPause() {
        mediaPlayer?.let { player ->
            if (player.status == MediaPlayer.Status.PLAYING) {
                player.pause()
                _isPlaying.value = false
            } else {
                player.play()
                _isPlaying.value = true
            }
        }
    }

    fun seek(fraction: Float) {
        mediaPlayer?.let { player ->
            val total = player.totalDuration.toMillis()
            if (total > 0) {
                player.seek(javafx.util.Duration(total * fraction))
            }
        }
    }
    
    fun setVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        _volume.value = clamped
        mediaPlayer?.volume = clamped.toDouble()
    }
}
