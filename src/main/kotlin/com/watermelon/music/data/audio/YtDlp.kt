package com.watermelon.music.data.audio

import com.watermelon.music.data.AppFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Duration
import kotlin.concurrent.thread
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * The yt-dlp program that fetches songs. The installer brings a copy; the one used is kept in the
 * user's own folder, where it can update itself (YouTube changes often, and old versions stop working).
 */
object YtDlp {
    private const val ATTEMPTS = 4
    private val VIDEO_ID = Regex("[A-Za-z0-9_-]{11}")
    private val own get() = AppFiles.file("tools/yt-dlp.exe")
    private val bundled: File? get() = System.getProperty("compose.application.resources.dir")?.let { File(it, "yt-dlp.exe") }?.takeIf { it.exists() }

    @Synchronized private fun program(): String {
        val mine = own
        if (mine.length() > 0) return mine.path
        val source = bundled ?: return "yt-dlp" // run from source without the bundled copy: use the one installed on this PC
        mine.parentFile.mkdirs()
        val temp = File(mine.path + ".tmp")
        source.copyTo(temp, overwrite = true)
        java.nio.file.Files.move(temp.toPath(), mine.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        return mine.path
    }

    /** Asks yt-dlp to update itself, at most every three days. */
    suspend fun keepFresh() = withContext(Dispatchers.IO) {
        val stamp = AppFiles.file("tools/checked")
        if (System.currentTimeMillis() - stamp.lastModified() < Duration.ofDays(3).toMillis()) return@withContext
        val path = program()
        if (path != own.path) return@withContext
        val (code, output) = run(listOf(path, "-U"))
        if (code == 0) stamp.writeText("ok") else println("yt-dlp update failed: ${output.takeLast(200)}")
    }

    /** Downloads the sound of [videoId] into [target], or explains why it couldn't. */
    suspend fun download(videoId: String, format: String, target: File) = withContext(Dispatchers.IO) {
        require(VIDEO_ID.matches(videoId)) { "This song can't be found" }
        target.parentFile.mkdirs()
        var last = ""
        // YouTube refuses some downloads at random (403); asking again usually works.
        for (attempt in 1..ATTEMPTS) {
            val (code, output) = try {
                run(listOf(
                    program(), "-f", format, "-o", target.absolutePath, "--no-playlist", "--no-warnings", "--no-progress",
                    "--force-overwrites", "--socket-timeout", "20", "https://www.youtube.com/watch?v=$videoId"
                ))
            } catch (e: java.io.IOException) {
                println("yt-dlp didn't start: ${e.message}")
                throw IllegalStateException("The part of Watermelon that fetches songs is missing. Install Watermelon again.")
            }
            if (code == 0 && target.length() > 0) return@withContext
            last = output.lines().lastOrNull { "ERROR" in it } ?: output.takeLast(200)
            println("yt-dlp attempt $attempt failed: $last")
            if ("unavailable" in last || "Private video" in last) break
            if (attempt < ATTEMPTS) delay(700L * attempt)
        }
        throw IllegalStateException(when {
            "unavailable" in last || "Private video" in last -> "This song isn't available on YouTube any more"
            "getaddrinfo" in last || "resolve" in last || "timed out" in last -> "No connection. Check your internet and try again."
            else -> "YouTube didn't give this song. Try again in a moment."
        })
    }

    /** Runs a program without blocking; cancelling stops it. */
    private suspend fun run(command: List<String>): Pair<Int, String> = suspendCancellableCoroutine { waiting ->
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        waiting.invokeOnCancellation {
            process.descendants().forEach { it.destroyForcibly() }
            process.destroyForcibly()
        }
        thread(isDaemon = true, name = "yt-dlp") {
            runCatching {
                val text = process.inputStream.bufferedReader().readText() // must be read, or it hangs on Windows
                process.waitFor() to text
            }.fold({ waiting.resume(it) }, { if (waiting.isActive) waiting.resumeWithException(it) })
        }
    }
}
