package com.sdev.chatassistant.ui

import com.sdev.chatassistant.data.loc

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import coil.request.ImageRequest
import coil.request.videoFrameMillis
import com.sdev.chatassistant.data.Creation
import com.sdev.chatassistant.data.Saver
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreationsScreen(vm: AppViewModel, open: (String) -> Unit) {
    var tab by rememberSaveable { mutableStateOf("all") }
    LaunchedEffect(Unit) { vm.loadCreations() }
    val items = vm.creations.filter { tab == "all" || (tab == "video") == it.isVideo }

    Scaffold(topBar = {
        CenterAlignedTopAppBar(title = { Text(loc("My Creations"), fontWeight = FontWeight.SemiBold) }, actions = { BalanceChip(vm.balance) })
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                listOf("all" to loc("All"), "image" to loc("Images"), "video" to loc("Videos")).forEachIndexed { i, (k, label) ->
                    SegmentedButton(
                        selected = tab == k, onClick = { tab = k }, shape = SegmentedButtonDefaults.itemShape(i, 3),
                        colors = SegmentedButtonDefaults.colors(activeContainerColor = Accent, activeContentColor = MaterialTheme.colorScheme.onPrimary),
                    ) { Text(label) }
                }
            }
            when {
                vm.creationsLoading && vm.creations.isEmpty() ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Accent) }
                items.isEmpty() -> Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text(loc("Your images and videos will appear here."), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(160.dp),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (vm.email == null) item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                        Column {
                            SaveAccountCard(vm, loc("Sign in with Google to keep your creations and credits if you reinstall or change phones."))
                            vm.accountMessage?.let { Text(it, color = Accent, modifier = Modifier.padding(top = 6.dp)) }
                        }
                    }
                    items(items, key = { it.id }) { c -> CreationTile(c) { if (c.status == "done") open(c.id) } }
                }
            }
        }
    }
}

@Composable
private fun CreationTile(c: Creation, onClick: () -> Unit) {
    val context = LocalContext.current
    Box(
        Modifier.aspectRatio(0.62f).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceVariant).clickable(onClick = onClick),
    ) {
        when (c.status) {
            "done" -> {
                val request = ImageRequest.Builder(context).data(c.url).apply {
                    if (c.isVideo) { decoderFactory(VideoFrameDecoder.Factory()); videoFrameMillis(1000L) }
                }.crossfade(true).build()
                AsyncImage(request, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                if (c.isVideo) Icon(Icons.Default.PlayCircle, null, tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.align(Alignment.Center).size(48.dp))
            }
            "pending" -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = Accent)
                Spacer(Modifier.height(10.dp))
                Text(if (c.isVideo) loc("Making your video…\n1–3 min") else loc("Making…"), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> Text(c.error ?: loc("Failed"), Modifier.align(Alignment.Center).padding(12.dp), color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall)
        }
        Text(
            c.prompt, maxLines = 2, overflow = TextOverflow.Ellipsis, color = Color.White, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Color.Black.copy(alpha = 0.45f)).padding(8.dp),
        )
        Text(
            if (c.isVideo) loc("VIDEO") else loc("IMAGE"), style = MaterialTheme.typography.labelSmall, color = Color.White,
            modifier = Modifier.align(Alignment.TopStart).padding(8.dp).clip(RoundedCornerShape(8.dp))
                .background(Color.Black.copy(alpha = 0.5f)).padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

private val REASONS = listOf("sexual" to loc("Sexual content"), "violence" to loc("Violence"), "offensive" to loc("Offensive"), "misinformation" to loc("Misinformation"), "other" to loc("Other"))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ViewerScreen(vm: AppViewModel, id: String, back: () -> Unit) {
    val c = vm.creation(id) ?: run { LaunchedEffect(Unit) { back() }; return }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var reportOpen by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = Color.Black,
        topBar = {
            TopAppBar(
                title = { Text(c.modelTitle, maxLines = 1) },
                navigationIcon = { IconButton(onClick = back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, loc("Back")) } },
                actions = {
                    IconButton(onClick = {
                        scope.launch {
                            val ok = runCatching { Saver.save(context, c.url!!, c.isVideo) }.isSuccess
                            Toast.makeText(context, if (ok) loc("Saved to gallery") else loc("Couldn't save"), Toast.LENGTH_SHORT).show()
                        }
                    }) { Icon(Icons.Default.Download, loc("Save")) }
                    IconButton(onClick = { reportOpen = true }) { Icon(Icons.Default.Flag, loc("Report")) }
                    IconButton(onClick = { vm.deleteCreation(c.id); back() }) { Icon(Icons.Default.Delete, loc("Delete")) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Black),
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (c.isVideo) VideoPlayer(c.url!!) else AsyncImage(c.url, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            }
            Text(c.prompt, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    if (reportOpen) AlertDialog(
        onDismissRequest = { reportOpen = false },
        title = { Text(loc("Report this result")) },
        text = {
            Column {
                REASONS.forEach { (key, label) ->
                    TextButton(onClick = {
                        reportOpen = false
                        scope.launch {
                            val ok = vm.report(c, key)
                            Toast.makeText(context, if (ok) loc("Thanks, we'll review it") else loc("Couldn't send the report"), Toast.LENGTH_SHORT).show()
                        }
                    }, modifier = Modifier.fillMaxWidth()) { Text(label) }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { reportOpen = false }) { Text(loc("Cancel")) } },
    )
}

@Composable
private fun VideoPlayer(url: String) {
    val context = LocalContext.current
    val player = remember(url) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(url))
            repeatMode = Player.REPEAT_MODE_ONE
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    AndroidView(factory = { PlayerView(it).apply { this.player = player } }, modifier = Modifier.fillMaxSize())
}
