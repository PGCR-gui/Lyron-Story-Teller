package gui.pgcr.storyteller

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ---------------------------------------------------------------------------
// Atalhos de teclado (teclado físico: Bluetooth/USB) dos editores de capítulo e de .txt.
// A tabela abaixo é a única fonte: ela vale para detectar as teclas E para montar a tela de ajuda.
// ---------------------------------------------------------------------------

internal enum class EditorCommand {
    UNDO, REDO,
    BOLD, ITALIC, UNDERLINE, STRIKE, CLEAR_FORMAT,
    ALIGN_LEFT, ALIGN_CENTER, ALIGN_RIGHT,
    HEADING_1, HEADING_2, PARAGRAPH,
    QUOTE, DIVIDER, IMAGE,
    FIND, FIND_NEXT,
    PREVIEW, SAVE, SAVE_AS, IMPORT, REVERT,
    STATS, HELP
}

internal data class EditorShortcut(
    /** null = só informativo (atalho que o próprio campo de texto já trata, como Ctrl+C). */
    val command: EditorCommand?,
    val key: Key,
    val keyLabel: String,
    val label: String,
    val group: String,
    val ctrl: Boolean = true,
    val shift: Boolean = false,
    val alt: Boolean = false
) {
    val display: String
        get() = buildList {
            if (ctrl) add("Ctrl")
            if (alt) add("Alt")
            if (shift) add("Shift")
            add(keyLabel)
        }.joinToString(" + ")
}

private const val G_TOOLS = "Ferramentas"
private const val G_EDIT = "Edição"
private const val G_FORMAT = "Formatação"
private const val G_PARAGRAPH = "Parágrafo"
private const val G_INSERT = "Inserir"
private const val G_SYSTEM = "Padrão do teclado"

private val systemShortcuts = listOf(
    EditorShortcut(null, Key.A, "A", "Selecionar tudo", G_SYSTEM),
    EditorShortcut(null, Key.C, "C", "Copiar", G_SYSTEM),
    EditorShortcut(null, Key.X, "X", "Recortar", G_SYSTEM),
    EditorShortcut(null, Key.V, "V", "Colar", G_SYSTEM)
)

/** Editor de capítulo (barra de formatação + menu ⋯). */
internal val ChapterShortcuts: List<EditorShortcut> = listOf(
    EditorShortcut(EditorCommand.SAVE, Key.S, "S", "Salvar capítulo", G_TOOLS),
    EditorShortcut(EditorCommand.PREVIEW, Key.P, "P", "Pré-visualizar / voltar à edição", G_TOOLS, shift = true),
    EditorShortcut(EditorCommand.FIND, Key.F, "F", "Buscar no capítulo", G_TOOLS),
    EditorShortcut(EditorCommand.FIND_NEXT, Key.G, "G", "Buscar o próximo", G_TOOLS),
    EditorShortcut(EditorCommand.FIND_NEXT, Key.F3, "F3", "Buscar o próximo", G_TOOLS, ctrl = false),
    EditorShortcut(EditorCommand.STATS, Key.G, "G", "Estatísticas detalhadas", G_TOOLS, shift = true),
    EditorShortcut(EditorCommand.HELP, Key.F1, "F1", "Ajuda: atalhos de teclado", G_TOOLS, ctrl = false),
    EditorShortcut(EditorCommand.HELP, Key.Slash, "/", "Ajuda: atalhos de teclado", G_TOOLS),

    EditorShortcut(EditorCommand.UNDO, Key.Z, "Z", "Desfazer", G_EDIT),
    EditorShortcut(EditorCommand.REDO, Key.Y, "Y", "Refazer", G_EDIT),
    EditorShortcut(EditorCommand.REDO, Key.Z, "Z", "Refazer", G_EDIT, shift = true),

    EditorShortcut(EditorCommand.BOLD, Key.B, "B", "Negrito", G_FORMAT),
    EditorShortcut(EditorCommand.ITALIC, Key.I, "I", "Itálico", G_FORMAT),
    EditorShortcut(EditorCommand.UNDERLINE, Key.U, "U", "Sublinhado", G_FORMAT),
    EditorShortcut(EditorCommand.STRIKE, Key.X, "X", "Tachado", G_FORMAT, shift = true),
    EditorShortcut(EditorCommand.CLEAR_FORMAT, Key.Backslash, "\\", "Limpar formatação da seleção", G_FORMAT),

    EditorShortcut(EditorCommand.ALIGN_LEFT, Key.L, "L", "Alinhar à esquerda", G_PARAGRAPH),
    EditorShortcut(EditorCommand.ALIGN_CENTER, Key.E, "E", "Centralizar", G_PARAGRAPH),
    EditorShortcut(EditorCommand.ALIGN_RIGHT, Key.R, "R", "Alinhar à direita", G_PARAGRAPH),
    EditorShortcut(EditorCommand.HEADING_1, Key.One, "1", "Título (H1)", G_PARAGRAPH, alt = true),
    EditorShortcut(EditorCommand.HEADING_2, Key.Two, "2", "Subtítulo (H2)", G_PARAGRAPH, alt = true),
    EditorShortcut(EditorCommand.PARAGRAPH, Key.Zero, "0", "Parágrafo normal", G_PARAGRAPH, alt = true),

    EditorShortcut(EditorCommand.QUOTE, Key.Q, "Q", "Citação", G_INSERT, shift = true),
    EditorShortcut(EditorCommand.DIVIDER, Key.Enter, "Enter", "Divisor de cena (* * *)", G_INSERT),
    EditorShortcut(EditorCommand.IMAGE, Key.I, "I", "Inserir foto", G_INSERT, shift = true)
) + systemShortcuts

