package com.watermelon.music.data

import io.github.jan.supabase.gotrue.auth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * Buying Premium through Cashfree. The server sets the price, makes the order and switches Premium on;
 * the card or UPI details are only ever typed on Cashfree's own page in the browser.
 */
object Payments {
    @Serializable data class Plan(val id: String, val amount: Int, val days: Int)
    @Serializable private data class Plans(val plans: List<Plan>)
    @Serializable private data class Answer(val success: Boolean = false, val orderId: String? = null, val paymentLink: String? = null, val message: String? = null)
    @Serializable private data class Pending(val order: String, val user: String)

    class Order(val id: String, val link: String)

    private val json = Json { ignoreUnknownKeys = true }
    // The server can take a minute to wake up.
    private val http = OkHttpClient.Builder().readTimeout(90, TimeUnit.SECONDS).callTimeout(90, TimeUnit.SECONDS).build()
    private val file get() = AppFiles.file("pending-payment.json")
    private val user get() = SupabaseModule.client.auth.currentUserOrNull()?.id

    suspend fun plans(): List<Plan> = withContext(Dispatchers.IO) {
        http.newCall(Request.Builder().url("${AuthRepository.API_URL}/payments/plans").build()).execute().use {
            if (!it.isSuccessful) throw IllegalStateException("Prices can't be loaded right now")
            json.decodeFromString<Plans>(it.body!!.string()).plans
        }
    }

    /** An order this user may have paid; kept until it is settled, even if the app is closed meanwhile. */
    fun pending(): String? = runCatching { json.decodeFromString<Pending>(file.readText()) }.getOrNull()?.takeIf { it.user == user }?.order

    fun forget() { file.delete() }

    suspend fun order(plan: Plan): Order {
        val a = post("create-order", "plan", plan.id)
        val link = a.paymentLink
        if (!a.success || a.orderId == null || link == null || !link.startsWith("https://")) {
            throw IllegalStateException(a.message ?: "The payment couldn't be started. Nothing was charged.")
        }
        AppFiles.write(file, json.encodeToString(Pending(a.orderId, user.orEmpty())))
        return Order(a.orderId, link)
    }

    /** True once the payment is confirmed and Premium is on. */
    suspend fun confirm(orderId: String): Boolean = post("verify-payment", "orderId", orderId).success.also { if (it) forget() }

    private suspend fun post(path: String, name: String, value: String): Answer = withContext(Dispatchers.IO) {
        val auth = SupabaseModule.client.auth
        fun send(): Pair<Int, Answer> {
            val token = auth.currentSessionOrNull()?.accessToken ?: throw IllegalStateException("Sign in again to buy Premium")
            val body = buildJsonObject { put(name, value) }.toString().toRequestBody("application/json".toMediaType())
            return http.newCall(Request.Builder().url("${AuthRepository.API_URL}/payments/$path").header("Authorization", "Bearer $token").post(body).build())
                .execute().use { it.code to (runCatching { json.decodeFromString<Answer>(it.body!!.string()) }.getOrNull() ?: Answer(message = "The payment server didn't answer properly (${it.code})")) }
        }
        val first = send()
        if (first.first != 401) return@withContext first.second
        runCatching { auth.refreshCurrentSession() }
        send().second
    }
}
