package gui.pgcr.storyteller

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject

// ---------------------------------------------------------------------------
// Jogo da Forca: a palavra secreta é sorteada do texto das histórias da biblioteca (como nos outros
// passatempos). Cada letra errada desenha uma parte do boneco; com 6 erros ele está completo e o jogo acaba.
// A partida em andamento e as estatísticas ficam salvas num arquivo de preferências próprio.
// ---------------------------------------------------------------------------

internal const val HANGMAN_MAX_ERRORS = 6

private const val HANGMAN_PREFS = "lyron_hangman"

private class HangmanLevel(val label: String, val minLen: Int, val maxLen: Int)

private val HANGMAN_LEVELS = listOf(
    HangmanLevel("Curtas", 4, 5),
    HangmanLevel("Médias", 6, 7),
    HangmanLevel("Longas", 8, 10)
)

internal data class HangmanStats(val played: Int = 0, val wins: Int = 0, val streak: Int = 0, val best: Int = 0)

private fun loadHangmanStats(context: Context): HangmanStats {
    val p = context.getSharedPreferences(HANGMAN_PREFS, Context.MODE_PRIVATE)
    return HangmanStats(p.getInt("played", 0), p.getInt("wins", 0), p.getInt("streak", 0), p.getInt("best", 0))
}

/** Soma uma partida terminada às estatísticas e devolve o novo total. */
private fun recordHangmanResult(context: Context, won: Boolean): HangmanStats {
    val old = loadHangmanStats(context)
    val streak = if (won) old.streak + 1 else 0
    val updated = HangmanStats(
        played = old.played + 1,
        wins = old.wins + if (won) 1 else 0,
        streak = streak,
        best = maxOf(old.best, streak)
    )
    context.getSharedPreferences(HANGMAN_PREFS, Context.MODE_PRIVATE).edit()
        .putInt("played", updated.played)
        .putInt("wins", updated.wins)
        .putInt("streak", updated.streak)
        .putInt("best", updated.best)
        .apply()
    return updated
}

private fun loadHangmanLevel(context: Context): Int =
    context.getSharedPreferences(HANGMAN_PREFS, Context.MODE_PRIVATE).getInt("level", 1).coerceIn(0, HANGMAN_LEVELS.size - 1)

private fun saveHangmanLevel(context: Context, level: Int) {
    context.getSharedPreferences(HANGMAN_PREFS, Context.MODE_PRIVATE).edit().putInt("level", level).apply()
}

private class HangmanSave(val word: GameWord, val guessed: List<Char>, val hint: Boolean)

private fun loadHangman(context: Context): HangmanSave? {
    val raw = context.getSharedPreferences(HANGMAN_PREFS, Context.MODE_PRIVATE).getString("current", null) ?: return null
    return runCatching {
        val o = JSONObject(raw)
        val key = o.getString("key")
        if (key.length !in INDEX_MIN_LEN..INDEX_MAX_LEN || !key.all { it in 'a'..'z' }) return null
        val guessed = o.optString("guessed", "").filter { it in 'a'..'z' }.toList().distinct()
        HangmanSave(
            GameWord(key, o.optString("display", key), o.optString("story", ""), o.optString("chapter", ""), o.optString("clue", "")),
            guessed,
            o.optBoolean("hint", false)
        )
    }.getOrNull()
}

private fun saveHangman(context: Context, save: HangmanSave?) {
    val edit = context.getSharedPreferences(HANGMAN_PREFS, Context.MODE_PRIVATE).edit()
    if (save == null) {
        edit.remove("current")
    } else {
        val o = JSONObject()
            .put("key", save.word.key)
            .put("display", save.word.display)
            .put("story", save.word.storyTitle)
            .put("chapter", save.word.chapterTitle)
            .put("clue", save.word.clue)
            .put("guessed", save.guessed.joinToString(""))
            .put("hint", save.hint)
        edit.putString("current", o.toString())
    }
    edit.apply()
}

