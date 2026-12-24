package com.watermelon.music

import androidx.compose.runtime.Composable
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

    @Test fun `the Recap shows from 1 December to 1 January`() {
        assertTrue(RecapSeason.isRecapSeason(LocalDate.of(2026, 12, 1))); assertTrue(RecapSeason.isRecapSeason(LocalDate.of(2027, 1, 1)))
        assertFalse(RecapSeason.isRecapSeason(LocalDate.of(2027, 1, 2))); assertFalse(RecapSeason.isRecapSeason(LocalDate.of(2026, 11, 30)))
        assertEquals(2026, RecapSeason.recapYear(LocalDate.of(2027, 1, 1)))
    }
}

/** Draws the real screens to PNG files, signed in as this PC's user; skipped without WATERMELON_TEST_SHOTS. */
@OptIn(ExperimentalComposeUiApi::class)
class ScreenShots {
    private val out = System.getenv("WATERMELON_TEST_SHOTS")

    private fun shoot(name: String, seconds: List<Int>, height: Int, screen: @Composable () -> Unit) {
        assumeTrue(out != null)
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

    @Test fun stats() = shoot("stats", listOf(12), 1900) { ListeningStatsScreen {} }
    @Test fun recap() = shoot("recap", listOf(12, 18, 25, 32, 38, 75), 900) { RecapScreen {} }
}
