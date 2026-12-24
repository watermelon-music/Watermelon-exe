package com.watermelon.music

import com.watermelon.music.ui.player.DevicePicker
import com.watermelon.music.ui.player.BottomPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import com.watermelon.music.data.devices.DeviceLink
import com.watermelon.music.data.devices.LinkSong
import com.watermelon.music.data.devices.LinkState
import com.watermelon.music.data.devices.ThisDevice
import com.watermelon.music.data.AppSettings
import com.watermelon.music.data.LibraryEngine
import com.watermelon.music.domain.model.Song
import com.watermelon.music.ui.auth.AuthViewModel
import com.watermelon.music.ui.components.AppUi
import com.watermelon.music.ui.player.FullScreenPlayerScreen
import com.watermelon.music.navigation.NavController
import com.watermelon.music.navigation.Screen
import com.watermelon.music.ui.artist.ArtistScreen
import com.watermelon.music.ui.components.RightPanel
import com.watermelon.music.ui.components.Sidebar
import com.watermelon.music.ui.home.HomeScreen
import com.watermelon.music.ui.home.HomeViewModel
import com.watermelon.music.ui.leaderboard.LeaderboardScreen
import com.watermelon.music.ui.library.*
import com.watermelon.music.ui.player.PlayerViewModel
import com.watermelon.music.ui.premium.PremiumScreen
import com.watermelon.music.ui.profile.ProfileScreen
import com.watermelon.music.ui.radio.RadioScreen
import com.watermelon.music.ui.search.SearchScreen
import com.watermelon.music.ui.settings.SettingsScreen
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.watermelon.music.data.AuthRepository
import com.watermelon.music.data.listening.AccountTotals
import com.watermelon.music.data.listening.ListeningStats
import com.watermelon.music.data.listening.ListeningSummary
import com.watermelon.music.ui.listening.ListeningStatsScreen
import com.watermelon.music.ui.listening.RecapScreen
import com.watermelon.music.ui.listening.RecapSeason
import com.watermelon.music.data.SupabaseModule
import io.github.jan.supabase.gotrue.auth
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Columns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assume.assumeTrue
import java.io.File
import java.time.LocalDate
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RecapRulesTest {
    private fun year(y: Int) = ListeningSummary(
        LocalDate.of(y, 1, 1), LocalDate.of(y, 12, 31), 20, 9, 5, 4, 2, 2, emptyList(), emptyList(), List(12) { 0 },
        null, emptyMap(), null, 0, null, 0, 0
    )
    private val totals = AccountTotals(681, 3394, 6, LocalDate.of(2026, 6, 1))

    @Test fun `2026 shows the bigger account totals, 2027 only counted plays`() {
        assertEquals(3394, ListeningStats.withAccountTotals(year(2026), totals, LocalDate.of(2026, 12, 24)).plays)
        assertEquals(3394, ListeningStats.withAccountTotals(year(2026), totals, LocalDate.of(2027, 1, 1)).plays)
        assertEquals(9, ListeningStats.withAccountTotals(year(2027), totals, LocalDate.of(2027, 12, 5)).plays)
    }

    @Test fun `the Recap shows from 15 December to 1 January`() {
        assertTrue(RecapSeason.isRecapSeason(LocalDate.of(2026, 12, 15))); assertTrue(RecapSeason.isRecapSeason(LocalDate.of(2027, 1, 1)))
        assertFalse(RecapSeason.isRecapSeason(LocalDate.of(2027, 1, 2))); assertFalse(RecapSeason.isRecapSeason(LocalDate.of(2026, 12, 14)))
        assertEquals(2026, RecapSeason.recapYear(LocalDate.of(2027, 1, 1)))
    }
}

private val LYRICS_SONG = Song("JGwWNGJdvx8", "Shape of You", "Ed Sheeran", "https://i.ytimg.com/vi/JGwWNGJdvx8/hqdefault.jpg", "4:24")

