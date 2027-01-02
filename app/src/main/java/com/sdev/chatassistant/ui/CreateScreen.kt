package com.sdev.chatassistant.ui

import com.sdev.chatassistant.data.loc

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AutoAwesome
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
import coil.compose.AsyncImage
import com.sdev.chatassistant.data.AIModel
import com.sdev.chatassistant.data.ImageInput
import com.sdev.chatassistant.data.InputImage
import com.sdev.chatassistant.data.Option
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CreateScreen(vm: AppViewModel, onStarted: () -> Unit) {
    val catalog = vm.catalog
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val kind = vm.createKind
    val models = if (kind == "video") catalog?.videoModels.orEmpty() else catalog?.imageModels.orEmpty()
    var modelId by rememberSaveable(kind) { mutableStateOf<String?>(null) }
    val model = models.firstOrNull { it.id == modelId } ?: models.firstOrNull()
    var prompt by rememberSaveable { mutableStateOf("") }
    var enhancing by remember { mutableStateOf(false) }
    // Photos: role -> uri. Start/end frames and references can't be mixed (the server refuses it).
    var first by remember { mutableStateOf<Uri?>(null) }
    var last by remember { mutableStateOf<Uri?>(null) }
    var refs by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var duration by remember(model?.id) { mutableStateOf(model?.defaultDuration ?: model?.durations?.firstOrNull()) }
    var aspect by remember(model?.id) { mutableStateOf(model?.aspectRatios?.firstOrNull()) }
    var camera by rememberSaveable { mutableStateOf("auto") }
    var light by rememberSaveable { mutableStateOf("auto") }
    var pickTarget by remember { mutableStateOf("first_frame") }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        when (pickTarget) {
            "first_frame" -> { first = uri; refs = emptyList() }
            "last_frame" -> { last = uri; refs = emptyList() }
            else -> { refs = refs + uri; first = null; last = null }
        }
    }
    fun pick(role: String) { pickTarget = role; picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }

    // Drop photos the newly chosen model can't take.
    LaunchedEffect(model?.id) {
        val inputs = model?.inputs.orEmpty()
        if ("first_frame" !in inputs) first = null
        if ("last_frame" !in inputs) last = null
        if ("reference" !in inputs) refs = emptyList() else refs = refs.take(model?.maxReferenceImages ?: 0)
    }

    Scaffold(topBar = {
        CenterAlignedTopAppBar(
            title = { Text(loc("Create"), fontWeight = FontWeight.SemiBold) },
            actions = { BalanceChip(vm.balance) },
        )
    }) { pad ->
        if (catalog == null) {
            Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Accent) }
            return@Scaffold
        }
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf("video" to loc("Video"), "image" to loc("Image")).forEachIndexed { i, (k, label) ->
                    SegmentedButton(
                        selected = kind == k, onClick = { vm.createKind = k },
                        shape = SegmentedButtonDefaults.itemShape(i, 2),
                        colors = SegmentedButtonDefaults.colors(activeContainerColor = Accent, activeContentColor = MaterialTheme.colorScheme.onPrimary),
                    ) { Text(label) }
                }
            }

            Section(loc("Model"))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(models, key = { it.id }) { m -> ModelCard(m, m.id == model?.id) { modelId = m.id } }
            }
            val description = model?.description.orEmpty()
            if (description.isNotBlank()) Text(description, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)

            Section(loc("Describe it"))
            OutlinedTextField(
                value = prompt, onValueChange = { prompt = it }, modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp),
                placeholder = { Text(if (kind == "video") loc("A golden retriever surfing a wave at sunset, cinematic") else loc("A cozy winter cabin in the mountains at dusk")) },
                shape = RoundedCornerShape(14.dp),
            )
            TextButton(
                onClick = {
                    enhancing = true
                    scope.launch { vm.enhance(prompt, kind)?.let { prompt = it }; enhancing = false }
                },
                enabled = prompt.isNotBlank() && !enhancing,
            ) {
                Icon(Icons.Default.AutoAwesome, null, tint = Accent); Spacer(Modifier.width(6.dp))
                Text(if (enhancing) loc("Improving…") else loc("Improve prompt"), color = Accent)
            }

            val inputs = model?.inputs.orEmpty()
            if (inputs.isNotEmpty()) {
                Section(loc("Photos (optional)"))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if ("first_frame" in inputs) PhotoSlot(loc("Start frame"), first, { pick("first_frame") }) { first = null; last = null }
                    if ("last_frame" in inputs && first != null) PhotoSlot(loc("End frame"), last, { pick("last_frame") }) { last = null }
                    if ("reference" in inputs) {
                        refs.forEachIndexed { i, uri -> PhotoSlot(loc("Reference") + " ${i + 1}", uri, {}) { refs = refs.filterIndexed { j, _ -> j != i } } }
                        if (refs.size < (model?.maxReferenceImages ?: 0)) PhotoSlot(if (kind == "image") loc("Your photo") else loc("Reference"), null, { pick("reference") }) {}
                    }
                }
                if ("reference" in inputs && "first_frame" in inputs) {
                    Text(loc("Use a start frame or reference photos, not both."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            if (kind == "video" && model != null) {
                if (model.durations.size > 1) {
                    Section(loc("Length"))
                    ChoiceRow(model.durations.map { Option(it.toString(), "$it s") }, duration?.toString()) { duration = it.toInt() }
                }
                if (model.aspectRatios.size > 1) {
                    Section(loc("Format"))
                    ChoiceRow(model.aspectRatios.map { Option(it, it) }, aspect) { aspect = it }
                }
                if (model.cameraControl && catalog.cameraMoves.isNotEmpty()) {
                    Section(loc("Camera"))
                    ChoiceRow(catalog.cameraMoves, camera) { camera = it }
                }
                if (catalog.lighting.isNotEmpty()) {
                    Section(loc("Light"))
                    ChoiceRow(catalog.lighting, light) { light = it }
                }
            }

            vm.generateError?.let { err ->
                PayError(err)
            }

            val price = model?.price(if (kind == "video") duration else null) ?: 0
            Button(
                onClick = {
                    val m = model ?: return@Button
                    scope.launch {
                        val images = withContext(Dispatchers.IO) {
                            buildList {
                                first?.let { add(InputImage("first_frame", ImageInput.dataUrl(context, it))) }
                                last?.let { add(InputImage("last_frame", ImageInput.dataUrl(context, it))) }
                                refs.forEach { add(InputImage("reference", ImageInput.dataUrl(context, it))) }
                            }
                        }
                        vm.generate(m, prompt.trim(), images, duration, aspect, camera.takeIf { it != "auto" }, light) {
                            prompt = ""; first = null; last = null; refs = emptyList(); onStarted()
                        }
                    }
                },
                enabled = model != null && prompt.isNotBlank() && !vm.generating,
                modifier = Modifier.fillMaxWidth().height(54.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Accent),
            ) {
                if (vm.generating) CircularProgressIndicator(Modifier.size(22.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp)
                else Text(if (model?.isFree == true) loc("Create") + " · " + loc("Free") else loc("Create") + " · ⚡$price", fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Section(title: String) = Text(title, fontWeight = FontWeight.SemiBold)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelCard(m: AIModel, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = if (selected) BorderStroke(2.dp, Accent) else null,
        modifier = Modifier.width(150.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(m.title, fontWeight = FontWeight.Medium, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                m.badge?.let { Spacer(Modifier.width(6.dp)); Text(it, style = MaterialTheme.typography.labelSmall, color = Accent) }
            }
            Text(
                when {
                    m.isFree -> loc("Free")
                    m.creditsPerSecond > 0 -> "⚡${m.creditsPerSecond}/" + loc("sec")
                    else -> "⚡${m.credits}"
                },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChoiceRow(options: List<Option>, selected: String?, onPick: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o ->
            FilterChip(
                selected = o.id == selected, onClick = { onPick(o.id) }, label = { Text(loc(o.title)) },
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Accent, selectedLabelColor = MaterialTheme.colorScheme.onPrimary),
            )
        }
    }
}

@Composable
private fun PhotoSlot(label: String, uri: Uri?, onPick: () -> Unit, onRemove: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(92.dp).clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                .clickable(enabled = uri == null, onClick = onPick),
            contentAlignment = Alignment.Center,
        ) {
            if (uri == null) Icon(Icons.Default.AddPhotoAlternate, null, tint = Accent)
            else {
                AsyncImage(uri, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                IconButton(onClick = onRemove, modifier = Modifier.align(Alignment.TopEnd).size(28.dp)) {
                    Icon(Icons.Default.Close, loc("Remove"), tint = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Credits left. Tap it to see your account ID (support uses it to add credits or check purchases). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BalanceChip(balance: Int?) {
    if (balance == null) return
    var info by remember { mutableStateOf(false) }
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val uid = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
    Surface(
        onClick = { info = true },
        shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.padding(end = 12.dp),
    ) {
        Text("⚡$balance", Modifier.padding(horizontal = 12.dp, vertical = 6.dp), color = Accent, fontWeight = FontWeight.SemiBold)
    }
    val openPaywall = LocalOpenPaywall.current
    if (info) AlertDialog(
        onDismissRequest = { info = false },
        title = { Text(loc("Credits:") + " $balance") },
        text = {
            Column {
                Text(loc("Your account ID:") + "\n$uid")
                TextButton(onClick = { clipboard.setText(androidx.compose.ui.text.AnnotatedString(uid)) }, contentPadding = PaddingValues(0.dp)) { Text(loc("Copy ID")) }
            }
        },
        confirmButton = { Button(onClick = { info = false; openPaywall() }, colors = ButtonDefaults.buttonColors(containerColor = Accent)) { Text(loc("Get credits")) } },
        dismissButton = { TextButton(onClick = { info = false }) { Text(loc("Close")) } },
    )
}
