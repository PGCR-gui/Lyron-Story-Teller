@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package gui.pgcr.storyteller

import androidx.compose.ui.input.key.onPreviewKeyEvent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ---------------------------------------------------------------------------
// Diálogo: o que fazer com um .txt aberto de fora do app
// ---------------------------------------------------------------------------

@Composable
internal fun ExternalTxtChoiceDialog(
    fileName: String,
    hasAllFiles: Boolean,
    onRequestAllFiles: () -> Unit,
    onImportToChapter: () -> Unit,
    onOpenEditor: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Arquivo de texto") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    fileName,
                    color = PrimaryText, fontWeight = FontWeight.SemiBold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                Text("O que você quer fazer com este arquivo?", color = SecondaryText, fontSize = 14.sp)
                Button(
                    onClick = onImportToChapter,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent)
                ) { Text("Importar em um capítulo") }
                OutlinedButton(onClick = onOpenEditor, modifier = Modifier.fillMaxWidth()) {
                    Text("Abrir no editor de texto", color = Accent)
                }
                if (!hasAllFiles) {
                    Text(
                        "Para salvar direto neste arquivo, em qualquer pasta, permita o acesso a todos os arquivos.",
                        color = SecondaryText, fontSize = 12.sp
                    )
                    TextButton(onClick = onRequestAllFiles) {
                        Text("Permitir acesso a todos os arquivos", color = Accent)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancelar", color = SecondaryText) } },
        containerColor = CardColor,
        titleContentColor = PrimaryText,
        textContentColor = SecondaryText
    )
}

// ---------------------------------------------------------------------------
// Diálogo: escolher a história e o capítulo que vão receber o texto
// ---------------------------------------------------------------------------

@Composable
private fun TargetRow(title: String, subtitle: String?, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(lerp(CardColor, Accent, 0.12f))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Text(title, color = PrimaryText, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (!subtitle.isNullOrBlank()) {
            Text(subtitle, color = SecondaryText, fontSize = 12.sp)
        }
    }
}

/**
 * Três passos: história → capítulo → (se o capítulo já tem texto) substituir ou acrescentar.
 * [onConfirm] recebe chapterIndex = -1 para "novo capítulo".
 */
