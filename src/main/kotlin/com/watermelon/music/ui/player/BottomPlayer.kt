package com.watermelon.music.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.CircularProgressIndicator
import androidx.compose.material.Icon
import androidx.compose.material.Slider
import androidx.compose.material.SliderDefaults
import androidx.compose.material.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.watermelon.music.data.audio.SongFiles
import com.watermelon.music.domain.model.Song
import com.watermelon.music.ui.components.*

internal fun clock(ms: Long) = (ms / 1000).let { "%d:%02d".format(it / 60, it % 60) }

@Composable
fun BottomPlayer(viewModel: PlayerViewModel, queueOpen: Boolean, onQueue: () -> Unit, onFullScreen: () -> Unit, onArtist: (Song) -> Unit) {
    val current by viewModel.currentSong.collectAsState()
    val preparing by viewModel.preparing.collectAsState()
    val remote = viewModel.remote
    val target by remote.target.collectAsState()
    val devices by remote.devices.collectAsState()
    var picking by remember { mutableStateOf(false) }
    if (picking) DevicePicker(viewModel) { picking = false }
    // Moved to another device, or nothing here yet while another one plays: show what plays there.
    (target ?: devices.firstOrNull { it.state?.playing == true }.takeIf { preparing == null && current == null })?.let {
        RemoteBar(remote, it) { picking = true }
        return
    }
    val song = preparing ?: current ?: return
    var sleepMenu by remember { mutableStateOf(false) }
    if (sleepMenu) SleepTimer(viewModel) { sleepMenu = false }

    Row(Modifier.fillMaxWidth().height(92.dp).background(Color.Black).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        SongInfo(viewModel, song, onArtist, Modifier.weight(1f))
        Column(Modifier.weight(1.5f), horizontalAlignment = Alignment.CenterHorizontally) {
            Buttons(viewModel, live = song.duration == "LIVE")
            if (song.duration == "LIVE") Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(Colors.red)); Spacer(Modifier.width(6.dp))
                Text("LIVE", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            } else SeekBar(viewModel, song)
        }
        Row(Modifier.weight(1f), Arrangement.End, Alignment.CenterVertically) {
            val sleeping by viewModel.sleepAt.collectAsState()
            val volume by viewModel.volume.collectAsState()
            var before by remember { mutableStateOf(1f) }
            IconAction(Icons.AutoMirrored.Filled.QueueMusic, "Queue", tint = if (queueOpen) Colors.soft else Colors.muted, onClick = onQueue)
            IconAction(Icons.Default.Lyrics, "Lyrics", onClick = onFullScreen)
            IconAction(Icons.Default.Devices, "Play on another device", tint = if (devices.isNotEmpty()) Colors.soft else Colors.muted) { picking = true }
            IconAction(Icons.Default.Bedtime, "Sleep timer", tint = if (sleeping != null) Colors.soft else Colors.muted) { sleepMenu = true }
            IconAction(if (volume == 0f) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp, "Mute") {
                if (volume > 0f) { before = volume; viewModel.setVolume(0f) } else viewModel.setVolume(before)
            }
            Slider(volume, { viewModel.setVolume(it) }, Modifier.width(90.dp).height(16.dp), colors = sliderColors(Color.White))
        }
    }
}

@Composable
internal fun sliderColors(active: Color) = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = active, inactiveTrackColor = Color(0xFF333333))

