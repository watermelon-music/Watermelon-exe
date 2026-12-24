package com.watermelon.music

import com.watermelon.music.data.HeardSong
import com.watermelon.music.data.HomeTaste
import com.watermelon.music.data.Updater
import com.watermelon.music.data.repository.ArtistCatalog
import com.watermelon.music.navigation.NavController
import com.watermelon.music.navigation.Screen
import com.watermelon.music.ui.home.Announcement
import com.watermelon.music.ui.profile.Crop
import com.watermelon.music.ui.profile.cropToJpeg
import org.jetbrains.skia.Image
import org.jetbrains.skia.Surface
import java.time.Instant
import kotlin.test.*

class AppRulesTest {
    @Test fun `only a higher version is an update`() {
        assertTrue(Updater.isNewer("v1.2.0", "1.0.0")); assertTrue(Updater.isNewer("v1.10.0", "1.9.9"))
        assertFalse(Updater.isNewer("v1.2.0", "1.2.0")); assertFalse(Updater.isNewer("v1.1.0", "1.2.0"))
    }

    @Test fun `an artist has one name`() {
        assertEquals("DIVINE", ArtistCatalog.mainName("DIVINE - Topic")); assertEquals("Eminem", ArtistCatalog.mainName("EminemVEVO"))
        assertEquals("Arijit Singh", ArtistCatalog.mainName("Arijit Singh, Pritam"))
    }

    @Test fun `favourite artists follow minutes heard, recent ones count double`() {
        val now = Instant.parse("2026-12-24T10:00:00Z")
        fun heard(artist: String, minutes: Int, day: String) = HeardSong(artist + day, "t", artist, null, minutes * 60_000L, "${day}T10:00:00Z")
        val plays = listOf(heard("Old", 5, "2026-11-01"), heard("New", 3, "2026-12-23"), heard("Skipped", 0, "2026-12-23"))
        assertEquals(listOf("New", "Old"), HomeTaste.favouriteArtists(plays, emptyList(), now))
    }

    @Test fun `a photo crop never leaves the picture and is a square JPEG`() {
        val c = Crop(400, 200, 2f, 9f, -9f).inside()
        assertEquals(0f, c.left, 0.01f); assertEquals(100f, c.top, 0.01f); assertEquals(100f, c.side)
        val photo = Surface.makeRasterN32Premul(400, 200).makeImageSnapshot()
        val jpeg = cropToJpeg(photo, c)
        assertEquals(listOf(0xff, 0xd8, 0xff), jpeg.take(3).map { it.toInt() and 0xff })
        Image.makeFromEncoded(jpeg).let { assertEquals(640 to 640, it.width to it.height) }
    }

    @Test fun `old news and commands for the phone are not shown`() {
        val now = Instant.parse("2026-12-24T10:00:00Z")
        assertTrue(Announcement(1, "New songs", "2026-12-23T10:00:00+00:00").isNews(now))
        assertFalse(Announcement(2, "[REFRESH] Clear", "2026-12-23T10:00:00+00:00").isNews(now))
        assertFalse(Announcement(3, "Old", "2026-10-23T10:00:00+00:00").isNews(now))
    }

    @Test fun `back never leads to the other side of signing in`() {
        val nav = NavController(Screen.Splash)
        nav.navigate(Screen.Home); assertFalse(nav.popBackStack())
        nav.navigate(Screen.Radio); assertTrue(nav.popBackStack()); assertEquals(Screen.Home, nav.currentScreen)
        nav.navigate(Screen.Login); assertFalse(nav.popBackStack())
    }
}
