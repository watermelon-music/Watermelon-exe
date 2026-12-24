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

enum class StatsPeriod(val label: String) { WEEK("Week"), MONTH("Month"), YEAR("Year") }

data class StatsUiState(
    val period: StatsPeriod = StatsPeriod.WEEK,
    /** 0 = the current week/month/year, 1 = the one before, ... */
    val back: Int = 0,
    val loading: Boolean = true,
    val problem: String? = null,
    val summary: ListeningSummary? = null,
    /** Every date with music; null until known. */
    val listenedDays: Set<LocalDate>? = null
) {
    val from: LocalDate get() = StatsRange.from(period, back)
    val to: LocalDate get() = StatsRange.to(period, back)
    val title: String get() = StatsRange.title(period, back)
    /** The nearest earlier / later period with music in it; periods without any are skipped. */
    val olderBack: Int? get() = listenedDays?.map { StatsRange.back(period, it) }?.filter { it > back }?.minOrNull()
    val newerBack: Int? get() = if (back == 0) null else
        listenedDays?.map { StatsRange.back(period, it) }?.filter { it in 0 until back }?.maxOrNull() ?: 0
    /** "21 – 23 Dec": the dates in this period that have music. Null when there are none, and for a year. */
    val dates: String? get() {
        // The year's total can be older than the songs: these dates would look like all of it.
        if (period == StatsPeriod.YEAR) return null
        val days = listenedDays?.filter { it in from..to }?.takeIf { it.isNotEmpty() } ?: return null
        val first = days.min(); val last = days.max()
        val full = DateTimeFormatter.ofPattern("d MMM")
        return when {
            first == last -> first.format(full)
            first.month == last.month && first.year == last.year -> "${first.dayOfMonth} – ${last.format(full)}"
            else -> "${first.format(full)} – ${last.format(full)}"
        }
    }
}

object StatsRange {
    private val today get() = LocalDate.now()
    fun from(p: StatsPeriod, back: Int): LocalDate = when (p) {
        StatsPeriod.WEEK -> ListeningStats.weekOf(today).first.minusWeeks(back.toLong())
        StatsPeriod.MONTH -> today.withDayOfMonth(1).minusMonths(back.toLong())
        StatsPeriod.YEAR -> today.withDayOfYear(1).minusYears(back.toLong())
    }
    /** How many periods before the current one [day] is in. */
    fun back(p: StatsPeriod, day: LocalDate): Int = when (p) {
        StatsPeriod.WEEK -> ChronoUnit.WEEKS.between(ListeningStats.weekOf(day).first, from(p, 0))
        StatsPeriod.MONTH -> ChronoUnit.MONTHS.between(day.withDayOfMonth(1), from(p, 0))
        StatsPeriod.YEAR -> (from(p, 0).year - day.year).toLong()
    }.toInt()
    fun to(p: StatsPeriod, back: Int): LocalDate = from(p, back).let { f ->
        when (p) {
            StatsPeriod.WEEK -> f.plusDays(6)
            StatsPeriod.MONTH -> f.with(TemporalAdjusters.lastDayOfMonth())
            StatsPeriod.YEAR -> f.with(TemporalAdjusters.lastDayOfYear())
        }
    }
    fun title(p: StatsPeriod, back: Int): String {
        val f = from(p, back); val t = to(p, back)
        return when {
            back == 0 && p == StatsPeriod.WEEK -> "This week"
            back == 1 && p == StatsPeriod.WEEK -> "Last week"
            back == 0 && p == StatsPeriod.MONTH -> "This month"
            back == 0 && p == StatsPeriod.YEAR -> "This year"
            p == StatsPeriod.WEEK -> "${f.format(DateTimeFormatter.ofPattern("d MMM"))} – ${t.format(DateTimeFormatter.ofPattern("d MMM"))}"
            p == StatsPeriod.MONTH -> f.format(DateTimeFormatter.ofPattern("MMMM yyyy"))
            else -> f.year.toString()
        }
    }
}

