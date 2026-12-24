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
        val volume = com.watermelon.music.data.AppSettings.value.volume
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
        com.watermelon.music.data.AppSettings.change { it.copy(volume = volume) }
        assertTrue(ok, "$what did not play")
    }

    @Test fun `diagnose a downloaded file`() {
        val f = System.getenv("WATERMELON_TEST_FILE"); assumeTrue(f != null)
        plays("file") { AudioPlayer.play(Song("f", "f", "f", "", "0:00"), java.io.File(f).toURI().toString()) }
    }

    @Test fun `a normal song plays`() = plays("song") { it.playSong(Song("kJQP7kiw5Fk", "Despacito", "Luis Fonsi", "", "4:42")) }

    @Test fun `a song imported from Spotify plays`() =
        plays("imported song") { it.playSong(Song("sp_7qiZfU4dY1lWllzX7mPBI3", "Shape of You", "Ed Sheeran", "", "0:00")) }

    @Test fun `songs that fit are found for autoplay`() {
        assumeTrue(System.getenv("WATERMELON_TEST_PLAYBACK") != null)
        val now = Song("JGwWNGJdvx8", "Shape of You", "Ed Sheeran", "", "4:24")
        val next = runBlocking { com.watermelon.music.data.queue.UpNext().find(now, setOf(now.id), 15) }
        println("NEXT " + next.map { "${it.title} / ${it.artist}" })
        assertTrue(next.size >= 5); assertTrue(next.any { !it.artist.contains("Sheeran") }, "only the same artist")
    }

    @Test fun `a radio station plays`() {
        assumeTrue(System.getenv("WATERMELON_TEST_PLAYBACK") != null)
        // Any one station may be off the air; two of four must work.
        val stations = runBlocking { RadioBrowserApi.getTopGlobalStations(4) }
        val working = stations.count { s -> runCatching { plays("radio ${s.title}") { it.playRadio(s) } }.isSuccess.also { println("RADIO ${s.title}: $it") } }
        assertTrue(working >= 2, "only $working of ${stations.size} stations played")
    }
}
