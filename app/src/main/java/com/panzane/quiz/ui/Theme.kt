package com.panzane.quiz.ui

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color

/** Couleurs provisoires : le vrai design viendra de Claude Design. */
object QuizColors {
    val Background = Color(0xFF14112B)
    val Surface = Color(0xFF221D45)
    val Buzzer = Color(0xFFFF4D5E)
    val Accent = Color(0xFFFFC83D)
    val Good = Color(0xFF3DDC97)
    val Bad = Color(0xFFFF6B6B)
    val Muted = Color(0xFFA9A3D1)
}

@Composable
fun QuizTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = QuizColors.Accent,
            onPrimary = Color(0xFF14112B),
            secondary = QuizColors.Buzzer,
            background = QuizColors.Background,
            surface = QuizColors.Surface,
            surfaceContainer = QuizColors.Surface,
            onBackground = Color.White,
            onSurface = Color.White,
        ),
    ) {
        CompositionLocalProvider(LocalContentColor provides Color.White, content = content)
    }
}