/** Draws the real screens to PNG files, signed in as this PC's user; skipped without WATERMELON_TEST_SHOTS. */
@OptIn(ExperimentalComposeUiApi::class)
class ScreenShots {
    private val out = System.getenv("WATERMELON_TEST_SHOTS")

    private fun shoot(name: String, seconds: List<Int>, height: Int, screen: @Composable () -> Unit) {
        assumeTrue(out != null)
        // Like the real window, without the picture cache on disk: an open Watermelon has it locked.
        coil3.SingletonImageLoader.setSafe { c -> coil3.ImageLoader.Builder(c).components { add(coil3.network.okhttp.OkHttpNetworkFetcherFactory()) }.diskCache(null).build() }
        assumeTrue("signed in", runBlocking { AuthRepository().checkSession() })
        // Everything on the interface thread, like the real window.
        fun <T> ui(block: () -> T): T { var r: Result<T>? = null; SwingUtilities.invokeAndWait { r = runCatching(block) }; return r!!.getOrThrow() }
        val scene = ui { ImageComposeScene(1600, height, Density(1f), Dispatchers.Main) { screen() } }
        val start = System.nanoTime()
        var next = 0
        while (next < seconds.size) {
            val now = System.nanoTime() - start
            val png = ui { scene.render(now).takeIf { now / 1_000_000_000 >= seconds[next] }?.encodeToData()?.bytes }
            if (png != null) File(out, "$name-${seconds[next++]}s.png").writeBytes(png)
            Thread.sleep(30)
        }
        ui { scene.close() }
    }

    /** The app's Supabase key works for a signed-in user, and shows only their own profile. */
    @Test fun `signed in user reads only their own profile`() {
        assumeTrue(out != null)
        runBlocking {
            assumeTrue(AuthRepository().checkSession())
            val auth = SupabaseModule.client.auth
            val me = auth.retrieveUserForCurrentSession().id
            val rows = Json.parseToJsonElement(SupabaseModule.client.postgrest.from("profiles").select(Columns.list("id")).data).jsonArray
            assertEquals(listOf(me), rows.map { it.jsonObject["id"]!!.jsonPrimitive.content })
        }
    }

    private val player by lazy { PlayerViewModel() }
    private val nav = NavController(Screen.Home)

    @Test fun home() = shoot("home", listOf(6, 60), 2600) { HomeScreen(remember { HomeViewModel() }, player, nav) }
    /** The whole window with a song playing silently (under 30 seconds, so it doesn't count as a play), then lyrics and dialogs. */
    @Test fun window() {
        assumeTrue(out != null)
        val volume = AppSettings.value.volume
        try {
            val app: @Composable () -> Unit = { App(player, remember { AuthViewModel() }, remember { HomeViewModel() }, nav, "", {}, {}) }
            shoot("app-start", listOf(6), 900, app)
            player.setVolume(0f)
            player.playSong(LYRICS_SONG, listOf(LYRICS_SONG))
            shoot("app-playing", listOf(22), 900, app)
            player.seek(0.3f)
            shoot("lyrics-seek", listOf(4), 900) { FullScreenPlayerScreen(player) {} }
            println("AT ${player.currentPositionMs.value} of ${player.durationMs.value}: ${player.lyrics.value.lyrics?.timedFor(player.durationMs.value)?.filter { it.startMs in 70_000..90_000 }}")
            player.togglePlayPause()
            shoot("lyrics", listOf(3), 900) { FullScreenPlayerScreen(player) {} }
            val open = listOf<Pair<String, () -> Unit>>(
                "menu" to { AppUi.menuFor = LYRICS_SONG }, "addto" to { AppUi.addToPlaylist = LYRICS_SONG }, "import" to { AppUi.importing = true },
                "blend" to { AppUi.blending = true }, "inbox" to { AppUi.inboxOpen = true }, "create" to { AppUi.creating = true }
            )
            for ((name, show) in open) { AppUi.closeAll(); show(); shoot("dialog-$name", listOf(3), 900, app) }
        } finally {
            AppUi.closeAll()
            AppSettings.change { it.copy(volume = volume) }
        }
    }

