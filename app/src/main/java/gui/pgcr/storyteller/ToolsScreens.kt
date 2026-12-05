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
// Oficina: ferramentas (editar .txt) e passatempos feitos com as histórias da biblioteca.
// No modo estante usa a parede de madeira contínua, placas escuras nos títulos e pergaminho nas opções.
// ---------------------------------------------------------------------------

@Composable
internal fun ToolsScreen(
    transferBusy: Boolean,
    onOpenTextClick: () -> Unit,
    onOpenWordGame: () -> Unit,
    onOpenCrossword: () -> Unit,
    onOpenWordSearch: () -> Unit,
    onOpenHangman: () -> Unit
) {
    val shelf = shelfViewState.value
    CompositionLocalProvider(LocalWoodPanel provides shelf) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(top = if (shelf) shelfTopInsetState.value + 12.dp else 20.dp, bottom = if (shelf) 110.dp else 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                "Ferramentas para os seus textos e passatempos feitos com as histórias da sua biblioteca.",
                color = if (shelf) SearchInk else SecondaryText,
                fontSize = 14.sp,
                lineHeight = 20.sp
            )
            ToolSection("Ferramentas")
            ToolCard(
                icon = "📝",
                title = "Editar arquivo .txt",
                description = "Abra um arquivo de texto do aparelho, edite e salve direto nele.",
                enabled = !transferBusy,
                onClick = onOpenTextClick
            )
            Spacer(Modifier.height(4.dp))
            ToolSection("Passatempos")
            ToolCard(
                icon = "🔤",
                title = "Palavra da Estante",
                description = "Adivinhe a palavra secreta de 4 a 7 letras, sorteada das suas histórias, em $WORD_MAX_TRIES tentativas.",
                onClick = onOpenWordGame
            )
            ToolCard(
                icon = "🧩",
                title = "Palavras Cruzadas",
                description = "Cruzadinha montada com palavras das suas histórias. As dicas são frases do próprio texto.",
                onClick = onOpenCrossword
            )
            ToolCard(
                icon = "🔎",
                title = "Caça-Palavras",
                description = "Arraste o dedo sobre a grade para achar palavras escondidas que vieram das suas histórias. Palavras extras do dicionário valem bônus.",
                onClick = onOpenWordSearch
            )
            ToolCard(
                icon = "💀",
                title = "Jogo da Forca",
                description = "Descubra a palavra secreta, sorteada das suas histórias, antes de o boneco ser enforcado.",
                onClick = onOpenHangman
            )
        }
    }
}