@Composable
internal fun HangmanScreen(stories: List<Story>, onBack: () -> Unit) {
    val context = LocalContext.current
    var index by remember { mutableStateOf<WordIndex?>(null) }
    var levelIndex by remember { mutableStateOf(loadHangmanLevel(context)) }
    var word by remember { mutableStateOf<GameWord?>(null) }
    var guessed by remember { mutableStateOf<List<Char>>(emptyList()) }
    var hintShown by remember { mutableStateOf(false) }
    var stats by remember { mutableStateOf(loadHangmanStats(context)) }
    var toast by remember { mutableStateOf<String?>(null) }
    var toastTick by remember { mutableStateOf(0) }
    var showHelp by remember { mutableStateOf(false) }

    fun say(message: String) {
        toast = message
        toastTick++
    }

    fun startNewGame(level: Int) {
        val lv = HANGMAN_LEVELS[level]
        val pool = index?.inRange(lv.minLen, lv.maxLen).orEmpty()
        if (pool.isEmpty()) return
        val next = pool.filter { it.key != word?.key }.ifEmpty { pool }.random()
        levelIndex = level
        saveHangmanLevel(context, level)
        word = next
        guessed = emptyList()
        hintShown = false
        saveHangman(context, HangmanSave(next, emptyList(), false))
    }

    fun backToSetup() {
        word = null
        guessed = emptyList()
        hintShown = false
        saveHangman(context, null)
    }

    LaunchedEffect(Unit) {
        // Primeiro a partida que ficou pela metade (se houver); só depois as palavras da biblioteca.
        val saved = withContext(Dispatchers.Default) { loadHangman(context) }
        if (saved != null) {
            val errors = saved.guessed.count { it !in saved.word.key }
            val complete = saved.word.key.all { it in saved.guessed }
            if (!complete && errors < HANGMAN_MAX_ERRORS) {
                word = saved.word
                guessed = saved.guessed
                hintShown = saved.hint
            }
        }
        index = withContext(Dispatchers.Default) { buildWordIndex(stories) }
    }
    LaunchedEffect(toastTick) {
        if (toast != null) {
            delay(1700)
            toast = null
        }
    }

    val answerKey = word?.key.orEmpty()
    val errors = guessed.count { it !in answerKey }
    val won = answerKey.isNotEmpty() && answerKey.all { it in guessed }
    val lost = answerKey.isNotEmpty() && !won && errors >= HANGMAN_MAX_ERRORS
    val finished = won || lost

    fun onLetter(c: Char) {
        val current = word ?: return
        if (finished) return
        if (c in guessed) {
            say("Você já tentou ${c.uppercaseChar()}")
            return
        }
        val updated = guessed + c
        guessed = updated
        saveHangman(context, HangmanSave(current, updated, hintShown))
        val nowWon = current.key.all { it in updated }
        val nowErrors = updated.count { it !in current.key }
        if (nowWon || nowErrors >= HANGMAN_MAX_ERRORS) stats = recordHangmanResult(context, nowWon)
    }

    fun showHint() {
        val current = word ?: return
        if (finished) return
        hintShown = true
        saveHangman(context, HangmanSave(current, guessed, true))
    }

    // Cor de cada tecla: verde se a letra está na palavra, escura se não está.
    val keyStates: Map<Char, LetterState> = remember(guessed, answerKey) {
        val map = HashMap<Char, LetterState>()
        for (c in guessed) map[c] = if (c in answerKey) LetterState.CORRECT else LetterState.ABSENT
        map
    }

    val emph = emphasisColor()
    GameFrame(
        title = "Jogo da Forca",
        onBack = onBack,
        actions = {
            if (word != null) GameHeaderAction("Novo") { backToSetup() }
            GameHeaderAction("?") { showHelp = true }
        }
    ) {
        val idx = index
        val current = word
        if (current != null) {
            // ----- Partida: boneco + palavra (ocupam o espaço que sobra) e teclado/resultado (altura fixa) -----
            val len = current.key.length
            // Grafia com acento para mostrar; se por algum motivo não bater com a chave, usa a chave.
            val letters = if (current.display.length == len) current.display.lowercase() else current.key
            Box(Modifier.weight(1f).fillMaxWidth()) {
                BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    val gap = 6.dp
                    val slot = minOf((maxWidth - gap * (len - 1)) / len, 36.dp).coerceAtLeast(18.dp)
                    // Altura do boneco = o que sobra depois de reservar o texto de erros, a palavra e a dica.
                    val reserved = 22.dp + slot * 1.5f + 64.dp + 10.dp * 4 + 36.dp
                    val drawingHeight = (maxHeight - reserved).coerceIn(70.dp, 240.dp)
                    val ink = if (shelfViewState.value) PlaqueInk else PrimaryText
                    AdaptiveCard(Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            HangmanDrawing(errors, lost, ink, Modifier.fillMaxWidth().height(drawingHeight))
                            val wrongLetters = guessed.filter { it !in current.key }
                            Text(
                                "Erros: $errors/$HANGMAN_MAX_ERRORS" +
                                    if (wrongLetters.isEmpty()) "" else "  ·  " + wrongLetters.joinToString(" ") { it.uppercaseChar().toString() },
                                color = if (lost) Color(0xFFE53935) else SecondaryText,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                                for (i in 0 until len) {
                                    val revealed = current.key[i] in guessed
                                    HangmanSlot(
                                        letter = if (revealed || lost) letters[i] else null,
                                        missed = lost && !revealed,
                                        width = slot,
                                        ink = ink
                                    )
                                }
                            }
                            // Dica: a frase da história com a palavra apagada (ou o título, se não houver frase).
                            Box(Modifier.fillMaxWidth().heightIn(min = 44.dp), contentAlignment = Alignment.Center) {
                                if (hintShown) {
                                    Text(
                                        "💡 " + current.clue.ifBlank {
                                            if (current.storyTitle.isNotBlank()) "Tirada de “${current.storyTitle}”" else "Sem dica para esta palavra."
                                        },
                                        color = SecondaryText,
                                        fontSize = 12.sp,
                                        lineHeight = 17.sp,
                                        textAlign = TextAlign.Center,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                } else if (!finished) {
                                    AdaptiveButton(text = "Mostrar dica", icon = "💡", compact = true, onClick = { showHint() })
                                }
                            }
                        }
                    }
                }
                GameToast(toast, Modifier.align(Alignment.TopCenter).padding(top = 4.dp))
            }
            Box(Modifier.fillMaxWidth().height(GAME_KEYBOARD_HEIGHT), contentAlignment = Alignment.Center) {
                if (finished) {
                    AdaptiveCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(10.dp)) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                when {
                                    won && errors == 0 -> "Sem nenhum erro! 🎉"
                                    won -> "Você acertou com $errors ${if (errors == 1) "erro" else "erros"}!"
                                    else -> "Enforcado! A palavra era:"
                                },
                                color = emph,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                letters.uppercase(),
                                color = emph,
                                fontSize = 24.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 4.sp,
                                maxLines = 1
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
                        onDelete = {},
                        onEnter = null
                    )
                }
            }
        } else if (idx == null) {
            Text("Procurando palavras nas suas histórias…", color = SecondaryText, fontSize = 14.sp)
        } else {
            // ----- Escolha do tamanho antes de começar -----
            val counts = remember(idx) { HANGMAN_LEVELS.map { idx.inRange(it.minLen, it.maxLen).size } }
            val usable = HANGMAN_LEVELS.indices.filter { counts[it] >= WORD_POOL_MIN }
            val chosen = if (levelIndex in usable) levelIndex else usable.firstOrNull() ?: levelIndex
            Column(
                modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (usable.isEmpty()) {
                    GameNotice(
                        "Faltam palavras na biblioteca",
                        "A forca sorteia palavras de 4 a 10 letras do texto das histórias da sua biblioteca (escritas por você, " +
                            "baixadas ou favoritas) e precisa de pelo menos $WORD_POOL_MIN palavras de um mesmo nível. " +
                            "Escreva ou baixe mais histórias e volte aqui."
                    )
                } else {
                    AdaptiveCard(Modifier.fillMaxWidth()) {
                        Text("Tamanho da palavra", color = emph, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Escolha o tamanho da palavra secreta. Ela é sorteada do texto de uma das suas histórias.",
                            color = SecondaryText,
                            fontSize = 13.sp,
                            lineHeight = 19.sp
                        )
                        Spacer(Modifier.height(14.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            HANGMAN_LEVELS.forEachIndexed { i, lv ->
                                GameChoiceChip(
                                    label = lv.label,
                                    sublabel = "${lv.minLen}–${lv.maxLen} letras",
                                    selected = chosen == i,
                                    enabled = i in usable,
                                    onClick = { levelIndex = i },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text("${counts[chosen]} palavras disponíveis neste tamanho.", color = SecondaryText, fontSize = 12.sp)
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
        }
    }

    // Fora da moldura: o diálogo usa as cores normais do tema, não o visual de madeira.
    if (showHelp) {
        AlertDialog(
            onDismissRequest = { showHelp = false },
            title = { Text("Como jogar") },
            text = {
                Text(
                    "Descubra a palavra secreta tocando nas letras do teclado. Cada letra certa aparece no lugar dela; " +
                        "cada letra errada desenha uma parte do boneco. Com $HANGMAN_MAX_ERRORS erros o boneco fica " +
                        "completo e você perde.\n\n" +
                        "A palavra é sorteada do texto de uma das histórias da sua biblioteca (nomes próprios não entram). " +
                        "O botão de dica mostra a frase da história em que ela aparece, com a palavra apagada.\n\n" +
                        "Acentos e cedilha são ignorados: toque em A para achar tanto A quanto Á. " +
                        "Sua partida fica salva se você sair.",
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

/** Uma casa da palavra: a letra (ou espaço vazio) sobre um traço. Quando o jogador perde, as que faltavam ficam vermelhas. */
@Composable
private fun HangmanSlot(letter: Char?, missed: Boolean, width: Dp, ink: Color) {
    val color = if (missed) Color(0xFFE53935) else ink
    Column(Modifier.width(width), horizontalAlignment = Alignment.CenterHorizontally) {
        androidx.compose.material3.Text(
            letter?.uppercaseChar()?.toString() ?: " ",
            color = color,
            fontFamily = StenaFamily,
            fontWeight = FontWeight.Bold,
            fontSize = (width.value * 0.8f).sp,
            maxLines = 1
        )
        Box(Modifier.fillMaxWidth().height(3.dp).background(color.copy(alpha = 0.85f)))
    }
}

/** Forca desenhada num Canvas: a estrutura sempre aparece e o boneco ganha uma parte por erro (cabeça, tronco, 2 braços, 2 pernas). */
@Composable
private fun HangmanDrawing(errors: Int, lost: Boolean, ink: Color, modifier: Modifier = Modifier) {
    val bodyColor = if (lost) Color(0xFFE53935) else ink
    Canvas(modifier) {
        // Desenho pensado numa área de 200×240, escalada para caber e centralizada.
        val s = minOf(size.width / 200f, size.height / 240f)
        val ox = (size.width - 200f * s) / 2f
        val oy = (size.height - 240f * s) / 2f
        val thick = 6f * s

        fun pt(x: Float, y: Float) = Offset(ox + x * s, oy + y * s)
        fun line(ax: Float, ay: Float, bx: Float, ey: Float, color: Color, width: Float = thick) {
            drawLine(color, pt(ax, ay), pt(bx, ey), strokeWidth = width, cap = StrokeCap.Round)
        }

        // Forca: base, poste, trave, escora e corda.
        line(20f, 230f, 120f, 230f, ink)
        line(50f, 230f, 50f, 20f, ink)
        line(50f, 20f, 140f, 20f, ink)
        line(50f, 55f, 85f, 20f, ink)
        line(140f, 20f, 140f, 50f, ink)

        // Boneco: uma parte por erro.
        if (errors >= 1) drawCircle(bodyColor, radius = 20f * s, center = pt(140f, 70f), style = Stroke(width = thick))
        if (errors >= 2) line(140f, 90f, 140f, 150f, bodyColor)
        if (errors >= 3) line(140f, 105f, 115f, 135f, bodyColor)
        if (errors >= 4) line(140f, 105f, 165f, 135f, bodyColor)
        if (errors >= 5) line(140f, 150f, 120f, 190f, bodyColor)
        if (errors >= 6) line(140f, 150f, 160f, 190f, bodyColor)

        // Olhos de X quando perde.
        if (lost) {
            val eye = 3f * s
            line(131f, 62f, 138f, 69f, bodyColor, eye)
            line(138f, 62f, 131f, 69f, bodyColor, eye)
            line(142f, 62f, 149f, 69f, bodyColor, eye)
            line(149f, 62f, 142f, 69f, bodyColor, eye)
        }
    }
}
