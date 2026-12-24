package com.watermelon.music.ui.radio

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImagePainter
import coil3.compose.LocalPlatformContext
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import com.watermelon.music.domain.model.Song

/** Smaller logos than this are only a browser tab icon. */
private const val TINY = 64
/** From this size a logo is sharp across the whole tile. */
private const val LARGE = 256

/**
 * A station's picture. Large logos fill the tile, middle ones sit on it at their own size so they stay
 * sharp, and stations with a tiny or broken logo get a coloured tile with their initials.
 */
@Composable
fun StationArt(station: Song, modifier: Modifier = Modifier) {
    val context = LocalPlatformContext.current
    val request = remember(station.thumbnail) { ImageRequest.Builder(context).data(station.thumbnail.ifBlank { null }).size(512, 512).build() }
    val painter = rememberAsyncImagePainter(request, contentScale = ContentScale.Fit, filterQuality = FilterQuality.High)
    val state by painter.state.collectAsState()
    val image = (state as? AsyncImagePainter.State.Success)?.result?.image
    val hue = ((station.title.hashCode() and 0x7fffffff) % 360).toFloat()

    BoxWithConstraints(
        modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color.hsv(hue, 0.6f, 0.5f), Color.hsv((hue + 30) % 360, 0.7f, 0.22f)))),
        Alignment.Center
    ) {
        val tile = maxWidth
        val short = image?.let { minOf(it.width, it.height) } ?: 0
        val long = image?.let { maxOf(it.width, it.height) } ?: 0
        when {
            long < TINY || short == 0 ->
                Text(initials(station.title), color = Color.White, fontSize = (tile.value / 3.4f).sp, fontWeight = FontWeight.Black, maxLines = 1)
            short >= LARGE && long <= short * 1.35f ->
                Image(painter, null, Modifier.fillMaxSize().background(Color.White), contentScale = ContentScale.Crop)
            else -> {
                val own = with(LocalDensity.current) { long.toDp() }
                Box(Modifier.clip(RoundedCornerShape(tile * 0.09f)).background(Color.White).padding(tile * 0.05f)) {
                    Image(painter, null, Modifier.size(min(own, tile * 0.58f)), contentScale = ContentScale.Fit)
                }
            }
        }
    }
}

/** "Hard Rock Heaven" is HR, "1000 HITS 80s" is 1H. */
internal fun initials(name: String): String =
    name.split(' ', '-', '.', '_', '/').mapNotNull { w -> w.firstOrNull { it.isLetterOrDigit() } }.take(2).joinToString("").uppercase().ifEmpty { "FM" }