// Watermelon palette for this screen: flesh red, rind green, seed black, pale rind.
private val Flesh = Color(0xFFFF4F6D)
private val FleshDeep = Color(0xFFB3123A)
private val Rind = Color(0xFF2FBF71)
private val RindDeep = Color(0xFF0E5A34)
private val Pale = Color(0xFFFFD6DE)
private val PartColors = mapOf(
    DayPart.MORNING to Color(0xFFFFB547),
    DayPart.AFTERNOON to Color(0xFFFF7A59),
    DayPart.EVENING to Flesh,
    DayPart.NIGHT to Color(0xFF7C7CFF)
)

@Composable
fun ListeningStatsScreen(onOpenRecap: () -> Unit) {
    val scope = rememberCoroutineScope()
    val model = remember { StatsModel(scope) }
    val state = model.state
    Box(Modifier.fillMaxSize().background(Look.background), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.widthIn(max = 860.dp).fillMaxSize(),
            contentPadding = PaddingValues(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item(key = "title") {
                Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Your listening", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Black, modifier = Modifier.weight(1f))
                    state.summary?.takeIf { !it.isEmpty }?.let { s ->
                        var copied by remember(s) { mutableStateOf(false) }
                        TextButton(onClick = { copyText(shareText(state.title, s)); copied = true }) {
                            Icon(if (copied) Icons.Default.Check else Icons.Default.Share, null, tint = Color.White, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(if (copied) "Copied" else "Copy to share", color = Color.White)
                        }
                    }
                }
            }
            item(key = "period") { PeriodPicker(state, model::setPeriod, model::older, model::newer) }
            val s = state.summary
            when {
                state.problem != null -> item(key = "problem") { Problem(state.problem, model::load) }
                s == null -> item(key = "loading") {
                    Box(Modifier.fillMaxWidth().height(260.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Flesh) }
                }
                s.isEmpty -> item(key = "empty") { Empty(state.title) }
                else -> {
                    item(key = "hero") { MinutesCard(state.title, s, state.loading) }
                    if (s.buckets.any { it > 0 }) item(key = "rhythm") { Section("Your rhythm") { Rhythm(s) } }
                    if (s.dayPart != null) item(key = "parts") { Section("When you listen") { DayParts(s) } }
                    if (s.topSongs.isNotEmpty()) item(key = "songs") { Section("On repeat") { OnRepeat(s) } }
                    if (s.topArtists.isNotEmpty()) item(key = "artists") { Section("Your artists") { Artists(s, emptyMap()) } }
                    if (s.activeDays > 0) item(key = "highlights") { Highlights(s) }
                }
            }
            item(key = "recap") { RecapCard(onOpenRecap = onOpenRecap, onOpenStats = null) }
        }
    }
}

@Composable
internal fun Problem(text: String, onRetry: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text, color = Color.White, textAlign = TextAlign.Center)
        Spacer(Modifier.height(16.dp))
        Button(onClick = onRetry, colors = ButtonDefaults.buttonColors(backgroundColor = Flesh, contentColor = Color.White)) { Text("Try again") }
    }
}

private class StatsModel(private val scope: CoroutineScope, private val repository: ListeningRepository = ListeningRepository()) {
    var state by mutableStateOf(StatsUiState())
        private set
    private var job: Job? = null

    init { load() }

    fun setPeriod(p: StatsPeriod) { if (p != state.period) { state = state.copy(period = p, back = 0); load() } }
    fun older() = goTo(state.olderBack)
    fun newer() = goTo(state.newerBack)
    private fun goTo(back: Int?) { if (back != null) { state = state.copy(back = back); load() } }

    fun load() {
        job?.cancel()
        job = scope.launch {
            val s = state
            state = s.copy(loading = true, problem = null)
            try {
                val summary = repository.summary(s.from, s.to, monthly = s.period == StatsPeriod.YEAR)
                val days = repository.listenedDays()
                state = state.copy(loading = false, summary = summary, listenedDays = days)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                state = state.copy(loading = false, summary = null, problem = statsProblem(e))
            }
        }
    }
}

// ── Period picker: Week / Month / Year + back/forward ─────────────────────────

