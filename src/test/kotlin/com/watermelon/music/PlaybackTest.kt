package com.watermelon.music

import com.watermelon.music.data.remote.RadioBrowserApi
import com.watermelon.music.domain.model.Song
import com.watermelon.music.player.AudioPlayer
import com.watermelon.music.ui.player.PlayerViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import kotlin.test.Test
import kotlin.test.assertTrue

/** Plays real audio (silently) over the internet; skipped without WATERMELON_TEST_PLAYBACK. */
class PlaybackTest {
    private fun plays(what: String, start: (PlayerViewModel) -> Unit) {
        assumeTrue(System.getenv("WATERMELON_TEST_PLAYBACK") != null)
        val player = PlayerViewModel()
        player.setVolume(0f)
        start(player)
        val ok = runBlocking {
            repeat(45) {
                if (AudioPlayer.isPlaying.value) {
                    val from = AudioPlayer.currentPositionMs.value
                    delay(4000)
                    if (AudioPlayer.isPlaying.value && (AudioPlayer.currentSong.value?.duration == "LIVE" || AudioPlayer.currentPositionMs.value > from)) return@runBlocking true
                }
                delay(1000)
            }
            false
        }
        if (AudioPlayer.isPlaying.value) player.togglePlayPause()
        assertTrue(ok, "$what did not play")
    }

    @Test fun `diagnose a downloaded file`() {
        val f = System.getenv("WATERMELON_TEST_FILE"); assumeTrue(f != null)
        plays("file") { AudioPlayer.play(Song("f", "f", "f", "", "0:00"), java.io.File(f).toURI().toString()) }
    }

    @Test fun `a normal song plays`() = plays("song") { it.playSong(Song("kJQP7kiw5Fk", "Despacito", "Luis Fonsi", "", "4:42")) }

    @Test fun `a song imported from Spotify plays`() =
        plays("imported song") { it.playSong(Song("sp_7qiZfU4dY1lWllzX7mPBI3", "Shape of You", "Ed Sheeran", "", "0:00")) }

    @Test fun `a radio station plays`() {
        assumeTrue(System.getenv("WATERMELON_TEST_PLAYBACK") != null)
        val station = runBlocking { RadioBrowserApi.getTopGlobalStations(1) }.first()
        plays("radio ${station.title}") { it.playRadio(station) }
    }
}
