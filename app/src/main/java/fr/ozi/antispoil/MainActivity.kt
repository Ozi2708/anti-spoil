package fr.ozi.antispoil

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

class MainActivity : ComponentActivity() {
    private val resumeTick = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(applicationContext)
        enableEdgeToEdge()
        setContent {
            AntiSpoilTheme {
                AppRoot(resumeTick.intValue)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumeTick.intValue++
    }
}

sealed interface Screen {
    data object Home : Screen
    data class Edit(val id: String?) : Screen
    data object Catalog : Screen
    data object Apps : Screen
    data object Hidden : Screen
    data object Diag : Screen
    data object Schedule : Screen
    data object BlockApps : Screen
}

@Composable
fun AppRoot(tick: Int) {
    var stack by remember { mutableStateOf(listOf<Screen>(Screen.Home)) }
    val push: (Screen) -> Unit = { stack = stack + it }
    val pop: () -> Unit = { if (stack.size > 1) stack = stack.dropLast(1) }

    // Retour par swipe / bouton retour Android : revient à l'écran précédent.
    BackHandler(enabled = stack.size > 1) { pop() }

    when (val s = stack.last()) {
        Screen.Home -> HomeScreen(tick = tick, open = push)
        is Screen.Edit -> EditScreen(id = s.id, onBack = pop)
        Screen.Catalog -> CatalogScreen(onBack = pop, onCustom = { pop(); push(Screen.Edit(null)) })
        Screen.Apps -> AppsScreen(onBack = pop)
        Screen.Hidden -> HiddenScreen(onBack = pop)
        Screen.Diag -> DiagScreen(onBack = pop)
        Screen.Schedule -> ScheduleScreen(onBack = pop)
        Screen.BlockApps -> BlockAppsScreen(onBack = pop)
    }
}

@Composable
fun AntiSpoilTheme(content: @Composable () -> Unit) {
    val scheme = if (isSystemInDarkTheme()) {
        darkColorScheme(
            primary = Color(0xFFC4B5FD),
            onPrimary = Color(0xFF2A1462),
            primaryContainer = Color(0xFF3B2A6B),
            onPrimaryContainer = Color(0xFFEDE7FF),
            secondaryContainer = Color(0xFF2E2840),
            onSecondaryContainer = Color(0xFFE6DFF7),
            background = Color(0xFF120F1C),
            surface = Color(0xFF120F1C),
            surfaceContainer = Color(0xFF1C1829),
            surfaceContainerHigh = Color(0xFF242034),
            surfaceContainerHighest = Color(0xFF2C273D),
        )
    } else {
        lightColorScheme(
            primary = Color(0xFF6D3FE0),
            onPrimary = Color.White,
            primaryContainer = Color(0xFFE9DFFF),
            onPrimaryContainer = Color(0xFF24005B),
            secondaryContainer = Color(0xFFEDE8F8),
            onSecondaryContainer = Color(0xFF1F1A2C),
            background = Color(0xFFFBF9FF),
            surface = Color(0xFFFBF9FF),
            surfaceContainer = Color(0xFFF2EEFA),
            surfaceContainerHigh = Color(0xFFECE7F6),
            surfaceContainerHighest = Color(0xFFE6E0F1),
        )
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