@Composable
private fun PeriodPicker(state: StatsUiState, onPeriod: (StatsPeriod) -> Unit, onOlder: () -> Unit, onNewer: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(Look.surfaceVariant).padding(4.dp)
        ) {
            StatsPeriod.values().forEach { p ->
                val on = p == state.period
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(50))
                        .background(if (on) Flesh else Color.Transparent)
                        .clickable { onPeriod(p) }.padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(p.label, fontWeight = FontWeight.Bold, color = if (on) Color.White else Look.onSurfaceVariant)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            // The arrows are there only when there is music to go to.
            if (state.olderBack != null) IconButton(onClick = onOlder) { Icon(Icons.Default.ChevronLeft, "Earlier", tint = Color.White) } else Spacer(Modifier.size(48.dp))
            AnimatedContent(state.title to state.dates, transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(150)) }, label = "title", modifier = Modifier.weight(1f)) { (t, dates) ->
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(t, color = Color.White, style = Look.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (dates != null && dates != t) Text(dates, style = Look.bodySmall, color = Look.onSurfaceVariant)
                }
            }
            if (state.newerBack != null) IconButton(onClick = onNewer) { Icon(Icons.Default.ChevronRight, "Later", tint = Color.White) } else Spacer(Modifier.size(48.dp))
        }
    }
}

// ── Hero: minutes on a watermelon slice ───────────────────────────────────────

@Composable
private fun MinutesCard(title: String, s: ListeningSummary, refreshing: Boolean) {
    val minutes by animateIntAsState(s.minutes, tween(1100, easing = FastOutSlowInEasing), label = "minutes")
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp))
            .background(Brush.verticalGradient(listOf(Flesh, FleshDeep)))
    ) {
        // Rind along the bottom and a few seeds, drawn.
        Canvas(Modifier.matchParentSize()) {
            drawRect(Pale.copy(alpha = 0.9f), topLeft = Offset(0f, size.height - 30f), size = Size(size.width, 12f))
            drawRect(Rind, topLeft = Offset(0f, size.height - 18f), size = Size(size.width, 18f))
            val seed = Color(0xFF2A0A12).copy(alpha = 0.55f)
            listOf(0.72f to 0.18f, 0.84f to 0.32f, 0.66f to 0.40f, 0.9f to 0.12f, 0.78f to 0.52f).forEach { (x, y) ->
                drawOval(seed, topLeft = Offset(size.width * x, size.height * y), size = Size(14f, 22f))
            }
        }
        Column(Modifier.padding(start = 22.dp, end = 22.dp, top = 22.dp, bottom = 40.dp)) {
            Text(title.uppercase(Locale.getDefault()), color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
            Row(verticalAlignment = Alignment.Bottom) {
                Text("%,d".format(minutes), color = Color.White, fontSize = 64.sp, fontWeight = FontWeight.Black, lineHeight = 64.sp)
                Spacer(Modifier.width(8.dp))
                Text("min", color = Color.White.copy(alpha = 0.9f), fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 10.dp))
            }
            Text(
                when {
                    s.minutes >= 60 * 24 -> "That's ${s.minutes / (60 * 24)} full days of music."
                    s.minutes >= 60 -> "That's ${s.minutes / 60} h ${s.minutes % 60} min of music."
                    else -> "Every minute counts."
                },
                color = Color.White.copy(alpha = 0.9f)
            )
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("%,d".format(s.plays), if (s.plays == 1) "play" else "plays")
                if (s.uniqueSongs > 0) Chip("${s.uniqueSongs}", if (s.uniqueSongs == 1) "song" else "songs")
                if (s.uniqueArtists > 0) Chip("${s.uniqueArtists}", if (s.uniqueArtists == 1) "artist" else "artists")
            }
            if (s.uniqueSongs > 0) s.older?.let { older ->
                Text(
                    "Songs and artists since ${older.songsFrom.format(DateTimeFormatter.ofPattern("d MMMM"))}",
                    color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp)
                )
            }
            if (refreshing) Text("Updating…", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
private fun Chip(value: String, label: String) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.18f)).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(value, color = Color.White, fontWeight = FontWeight.Black)
        Spacer(Modifier.width(4.dp))
        Text(label, color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp)
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Look.surface).padding(18.dp)
    ) {
        Text(title, color = Color.White, style = Look.titleMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(14.dp))
        content()
    }
}

// ── Rhythm: bars per day (week/month) or month (year), growing in ─────────────

