package com.sdev.chatassistant

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.sdev.chatassistant.ui.AIChatTheme
import com.sdev.chatassistant.ui.AppViewModel
import com.sdev.chatassistant.ui.ChatListScreen
import com.sdev.chatassistant.ui.ChatScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AIChatTheme {
                val vm: AppViewModel = viewModel()
                val nav = rememberNavController()
                NavHost(nav, startDestination = "chats") {
                    composable("chats") { ChatListScreen(vm) { id -> nav.navigate("chat/$id") } }
                    composable("chat/{id}") { entry ->
                        ChatScreen(vm, entry.arguments?.getString("id").orEmpty()) { nav.popBackStack() }
                    }
                }
            }
        }
    }
}