@Composable
private fun ToolSection(title: String) {
    if (shelfViewState.value) {
        WoodPlaqueTitle(title)
    } else {
        Text(title, color = Accent, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ToolCard(icon: String, title: String, description: String, enabled: Boolean = true, onClick: () -> Unit) {
    val shelf = shelfViewState.value
    val titleColor = if (shelf) SearchInk else PrimaryText
    val descColor = if (shelf) SearchInk.copy(alpha = 0.78f) else SecondaryText
    val row: @Composable () -> Unit = {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (shelf) SearchInk.copy(alpha = 0.12f) else Accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                androidx.compose.material3.Text(icon, fontSize = 22.sp)
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                androidx.compose.material3.Text(
                    title,
                    color = titleColor,
                    fontFamily = if (shelf) StenaFamily else null,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
                androidx.compose.material3.Text(
                    description,
                    color = descColor,
                    fontFamily = if (shelf) StenaFamily else null,
                    fontSize = 12.sp,
                    lineHeight = 17.sp
                )
            }
            androidx.compose.material3.Text("›", color = titleColor, fontSize = 28.sp)
        }
    }
    if (shelf) {
        WoodParchmentCard(
            modifier = Modifier.fillMaxWidth().graphicsLayer { alpha = if (enabled) 1f else 0.5f },
            onClick = if (enabled) onClick else null
        ) { row() }
    } else {
        Card(
            modifier = Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick),
            colors = CardDefaults.cardColors(containerColor = CardColor),
            shape = RoundedCornerShape(16.dp)
        ) {
            Box(Modifier.padding(16.dp)) { row() }
        }
    }
}

// ---------------------------------------------------------------------------
// Palavra da Estante (estilo term.ooo): palavra secreta de 4 a 7 letras, 6 tentativas.
// A tela inteira cabe no visor sem rolar: grade e teclado se ajustam ao espaço livre.
// ---------------------------------------------------------------------------

private const val REVEAL_STEP_MS = 260
private const val REVEAL_TOTAL_MS = 1500L

@Composable
internal fun WordGameScreen(stories: List<Story>, onBack: () -> Unit) {
    val context = LocalContext.current
    var index by remember { mutableStateOf<WordIndex?>(null) }
    var wordLength by remember { mutableStateOf(loadWordLength(context)) }
    var word by remember { mutableStateOf<GameWord?>(null) }
    var guesses by remember { mutableStateOf<List<String>>(emptyList()) }
    var input by remember { mutableStateOf("") }
    // Quantas tentativas já terminaram a animação de virar (o teclado e o resultado esperam por isso).
    var revealed by remember { mutableStateOf(0) }
    var toast by remember { mutableStateOf<String?>(null) }
    var toastTick by remember { mutableStateOf(0) }
    var stats by remember { mutableStateOf(loadWordStats(context)) }
    var showHelp by remember { mutableStateOf(false) }

    fun say(message: String) {
        toast = message
        toastTick++
    }

    fun startNewGame(length: Int) {
        val pool = index?.ofLength(length).orEmpty()
        if (pool.isEmpty()) return
        val next = pool.filter { it.key != word?.key }.ifEmpty { pool }.random()
        wordLength = length
        saveWordLength(context, length)
        word = next
        guesses = emptyList()
        input = ""
        revealed = 0
        saveWordGame(context, WordGameSave(next, emptyList()))
    }

    fun backToSetup() {
        word = null
        guesses = emptyList()
        input = ""
        revealed = 0
        saveWordGame(context, null)
    }

    LaunchedEffect(Unit) {
        index = withContext(Dispatchers.Default) { buildWordIndex(stories) }
        val saved = loadWordGame(context)
        // Só continua uma partida que ficou pela metade; se já tinha acabado, volta para a escolha de tamanho.
        if (saved != null && saved.guesses.lastOrNull() != saved.word.key && saved.guesses.size < WORD_MAX_TRIES) {
            word = saved.word
            guesses = saved.guesses
            revealed = saved.guesses.size
            wordLength = saved.word.key.length
        }
    }
    LaunchedEffect(toastTick) {
        if (toast != null) {
            delay(1700)
            toast = null
        }
    }
    LaunchedEffect(guesses.size) {
        if (revealed < guesses.size) {
            delay(REVEAL_TOTAL_MS)
            revealed = guesses.size
        }
    }

    val answerKey = word?.key.orEmpty()
    val won = answerKey.isNotEmpty() && guesses.lastOrNull() == answerKey
    val lost = answerKey.isNotEmpty() && !won && guesses.size >= WORD_MAX_TRIES
    val finished = won || lost
    val revealing = revealed < guesses.size

    fun onLetter(c: Char) {
        if (word == null || finished || revealing) return
        if (input.length < answerKey.length) input += c
    }

    fun onDelete() {
        if (word == null || finished || revealing) return
        input = input.dropLast(1)
    }

    fun onEnter() {
        val current = word ?: return
        if (finished || revealing) return
        if (input.length < current.key.length) {
            say("Faltam letras")
            return
        }
        val guess = input
        val updated = guesses + guess
        guesses = updated
        input = ""
        saveWordGame(context, WordGameSave(current, updated))
        val win = guess == current.key
        if (win || updated.size >= WORD_MAX_TRIES) stats = recordWordResult(context, win)
    }

    // Cor de cada tecla = melhor resultado da letra nas tentativas já reveladas.
    val keyStates: Map<Char, LetterState> = remember(guesses, revealed, answerKey) {
        val map = HashMap<Char, LetterState>()
        if (answerKey.isNotEmpty()) {
            for (g in guesses.take(revealed)) {
                val ev = evaluateGuess(g, answerKey)
                for (i in g.indices) {
                    val old = map[g[i]]
                    if (old == null || ev[i].ordinal < old.ordinal) map[g[i]] = ev[i]
                }
            }
        }
        map
    }

    val emph = emphasisColor()
    GameFrame(
        title = "Palavra da Estante",
        onBack = onBack,
        actions = {
            if (word != null) GameHeaderAction("Novo") { backToSetup() }
            GameHeaderAction("?") { showHelp = true }
        }
    ) {
        val idx = index
        val current = word
        if (idx == null) {
            Text("Procurando palavras nas suas histórias…", color = SecondaryText, fontSize = 14.sp)
        } else if (current == null) {
            // ----- Escolha do tamanho antes de começar -----
            val usable = WORD_LENGTHS.filter { idx.ofLength(it).size >= WORD_POOL_MIN }
            val chosen = if (wordLength in usable) wordLength else usable.firstOrNull() ?: wordLength
            Column(
                modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (usable.isEmpty()) {
                    GameNotice(
                        "Faltam palavras na biblioteca",
                        "O jogo sorteia palavras de 4 a 7 letras do texto das histórias da sua biblioteca (escritas por você, " +
                            "baixadas ou favoritas) e precisa de pelo menos $WORD_POOL_MIN palavras de um mesmo tamanho. " +
                            "Escreva ou baixe mais histórias e volte aqui."
                    )
                } else {
                    AdaptiveCard(Modifier.fillMaxWidth()) {
                        Text("Quantas letras?", color = emph, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Escolha o tamanho da palavra secreta. Ela é sorteada do texto de uma das suas histórias.",
                            color = SecondaryText,
                            fontSize = 13.sp,
                            lineHeight = 19.sp
                        )
                        Spacer(Modifier.height(14.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            WORD_LENGTHS.forEach { n ->
                                val count = idx.ofLength(n).size
                                GameChoiceChip(
                                    label = "$n",
                                    sublabel = "$count palavras",
                                    selected = chosen == n,
                                    enabled = n in usable,
                                    onClick = { wordLength = n },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        AdaptiveButton(text = "Começar", icon = "▶", onClick = { startNewGame(chosen) })
                    }
                }
                AdaptiveCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
                    Row(Modifier.fillMaxWidth()) {
                        StatBox("Jogos", stats.played, emph, Modifier.weight(1f))
                        StatBox("Vitórias", stats.wins, emph, Modifier.weight(1f))
                        StatBox("Sequência", stats.streak, emph, Modifier.weight(1f))
                        StatBox("Recorde", stats.best, emph, Modifier.weight(1f))
                    }
                }
            }
        } else {
            // ----- Partida: grade (ocupa o espaço que sobra) + teclado/resultado (altura fixa) -----
            val len = current.key.length
            Box(Modifier.weight(1f).fillMaxWidth()) {
                BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    val gap = 5.dp
                    val tile = maxOf(
                        minOf((maxWidth - gap * (len - 1)) / len, (maxHeight - gap * (WORD_MAX_TRIES - 1)) / WORD_MAX_TRIES, 64.dp),
                        24.dp
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                        repeat(WORD_MAX_TRIES) { row ->
                            val guess = guesses.getOrNull(row)
                            val evaluated = if (guess != null) evaluateGuess(guess, answerKey) else null
                            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                                repeat(len) { col ->
                                    val letter: Char? = when {
                                        guess != null -> guess[col]
                                        row == guesses.size -> input.getOrNull(col)
                                        else -> null
                                    }
                                    WordTile(
                                        letter = letter,
                                        state = evaluated?.get(col),
                                        revealDelayMs = col * REVEAL_STEP_MS,
                                        current = guess == null && row == guesses.size && !finished,
                                        size = tile
                                    )
                                }
                            }
                        }
                    }
                }
                GameToast(toast, Modifier.align(Alignment.TopCenter).padding(top = 4.dp))
            }
            Box(Modifier.fillMaxWidth().height(GAME_KEYBOARD_HEIGHT), contentAlignment = Alignment.Center) {
                if (finished && !revealing) {
                    AdaptiveCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(10.dp)) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                if (won) "Você acertou em ${guesses.size} ${if (guesses.size == 1) "tentativa" else "tentativas"}!"
                                else "Não foi dessa vez. A palavra era:",
                                color = emph,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                current.display.uppercase(),
                                color = emph,
                                fontSize = 26.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 4.sp
                            )
                            if (current.storyTitle.isNotBlank()) {
                                Text(
                                    "Tirada de “${current.storyTitle}” · ${current.chapterTitle}",
                                    color = SecondaryText,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            AdaptiveButton(text = "Novo jogo", icon = "🔄", compact = true, onClick = { backToSetup() })
                        }
                    }
                } else {
                    GameKeyboard(
                        keyStates = keyStates,
                        onLetter = { onLetter(it) },
                        onDelete = { onDelete() },
                        onEnter = { onEnter() }
                    )
                }
            }
        }
    }

    // Fora da moldura: o diálogo usa as cores normais do tema, não o visual de madeira.
    if (showHelp) {
        AlertDialog(
            onDismissRequest = { showHelp = false },
            title = { Text("Como jogar") },
            text = {
                Text(
                    "Descubra a palavra secreta em $WORD_MAX_TRIES tentativas. Antes de cada jogo você escolhe de 4 a 7 " +
                        "letras, e a palavra é sorteada do texto de uma das histórias da sua biblioteca.\n\n" +
                        "🟩 Verde: a letra está na palavra e no lugar certo.\n" +
                        "🟨 Amarelo: a letra está na palavra, mas em outro lugar.\n" +
                        "⬛ Escuro: a letra não está na palavra.\n\n" +
                        "Acentos e cedilha são ignorados. Qualquer combinação de letras vale como tentativa (não há " +
                        "dicionário) e nomes próprios não são sorteados. Sua partida fica salva se você sair.",
                    color = SecondaryText,
                    fontSize = 14.sp,
                    lineHeight = 21.sp
                )
            },
            confirmButton = { TextButton(onClick = { showHelp = false }) { Text("Entendi", color = Accent) } },
            containerColor = CardColor,
            titleContentColor = PrimaryText,
            textContentColor = SecondaryText
        )
    }
}

