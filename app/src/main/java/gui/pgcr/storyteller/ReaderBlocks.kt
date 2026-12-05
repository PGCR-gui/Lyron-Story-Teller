package gui.pgcr.storyteller

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text // texto original: o leitor fica sem contorno
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Blocos do leitor.
 *
 * Citação = parágrafo inteiro entre « e » (é o que o botão "Citação" do editor insere: « texto »).
 * No leitor ela aparece numa caixa opaca com duas aspas grandes (os « » somem do texto exibido).
 * O resto do capítulo é texto normal, em blocos separados só pelas citações.
 */

internal const val QUOTE_PAD_H_DP = 22f
internal const val QUOTE_PAD_V_DP = 26f
internal const val QUOTE_MARK_SP = 40f

/** Um pedaço do capítulo mostrado na tela. [bodyStart] é a posição de [text] no corpo do capítulo. */
internal data class ReaderBlock(val text: String, val bodyStart: Int, val isQuote: Boolean)

/** Uma página do modo paginado: blocos de texto e, quando necessário, imagens em páginas próprias. */
internal data class ReaderPage(
    val blocks: List<ReaderBlock>,
    val images: List<ChapterImage> = emptyList()
) {
    val plain: String get() = blocks.joinToString("\n") { it.text }
}

internal val EMPTY_READER_PAGE = ReaderPage(listOf(ReaderBlock("", 0, false)))

/** Parágrafo (linha) do corpo. Para citações, [innerStart, innerEnd) é o texto sem « ». */
internal data class ParagraphInfo(val start: Int, val end: Int, val isQuote: Boolean, val innerStart: Int, val innerEnd: Int)

internal fun parseParagraphs(body: String): List<ParagraphInfo> {
    val out = ArrayList<ParagraphInfo>()
    var i = 0
    while (i <= body.length) {
        val nl = body.indexOf('\n', i).let { if (it < 0) body.length else it }
        val raw = body.substring(i, nl)
        val trimmed = raw.trim()
        var isQuote = false
        var innerStart = 0
        var innerEnd = 0
        if (trimmed.length >= 3 && trimmed.first() == '«' && trimmed.last() == '»') {
            val inner = trimmed.substring(1, trimmed.length - 1).trim()
            if (inner.isNotEmpty()) {
                val offsetInRaw = raw.indexOf(inner)
                if (offsetInRaw >= 0) {
                    isQuote = true
                    innerStart = i + offsetInRaw
                    innerEnd = innerStart + inner.length
                }
            }
        }
        out.add(ParagraphInfo(i, nl, isQuote, innerStart, innerEnd))
        if (nl >= body.length) break
        i = nl + 1
    }
    return out
}

/** Largura (dp) da faixa à direita do texto onde aparece o símbolo de "trecho comentado". Cabe dentro da margem. */
internal fun readerGutterDp(pageMarginDp: Float): Float = minOf(12f, pageMarginDp)

internal fun quoteBoxColor(theme: ReaderThemeColors): Color = lerp(theme.surface, theme.accent, 0.16f)

internal fun quoteTextStyle(base: TextStyle): TextStyle = base.copy(fontStyle = FontStyle.Italic)

/**
 * Paginação do modo livro com citações: cada parágrafo é medido separadamente; citações (caixa com margens
 * internas) nunca são cortadas no meio, e a altura extra da caixa entra na conta da página.
 */
