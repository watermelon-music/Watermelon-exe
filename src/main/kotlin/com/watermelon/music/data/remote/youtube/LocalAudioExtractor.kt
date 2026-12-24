package com.watermelon.music.data.remote.youtube


import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import okhttp3.OkHttpClient

object LocalAudioExtractor {
    private var isNewPipeInitialized = false
    private val client = OkHttpClient()

    @Synchronized fun ensureNewPipeInitialized() {
        if (!isNewPipeInitialized) {
            val downloader = YouTubeDownloader(client)
            NewPipe.init(downloader, Localization.DEFAULT, ContentCountry("US"))
            isNewPipeInitialized = true
        }
    }
}
