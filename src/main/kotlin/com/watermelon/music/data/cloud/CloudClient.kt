package com.watermelon.music.data.cloud

import com.watermelon.music.data.SupabaseModule
import com.watermelon.music.data.devices.DeviceLink
import com.watermelon.music.data.devices.ThisDevice
import com.watermelon.music.data.listening.ListeningTracker
import io.github.jan.supabase.gotrue.auth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

class CloudSignedOutException : IllegalStateException("Sign in to sync")

/** The server said no; [message] is its explanation. */
class CloudHttpException(val code: Int, message: String) : IOException(message)

/** Where the login token comes from. */
interface TokenSource {
    suspend fun current(): String?
    suspend fun refreshed(): String?
}

private object SupabaseTokens : TokenSource {
    override suspend fun current() = SupabaseModule.client.auth.currentSessionOrNull()?.accessToken
    override suspend fun refreshed(): String? {
        runCatching { SupabaseModule.client.auth.refreshCurrentSession() }
        return current()
    }
}

/** Talks to Watermelon's Cloudflare backend, the same one the phone app uses. */
class CloudClient(root: String = DEFAULT_ROOT, private val tokens: TokenSource = SupabaseTokens) {
    private val root = root.trimEnd('/')
    private val http = OkHttpClient.Builder().callTimeout(30, TimeUnit.SECONDS).build()
    val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true; coerceInputValues = true }

    /** The live connection between this account's devices. */
    fun deviceLink(me: ThisDevice = ThisDevice(ListeningTracker.deviceId, System.getenv("COMPUTERNAME")?.ifBlank { null } ?: "Windows PC", "pc")) =
        DeviceLink(http, root, me) { fresh -> if (fresh) tokens.refreshed() else tokens.current() }

    suspend fun get(path: String) = send("GET", path, null)
    suspend fun post(path: String, body: JsonElement) = send("POST", path, body)
    suspend fun put(path: String, body: JsonElement) = send("PUT", path, body)
    suspend fun patch(path: String, body: JsonElement) = send("PATCH", path, body)
    suspend fun delete(path: String) = send("DELETE", path, null)
    suspend fun putJpeg(path: String, jpeg: ByteArray) = sendBody("PUT", path, jpeg.toRequestBody("image/jpeg".toMediaType()))

    private suspend fun send(method: String, path: String, body: JsonElement?): JsonElement =
        sendBody(method, path, body?.let { json.encodeToString(JsonElement.serializer(), it).toRequestBody(JSON) })

    private suspend fun sendBody(method: String, path: String, body: RequestBody?): JsonElement = withContext(Dispatchers.IO) {
        var token = tokens.current() ?: throw CloudSignedOutException()
        repeat(2) { attempt ->
            val request = Request.Builder().url(root + path)
                .header("Authorization", "Bearer $token")
                .method(method, body)
                .build()
            http.newCall(request).execute().use { res ->
                val text = res.body?.string().orEmpty()
                when {
                    res.isSuccessful -> return@withContext json.parseToJsonElement(text.ifBlank { "{}" })
                    res.code == 401 && attempt == 0 -> token = tokens.refreshed() ?: throw CloudSignedOutException()
                    res.code == 401 -> throw CloudSignedOutException()
                    res.code in 400..499 -> throw CloudHttpException(
                        res.code,
                        runCatching { json.parseToJsonElement(text).jsonObject["error"]?.jsonPrimitive?.contentOrNull }.getOrNull()
                            ?: "Request failed (${res.code})"
                    )
                    else -> throw IOException("Cloud ${res.code}")
                }
            }
        }
        throw CloudSignedOutException()
    }

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()
        private val DEFAULT_ROOT = System.getenv("WATERMELON_CLOUD_URL")?.takeIf { it.isNotBlank() }
            ?: "https://watermelon-cloud.watermelon-cloud.workers.dev"
        val shared by lazy { CloudClient() }
    }
}
