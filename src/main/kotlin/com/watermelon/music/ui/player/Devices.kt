package com.watermelon.music.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.CircularProgressIndicator
import androidx.compose.material.Icon
import androidx.compose.material.Slider
import androidx.compose.material.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.watermelon.music.data.devices.LinkedDevice
import com.watermelon.music.data.devices.RemoteControl
import com.watermelon.music.ui.components.*
import kotlinx.coroutines.delay

private val LinkedDevice.icon: ImageVector get() = if (isPc) Icons.Default.Computer else Icons.Default.Smartphone

/** Where the other device's song is, moving along while it plays. */
@Composable
private fun positionOf(device: LinkedDevice): Long {
    val position by produceState(device.position(), device) { while (true) { value = device.position(); delay(500) } }
    return position
}

/** The player bar while the music plays on another device: its buttons work there. */
@Composable
internal fun RemoteBar(remote: RemoteControl, device: LinkedDevice, onDevices: () -> Unit) {
    val state = device.state
    val moving by remote.moving.collectAsState()
    fun act(what: RemoteControl.() -> Unit) { remote.control(device.id); remote.what() }
    Column(Modifier.fillMaxWidth().background(Color.Black)) {
        Row(Modifier.fillMaxWidth().height(92.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Cover(state?.song?.cover, 58.dp)
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(state?.song?.title ?: "Nothing playing", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(state?.song?.artist.orEmpty(), color = Colors.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Column(Modifier.weight(1.5f), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconAction(Icons.Default.SkipPrevious, "Previous", tint = Color.White, size = 26.dp) { act { previous() } }
                    val playing = state?.playing == true
                    Box(Modifier.size(42.dp).clip(CircleShape).background(Colors.red).clickable(enabled = moving == null && state != null) { act { toggle() } }, Alignment.Center) {
                        if (moving != null) CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                        else Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (playing) "Pause" else "Play", tint = Color.White, modifier = Modifier.size(24.dp))
                    }
                    IconAction(Icons.Default.SkipNext, "Next", tint = Color.White, size = 26.dp) { act { next() } }
                }
                if (state != null && state.type == "song" && state.song.ms > 0) {
                    val position = positionOf(device)
                    var dragged by remember(state.song.id) { mutableStateOf<Float?>(null) }
                    val total = state.song.ms
                    Row(Modifier.fillMaxWidth(0.92f), verticalAlignment = Alignment.CenterVertically) {
                        Text(clock(dragged?.let { (it * total).toLong() } ?: position), color = Colors.muted, fontSize = 11.sp, modifier = Modifier.width(38.dp))
                        Slider(
                            dragged ?: (position.toFloat() / total).coerceIn(0f, 1f), { dragged = it }, Modifier.weight(1f).height(18.dp),
                            onValueChangeFinished = { dragged?.let { f -> act { seek((f * total).toLong()) } }; dragged = null }, colors = sliderColors(Colors.red)
                        )
                        Text(clock(total), color = Colors.muted, fontSize = 11.sp, modifier = Modifier.padding(start = 8.dp).width(38.dp))
                    }
                }
            }
            Row(Modifier.weight(1f), Arrangement.End, Alignment.CenterVertically) {
                IconAction(Icons.Default.Devices, "Play on another device", tint = Colors.soft, onClick = onDevices)
                if (state != null) {
                    Icon(Icons.AutoMirrored.Filled.VolumeUp, "Volume on ${device.name}", tint = Colors.muted, modifier = Modifier.padding(horizontal = 8.dp).size(20.dp))
                    RemoteVolume(state.volume, Modifier.width(90.dp).height(16.dp)) { act { volume(it) } }
                }
            }
        }
        Row(Modifier.fillMaxWidth().background(Colors.red).clickable(onClick = onDevices).padding(vertical = 4.dp), Arrangement.Center, Alignment.CenterVertically) {
            Icon(device.icon, null, tint = Color.White, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(8.dp))
            Text("Playing on ${device.name}", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** Sends the volume when the hand lets go, not a hundred times on the way. */
@Composable
private fun RemoteVolume(volume: Float, modifier: Modifier, onVolume: (Float) -> Unit) {
    var dragged by remember(volume) { mutableStateOf<Float?>(null) }
    Slider(dragged ?: volume, { dragged = it }, modifier, onValueChangeFinished = { dragged?.let(onVolume) }, colors = sliderColors(Color.White))
}

/** The user's devices that are open now; choosing one moves the music there. */
@Composable
internal fun DevicePicker(viewModel: PlayerViewModel, close: () -> Unit) {
    val remote = viewModel.remote
    val devices by remote.devices.collectAsState()
    val online by remote.online.collectAsState()
    val target by remote.target.collectAsState()
    val moving by remote.moving.collectAsState()
    val song by viewModel.currentSong.collectAsState()
    LaunchedEffect(Unit) { remote.check() }
    Sheet("Play on", close, 420.dp) {
        DeviceLine(Icons.Default.Computer, "This PC", if (target == null && song != null) song!!.title else null, chosen = target == null, busy = moving == RemoteControl.HERE) { remote.moveTo(RemoteControl.HERE) }
        devices.forEach { d ->
            DeviceLine(d.icon, d.name, d.state?.let { (if (it.playing) "Playing: " else "Paused: ") + it.song.title }, target?.id == d.id, moving == d.id) { remote.moveTo(d.id) }
        }
        if (devices.isEmpty()) Text(
            if (online) "No other device is open. Open Watermelon on your phone with the same account and it appears here."
            else "Not connected. Check your internet; your devices appear here when it is back.",
            color = Colors.muted, fontSize = 13.sp, lineHeight = 19.sp
        )
    }
}

@Composable
private fun DeviceLine(icon: ImageVector, name: String, detail: String?, chosen: Boolean, busy: Boolean, onClick: () -> Unit) {
    val color = if (chosen) Colors.soft else Color.White
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (chosen) Colors.raised else Color.Transparent).clickable(enabled = !busy, onClick = onClick).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = color, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(name, color = color, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail != null) Text(detail, color = Colors.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = Colors.soft, strokeWidth = 2.dp)
        else if (chosen) Icon(Icons.Default.Check, "Chosen", tint = Colors.soft, modifier = Modifier.size(20.dp))
    }
}
