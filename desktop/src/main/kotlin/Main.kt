package gui.pgcr.storyteller

import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberTrayState
import androidx.compose.ui.window.rememberWindowState
import gui.pgcr.storyteller.ui.theme.MyComposeApplicationTheme

/** Janela do Lyron para Windows: o mesmo StoryVerseApp do Android, em uma janela redimensionável. */
fun main() = application {
    // Notificações do Windows (no lugar do push do Firebase).
    val trayState = rememberTrayState()
    DesktopNotifier.tray = trayState
    Tray(state = trayState, icon = remember { LyronTrayIcon }, tooltip = "Lyron Story Teller")

    Window(
        onCloseRequest = {
            DesktopLifecycle.fireStop()
            exitApplication()
        },
        title = "Lyron Story Teller",
        state = rememberWindowState(width = 620.dp, height = 920.dp),
        // A tecla Esc faz o papel do botão voltar do Android.
        onPreviewKeyEvent = { event ->
            event.type == KeyEventType.KeyDown && event.key == Key.Escape && DesktopBackStack.handleEscape()
        }
    ) {
        MyComposeApplicationTheme {
            StoryVerseApp()
        }
    }
}

/** Ícone provisório da bandeja (um círculo roxo); troque por um ícone do app. */
private object LyronTrayIcon : Painter() {
    override val intrinsicSize = Size(32f, 32f)
    override fun DrawScope.onDraw() {
        drawCircle(Color(0xFF8B6BD9))
    }
}
