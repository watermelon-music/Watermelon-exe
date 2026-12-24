package com.watermelon.music.data.remote.youtube

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import okhttp3.OkHttpClient

object LocalAudioExtractor {
    private var isNewPipeInitialized = false
    private val client = OkHttpClient()

    fun ensureNewPipeInitialized() {
        if (!isNewPipeInitialized) {
            val downloader = YouTubeDownloader(client)
            NewPipe.init(downloader, Localization.DEFAULT, ContentCountry("US"))
            isNewPipeInitialized = true
        }
    }

    private const val ATTEMPTS = 4
    private val VIDEO_ID = Regex("[A-Za-z0-9_-]{11}")

    /** Downloads the song and returns the address of the file, or null when YouTube keeps refusing. */
    suspend fun extractAudioUrl(videoId: String): String? = withContext(Dispatchers.IO) {
        if (!VIDEO_ID.matches(videoId)) return@withContext null // it becomes part of a file name
        try {
            val tmpDir = System.getProperty("java.io.tmpdir")
            val targetFile = java.io.File(tmpDir, "watermelon_$videoId.m4a")
            
            // Clean up old watermelon audio files to save storage space
            val tmpDirFile = java.io.File(tmpDir)
            tmpDirFile.listFiles { file -> 
                file.name.startsWith("watermelon_") && file.name.endsWith(".m4a") && file.name != targetFile.name
            }?.forEach { oldFile ->
                try {
                    oldFile.delete()
                    println("🍉 Deleted old temporary audio file: ${oldFile.name}")
                } catch (e: Exception) {
                    // Ignore deletion errors
                }
            }
            
            // If already downloaded, return immediately (Caching)
            if (targetFile.exists() && targetFile.length() > 0) {
                println("🍉 Found cached audio file: ${targetFile.absolutePath}")
                return@withContext targetFile.toURI().toString()
            }
            
            val url = "https://www.youtube.com/watch?v=$videoId"
            // YouTube refuses some downloads at random (403); asking again usually works.
            for (attempt in 1..ATTEMPTS) {
                ensureActive()
                val process = ProcessBuilder(
                    "yt-dlp", "-f", "bestaudio[ext=m4a]", "-o", targetFile.absolutePath,
                    "--no-update", "--no-warnings", "--no-progress", "--force-overwrites", url
                ).redirectErrorStream(true).start()
                val output = process.inputStream.bufferedReader().readText() // must be read, or it hangs on Windows
                if (process.waitFor() == 0 && targetFile.length() > 0) return@withContext targetFile.toURI().toString()
                println("yt-dlp attempt $attempt failed: ${output.lines().lastOrNull { it.contains("ERROR") } ?: output.takeLast(200)}")
                if (attempt < ATTEMPTS) delay(700L * attempt)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            println("🍉 yt-dlp Download Failed: ${e.message}")
            e.printStackTrace()
        }
        
        println("🍉 All Extraction Algorithms Failed!")
        null
    }
}
