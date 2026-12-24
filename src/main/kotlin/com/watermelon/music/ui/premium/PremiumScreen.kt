package com.watermelon.music.ui.premium

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Icon
import androidx.compose.material.RadioButton
import androidx.compose.material.RadioButtonDefaults
import androidx.compose.material.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.watermelon.music.data.AuthRepository
import com.watermelon.music.data.Payments
import com.watermelon.music.data.social.attempt
import com.watermelon.music.data.social.friendly
import com.watermelon.music.ui.components.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** The user's plan, or the two plans to buy. Paying happens on Cashfree's page in the browser. */
@Composable
fun PremiumScreen() {
    val scope = rememberCoroutineScope()
    val browser = LocalUriHandler.current
    var profile by remember { mutableStateOf<Result<AuthRepository.ProfileRow>?>(null) }
    var plans by remember { mutableStateOf<Result<List<Payments.Plan>>?>(null) }
    var pending by remember { mutableStateOf(Payments.pending()) }
    var busy by remember { mutableStateOf(false) }
    var chosenId by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    var round by remember { mutableStateOf(0) }

    LaunchedEffect(round) {
        val p = attempt { AuthRepository().fetchProfile() }
        profile = p
        if (p.getOrNull()?.is_premium == false) plans = attempt { Payments.plans() }
    }
    // While an order is open, ask every few seconds whether it has been paid.
    LaunchedEffect(pending) {
        val order = pending ?: return@LaunchedEffect
        repeat(60) {
            if (attempt { Payments.confirm(order) }.getOrDefault(false)) {
                pending = null; note = null; profile = null; round++
                return@LaunchedEffect
            }
            delay(15_000)
        }
    }

    val p = profile
    Box(Modifier.fillMaxSize().background(Colors.background), Alignment.Center) {
        when {
            p == null -> Loading()
            p.isFailure -> EmptyNote(Icons.Default.WorkspacePremium, "Couldn't load your plan", friendly(p.exceptionOrNull()!!)) { ActionButton("Try again") { profile = null; round++ } }
            else -> Row(
                Modifier.widthIn(max = 1040.dp).verticalScroll(rememberScrollState()).padding(40.dp),
                horizontalArrangement = Arrangement.spacedBy(64.dp), verticalAlignment = Alignment.CenterVertically
            ) {
                val me = p.getOrThrow()
                val premium = me.is_premium == true
                Pitch(premium, Modifier.weight(1f))
                Column(
                    Modifier.weight(1f).background(Colors.card, RoundedCornerShape(24.dp)).border(1.dp, Color.White.copy(alpha = 0.07f), RoundedCornerShape(24.dp)).padding(26.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    val list = plans?.getOrNull().orEmpty().sortedByDescending { it.days }
                    val chosen = list.firstOrNull { it.id == chosenId } ?: list.firstOrNull()
                    note?.let { Text(it, color = Color.White, fontSize = 14.sp, modifier = Modifier.fillMaxWidth().background(Colors.red.copy(alpha = 0.16f), RoundedCornerShape(12.dp)).padding(14.dp)) }
                    when {
                        premium -> ActivePlan(me.plan_expires_at)
                        pending != null -> {
                            Heading("Finish the payment in your browser")
                            Quiet("Premium turns on here by itself once Cashfree confirms it.")
                            Loading()
                            ActionButton("I didn't pay", Modifier.fillMaxWidth(), kind = Kind.QUIET) { Payments.forget(); pending = null }
                        }
                        plans == null -> Loading()
                        chosen == null -> {
                            Quiet("Prices can't be loaded right now.")
                            ActionButton("Try again", Modifier.fillMaxWidth()) { plans = null; round++ }
                        }
                        else -> {
                            Heading("Choose a plan")
                            list.forEach { plan -> PlanRow(plan, list, plan.id == chosen.id) { chosenId = plan.id } }
                            ActionButton("Pay ₹${chosen.amount}", Modifier.fillMaxWidth().padding(top = 6.dp), busy = busy) {
                                busy = true; note = null
                                scope.launch {
                                    attempt { Payments.order(chosen).also { browser.openUri(it.link) } }
                                        .onSuccess { pending = it.id }.onFailure { note = friendly(it) }
                                    busy = false
                                }
                            }
                            Quiet("One payment by UPI, card or net banking. It never renews by itself.")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Pitch(premium: Boolean, modifier: Modifier) = Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource("watermelon_icon.png"), null, Modifier.size(34.dp).clip(RoundedCornerShape(9.dp))); Spacer(Modifier.width(12.dp))
        Text("Watermelon Premium", color = Colors.soft, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
    Text(if (premium) "Your music has no ads" else "Music without ads", color = Color.White, fontSize = 42.sp, lineHeight = 48.sp, fontWeight = FontWeight.ExtraBold)
    Text(
        if (premium) "Thank you for supporting Watermelon." else "Premium removes every ad in the phone app. It works with this account on any phone. The Windows app has no ads for anyone.",
        color = Colors.muted, fontSize = 16.sp, lineHeight = 24.sp
    )
    Spacer(Modifier.height(4.dp))
    listOfNotNull("No banner ads", "No video ads between songs", if (premium) null else "You help keep Watermelon running").forEach {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Check, null, tint = Colors.soft, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(12.dp))
            Text(it, color = Color.White, fontSize = 15.sp)
        }
    }
}

/** How much less than buying the shortest plan again and again; null when it isn't cheaper. */
private fun Payments.Plan.saving(all: List<Payments.Plan>): Int? {
    val short = all.minByOrNull { it.days }?.takeIf { it.days < days } ?: return null
    return (100 - amount * 100f / (short.amount * Math.round(days / 30.4f))).toInt().takeIf { it > 0 }
}

@Composable
private fun PlanRow(plan: Payments.Plan, all: List<Payments.Plan>, selected: Boolean, onSelect: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(if (selected) Colors.red.copy(alpha = 0.12f) else Colors.raised.copy(alpha = 0.5f))
            .border(if (selected) 2.dp else 1.dp, if (selected) Colors.red else Color.White.copy(alpha = 0.08f), shape)
            .selectable(selected, role = Role.RadioButton, onClick = onSelect).padding(18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected, null, colors = RadioButtonDefaults.colors(selectedColor = Colors.red, unselectedColor = Colors.muted))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(if (plan.days >= 365) "Yearly" else "Monthly", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text(plan.saving(all)?.let { "${plan.days} days, save $it%" } ?: "${plan.days} days", color = Colors.muted, fontSize = 13.sp)
        }
        Text("₹${plan.amount}", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
    }
}

@Composable
private fun ActivePlan(expiresAt: String?) {
    val end = runCatching { LocalDate.parse(expiresAt!!.take(10)) }.getOrNull()
    if (end == null) { Heading("Premium is on"); Quiet("Your plan has no end date."); return }
    val left = ChronoUnit.DAYS.between(LocalDate.now(), end).coerceAtLeast(0)
    Text(if (left == 0L) "Ends today" else if (left == 1L) "1 day left" else "$left days left", color = Colors.soft, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold)
    Quiet("Active until ${end.format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH))}. It ends by itself and never renews; you can buy it again here afterwards.")
}

@Composable private fun Heading(text: String) = Text(text, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
@Composable private fun Quiet(text: String) = Text(text, color = Colors.muted, fontSize = 14.sp, lineHeight = 21.sp)
