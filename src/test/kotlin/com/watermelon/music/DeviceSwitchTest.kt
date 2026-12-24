package com.watermelon.music

import com.watermelon.music.data.AppSettings
import com.watermelon.music.data.devices.DeviceLink
import com.watermelon.music.data.devices.LinkCommand
import com.watermelon.music.data.devices.LinkSong
import com.watermelon.music.data.devices.LinkState
import com.watermelon.music.data.devices.LocalPlayer
import com.watermelon.music.data.devices.RemoteControl
import com.watermelon.music.data.devices.ThisDevice
import com.watermelon.music.player.AudioPlayer
import com.watermelon.music.ui.player.PlayerViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.junit.Assume.assumeTrue
import java.util.UUID
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Moves music between devices through a local watermelon-cloud (`wrangler dev`); skipped without WATERMELON_TEST_HUB. */
class DeviceSwitchTest {
    private val hub = System.getenv("WATERMELON_TEST_HUB")
    private val user = UUID.randomUUID().toString()
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val http = OkHttpClient.Builder().addInterceptor { it.proceed(it.request().newBuilder().header("x-dev-user", user).build()) }.build()
    private val songs = listOf(
        LinkSong("a", "First", "X", ms = 200_000), LinkSong("kJQP7kiw5Fk", "Despacito", "Luis Fonsi", ms = 282_000), LinkSong("JGwWNGJdvx8", "Shape of You", "Ed Sheeran", ms = 264_000)
    )

    private fun link(id: String, name: String, kind: String) = DeviceLink(http, hub!!, ThisDevice(id, name, kind)) { "dev" }

    /** A player without sound: its song moves with the clock. */
    private inner class Pretend(name: String, private val loadMs: Long = 600, private val works: Boolean = true) : LocalPlayer {
        val link = link(name, name, "phone")
        var queue = emptyList<LinkSong>(); var index = 0; var playing = false; var loud = 1f
        private var at = 0L; private var since = System.nanoTime(); private var loaded: Boolean? = null
        val remote = RemoteControl(link, this, scope).also { link.start(scope) }
        fun position() = if (playing) at + (System.nanoTime() - since) / 1_000_000 else at
        private fun set(position: Long, play: Boolean) { at = position; since = System.nanoTime(); playing = play }
        fun play(list: List<LinkSong>, i: Int, position: Long) { queue = list; index = i; set(position, true) }
        override fun state() = queue.getOrNull(index)?.let { LinkState(it, position(), playing, loud, next = index < queue.lastIndex) }
        override fun handover() = if (queue.isEmpty()) null else LinkCommand("play", queue = queue, index = index, position = position(), playing = playing)
        override fun take(command: LinkCommand, startAt: () -> Long) {
            loaded = null
            scope.launch {
                delay(loadMs)
                if (works) { queue = command.queue; index = command.index; set(startAt(), command.playing) }
                loaded = works
            }
        }
        override fun taken(command: LinkCommand) = loaded
        override fun pause() = set(position(), false)
        override fun resume() = set(position(), true)
        override fun next() { index++; set(0, true) }
        override fun previous() { index--; set(0, true) }
        override fun seek(ms: Long) = set(ms, playing)
        override fun volume(value: Float) { loud = value }
    }

    private suspend fun until(what: String, seconds: Int = 10, ok: () -> Boolean) {
        repeat(seconds * 10) { if (ok()) return; delay(100) }
        throw AssertionError("Not in time: $what")
    }

    private fun run(block: suspend () -> Unit) {
        assumeTrue(hub != null)
        val settings = AppSettings.value
        // Also when a test fails: this PC's own settings stay as they were.
        try { runBlocking { withContext(Dispatchers.Main) { block() } } } finally { scope.cancel(); AppSettings.change { settings } }
    }