@Composable
private fun Rhythm(s: ListeningSummary) {
    // Only the days (or months) with music: number of the bucket to its minutes.
    val bars = s.buckets.withIndex().filter { it.value > 0 }
    val max = bars.maxOf { it.value }
    val grow = remember(s) { Animatable(0f) }
    LaunchedEffect(s) { grow.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
    // From the summary's own dates: right after a tap on Month or Year the old period is still shown.
    val days = ChronoUnit.DAYS.between(s.from, s.to) + 1
    fun label(i: Int): String = when {
        days <= 7 -> s.from.plusDays(i.toLong()).format(DateTimeFormatter.ofPattern("EEE d"))
        days <= 31 -> s.from.plusDays(i.toLong()).dayOfMonth.toString()
        else -> s.from.plusMonths(i.toLong()).month.getDisplayName(TextStyle.SHORT, Locale.getDefault())
    }
    // A long month: every second or third date, so the numbers don't run into each other.
    val step = (bars.size + 9) / 10
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(if (bars.size > 14) 3.dp else 8.dp)) {
        bars.forEachIndexed { n, (i, minutes) ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                if (bars.size <= 7) {
                    Text("$minutes min", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Look.onSurfaceVariant, maxLines = 1)
                    Spacer(Modifier.height(4.dp))
                }
                Box(Modifier.height(116.dp).widthIn(max = 40.dp).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                    Box(
                        Modifier.fillMaxWidth().fillMaxHeight((minutes.toFloat() / max * grow.value).coerceIn(0.03f, 1f))
                            .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp, bottomStart = 3.dp, bottomEnd = 3.dp))
                            .background(Brush.verticalGradient(if (minutes == max) listOf(Flesh, FleshDeep) else listOf(Rind, RindDeep)))
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(if (n % step == 0) label(i) else "", fontSize = 11.sp, color = Look.onSurfaceVariant, maxLines = 1, softWrap = false)
            }
        }
    }
    if (bars.size > 1) s.busiestDay?.let { d ->
        Spacer(Modifier.height(10.dp))
        Text(
            "Biggest day: ${d.format(DateTimeFormatter.ofPattern("EEEE, d MMM"))} · ${s.busiestDayMinutes} min",
            style = Look.bodySmall, color = Look.onSurfaceVariant
        )
    }
}

// ── Time of day: one stacked bar + persona ───────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DayParts(s: ListeningSummary) {
    val grow = remember(s) { Animatable(0f) }
    LaunchedEffect(s) { grow.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
    s.dayPart?.let { p ->
        Text(p.persona, color = PartColors[p] ?: Flesh, fontSize = 26.sp, fontWeight = FontWeight.Black)
        Text(p.blurb, color = Look.onSurfaceVariant)
        Spacer(Modifier.height(14.dp))
    }
    val parts = DayPart.values().filter { (s.dayPartShare[it] ?: 0) > 0 }
    Canvas(Modifier.fillMaxWidth().height(22.dp).clip(RoundedCornerShape(50))) {
        var x = 0f
        val total = parts.sumOf { s.dayPartShare[it] ?: 0 }.coerceAtLeast(1)
        parts.forEach { p ->
            val w = size.width * ((s.dayPartShare[p] ?: 0).toFloat() / total) * grow.value
            drawRect(PartColors.getValue(p), topLeft = Offset(x, 0f), size = Size(w, size.height))
            x += w
        }
    }
    Spacer(Modifier.height(10.dp))
    // Wraps to a second line on narrow phones or with large text.
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        parts.forEach { p ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(9.dp).clip(CircleShape).background(PartColors.getValue(p)))
                Spacer(Modifier.width(5.dp))
                Text("${p.label.removeSuffix("s").replace("Late night", "Night")} ${s.dayPartShare[p] ?: 0}%", fontSize = 12.sp, color = Look.onSurfaceVariant, maxLines = 1, softWrap = false)
            }
        }
    }
}

// ── Top songs ────────────────────────────────────────────────────────────────