/** Editor simples de arquivo .txt (menu ⋯). */
internal val TextFileShortcuts: List<EditorShortcut> = listOf(
    EditorShortcut(EditorCommand.SAVE, Key.S, "S", "Salvar", G_TOOLS),
    EditorShortcut(EditorCommand.SAVE_AS, Key.S, "S", "Salvar como novo arquivo…", G_TOOLS, shift = true),
    EditorShortcut(EditorCommand.IMPORT, Key.I, "I", "Importar em um capítulo…", G_TOOLS, shift = true),
    EditorShortcut(EditorCommand.REVERT, Key.R, "R", "Desfazer alterações (voltar ao último salvo)", G_TOOLS, shift = true),
    EditorShortcut(EditorCommand.STATS, Key.G, "G", "Estatísticas detalhadas", G_TOOLS, shift = true),
    EditorShortcut(EditorCommand.HELP, Key.F1, "F1", "Ajuda: atalhos de teclado", G_TOOLS, ctrl = false),
    EditorShortcut(EditorCommand.HELP, Key.Slash, "/", "Ajuda: atalhos de teclado", G_TOOLS),
    EditorShortcut(null, Key.Z, "Z", "Desfazer", G_SYSTEM),
    EditorShortcut(null, Key.Y, "Y", "Refazer", G_SYSTEM)
) + systemShortcuts

/** Qual comando da [table] esta tecla aciona (só em "tecla pressionada"; os modificadores precisam bater exatamente). */
internal fun commandFor(event: KeyEvent, table: List<EditorShortcut>): EditorCommand? {
    if (event.type != KeyEventType.KeyDown) return null
    val ctrl = event.isCtrlPressed
    val shift = event.isShiftPressed
    val alt = event.isAltPressed
    val key = event.key
    return table.firstOrNull {
        it.command != null && it.key == key && it.ctrl == ctrl && it.shift == shift && it.alt == alt
    }?.command
}

/**
 * Trata o evento de teclado: devolve true se ele era um atalho (e foi consumido). Segurar a tecla não repete
 * o comando (senão Ctrl+B ficaria ligando e desligando o negrito), exceto desfazer/refazer.
 * [handler] devolve false quando o comando não é desta tela, para ele seguir para quem o trata.
 */
internal fun handleShortcut(event: KeyEvent, table: List<EditorShortcut>, handler: (EditorCommand) -> Boolean): Boolean {
    val command = commandFor(event, table) ?: return false
    val repeated = event.nativeKeyEvent.repeatCount > 0
    if (repeated && command != EditorCommand.UNDO && command != EditorCommand.REDO) return true
    return handler(command)
}

/** Tela de ajuda: todos os atalhos, agrupados. Abre pelo menu ⋯ ou com F1 / Ctrl+/. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun KeyboardShortcutsSheet(title: String, table: List<EditorShortcut>, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = CardColor
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(title, color = Accent, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
            Text(
                "Valem com teclado físico (Bluetooth ou USB). Ctrl = tecla Control.",
                color = SecondaryText, fontSize = 12.sp
            )
            table.groupBy { it.group }.forEach { (group, items) ->
                Text(
                    group,
                    color = Accent, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 10.dp)
                )
                // Comandos com mais de uma tecla (ex.: Ctrl+Y e Ctrl+Shift+Z) viram uma linha só.
                items.groupBy { it.label }.forEach { (label, entries) ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(label, color = PrimaryText, fontSize = 14.sp, modifier = Modifier.weight(1f))
                        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            entries.forEach { entry ->
                                Text(
                                    entry.display,
                                    color = PrimaryText,
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(lerp(CardColor, Accent, 0.2f))
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
