package com.watermelon.music

import com.watermelon.music.data.cloud.CloudClient
import com.watermelon.music.data.cloud.CloudHttpException
import com.watermelon.music.data.cloud.CloudLibrary
import com.watermelon.music.data.cloud.PendingLikes
import com.watermelon.music.data.cloud.TokenSource
import com.watermelon.music.data.listening.PlayLog
import com.watermelon.music.domain.model.Song
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assume.assumeTrue
import java.nio.file.Files
import java.time.LocalDate
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

private fun song(id: String, title: String = "T $id") = Song(id, title, "Artist", "https://img/$id.jpg", "3:00")

class PendingLikesTest {
    @Test fun `a like and unlike made offline win over the server's older list`() {
        val p = PendingLikes().like(song("new")).unlike("old")
        assertEquals(listOf("new", "keep"), p.applySongs(listOf(song("old"), song("keep"))).map { it.id })
    }

    @Test fun `unlike cancels a like that was not sent yet`() {
        val p = PendingLikes().like(song("a")).unlike("a")
        assertTrue(p.songsAdded.isEmpty()); assertEquals(setOf("a"), p.songsRemoved)
    }

    @Test fun `a change made while sending is kept`() {
        val sent = PendingLikes().like(song("a"))
        val left = sent.like(song("b")).unlike("a").minus(sent)
        assertEquals(listOf("b"), left.songsAdded.map { it.id }); assertEquals(setOf("a"), left.songsRemoved)
    }
}

class PlayLogTest {
    @Test fun `one play is one entry and survives a restart`() {
        val file = Files.createTempDirectory("wm").resolve("plays.json").toFile()
        val log = PlayLog(file)
        val key = log.start(song("a"), 1_000)
        for (ms in listOf(10_000L, 20_000L, 45_000L)) log.heard(key, ms)
        assertEquals(listOf(45_000L), PlayLog(file).all().map { it.listenedMs })
    }

    @Test fun `a broken file is kept, not overwritten`() {
        val file = Files.createTempDirectory("wm").resolve("plays.json").toFile().apply { writeText("{oops") }
        assertTrue(PlayLog(file).all().isEmpty())
        assertEquals("{oops", java.io.File(file.path + ".broken").readText())
    }
}

/** Needs `wrangler dev` with DEV_USER_ID (never the live server); skipped without WATERMELON_TEST_CLOUD. */
class LocalCloudTest {
    private val root = System.getenv("WATERMELON_TEST_CLOUD").orEmpty()
    private val cloud = CloudClient(root.ifBlank { "http://localhost:1" }, object : TokenSource {
        override suspend fun current() = "local-test"
        override suspend fun refreshed() = null
    })
    private val library = CloudLibrary(cloud)

    private fun local(test: suspend () -> Unit) {
        assumeTrue("local server only", root.startsWith("http://localhost"))
        runBlocking { test() }
    }

    @Test fun `likes and radios go up, come back and can be removed`() = local {
        val id = "t" + UUID.randomUUID().toString().take(10)
        val station = Song("st-$id", "Radio", "India", "", "LIVE", "https://stream/$id")
        val after = library.syncLikes(PendingLikes().like(song(id)).likeRadio(station), "pc-test", "test")
        assertTrue(after.songs.any { it.id == id }); assertEquals("https://stream/$id", after.radios.first { it.id == station.id }.streamUrl)
        val gone = library.syncLikes(PendingLikes().unlike(id).unlikeRadio(station.id), "pc-test", "test")
        assertTrue(gone.songs.none { it.id == id }); assertTrue(gone.radios.none { it.id == station.id })
    }

    @Test fun `a playlist can be made, filled, changed and deleted`() = local {
        val id = UUID.randomUUID().toString()
        library.create(com.watermelon.music.data.Playlist(id, "PC test", emptyList()))
        library.addSong(id, song("one")); library.addSong(id, song("sp_two")); library.addSong(id, song("one"))
        assertEquals(listOf("one", "sp_two"), library.playlists().first { it.id == id }.songs.map { it.id })
        library.removeSong(id, "one")
        assertEquals(listOf("sp_two"), library.playlists().first { it.id == id }.songs.map { it.id })
        library.delete(id)
        assertTrue(library.playlists().none { it.id == id })
        assertFailsWith<CloudHttpException> { library.addSong(id, song("x")) }
    }

    @Test fun `a playlist can be renamed, shared, copied and edited together`() = local {
        val id = UUID.randomUUID().toString()
        library.create(com.watermelon.music.data.Playlist(id, "PC share", listOf(song("one"), song("two"))))
        library.edit(id, "Renamed", "About")
        library.replaceSongs(id, listOf(song("two"), song("three")))
        val now = library.playlists().first { it.id == id }
        assertEquals("Renamed", now.name); assertEquals("About", now.description); assertEquals(listOf("two", "three"), now.songs.map { it.id })
        assertTrue(library.shareCode(id).isNotBlank())
        assertTrue(!library.setCollaborative(id, true).isNullOrBlank())
        assertTrue(library.playlists().first { it.id == id }.isCollaborative)
        assertTrue(library.members(id).single().isOwner)
        library.setCollaborative(id, false); library.delete(id)
    }

    @Test fun `one play counts once however often it is uploaded`() = local {
        val file = Files.createTempDirectory("wm").resolve("plays.json").toFile()
        val log = PlayLog(file)
        val device = UUID.randomUUID().toString()
        val today = LocalDate.now()
        suspend fun plays() = cloud.get("/v1/stats?from=$today&to=$today").jsonObject["plays"]!!.jsonPrimitive.int
        val before = plays()
        val key = log.start(song("p" + device.take(8)), System.currentTimeMillis())
        log.heard(key, 40_000); assertEquals(1, log.upload(cloud, device)); assertEquals(0, log.upload(cloud, device))
        log.heard(key, 90_000); assertEquals(1, log.upload(cloud, device))
        assertEquals(before + 1, plays())
        val skip = log.start(song("skip" + device.take(6)), System.currentTimeMillis())
        log.heard(skip, 5_000); log.upload(cloud, device)
        assertEquals(before + 1, plays())
    }
}
