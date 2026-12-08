package gui.pgcr.storyteller

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.NumberFormat
import java.util.Locale

// ---------------------------------------------------------------------------
// Estatísticas detalhadas do texto (menu ⋯ do editor de capítulo e do editor de .txt)
// ---------------------------------------------------------------------------

internal data class TextStats(
    val characters: Int,
    val words: Int,
    val letters: Int,
    val digits: Int,
    val spaces: Int,
    val others: Int,
    val paragraphs: Int,
    val sentences: Int
) {
    /** Caracteres sem contar espaços, tabs e quebras de linha. */
    val withoutSpaces: Int get() = characters - spaces

    /** Tempo de leitura aproximado (200 palavras por minuto), em minutos. */
    val readingMinutes: Int get() = if (words == 0) 0 else maxOf(1, (words + 199) / 200)
}

/** Uma passada só pelo texto. Conta por "code point", então emoji vale 1 caractere (e cai em "Outros símbolos"). */
internal fun computeTextStats(text: String): TextStats {
    var characters = 0
    var letters = 0
    var digits = 0
    var spaces = 0
    var others = 0
    var i = 0
    while (i < text.length) {
        val cp = text.codePointAt(i)
        i += Character.charCount(cp)
        characters++
        when {
            Character.isLetter(cp) -> letters++
            Character.isDigit(cp) -> digits++
            Character.isWhitespace(cp) || Character.isSpaceChar(cp) -> spaces++
            else -> others++
        }
    }

    // Parágrafos: linhas que têm algum texto.
    var paragraphs = 0
    var lineHasText = false
    for (ch in text) {
        if (ch == '\n') {
            if (lineHasText) paragraphs++
            lineHasText = false
        } else if (!ch.isWhitespace()) {
            lineHasText = true
        }
    }
    if (lineHasText) paragraphs++

    // Frases (aproximado): cada ., !, ? ou … depois de alguma palavra encerra uma frase; ponto entre dígitos (3.14) não conta.
    var sentences = 0
    var pendingWord = false
    for (index in text.indices) {
        val ch = text[index]
        if (ch.isLetterOrDigit()) {
            pendingWord = true
        } else if (pendingWord && (ch == '!' || ch == '?' || ch == '…' || ch == '.')) {
            val decimalDot = ch == '.' &&
                index > 0 && text[index - 1].isDigit() &&
                index + 1 < text.length && text[index + 1].isDigit()
            if (!decimalDot) {
                sentences++
                pendingWord = false
            }
        }
    }
    if (pendingWord) sentences++

    return TextStats(
        characters = characters,
        words = countWords(text),
        letters = letters,
        digits = digits,
        spaces = spaces,
        others = others,
        paragraphs = paragraphs,
        sentences = sentences
    )
}

/**
 * Quatro cores distintas derivadas da cor de destaque do tema: a própria cor e as outras três a 90° de
 * distância no círculo de matizes (com saturação/brilho ajustados para aparecerem bem sobre o fundo do tema).
 */
private fun themedSliceColors(): List<Color> {
    val accent = Accent
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(accent.toArgb(), hsv)
    val dark = appThemeState.value.isDark
    val saturation = hsv[1].coerceIn(0.45f, 0.85f)
    val value = if (dark) hsv[2].coerceIn(0.75f, 1f) else hsv[2].coerceIn(0.5f, 0.8f)
    fun shifted(degrees: Float): Color =
        Color(android.graphics.Color.HSVToColor(floatArrayOf((hsv[0] + degrees) % 360f, saturation, value)))
    val first = if (hsv[1] >= 0.35f) accent else shifted(0f)
    return listOf(first, shifted(180f), shifted(90f), shifted(270f))
}

private data class StatSlice(val label: String, val value: Int, val color: Color)

@Composable
private fun StatCell(value: String, label: String, modifier: Modifier = Modifier, big: Boolean = true) {
    Column(modifier = modifier) {
        Text(
            value,
            color = Accent,
            fontSize = if (big) 34.sp else 24.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
        Text(label, color = SecondaryText, fontSize = if (big) 13.sp else 12.sp)
    }
}

/** Grade de números com [perRow] células por linha (a última linha é completada com espaços vazios). */
@Composable
private fun StatGrid(cells: List<Pair<String, String>>, big: Boolean = true, perRow: Int = 3) {
    Column(verticalArrangement = Arrangement.spacedBy(if (big) 18.dp else 12.dp)) {
        cells.chunked(perRow).forEach { rowCells ->
            Row(modifier = Modifier.fillMaxWidth()) {
                rowCells.forEach { (value, label) ->
                    StatCell(value, label, modifier = Modifier.weight(1f), big = big)
                }
                repeat(perRow - rowCells.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TextStatsSheet(text: String, onDismiss: () -> Unit) {
    val stats = remember(text) { computeTextStats(text) }
    val numbers = remember { NumberFormat.getInstance(Locale("pt", "BR")) }
    fun n(value: Int): String = numbers.format(value)
    val colors = themedSliceColors()
    val slices = listOf(
        StatSlice("Letras", stats.letters, colors[0]),
        StatSlice("Dígitos", stats.digits, colors[1]),
        StatSlice("Espaços", stats.spaces, colors[2]),
        StatSlice("Outros símbolos", stats.others, colors[3])
    )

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
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Text("Estatísticas", color = Accent, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)

            StatGrid(
                listOf(
                    n(stats.characters) to "Caracteres",
                    n(stats.words) to "Palavras",
                    n(stats.letters) to "Letras",
                    n(stats.digits) to "Dígitos",
                    n(stats.spaces) to "Espaços",
                    n(stats.others) to "Outros símbolos"
                )
            )

            StatGrid(
                listOf(
                    n(stats.withoutSpaces) to "Sem espaços",
                    n(stats.paragraphs) to "Parágrafos",
                    n(stats.sentences) to "Frases",
                    (if (stats.words == 0) "0 min" else "~${stats.readingMinutes} min") to "Leitura"
                ),
                big = false,
                perRow = 2
            )

            Text("Visualizações", color = Accent, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                val track = SecondaryText.copy(alpha = 0.25f)
                Canvas(modifier = Modifier.size(150.dp)) {
                    val total = slices.sumOf { it.value }
                    if (total <= 0) {
                        drawCircle(color = track)
                    } else {
                        var start = -90f
                        slices.forEach { slice ->
                            if (slice.value > 0) {
                                val sweep = 360f * slice.value / total
                                drawArc(color = slice.color, startAngle = start, sweepAngle = sweep, useCenter = true)
                                start += sweep
                            }
                        }
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    slices.forEach { slice ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(18.dp).clip(CircleShape).background(slice.color))
                            Spacer(Modifier.size(10.dp))
                            Column {
                                Text(slice.label, color = PrimaryText, fontSize = 15.sp)
                                val percent = if (stats.characters == 0) 0.0 else 100.0 * slice.value / stats.characters
                                Text(
                                    "%.1f%%".format(Locale("pt", "BR"), percent),
                                    color = SecondaryText,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}
