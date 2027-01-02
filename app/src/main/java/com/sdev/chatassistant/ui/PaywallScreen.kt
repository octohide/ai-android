package com.sdev.chatassistant.ui

import com.sdev.chatassistant.data.loc

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sdev.chatassistant.data.ApiError
import com.sdev.chatassistant.data.Billing
import com.sdev.chatassistant.data.StoreItem

/** Any screen can open the paywall without passing navigation around. */
val LocalOpenPaywall = staticCompositionLocalOf<() -> Unit> { {} }

/** Error banner; when credits ran out it offers the paywall. */
@Composable
fun PayError(err: ApiError) {
    val open = LocalOpenPaywall.current
    Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(12.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text(err.message ?: loc("Error"), color = MaterialTheme.colorScheme.onErrorContainer)
            if (err.needsPayment) {
                Spacer(Modifier.height(8.dp))
                Button(onClick = open, colors = ButtonDefaults.buttonColors(containerColor = Accent)) { Text(loc("Get credits")) }
            }
        }
    }
}

private fun periodName(p: String) = when (p) {
    "P1W" -> loc("week"); "P1M" -> loc("month"); "P3M" -> loc("3 months"); "P6M" -> loc("6 months"); "P1Y" -> loc("year"); else -> p
}

private fun planTitle(p: String) = when (p) {
    "P1W" -> loc("Weekly"); "P1M" -> loc("Monthly"); "P3M" -> loc("3 months"); "P6M" -> loc("6 months"); "P1Y" -> loc("Yearly"); else -> loc("Premium")
}

@Composable
fun PaywallScreen(vm: AppViewModel, close: () -> Unit) {
    val context = LocalContext.current
    val items by Billing.items.collectAsStateWithLifecycle()
    val message by Billing.message.collectAsStateWithLifecycle()
    val busy by Billing.busy.collectAsStateWithLifecycle()
    val subs = items.filter { it.isSubscription }
    val packs = items.filter { !it.isSubscription }
    var selected by remember(subs) { mutableStateOf(subs.firstOrNull()?.id) }
    val catalog = vm.catalog

    LaunchedEffect(catalog) {
        catalog?.let { Billing.load(it.subscriptionIds, it.creditPacks.keys) }
        Billing.message.value = null
    }

    fun buy(item: StoreItem) { (context as? Activity)?.let { Billing.buy(it, item) } }
    fun open(url: String) = context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Spacer(Modifier.height(24.dp))
            Text(loc("Get Premium"), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            listOf(
                loc("Credits for videos and images every period"),
                loc("Best AI models: GPT, Claude, Gemini and more"),
                loc("More fast messages in chat"),
                loc("Unused credit packs never expire"),
            ).forEach {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.CheckCircle, null, tint = Accent, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp)); Text(it)
                }
            }

            if (items.isEmpty()) {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    if (message == null) CircularProgressIndicator(color = Accent)
                }
            }

            subs.forEach { s ->
                val credits = catalog?.planCredits?.get(s.id)
                val on = s.id == selected
                Surface(
                    onClick = { selected = s.id },
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(if (on) 2.dp else 1.dp, if (on) Accent else MaterialTheme.colorScheme.outlineVariant),
                    color = if (on) Accent.copy(alpha = 0.10f) else Color.Transparent,
                ) {
                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(planTitle(s.period), fontWeight = FontWeight.SemiBold)
                                if (s.period == "P1Y") {
                                    Spacer(Modifier.width(8.dp))
                                    Text(loc("BEST VALUE"), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = Color.Black,
                                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Accent).padding(horizontal = 6.dp, vertical = 2.dp))
                                }
                            }
                            val sub = listOfNotNull(s.trialText, credits?.let { "⚡$it " + loc("credits") + " / " + if (s.period == "P1W") loc("week") else loc("month") }).joinToString(" · ")
                            if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text("${s.price} / ${periodName(s.period)}", fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            if (subs.isNotEmpty()) {
                val chosen = subs.firstOrNull { it.id == selected }
                Button(
                    onClick = { chosen?.let(::buy) }, enabled = chosen != null && !busy,
                    modifier = Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Accent),
                ) {
                    if (busy) CircularProgressIndicator(Modifier.size(22.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp)
                    else Text(if (chosen?.trialText != null) loc("Start free trial") else loc("Continue"), fontWeight = FontWeight.SemiBold)
                }
                Text(
                    loc("Renews automatically until canceled. Cancel anytime in Google Play → Subscriptions."),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
                )
            }

            if (packs.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(loc("Credit packs"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(loc("One-time purchase. Credits never expire."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                packs.forEach { p ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable(enabled = !busy) { buy(p) }.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("⚡${catalog?.creditPacks?.get(p.id) ?: ""} " + loc("credits"), Modifier.weight(1f), fontWeight = FontWeight.Medium)
                        Text(p.price, color = Accent, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            if (vm.email == null) SaveAccountCard(vm, loc("Sign in with Google so your purchases and credits are never lost."))
            vm.accountMessage?.let { Text(it, color = Accent, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) }

            message?.let { Text(it, color = Accent, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                TextButton(onClick = { Billing.restore(userAsked = true) }) { Text(loc("Restore")) }
                TextButton(onClick = { open("https://www.ultranex.info/termsofuse.html") }) { Text(loc("Terms")) }
                TextButton(onClick = { open("https://www.ultranex.info/privacypolicy.html") }) { Text(loc("Privacy")) }
            }
        }
        IconButton(onClick = close, modifier = Modifier.statusBarsPadding().align(Alignment.TopEnd).padding(8.dp)) {
            Icon(Icons.Default.Close, loc("Close"))
        }
    }
}
