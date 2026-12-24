package com.watermelon.music.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class Song(
    val id: String,
    val title: String,
    val artist: String,
    val thumbnail: String,
    val duration: String,
    val streamUrl: String? = null) {
    /** Length from "3:45" or "1:02:03"; 0 when it isn't known (or a live station). */
    val durationMs: Long get() = duration.split(":").map { it.trim().toLongOrNull() ?: return 0L }.fold(0L) { t, p -> t * 60 + p } * 1000
}
