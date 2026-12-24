package com.watermelon.music.ui.premium

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Icon
import androidx.compose.material.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.watermelon.music.data.AuthRepository
import com.watermelon.music.data.GamificationEngine
import com.watermelon.music.data.Payments
import com.watermelon.music.data.social.attempt
import com.watermelon.music.data.social.friendly
import com.watermelon.music.ui.components.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val gold = Color(0xFFFFC93C)

/** The user's plan, or the two plans to buy. Paying happens on Cashfree's page in the browser. */
@Composable
fun PremiumScreen() {
    val scope = rememberCoroutineScope()
    val browser = LocalUriHandler.current
    var profile by remember { mutableStateOf<Result<AuthRepository.ProfileRow>?>(null) }
    var plans by remember { mutableStateOf<Result<List<Payments.Plan>>?>(null) }
    var pending by remember { mutableStateOf(Payments.pending()) }
    var busy by remember { mutableStateOf<String?>(null) }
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

    Box(Modifier.fillMaxSize().background(Colors.background), Alignment.Center) {
        val p = profile
        when {
            p == null -> Loading()
            p.isFailure -> EmptyNote(Icons.Default.WorkspacePremium, "Couldn't load your plan", friendly(p.exceptionOrNull()!!))
            else -> Column(
                Modifier.verticalScroll(rememberScrollState()).padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val me = p.getOrThrow()
                Icon(Icons.Default.WorkspacePremium, null, tint = gold, modifier = Modifier.size(72.dp))
                Title(if (me.is_premium == true) "You have ${GamificationEngine.planDisplayLabel(me.plan)}" else "Watermelon Premium")
                if (me.is_premium == true) {
                    Quiet(endOf(me.plan_expires_at)?.let { "Active until $it. It ends by itself and never renews." } ?: "Thank you for supporting Watermelon.")
                    return@Column
                }
                Quiet("No ads in the phone app, on the same account. The Windows app has no ads for anyone.")
                Spacer(Modifier.height(10.dp))
                pending?.let {
                    Column(
                        Modifier.width(560.dp).background(Colors.card, RoundedCornerShape(16.dp)).padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Finish the payment in your browser", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Quiet("Premium turns on here by itself once Cashfree confirms it.")
                        ActionButton("I didn't pay", kind = Kind.QUIET) { Payments.forget(); pending = null }
                    }
                }
                note?.let { Text(it, color = Colors.soft, fontSize = 14.sp, textAlign = TextAlign.Center) }
                val list = plans
                when {
                    list == null -> Loading()
                    list.isFailure -> Quiet("Prices can't be loaded right now. Try again in a minute.")
                    else -> Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        list.getOrThrow().sortedByDescending { it.days }.forEach { plan ->
                            PlanCard(plan, busy == plan.id, busy == null && pending == null) {
                                busy = plan.id; note = null
                                scope.launch {
                                    attempt { Payments.order(plan).also { browser.openUri(it.link) } }
                                        .onSuccess { pending = it.id }.onFailure { note = friendly(it) }
                                    busy = null
                                }
                            }
                        }
                    }
                }
                Quiet("One payment by UPI, card or net banking. No auto-renewal.")
            }
        }
    }
}

@Composable
private fun PlanCard(plan: Payments.Plan, busy: Boolean, enabled: Boolean, onBuy: () -> Unit) {
    val year = plan.days >= 365
    Column(
        Modifier.width(272.dp).background(Colors.card, RoundedCornerShape(18.dp))
            .border(if (year) 2.dp else 1.dp, if (year) Colors.red else Colors.raised, RoundedCornerShape(18.dp)).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(if (year) "Yearly" else "Monthly", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Row(verticalAlignment = Alignment.Bottom) {
            Text("₹${plan.amount}", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold)
            Text(if (year) " / year" else " / month", color = Colors.muted, fontSize = 14.sp, modifier = Modifier.padding(bottom = 6.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.CheckCircle, null, tint = Colors.green, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(10.dp))
            Text("No ads for ${plan.days} days", color = Color.White, fontSize = 14.sp)
        }
        ActionButton(if (year) "Get yearly" else "Get monthly", Modifier.fillMaxWidth(), kind = if (year) Kind.PRIMARY else Kind.QUIET, enabled = enabled, busy = busy, onClick = onBuy)
    }
}

@Composable private fun Title(text: String) = Text(text, color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
@Composable private fun Quiet(text: String) = Text(text, color = Colors.muted, fontSize = 15.sp, textAlign = TextAlign.Center)

private fun endOf(iso: String?): String? =
    runCatching { LocalDate.parse(iso!!.take(10)).format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH)) }.getOrNull()
