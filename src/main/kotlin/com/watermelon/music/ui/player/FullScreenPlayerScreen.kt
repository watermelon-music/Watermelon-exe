package com.watermelon.music.ui.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.CircularProgressIndicator
import androidx.compose.material.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloseFullscreen
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.watermelon.music.domain.importer.ArtworkUrls
import com.watermelon.music.domain.model.lineAt
import com.watermelon.music.ui.components.IconAction

/** Big cover and lyrics that move with the song. */
@Composable
fun FullScreenPlayerScreen(viewModel: PlayerViewModel, onClose: () -> Unit) {
    val song = viewModel.currentSong.collectAsState().value
    LaunchedEffect(song == null) { if (song == null) onClose() }
    if (song == null) return
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AsyncImage(song.thumbnail, null, Modifier.fillMaxSize().blur(80.dp), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.62f)))
        Row(Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 32.dp), Arrangement.spacedBy(56.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(0.8f), horizontalAlignment = Alignment.CenterHorizontally) {
                AsyncImage(
                    ArtworkUrls.hiRes(song.thumbnail, 900), "Cover", contentScale = ContentScale.Crop,
                    modifier = Modifier.sizeIn(maxWidth = 460.dp, maxHeight = 460.dp).aspectRatio(1f).clip(RoundedCornerShape(20.dp))
                        // These YouTube pictures have black bars above and below.
                        .scale(if ("hqdefault" in song.thumbnail || "sddefault" in song.thumbnail) 1.34f else 1f)
                )
                Spacer(Modifier.height(24.dp))
                Text(song.title, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(song.artist, color = Color.White.copy(alpha = 0.7f), fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
            }
            Box(Modifier.weight(1.2f).fillMaxHeight(), Alignment.Center) { LyricsPane(viewModel) }
        }
        IconAction(Icons.Default.CloseFullscreen, "Close full screen", Modifier.align(Alignment.TopEnd).padding(18.dp), Color.White, 24.dp, onClose)
    }
}

@Composable
private fun LyricsPane(viewModel: PlayerViewModel) {
    val state by viewModel.lyrics.collectAsState()
    val duration by viewModel.durationMs.collectAsState()
    val lyrics = state.lyrics
    val lines = remember(lyrics, duration) { lyrics?.timedFor(duration) }
    when {
        state.loading -> CircularProgressIndicator(color = Color.White)
        lyrics == null -> Text("No lyrics found for this song", color = Color.White.copy(alpha = 0.6f), fontSize = 20.sp)
        lines == null -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 40.dp)) {
            // The words exist, but not with times for this version of the song.
            Text(lyrics.text, color = Color.White, fontSize = 22.sp, lineHeight = 36.sp, fontWeight = FontWeight.Medium)
        }
        else -> {
            val position by viewModel.currentPositionMs.collectAsState()
            val active by remember(lines) { derivedStateOf { lines.lineAt(position) } }
            val list = rememberLazyListState()
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val middle = maxHeight / 2 - 40.dp
                LaunchedEffect(active, lines) { if (!list.isScrollInProgress) list.animateScrollToItem(active.coerceAtLeast(0)) }
                LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(vertical = middle.coerceAtLeast(0.dp)), verticalArrangement = Arrangement.spacedBy(22.dp)) {
                    itemsIndexed(lines) { i, line ->
                        val shade by animateFloatAsState(if (i == active) 1f else 0.38f)
                        Text(
                            line.text.ifBlank { "♪" }, color = Color.White, fontSize = 32.sp, lineHeight = 42.sp, fontWeight = FontWeight.Bold,
                            // Click a line to jump to it.
                            modifier = Modifier.alpha(shade).clickable(remember { MutableInteractionSource() }, null) {
                                if (duration > 0) viewModel.seek(line.startMs.toFloat() / duration)
                            }
                        )
                    }
                }
            }
        }
    }
}