    @Test fun `the same song goes on at the same second, both ways`() = run {
        val phone = Pretend("Phone"); val pc = Pretend("PC", loadMs = 2_000)
        until("both see each other") { phone.remote.devices.value.size == 1 && pc.remote.devices.value.size == 1 }
        phone.play(songs, 1, 60_000)
        val began = System.nanoTime()
        phone.remote.moveTo("PC")
        delay(1_000); assertTrue(phone.playing, "the phone must play on while the PC loads")
        until("moved to the PC") { phone.remote.target.value?.id == "PC" && phone.remote.moving.value == null }
        assertTrue(pc.playing && !phone.playing); assertEquals(1, pc.index); assertEquals(3, pc.queue.size)
        val should = 60_000 + (System.nanoTime() - began) / 1_000_000
        assertTrue(abs(pc.position() - should) < 500, "position ${pc.position()} instead of $should")

        // The phone is now the remote control.
        until("the phone sees the song there") { phone.remote.target.value?.state?.let { it.playing && it.song.id == "kJQP7kiw5Fk" } == true }
        assertTrue(abs(phone.remote.target.value!!.position() - pc.position()) < 500)
        phone.remote.toggle(); until("paused") { !pc.playing && phone.remote.target.value?.state?.playing == false }
        phone.remote.toggle(); until("playing") { pc.playing }
        phone.remote.seek(120_000); until("seeked") { pc.position() in 119_000..124_000 }
        phone.remote.volume(0.3f); until("volume") { pc.loud == 0.3f }
        phone.remote.next(); until("next song") { phone.remote.target.value?.state?.song?.id == "JGwWNGJdvx8" }
        // A song chosen on the phone plays on the PC.
        assertTrue(phone.remote.playThere(LinkCommand("play", queue = songs.take(1))))
        until("chosen song") { pc.queue.size == 1 && pc.playing && phone.remote.moving.value == null }; assertTrue(!phone.playing)

        // And back again.
        pc.seek(90_000)
        phone.remote.moveTo(RemoteControl.HERE)
        until("back on the phone") { phone.playing && !pc.playing }
        assertNull(phone.remote.target.value); assertEquals("a", phone.queue[phone.index].id)
        assertTrue(phone.position() in 90_000..94_000, "back at ${phone.position()}")
    }

    @Test fun `a third device can be sent the music, and a paused song stays paused`() = run {
        val phone = Pretend("Phone"); val pc = Pretend("PC"); val tablet = Pretend("Tablet")
        until("all three") { listOf(phone, pc, tablet).all { it.remote.devices.value.size == 2 } }
        phone.play(songs, 0, 5_000); phone.remote.moveTo("PC"); until("on the PC") { phone.remote.target.value?.id == "PC" }
        phone.remote.moveTo("Tablet"); until("on the tablet") { phone.remote.target.value?.id == "Tablet" && tablet.playing && !pc.playing }
        phone.remote.moveTo(RemoteControl.HERE); until("home") { phone.playing && !tablet.playing }
        phone.pause(); delay(700)
        pc.queue = emptyList(); val at = phone.position()
        phone.remote.moveTo("PC"); until("moved paused") { phone.remote.target.value?.id == "PC" }
        assertTrue(!pc.playing && !phone.playing); assertEquals(at, pc.position())
    }

    @Test fun `a move that fails leaves the music where it is`() = run {
        val phone = Pretend("Phone"); val broken = Pretend("Broken", works = false)
        until("both") { phone.remote.devices.value.size == 1 }
        phone.play(songs, 0, 10_000)
        phone.remote.moveTo("Broken"); until("message") { phone.remote.message.value != null }
        assertTrue(phone.playing); assertNull(phone.remote.target.value); assertNull(phone.remote.moving.value)
        assertEquals("Couldn't play this on Broken", phone.remote.message.value)
        broken.link.stop(); until("gone") { phone.remote.devices.value.isEmpty() }
    }

