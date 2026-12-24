package com.watermelon.music.ui.listening

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.watermelon.music.data.listening.*
import kotlinx.coroutines.*
import java.time.LocalDate
import java.time.Month
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale

object RecapSeason {
    /** In January the Recap is about last year; the rest of the year it's this year. */
    fun recapYear(today: LocalDate = LocalDate.now()): Int =
        if (today.month == Month.JANUARY) today.year - 1 else today.year

    /** The Recap is shown only from 15 December to the end of 1 January. */
    fun isRecapSeason(today: LocalDate = LocalDate.now()): Boolean =
        (today.month == Month.DECEMBER && today.dayOfMonth >= 15) || (today.month == Month.JANUARY && today.dayOfMonth == 1)

    /** 1 January: the Recap says Happy New Year. */
    fun isNewYearsDay(today: LocalDate = LocalDate.now()): Boolean =
        today.month == Month.JANUARY && today.dayOfMonth == 1
}

/**
 * Animated "Your Recap" card (Profile and Radio): moving watermelon-coloured light, a slowly
 * spinning logo and two actions, Play your Recap and Listening stats.
 */
@Composable
fun RecapCard(onOpenRecap: () -> Unit, onOpenStats: (() -> Unit)?, modifier: Modifier = Modifier) {
    // Outside 15 Dec – 1 Jan the Recap is hidden; where stats are offered, a small stats card stays.
    if (!RecapSeason.isRecapSeason()) {
        onOpenStats?.let { StatsOnlyCard(it, modifier) }
        return
    }
    val newYear = RecapSeason.isNewYearsDay()
    val t = rememberInfiniteTransition(label = "recapCard")
    val drift by t.animateFloat(0f, 1f, infiniteRepeatable(tween(7000, easing = LinearEasing), RepeatMode.Reverse), label = "drift")
    val spin by t.animateFloat(0f, 360f, infiniteRepeatable(tween(16000, easing = LinearEasing)), label = "spin")
    val beat by t.animateFloat(1f, 1.06f, infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "beat")
    val year = RecapSeason.recapYear()

    Box(
        modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).clickable(onClickLabel = "Open your Recap", onClick = onOpenRecap)
    ) {
        Canvas(Modifier.matchParentSize()) {
            drawRect(Brush.linearGradient(listOf(Color(0xFFB3123A), Color(0xFF5A0A24), Color(0xFF0E4A2C)),
                start = Offset(size.width * drift * 0.4f, 0f), end = Offset(size.width, size.height)))
            drawCircle(Brush.radialGradient(listOf(Color(0xFFFF5C8A).copy(alpha = 0.55f), Color.Transparent),
                center = Offset(size.width * (0.2f + 0.6f * drift), size.height * 0.1f), radius = size.height * 1.1f),
                radius = size.height * 1.1f, center = Offset(size.width * (0.2f + 0.6f * drift), size.height * 0.1f))
            drawCircle(Brush.radialGradient(listOf(Color(0xFF2FBF71).copy(alpha = 0.45f), Color.Transparent),
                center = Offset(size.width * (0.95f - 0.4f * drift), size.height), radius = size.height),
                radius = size.height, center = Offset(size.width * (0.95f - 0.4f * drift), size.height))
            // Seed dots
            val dot = Color.Black.copy(alpha = 0.18f)
            for (i in 0 until 7) {
                val x = size.width * (0.55f + 0.06f * i) ; val y = size.height * (0.25f + 0.09f * ((i * 3) % 5))
                drawCircle(dot, radius = 5f, center = Offset(x, y))
            }
        }
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(
                    painterResource("watermelon_icon.png"), null,
                    Modifier.size(52.dp).scale(beat).rotate(spin).clip(CircleShape).background(Color.White)
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("WATERMELON RECAP", color = Color.White.copy(alpha = 0.8f), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                    if (newYear) Text("Happy New Year! 🎉", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text("Your $year in music", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Black)
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "Top artists, top songs, minutes, your listening personality and more.",
                color = Color.White.copy(alpha = 0.88f), style = Look.bodyMedium
            )
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Pill(Icons.Default.PlayArrow, "Play your Recap", Color.White, Color.Black, Modifier.weight(1.2f), onOpenRecap)
                onOpenStats?.let { Pill(Icons.Default.BarChart, "Stats", Color.White.copy(alpha = 0.18f), Color.White, Modifier.weight(0.8f), it) }
            }
        }
    }
}

@Composable
private fun Pill(icon: ImageVector, label: String, bg: Color, fg: Color, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.clip(RoundedCornerShape(50)).background(bg).clickable(onClick = onClick).padding(vertical = 11.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = fg, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = fg, fontWeight = FontWeight.Bold, style = Look.labelLarge)
    }
}

@Composable
private fun StatsOnlyCard(onOpenStats: () -> Unit, modifier: Modifier) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Look.surface)
            .clickable(onClickLabel = "Open listening stats", onClick = onOpenStats).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Color(0xFFFF4F6D), Color(0xFFB3123A)))),
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Default.BarChart, null, tint = Color.White) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text("Your listening", color = Color.White, fontWeight = FontWeight.Bold, style = Look.titleMedium)
            Text("Minutes, top songs and artists, your rhythm", style = Look.bodySmall, color = Look.onSurfaceVariant)
        }
        Icon(Icons.Default.PlayArrow, null, tint = Look.onSurfaceVariant)
    }
}
