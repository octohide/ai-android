package com.sdev.chatassistant.ui

import com.sdev.chatassistant.data.loc

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.google.firebase.auth.FirebaseAuth
import com.sdev.chatassistant.data.Billing

/** loc("Sign in with Google") button used on several screens. */
@Composable
fun GoogleSignInButton(vm: AppViewModel, modifier: Modifier = Modifier) {
    val activity = LocalContext.current as? Activity
    OutlinedButton(onClick = { activity?.let(vm::signInWithGoogle) }, enabled = !vm.signingIn, modifier = modifier.height(48.dp), shape = RoundedCornerShape(14.dp)) {
        Text("G", fontWeight = FontWeight.Bold, color = Accent)
        Spacer(Modifier.width(10.dp))
        Text(loc("Sign in with Google"))
    }
}

/** Small card asking guests to sign in so nothing is lost on reinstall. */
@Composable
fun SaveAccountCard(vm: AppViewModel, text: String) {
    if (vm.email != null) return
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium)
            GoogleSignInButton(vm, Modifier.fillMaxWidth())
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(vm: AppViewModel, back: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val openPaywall = LocalOpenPaywall.current
    val uid = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
    var confirmSignOut by remember { mutableStateOf(false) }
    fun open(url: String) = context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(loc("Account"), fontWeight = FontWeight.SemiBold) },
            navigationIcon = { IconButton(onClick = back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, loc("Back")) } },
        )
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.AccountCircle, null, Modifier.size(52.dp), tint = Accent)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(vm.email ?: loc("Guest"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(if (vm.email != null) loc("Signed in with Google") else loc("Not signed in"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (vm.email == null) {
                SaveAccountCard(vm, loc("Sign in to keep your credits, creations and purchases if you reinstall the app or change phones."))
            }
            vm.accountMessage?.let { Text(it, color = Accent) }

            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(loc("Credits:") + " ⚡${vm.balance ?: "…"}", fontWeight = FontWeight.SemiBold)
                    Button(onClick = openPaywall, colors = ButtonDefaults.buttonColors(containerColor = Accent), modifier = Modifier.fillMaxWidth()) { Text(loc("Get credits")) }
                    TextButton(onClick = { Billing.restore(userAsked = true) }) { Text(loc("Restore purchases")) }
                }
            }

            RedeemCodeCard(vm)

            Column {
                Text(loc("Account ID (for support)"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(uid, style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { clipboard.setText(AnnotatedString(uid)) }, contentPadding = PaddingValues(0.dp)) { Text(loc("Copy ID")) }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { open("https://www.ultranex.info/termsofuse.html") }) { Text(loc("Terms")) }
                TextButton(onClick = { open("https://www.ultranex.info/privacypolicy.html") }) { Text(loc("Privacy")) }
            }
            if (vm.email != null) {
                OutlinedButton(onClick = { confirmSignOut = true }, modifier = Modifier.fillMaxWidth()) { Text(loc("Sign out")) }
            }
        }
    }
    if (confirmSignOut) AlertDialog(
        onDismissRequest = { confirmSignOut = false },
        title = { Text(loc("Sign out?")) },
        text = { Text(loc("Your credits and creations stay in your Google account. Sign in again to get them back.")) },
        confirmButton = { TextButton(onClick = { confirmSignOut = false; vm.signOut() }) { Text(loc("Sign out")) } },
        dismissButton = { TextButton(onClick = { confirmSignOut = false }) { Text(loc("Cancel")) } },
    )
}

/** loc("Have a code?") — access codes (for example for store reviewers) add credits once per account. */
@Composable
private fun RedeemCodeCard(vm: AppViewModel) {
    var open by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    if (!open) {
        TextButton(onClick = { open = true }, contentPadding = PaddingValues(0.dp)) { Text(loc("Have a code?")) }
        return
    }
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = code, onValueChange = { code = it.take(64) }, singleLine = true,
                label = { Text(loc("Code")) }, modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = { vm.redeemCode(code) }, enabled = code.isNotBlank() && !vm.redeeming,
                colors = ButtonDefaults.buttonColors(containerColor = Accent), modifier = Modifier.fillMaxWidth(),
            ) { Text(if (vm.redeeming) "…" else loc("Redeem")) }
            vm.codeMessage?.let { Text(it, color = Accent) }
        }
    }
}
