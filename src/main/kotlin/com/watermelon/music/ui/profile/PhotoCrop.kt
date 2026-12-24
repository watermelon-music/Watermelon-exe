package com.watermelon.music.ui.profile

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.Slider
import androidx.compose.material.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.watermelon.music.data.AuthRepository
import com.watermelon.music.data.social.friendly
import com.watermelon.music.ui.components.*
import com.watermelon.music.ui.player.sliderColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Surface
import java.awt.FileDialog
import java.awt.Frame
import java.io.File

/** Which square of a [width] x [height] picture is chosen: [zoom] 1 fits the short side, [dx]/[dy] move it, in squares. */
data class Crop(val width: Int, val height: Int, val zoom: Float = 1f, val dx: Float = 0f, val dy: Float = 0f) {
    /** The square's side in the picture's own pixels. */
    val side get() = minOf(width, height) / zoom
    val left get() = (width - side) / 2 - dx * side
    val top get() = (height - side) / 2 - dy * side

    /** Never shows anything outside the picture. */
    fun inside(): Crop {
        val z = zoom.coerceIn(1f, 4f)
        val s = minOf(width, height) / z
        val maxX = (width / s - 1) / 2
        val maxY = (height / s - 1) / 2
        return copy(zoom = z, dx = dx.coerceIn(-maxX, maxX), dy = dy.coerceIn(-maxY, maxY))
    }
}

fun cropToJpeg(image: Image, crop: Crop, size: Int = 640): ByteArray {
    val surface = Surface.makeRasterN32Premul(size, size)
    surface.canvas.clear(org.jetbrains.skia.Color.WHITE)
    surface.canvas.drawImageRect(image, Rect.makeXYWH(crop.left, crop.top, crop.side, crop.side), Rect.makeWH(size.toFloat(), size.toFloat()), SamplingMode.MITCHELL, null, true)
    return checkNotNull(surface.makeImageSnapshot().encodeToData(EncodedImageFormat.JPEG, 90)).bytes
}

/** Windows' own file window; null when cancelled. */
private fun pickFile(): File? = FileDialog(null as Frame?, "Choose a photo", FileDialog.LOAD).run {
    file = "*.jpg;*.jpeg;*.png;*.webp"
    isVisible = true
    files.firstOrNull()
}

fun pickPhoto(): Image? {
    val file = pickFile() ?: return null
    if (file.length() > 40_000_000) { AppUi.say("That photo is too big. Pick a smaller one."); return null }
    return runCatching { Image.makeFromEncoded(file.readBytes()) }.getOrElse { AppUi.say("That file isn't a photo this app can open."); null }
}

@Composable
fun PhotoCropDialog(image: Image, onDismiss: () -> Unit, onSaved: () -> Unit) {
    val scope = rememberCoroutineScope()
    val bitmap = remember(image) { image.toComposeImageBitmap() }
    var crop by remember(image) { mutableStateOf(Crop(image.width, image.height)) }
    var busy by remember { mutableStateOf(false) }
    val view = with(LocalDensity.current) { 300.dp.toPx() }

    Sheet("Your photo", { if (!busy) onDismiss() }, 400.dp) {
        Text("Drag to move it. Use the slider to zoom.", color = Colors.muted, fontSize = 14.sp)
        Box(Modifier.fillMaxWidth(), Alignment.Center) {
            Canvas(
                Modifier.size(300.dp).clip(CircleShape).background(Color.Black).pointerInput(image) {
                    detectDragGestures { change, drag: Offset ->
                        change.consume()
                        crop = crop.copy(dx = crop.dx + drag.x / view, dy = crop.dy + drag.y / view).inside()
                    }
                }
            ) {
                drawImage(
                    bitmap, IntOffset(crop.left.toInt(), crop.top.toInt()), IntSize(crop.side.toInt(), crop.side.toInt()),
                    dstSize = IntSize(size.width.toInt(), size.height.toInt())
                )
            }
        }
        Slider(crop.zoom, { crop = crop.copy(zoom = it).inside() }, valueRange = 1f..4f, colors = sliderColors(Colors.red))
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp, Alignment.End)) {
            ActionButton("Cancel", kind = Kind.QUIET, enabled = !busy, onClick = onDismiss)
            ActionButton("Use this photo", busy = busy) {
                busy = true
                scope.launch {
                    val jpeg = withContext(Dispatchers.Default) { cropToJpeg(image, crop) }
                    AuthRepository().uploadPhoto(jpeg).onSuccess { AppUi.say("Photo changed"); onSaved(); onDismiss() }.onFailure { AppUi.say(friendly(it)) }
                    busy = false
                }
            }
        }
    }
}
