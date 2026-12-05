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
// Caça-Palavras: palavras das histórias escondidas numa grade de letras. Arraste o dedo em linha reta
// (horizontal, vertical ou diagonal) sobre as letras para marcar uma palavra.
// ---------------------------------------------------------------------------

private data class WsLevel(val label: String, val size: Int, val words: Int, val dirs: List<Pair<Int, Int>>, val hint: String)

private val WS_LEVELS = listOf(
    WsLevel("Fácil", 8, 6, WS_DIRS_EASY, "→ e ↓"),
    WsLevel("Médio", 10, 8, WS_DIRS_MEDIUM, "→ ↓ ↘ ↗"),
    WsLevel("Difícil", 12, 10, WS_DIRS_HARD, "todas as direções")
)

private val WS_PALETTE = listOf(
    Color(0xFF2F8A3E), Color(0xFF1E88E5), Color(0xFFD81B60), Color(0xFF8E24AA), Color(0xFFF4511E),
    Color(0xFF00897B), Color(0xFF6D4C41), Color(0xFF5E35B1), Color(0xFFC0A000), Color(0xFF3949AB)
)

@Composable
internal fun WordSearchScreen(stories: List<Story>, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var index by remember { mutableStateOf<WordIndex?>(null) }
    var dictionary by remember { mutableStateOf<WordDictionary?>(null) }
    var levelIndex by remember { mutableStateOf(1) }
    var puzzle by remember { mutableStateOf<WordSearchPuzzle?>(null) }
    var restored by remember { mutableStateOf<WordSearchProgress?>(null) }
    var generating by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        // Primeiro a partida que ficou pela metade (se houver); só depois as palavras da biblioteca.
        val saved = withContext(Dispatchers.Default) { loadWordSearch(context) }
        if (saved != null) {
            if (saved.found.size < saved.puzzle.placements.size) {
                restored = saved
                puzzle = saved.puzzle
            } else {
                saveWordSearch(context, null)
            }
        }
        index = withContext(Dispatchers.Default) { buildWordIndex(stories) }
    }
    LaunchedEffect(Unit) {
        dictionary = withContext(Dispatchers.Default) { WordDictionary.load(context) }
    }

    val current = puzzle
    if (current != null) {
        WordSearchPlay(
            puzzle = current,
            initial = restored?.takeIf { it.puzzle === current },
            dictionary = dictionary,
            onBack = onBack,
            onNew = {
                saveWordSearch(context, null)
                restored = null
                puzzle = null
            }
        )
        return
    }

    val emph = emphasisColor()
    GameFrame(title = "Caça-Palavras", onBack = onBack) {
        val idx = index
        if (idx == null) {
            Text("Procurando palavras nas suas histórias…", color = SecondaryText, fontSize = 14.sp)
        } else {
            val candidates = idx.inRange(4, 10)
            Column(
                modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (candidates.size < 6) {
                    GameNotice(
                        "Faltam palavras na biblioteca",
                        "O caça-palavras esconde palavras de 4 a 10 letras tiradas das suas histórias (escritas por você, " +
                            "baixadas ou favoritas). Achei ${candidates.size} e preciso de pelo menos 6. " +
                            "Escreva ou baixe mais histórias e volte aqui."
                    )
                } else {
                    AdaptiveCard(Modifier.fillMaxWidth()) {
                        Text("Dificuldade", color = emph, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Arraste o dedo sobre as letras para marcar cada palavra. As palavras vêm das suas histórias " +
                                "(há ${candidates.size} disponíveis). Qualquer outra palavra do dicionário que você achar " +
                                "na grade vale como extra. A partida fica salva se você sair.",
                            color = SecondaryText,
                            fontSize = 13.sp,
                            lineHeight = 19.sp
                        )
                        Spacer(Modifier.height(14.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            WS_LEVELS.forEachIndexed { i, level ->
                                GameChoiceChip(
                                    label = level.label,
                                    sublabel = "${level.size}×${level.size}",
                                    selected = levelIndex == i,
                                    onClick = { levelIndex = i },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        val level = WS_LEVELS[levelIndex]
                        Text(
                            "${level.words} palavras · direções: ${level.hint}",
                            color = SecondaryText,
                            fontSize = 12.sp
                        )
                        if (failed) {
                            Spacer(Modifier.height(8.dp))
                            Text("Não consegui montar a grade desta vez. Tente de novo.", color = SecondaryText, fontSize = 12.sp)
                        }
                        Spacer(Modifier.height(14.dp))
                        AdaptiveButton(
                            text = if (generating) "Montando…" else "Começar",
                            icon = "🔎",
                            enabled = !generating,
                            onClick = {
                                scope.launch {
                                    generating = true
                                    failed = false
                                    val result = withContext(Dispatchers.Default) {
                                        generateWordSearch(candidates, level.size, level.words, level.dirs, java.util.Random())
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

private fun formatClock(totalSeconds: Int): String = "%02d:%02d".format(totalSeconds / 60, totalSeconds % 60)

@Composable
private fun WordSearchPlay(
    puzzle: WordSearchPuzzle,
    initial: WordSearchProgress?,
    dictionary: WordDictionary?,
    onBack: () -> Unit,
    onNew: () -> Unit
) {
    val context = LocalContext.current
    val shelf = shelfViewState.value
    val n = puzzle.size
    val placements = puzzle.placements
    var found by remember(puzzle) { mutableStateOf<Set<Int>>(initial?.found ?: emptySet()) }
    var extras by remember(puzzle) { mutableStateOf<List<WordSearchExtra>>(initial?.extras ?: emptyList()) }
    var dragStart by remember(puzzle) { mutableStateOf<Pair<Int, Int>?>(null) }
    var dragEnd by remember(puzzle) { mutableStateOf<Pair<Int, Int>?>(null) }
    var seconds by remember(puzzle) { mutableStateOf(initial?.seconds ?: 0) }
    var toast by remember { mutableStateOf<String?>(null) }
    var toastTick by remember { mutableStateOf(0) }
    // O dicionário pode terminar de carregar com a partida já aberta; o gesto de arrastar lê sempre o valor atual.
    val dictRef = rememberUpdatedState(dictionary)
    // Marcado quando o jogador pede "Novo": aí o progresso já foi apagado e não pode ser regravado ao sair.
    val closed = remember(puzzle) { BooleanArray(1) }
    val done = found.size == placements.size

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

    LaunchedEffect(puzzle, done) {
        while (!done) {
            delay(1000)
            seconds++
        }
    }

    // Salva a cada palavra achada, a cada 5 s de relógio e (com o tempo exato) ao sair da tela.
    fun persist() {
        if (closed[0]) return
        val finished = found.size == placements.size
        saveWordSearch(context, if (finished) null else WordSearchProgress(puzzle, found, extras, seconds))
    }
    LaunchedEffect(found, extras, seconds / 5) { persist() }
    DisposableEffect(puzzle) { onDispose { persist() } }

    fun startNew() {
        closed[0] = true
        onNew()
    }

    fun submit() {
        val s = dragStart
        val e = dragEnd
        if (s != null && e != null) {
            val cells = snapSelection(s.first, s.second, e.first, e.second, n)
            if (cells.size >= 2) {
                val text = cells.map { puzzle.grid[it.first][it.second] }.joinToString("")
                val i = placements.indexOfFirst { it.word.key == text || it.word.key == text.reversed() }
                if (i >= 0) {
                    if (i !in found) found = found + i
                } else if (cells.size >= INDEX_MIN_LEN) {
                    // Palavra que não é da lista: vale como extra se estiver no dicionário e não for só um
                    // pedaço de uma palavra da lista (senão bastava marcar "casa" dentro de "casaco").
                    val cellSet = cells.toSet()
                    val insideListed = placements.any { p -> p.cells().toSet().containsAll(cellSet) }
                    val dict = dictRef.value
                    if (!insideListed && dict != null) {
                        val backward = text.reversed()
                        val forwardHit = dict.lookup(text)
                        val key = if (forwardHit != null) text else backward
                        val shown = forwardHit ?: dict.lookup(backward)
                        if (shown != null) {
                            if (extras.any { it.key == key }) {
                                say("Você já achou ${shown.uppercase()}")
                            } else {
                                val a = cells.first()
                                val b = cells.last()
                                extras = extras + WordSearchExtra(key, shown, a.first, a.second, b.first, b.second)
                                say("Palavra extra: ${shown.uppercase()} ✨")
                            }
                        }
                    }
                }
            }
        }
        dragStart = null
        dragEnd = null
    }

    // Células marcadas por palavras já achadas (célula -> índice da palavra, para escolher a cor).
    val foundCells = remember(found) {
        val m = HashMap<Int, Int>()
        for (i in found) for (cell in placements[i].cells()) m[cell.first * n + cell.second] = i
        m
    }
    val extraCells = remember(extras) {
        val set = HashSet<Int>()
        for (x in extras) for (cell in snapSelection(x.sr, x.sc, x.er, x.ec, n)) set.add(cell.first * n + cell.second)
        set
    }
    val start = dragStart
    val selSet: Set<Int> = if (start == null) emptySet() else {
        val end = dragEnd ?: start
        snapSelection(start.first, start.second, end.first, end.second, n).map { it.first * n + it.second }.toSet()
    }
    val emph = emphasisColor()
    val ink = if (shelf) SearchInk else PrimaryText

    GameFrame(
        title = "Caça-Palavras",
        onBack = onBack,
        actions = {
            Text(formatClock(seconds), color = emph, fontSize = 15.sp, modifier = Modifier.padding(horizontal = 4.dp))
            GameHeaderAction("Novo") { startNew() }
        }
    ) {
        // ----- Grade quadrada: o maior quadrado que cabe no espaço livre -----
        Box(Modifier.weight(1f).fillMaxWidth()) {
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val side = minOf(maxWidth, maxHeight)
                val cell = side / n
                val boardShape = RoundedCornerShape(12.dp)
                Box(
                    modifier = Modifier
                        .size(side)
                        .shadow(8.dp, boardShape)
                        .clip(boardShape)
                        .border(2.dp, if (shelf) Color(0xFF6B4423) else SecondaryText.copy(alpha = 0.5f), boardShape)
                        .pointerInput(puzzle) {
                            val cellPx = size.width / n.toFloat()
                            fun cellAt(o: Offset): Pair<Int, Int> = Pair(
                                (o.y / cellPx).toInt().coerceIn(0, n - 1),
                                (o.x / cellPx).toInt().coerceIn(0, n - 1)
                            )
                            detectDragGestures(
                                onDragStart = { o ->
                                    val p = cellAt(o)
                                    dragStart = p
                                    dragEnd = p
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    dragEnd = cellAt(change.position)
                                },
                                onDragEnd = { submit() },
                                onDragCancel = {
                                    dragStart = null
                                    dragEnd = null
                                }
                            )
                        }
                ) {
                    if (shelf) {
                        Image(
                            painter = painterResource(R.drawable.search_plaque),
                            contentDescription = null,
                            modifier = Modifier.matchParentSize(),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Box(Modifier.matchParentSize().background(CardColor))
                    }
                    Column {
                        for (r in 0 until n) {
                            Row {
                                for (c in 0 until n) {
                                    val k = r * n + c
                                    val foundIndex = foundCells[k]
                                    val bg = when {
                                        k in selSet -> Color(0xFFE0A412).copy(alpha = 0.75f)
                                        foundIndex != null -> WS_PALETTE[foundIndex % WS_PALETTE.size].copy(alpha = 0.50f)
                                        k in extraCells -> Color(0xFF00ACC1).copy(alpha = 0.45f)
                                        else -> Color.Transparent
                                    }
                                    Box(Modifier.size(cell).padding(2.dp).background(bg, RoundedCornerShape(percent = 35)), contentAlignment = Alignment.Center) {
                                        androidx.compose.material3.Text(
                                            puzzle.grid[r][c].uppercaseChar().toString(),
                                            color = ink,
                                            fontFamily = StenaFamily,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = (cell.value * 0.5f).sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            GameToast(toast, Modifier.align(Alignment.TopCenter).padding(top = 4.dp))
        }

        // ----- Lista de palavras (ou o resultado) -----
        if (done) {
            AdaptiveCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("Achou todas! 🎉", color = emph, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "Tempo: ${formatClock(seconds)}" + if (extras.isNotEmpty()) " · Extras: ${extras.size} ✨" else "",
                        color = SecondaryText,
                        fontSize = 13.sp
                    )
                    Spacer(Modifier.height(4.dp))
                    AdaptiveButton(text = "Novo caça-palavras", icon = "🔄", compact = true, onClick = { startNew() })
                }
            }
        } else {
            AdaptiveCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(10.dp)) {
                Text(
                    "Achadas ${found.size}/${placements.size}" + if (extras.isNotEmpty()) " · Extras ${extras.size} ✨" else "",
                    color = emph,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    placements.indices.toList().chunked(3).forEach { rowIdx ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            rowIdx.forEach { i ->
                                WordChip(placements[i].word.display.uppercase(), i in found, Modifier.weight(1f))
                            }
                            repeat(3 - rowIdx.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
                if (extras.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        extras.joinToString(" · ") { it.display.uppercase() },
                        color = SecondaryText,
                        fontSize = 11.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/** Palavra da lista do caça-palavras; quando achada fica esverdeada e riscada. */
@Composable
private fun WordChip(text: String, found: Boolean, modifier: Modifier = Modifier) {
    val shelf = shelfViewState.value
    val shape = RoundedCornerShape(7.dp)
    Box(
        modifier
            .clip(shape)
            .border(1.dp, if (shelf) Color(0xFF6B4423) else SecondaryText.copy(alpha = 0.4f), shape),
        contentAlignment = Alignment.Center
    ) {
        if (shelf) {
            Image(
                painter = painterResource(R.drawable.shelf_board),
                contentDescription = null,
                modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.Crop,
                alignment = BiasAlignment(((text.hashCode() and 0xFF) / 127.5f) - 1f, 0f)
            )
        } else {
            Box(Modifier.matchParentSize().background(CardColor))
        }
        if (found) Box(Modifier.matchParentSize().background(Color(0xFF2F8A3E).copy(alpha = 0.55f)))
        androidx.compose.material3.Text(
            text,
            color = if (shelf) BoardInk else PrimaryText,
            fontFamily = StenaFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textDecoration = if (found) TextDecoration.LineThrough else null,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 5.dp).graphicsLayer { alpha = if (found) 0.75f else 1f }
        )
    }
}
