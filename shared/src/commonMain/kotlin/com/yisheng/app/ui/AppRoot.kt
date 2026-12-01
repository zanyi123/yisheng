package com.yisheng.app.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.animation.Crossfade
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateList
import com.yisheng.app.platform.SecretStore
import com.yisheng.app.ui.screens.BookDetailScreen
import com.yisheng.app.ui.screens.PlayerScreen
import com.yisheng.app.ui.screens.SettingsScreen
import com.yisheng.app.ui.screens.ShelfScreen
import com.yisheng.app.ui.screens.SynthScreen
import com.yisheng.app.ui.screens.VoiceScreen
import com.yisheng.app.ui.screens.WizardScreen

/** 路由 */
sealed interface Screen {
    data object Wizard : Screen
    data object Shelf : Screen
    data object Voice : Screen
    data object Settings : Screen
    data class BookDetail(val workId: String) : Screen
    data class Synth(val workId: String, val chapterId: String) : Screen
    data class Player(val workId: String, val chapterId: String) : Screen
}

@Composable
fun App() {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Color(0xFF6750A4),
            secondary = Color(0xFF625B71),
            tertiary = Color(0xFF7D5260),
        )
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            RootNav()
        }
    }
}

@Composable
private fun RootNav() {
    val backStack = remember { mutableStateListOf<Screen>(startScreen()) }

    Crossfade(targetState = backStack.lastOrNull() ?: Screen.Shelf, label = "nav") { screen ->
        when (screen) {
            Screen.Wizard -> WizardScreen(
                onDone = { backStack.clear(); backStack.add(Screen.Shelf) }
            )

            Screen.Shelf -> ShelfScreen(
                onOpenWork = { backStack.add(Screen.BookDetail(it)) },
                onOpenVoice = { backStack.add(Screen.Voice) },
                onOpenSettings = { backStack.add(Screen.Settings) },
            )

            Screen.Voice -> VoiceScreen(onBack = { backStack.removeLastOrNull() })

            Screen.Settings -> SettingsScreen(
                onBack = { backStack.removeLastOrNull() },
                onReWizard = { backStack.clear(); backStack.add(Screen.Wizard) },
            )

            is Screen.BookDetail -> BookDetailScreen(
                workId = screen.workId,
                onBack = { backStack.removeLastOrNull() },
                onOpenChapter = { chapterId -> backStack.add(Screen.Synth(screen.workId, chapterId)) },
                onPlayChapter = { chapterId -> backStack.add(Screen.Player(screen.workId, chapterId)) },
            )

            is Screen.Synth -> SynthScreen(
                workId = screen.workId,
                chapterId = screen.chapterId,
                onBack = { backStack.removeLastOrNull() },
                onPlay = {
                    backStack.add(Screen.Player(screen.workId, screen.chapterId))
                },
            )

            is Screen.Player -> PlayerScreen(
                workId = screen.workId,
                chapterId = screen.chapterId,
                onBack = { backStack.removeLastOrNull() },
            )
        }
    }
}

private fun startScreen(): Screen =
    if (!SecretStore.hasApiKey()) Screen.Wizard else Screen.Shelf