    @Test fun library() = shoot("library", listOf(8), 900) { LibraryScreen(player, nav) }
    @Test fun playlist() = shoot("playlist", listOf(10), 900) {
        val id = LibraryEngine.library.collectAsState().value.playlists.firstOrNull()?.id
        if (id != null) PlaylistScreen(id, player, nav)
    }
    @Test fun liked() = shoot("liked", listOf(8), 900) { LikedSongsScreen(player) }
    @Test fun downloads() = shoot("downloads", listOf(2), 900) { DownloadsScreen(player) }
    @Test fun search() = shoot("search", listOf(12), 900) { SearchScreen(player, nav, "arijit singh") {} }
    @Test fun artist() = shoot("artist", listOf(20), 1000) { ArtistScreen(Screen.Artist("Arijit Singh"), player) }
    @Test fun radio() = shoot("radio", listOf(20), 2300) { RadioScreen(player) }
    @Test fun leaderboard() = shoot("leaderboard", listOf(10), 900) { LeaderboardScreen() }
    @Test fun settings() = shoot("settings", listOf(2), 1000) { SettingsScreen(player, nav) {} }
    @Test fun premium() = shoot("premium", listOf(8), 900) { PremiumScreen() }
    @Test fun profile() = shoot("profile", listOf(8), 1000) { ProfileScreen(nav) }
    @Test fun queue() {
        assumeTrue(out != null)
        val volume = AppSettings.value.volume
        try {
            player.setVolume(0f)
            val songs = LibraryEngine.library.value.likedSongs.take(8).ifEmpty { listOf(LYRICS_SONG) }
            shoot("queue", listOf(8), 900) {
                LaunchedEffect(Unit) { player.playSong(songs[songs.size / 3], songs); player.togglePlayPause() }
                RightPanel(player) {}
            }
        } finally { player.stop(); AppSettings.change { it.copy(volume = volume) } }
    }
    /** The player bar and the device list while a phone plays; needs a local watermelon-cloud (WATERMELON_TEST_HUB). */
    @Test fun devices() {
        val hub = System.getenv("WATERMELON_TEST_HUB")
        assumeTrue(out != null && hub != null)
        val user = java.util.UUID.randomUUID().toString()
        val http = okhttp3.OkHttpClient.Builder().addInterceptor { it.proceed(it.request().newBuilder().header("x-dev-user", user).build()) }.build()
        fun link(name: String, kind: String) = DeviceLink(http, hub!!, ThisDevice(name, name, kind)) { "dev" }
        val scope = CoroutineScope(Dispatchers.Main)
        val pc = PlayerViewModel(link("SATYAM-PC", "pc"))
        val phone = link("Galaxy S25 Ultra", "phone").also { it.start(scope) }
        try {
            shoot("devices-bar", listOf(4), 120) {
                LaunchedEffect(Unit) {
                    delay(2000)
                    phone.publish(LinkState(LinkSong("s", LYRICS_SONG.title, LYRICS_SONG.artist, LYRICS_SONG.thumbnail, 264_000), 80_000, true, 0.6f, next = true, previous = true))
                }
                BottomPlayer(pc, false, {}, {}, {})
            }
            pc.remote.control("Galaxy S25 Ultra")
            shoot("devices-list", listOf(3), 500) { DevicePicker(pc) {} }
        } finally { scope.cancel() }
    }
    @Test fun sidebar() = shoot("sidebar", listOf(6), 900) { Sidebar(nav) }

    @Test fun stats() = shoot("stats", listOf(12), 1900) { ListeningStatsScreen {} }
    @Test fun recap() = shoot("recap", listOf(12, 18, 25, 32, 38, 75), 900) { RecapScreen {} }
}