@Composable
internal fun TxtImportTargetDialog(
    fileName: String,
    stories: List<Story>,
    onDismiss: () -> Unit,
    onNewStory: () -> Unit,
    onConfirm: (story: Story, chapterIndex: Int, append: Boolean) -> Unit
) {
    var pickedStoryId by remember { mutableStateOf<String?>(null) }
    var pickedChapter by remember { mutableStateOf<Int?>(null) }
    val story = stories.firstOrNull { it.id == pickedStoryId }
    val chapterIndex = pickedChapter

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when {
                    story == null -> "Importar em qual história?"
                    chapterIndex == null -> "Em qual capítulo?"
                    else -> "Este capítulo já tem texto"
                }
            )
        },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when {
                    story == null -> {
                        TargetRow("＋ Nova história com este texto", "O texto vira o capítulo 1") { onNewStory() }
                        if (stories.isEmpty()) {
                            Text(
                                "Você ainda não tem histórias autorais para receber o texto.",
                                color = SecondaryText, fontSize = 12.sp
                            )
                        }
                        stories.forEach { item ->
                            val count = item.chapters.size
                            TargetRow(
                                item.title.ifBlank { "História sem título" },
                                "$count ${if (count == 1) "capítulo" else "capítulos"}"
                            ) { pickedStoryId = item.id }
                        }
                    }
                    chapterIndex == null -> {
                        TargetRow("＋ Novo capítulo", "Título: ${fileName.substringBeforeLast('.')}") {
                            onConfirm(story, -1, false)
                        }
                        story.chapters.forEachIndexed { index, chapter ->
                            val words = countWords(chapter.body)
                            TargetRow(
                                "${index + 1}. ${chapter.title.ifBlank { "Capítulo sem título" }}",
                                if (chapter.body.isBlank()) "Vazio" else "$words ${if (words == 1) "palavra" else "palavras"}"
                            ) {
                                if (chapter.body.isBlank()) onConfirm(story, index, false)
                                else pickedChapter = index
                            }
                        }
                    }
                    else -> {
                        val chapter = story.chapters.getOrNull(chapterIndex)
                        Text(
                            "“${chapter?.title?.ifBlank { "Capítulo ${chapterIndex + 1}" } ?: ""}” já tem texto. " +
                                "O que fazer com o conteúdo de $fileName?",
                            color = SecondaryText, fontSize = 14.sp
                        )
                        TargetRow("Substituir o texto", "A formatação atual do capítulo será removida") {
                            onConfirm(story, chapterIndex, false)
                        }
                        TargetRow("Acrescentar ao final", "Mantém o que já está escrito") {
                            onConfirm(story, chapterIndex, true)
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (story != null) {
                TextButton(onClick = {
                    if (pickedChapter != null) pickedChapter = null else pickedStoryId = null
                }) { Text("Voltar", color = Accent) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar", color = SecondaryText) } },
        containerColor = CardColor,
        titleContentColor = PrimaryText,
        textContentColor = SecondaryText
    )
}

// ---------------------------------------------------------------------------
// Editor de texto simples (sem formatação) para arquivos .txt
// ---------------------------------------------------------------------------

@Composable
internal fun TextFileEditorScreen(
    uri: Uri,
    fileName: String,
    onClose: () -> Unit,
    onImportToChapter: (fileName: String, text: String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current

    var currentUri by remember(uri) { mutableStateOf(uri) }
    var currentName by remember(uri) { mutableStateOf(fileName) }
    var loaded by remember(uri) { mutableStateOf<LoadedText?>(null) }
    var loadError by remember(uri) { mutableStateOf<String?>(null) }
    var text by remember(uri) { mutableStateOf("") }
    var savedText by remember(uri) { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var saveError by remember { mutableStateOf<String?>(null) }
    var showMenu by remember { mutableStateOf(false) }
    var showStats by remember { mutableStateOf(false) }
    var showShortcuts by remember { mutableStateOf(false) }
    var askDiscard by remember { mutableStateOf(false) }
    var closeAfterSave by remember { mutableStateOf(false) }
    val hasAllFiles by rememberHasAllFilesAccess()
    val requestAllFiles = rememberAllFilesAccessRequest()

    LaunchedEffect(uri) {
        try {
            val result = withContext(Dispatchers.IO) { readTextFile(context, uri) }
            loaded = result
            text = result.text
            savedText = result.text
        } catch (error: Exception) {
            loadError = error.message ?: "Não foi possível ler o arquivo."
        }
    }
    LaunchedEffect(status) {
        if (status != null) {
            delay(2200)
            status = null
        }
    }

    val dirty = loaded != null && text != savedText

    /** Grava no próprio arquivo aberto. */
    fun saveInPlace(thenClose: Boolean) {
        val file = loaded ?: return
        if (saving) return
        val snapshot = text
        scope.launch {
            saving = true
            try {
                val bytes = encodeText(snapshot, file.charset, file.bom, file.lineBreak)
                withContext(Dispatchers.IO) { writeBytesToFile(context, currentUri, bytes) }
                savedText = snapshot
                status = "Salvo ✓"
                if (thenClose) onClose()
            } catch (error: Exception) {
                closeAfterSave = thenClose
                saveError = error.message ?: "erro desconhecido"
            } finally {
                saving = false
            }
        }
    }

    val saveAsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { destination ->
        val file = loaded
        val shouldClose = closeAfterSave
        closeAfterSave = false
        if (destination != null && file != null) {
            val snapshot = text
            scope.launch {
                saving = true
                try {
                    val bytes = encodeText(snapshot, file.charset, file.bom, file.lineBreak)
                    withContext(Dispatchers.IO) { writeBytesToNewFile(context, destination, bytes) }
                    // A partir daqui, "Salvar" grava no arquivo novo.
                    currentUri = destination
                    currentName = displayNameOf(context, destination).ifBlank { currentName }
                    savedText = snapshot
                    status = "Salvo como novo arquivo ✓"
                    if (shouldClose) onClose()
                } catch (error: Exception) {
                    saveError = "Não foi possível criar o arquivo: ${error.message ?: "erro desconhecido"}"
                } finally {
                    saving = false
                }
            }
        }
    }
    fun launchSaveAs() {
        val base = currentName.substringBeforeLast('.').ifBlank { "texto" }
        saveAsLauncher.launch("$base (cópia).txt")
    }
    fun requestClose() {
        if (dirty) askDiscard = true else onClose()
    }

    BackHandler(enabled = true) { requestClose() }

    val headerColor = lerp(Background, Accent, 0.16f)
    val words = remember(text) { countWords(text) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            // Atalhos de teclado: Ctrl+S, Ctrl+Shift+S/I/R/G e F1 (a lista completa está no menu ⋯ > Ajuda).
            .onPreviewKeyEvent { event ->
                handleShortcut(event, TextFileShortcuts) { command ->
                    when (command) {
                        EditorCommand.SAVE -> { if (loaded != null && !saving) saveInPlace(false); true }
                        EditorCommand.SAVE_AS -> { if (loaded != null && !saving) launchSaveAs(); true }
                        EditorCommand.IMPORT -> { if (loaded != null && text.isNotBlank()) onImportToChapter(currentName, text); true }
                        EditorCommand.REVERT -> { if (dirty) text = savedText; true }
                        EditorCommand.STATS -> { if (loaded != null) showStats = true; true }
                        EditorCommand.HELP -> { showShortcuts = true; true }
                        else -> false
                    }
                }
            }
    ) {
        Surface(color = headerColor) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(start = 4.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = { requestClose() }, contentPadding = PaddingValues(horizontal = 12.dp)) {
                    Text("←", color = PrimaryText, fontSize = 22.sp)
                }
                Column(modifier = Modifier.weight(1f).padding(vertical = 2.dp)) {
                    Text(
                        currentName.ifBlank { "Texto" } + if (dirty) " •" else "",
                        color = PrimaryText, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    Text("Editor de texto simples", color = SecondaryText, fontSize = 11.sp)
                }
                Box {
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = loaded != null) { showMenu = true }
                            .padding(horizontal = 10.dp, vertical = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("⋯", color = PrimaryText, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Text("Opções", color = SecondaryText, fontSize = 10.sp)
                    }
                    DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("Salvar") },
                            enabled = !saving,
                            onClick = { showMenu = false; focusManager.clearFocus(); saveInPlace(false) }
                        )
                        DropdownMenuItem(
                            text = { Text("Salvar como novo arquivo…") },
                            enabled = !saving,
                            onClick = { showMenu = false; focusManager.clearFocus(); launchSaveAs() }
                        )
                        DropdownMenuItem(
                            text = { Text("Importar em um capítulo…") },
                            enabled = text.isNotBlank(),
                            onClick = { showMenu = false; focusManager.clearFocus(); onImportToChapter(currentName, text) }
                        )
                        DropdownMenuItem(
                            text = { Text("Desfazer alterações") },
                            enabled = dirty,
                            onClick = { showMenu = false; text = savedText }
                        )
                        DropdownMenuItem(
                            text = { Text("Estatísticas detalhadas") },
                            onClick = { showMenu = false; focusManager.clearFocus(); showStats = true }
                        )
                        DropdownMenuItem(
                            text = { Text("Ajuda: atalhos de teclado") },
                            onClick = { showMenu = false; focusManager.clearFocus(); showShortcuts = true }
                        )
                    }
                }
                TextButton(onClick = { focusManager.clearFocus(); saveInPlace(false) }, enabled = loaded != null && !saving) {
                    Text(if (saving) "Salvando…" else "Salvar", color = Accent, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        val file = loaded
        when {
            loadError != null -> Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    "Não foi possível abrir o arquivo: $loadError",
                    color = DangerColor, textAlign = TextAlign.Center
                )
                Button(
                    onClick = onClose,
                    modifier = Modifier.padding(top = 16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent)
                ) { Text("Fechar") }
            }
            file == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Accent)
            }
            else -> {
                Text(
                    status ?: "$words ${if (words == 1) "palavra" else "palavras"}  |  ${text.length} caracteres  |  ${file.charset.displayName()}",
                    color = if (status != null) SuccessColor else SecondaryText,
                    fontSize = 11.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp)
                )
                BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    val minHeight = maxHeight
                    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        BasicTextField(
                            value = text,
                            onValueChange = { text = it },
                            textStyle = TextStyle(color = PrimaryText, fontSize = 16.sp, lineHeight = 24.sp),
                            cursorBrush = SolidColor(Accent),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = minHeight)
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            decorationBox = { inner ->
                                if (text.isEmpty()) {
                                    Text("Arquivo vazio. Comece a escrever…", color = SecondaryText, fontSize = 16.sp)
                                }
                                inner()
                            }
                        )
                    }
                }
            }
        }
    }

    if (showStats) {
        TextStatsSheet(text = text, onDismiss = { showStats = false })
    }
    if (showShortcuts) {
        KeyboardShortcutsSheet(
            title = "Atalhos de teclado",
            table = TextFileShortcuts,
            onDismiss = { showShortcuts = false }
        )
    }

    if (askDiscard) {
        AlertDialog(
            onDismissRequest = { askDiscard = false },
            title = { Text("Salvar alterações?") },
            text = { Text("“${currentName.ifBlank { "Texto" }}” tem alterações que ainda não foram salvas.") },
            confirmButton = {
                TextButton(onClick = { askDiscard = false; saveInPlace(true) }) {
                    Text("Salvar", color = Accent, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { askDiscard = false }) { Text("Cancelar", color = SecondaryText) }
                    TextButton(onClick = { askDiscard = false; onClose() }) { Text("Descartar", color = DangerColor) }
                }
            },
            containerColor = CardColor, titleContentColor = PrimaryText, textContentColor = SecondaryText
        )
    }

    saveError?.let { message ->
        AlertDialog(
            onDismissRequest = { saveError = null; closeAfterSave = false },
            title = { Text("Não foi possível salvar") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(message, color = SecondaryText, fontSize = 14.sp)
                    Text(
                        "Seu texto continua aberto. Você pode salvar em um arquivo novo" +
                            if (!hasAllFiles) " ou permitir o acesso a todos os arquivos para gravar direto neste." else ".",
                        color = SecondaryText, fontSize = 13.sp
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { saveError = null; launchSaveAs() }) {
                    Text("Salvar como…", color = Accent, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                Row {
                    if (!hasAllFiles) {
                        TextButton(onClick = { saveError = null; closeAfterSave = false; requestAllFiles() }) {
                            Text("Permitir acesso", color = Accent)
                        }
                    }
                    TextButton(onClick = { saveError = null; closeAfterSave = false }) {
                        Text("Fechar", color = SecondaryText)
                    }
                }
            },
            containerColor = CardColor, titleContentColor = PrimaryText, textContentColor = SecondaryText
        )
    }
}