internal fun paginateReaderBlocks(
    body: String,
    textMeasurer: TextMeasurer,
    style: TextStyle,
    maxWidthPx: Int,
    maxHeightPx: Int,
    quoteHorizontalPx: Float,
    quoteVerticalPx: Float
): List<ReaderPage> {
    if (body.isBlank()) return listOf(EMPTY_READER_PAGE)
    val available = (maxHeightPx - 8).toFloat()
    val blankLineHeight = textMeasurer.measure(
        text = AnnotatedString("A"), style = style, constraints = Constraints(maxWidth = maxWidthPx)
    ).size.height.toFloat()
    val pages = ArrayList<ReaderPage>()
    var current = ArrayList<ReaderBlock>()
    var used = 0f
    fun flush() {
        if (current.isNotEmpty()) pages.add(ReaderPage(current.toList()))
        current = ArrayList()
        used = 0f
    }
    for (p in parseParagraphs(body)) {
        if (p.isQuote) {
            val inner = body.substring(p.innerStart, p.innerEnd)
            val innerWidth = (maxWidthPx - quoteHorizontalPx).toInt().coerceAtLeast(80)
            val layout = textMeasurer.measure(
                text = AnnotatedString(inner), style = quoteTextStyle(style), constraints = Constraints(maxWidth = innerWidth)
            )
            val height = layout.size.height + quoteVerticalPx
            if (used + height > available && current.isNotEmpty()) flush()
            current.add(ReaderBlock(inner, p.innerStart, true))
            used += height
            continue
        }
        val text = body.substring(p.start, p.end)
        if (text.isEmpty()) {
            // Linha em branco: ocupa uma linha, mas nunca abre uma página.
            if (current.isEmpty()) continue
            if (used + blankLineHeight > available) flush() else {
                current.add(ReaderBlock("", p.start, false))
                used += blankLineHeight
            }
            continue
        }
        val layout = textMeasurer.measure(
            text = AnnotatedString(text), style = style, constraints = Constraints(maxWidth = maxWidthPx)
        )
        var line = 0
        while (line < layout.lineCount) {
            val top = layout.getLineTop(line)
            var last = line - 1
            var probe = line
            while (probe < layout.lineCount && used + (layout.getLineBottom(probe) - top) <= available) {
                last = probe
                probe++
            }
            if (last < line) {
                if (current.isEmpty()) last = line else { flush(); continue }
            }
            val s = layout.getLineStart(line)
            val e = layout.getLineEnd(last, visibleEnd = true).coerceIn(s, text.length)
            current.add(ReaderBlock(text.substring(s, e).trimEnd(), p.start + s, false))
            used += layout.getLineBottom(last) - top
            line = last + 1
            if (line < layout.lineCount) flush()
        }
    }
    flush()
    return pages.ifEmpty { listOf(EMPTY_READER_PAGE) }
}

// ---------------------------------------------------------------------------
// Escolha de trecho (segurar sobre uma palavra/frase/parágrafo)
// ---------------------------------------------------------------------------

internal enum class ExcerptSize(val label: String) {
    WORD("Palavra"), SENTENCE("Frase"), PARAGRAPH("Parágrafo")
}

private fun isWordChar(c: Char) = c.isLetterOrDigit() || c == '\'' || c == '’' || c == '-'

/** Intervalo [início, fim) do trecho em volta de [offset] no corpo do capítulo. Máximo de 400 caracteres. */
internal fun excerptRange(body: String, offset: Int, size: ExcerptSize): Pair<Int, Int> {
    if (body.isEmpty()) return 0 to 0
    val at = offset.coerceIn(0, body.length - 1)
    var s: Int
    var e: Int
    when (size) {
        ExcerptSize.WORD -> {
            var pos = at
            if (!isWordChar(body[pos]) && pos > 0 && isWordChar(body[pos - 1])) pos -= 1
            s = pos
            e = pos
            if (isWordChar(body[pos])) {
                while (s > 0 && isWordChar(body[s - 1])) s--
                while (e < body.length - 1 && isWordChar(body[e + 1])) e++
            }
            e += 1
        }
        ExcerptSize.SENTENCE -> {
            fun isEnd(c: Char) = c == '.' || c == '!' || c == '?' || c == '…' || c == '\n'
            s = at
            while (s > 0 && !isEnd(body[s - 1])) s--
            e = at
            while (e < body.length && !isEnd(body[e])) e++
            if (e < body.length && body[e] != '\n') {
                e++
                while (e < body.length && (body[e] == '.' || body[e] == '!' || body[e] == '?' || body[e] == '”' || body[e] == '"' || body[e] == '»')) e++
            }
        }
        ExcerptSize.PARAGRAPH -> {
            val (ls, le) = lineBounds(body, at, at)
            s = ls
            e = le
        }
    }
    while (s < e && body[s].isWhitespace()) s++
    while (e > s && body[e - 1].isWhitespace()) e--
    if (e <= s) return at to (at + 1).coerceAtMost(body.length)
    if (e - s > 400) e = s + 400
    return s to e
}

// ---------------------------------------------------------------------------
// Mapa de toques do modo paginado (a camada de toques fica por cima da página)
// ---------------------------------------------------------------------------

internal class PageHitMap {
    class Entry(val block: ReaderBlock) {
        var rootLeft = 0f
        var rootTop = 0f
        var height = 0f
        var layout: TextLayoutResult? = null
    }