    @Test fun `a device that is gone or silent is not waited for`() = run {
        val phone = Pretend("Phone"); val gone = Pretend("Gone", loadMs = 20_000)
        // Connected, but nothing behind it answers.
        val mute = link("Mute", "Mute", "pc").also { it.start(scope) }
        until("all") { phone.remote.devices.value.size == 2 }
        phone.play(songs, 0, 10_000)
        phone.remote.moveTo("Mute"); until("given up", 8) { phone.remote.moving.value == null }
        assertEquals("That device isn't available any more", phone.remote.message.value); assertTrue(phone.playing); phone.remote.clearMessage()
        // Switched off in the middle of the move.
        phone.remote.moveTo("Gone"); delay(500); assertEquals("Gone", phone.remote.moving.value)
        gone.link.stop(); until("noticed", 3) { phone.remote.moving.value == null }
        phone.remote.clearMessage(); assertTrue(phone.playing); assertEquals(listOf("Mute"), phone.remote.devices.value.map { it.id })
        // Switched off while it plays: back to this device's own player.
        val pc = Pretend("PC"); until("PC") { phone.remote.devices.value.any { it.id == "PC" } }
        phone.remote.moveTo("PC"); until("moved") { phone.remote.target.value?.id == "PC" }
        pc.link.stop(); until("released", 9) { phone.remote.message.value != null }
        assertNull(phone.remote.target.value)
        mute.stop()
    }

    @Test fun `the real PC player takes a song from the phone and gives it back`() = run {
        assumeTrue(System.getenv("WATERMELON_TEST_PLAYBACK") != null)
        val phone = Pretend("Phone")
        val pcLink = link("PC", "PC", "pc")
        val pc = PlayerViewModel(pcLink)
        val volume = AudioPlayer.volume.value
        delay(1_000) // the player's own sign-in check comes first
        pcLink.start(scope); AudioPlayer.setVolume(0f)
        until("both") { phone.remote.devices.value.size == 1 }
        phone.play(songs, 1, 60_000)
        phone.remote.moveTo("PC")
        until("playing on the PC", 60) { phone.remote.target.value?.id == "PC" }
        delay(1_500)
        val should = phone.position() // stopped when the PC began
        assertTrue(AudioPlayer.isPlaying.value); assertEquals("Despacito", pc.currentSong.value?.title); assertEquals(songs.map { it.id }, pc.currentQueue.value.take(3).map { it.id })
        val real = AudioPlayer.currentPositionMs.value
        println("MOVED: phone stopped at $should, PC is at $real 1.5 s later")
        // The PC needs a moment before the sound really starts.
        assertTrue(real - should in -1_000..3_500, "PC at $real, phone stopped at $should")
        phone.remote.seek(100_000); until("seek") { AudioPlayer.currentPositionMs.value in 99_000..106_000 }
        phone.remote.toggle(); until("pause") { !AudioPlayer.isPlaying.value }
        phone.remote.toggle(); until("play") { AudioPlayer.isPlaying.value }
        assertNotNull(phone.remote.target.value)
        phone.remote.moveTo(RemoteControl.HERE); until("back") { phone.playing && !AudioPlayer.isPlaying.value }
        assertTrue(phone.position() in 97_000..112_000, "back at ${phone.position()}")
        // The same song once more: that must be noticed too, playing and paused.
        phone.remote.moveTo("PC"); until("the same song again", 40) { phone.remote.target.value?.id == "PC" && !phone.playing && AudioPlayer.isPlaying.value }
        phone.remote.moveTo(RemoteControl.HERE); until("back again") { phone.playing && !AudioPlayer.isPlaying.value }
        phone.pause(); delay(700); val at = phone.position()
        phone.remote.moveTo("PC"); until("moved paused", 40) { phone.remote.target.value?.id == "PC" }
        assertTrue(!AudioPlayer.isPlaying.value); assertTrue(abs(AudioPlayer.currentPositionMs.value - at) < 1_500, "paused at ${AudioPlayer.currentPositionMs.value} instead of $at")
        AudioPlayer.setVolume(volume); pcLink.stop()
    }
}
