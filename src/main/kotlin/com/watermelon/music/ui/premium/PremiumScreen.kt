package com.watermelon.music.ui.premium

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.Icon
import androidx.compose.material.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.watermelon.music.data.AuthRepository
import com.watermelon.music.data.GamificationEngine
import com.watermelon.music.data.social.attempt
import com.watermelon.music.data.social.friendly
import com.watermelon.music.ui.components.*

/** The user's real plan. Premium can't be bought yet, the same as on the phone. */
@Composable
fun PremiumScreen() {
    var plan by remember { mutableStateOf<Result<String?>?>(null) }
    LaunchedEffect(Unit) { plan = attempt { AuthRepository().fetchProfile().plan } }
    Box(Modifier.fillMaxSize().background(Colors.background).padding(28.dp), Alignment.Center) {
        val p = plan
        when {
            p == null -> Loading()
            p.isFailure -> EmptyNote(Icons.Default.WorkspacePremium, "Couldn't load your plan", friendly(p.exceptionOrNull()!!))
            else -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val premium = GamificationEngine.isPremium(p.getOrNull())
                Icon(Icons.Default.WorkspacePremium, null, tint = Color(0xFFFFC93C), modifier = Modifier.size(84.dp))
                Text(if (premium) "You have ${GamificationEngine.planDisplayLabel(p.getOrNull())}" else "Watermelon Premium", color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.ExtraBold)
                Text(
                    if (premium) "Thank you for supporting Watermelon." else "Coming soon. Until then, everything in the Windows app is free, without ads.",
                    color = Colors.muted, fontSize = 16.sp, textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(10.dp))
                listOf("Music without ads", "High quality sound", "Downloads for listening offline").forEach {
                    Row(Modifier.width(320.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.CheckCircle, null, tint = Colors.green, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(12.dp))
                        Text(it, color = Color.White, fontSize = 15.sp)
                    }
                }
            }
        }
    }
}