    val entries = HashMap<Int, Entry>()

    /** Posição (no corpo do capítulo) do ponto tocado, ou null se não tocou perto de texto. */
    fun bodyOffsetAt(rootX: Float, rootY: Float, maxDistancePx: Float): Int? {
        var best: Entry? = null
        var bestDistance = Float.MAX_VALUE
        entries.values.forEach { e ->
            if (e.layout == null) return@forEach
            val d = when {
                rootY < e.rootTop -> e.rootTop - rootY
                rootY > e.rootTop + e.height -> rootY - (e.rootTop + e.height)
                else -> 0f
            }
            if (d < bestDistance) { bestDistance = d; best = e }
        }
        val entry = best ?: return null
        if (bestDistance > maxDistancePx) return null
        val layout = entry.layout ?: return null
        val local = Offset(rootX - entry.rootLeft, (rootY - entry.rootTop).coerceIn(0f, (entry.height - 1f).coerceAtLeast(0f)))
        val inBlock = layout.getOffsetForPosition(local).coerceIn(0, entry.block.text.length)
        return entry.block.bodyStart + inBlock
    }

    /** Trecho comentado cujo símbolo está perto do ponto tocado (y), se houver. */
    fun markAt(rootY: Float, marks: List<ExcerptMark>, tolerancePx: Float): ExcerptMark? {
        entries.values.forEach { e ->
            val layout = e.layout ?: return@forEach
            marks.forEach { m ->
                val rel = m.start - e.block.bodyStart
                if (rel >= 0 && rel < e.block.text.length.coerceAtLeast(1)) {
                    val line = layout.getLineForOffset(rel.coerceIn(0, e.block.text.length))
                    val center = e.rootTop + (layout.getLineTop(line) + layout.getLineBottom(line)) / 2f
                    if (kotlin.math.abs(center - rootY) <= tolerancePx) return m
                }
            }
        }
        return null
    }
}

// ---------------------------------------------------------------------------
// Peças visuais
// ---------------------------------------------------------------------------

/** Símbolo de "este trecho tem comentários": um balão de fala pequeno. */
@Composable
internal fun CommentMarkIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        drawRoundRect(color = color, size = Size(w, h * 0.76f), cornerRadius = CornerRadius(w * 0.28f, w * 0.28f))
        val tail = Path().apply {
            moveTo(w * 0.18f, h * 0.62f)
            lineTo(w * 0.18f, h)
            lineTo(w * 0.5f, h * 0.72f)
            close()
        }
        drawPath(tail, color)
    }
}

@Composable
private fun MarkGutter(
    layout: TextLayoutResult?,
    textLength: Int,
    bodyStart: Int,
    marks: List<ExcerptMark>,
    gutterDp: Float,
    color: Color,
    onMarkClick: (ExcerptMark) -> Unit
) {
    val density = LocalDensity.current
    Box(Modifier.width(gutterDp.dp).fillMaxHeight()) {
        val l = layout ?: return@Box
        marks.forEach { m ->
            val rel = m.start - bodyStart
            if (rel >= 0 && rel < textLength.coerceAtLeast(1)) {
                val line = l.getLineForOffset(rel.coerceIn(0, textLength))
                val y = with(density) { l.getLineTop(line).toDp() }
                Box(
                    Modifier.offset(y = y).size(gutterDp.dp, 26.dp).clickable { onMarkClick(m) },
                    contentAlignment = Alignment.TopCenter
                ) {
                    CommentMarkIcon(color, Modifier.padding(top = 4.dp).size((gutterDp - 1f).coerceAtLeast(7f).dp))
                }
            }
        }
    }
}

