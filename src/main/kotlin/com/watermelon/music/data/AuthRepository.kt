package com.watermelon.music.data

import io.github.jan.supabase.gotrue.auth
import io.github.jan.supabase.gotrue.SessionStatus
import io.github.jan.supabase.gotrue.providers.builtin.Email
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody

class AuthRepository {
    private val client = SupabaseModule.client
    private val cloud = com.watermelon.music.data.cloud.CloudClient.shared

    suspend fun signIn(emailParam: String, passwordParam: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            client.auth.signInWith(Email) {
                email = emailParam
                password = passwordParam
            }
            Unit
        }
    }

    suspend fun signUp(username: String, emailParam: String, passwordParam: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            client.auth.signUpWith(Email) {
                email = emailParam
                password = passwordParam
                data = buildJsonObject {
                    put("username", username)
                    put("display_name", username)
                }
            }
            Unit
        }
    }

    suspend fun resetPassword(emailParam: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            client.auth.resetPasswordForEmail(emailParam)
            Unit
        }
    }

    suspend fun resendVerificationEmail(emailParam: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val httpClient = okhttp3.OkHttpClient()
            val json = buildJsonObject { put("type", "signup"); put("email", emailParam) }.toString()
            val mediaType = "application/json; charset=utf-8".toMediaTypeOrNull()
            val jsonBody = json.toRequestBody(mediaType)
            val request = okhttp3.Request.Builder()
                .url("${client.supabaseUrl}/auth/v1/resend")
                .addHeader("apikey", client.supabaseKey)
                .post(jsonBody)
                .build()
            val response = httpClient.newCall(request).execute()
            if (!response.isSuccessful) {
                throw IllegalStateException("Resend failed: ${response.code}")
            }
            Unit
        }
    }

    suspend fun isEmailVerified(): Boolean = withContext(Dispatchers.IO) {
        val user = client.auth.currentUserOrNull()
        user?.emailConfirmedAt != null
    }

    suspend fun getCurrentUserEmail(): String? = withContext(Dispatchers.IO) {
        client.auth.currentUserOrNull()?.email
    }

    suspend fun getCurrentUserPhone(): String? = withContext(Dispatchers.IO) {
        client.auth.currentUserOrNull()?.phone
    }

    suspend fun getCurrentUserId(): String? = withContext(Dispatchers.IO) {
        client.auth.currentUserOrNull()?.id
    }

    @Serializable
    data class ProfileRow(
        val id: String? = null,
        val email: String? = null,
        val username: String? = null,
        val display_name: String? = null,
        val bio: String? = null,
        val avatar_url: String? = null,
        val banner_url: String? = null,
        val plan: String? = "FREE",
        val plan_expires_at: String? = null,
        val is_banned: Boolean? = false,
        val is_premium: Boolean? = false,
        val is_admin: Boolean? = false,
        val is_verified: Boolean? = false,
        // Gamification fields — all stored directly in profiles table
        val xp_total: Int? = 0,
        val xp_level: Int? = 1,
        val rank_tier: String? = null,
        val creator_level: Int? = 1,
        val points: Int? = 0,
        // Listening stats — stored directly in profiles table
        val songs_played: Int? = 0,
        val songs_completed: Int? = 0,
        val hours_listened: Double? = 0.0,
        val minutes_listened: Double? = 0.0,
        // Social counts
        val follower_count: Int? = 0,
        val following_count: Int? = 0,
        val total_plays: Int? = 0,
        val like_count: Int? = 0,
        // Streak
        val streak_days: Int? = 0,
        val longest_streak: Int? = 0,
        // Discovery
        val artists_discovered: Int? = 0,
        val playlists_created: Int? = 0,
        val liked_songs_count: Int? = 0,
        val created_at: String? = null
    )

    /** The signed-in user's profile from Cloudflare. Throws when it can't be loaded. */
    suspend fun fetchProfile(): ProfileRow {
        val row = cloud.json.decodeFromJsonElement(ProfileRow.serializer(), cloud.get("/v1/profile"))
        return row.copy(is_premium = GamificationEngine.isPremium(row.plan))
    }

    /** Changes the name and username; a refusal says why. */
    suspend fun updateProfile(displayName: String, username: String): Result<Unit> = runCatching {
        cloud.patch("/v1/profile", buildJsonObject {
            put("display_name", displayName)
            put("username", username)
        })
        Unit
    }

    private val broadcastsFile = java.io.File(System.getProperty("user.home"), ".watermelon/broadcast_favorites.json")
    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

    fun fetchFavoriteBroadcasts(): List<com.watermelon.music.domain.model.Song> {
        return try {
            if (broadcastsFile.exists()) {
                val text = broadcastsFile.readText()
                if (text.isNotBlank()) {
                    json.decodeFromString<List<com.watermelon.music.domain.model.Song>>(text)
                } else emptyList()
            } else emptyList()
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun saveFavoriteBroadcasts(broadcasts: List<com.watermelon.music.domain.model.Song>) {
        try {
            if (!broadcastsFile.parentFile.exists()) {
                broadcastsFile.parentFile.mkdirs()
            }
            broadcastsFile.writeText(json.encodeToString(kotlinx.serialization.builtins.ListSerializer(com.watermelon.music.domain.model.Song.serializer()), broadcasts))
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    suspend fun getCurrentAccessToken(): String? = withContext(Dispatchers.IO) {
        client.auth.currentSessionOrNull()?.accessToken
    }

    suspend fun deleteAccount(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val uid = getCurrentUserId()
            var code = try { requestDeletion() } catch (e: java.io.IOException) {
                throw IllegalStateException("Couldn't reach the server, so your account was not confirmed as deleted. Check your connection and try again.")
            }
            if (code == 401) {
                // The login may only be out of date: renew it and ask once more.
                runCatching { client.auth.refreshCurrentSession() }
                code = requestDeletion()
            }
            check(code in 200..299) { "Your account wasn't deleted (error $code). Please try again." }

            // Sign out locally to clear session cache
            try {
                client.auth.signOut()
            } catch (e: Exception) {
                client.auth.clearSession()
            }
            listOf("library", "home", "plays").forEach { AppFiles.file("$it-$uid.json").delete() }
            Unit
        }
    }

    /** Asks the server to delete the signed-in account; returns the HTTP status. */
    private fun requestDeletion(): Int {
        val token = client.auth.currentSessionOrNull()?.accessToken ?: throw IllegalStateException("Sign in again to delete your account.")
        val request = okhttp3.Request.Builder().url("$API_URL/auth/delete-user").addHeader("Authorization", "Bearer $token").delete().build()
        // The server can take a minute to wake up.
        val http = okhttp3.OkHttpClient.Builder().callTimeout(90, java.util.concurrent.TimeUnit.SECONDS).readTimeout(90, java.util.concurrent.TimeUnit.SECONDS).build()
        return http.newCall(request).execute().use { it.code }
    }

    /** Puts a new profile photo (a JPEG) in place of the old one. */
    suspend fun uploadPhoto(jpeg: ByteArray): Result<Unit> = runCatching { cloud.putJpeg("/v1/profile/avatar", jpeg); Unit }

    suspend fun signOut(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            try {
                client.auth.signOut()
            } catch (e: Exception) {
                client.auth.clearSession()
            }
            Unit
        }
    }

    fun isAuthenticated(): Flow<Boolean> {
        return client.auth.sessionStatus.map { status ->
            status is SessionStatus.Authenticated
        }
    }

    /** Waits for the saved login to be read from disk, then says whether there is one. */
    suspend fun checkSession(): Boolean {
        client.auth.sessionStatus.first { it !is SessionStatus.LoadingFromStorage }
        return client.auth.currentSessionOrNull() != null
    }

    companion object {
        internal val API_URL = (System.getenv("WATERMELON_API_URL")?.takeIf { it.isNotBlank() } ?: "https://watermelon-api-oxx2.onrender.com").trimEnd('/')
    }
}
