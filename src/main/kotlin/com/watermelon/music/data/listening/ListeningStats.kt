package com.watermelon.music.data.listening

// Same rules as the phone app's ListeningStats.kt; the counting itself is done by the server.

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** One play of one song, from the user's own history. */
data class Play(
    val songId: String,
    val title: String,
    val artist: String,
    val coverUrl: String?,
    val listenedMs: Long,
    val playedAt: Long
)

data class RankedSong(val songId: String, val title: String, val artist: String, val coverUrl: String?, val plays: Int, val minutes: Int)
data class RankedArtist(val name: String, val coverUrl: String?, val plays: Int, val minutes: Int, val songs: Int)

enum class DayPart(val label: String, val persona: String, val blurb: String) {
    MORNING("Mornings", "Early Bird", "Most of your music happens before noon."),
    AFTERNOON("Afternoons", "Daydreamer", "Your soundtrack peaks in the afternoon."),
    EVENING("Evenings", "Sunset Listener", "You press play when the sun goes down."),
    NIGHT("Late nights", "Night Owl", "Your best listening happens after 9 pm.")
}

/** Everything the stats screen and the Recap show for one time range. */
data class ListeningSummary(
    val from: LocalDate,
    val to: LocalDate,
    val minutes: Int,
    val plays: Int,
    val uniqueSongs: Int,
    val uniqueArtists: Int,
    val activeDays: Int,
    val longestStreak: Int,
    val topSongs: List<RankedSong>,
    val topArtists: List<RankedArtist>,
    /** Minutes per month (12 values, Jan..Dec) when the range is a year; per day otherwise. */
    val buckets: List<Int>,
    val dayPart: DayPart?,
    /** Share of listening minutes per day part, 0..100. */
    val dayPartShare: Map<DayPart, Int>,
    val busiestDay: LocalDate?,
    val busiestDayMinutes: Int,
    val firstPlay: Play?,
    /** % of minutes that went to the top 5 artists (0..100). */
    val topFiveArtistShare: Int,
    /** % of songs played only once: high = explorer, low = loyal. */
    val discoveryShare: Int,
    /** Set when part of [minutes] and [plays] is older than the song-by-song history. */
    val older: OlderListening? = null
) {
    val isEmpty: Boolean get() = plays == 0
    val hasEnoughForRecap: Boolean get() = plays >= 5 && minutes >= 10
    val listenerType: String get() = when {
        discoveryShare >= 70 -> "Explorer"
        topFiveArtistShare >= 60 -> "Loyal Fan"
        else -> "All-Rounder"
    }
}

/** Account totals kept by the leaderboard since [since]; there is no song list behind them. */
data class AccountTotals(val minutes: Int, val entries: Int, val longestStreak: Int, val since: LocalDate)

/** Songs, artists and days are known only from [songsFrom]. */
data class OlderListening(val songsFrom: LocalDate)

object ListeningStats {

    /**
     * Two counts exist for a year: the plays with their songs, and the account's totals (leaderboard).
     * The bigger one is shown, so listening from before songs were saved isn't missing. Only for the
     * current year (or the one that just ended) and only when the whole total belongs to it.
     */
    fun withAccountTotals(s: ListeningSummary, totals: AccountTotals?, today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): ListeningSummary {
        val year = s.from.year
        val wholeYear = s.from.dayOfYear == 1 && s.to == s.from.withDayOfYear(s.from.lengthOfYear())
        val stillThatYear = today.year == year || today == LocalDate.of(year + 1, 1, 1)
        if (totals == null || !wholeYear || !stillThatYear || totals.since.year != year) return s
        return s.copy(
            minutes = maxOf(s.minutes, totals.minutes),
            plays = maxOf(s.plays, totals.entries),
            longestStreak = maxOf(s.longestStreak, totals.longestStreak),
            // The two are counted differently; a few minutes apart is not missing history.
            older = if (totals.minutes - s.minutes < MISSING_MINUTES) null else OlderListening(songsFrom(s.firstPlay, today, zone))
        )
    }

    /** The day the song-by-song history starts. */
    fun songsFrom(first: Play?, today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): LocalDate =
        first?.takeIf { it.playedAt > 0 }?.let { Instant.ofEpochMilli(it.playedAt).atZone(zone).toLocalDate() } ?: today

    private const val MISSING_MINUTES = 15

    /** Monday..Sunday week containing [day]. */
    fun weekOf(day: LocalDate): Pair<LocalDate, LocalDate> {
        val start = day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        return start to start.plusDays(6)
    }
}
