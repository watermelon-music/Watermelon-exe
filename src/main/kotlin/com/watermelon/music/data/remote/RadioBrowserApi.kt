package com.watermelon.music.data.remote

import com.watermelon.music.domain.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.TimeUnit

object RadioBrowserApi {
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val request = chain.request().newBuilder()
                .header("User-Agent", "WatermelonMusicApp/1.0")
                .build()
            chain.proceed(request)
        }
        .build()

    // Radio Browser public endpoints usually have multiple mirrors, de1 is generally stable.
    private const val BASE_URL = "https://de1.api.radio-browser.info/json"

    /** The Windows player handles MP3 streams, not AAC or HLS ones. */
    private fun playable(station: JsonObject) =
        station["codec"]?.jsonPrimitive?.contentOrNull.equals("MP3", ignoreCase = true) && station["hls"]?.jsonPrimitive?.intOrNull != 1

    /** "United Kingdom", not "The United Kingdom Of Great Britain And Northern Ireland". */
    private fun shortName(code: String?): String? = code?.takeIf { it.length == 2 }
        ?.let { c -> runCatching { Locale.Builder().setRegion(c).build().getDisplayCountry(Locale.ENGLISH) }.getOrNull() }
        ?.takeIf { it.isNotBlank() && !it.equals(code, true) }

    private fun country(station: JsonObject): String? =
        shortName(station["countrycode"]?.jsonPrimitive?.contentOrNull) ?: station["country"]?.jsonPrimitive?.contentOrNull?.ifBlank { null }

    /** Some stations start their name with # or ! to be listed first. */
    private fun name(station: JsonObject): String =
        station["name"]?.jsonPrimitive?.contentOrNull?.trim { it.isWhitespace() || it in "#!*_-" }?.ifBlank { null } ?: "Unknown station"

    suspend fun getTopGlobalStations(limit: Int = 10): List<Song> = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("$BASE_URL/stations/topvote?limit=${limit * 3}")
            .build()
        try {
            client.newCall(request).execute().use { response ->
                val body = response.body?.string()
                if (body.isNullOrBlank()) return@withContext emptyList()
                
                val jsonArray = Json.parseToJsonElement(body).jsonArray
                val stations = mutableListOf<Song>()
                for (item in jsonArray) {
                    val obj = item.jsonObject
                    if (!playable(obj)) continue
                    var streamUrl = obj["url_resolved"]?.jsonPrimitive?.content ?: ""
                    if (streamUrl.isBlank()) streamUrl = obj["url"]?.jsonPrimitive?.content ?: ""
                    
                    if (streamUrl.isNotBlank()) {
                        stations.add(
                            Song(
                                id = obj["stationuuid"]?.jsonPrimitive?.content ?: streamUrl,
                                title = name(obj),
                                artist = country(obj) ?: "Global",
                                thumbnail = obj["favicon"]?.jsonPrimitive?.content ?: "",
                                duration = "LIVE",
                                streamUrl = streamUrl
                            )
                        )
                    }
                }
                stations.take(limit)
            }
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }

    suspend fun getTopCountries(limit: Int = 30): List<com.watermelon.music.domain.model.Country> = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("$BASE_URL/countries?limit=$limit&order=stationcount&reverse=true")
            .build()
        try {
            client.newCall(request).execute().use { response ->
                val body = response.body?.string()
                if (body.isNullOrBlank()) return@withContext emptyList()
                
                val jsonArray = Json.parseToJsonElement(body).jsonArray
                val countries = mutableListOf<com.watermelon.music.domain.model.Country>()
                for (item in jsonArray) {
                    val obj = item.jsonObject
                    val isoCode = obj["iso_3166_1"]?.jsonPrimitive?.content ?: ""
                    val name = shortName(isoCode) ?: obj["name"]?.jsonPrimitive?.content ?: ""
                    if (name.isNotBlank() && isoCode.isNotBlank()) {
                        countries.add(com.watermelon.music.domain.model.Country(name, isoCode))
                    }
                }
                countries
            }
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }

    suspend fun getStationsByCountryCode(countryCode: String, limit: Int = 20): List<Song> = withContext(Dispatchers.IO) {
        val encodedCode = java.net.URLEncoder.encode(countryCode, "UTF-8")
        val request = Request.Builder()
            .url("$BASE_URL/stations/bycountrycodeexact/$encodedCode?limit=${limit * 3}&order=votes&reverse=true")
            .build()
        executeStationRequest(request).take(limit)
    }

    suspend fun getStationsByTag(tag: String, limit: Int = 10): List<Song> = withContext(Dispatchers.IO) {
        val encodedTag = java.net.URLEncoder.encode(tag, "UTF-8")
        val request = Request.Builder()
            .url("$BASE_URL/stations/bytag/$encodedTag?limit=${limit * 3}&order=votes&reverse=true")
            .build()
        executeStationRequest(request).take(limit)
    }

    suspend fun getStationsByLanguage(language: String, limit: Int = 20): List<Song> = stations("bylanguageexact", language, limit)

    /** Stations whose name contains [name]. */
    suspend fun searchStations(name: String, limit: Int = 20): List<Song> = stations("byname", name, limit)

    private suspend fun stations(by: String, value: String, limit: Int): List<Song> = withContext(Dispatchers.IO) {
        val encoded = java.net.URLEncoder.encode(value, "UTF-8").replace("+", "%20")
        executeStationRequest(Request.Builder().url("$BASE_URL/stations/$by/$encoded?limit=${limit * 3}&order=votes&reverse=true&hidebroken=true").build()).take(limit)
    }

    private fun executeStationRequest(request: Request): List<Song> {
        try {
            client.newCall(request).execute().use { response ->
                val body = response.body?.string()
                if (body.isNullOrBlank()) return emptyList()
                
                val jsonArray = Json.parseToJsonElement(body).jsonArray
                val stations = mutableListOf<Song>()
                for (item in jsonArray) {
                    val obj = item.jsonObject
                    if (!playable(obj)) continue
                    var streamUrl = obj["url_resolved"]?.jsonPrimitive?.content ?: ""
                    if (streamUrl.isBlank()) streamUrl = obj["url"]?.jsonPrimitive?.content ?: ""
                    
                    if (streamUrl.isNotBlank()) {
                        stations.add(
                            Song(
                                id = obj["stationuuid"]?.jsonPrimitive?.content ?: streamUrl,
                                title = name(obj),
                                artist = country(obj) ?: "Live radio",
                                thumbnail = obj["favicon"]?.jsonPrimitive?.content ?: "",
                                duration = "LIVE",
                                streamUrl = streamUrl
                            )
                        )
                    }
                }
                return stations
            }
        } catch (e: Exception) {
            e.printStackTrace()
            return emptyList()
        }
    }
}
