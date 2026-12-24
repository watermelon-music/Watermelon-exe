package com.watermelon.music.ui.listening

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** The app's own dark colours and text sizes for the listening screens. */
internal object Look {
    val background = Color(0xFF0F0F0F)
    val surface = Color(0xFF1A1A1A)
    val surfaceVariant = Color(0xFF282828)
    val onSurfaceVariant = Color(0xFFA7A7A7)
    val titleMedium = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    val labelLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium)
    val bodyMedium = TextStyle(fontSize = 14.sp)
    val bodySmall = TextStyle(fontSize = 12.5.sp)
}

/** Asks Google's image server for a sharp size instead of the small preview. */
internal fun hiRes(url: String?): String? = url?.replace(Regex("=w\\d+-h\\d+"), "=w800-h800")

internal fun copyText(text: String) =
    java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection(text), null)
