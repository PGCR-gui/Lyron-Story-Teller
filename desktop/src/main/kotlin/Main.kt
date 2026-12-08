import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Notification
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberTrayState
import androidx.compose.ui.window.rememberWindowState

/**
 * Esqueleto da versão de Windows. Só prova a ferramenta (janela, tema e notificação do Windows).
 * As telas do app entram nas próximas etapas, compartilhando o código de app/src/main/java.
 */
fun main() = application {
    // Notificação do Windows (no lugar do push do Firebase, que só existe no Android).
    val trayState = rememberTrayState()
    val trayIcon = remember { LyronTrayIcon }
    Tray(state = trayState, icon = trayIcon, tooltip = "Lyron Story Teller")

    Window(
        onCloseRequest = ::exitApplication,
        title = "Lyron Story Teller",
        state = rememberWindowState(width = 1100.dp, height = 720.dp)
    ) {
        MaterialTheme(colorScheme = darkColorScheme()) {
            Surface(modifier = Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(32.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("Lyron Story Teller", style = MaterialTheme.typography.headlineMedium)
                    Text("Versão para Windows (em construção)")
                    Button(onClick = {
                        trayState.sendNotification(
                            Notification("Lyron Story Teller", "Notificações do Windows funcionando.")
                        )
                    }) { Text("Testar notificação do Windows") }
                }
            }
        }
    }
}

/** Ícone provisório da bandeja do sistema (um círculo roxo); troque por um PNG/ícone do app. */
private object LyronTrayIcon : Painter() {
    override val intrinsicSize = Size(32f, 32f)
    override fun DrawScope.onDraw() {
        drawCircle(Color(0xFF8B6BD9))
    }
}
