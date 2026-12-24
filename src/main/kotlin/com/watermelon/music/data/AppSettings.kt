package com.watermelon.music.data

import com.watermelon.music.domain.model.ContentLanguage
import com.watermelon.music.domain.model.LyricsScript
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
enum class AudioQuality(val label: String, val description: String, val format: String) {
    HIGH("High", "Best sound", "bestaudio[ext=m4a]"),
    SAVER("Data saver", "Smaller files, simpler sound", "worstaudio[ext=m4a]")
}

@Serializable
data class SettingsData(
    val lyricsScript: LyricsScript = LyricsScript.ENGLISH_LETTERS,
    val contentLanguage: ContentLanguage = ContentLanguage.ENGLISH,
    val quality: AudioQuality = AudioQuality.HIGH,
    /** Keep playing similar songs when the queue ends. */
    val autoplay: Boolean = true,
    val volume: Float = 1f,
    val recentSearches: List<String> = emptyList(),
    val seenBroadcasts: Set<Long> = emptySet()
)

/** Choices kept on this PC. */
object AppSettings {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }
    private val file get() = AppFiles.file("settings.json")
    private val _data = MutableStateFlow(load())
    val data: StateFlow<SettingsData> = _data.asStateFlow()
    val value get() = _data.value

    @Synchronized fun change(edit: (SettingsData) -> SettingsData) {
        _data.value = edit(_data.value)
        runCatching { AppFiles.write(file, json.encodeToString(_data.value)) }.onFailure { println("Settings not saved: ${it.message}") }
    }

    private fun load(): SettingsData = runCatching {
        file.takeIf { it.exists() }?.let { json.decodeFromString<SettingsData>(it.readText()) }
    }.getOrNull() ?: SettingsData()
}
