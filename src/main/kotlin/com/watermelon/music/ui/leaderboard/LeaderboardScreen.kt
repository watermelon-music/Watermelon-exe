package com.watermelon.music.ui.leaderboard

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Icon
import androidx.compose.material.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.watermelon.music.data.AuthRepository
import com.watermelon.music.data.cloud.CloudClient
import com.watermelon.music.data.social.attempt
import com.watermelon.music.data.social.friendly
import com.watermelon.music.ui.components.*
import com.watermelon.music.ui.library.Chip
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

@Serializable
private data class Entry(
    val user_id: String, val username: String? = null, val display_name: String? = null, val avatar_url: String? = null,
    val xp_total: Long = 0, val xp_level: Int = 1, val streak_days: Int = 0, val hours_listened: Double = 0.0, val songs_played: Int = 0, val rank_position: Int = 0
) { val name get() = display_name?.ifBlank { null } ?: username?.ifBlank { null } ?: "Listener" }

@Composable
fun LeaderboardScreen() {
    var byHours by remember { mutableStateOf(false) }
    var rows by remember { mutableStateOf<Result<List<Entry>>?>(null) }
    var me by remember { mutableStateOf<String?>(null) }
    var again by remember { mutableStateOf(0) }
    LaunchedEffect(byHours, again) {
        rows = null
        me = AuthRepository().getCurrentUserId()
        rows = attempt { CloudClient.shared.let { it.json.decodeFromJsonElement(ListSerializer(Entry.serializer()), it.get("/v1/leaderboard?limit=100&by=${if (byHours) "hours" else "xp"}")) } }
    }
    Column(Modifier.fillMaxSize().background(Colors.background).padding(start = 28.dp, end = 28.dp, top = 24.dp)) {
        ScreenTitle("Leaderboard") { Chip("XP", !byHours) { byHours = false }; Chip("Hours", byHours) { byHours = true } }
        val r = rows
        when {
            r == null -> Loading()
            r.isFailure -> EmptyNote(Icons.Default.CloudOff, "Couldn't load the leaderboard", friendly(r.exceptionOrNull()!!)) { ActionButton("Try again") { again++ } }
            else -> LazyColumn(contentPadding = PaddingValues(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(r.getOrThrow(), key = { it.user_id }) { e ->
                    val medal = when (e.rank_position) { 1 -> Color(0xFFFFC93C); 2 -> Color(0xFFCBD5E1); 3 -> Color(0xFFD08B5B); else -> null }
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (e.user_id == me) Color(0xFF3B0F1B) else Colors.card).padding(horizontal = 16.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("${e.rank_position}", color = medal ?: Colors.muted, fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.width(44.dp))
                        Cover(e.avatar_url, 44.dp, CircleShape, Icons.Default.Person)
                        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                            Text(if (e.user_id == me) "${e.name} (you)" else e.name, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("Level ${e.xp_level} · %,d plays".format(e.songs_played), color = Colors.muted, fontSize = 13.sp)
                        }
                        if (e.streak_days > 1) {
                            Icon(Icons.Default.LocalFireDepartment, "Days in a row", tint = Color(0xFFFF7A45), modifier = Modifier.size(18.dp))
                            Text("${e.streak_days}", color = Color.White, fontSize = 13.sp, modifier = Modifier.padding(start = 3.dp, end = 18.dp))
                        }
                        Text(if (byHours) "%.1f h".format(e.hours_listened) else "%,d XP".format(e.xp_total), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