@Composable
private fun OnRepeat(s: ListeningSummary) {
    val best = s.topSongs.first().plays.coerceAtLeast(1)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        s.topSongs.take(5).forEachIndexed { i, song ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}", Modifier.width(26.dp), fontSize = 20.sp, fontWeight = FontWeight.Black, color = if (i == 0) Flesh else Look.onSurfaceVariant)
                Cover(song.coverUrl, 52.dp, RoundedCornerShape(12.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(song.title, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(song.artist, style = Look.bodySmall, color = Look.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(5.dp))
                    Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50)).background(Look.surfaceVariant)) {
                        Box(Modifier.fillMaxWidth(song.plays.toFloat() / best).fillMaxHeight().clip(RoundedCornerShape(50)).background(if (i == 0) Flesh else Rind))
                    }
                }
                Spacer(Modifier.width(10.dp))
                Text("${song.plays}×", fontWeight = FontWeight.Bold, color = Look.onSurfaceVariant)
            }
        }
    }
}

// ── Top artists ──────────────────────────────────────────────────────────────

@Composable
private fun Artists(s: ListeningSummary, images: Map<String, String>) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        items(s.topArtists.take(6), key = { it.name }) { a ->
            val i = s.topArtists.indexOf(a)
            Column(Modifier.width(96.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(contentAlignment = Alignment.BottomEnd) {
                    Cover(images[a.name] ?: a.coverUrl, 92.dp, CircleShape)
                    Box(
                        Modifier.size(26.dp).clip(CircleShape).background(if (i == 0) Flesh else Rind),
                        contentAlignment = Alignment.Center
                    ) { Text("${i + 1}", color = Color.White, fontWeight = FontWeight.Black, fontSize = 13.sp) }
                }
                Spacer(Modifier.height(8.dp))
                Text(a.name, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                Text("${a.minutes} min", fontSize = 12.sp, color = Look.onSurfaceVariant)
            }
        }
    }
}

// ── Highlights: 2x2 tiles ────────────────────────────────────────────────────

@Composable
private fun Highlights(s: ListeningSummary) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Tile(Icons.Default.LocalFireDepartment, if (s.longestStreak == 1) "1 day" else "${s.longestStreak} days", "Longest streak", Color(0xFFFF7A59), Modifier.weight(1f))
            Tile(Icons.Default.Today, "${s.activeDays}", s.older?.let { "Days with music since ${it.songsFrom.format(DateTimeFormatter.ofPattern("d MMM"))}" } ?: "Days with music", Rind, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Tile(Icons.Default.Explore, s.listenerType, "${s.discoveryShare}% new songs", Color(0xFF7C7CFF), Modifier.weight(1f))
            Tile(Icons.Default.Star, "${s.topFiveArtistShare}%", "From your top 5 artists", Flesh, Modifier.weight(1f))
        }
    }
}

@Composable
private fun Tile(icon: ImageVector, value: String, label: String, tint: Color, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(22.dp)).background(Look.surface).padding(16.dp)) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(tint.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.height(12.dp))
        Text(value, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(label, style = Look.bodySmall, color = Look.onSurfaceVariant, maxLines = 2)
    }
}

// ── Bits ─────────────────────────────────────────────────────────────────────

@Composable
private fun Cover(url: String?, size: androidx.compose.ui.unit.Dp, shape: androidx.compose.ui.graphics.Shape) {
    val sharp = hiRes(url)
    Box(Modifier.size(size).clip(shape).background(Look.surfaceVariant), contentAlignment = Alignment.Center) {
        Icon(Icons.Default.MusicNote, null, tint = Look.onSurfaceVariant)
        if (!sharp.isNullOrBlank()) AsyncImage(sharp, null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
    }
}

@Composable
private fun Empty(title: String) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Look.surface).padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.size(72.dp).clip(CircleShape).background(Brush.verticalGradient(listOf(Flesh, FleshDeep))), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.MusicNote, null, tint = Color.White, modifier = Modifier.size(34.dp))
        }
        Spacer(Modifier.height(14.dp))
        Text("Nothing played ${title.lowercase(Locale.getDefault())}", color = Color.White, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text("Songs you listen to for 30 seconds or more show up here.", color = Look.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

private fun shareText(title: String, s: ListeningSummary): String = buildString {
    append("My Watermelon listening · $title\n")
    append("%,d minutes · %,d plays\n".format(s.minutes, s.plays))
    s.topArtists.firstOrNull()?.let { append("Top artist: ${it.name}\n") }
    s.topSongs.firstOrNull()?.let { append("On repeat: ${it.title} – ${it.artist}\n") }
    s.dayPart?.let { append("I'm a ${it.persona}") }
}
