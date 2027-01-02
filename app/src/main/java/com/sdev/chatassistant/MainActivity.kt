package com.sdev.chatassistant

import com.sdev.chatassistant.data.loc

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import com.sdev.chatassistant.data.Billing
import com.sdev.chatassistant.data.L10n
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.sdev.chatassistant.ui.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        L10n.init(this)
        Billing.start(this)
        setContent {
            AIChatTheme {
                val vm: AppViewModel = viewModel()
                val nav = rememberNavController()
                val route = nav.currentBackStackEntryAsState().value?.destination?.route
                val tabs = listOf(
                    Triple("home", loc("Home"), Icons.Default.Home),
                    Triple("chats", loc("Chat"), Icons.AutoMirrored.Filled.Chat),
                    Triple("create", loc("Create"), Icons.Default.AutoAwesome),
                    Triple("creations", loc("My Creations"), Icons.Default.PhotoLibrary),
                )
                fun go(r: String) = nav.navigate(r) {
                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
                // Loads prices and sends any unfinished Google Play purchase to the server on start.
                LaunchedEffect(vm.catalog) { vm.catalog?.let { Billing.load(it.subscriptionIds, it.creditPacks.keys) } }
                CompositionLocalProvider(LocalOpenPaywall provides { nav.navigate("paywall") { launchSingleTop = true } }) {
                Scaffold(contentWindowInsets = WindowInsets(0), bottomBar = {
                    if (tabs.any { it.first == route }) NavigationBar {
                        tabs.forEach { (r, label, icon) ->
                            NavigationBarItem(
                                selected = route == r, onClick = { go(r) }, icon = { Icon(icon, null) }, label = { Text(label) },
                                colors = NavigationBarItemDefaults.colors(selectedIconColor = MaterialTheme.colorScheme.onPrimary, indicatorColor = Accent),
                            )
                        }
                    }
                }) { pad ->
                    NavHost(nav, startDestination = "home", modifier = Modifier.padding(bottom = pad.calculateBottomPadding())) {
                        composable("home") {
                            HomeScreen(vm,
                                openChat = { id -> nav.navigate("chat/$id") },
                                openCreate = { kind -> vm.createKind = kind; go("create") },
                                openTemplate = { id -> nav.navigate("template/$id") },
                                openProfile = { nav.navigate("profile") })
                        }
                        composable("template/{id}") { e ->
                            TemplateScreen(vm, e.arguments?.getString("id").orEmpty(), back = { nav.popBackStack() }) { go("creations") }
                        }
                        composable("chats") { ChatListScreen(vm) { id -> nav.navigate("chat/$id") } }
                        composable("chat/{id}") { e -> ChatScreen(vm, e.arguments?.getString("id").orEmpty()) { nav.popBackStack() } }
                        composable("create") { CreateScreen(vm) { go("creations") } }
                        composable("creations") { CreationsScreen(vm) { id -> nav.navigate("viewer/$id") } }
                        composable("viewer/{id}") { e -> ViewerScreen(vm, e.arguments?.getString("id").orEmpty()) { nav.popBackStack() } }
                        composable("profile") { ProfileScreen(vm) { nav.popBackStack() } }
                        composable("paywall") { PaywallScreen(vm) { nav.popBackStack() } }
                    }
                }
                }
            }
        }
    }
}
