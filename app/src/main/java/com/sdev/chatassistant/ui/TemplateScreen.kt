package com.sdev.chatassistant.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.sdev.chatassistant.data.ImageInput
import com.sdev.chatassistant.data.InputImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TemplateScreen(vm: AppViewModel, id: String, back: () -> Unit, onStarted: () -> Unit) {
    val t = vm.template(id) ?: run { LaunchedEffect(Unit) { back() }; return }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val photos = remember { mutableStateListOf<Uri?>().apply { repeat(t.inputs.size) { add(null) } } }
    var text by rememberSaveable { mutableStateOf("") }
    var slot by remember { mutableIntStateOf(0) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) photos[slot] = uri }
    val ready = t.inputs.indices.all { t.inputs[it].optional || photos[it] != null }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(t.title, fontWeight = FontWeight.SemiBold) },
            navigationIcon = { IconButton(onClick = back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            actions = { BalanceChip(vm.balance) },
        )
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (t.coverVideoUrl != null) CoverPlayer(t.coverVideoUrl)
            Text(t.subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("${vm.model(t.modelId)?.title.orEmpty()} · ${t.duration} sec", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                t.inputs.forEachIndexed { i, input ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            Modifier.size(104.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                                .border(1.dp, Accent.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                                .clickable { slot = i; picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                            contentAlignment = Alignment.Center,
                        ) {
                            val uri = photos[i]
                            if (uri == null) Icon(Icons.Default.AddPhotoAlternate, null, tint = Accent)
                            else {
                                AsyncImage(uri, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                IconButton(onClick = { photos[i] = null }, modifier = Modifier.align(Alignment.TopEnd).size(28.dp)) { Icon(Icons.Default.Close, "Remove") }
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(input.label + if (input.optional) " (optional)" else "", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            t.text?.let { ti ->
                OutlinedTextField(
                    value = text, onValueChange = { if (it.length <= ti.maxLength) text = it },
                    label = { Text(ti.label) }, placeholder = { Text(ti.placeholder) },
                    modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
                )
            }

            vm.generateError?.let { err ->
                Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(12.dp)) {
                    Text(if (err.needsPayment) "${err.message}\nBuying credits on Android is coming soon." else (err.message ?: "Error"),
                        Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onErrorContainer)
                }
            }

            Button(
                onClick = {
                    scope.launch {
                        val images = withContext(Dispatchers.IO) {
                            t.inputs.indices.mapNotNull { i -> photos[i]?.let { InputImage(t.inputs[i].role, ImageInput.dataUrl(context, it)) } }
                        }
                        vm.runTemplate(t, images, text.ifBlank { t.text?.default }, onStarted)
                    }
                },
                enabled = ready && !vm.generating,
                modifier = Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Accent),
            ) {
                if (vm.generating) CircularProgressIndicator(Modifier.size(22.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp)
                else Text(if (ready) "Create · ⚡${t.credits}" else "Add your photo", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** The template's sample video, looping with sound (the user opened it to see it). */
@Composable
private fun CoverPlayer(url: String) {
    val context = LocalContext.current
    val player = remember(url) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(url)); repeatMode = Player.REPEAT_MODE_ONE; prepare(); playWhenReady = true
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    AndroidView(
        factory = { PlayerView(it).apply { this.player = player; useController = false; resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT } },
        modifier = Modifier.fillMaxWidth().height(420.dp).clip(RoundedCornerShape(16.dp)),
    )
}
