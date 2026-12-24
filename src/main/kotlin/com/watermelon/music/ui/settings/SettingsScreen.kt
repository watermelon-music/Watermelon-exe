package com.watermelon.music.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Icon
import androidx.compose.material.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.watermelon.music.data.*
import com.watermelon.music.data.Updater
import com.watermelon.music.domain.model.ContentLanguage
import com.watermelon.music.domain.model.LyricsScript
import com.watermelon.music.navigation.NavController
import com.watermelon.music.navigation.Screen
import com.watermelon.music.ui.components.*
import com.watermelon.music.ui.listening.copyText
import com.watermelon.music.ui.player.PlayerViewModel
import kotlinx.coroutines.launch

const val WEBSITE = "https://watermelon-web.onrender.com"

@Composable
fun SettingsScreen(player: PlayerViewModel, nav: NavController, onQuit: () -> Unit) {
    val settings by AppSettings.data.collectAsState()
    val update by Updater.state.collectAsState()
    val scope = rememberCoroutineScope()
    var choosing by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize().background(Colors.background).verticalScroll(rememberScrollState()).padding(28.dp)) {
        ScreenTitle("Settings")
        val listening: @Composable () -> Unit = {
            Group("Listening") {
                Line(Icons.Default.HighQuality, "Sound quality", "Applies from the next song", { Value(settings.quality.label) }) { choosing = "quality" }
                Line(Icons.Default.AllInclusive, "Autoplay", "Keep playing similar songs when the queue ends", { Toggle(settings.autoplay) { on -> AppSettings.change { it.copy(autoplay = on) } } })
                Line(Icons.Default.Lyrics, "Lyrics language", "The letters lyrics are written in", { Value(settings.lyricsScript.label) }) { choosing = "lyrics" }
                Line(Icons.Default.Language, "Music & radio language", "For Home and radio stations", { Value(settings.contentLanguage.label) }) { choosing = "language" }
            }
        }
        val you: @Composable () -> Unit = {
            Group("You") {
                Line(Icons.Default.Person, "Profile", "Your photo, name and account") { nav.navigate(Screen.Profile) }
                Line(Icons.Default.BarChart, "Listening stats", "Your week in music, insights and your Recap") { nav.navigate(Screen.Stats) }
                Line(Icons.Default.WorkspacePremium, "Premium", "See your plan") { nav.navigate(Screen.Premium) }
            }
        }
        val about: @Composable () -> Unit = {
            Group("About") {
                val text = when (val u = update) {
                    UpdateState.Idle -> "Check for a newer version"
                    UpdateState.Checking -> "Checking…"
                    UpdateState.Latest -> if (Updater.installed) "You're on the latest version" else "This copy runs from source code"
                    is UpdateState.Available -> "Version ${u.version} is ready. Click to install"
                    is UpdateState.Downloading -> "Downloading ${u.version}: ${u.percent}%"
                    is UpdateState.Failed -> "${u.reason}. Click to try again"
                }
                Line(Icons.Default.SystemUpdate, "Updates", text) {
                    scope.launch { if (update is UpdateState.Available) Updater.install(onQuit) else Updater.check() }
                }
                Line(Icons.Default.Share, "Invite friends", "Copy a link to Watermelon") { copyText("Listen with me on Watermelon, the free music app: $WEBSITE"); AppUi.say("Invite copied") }
                Line(Icons.Default.Info, "Watermelon for Windows", "Version ${AppVersion.NAME}. Made by Satyam Pote", {}, null)
            }
        }
        val keys: @Composable () -> Unit = {
            Group("Keyboard") {
                Line(Icons.Default.PlayArrow, "Play or pause", "Works everywhere except while typing", { Key("Space") })
                Line(Icons.Default.SkipNext, "Next or previous song", "Skip without the mouse", { Key("Ctrl  →  ←") })
                Line(Icons.Default.VolumeUp, "Volume", "Louder or quieter", { Key("↑  ↓") })
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth < 860.dp) Column(verticalArrangement = Arrangement.spacedBy(24.dp)) { listening(); you(); keys(); about() }
            else Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(24.dp)) {
                Column(Modifier.weight(1f), Arrangement.spacedBy(24.dp)) { listening(); about() }
                Column(Modifier.weight(1f), Arrangement.spacedBy(24.dp)) { you(); keys() }
            }
        }
    }
    when (choosing) {
        "quality" -> Choose("Sound quality", AudioQuality.entries, settings.quality, { it.label to it.description }, { choosing = null }) { q -> AppSettings.change { it.copy(quality = q) } }
        "lyrics" -> Choose("Lyrics language", LyricsScript.entries, settings.lyricsScript, { it.label to it.description }, { choosing = null }) { l -> AppSettings.change { it.copy(lyricsScript = l) }; player.reloadLyrics() }
        "language" -> Choose("Music & radio language", ContentLanguage.entries, settings.contentLanguage, { it.label to null }, { choosing = null }) { l -> AppSettings.change { it.copy(contentLanguage = l) } }
    }
}

@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column {
        Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 4.dp, bottom = 12.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Colors.card).padding(vertical = 6.dp), content = content)
    }
}

@Composable
private fun Line(icon: ImageVector, title: String, detail: String, trailing: @Composable () -> Unit = { Icon(Icons.Default.ChevronRight, null, tint = Colors.muted) }, onClick: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(Colors.raised), Alignment.Center) { Icon(icon, null, tint = Colors.soft, modifier = Modifier.size(22.dp)) }
        Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
            Text(title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(detail, color = Colors.muted, fontSize = 13.sp)
        }
        trailing()
    }
}

@Composable
private fun Key(text: String) =
    Text(text, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Colors.raised).padding(horizontal = 12.dp, vertical = 6.dp))

/** What is chosen now, with the arrow that opens the choices. */
@Composable
private fun Value(text: String) = Row(verticalAlignment = Alignment.CenterVertically) {
    Text(text, color = Colors.soft, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(end = 6.dp))
    Icon(Icons.Default.ChevronRight, null, tint = Colors.muted)
}

@Composable
private fun <T> Choose(title: String, options: List<T>, chosen: T, describe: (T) -> Pair<String, String?>, close: () -> Unit, pick: (T) -> Unit) {
    Sheet(title, close, 420.dp) {
        Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
            options.forEach { o ->
                val (name, about) = describe(o)
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { pick(o); close() }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(name, color = Color.White, fontSize = 15.sp)
                        if (about != null) Text(about, color = Colors.muted, fontSize = 13.sp)
                    }
                    if (o == chosen) Icon(Icons.Default.Check, "Selected", tint = Colors.soft)
                }
            }
        }
    }
}
