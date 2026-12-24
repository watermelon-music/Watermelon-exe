package com.watermelon.music.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.PointerMatcher
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.onClick
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.CircularProgressIndicator
import androidx.compose.material.Icon
import androidx.compose.material.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil3.compose.AsyncImage
import com.watermelon.music.domain.model.Song
import kotlinx.coroutines.launch

/** The app's colours. */
object Colors {
    val background = Color(0xFF0B0B0B)
    val card = Color(0xFF161616)
    val raised = Color(0xFF242424)
    val muted = Color(0xFFA7A7A7)
    val red = Color(0xFFF6070A)
    val soft = Color(0xFFFF4D6D)
    val green = Color(0xFF2FBF71)
}

/** While a text field has the cursor, the space bar and arrows belong to it, not to the player. */
fun Modifier.typing(): Modifier = composed {
    DisposableEffect(Unit) { onDispose { AppUi.typing = false } }
    onFocusChanged { AppUi.typing = it.isFocused }
}

@Composable
fun Field(value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier, onDone: () -> Unit = {}) {
    BasicTextField(
        value, onChange, singleLine = true, cursorBrush = SolidColor(Colors.soft),
        textStyle = TextStyle(color = Color.White, fontSize = 15.sp),
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onAny = { onDone() }),
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
        modifier = modifier.fillMaxWidth().typing(),
        decorationBox = { inner ->
            Box(Modifier.clip(RoundedCornerShape(12.dp)).background(Colors.raised).padding(horizontal = 16.dp, vertical = 14.dp)) {
                if (value.isEmpty()) Text(hint, color = Colors.muted, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                inner()
            }
        }
    )
}

enum class Kind { PRIMARY, QUIET, DANGER }

@Composable
fun ActionButton(
    text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, kind: Kind = Kind.PRIMARY,
    enabled: Boolean = true, busy: Boolean = false, onClick: () -> Unit
) {
    val color = when (kind) { Kind.PRIMARY -> Colors.red; Kind.QUIET -> Colors.raised; Kind.DANGER -> Color(0xFF3A1216) }
    val active = enabled && !busy
    Row(
        modifier.clip(CircleShape).background(if (active) color else color.copy(alpha = 0.45f)).clickable(enabled = active, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
        else if (icon != null) Icon(icon, null, tint = Color.White, modifier = Modifier.size(18.dp))
        if (busy || icon != null) Spacer(Modifier.width(8.dp))
        Text(text, color = if (active) Color.White else Color.White.copy(alpha = 0.6f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
fun IconAction(icon: ImageVector, label: String, modifier: Modifier = Modifier, tint: Color = Colors.muted, size: Dp = 20.dp, onClick: () -> Unit) {
    Box(modifier.size(size + 16.dp).clip(CircleShape).clickable(onClickLabel = label, onClick = onClick), Alignment.Center) {
        Icon(icon, label, tint = tint, modifier = Modifier.size(size))
    }
}

/** A picture with a quiet icon behind it, for songs and people without one. */
@Composable
fun Cover(url: String?, size: Dp, shape: Shape = RoundedCornerShape(8.dp), fallback: ImageVector = Icons.Default.MusicNote, modifier: Modifier = Modifier) {
    Box(modifier.size(size).clip(shape).background(Colors.raised), Alignment.Center) {
        Icon(fallback, null, tint = Colors.muted, modifier = Modifier.size(size * 0.4f))
        if (!url.isNullOrBlank()) AsyncImage(url, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

@OptIn(ExperimentalFoundationApi::class)
fun Modifier.songClicks(onMenu: () -> Unit, onPlay: () -> Unit): Modifier =
    onClick(matcher = PointerMatcher.mouse(PointerButton.Secondary), onClick = onMenu)
        .onClick(matcher = PointerMatcher.mouse(PointerButton.Primary), onClick = onPlay)

@Composable
fun SongRow(
    song: Song, modifier: Modifier = Modifier, number: Int? = null, playing: Boolean = false,
    trailing: @Composable RowScope.() -> Unit = {}, onMenu: () -> Unit = { AppUi.menuFor = song }, onPlay: () -> Unit
) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (playing) Colors.raised else Color.Transparent)
            .songClicks(onMenu, onPlay).padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (number != null) Text("$number", color = Colors.muted, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.width(34.dp))
        Cover(song.thumbnail, 46.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(song.title, color = if (playing) Colors.soft else Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(song.artist, color = Colors.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (song.durationMs > 0) Text(song.duration, color = Colors.muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 8.dp))
        trailing()
        IconAction(Icons.Default.MoreHoriz, "More", onClick = onMenu)
    }
}

/** A dialog in the app's look. */
@Composable
fun Sheet(title: String, onDismiss: () -> Unit, width: Dp = 440.dp, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.width(width).clip(RoundedCornerShape(20.dp)).background(Colors.card)
                .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(20.dp)).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                IconAction(Icons.Default.Close, "Close", onClick = onDismiss)
            }
            content()
        }
    }
}

/** Asks before something that can't be undone. */
@Composable
fun Confirm(title: String, text: String, action: String, onDismiss: () -> Unit, onConfirm: suspend () -> Boolean) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    Sheet(title, { if (!busy) onDismiss() }, 400.dp) {
        Text(text, color = Colors.muted, fontSize = 14.sp, lineHeight = 20.sp)
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp, Alignment.End)) {
            ActionButton("Cancel", kind = Kind.QUIET, enabled = !busy, onClick = onDismiss)
            ActionButton(action, busy = busy) { busy = true; scope.launch { val done = onConfirm(); busy = false; if (done) onDismiss() } }
        }
    }
}

@Composable
fun EmptyNote(icon: ImageVector, title: String, text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Column(modifier.fillMaxWidth().padding(vertical = 56.dp, horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = Colors.soft, modifier = Modifier.size(40.dp))
        Spacer(Modifier.height(14.dp))
        Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text(text, color = Colors.muted, fontSize = 14.sp, textAlign = TextAlign.Center)
        if (action != null) { Spacer(Modifier.height(18.dp)); action() }
    }
}

@Composable
fun Loading(modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().padding(56.dp), Alignment.Center) { CircularProgressIndicator(color = Colors.soft) }

@Composable
fun ScreenTitle(text: String, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(bottom = 18.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Text(text, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
        trailing()
    }
}
