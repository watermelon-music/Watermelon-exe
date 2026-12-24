package com.watermelon.music.data.listening

import com.watermelon.music.data.AppFiles
import com.watermelon.music.data.cloud.CloudClient
import com.watermelon.music.domain.model.Song
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.time.Instant
import java.time.ZoneId

@Serializable
data class PlayEntry(
    val playedAt: Long, val songId: String, val title: String, val artist: String,
    val coverUrl: String? = null, val listenedMs: Long = 0, val sent: Boolean = false
)

/**
 * One user's plays on this PC. Saved to disk first and uploaded every 6 hours, like the phone app.
 * One entry per play, and only time actually heard is counted.
 */
class PlayLog(private val file: File, private val zone: ZoneId = ZoneId.systemDefault()) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val uploading = Mutex()
    private var entries: List<PlayEntry> = load()

    private fun load(): List<PlayEntry> {
        if (!file.exists()) return emptyList()
        return runCatching { json.decodeFromString<List<PlayEntry>>(file.readText()) }.getOrElse {
            // Keep the unreadable file for a look instead of writing over it.
            file.copyTo(File(file.path + ".broken"), overwrite = true)
            emptyList()
        }
    }

    @Synchronized fun all(): List<PlayEntry> = entries

    /** Starts a play and returns its key for [heard]. */
    @Synchronized fun start(song: Song, at: Long): Long {
        val key = maxOf(at, (entries.lastOrNull()?.playedAt ?: 0L) + 1)
        entries = entries + PlayEntry(key, song.id, song.title, song.artist, song.thumbnail.ifBlank { null })
        return key
    }

    @Synchronized fun heard(key: Long, totalMs: Long) {
        entries = entries.map { if (it.playedAt == key && totalMs > it.listenedMs) it.copy(listenedMs = totalMs, sent = false) else it }
        save()
    }

    /** Sends plays the server doesn't have yet. Sending one twice is harmless: it is keyed by its start time. */
    suspend fun upload(cloud: CloudClient, deviceId: String): Int = uploading.withLock {
        var sent = 0
        all().filter { !it.sent && it.listenedMs > 0 }.chunked(1000).forEach { part ->
            cloud.post("/v1/listen/upload", buildJsonObject {
                put("device_id", deviceId)
                put("plays", buildJsonArray {
                    part.forEach { p ->
                        val at = Instant.ofEpochMilli(p.playedAt).atZone(zone)
                        add(buildJsonObject {
                            put("played_at", Instant.ofEpochMilli(p.playedAt).toString())
                            put("day", at.toLocalDate().toString())
                            put("part", dayPart(at.hour))
                            put("song_id", p.songId); put("title", p.title); put("artist", p.artist)
                            p.coverUrl?.let { put("cover_url", it) }
                            put("listened_ms", p.listenedMs)
                            put("skipped", p.listenedMs < MIN_PLAY_MS)
                        })
                    }
                })
            })
            markSent(part)
            sent += part.size
        }
        sent
    }

    @Synchronized private fun markSent(part: List<PlayEntry>) {
        val done = part.toSet()
        // A play that grew during the upload differs from what was sent, so it goes again next time.
        entries = entries.map { if (it in done) it.copy(sent = true) else it }
        save()
    }

    private fun save() = AppFiles.write(file, json.encodeToString(entries))

    companion object {
        const val MIN_PLAY_MS = 30_000L

        /** 0 morning, 1 afternoon, 2 evening, 3 night: same hours as the phone app. */
        fun dayPart(hour: Int) = when (hour) { in 5..11 -> 0; in 12..16 -> 1; in 17..20 -> 2; else -> 3 }
    }
}
