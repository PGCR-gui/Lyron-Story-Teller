package gui.pgcr.storyteller

import android.os.Bundle
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.security.SecureRandom
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.CipherOutputStream
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import gui.pgcr.storyteller.ui.theme.MyComposeApplicationTheme
import io.github.jan.supabase.auth.status.SessionStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.border
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import kotlinx.coroutines.delay
import androidx.compose.ui.unit.Dp

// ---------------------------------------------------------------------------
// Palavras Cruzadas: grade montada com palavras das histórias; as dicas são frases do próprio texto com a
// palavra apagada. Cabe numa única tela (grade + dica + teclado), sem rolar.
// ---------------------------------------------------------------------------

private data class CrossLevel(val label: String, val words: Int, val maxDim: Int)

private val CROSS_LEVELS = listOf(
    CrossLevel("Pequena", 6, 9),
    CrossLevel("Média", 9, 11),
    CrossLevel("Grande", 12, 13)
)

@Composable
internal fun CrosswordScreen(stories: List<Story>, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var index by remember { mutableStateOf<WordIndex?>(null) }
    var levelIndex by remember { mutableStateOf(1) }
    var puzzle by remember { mutableStateOf<CrosswordPuzzle?>(null) }
    var restored by remember { mutableStateOf<CrosswordProgress?>(null) }
    var generating by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        // Primeiro a cruzadinha que ficou pela metade (se houver); só depois as palavras da biblioteca.
        val saved = withContext(Dispatchers.Default) { loadCrossword(context) }
        if (saved != null) {
            restored = saved
            puzzle = saved.puzzle
        }
        index = withContext(Dispatchers.Default) { buildWordIndex(stories) }
    }

    val current = puzzle
    if (current != null) {
        CrosswordPlay(
            puzzle = current,
            initial = restored?.takeIf { it.puzzle === current },
            onBack = onBack,
            onNew = {
                saveCrossword(context, null)
                restored = null
                puzzle = null
            }
        )
        return
    }

    val emph = emphasisColor()
    GameFrame(title = "Palavras Cruzadas", onBack = onBack) {
        val idx = index
        if (idx == null) {
            Text("Procurando palavras nas suas histórias…", color = SecondaryText, fontSize = 14.sp)
        } else {
            val candidates = idx.withClues(4, 10)
            Column(
                modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (candidates.size < 6) {
                    GameNotice(
                        "Faltam palavras na biblioteca",
                        "A cruzadinha usa palavras de 4 a 10 letras que aparecem em frases das suas histórias (escritas por " +
                            "você, baixadas ou favoritas). Achei ${candidates.size} e preciso de pelo menos 6. " +
                            "Escreva ou baixe mais histórias e volte aqui."
                    )
                } else {
                    AdaptiveCard(Modifier.fillMaxWidth()) {
                        Text("Tamanho da cruzadinha", color = emph, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Cada dica é uma frase de uma das suas histórias com a palavra apagada. " +
                                "Há ${candidates.size} palavras disponíveis. A partida fica salva se você sair.",
                            color = SecondaryText,
                            fontSize = 13.sp,
                            lineHeight = 19.sp
                        )
                        Spacer(Modifier.height(14.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CROSS_LEVELS.forEachIndexed { i, level ->
                                GameChoiceChip(
                                    label = level.label,
                                    sublabel = "${level.words} palavras",
                                    selected = levelIndex == i,
                                    onClick = { levelIndex = i },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        if (failed) {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                "Não consegui encaixar as palavras desta vez. Tente de novo ou escolha outro tamanho.",
                                color = SecondaryText,
                                fontSize = 12.sp
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        AdaptiveButton(
                            text = if (generating) "Montando…" else "Montar cruzadinha",
                            icon = "🧩",
                            enabled = !generating,
                            onClick = {
                                val level = CROSS_LEVELS[levelIndex]
                                scope.launch {
                                    generating = true
                                    failed = false
                                    val result = withContext(Dispatchers.Default) {
                                        generateCrossword(candidates, level.words, level.maxDim, java.util.Random())
                                    }
                                    generating = false
                                    if (result == null) failed = true else {
                                        restored = null
                                        puzzle = result
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CrosswordPlay(puzzle: CrosswordPuzzle, initial: CrosswordProgress?, onBack: () -> Unit, onNew: () -> Unit) {
    val context = LocalContext.current
    val first = puzzle.ordered.first()
    val typed = remember(puzzle) { mutableStateMapOf<Int, Char>().also { m -> if (initial != null) m.putAll(initial.typed) } }
    var wrong by remember(puzzle) { mutableStateOf<Set<Int>>(initial?.wrong ?: emptySet()) }
    var hinted by remember(puzzle) { mutableStateOf<Set<Int>>(initial?.hinted ?: emptySet()) }
    var selRow by remember(puzzle) { mutableStateOf(initial?.selRow ?: first.row) }
    var selCol by remember(puzzle) { mutableStateOf(initial?.selCol ?: first.col) }
    var selAcross by remember(puzzle) { mutableStateOf(initial?.selAcross ?: first.across) }
    // Marcado quando o jogador pede "Nova": aí o progresso já foi apagado e não pode ser regravado.
    val closed = remember(puzzle) { BooleanArray(1) }
    var showClues by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf<String?>(null) }
    var toastTick by remember { mutableStateOf(0) }

    LaunchedEffect(toastTick) {
        if (toast != null) {
            delay(1800)
            toast = null
        }
    }

    fun say(message: String) {
        toast = message
        toastTick++
    }

    fun keyOf(r: Int, c: Int): Int = r * puzzle.cols + c

    val entry: CrossEntry? = puzzle.entryAt(selRow, selCol, selAcross) ?: puzzle.entryAt(selRow, selCol, !selAcross)
    val across = entry?.across ?: selAcross

    fun selectCell(r: Int, c: Int) {
        if (puzzle.cells[r][c] == ' ') return
        if (r == selRow && c == selCol) {
            if (puzzle.entryAt(r, c, !selAcross) != null) selAcross = !selAcross
        } else {
            selRow = r
            selCol = c
            if (puzzle.entryAt(r, c, selAcross) == null) selAcross = !selAcross
        }
    }

    fun selectEntry(e: CrossEntry) {
        selAcross = e.across
        var r = e.row
        var c = e.col
        for (k in 0 until e.length) {
            val rr = e.row + if (e.across) 0 else k
            val cc = e.col + if (e.across) k else 0
            if (typed[keyOf(rr, cc)] == null) {
                r = rr
                c = cc
                break
            }
        }
        selRow = r
        selCol = c
    }

    fun typeLetter(ch: Char) {
        val e = entry ?: return
        val k = keyOf(selRow, selCol)
        if (k !in hinted) typed[k] = ch
        if (k in wrong) wrong = wrong - k
        val nr = selRow + if (e.across) 0 else 1
        val nc = selCol + if (e.across) 1 else 0
        if (e.covers(nr, nc)) {
            selRow = nr
            selCol = nc
        }
    }

    fun deleteLetter() {
        val e = entry ?: return
        val k = keyOf(selRow, selCol)
        if (typed.containsKey(k) && k !in hinted) {
            typed.remove(k)
            wrong = wrong - k
        } else {
            val pr = selRow - if (e.across) 0 else 1
            val pc = selCol - if (e.across) 1 else 0
            if (e.covers(pr, pc)) {
                selRow = pr
                selCol = pc
                val pk = keyOf(pr, pc)
                if (pk !in hinted) {
                    typed.remove(pk)
                    wrong = wrong - pk
                }
            }
        }
    }

    fun check() {
        val bad = HashSet<Int>()
        for (r in 0 until puzzle.rows) for (c in 0 until puzzle.cols) {
            val t = typed[keyOf(r, c)]
            if (t != null && t != puzzle.cells[r][c]) bad.add(keyOf(r, c))
        }
        wrong = bad
        say(
            when {
                bad.isNotEmpty() -> if (bad.size == 1) "1 letra errada" else "${bad.size} letras erradas"
                typed.isEmpty() -> "Ainda não há letras para conferir"
                else -> "Tudo certo até aqui!"
            }
        )
    }

    var hintsUsed by remember(puzzle) { mutableStateOf(initial?.hintsUsed ?: 0) }
    fun hint() {
        if (entry == null) return
        val k = keyOf(selRow, selCol)
        if (k in hinted) {
            say("Essa letra já foi revelada")
            return
        }
        typed[k] = puzzle.cells[selRow][selCol]
        hinted = hinted + k
        wrong = wrong - k
        hintsUsed++
    }

    fun entryDone(e: CrossEntry): Boolean = (0 until e.length).all { k ->
        val rr = e.row + if (e.across) 0 else k
        val cc = e.col + if (e.across) k else 0
        typed[keyOf(rr, cc)] == e.word.key[k]
    }

    fun isSolved(): Boolean = typed.size >= puzzle.letterCount && puzzle.entries.all { entryDone(it) }
    val solved = isSolved()

    // Salva a cruzadinha a cada letra, dica ou verificação; ao completar, apaga o salvamento.
    LaunchedEffect(puzzle) {
        snapshotFlow {
            CrosswordProgress(puzzle, typed.toMap(), hinted, wrong, selRow, selCol, selAcross, hintsUsed)
        }.collect { progress ->
            if (!closed[0]) saveCrossword(context, if (isSolved()) null else progress)
        }
    }

    fun startNew() {
        closed[0] = true
        onNew()
    }
    val emph = emphasisColor()
    val shelf = shelfViewState.value

    GameFrame(
        title = "Palavras Cruzadas",
        onBack = onBack,
        actions = { GameHeaderAction("Dicas") { showClues = true } }
    ) {
        // ----- Grade (ocupa o espaço que sobra) -----
        Box(Modifier.weight(1f).fillMaxWidth()) {
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val cell = minOf(maxWidth / puzzle.cols, maxHeight / puzzle.rows, 46.dp)
                Column {
                    for (r in 0 until puzzle.rows) {
                        Row {
                            for (c in 0 until puzzle.cols) {
                                val ch = puzzle.cells[r][c]
                                if (ch == ' ') {
                                    Spacer(Modifier.size(cell))
                                } else {
                                    val k = keyOf(r, c)
                                    CrossCell(
                                        letter = typed[k],
                                        number = puzzle.numbers[r][c],
                                        size = cell,
                                        inEntry = entry?.covers(r, c) == true,
                                        selected = r == selRow && c == selCol,
                                        wrong = k in wrong,
                                        hinted = k in hinted,
                                        onClick = { selectCell(r, c) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
            GameToast(toast, Modifier.align(Alignment.TopCenter).padding(top = 4.dp))
        }

        // ----- Dica da palavra selecionada, com setas para navegar -----
        if (entry != null) {
            val ordered = puzzle.ordered
            val at = ordered.indexOf(entry)
            AdaptiveCard(Modifier.fillMaxWidth().heightIn(min = 84.dp), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { selectEntry(ordered[(at - 1 + ordered.size) % ordered.size]) }) {
                        Text("‹", color = emph, fontSize = 28.sp)
                    }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            "${entry.number} ${if (across) "→ Horizontal" else "↓ Vertical"} · ${entry.length} letras",
                            color = emph,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            entry.word.clue,
                            color = PrimaryText,
                            fontSize = 14.sp,
                            lineHeight = 19.sp,
                            textAlign = TextAlign.Center,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    TextButton(onClick = { selectEntry(ordered[(at + 1) % ordered.size]) }) {
                        Text("›", color = emph, fontSize = 28.sp)
                    }
                }
            }
        }

        if (solved) {
            Box(Modifier.fillMaxWidth().height(GAME_KEYBOARD_HEIGHT), contentAlignment = Alignment.Center) {
                AdaptiveCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("Cruzadinha completa! 🎉", color = emph, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Text(
                            if (hintsUsed == 0) "Sem nenhuma dica de letra." else "Letras reveladas: $hintsUsed.",
                            color = SecondaryText,
                            fontSize = 13.sp
                        )
                        Spacer(Modifier.height(4.dp))
                        AdaptiveButton(text = "Nova cruzadinha", icon = "🔄", compact = true, onClick = { startNew() })
                    }
                }
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AdaptiveButton(text = "Verificar", compact = true, onClick = { check() }, modifier = Modifier.weight(1f))
                AdaptiveButton(text = "Dica", compact = true, onClick = { hint() }, modifier = Modifier.weight(1f))
                AdaptiveButton(text = "Nova", compact = true, onClick = { startNew() }, modifier = Modifier.weight(1f))
            }
            GameKeyboard(
                keyStates = emptyMap(),
                onLetter = { typeLetter(it) },
                onDelete = { deleteLetter() },
                onEnter = null
            )
        }
    }

    if (showClues) {
        AlertDialog(
            onDismissRequest = { showClues = false },
            title = { Text("Dicas") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf(true, false).forEach { dir ->
                        Text(if (dir) "Horizontais" else "Verticais", color = Accent, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        puzzle.ordered.filter { it.across == dir }.forEach { e ->
                            Column(
                                Modifier.fillMaxWidth().clickable {
                                    selectEntry(e)
                                    showClues = false
                                }
                            ) {
                                Text(
                                    "${e.number}. ${e.word.clue}",
                                    color = if (entryDone(e)) SecondaryText else PrimaryText,
                                    fontSize = 14.sp,
                                    lineHeight = 19.sp,
                                    textDecoration = if (entryDone(e)) TextDecoration.LineThrough else null
                                )
                                Text(
                                    "${e.length} letras" + if (e.word.storyTitle.isNotBlank()) " · “${e.word.storyTitle}”" else "",
                                    color = SecondaryText,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showClues = false }) { Text("Fechar", color = Accent) } },
            containerColor = CardColor,
            titleContentColor = PrimaryText,
            textContentColor = SecondaryText
        )
    }
}

/** Uma casa da cruzadinha: pedaço de pergaminho (estante) ou cartão simples, com número e letra. */
@Composable
private fun CrossCell(
    letter: Char?,
    number: Int,
    size: Dp,
    inEntry: Boolean,
    selected: Boolean,
    wrong: Boolean,
    hinted: Boolean,
    onClick: () -> Unit
) {
    val shelf = shelfViewState.value
    val shape = RoundedCornerShape(4.dp)
    val ink = if (shelf) SearchInk else PrimaryText
    Box(
        modifier = Modifier
            .size(size)
            .padding(1.dp)
            .shadow(2.dp, shape)
            .clip(shape)
            .border(
                if (selected) 2.5.dp else 1.dp,
                if (selected) (if (shelf) PlaqueInk else Accent) else if (shelf) Color(0xFF6B4423) else SecondaryText.copy(alpha = 0.5f),
                shape
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (shelf) {
            Image(
                painter = painterResource(R.drawable.search_plaque),
                contentDescription = null,
                modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.Crop,
                alignment = BiasAlignment(((number * 37 + (letter?.code ?: 0)) % 200) / 100f - 1f, 0f)
            )
        } else {
            Box(Modifier.matchParentSize().background(CardColor))
        }
        val tint = when {
            wrong -> Color(0xFFC62828).copy(alpha = 0.55f)
            hinted -> Color(0xFF2F8A3E).copy(alpha = 0.40f)
            selected -> Color(0xFFE0A412).copy(alpha = 0.65f)
            inEntry -> Color(0xFFE0A412).copy(alpha = 0.30f)
            else -> Color.Transparent
        }
        Box(Modifier.matchParentSize().background(tint))
        if (number > 0) {
            androidx.compose.material3.Text(
                "$number",
                color = ink.copy(alpha = 0.8f),
                fontFamily = StenaFamily,
                fontSize = (size.value * 0.27f).sp,
                modifier = Modifier.align(Alignment.TopStart).padding(start = 2.dp, top = 1.dp)
            )
        }
        androidx.compose.material3.Text(
            letter?.uppercaseChar()?.toString().orEmpty(),
            color = ink,
            fontFamily = StenaFamily,
            fontWeight = FontWeight.Bold,
            fontSize = (size.value * 0.55f).sp
        )
    }
}
