package com.watermelon.music.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.watermelon.music.data.LibraryEngine
import com.watermelon.music.navigation.NavController
import com.watermelon.music.navigation.Screen
import com.watermelon.music.ui.library.PlaylistCover

@Composable
fun Sidebar(nav: NavController) {
    val library by LibraryEngine.library.collectAsState()
    val now = nav.currentScreen
    Column(Modifier.fillMaxHeight().width(84.dp).background(Color(0xFF050505)).padding(top = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Item(Icons.Default.Home, "Home", now is Screen.Home) { nav.navigate(Screen.Home) }
        Item(Icons.Default.Radio, "Radio", now is Screen.Radio) { nav.navigate(Screen.Radio) }
        Item(Icons.Default.LibraryMusic, "Library", now is Screen.Library) { nav.navigate(Screen.Library) }
        Item(Icons.Default.EmojiEvents, "Ranks", now is Screen.Leaderboard) { nav.navigate(Screen.Leaderboard) }
        Box(Modifier.padding(vertical = 8.dp).width(36.dp).height(1.dp).background(Color(0xFF262626)))
        LazyColumn(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
            item {
                Box(Modifier.size(50.dp).clip(RoundedCornerShape(12.dp)).background(Colors.raised).clickable(onClickLabel = "New playlist") { AppUi.creating = true }, Alignment.Center) {
                    Icon(Icons.Default.Add, "New playlist", tint = Color.White, modifier = Modifier.size(22.dp))
                }
            }
            item {
                Box(Modifier.size(50.dp).clip(RoundedCornerShape(12.dp)).background(Colors.red).clickable { nav.navigate(Screen.LikedSongs) }, Alignment.Center) {
                    Icon(Icons.Default.Favorite, "Liked songs", tint = Color.White, modifier = Modifier.size(22.dp))
                }
            }
            items(library.playlists, key = { it.id }) { p ->
                val open = (now as? Screen.Playlist)?.id == p.id
                Box(
                    Modifier.size(50.dp).clip(RoundedCornerShape(12.dp)).border(2.dp, if (open) Colors.soft else Color.Transparent, RoundedCornerShape(12.dp))
                        .clickable(onClickLabel = p.name) { nav.navigate(Screen.Playlist(p.id)) }
                ) { PlaylistCover(p) }
            }
        }
    }
}

@Composable
private fun Item(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    val tint = if (selected) Color.White else Colors.muted
    Column(
        Modifier.width(70.dp).clip(RoundedCornerShape(12.dp)).background(if (selected) Colors.raised else Color.Transparent).clickable(onClick = onClick).padding(vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, null, tint = if (selected) Colors.soft else tint, modifier = Modifier.size(23.dp))
        Text(label, color = tint, fontSize = 11.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 3.dp))
    }
}
