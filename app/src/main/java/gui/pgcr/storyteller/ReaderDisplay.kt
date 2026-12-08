package gui.pgcr.storyteller

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ---------------------------------------------------------------------------
// Orientação da leitura, página dupla e toque no meio da tela (tela cheia do leitor)
// ---------------------------------------------------------------------------

/**
 * Toque de virar página: só nesta faixa de cada lateral (fração da largura). Toques mais para o meio entram/saem
 * da tela cheia; para virar a página também dá para deslizar.
 */
internal const val READER_EDGE_TAP_FRACTION = 0.14f

internal const val READER_ORIENTATION_PORTRAIT = "portrait"
internal const val READER_ORIENTATION_LANDSCAPE = "landscape"
internal const val READER_ORIENTATION_SENSOR = "sensor"
internal const val READER_ORIENTATION_SYSTEM = "system"

/** Retrato é o padrão. Os outros dois modos escolhem como a tela gira enquanto o leitor está aberto. */
internal val READER_ORIENTATION_OPTIONS = listOf(
    READER_ORIENTATION_PORTRAIT to "Retrato",
    READER_ORIENTATION_LANDSCAPE to "Paisagem",
    READER_ORIENTATION_SENSOR to "Sensor",
    READER_ORIENTATION_SYSTEM to "Seguir o sistema"
)

internal fun readerOrientationDescription(id: String): String = when (id) {
    READER_ORIENTATION_LANDSCAPE -> "Fixo em paisagem (deitado)."
    READER_ORIENTATION_SENSOR -> "Gira pelo sensor, mesmo com a rotação automática do sistema desligada."
    READER_ORIENTATION_SYSTEM -> "Gira só se a rotação automática do sistema estiver ligada."
    else -> "Fixo em retrato (em pé). É o padrão."
}

/** Valor de ActivityInfo.SCREEN_ORIENTATION_* para cada modo. */
internal fun readerOrientationRequested(id: String): Int = when (id) {
    READER_ORIENTATION_LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    READER_ORIENTATION_SENSOR -> ActivityInfo.SCREEN_ORIENTATION_SENSOR
    READER_ORIENTATION_SYSTEM -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    else -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Aplica a orientação escolhida enquanto o leitor está na tela e devolve o app ao comportamento normal
 * (segue o sistema) quando ele sai.
 */
@Composable
internal fun ApplyReaderOrientation(orientation: String) {
    val context = LocalContext.current
    DisposableEffect(orientation) {
        val activity = context.findActivity()
        activity?.requestedOrientation = readerOrientationRequested(orientation)
        onDispose { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }
}

/**
 * Toque curto no MEIO da tela (entre [from] e [to], em fração da largura). Não consome nada: rolagem, toque nas
 * laterais, toque longo de comentário e links continuam funcionando.
 */
internal fun Modifier.onMiddleTap(from: Float = 0.25f, to: Float = 0.75f, onTap: () -> Unit): Modifier = composedMiddleTap(from, to, onTap)

private fun Modifier.composedMiddleTap(from: Float, to: Float, onTap: () -> Unit): Modifier =
    pointerInput(from, to) {
        val slop = viewConfiguration.touchSlop
        awaitPointerEventScope {
            while (true) {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                var moved = false
                var up: PointerInputChange? = null
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (event.changes.size > 1 || (change.position - down.position).getDistance() > slop) moved = true
                    if (!change.pressed) { up = change; break }
                }
                val fast = up != null && up.uptimeMillis - down.uptimeMillis < 300L
                if (up != null && fast && !moved) {
                    val width = size.width.coerceAtLeast(1).toFloat()
                    val fraction = down.position.x / width
                    if (fraction in from..to) onTap()
                }
            }
        }
    }

/**
 * Opções de exibição do leitor: orientação e página dupla. Usado no menu do leitor e em Configurações.
 * A página dupla só aparece em paisagem e no modo Paginado.
 */
@Composable
internal fun ReaderDisplayOptions(
    orientation: String,
    onOrientationChange: (String) -> Unit,
    dualPage: Boolean,
    onDualPageChange: (Boolean) -> Unit,
    paginated: Boolean,
    labelColor: androidx.compose.ui.graphics.Color = SecondaryText,
    textColor: androidx.compose.ui.graphics.Color = PrimaryText
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Orientação da leitura", color = labelColor, fontSize = 12.sp)
        READER_ORIENTATION_OPTIONS.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { (id, label) ->
                    FilterChip(
                        selected = orientation == id,
                        onClick = { onOrientationChange(id) },
                        label = { Text(label) }
                    )
                }
            }
        }
        Text(readerOrientationDescription(orientation), color = labelColor, fontSize = 11.sp)

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Página dupla (livro aberto)", color = textColor, fontSize = 14.sp)
                Text(
                    if (paginated) "Em paisagem, mostra duas páginas lado a lado."
                    else "Só funciona no modo Paginado.",
                    color = labelColor, fontSize = 11.sp
                )
            }
            Switch(
                checked = dualPage,
                onCheckedChange = onDualPageChange,
                colors = SwitchDefaults.colors(checkedTrackColor = Accent)
            )
        }
    }
}
