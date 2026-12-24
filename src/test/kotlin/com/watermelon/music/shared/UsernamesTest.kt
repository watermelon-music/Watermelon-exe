package com.watermelon.music.shared

import com.watermelon.music.data.lyrics.*
import com.watermelon.music.data.queue.*

import com.watermelon.music.domain.importer.PlaylistLinks
import com.watermelon.music.domain.importer.Usernames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UsernamesTest {
    @Test
    fun `usernames with or without @ are accepted`() {
        assertTrue(Usernames.looksLikeUsername("@ishu_12"))
        assertTrue(Usernames.looksLikeUsername(" riya.music "))
        assertEquals("ishu_12", Usernames.clean(" @ishu_12 "))
        // Sign-up allows spaces, so inviting must too.
        assertTrue(Usernames.looksLikeUsername("@Riya Sharma"))
    }

    @Test
    fun `links and sentences are not usernames`() {
        assertFalse(Usernames.looksLikeUsername("https://watermelon-api-oxx2.onrender.com/blend/x"))
        assertFalse(Usernames.looksLikeUsername("this is my best friend ever"))
        assertFalse(Usernames.looksLikeUsername("watermelon://blend/abc"))
        assertFalse(Usernames.looksLikeUsername("a"))
        // A username is never mistaken for a Blend link.
        assertNull(PlaylistLinks.blendPartnerId("ishu_12"))
    }
}
