package com.watermelon.music.data.listening

import com.watermelon.music.data.AppFiles
import com.watermelon.music.data.SupabaseModule
import com.watermelon.music.data.cloud.CloudClient
import com.watermelon.music.data.signedInUser
import com.watermelon.music.domain.model.Song
import com.watermelon.music.player.AudioPlayer
import io.github.jan.supabase.gotrue.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID

/** Watches the player, notes what is heard and uploads it every 6 hours. */
object ListeningTracker {
    private const val SIX_HOURS = 6 * 60 * 60 * 1000L
    private const val RETRY = 15 * 60 * 1000L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val logs = HashMap<String, PlayLog>()
    private var watching: Job? = null

    /** A random id for this PC (not a hardware id), so its plays never collide with the phone's. */
    val deviceId: String by lazy {
        val f = AppFiles.file("device_id")
        f.takeIf { it.exists() }?.readText()?.trim()?.ifBlank { null }
            ?: UUID.randomUUID().toString().also { AppFiles.write(f, it) }
    }

    private fun log(uid: String): PlayLog = synchronized(logs) { logs.getOrPut(uid) { PlayLog(AppFiles.file("plays-$uid.json")) } }
    private fun uid() = SupabaseModule.client.auth.currentUserOrNull()?.id

    /** This user's plays on this PC, oldest first. */
    fun recent(): List<PlayEntry> = uid()?.let { log(it).all() }.orEmpty()

    /** Call once at start-up. */
    fun startUploads() {
        scope.launch {
            signedInUser().collectLatest { uid ->
                if (uid != null) while (true) delay(if (upload()) SIX_HOURS else RETRY)
            }
        }
    }

    /** Counts [song] until another one starts. Only real playing time counts, not pauses or seeking. */
    @Synchronized fun track(song: Song) {
        stop()
        val log = log(uid() ?: return)
        watching = scope.launch {
            var key: Long? = null
            var heard = 0L
            var saved = 0L
            var last = System.nanoTime()
            try {
                while (isActive) {
                    delay(1000)
                    val now = System.nanoTime()
                    val step = (now - last) / 1_000_000
                    last = now
                    if (AudioPlayer.isPlaying.value && AudioPlayer.currentSong.value?.id == song.id) {
                        val k = key ?: log.start(song, System.currentTimeMillis()).also { key = it }
                        heard += step.coerceAtMost(2000) // the PC slept: don't count the night
                        if (heard - saved >= 10_000) { log.heard(k, heard); saved = heard }
                    }
                }
            } finally {
                key?.let { if (heard > saved) log.heard(it, heard) }
            }
        }
    }

    @Synchronized fun stop() { watching?.cancel(); watching = null }

    /** True when everything reached the server. */
    suspend fun upload(): Boolean {
        val uid = uid() ?: return true
        return runCatching { log(uid).upload(CloudClient.shared, deviceId) }
            .onFailure { println("Listening upload failed: ${it.message}") }.isSuccess
    }
}