@Composable
private fun SongInfo(viewModel: PlayerViewModel, song: Song, onArtist: (Song) -> Unit, modifier: Modifier) {
    val library by viewModel.library.collectAsState()
    val downloads by SongFiles.downloads.collectAsState()
    val live = song.duration == "LIVE"
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Cover(song.thumbnail, 58.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f, fill = false)) {
            Text(song.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                song.artist, color = Colors.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = if (live) Modifier else Modifier.clickable { onArtist(song) }
            )
        }
        Spacer(Modifier.width(6.dp))
        val liked = (library.likedSongs + library.likedRadios + library.likedBroadcasts).any { it.id == song.id }
        IconAction(if (liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "Favourite", tint = if (liked) Colors.red else Colors.muted) { viewModel.toggleLike() }
        if (downloads.any { it.song.id == song.id }) Icon(Icons.Default.DownloadDone, "Downloaded", tint = Colors.green, modifier = Modifier.size(16.dp))
        IconAction(Icons.Default.MoreHoriz, "More") { AppUi.menuFor = song }
    }
}

@Composable
internal fun Buttons(viewModel: PlayerViewModel, live: Boolean) {
    val playing by viewModel.isPlaying.collectAsState()
    val loading by viewModel.isLoading.collectAsState()
    val shuffle by viewModel.isShuffle.collectAsState()
    val repeat by viewModel.repeat.collectAsState()
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (!live) IconAction(Icons.Default.Shuffle, "Shuffle", tint = if (shuffle) Colors.soft else Colors.muted) { viewModel.toggleShuffle() }
        IconAction(Icons.Default.SkipPrevious, "Previous", tint = Color.White, size = 26.dp) { viewModel.playPrevious() }
        Box(Modifier.size(42.dp).clip(CircleShape).background(Colors.red).clickable(enabled = !loading) { viewModel.togglePlayPause() }, Alignment.Center) {
            if (loading) CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
            else Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (playing) "Pause" else "Play", tint = Color.White, modifier = Modifier.size(24.dp))
        }
        IconAction(Icons.Default.SkipNext, "Next", tint = Color.White, size = 26.dp) { viewModel.playNext() }
        if (!live) IconAction(
            if (repeat == RepeatMode.ONE) Icons.Default.RepeatOne else Icons.Default.Repeat, "Repeat",
            tint = if (repeat == RepeatMode.OFF) Colors.muted else Colors.soft
        ) { viewModel.cycleRepeat() }
    }
}

@Composable
internal fun SeekBar(viewModel: PlayerViewModel, song: Song) {
    val progress by viewModel.progress.collectAsState()
    val position by viewModel.currentPositionMs.collectAsState()
    val known by viewModel.durationMs.collectAsState()
    val total = if (known > 0) known else song.durationMs
    // While dragging, the bar follows the hand and not the song.
    var dragged by remember(song.id) { mutableStateOf<Float?>(null) }
    Row(Modifier.fillMaxWidth(0.92f), verticalAlignment = Alignment.CenterVertically) {
        Text(clock(dragged?.let { (it * total).toLong() } ?: position), color = Colors.muted, fontSize = 11.sp, modifier = Modifier.width(38.dp))
        Slider(
            dragged ?: progress.coerceIn(0f, 1f), { dragged = it }, Modifier.weight(1f).height(18.dp),
            onValueChangeFinished = { dragged?.let(viewModel::seek); dragged = null }, colors = sliderColors(Colors.red)
        )
        Text(if (total > 0) clock(total) else "", color = Colors.muted, fontSize = 11.sp, modifier = Modifier.padding(start = 8.dp).width(38.dp))
    }
}

@Composable
private fun SleepTimer(viewModel: PlayerViewModel, close: () -> Unit) {
    val at by viewModel.sleepAt.collectAsState()
    Sheet("Sleep timer", close, 380.dp) {
        at?.let { Text("Music pauses in about ${((it - System.currentTimeMillis()) / 60_000 + 1).coerceAtLeast(1)} min", color = Colors.muted, fontSize = 14.sp) }
        listOf(15, 30, 45, 60, 90).chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { m -> ActionButton("$m min", kind = Kind.QUIET) { viewModel.setSleepTimer(m); AppUi.say("Music pauses in $m minutes"); close() } }
            }
        }
        if (at != null) ActionButton("Turn off") { viewModel.setSleepTimer(null); close() }
    }
}
