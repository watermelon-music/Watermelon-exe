package com.watermelon.music.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Switch
import androidx.compose.material.SwitchDefaults
import androidx.compose.material.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.watermelon.music.data.AppSettings
import com.watermelon.music.domain.model.Song
import com.watermelon.music.ui.library.Chip
import com.watermelon.music.ui.player.PlayerViewModel

/** What is playing, what comes next, and songs that fit. */
@Composable
fun RightPanel(player: PlayerViewModel, onClose: () -> Unit) {
    val queue by player.currentQueue.collectAsState()
    val index by player.currentIndex.collectAsState()
    val recommended by player.recommendedSongs.collectAsState()
    val type by player.currentType.collectAsState()
    val settings by AppSettings.data.collectAsState()
    var showRecommended by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxHeight().width(330.dp).background(Color(0xFF060606)).padding(14.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Chip("Queue", !showRecommended) { showRecommended = false }
            if (type == "song") Chip("For you", showRecommended) { showRecommended = true }
            Spacer(Modifier.weight(1f))
            IconAction(Icons.Default.Close, "Close", onClick = onClose)
        }
        if (type == "song") Row(Modifier.fillMaxWidth().padding(start = 6.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Autoplay", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text("Similar songs when the queue ends", color = Colors.muted, fontSize = 12.sp)
            }
            Toggle(settings.autoplay) { on -> AppSettings.change { it.copy(autoplay = on) } }
        }
        val list = rememberLazyListState()
        LaunchedEffect(index) { if (!showRecommended && index > 0) list.animateScrollToItem(index - 1) }
        if (showRecommended && type == "song") {
            if (recommended.isEmpty()) Text("Finding songs that fit…", color = Colors.muted, fontSize = 13.sp, modifier = Modifier.padding(8.dp))
            LazyColumn { itemsIndexed(recommended, key = { _, s -> s.id }) { _, s -> Small(s, false, { player.playSong(s, listOf(s)) }) } }
        } else LazyColumn(state = list) {
            itemsIndexed(queue, key = { _, s -> s.id }) { i, s -> Small(s, i == index, { player.playAt(i) }, if (i == index) null else ({ player.removeFromQueue(i) })) }
        }
    }
}

@Composable
fun Toggle(on: Boolean, onChange: (Boolean) -> Unit) = Switch(
    on, onChange, colors = SwitchDefaults.colors(
        checkedThumbColor = Color.White, checkedTrackColor = Colors.red, checkedTrackAlpha = 1f,
        uncheckedThumbColor = Colors.muted, uncheckedTrackColor = Colors.raised, uncheckedTrackAlpha = 1f
    )
)

@Composable
private fun Small(s: Song, playing: Boolean, onPlay: () -> Unit, onRemove: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (playing) Colors.raised else Color.Transparent)
            .songClicks({ AppUi.menuFor = s }, onPlay).padding(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Cover(s.thumbnail, 42.dp, RoundedCornerShape(6.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(s.title, color = if (playing) Colors.soft else Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(s.artist, color = Colors.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onRemove != null) IconAction(Icons.Default.Close, "Remove from queue", size = 16.dp, onClick = onRemove)
    }
}
