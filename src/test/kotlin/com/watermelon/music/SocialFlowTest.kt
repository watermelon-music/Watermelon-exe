package com.watermelon.music

import com.watermelon.music.data.AppFiles
import com.watermelon.music.data.AuthRepository
import com.watermelon.music.data.LibraryEngine
import com.watermelon.music.data.audio.SongFiles
import com.watermelon.music.data.repository.MusicCatalogRepository
import com.watermelon.music.data.social.BlendEngine
import com.watermelon.music.data.social.SocialEngine
import com.watermelon.music.domain.model.PlaylistSource
import com.watermelon.music.domain.model.Song
import com.watermelon.music.ui.profile.Crop
import com.watermelon.music.ui.profile.cropToJpeg
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.jetbrains.skia.Surface
import org.junit.Assume.assumeTrue
import kotlin.test.*

/**
 * Two people use the app's own engines against a local server: set WATERMELON_CLOUD_URL to it,
 * WATERMELON_TEST_FRIEND to the second user's id, and APPDATA to an empty folder.
 */
class SocialFlowTest {
    private val root = System.getenv("WATERMELON_CLOUD_URL").orEmpty()
    private val friend = System.getenv("WATERMELON_TEST_FRIEND").orEmpty()
    private val http = OkHttpClient()

    private fun flow(test: suspend () -> Unit) {
        assumeTrue("local server only", root.startsWith("http://localhost") && friend.isNotBlank())
        runBlocking {
            assumeTrue(AuthRepository().checkSession())
            LibraryEngine.library.value
            delay(3000) // the engine loads the signed-in user's library
            test()
        }
    }

    private fun asFriend(method: String, path: String, body: String? = null): String =
        http.newCall(Request.Builder().url(root + path).header("x-dev-user", friend).method(method, body?.toRequestBody("application/json".toMediaType())).build())
            .execute().use { r -> r.body!!.string().also { check(r.isSuccessful) { "$path ${r.code} $it" } } }

    @Test fun `a Blend request is accepted, mixed from both, and deleted for both`() = flow {
        val songs = (1..12).joinToString(",") { """{"song_id":"friendsong$it","title":"Friend song $it","artist":"Friend artist $it","weight":3}""" }
        asFriend("PUT", "/v1/taste", """{"songs":[$songs]}""")
        (1..12).filterNot { LibraryEngine.isSongLiked("mysong$it") }.forEach { LibraryEngine.toggleLike(Song("mysong$it", "My song $it", "My artist $it", "", "3:00")) }
        LibraryEngine.sync()
        asFriend("POST", "/v1/requests/blend", """{"username":"tester one"}""")
        SocialEngine.refresh()
        val request = SocialEngine.inbox.value.incoming.single()
        assertTrue(request.isBlend); assertEquals("Friend Two", request.name)
        SocialEngine.respond(request, true).getOrThrow()
        val blend = LibraryEngine.library.value.playlists.single { it.source == PlaylistSource.BLEND }
        assertTrue(blend.songs.any { it.id.startsWith("mysong") }); assertTrue(blend.songs.any { it.id.startsWith("friendsong") })
        assertEquals("Friend Two", BlendEngine.info(blend.id)!!.partnerName)
        BlendEngine.sync(force = true).getOrThrow()
        BlendEngine.delete(blend.id).getOrThrow()
        assertTrue(LibraryEngine.library.value.playlists.none { it.source == PlaylistSource.BLEND })
        assertFalse("friendsong1\"" in asFriend("GET", "/v1/blends"))
    }

    @Test fun `friends make a playlist together and a link gives a copy`() = flow {
        LibraryEngine.createPlaylist("Together", Song("one", "One", "A", "", "3:00"))
        delay(2500)
        val p = LibraryEngine.library.value.playlists.first { it.name == "Together" }
        SocialEngine.setCollaborative(p.id, true).getOrThrow()
        SocialEngine.inviteToPlaylist(p.id, "@friend two").getOrThrow()
        assertEquals(1, SocialEngine.inbox.value.outgoing.size)
        val id = Regex(""""id":"([^"]+)"""").find(asFriend("GET", "/v1/inbox").substringAfter("incoming"))!!.groupValues[1]
        asFriend("POST", "/v1/requests/$id/respond", """{"accept":true}""")
        asFriend("POST", "/v1/playlists/${p.id}/songs", """{"songs":[{"song_id":"two","title":"Two","artist":"B"}]}""")
        LibraryEngine.sync()
        assertEquals(listOf("one", "two"), LibraryEngine.library.value.playlists.first { it.id == p.id }.songs.map { it.id })
        assertEquals(2, SocialEngine.members(p.id).getOrThrow().size)
        assertTrue(SocialEngine.inviteToBlend("nobody at all").isFailure)
        assertTrue("/playlist/${p.id}?c=" in SocialEngine.shareLink(p.id).getOrThrow())
        LibraryEngine.deletePlaylist(p.id); delay(2500)
    }

    @Test fun `playlists come in from public links`() = flow {
        for ((link, source) in listOf(
            "https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M" to PlaylistSource.SPOTIFY,
            "https://www.youtube.com/playlist?list=PLFgquLnL59alCl_2TQvOiD5Vgm1hCaGSI" to PlaylistSource.YOUTUBE,
            "https://www.jiosaavn.com/featured/trending-today/I3kvhipIy73uCJW60TJk1Q__" to PlaylistSource.JIOSAAVN
        )) {
            val r = SocialEngine.open(link)
            val p = LibraryEngine.library.value.playlists.firstOrNull { it.id == r.getOrNull()?.playlistId }
            println("IMPORT $source: ${r.exceptionOrNull()?.message ?: "${p?.name}, ${p?.songs?.size} songs, ${p?.source}"}")
        }
        assertTrue(LibraryEngine.library.value.playlists.map { it.source }.containsAll(listOf(PlaylistSource.SPOTIFY, PlaylistSource.YOUTUBE, PlaylistSource.JIOSAAVN)))
    }

    @Test fun `a song is downloaded, listed and removed`() = flow {
        val song = Song("JGwWNGJdvx8", "Shape of You", "Ed Sheeran", "", "4:24")
        val done = CompletableDeferred<Throwable?>()
        SongFiles.download(song) { done.complete(it) }
        assertNull(withTimeout(120_000) { done.await() })
        val saved = SongFiles.downloads.value.single()
        assertTrue(saved.bytes > 1_000_000); println("DOWNLOAD ${saved.bytes} bytes in ${AppFiles.dir}")
        SongFiles.remove(song); assertTrue(SongFiles.downloads.value.isEmpty())
    }

    @Test fun `a cropped photo becomes the profile photo`() = flow {
        val image = Surface.makeRasterN32Premul(300, 200).makeImageSnapshot()
        AuthRepository().uploadPhoto(cropToJpeg(image, Crop(300, 200))).getOrThrow()
        assertTrue(AuthRepository().fetchProfile().avatar_url!!.contains("/v1/avatars/"))
        AuthRepository().updateProfile("New Name", "tester one").getOrThrow()
        assertEquals("New Name", AuthRepository().fetchProfile().display_name)
    }

    @Test fun `search still works when YouTube Music refuses`() = flow {
        MusicCatalogRepository.musicAgainAt = Long.MAX_VALUE
        try {
            val found = MusicCatalogRepository().search("arijit singh songs")
            println("FALLBACK " + found.map { it.title })
            assertTrue(found.isNotEmpty())
        } finally { MusicCatalogRepository.musicAgainAt = 0 }
    }
}
