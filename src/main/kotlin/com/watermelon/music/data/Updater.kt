package com.watermelon.music.data

import com.watermelon.music.data.social.attempt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object Latest : UpdateState
    data class Available(val version: String, val notes: String) : UpdateState
    data class Downloading(val version: String, val percent: Int) : UpdateState
    data class Failed(val reason: String) : UpdateState
}

/** Finds a newer release of the Windows app, downloads its installer and starts it. */
object Updater {
    private const val LATEST = "https://api.github.com/repos/watermelon-music/Watermelon-exe/releases/latest"
    private val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    @Serializable private data class Release(val tag_name: String, val body: String = "", val assets: List<Asset> = emptyList())
    @Serializable private data class Asset(val name: String, val browser_download_url: String, val size: Long = 0, val digest: String? = null)

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()
    private var installer: Asset? = null

    /** Run from source there is no version to compare, so nothing is offered. */
    val installed get() = AppVersion.NAME != "dev"

    suspend fun check() = withContext(Dispatchers.IO) {
        if (_state.value is UpdateState.Downloading) return@withContext
        _state.value = UpdateState.Checking
        _state.value = attempt {
            http.newCall(Request.Builder().url(LATEST).header("Accept", "application/vnd.github+json").build()).execute().use { res ->
                if (res.code == 404) return@use UpdateState.Latest
                if (!res.isSuccessful) throw IOException("HTTP ${res.code}")
                val release = json.decodeFromString<Release>(res.body!!.string())
                val msi = release.assets.firstOrNull { it.name.endsWith(".msi") }
                if (msi != null && installed && isNewer(release.tag_name, AppVersion.NAME)) {
                    installer = msi
                    UpdateState.Available(release.tag_name.removePrefix("v"), release.body)
                } else UpdateState.Latest
            }
        }.getOrElse { UpdateState.Failed("Couldn't check for updates") }
    }

    /** Downloads the installer, checks it is complete and unchanged, starts it, then calls [quit]. */
    suspend fun install(quit: () -> Unit) = withContext(Dispatchers.IO) {
        val asset = installer ?: return@withContext
        val version = (_state.value as? UpdateState.Available)?.version ?: return@withContext
        _state.value = UpdateState.Downloading(version, 0)
        attempt {
            val file = File(AppFiles.file("updates").apply { mkdirs(); listFiles()?.forEach { it.delete() } }, "Watermelon-$version.msi".replace(Regex("[^A-Za-z0-9._-]"), "_"))
            val sha = MessageDigest.getInstance("SHA-256")
            http.newCall(Request.Builder().url(asset.browser_download_url).build()).execute().use { res ->
                if (!res.isSuccessful) throw IOException("HTTP ${res.code}")
                val total = asset.size.takeIf { it > 0 } ?: res.body!!.contentLength()
                res.body!!.byteStream().use { input ->
                    file.outputStream().use { out ->
                        val buffer = ByteArray(64 * 1024)
                        var done = 0L
                        while (true) {
                            ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n); sha.update(buffer, 0, n); done += n
                            if (total > 0) _state.value = UpdateState.Downloading(version, (done * 100 / total).toInt())
                        }
                        if (total > 0 && done != total) throw IOException("The download stopped early")
                    }
                }
            }
            val expected = asset.digest?.removePrefix("sha256:") ?: throw IOException("The release has no checksum")
            val actual = sha.digest().joinToString("") { "%02x".format(it) }
            if (!actual.equals(expected, ignoreCase = true)) { file.delete(); throw IOException("The download is damaged") }
            ProcessBuilder("msiexec", "/i", file.absolutePath).start()
        }.onSuccess { withContext(Dispatchers.Main) { quit() } }
            .onFailure { _state.value = UpdateState.Failed("The update couldn't be downloaded") }
        Unit
    }

    fun isNewer(latest: String, current: String): Boolean {
        fun parts(v: String) = v.trim().removePrefix("v").split(".").map { p -> p.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }
        val a = parts(latest)
        val b = parts(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val d = (a.getOrNull(i) ?: 0) - (b.getOrNull(i) ?: 0)
            if (d != 0) return d > 0
        }
        return false
    }
}
