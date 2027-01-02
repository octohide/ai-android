package com.sdev.chatassistant.ui

import com.sdev.chatassistant.data.loc

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import coil.request.ImageRequest
import coil.request.videoFrameMillis
import com.sdev.chatassistant.data.Agent
import com.sdev.chatassistant.data.VideoTemplate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    vm: AppViewModel,
    openChat: (String) -> Unit,
    openCreate: (String) -> Unit,
    openTemplate: (String) -> Unit,
    openProfile: () -> Unit = {},
) {
    val catalog = vm.catalog
    Scaffold(topBar = {
        TopAppBar(title = { Text(loc("AI Chat & Video"), fontWeight = FontWeight.SemiBold) }, actions = {
            BalanceChip(vm.balance)
            IconButton(onClick = openProfile) { Icon(androidx.compose.material.icons.Icons.Default.AccountCircle, loc("Account"), tint = if (vm.email != null) Accent else MaterialTheme.colorScheme.onSurfaceVariant) }
        })
    }) { pad ->
        if (catalog == null) {
            if (vm.catalogError != null) Box(Modifier.padding(pad)) { ErrorBox(vm.catalogError!!) { vm.loadCatalog() } }
            else Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Accent) }
            return@Scaffold
        }
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
            Text(loc("What do you want to create?"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 16.dp))
            Spacer(Modifier.height(14.dp))
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                QuickAction(loc("Chat"), loc("Ask anything"), Icons.AutoMirrored.Filled.Chat, Color(0xFF10B981), Modifier.weight(1f)) {
                    vm.defaultModelId()?.let { openChat(vm.newChat(it)) }
                }
                QuickAction(loc("Image"), loc("From text or photo"), Icons.Default.Image, Color(0xFF8B5CF6), Modifier.weight(1f)) { openCreate("image") }
                QuickAction(loc("Video"), loc("AI video maker"), Icons.Default.Movie, Color(0xFFEF4444), Modifier.weight(1f)) { openCreate("video") }
            }

            if (catalog.templates.isNotEmpty()) {
                Spacer(Modifier.height(22.dp))
                Text(loc("Trending templates"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 16.dp))
                Spacer(Modifier.height(10.dp))
                // Two rows that scroll sideways; cards grow on tablets.
                val wide = LocalConfiguration.current.screenWidthDp > 600
                val cardW = if (wide) 170.dp else 128.dp
                val cardH = cardW * 1.6f + 56.dp
                LazyHorizontalGrid(
                    rows = GridCells.Fixed(2),
                    modifier = Modifier.height(cardH * 2 + 12.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(catalog.templates, key = { it.id }) { t ->
                        TemplateCard(t, vm.model(t.modelId)?.title.orEmpty(), Modifier.width(cardW)) { openTemplate(t.id) }
                    }
                }
            }

            if (vm.agents.isNotEmpty()) {
                Spacer(Modifier.height(22.dp))
                Text(loc("Meet Experts"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 16.dp))
                Spacer(Modifier.height(6.dp))
                vm.agents.forEach { a -> AgentRow(a) { vm.startAgentChat(a)?.let(openChat) } }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun QuickAction(title: String, subtitle: String, icon: ImageVector, color: Color, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).background(color.copy(alpha = 0.18f)).clickable(onClick = onClick).padding(12.dp),
    ) {
        Icon(icon, null, tint = color)
        Spacer(Modifier.height(8.dp))
        Text(title, fontWeight = FontWeight.SemiBold)
        Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
fun TemplateCard(t: VideoTemplate, modelTitle: String, modifier: Modifier, onClick: () -> Unit) {
    val context = LocalContext.current
    Column(modifier.clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f / 1.6f).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
            if (t.coverVideoUrl != null) {
                val req = ImageRequest.Builder(context).data(t.coverVideoUrl)
                    .decoderFactory(VideoFrameDecoder.Factory()).videoFrameMillis(1500L).crossfade(true).build()
                AsyncImage(req, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Text(t.emoji, Modifier.align(Alignment.Center), style = MaterialTheme.typography.displaySmall)
            }
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.6f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.7f))))
            t.badge?.let {
                Text(it, style = MaterialTheme.typography.labelSmall, color = Color.Black, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(6.dp).clip(RoundedCornerShape(6.dp)).background(Accent).padding(horizontal = 6.dp, vertical = 2.dp))
            }
            Text("⚡${t.credits} · ${t.duration} " + loc("sec"), color = Color.White, style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.align(Alignment.BottomStart).padding(8.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(t.title, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(modelTitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
private fun AgentRow(a: Agent, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (a.iconUrl.isNotBlank()) {
            AsyncImage(a.iconUrl, null, contentScale = ContentScale.Crop,
                modifier = Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant))
        } else {
            val (emoji, tint) = agentBadge(a.title)
            Box(Modifier.size(44.dp).clip(CircleShape).background(tint.copy(alpha = 0.22f)), contentAlignment = Alignment.Center) {
                Text(emoji, fontSize = 22.sp)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(a.title, fontWeight = FontWeight.Medium)
            Text(a.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Fallback badge when an expert has no icon: an emoji that fits the title and a soft color. */
private fun agentBadge(title: String): Pair<String, Color> {
    val t = title.lowercase()
    val emoji = listOf(
        "translat" to "🌍", "homework" to "📐", "email" to "✉️", "message" to "✉️", "summar" to "📝",
        "writing" to "✍️", "grammar" to "🔤", "prompt" to "🎨", "fashion" to "👗", "interior" to "🛋️",
        "relationship" to "💞", "motivation" to "🔥", "study" to "📚", "idea" to "💡", "astrolog" to "🔮",
        "dream" to "🌙", "gift" to "🎁", "business" to "📈", "marketing" to "📈", "product" to "🛍️",
        "seo" to "🔎", "financ" to "💰", "legal" to "⚖️", "travel" to "✈️", "fitness" to "💪",
        "nutrition" to "🥗", "recipe" to "🍳", "code" to "💻", "program" to "💻", "health" to "🩺",
    ).firstOrNull { t.contains(it.first) }?.second ?: "🤖"
    val palette = listOf(Color(0xFF10B981), Color(0xFF8B5CF6), Color(0xFFF59E0B), Color(0xFF3B82F6), Color(0xFFEF4444), Color(0xFFEC4899))
    return emoji to palette[(title.hashCode() and 0x7fffffff) % palette.size]
}