/** Texto normal (um pedaço do capítulo), com símbolo de comentários à direita e toque longo para escolher trecho. */
@Composable
internal fun ReaderTextChunk(
    text: AnnotatedString,
    bodyStart: Int,
    marks: List<ExcerptMark>,
    theme: ReaderThemeColors,
    fontSize: Float,
    lineHeightMult: Float,
    fontFamily: FontFamily,
    pageMarginDp: Float,
    showGutter: Boolean,
    onLongPressOffset: ((Int) -> Unit)?,
    onMarkClick: (ExcerptMark) -> Unit,
    hitEntry: PageHitMap.Entry? = null,
    modifier: Modifier = Modifier
) {
    var layout by remember(text) { mutableStateOf<TextLayoutResult?>(null) }
    val gutter = readerGutterDp(pageMarginDp)
    val textModifier = Modifier
        .then(
            if (onLongPressOffset != null) Modifier.pointerInput(bodyStart, text.length) {
                detectTapGestures(onLongPress = { pos ->
                    layout?.let { l -> onLongPressOffset(bodyStart + l.getOffsetForPosition(pos).coerceIn(0, text.length)) }
                })
            } else Modifier
        )
        .then(
            if (hitEntry != null) Modifier.onGloballyPositioned { c ->
                val p = c.positionInRoot()
                hitEntry.rootLeft = p.x
                hitEntry.rootTop = p.y
                hitEntry.height = c.size.height.toFloat()
            } else Modifier
        )
    val content: @Composable (Modifier) -> Unit = { m ->
        Text(
            text = text,
            color = theme.text,
            fontSize = fontSize.sp,
            lineHeight = (fontSize * lineHeightMult).sp,
            fontFamily = fontFamily,
            modifier = m.then(textModifier),
            onTextLayout = {
                layout = it
                hitEntry?.layout = it
            }
        )
    }
    if (!showGutter) {
        Box(modifier.fillMaxWidth()) { content(Modifier) }
    } else {
        Row(modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            content(Modifier.weight(1f))
            MarkGutter(layout, text.length, bodyStart, marks, gutter, theme.accent, onMarkClick)
        }
    }
}

/** Citação: caixa opaca com duas aspas grandes (abre no canto de cima à esquerda, fecha embaixo à direita). */
@Composable
internal fun ReaderQuoteBox(
    text: AnnotatedString,
    bodyStart: Int,
    marks: List<ExcerptMark>,
    theme: ReaderThemeColors,
    fontSize: Float,
    lineHeightMult: Float,
    fontFamily: FontFamily,
    onLongPressOffset: ((Int) -> Unit)?,
    onMarkClick: (ExcerptMark) -> Unit,
    hitEntry: PageHitMap.Entry? = null,
    modifier: Modifier = Modifier
) {
    var layout by remember(text) { mutableStateOf<TextLayoutResult?>(null) }
    val markHere = marks.firstOrNull { it.start >= bodyStart && it.start <= bodyStart + text.length }
    val markFont = FontFamily.Serif
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(quoteBoxColor(theme))
    ) {
        Text(
            text = "“",
            color = theme.accent,
            fontSize = QUOTE_MARK_SP.sp,
            lineHeight = QUOTE_MARK_SP.sp,
            fontFamily = markFont,
            modifier = Modifier.align(Alignment.TopStart).padding(start = 8.dp)
        )
        // O fecho é a mesma aspa girada 180°: fica simétrica à de abertura, no canto de baixo à direita.
        Text(
            text = "“",
            color = theme.accent,
            fontSize = QUOTE_MARK_SP.sp,
            lineHeight = QUOTE_MARK_SP.sp,
            fontFamily = markFont,
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 8.dp).rotate(180f)
        )
        Text(
            text = text,
            color = theme.text,
            fontSize = fontSize.sp,
            lineHeight = (fontSize * lineHeightMult).sp,
            fontFamily = fontFamily,
            fontStyle = FontStyle.Italic,
            modifier = Modifier
                .padding(horizontal = QUOTE_PAD_H_DP.dp, vertical = QUOTE_PAD_V_DP.dp)
                .then(
                    if (onLongPressOffset != null) Modifier.pointerInput(bodyStart, text.length) {
                        detectTapGestures(onLongPress = { pos ->
                            layout?.let { l -> onLongPressOffset(bodyStart + l.getOffsetForPosition(pos).coerceIn(0, text.length)) }
                        })
                    } else Modifier
                )
                .then(
                    if (hitEntry != null) Modifier.onGloballyPositioned { c ->
                        val p = c.positionInRoot()
                        hitEntry.rootLeft = p.x
                        hitEntry.rootTop = p.y
                        hitEntry.height = c.size.height.toFloat()
                    } else Modifier
                ),
            onTextLayout = {
                layout = it
                hitEntry?.layout = it
            }
        )
        if (markHere != null) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 10.dp).size(28.dp).clickable { onMarkClick(markHere) },
                contentAlignment = Alignment.Center
            ) { CommentMarkIcon(theme.accent, Modifier.size(12.dp)) }
        }
    }
}

