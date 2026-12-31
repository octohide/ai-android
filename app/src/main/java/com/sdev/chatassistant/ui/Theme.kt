package com.sdev.chatassistant.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Accent = Color(0xFF10B981)
val Surface1 = Color(0xFF15191B)
val Surface2 = Color(0xFF1F2427)

@Composable
fun AIChatTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Accent,
            onPrimary = Color.Black,
            background = Color.Black,
            onBackground = Color.White,
            surface = Color.Black,
            onSurface = Color.White,
            surfaceVariant = Surface1,
            onSurfaceVariant = Color(0xFFB0B8BC),
            secondaryContainer = Surface2,
        ),
        content = content,
    )
}