@Composable
internal fun StatBox(label: String, value: Int, color: Color, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("$value", color = color, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(label, color = SecondaryText, fontSize = 11.sp)
    }
}

/** Uma letra da grade. Quando [state] aparece, a peça vira (rotação) e mostra a cor do resultado. */
@Composable
private fun WordTile(letter: Char?, state: LetterState?, revealDelayMs: Int, current: Boolean, size: Dp) {
    val shelf = shelfViewState.value
    val density = LocalDensity.current.density
    var shown by remember { mutableStateOf(state) }
    val flip = remember { Animatable(0f) }
    LaunchedEffect(state) {
        if (state != null && shown == null) {
            delay(revealDelayMs.toLong())
            flip.animateTo(90f, tween(170))
            shown = state
            flip.animateTo(0f, tween(170))
        } else {
            flip.snapTo(0f)
            shown = state
        }
    }
    val shape = RoundedCornerShape(8.dp)
    val borderColor = when {
        shown != null -> Color.Black.copy(alpha = 0.35f)
        current && letter != null -> if (shelf) PlaqueInk else Accent
        current -> if (shelf) Color(0xFF6B4423) else SecondaryText.copy(alpha = 0.7f)
        else -> if (shelf) Color(0xFF6B4423).copy(alpha = 0.7f) else SecondaryText.copy(alpha = 0.35f)
    }
    Box(
        modifier = Modifier
            .size(size)
            .graphicsLayer {
                rotationX = flip.value
                cameraDistance = 12f * density
            }
            .shadow(if (letter != null || shown != null) 4.dp else 2.dp, shape)
            .clip(shape)
            .border(if (current && letter != null) 2.dp else 1.dp, borderColor, shape),
        contentAlignment = Alignment.Center
    ) {
        WordCellBackground(shown, shelf, seed = (letter?.code ?: 7) * 31 + revealDelayMs)
        androidx.compose.material3.Text(
            letter?.uppercaseChar()?.toString().orEmpty(),
            color = cellInk(shown, shelf),
            fontFamily = StenaFamily,
            fontWeight = FontWeight.Bold,
            fontSize = (size.value * 0.5f).sp,
            style = TextStyle(shadow = if (shown != null) Shadow(Color.Black.copy(alpha = 0.6f), Offset(0f, 2f), 3f) else Shadow(Color.White.copy(alpha = if (shelf) 0.5f else 0f), Offset(0f, 1.5f), 1.5f))
        )
    }
}