/** Uma página do modo livro: blocos empilhados, na ordem. */
@Composable
internal fun ReaderPageBlocks(
    page: ReaderPage,
    marks: List<ExcerptMark>,
    theme: ReaderThemeColors,
    fontSize: Float,
    lineHeightMult: Float,
    fontFamily: FontFamily,
    pageMarginDp: Float,
    showGutter: Boolean,
    hit: PageHitMap?,
    modifier: Modifier = Modifier
) {
    hit?.entries?.keys?.removeAll { it >= page.blocks.size }
    Column(modifier) {
        page.blocks.forEachIndexed { index, block ->
            val entry = hit?.let { h ->
                h.entries[index]?.takeIf { it.block == block } ?: PageHitMap.Entry(block).also { h.entries[index] = it }
            }
            if (block.isQuote) {
                ReaderQuoteBox(
                    text = AnnotatedString(block.text), bodyStart = block.bodyStart, marks = marks, theme = theme,
                    fontSize = fontSize, lineHeightMult = lineHeightMult, fontFamily = fontFamily,
                    onLongPressOffset = null, onMarkClick = {}, hitEntry = entry
                )
            } else {
                ReaderTextChunk(
                    text = AnnotatedString(block.text), bodyStart = block.bodyStart, marks = marks, theme = theme,
                    fontSize = fontSize, lineHeightMult = lineHeightMult, fontFamily = fontFamily,
                    pageMarginDp = pageMarginDp, showGutter = showGutter,
                    onLongPressOffset = null, onMarkClick = {}, hitEntry = entry
                )
            }
        }
        page.images.forEach { image ->
            Column(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StoredImage(
                    image.uri,
                    Modifier.fillMaxWidth().heightIn(max = 360.dp).clip(RoundedCornerShape(10.dp)),
                    androidx.compose.ui.layout.ContentScale.Fit,
                    maxDimension = 1800
                )
                if (image.caption.isNotBlank()) {
                    Text(image.caption, color = theme.secondary, fontSize = 12.sp, fontFamily = fontFamily)
                }
            }
        }
    }
}

/** Modo contínuo: o capítulo inteiro, com as citações em caixa e a formatação do autor no resto. */
@Composable
internal fun ReaderContinuousBlocks(
    chapter: Chapter,
    marks: List<ExcerptMark>,
    theme: ReaderThemeColors,
    fontSize: Float,
    lineHeightMult: Float,
    fontFamily: FontFamily,
    pageMarginDp: Float,
    showGutter: Boolean,
    onLongPressOffset: ((Int) -> Unit)?,
    onMarkClick: (ExcerptMark) -> Unit,
    bodyOffset: Int = 0
) {
    val body = chapter.body
    val annotated = remember(chapter) { chapter.toAnnotatedString() }
    val paragraphs = remember(body) { parseParagraphs(body) }
    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
        var i = 0
        while (i < paragraphs.size) {
            val p = paragraphs[i]
            if (p.isQuote) {
                Box(Modifier.padding(vertical = 6.dp)) {
                    ReaderQuoteBox(
                        text = annotated.subSequence(p.innerStart, p.innerEnd), bodyStart = bodyOffset + p.innerStart, marks = marks,
                        theme = theme, fontSize = fontSize, lineHeightMult = lineHeightMult, fontFamily = fontFamily,
                        onLongPressOffset = onLongPressOffset, onMarkClick = onMarkClick
                    )
                }
                i++
            } else {
                var j = i
                while (j + 1 < paragraphs.size && !paragraphs[j + 1].isQuote) j++
                val start = paragraphs[i].start
                val end = paragraphs[j].end
                if (end > start || j > i) {
                    ReaderTextChunk(
                        text = annotated.subSequence(start, end), bodyStart = bodyOffset + start, marks = marks, theme = theme,
                        fontSize = fontSize, lineHeightMult = lineHeightMult, fontFamily = fontFamily,
                        pageMarginDp = pageMarginDp, showGutter = showGutter,
                        onLongPressOffset = onLongPressOffset, onMarkClick = onMarkClick
                    )
                }
                i = j + 1
            }
        }
    }
}

@Suppress("unused")
private val keepPaddingValuesImport = PaddingValues(0.dp)
