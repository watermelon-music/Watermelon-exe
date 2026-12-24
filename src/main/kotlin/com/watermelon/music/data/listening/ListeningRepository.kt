package com.watermelon.music.data.listening

import com.watermelon.music.data.AuthRepository
import com.watermelon.music.data.cloud.CloudClient
import com.watermelon.music.data.cloud.CloudSignedOutException
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime

/** Stats from Cloudflare, worked out from everything played on this PC and on the user's phones. */
class ListeningRepository(private val cloud: CloudClient = CloudClient.shared, private val auth: AuthRepository = AuthRepository()) {

    /** Sends this PC's newest plays first. [monthly] = 12 month buckets, otherwise one per day. */
    suspend fun summary(from: LocalDate, to: LocalDate, monthly: Boolean): ListeningSummary {
        ListeningTracker.upload()
        val summary = ask(from, to).toSummary(from, to, monthly)
        return if (monthly) ListeningStats.withAccountTotals(summary, accountTotals()) else summary
    }

    /** The year's Recap. The server makes it once and keeps it, so every device shows the same numbers. */
    suspend fun recap(year: Int): ListeningSummary {
        ListeningTracker.upload()
        val dto = cloud.json.decodeFromJsonElement(CloudSummary.serializer(), cloud.get("/v1/recap?year=$year"))
        val summary = dto.toSummary(LocalDate.of(year, 1, 1), LocalDate.of(year, 12, 31), monthly = true)
        return if (dto.final) summary else ListeningStats.withAccountTotals(summary, accountTotals())
    }

    /** Every date with music on it. */
    suspend fun listenedDays(): Set<LocalDate> =
        ask(LocalDate.of(1970, 1, 1), LocalDate.now()).days.filter { it.plays > 0 }.mapTo(HashSet()) { LocalDate.parse(it.day) }

    private suspend fun ask(from: LocalDate, to: LocalDate) =
        cloud.json.decodeFromJsonElement(CloudSummary.serializer(), cloud.get("/v1/stats?from=$from&to=$to"))

    private suspend fun accountTotals(): AccountTotals? {
        val p = auth.fetchProfile()
        val since = p.created_at?.let { runCatching { OffsetDateTime.parse(it).toLocalDate() }.getOrNull() } ?: return null
        return AccountTotals((p.minutes_listened ?: 0.0).toInt(), p.songs_played ?: 0, p.longest_streak ?: 0, since)
    }
}

/** What to tell the user when stats can't be loaded. */
fun statsProblem(e: Throwable): String = if (e is CloudSignedOutException) "Sign in to see your listening." else "Couldn't reach Watermelon. Check your internet and try again."

@Serializable
internal data class CloudSong(val song_id: String, val title: String = "", val artist: String = "", val cover_url: String? = null, val plays: Int = 0, val minutes: Int = 0)
@Serializable
internal data class CloudArtist(val name: String, val cover_url: String? = null, val plays: Int = 0, val minutes: Int = 0, val songs: Int = 0)
@Serializable
internal data class CloudDay(val day: String, val minutes: Int = 0, val plays: Int = 0)
@Serializable
internal data class CloudBusiest(val day: String, val minutes: Int = 0)
@Serializable
internal data class CloudFirst(val song_id: String, val title: String = "", val artist: String = "", val cover_url: String? = null, val at: String? = null)

@Serializable
internal data class CloudSummary(
    val minutes: Int = 0,
    val plays: Int = 0,
    val unique_songs: Int = 0,
    val unique_artists: Int = 0,
    val active_days: Int = 0,
    val longest_streak: Int = 0,
    val top_songs: List<CloudSong> = emptyList(),
    val top_artists: List<CloudArtist> = emptyList(),
    val months: List<Int> = emptyList(),
    val days: List<CloudDay> = emptyList(),
    val day_part: String? = null,
    val day_part_share: Map<String, Int> = emptyMap(),
    val busiest_day: CloudBusiest? = null,
    val first_song: CloudFirst? = null,
    val top_five_artist_share: Int = 0,
    val discovery_share: Int = 0,
    /** Recap only: some listening is older than the song list. */
    val older: Boolean = false,
    /** Recap only: these numbers don't change any more. */
    val final: Boolean = false
) {
    fun toSummary(from: LocalDate, to: LocalDate, monthly: Boolean): ListeningSummary {
        fun part(s: String?) = when (s) {
            "morning" -> DayPart.MORNING; "afternoon" -> DayPart.AFTERNOON
            "evening" -> DayPart.EVENING; "night" -> DayPart.NIGHT; else -> null
        }
        val perDay = days.associate { it.day to it.minutes }
        val buckets = if (monthly) (0 until 12).map { months.getOrElse(it) { 0 } }
            else generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(to) }.map { perDay[it.toString()] ?: 0 }.toList()
        val first = first_song?.let { f ->
            Play(f.song_id, f.title, f.artist, f.cover_url, 0, f.at?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0)
        }
        return ListeningSummary(
            from = from, to = to, minutes = minutes, plays = plays, uniqueSongs = unique_songs, uniqueArtists = unique_artists,
            activeDays = active_days, longestStreak = longest_streak,
            topSongs = top_songs.map { RankedSong(it.song_id, it.title, it.artist, it.cover_url, it.plays, it.minutes) },
            topArtists = top_artists.map { RankedArtist(it.name, it.cover_url, it.plays, it.minutes, it.songs) },
            buckets = buckets,
            dayPart = part(day_part),
            dayPartShare = DayPart.values().associateWith { p -> day_part_share[p.name.lowercase()] ?: 0 },
            busiestDay = busiest_day?.let { runCatching { LocalDate.parse(it.day) }.getOrNull() },
            busiestDayMinutes = busiest_day?.minutes ?: 0,
            firstPlay = first,
            topFiveArtistShare = top_five_artist_share,
            discoveryShare = discovery_share,
            older = if (older) OlderListening(ListeningStats.songsFrom(first)) else null
        )
    }
}
